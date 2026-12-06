package com.example.questadbmenu;

import java.util.Locale;

/** Everything the menu can do, expressed as shell commands. Edit this file to add your own. */
final class Mods {
    static final class Toggle {
        final String label, prop, on, off;
        Toggle(String label, String prop, String on, String off) { this.label = label; this.prop = prop; this.on = on; this.off = off; }
        String cmd(boolean enabled) { return "setprop " + prop + " " + (enabled ? on : off); }
    }

    static final class Slider {
        final String label, prop, unit;
        final float min, max, def;
        Slider(String label, String prop, String unit, float min, float max, float def) {
            this.label = label; this.prop = prop; this.unit = unit; this.min = min; this.max = max; this.def = def;
        }
        String cmd(float v) { return String.format(Locale.US, "setprop %s %.4f", prop, v); }
    }

    /** Debug switches. Which ones still do anything depends on your Horizon OS version. */
    static final Toggle[] TOGGLES = {
            new Toggle("Depth view", "debug.oculus.showDepth", "1", "0"),
            new Toggle("Tan-angle grid", "debug.oculus.showTanAngleGrid", "1", "0"),
            new Toggle("Distortion wireframe", "debug.oculus.distortion.wireframe", "1", "0"),
            new Toggle("Disable visibility mask", "debug.oculus.visibilitymask.disable", "1", "0"),
            new Toggle("Pause guardian", "debug.oculus.guardian_pause", "1", "0"),
    };

    /** View/camera offset tunables (meters / degrees). */
    static final Slider[] SLIDERS = {
            new Slider("Offset X", "debug.oculus.headlock.translation.x", "m", -3f, 3f, 0f),
            new Slider("Offset Y", "debug.oculus.headlock.translation.y", "m", -3f, 3f, 0f),
            new Slider("Offset Z", "debug.oculus.headlock.translation.z", "m", -3f, 3f, 0f),
            new Slider("Rotate X", "debug.oculus.headlock.rotation.x", "deg", -180f, 180f, 0f),
            new Slider("Rotate Y", "debug.oculus.headlock.rotation.y", "deg", -180f, 180f, 0f),
            new Slider("Rotate Z", "debug.oculus.headlock.rotation.z", "deg", -180f, 180f, 0f),
            new Slider("Horizontal offset", "debug.oculus.horizOffsetMeters", "m", -2f, 2f, 0f),
            new Slider("Vertical offset", "debug.oculus.vertOffsetMeters", "m", -2f, 2f, 0f),
    };

    static String forceStop(String pkg) { return "am force-stop " + pkg; }

    static String relaunch(String pkg) {
        return "am force-stop " + pkg + "; sleep 1; monkey -p " + pkg + " -c android.intent.category.LAUNCHER 1";
    }

    /** Only allow sane Android package names into shell commands. */
    static boolean validPackage(String p) { return p != null && p.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+"); }
}
