package com.example.questadbmenu;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.security.KeyPair;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int BG = 0xFF101418, CARD = 0xFF1B222A, ACCENT = 0xFF4FC3F7, TEXT = 0xFFE8EEF2, DIM = 0xFF8A98A5;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private AdbClient adb;
    private TextView status, log;
    private EditText hostEdit, portEdit, pkgEdit, cmdEdit;
    private final List<Switch> toggleViews = new ArrayList<>();
    private final List<SeekBar> sliderViews = new ArrayList<>();
    private final List<TextView> sliderLabels = new ArrayList<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("menu", MODE_PRIVATE);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(28), dp(24), dp(28), dp(40));
        scroll.addView(root, new ViewGroup.LayoutParams(-1, -2));
        setContentView(scroll);

        TextView title = text("QUEST ADB MENU", 28, ACCENT);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(title);
        root.addView(text("Standalone: talks to this headset's own adbd over localhost.", 14, DIM));

        buildConnection(root);
        buildToggles(root);
        buildSliders(root);
        buildGame(root);
        buildShell(root);

        log = text("", 13, DIM);
        log.setTypeface(android.graphics.Typeface.MONOSPACE);
        root.addView(header("LOG"));
        root.addView(log);
    }

    // ---------- sections ----------

    private void buildConnection(LinearLayout root) {
        root.addView(header("CONNECTION"));
        LinearLayout row = row();
        hostEdit = edit(prefs.getString("host", "127.0.0.1"), InputType.TYPE_CLASS_TEXT);
        portEdit = edit(prefs.getString("port", "5555"), InputType.TYPE_CLASS_NUMBER);
        row.addView(hostEdit, new LinearLayout.LayoutParams(0, -2, 2f));
        row.addView(portEdit, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(row);
        status = text("Not connected", 16, Color.rgb(255, 138, 128));
        root.addView(status);
        LinearLayout btns = row();
        btns.addView(button("Connect", v -> connect()), weight());
        btns.addView(button("Developer settings", v -> openDevSettings()), weight());
        root.addView(btns);
        root.addView(text("First time: on a PC run  adb tcpip 5555  once (re-do after each reboot), "
                + "then tap Connect and accept the \"Allow USB debugging\" prompt inside the headset.", 13, DIM));
    }

    private void buildToggles(LinearLayout root) {
        root.addView(header("DEBUG SWITCHES"));
        for (Mods.Toggle t : Mods.TOGGLES) {
            Switch sw = new Switch(this);
            sw.setText(t.label);
            sw.setTextColor(TEXT);
            sw.setTextSize(18);
            sw.setPadding(dp(8), dp(10), dp(8), dp(10));
            sw.setOnCheckedChangeListener((v, checked) -> {
                if (v.isPressed()) run(t.cmd(checked)); // only user taps, not programmatic resets
            });
            toggleViews.add(sw);
            root.addView(sw);
        }
    }

    private void buildSliders(LinearLayout root) {
        root.addView(header("VIEW OFFSETS"));
        for (Mods.Slider s : Mods.SLIDERS) {
            TextView label = text(fmt(s, s.def), 16, TEXT);
            SeekBar bar = new SeekBar(this);
            bar.setMax(1000);
            bar.setProgress(toProgress(s, s.def));
            bar.setPadding(dp(8), dp(14), dp(8), dp(14));
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { label.setText(fmt(s, fromProgress(s, p))); }
                public void onStartTrackingTouch(SeekBar sb) { }
                public void onStopTrackingTouch(SeekBar sb) { run(s.cmd(fromProgress(s, sb.getProgress()))); }
            });
            sliderLabels.add(label);
            sliderViews.add(bar);
            root.addView(label);
            root.addView(bar);
        }
        root.addView(button("Reset everything", v -> resetAll()));
    }

    private void buildGame(LinearLayout root) {
        root.addView(header("APP CONTROL"));
        pkgEdit = edit(prefs.getString("pkg", ""), InputType.TYPE_CLASS_TEXT);
        pkgEdit.setHint("package name, e.g. com.vendor.game");
        root.addView(pkgEdit);
        LinearLayout r = row();
        r.addView(button("Force stop", v -> withPackage(Mods::forceStop)), weight());
        r.addView(button("Relaunch", v -> withPackage(Mods::relaunch)), weight());
        root.addView(r);
    }

    private void buildShell(LinearLayout root) {
        root.addView(header("SHELL"));
        cmdEdit = edit("", InputType.TYPE_CLASS_TEXT);
        cmdEdit.setHint("shell command");
        root.addView(cmdEdit);
        root.addView(button("Run", v -> { String c = cmdEdit.getText().toString().trim(); if (!c.isEmpty()) run(c); }));
    }

    // ---------- actions ----------

    private void connect() {
        final String host = hostEdit.getText().toString().trim();
        final int port;
        try { port = Integer.parseInt(portEdit.getText().toString().trim()); }
        catch (NumberFormatException e) { toast("Bad port"); return; }
        prefs.edit().putString("host", host).putString("port", String.valueOf(port)).apply();
        setStatus("Connecting… accept the prompt in the headset if it appears", DIM);
        worker.execute(() -> {
            try {
                KeyPair kp = Keys.loadOrCreate(getFilesDir());
                AdbClient c = new AdbClient(kp, "questadbmenu@headset");
                c.connect(host, port, 60000);
                adb = c;
                String who = c.shell("getprop ro.product.model", 5000).trim();
                setStatus("Connected: " + who, Color.rgb(129, 199, 132));
            } catch (Exception e) {
                setStatus("Failed: " + e.getMessage(), Color.rgb(255, 138, 128));
            }
        });
    }

    private void run(String cmd) {
        final AdbClient c = adb;
        if (c == null || !c.isConnected()) { toast("Not connected"); return; }
        worker.execute(() -> {
            try {
                String out = c.shell(cmd, 15000).trim();
                appendLog("$ " + cmd + (out.isEmpty() ? "" : "\n" + out));
            } catch (Exception e) {
                appendLog("! " + cmd + "\n" + e.getMessage());
                setStatus("Disconnected", Color.rgb(255, 138, 128));
            }
        });
    }

    private void resetAll() {
        for (int i = 0; i < Mods.SLIDERS.length; i++) {
            sliderViews.get(i).setProgress(toProgress(Mods.SLIDERS[i], Mods.SLIDERS[i].def));
            run(Mods.SLIDERS[i].cmd(Mods.SLIDERS[i].def));
        }
        for (int i = 0; i < Mods.TOGGLES.length; i++) {
            toggleViews.get(i).setChecked(false);
            run(Mods.TOGGLES[i].cmd(false));
        }
    }

    private void withPackage(java.util.function.Function<String, String> f) {
        String p = pkgEdit.getText().toString().trim();
        if (!Mods.validPackage(p)) { toast("Enter a valid package name"); return; }
        prefs.edit().putString("pkg", p).apply();
        run(f.apply(p));
    }

    private void openDevSettings() {
        try { startActivity(new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)); }
        catch (Exception e) { toast("Can't open settings from here"); }
    }

    // ---------- ui helpers ----------

    private void setStatus(String s, int color) { runOnUiThread(() -> { status.setText(s); status.setTextColor(color); }); }

    private void appendLog(String s) {
        runOnUiThread(() -> {
            String old = log.getText().toString();
            String all = s + "\n" + old;
            if (all.length() > 4000) all = all.substring(0, 4000);
            log.setText(all);
        });
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }

    private TextView header(String s) {
        TextView t = text(s, 13, ACCENT);
        t.setPadding(0, dp(24), 0, dp(6));
        t.setLetterSpacing(0.15f);
        return t;
    }

    private EditText edit(String value, int inputType) {
        EditText e = new EditText(this);
        e.setText(value); e.setInputType(inputType); e.setSingleLine(true);
        e.setTextColor(TEXT); e.setHintTextColor(DIM); e.setBackgroundColor(CARD);
        e.setPadding(dp(14), dp(14), dp(14), dp(14));
        return e;
    }

    private Button button(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label); b.setAllCaps(false); b.setTextColor(TEXT); b.setTextSize(16);
        b.setBackgroundColor(CARD);
        b.setOnClickListener(l);
        return b;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        return lp;
    }

    private static int toProgress(Mods.Slider s, float v) { return Math.round((v - s.min) / (s.max - s.min) * 1000f); }
    private static float fromProgress(Mods.Slider s, int p) { return s.min + (s.max - s.min) * p / 1000f; }
    private static String fmt(Mods.Slider s, float v) { return String.format(Locale.US, "%s: %.2f %s", s.label, v, s.unit); }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        worker.execute(() -> { if (adb != null) adb.close(); });
        worker.shutdown();
    }
}
