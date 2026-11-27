package com.smrnw.svcleaner;

import android.content.Context;
import android.util.Base64;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;

import javax.crypto.Cipher;

/**
 * A minimal client of the ADB wire protocol, talking to the TV's own adbd over
 * 127.0.0.1:5555 (network debugging). Ported from the Go client of Unbrake TV.
 *
 * Why: many firmwares (Xiaomi among them, and every Android 14+) refuse to let an
 * app close other apps' background processes. The shell user may: "am kill" ends
 * only background processes, exactly like the app API, and "pm trim-caches"
 * empties every app's cache on any Android version.
 *
 * The TV asks once whether to allow debugging for the key of SV Cleaner; after
 * "Always allow" the connection works silently. Only the classic, unencrypted
 * mode (adb tcpip 5555) is supported, not the paired "Wireless debugging" of
 * Android 11+.
 */
final class AdbShell {

    private static final int CNXN = 0x4e584e43;
    private static final int AUTH = 0x48545541;
    private static final int OPEN = 0x4e45504f;
    private static final int OKAY = 0x59414b4f;
    private static final int CLSE = 0x45534c43;
    private static final int WRTE = 0x45545257;
    private static final int STLS = 0x534c5453;

    private static final int AUTH_TOKEN = 1;
    private static final int AUTH_SIGNATURE = 2;
    private static final int AUTH_RSAPUBLICKEY = 3;

    private static final int VERSION = 0x01000000;
    private static final int MAX_PAYLOAD = 256 * 1024;
    private static final String HOST = "127.0.0.1";
    private static final int PORT = 5555;
    private static final String KEY_FILE = "adbkey";
    private static final String TAG = "SVCleaner";

