package com.example.questadbmenu;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;

/**
 * Minimal pure-Java ADB client (legacy TCP transport, RSA auth).
 * Works against adbd listening on a plain TCP port (e.g. after "adb tcpip 5555").
 * No Android dependencies, so it can be unit-tested on a desktop JVM.
 */
public final class AdbClient implements Closeable {
    private static final int A_SYNC = 0x434e5953, A_CNXN = 0x4e584e43, A_AUTH = 0x48545541,
            A_OPEN = 0x4e45504f, A_OKAY = 0x59414b4f, A_CLSE = 0x45534c43, A_WRTE = 0x45545257;
    private static final int AUTH_TOKEN = 1, AUTH_SIGNATURE = 2, AUTH_RSAPUBLICKEY = 3;
    private static final int VERSION = 0x01000000, MAX_PAYLOAD = 256 * 1024;
    private static final byte[] SHA1_DIGEST_INFO = {
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};

    private final KeyPair keys;
    private final String comment;
    private Socket socket;
    private DataInputStream in;
    private OutputStream out;
    private int nextLocalId = 1;

    public AdbClient(KeyPair keys, String comment) {
        this.keys = keys;
        this.comment = comment;
    }

    public synchronized boolean isConnected() {
        return socket != null && socket.isConnected() && !socket.isClosed();
    }

    /** Connects and authenticates. Waits up to authTimeoutMs for the user to accept the on-device prompt. */
    public synchronized void connect(String host, int port, int authTimeoutMs) throws IOException {
        close();
        Socket s = new Socket();
        s.setTcpNoDelay(true);
        s.connect(new InetSocketAddress(host, port), 5000);
        socket = s;
        in = new DataInputStream(s.getInputStream());
        out = s.getOutputStream();
        s.setSoTimeout(authTimeoutMs);
        try {
            send(A_CNXN, VERSION, MAX_PAYLOAD, "host::\0".getBytes(StandardCharsets.UTF_8));
            boolean sentSignature = false, sentKey = false;
            while (true) {
                Msg m = read();
                if (m.cmd == A_CNXN) {
                    s.setSoTimeout(0);
                    return;
                } else if (m.cmd == A_AUTH && m.arg0 == AUTH_TOKEN) {
                    if (!sentSignature) {
                        send(A_AUTH, AUTH_SIGNATURE, 0, sign(m.data));
                        sentSignature = true;
                    } else if (!sentKey) {
                        send(A_AUTH, AUTH_RSAPUBLICKEY, 0, encodePublicKey((RSAPublicKey) keys.getPublic(), comment));
                        sentKey = true;
                    } else {
                        throw new IOException("Authentication rejected by device");
                    }
                } else {
                    throw new IOException("Unexpected message during connect: 0x" + Integer.toHexString(m.cmd));
                }
            }
        } catch (IOException e) {
            close();
            throw e;
        }
    }

    /** Runs a shell command and returns its combined output. */
    public synchronized String shell(String command, int timeoutMs) throws IOException {
        if (!isConnected()) throw new IOException("Not connected");
        socket.setSoTimeout(timeoutMs);
        int local = nextLocalId++;
        send(A_OPEN, local, 0, ("shell:" + command + "\0").getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        int remote = 0;
        while (true) {
            Msg m = read();
            if (m.cmd == A_OKAY && m.arg1 == local) {
                remote = m.arg0;
            } else if (m.cmd == A_WRTE && m.arg1 == local) {
                result.write(m.data);
                send(A_OKAY, local, m.arg0, new byte[0]);
            } else if (m.cmd == A_CLSE && m.arg1 == local) {
                if (remote == 0) throw new IOException("Device refused shell service");
                return new String(result.toByteArray(), StandardCharsets.UTF_8);
            }
            // anything else (stray messages for old streams) is ignored
        }
    }

    @Override
    public synchronized void close() {
        try { if (socket != null) socket.close(); } catch (IOException ignored) { }
        socket = null; in = null; out = null;
    }

    // ---- wire format ----

    private static final class Msg { int cmd, arg0, arg1; byte[] data; }

    private void send(int cmd, int arg0, int arg1, byte[] data) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(24 + data.length).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(cmd).putInt(arg0).putInt(arg1).putInt(data.length).putInt(checksum(data)).putInt(cmd ^ 0xffffffff);
        b.put(data);
        out.write(b.array());
        out.flush();
    }

    private Msg read() throws IOException {
        byte[] h = new byte[24];
        in.readFully(h);
        ByteBuffer b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
        Msg m = new Msg();
        m.cmd = b.getInt(); m.arg0 = b.getInt(); m.arg1 = b.getInt();
        int len = b.getInt(); b.getInt();
        int magic = b.getInt();
        if (magic != (m.cmd ^ 0xffffffff)) throw new IOException("Bad ADB message magic");
        if (len < 0 || len > MAX_PAYLOAD * 4) throw new IOException("Bad ADB payload length " + len);
        m.data = new byte[len];
        in.readFully(m.data);
        return m;
    }

    private static int checksum(byte[] d) {
        int sum = 0;
        for (byte x : d) sum += (x & 0xff);
        return sum;
    }

    // ---- auth helpers ----

    /** adbd gives a 20-byte token that is treated as an already-computed SHA-1 digest. */
    private byte[] sign(byte[] token) throws IOException {
        try {
            byte[] toSign = new byte[SHA1_DIGEST_INFO.length + token.length];
            System.arraycopy(SHA1_DIGEST_INFO, 0, toSign, 0, SHA1_DIGEST_INFO.length);
            System.arraycopy(token, 0, toSign, SHA1_DIGEST_INFO.length, token.length);
            Signature sig = Signature.getInstance("NONEwithRSA");
            sig.initSign(keys.getPrivate());
            sig.update(toSign);
            return sig.sign();
        } catch (Exception e) {
            throw new IOException("Signing failed: " + e, e);
        }
    }

    /** Android's "mincrypt" RSA public key struct, base64'd, followed by " comment\0". */
    public static byte[] encodePublicKey(RSAPublicKey pub, String comment) {
        final int words = 64; // 2048 bit
        BigInteger n = pub.getModulus();
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        int n0inv = r32.subtract(n.mod(r32).modInverse(r32)).intValue();
        BigInteger rr = BigInteger.ONE.shiftLeft(2048 * 2).mod(n);
        ByteBuffer b = ByteBuffer.allocate(4 + 4 + words * 4 * 2 + 4).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(words).putInt(n0inv);
        putWords(b, n, words);
        putWords(b, rr, words);
        b.putInt(pub.getPublicExponent().intValue());
        String text = Base64.getEncoder().encodeToString(b.array()) + " " + comment + "\0";
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static void putWords(ByteBuffer b, BigInteger v, int words) {
        BigInteger mask = BigInteger.ONE.shiftLeft(32).subtract(BigInteger.ONE);
        for (int i = 0; i < words; i++) {
            b.putInt(v.shiftRight(32 * i).and(mask).intValue());
        }
    }
}