    /** DigestInfo prefix of SHA-1: adbd signs the 20-byte token as if it were a hash. */
    private static final byte[] SHA1_PREFIX = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
            0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};

    /** The connection attempt ended without a shell. */
    static final class Failure extends IOException {
        static final int NO_PORT = 1;     // network debugging is off
        static final int REJECTED = 2;    // the user did not allow it in time
        static final int TLS = 3;         // paired wireless debugging, not supported
        static final int BROKEN = 4;      // anything else

        final int reason;

        Failure(int reason, String message) {
            super(message);
            this.reason = reason;
        }
    }

    private AdbShell() {
    }

    // ------------------------------------------------------------------- public

    /** Quick check whether adbd listens on 127.0.0.1:5555 at all. */
    static boolean portOpen() {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(HOST, PORT), 700);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Runs one shell command and returns its output. {@code authWaitMs} is how
     * long to wait for the user's "Allow" on the TV if the key is not known yet.
     */
    static synchronized String run(Context context, String command, int authWaitMs) throws IOException {
        KeyPair key = loadOrCreateKey(context);
        try (Socket socket = new Socket()) {
            try {
                socket.connect(new InetSocketAddress(HOST, PORT), 1500);
            } catch (IOException e) {
                throw new Failure(Failure.NO_PORT, "adbd is not listening on " + PORT);
            }
            socket.setSoTimeout(10_000);
            socket.setTcpNoDelay(true);
            DataInputStream in = new DataInputStream(socket.getInputStream());
            OutputStream out = socket.getOutputStream();
            handshake(socket, in, out, key, authWaitMs);
            socket.setSoTimeout(60_000);
            return shell(in, out, command);
        }
    }

    // --------------------------------------------------------------- handshake

    private static void handshake(Socket socket, DataInputStream in, OutputStream out, KeyPair key,
                                  int authWaitMs) throws IOException {
        send(out, CNXN, VERSION, MAX_PAYLOAD, "host::svcleaner\0".getBytes(StandardCharsets.UTF_8));
        boolean sentSignature = false;
        boolean sentKey = false;
        while (true) {
            Message m;
            try {
                m = read(in);
            } catch (java.net.SocketTimeoutException e) {
                throw new Failure(sentKey ? Failure.REJECTED : Failure.BROKEN, "no answer from adbd");
            }
            if (m.cmd == CNXN) return;
            if (m.cmd == STLS) throw new Failure(Failure.TLS, "wireless debugging needs pairing");
            if (m.cmd != AUTH || m.arg0 != AUTH_TOKEN) continue;
            if (!sentSignature) {
                sentSignature = true;
                send(out, AUTH, AUTH_SIGNATURE, 0, sign(key.getPrivate(), m.data));
            } else if (!sentKey) {
                sentKey = true;
                // The TV now shows "Allow debugging?" with our key's fingerprint.
                socket.setSoTimeout(authWaitMs);
                send(out, AUTH, AUTH_RSAPUBLICKEY, 0, publicKey((RSAPublicKey) key.getPublic()));
            } else {
                throw new Failure(Failure.REJECTED, "key rejected");
            }
        }
    }

    private static byte[] sign(PrivateKey key, byte[] token) throws IOException {
        try {
            byte[] digestInfo = new byte[SHA1_PREFIX.length + token.length];
            System.arraycopy(SHA1_PREFIX, 0, digestInfo, 0, SHA1_PREFIX.length);
            System.arraycopy(token, 0, digestInfo, SHA1_PREFIX.length, token.length);
            Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            c.init(Cipher.ENCRYPT_MODE, key);
            return c.doFinal(digestInfo);
        } catch (Exception e) {
            throw new Failure(Failure.BROKEN, "signing failed: " + e);
        }
    }

    // ------------------------------------------------------------------- shell

    private static String shell(DataInputStream in, OutputStream out, String command) throws IOException {
        final int local = 1;
        send(out, OPEN, local, 0, ("shell:" + command + "\0").getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        int remote = 0;
        while (true) {
            Message m = read(in);
            if (m.arg1 != local) continue;
            if (m.cmd == OKAY) {
                remote = m.arg0;
            } else if (m.cmd == WRTE) {
                remote = m.arg0;
                result.write(m.data);
                send(out, OKAY, local, remote, null);
            } else if (m.cmd == CLSE) {
                if (remote != 0) send(out, CLSE, local, remote, null);
                return new String(result.toByteArray(), StandardCharsets.UTF_8);
            }
        }
    }

    // ------------------------------------------------------------------- wire

    private static final class Message {
        int cmd;
        int arg0;
        int arg1;
        byte[] data;
    }

    private static void send(OutputStream out, int cmd, int arg0, int arg1, byte[] data) throws IOException {
        int length = data == null ? 0 : data.length;
        int sum = 0;
        for (int i = 0; i < length; i++) sum += data[i] & 0xff;
        ByteBuffer b = ByteBuffer.allocate(24 + length).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(cmd).putInt(arg0).putInt(arg1).putInt(length).putInt(sum).putInt(~cmd);
        if (length > 0) b.put(data);
        out.write(b.array());
        out.flush();
    }

    private static Message read(DataInputStream in) throws IOException {
        byte[] header = new byte[24];
        in.readFully(header);
        ByteBuffer b = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        Message m = new Message();
        m.cmd = b.getInt();
        m.arg0 = b.getInt();
        m.arg1 = b.getInt();
        int length = b.getInt();
        b.getInt(); // checksum, not checked by modern adbd either
        if (b.getInt() != ~m.cmd) throw new Failure(Failure.BROKEN, "corrupt packet");
        if (length < 0 || length > 16 * 1024 * 1024) throw new Failure(Failure.BROKEN, "packet too large");
        m.data = new byte[length];
        in.readFully(m.data);
        return m;
    }

    // --------------------------------------------------------------------- key

    /** The same key every time, so the TV asks only once. Kept in the app's private files. */
    private static KeyPair cachedKey;

    private static KeyPair loadOrCreateKey(Context context) throws IOException {
        if (cachedKey != null) return cachedKey;
        // Both halves are stored: Android's key classes do not reliably give the
        // public half back from the private one.
        File privFile = new File(context.getFilesDir(), KEY_FILE);
        File pubFile = new File(context.getFilesDir(), KEY_FILE + ".pub");
        try {
            if (privFile.length() > 0 && pubFile.length() > 0) {
                KeyFactory kf = KeyFactory.getInstance("RSA");
                PrivateKey priv = kf.generatePrivate(new PKCS8EncodedKeySpec(readAll(privFile)));
                RSAPublicKey pub = (RSAPublicKey) kf.generatePublic(new X509EncodedKeySpec(readAll(pubFile)));
                return cachedKey = new KeyPair(pub, priv);
            }
        } catch (Exception e) {
            Log.w(TAG, "adb key unreadable, making a new one", e);
        }
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            KeyPair pair = g.generateKeyPair();
            write(privFile, pair.getPrivate().getEncoded());
            write(pubFile, pair.getPublic().getEncoded());
            return cachedKey = pair;
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new Failure(Failure.BROKEN, "no RSA: " + e);
        }
    }

    private static void write(File file, byte[] data) throws IOException {
        try (FileOutputStream fos = new FileOutputStream(file)) {
            fos.write(data);
        }
    }

    private static byte[] readAll(File file) throws IOException {
        try (InputStream is = new FileInputStream(file)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        }
    }

    /** The key in adbd's format: mincrypt RSAPublicKey, base64, then " name\0". */
    private static byte[] publicKey(RSAPublicKey key) {
        final int words = 64; // 2048 bits
        ByteBuffer b = ByteBuffer.allocate(4 + 4 + words * 4 + words * 4 + 4).order(ByteOrder.LITTLE_ENDIAN);
        BigInteger n = key.getModulus();
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        BigInteger n0inv = r32.subtract(n.mod(r32).modInverse(r32));
        b.putInt(words);
        b.putInt(n0inv.intValue());
        putWords(b, n, words);
        putWords(b, BigInteger.ONE.shiftLeft(4096).mod(n), words);
        b.putInt(key.getPublicExponent().intValue());
        String text = Base64.encodeToString(b.array(), Base64.NO_WRAP) + " SV Cleaner@tv\0";
        return text.getBytes(StandardCharsets.UTF_8);
    }

    /** Least significant 32-bit word first, each word little-endian. */
    private static void putWords(ByteBuffer b, BigInteger value, int words) {
        BigInteger mask = BigInteger.ONE.shiftLeft(32).subtract(BigInteger.ONE);
        for (int i = 0; i < words; i++) {
            b.putInt(value.shiftRight(32 * i).and(mask).intValue());
        }
    }
}
