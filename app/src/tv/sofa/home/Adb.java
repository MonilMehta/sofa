package tv.sofa.home;

import android.util.Base64;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.Cipher;

/** Minimal ADB client. The app connects to the TV's own debugging port on loopback. */
class Adb {
    static final int CNXN = 0x4e584e43, AUTH = 0x48545541, OPEN = 0x4e45504f,
            OKAY = 0x59414b4f, CLSE = 0x45534c43, WRTE = 0x45545257;
    private static final byte[] SHA1_PREFIX = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02,
            0x1a, 0x05, 0x00, 0x04, 0x14};
    private static final byte[] EOF = new byte[0];

    /** off: port closed. waiting: the TV is showing its "Allow debugging?" question. on: ready. */
    volatile String state = "off";
    volatile long askedAt;

    private final RSAPrivateKey key;
    private final String apk;
    private final AtomicInteger ids = new AtomicInteger(1);
    private final Map<Integer, Stream> streams = new ConcurrentHashMap<>();
    private volatile Socket sock;
    private OutputStream out;
    private volatile int maxData = 4096;
    private Stream injector;
    private final StringBuilder injBuf = new StringBuilder();

    Adb(File dir, String apkPath) throws Exception {
        apk = apkPath;
        File f = new File(dir, "adbkey");
        RSAPrivateKey k = null;
        if (f.exists()) try { k = read(f); } catch (Exception broken) { Log.w("Sofa", "Making a new key", broken); }
        if (k == null) {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            byte[] made = g.generateKeyPair().getPrivate().getEncoded();
            // Written aside first, so being stopped half way never leaves a broken key behind.
            File part = new File(dir, "adbkey.part");
            try (FileOutputStream o = new FileOutputStream(part)) { o.write(made); o.getFD().sync(); }
            if (!part.renameTo(f)) throw new IOException("could not save the key");
            k = read(f);
        }
        key = k;
    }

    private static RSAPrivateKey read(File f) throws Exception {
        byte[] b = new byte[(int) f.length()];
        try (DataInputStream i = new DataInputStream(new FileInputStream(f))) { i.readFully(b); }
        return (RSAPrivateKey) KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(b));
    }

    /** Connects and then blocks, reading, until the connection drops. */
    void run(int port) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", port), 1500);
            s.setTcpNoDelay(true);
            sock = s;
            out = s.getOutputStream();
            DataInputStream in = new DataInputStream(s.getInputStream());
            send(CNXN, 0x01000000, 256 * 1024, "host::\0".getBytes());
            boolean signed = false;
            byte[] head = new byte[24];
            while (true) {
                in.readFully(head);
                ByteBuffer h = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
                int cmd = h.getInt(), a0 = h.getInt(), a1 = h.getInt(), len = h.getInt();
                if (len < 0 || len > 1 << 20) throw new IOException("bad length");
                byte[] data = new byte[len];
                in.readFully(data);
                if (cmd == AUTH && a0 == 1) {
                    if (!signed) { signed = true; send(AUTH, 2, 0, sign(data)); }
                    else { askedAt = android.os.SystemClock.elapsedRealtime(); state = "waiting"; send(AUTH, 3, 0, publicKey()); }
                } else if (cmd == CNXN) {
                    maxData = Math.min(a1, 256 * 1024);
                    state = "on";
                } else {
                    Stream st = streams.get(a1);
                    if (st == null) { if (cmd == WRTE) send(CLSE, a1, a0, EOF); continue; }
                    if (cmd == OKAY) { st.remote = a0; st.ready.release(); }
                    else if (cmd == WRTE) { st.in.add(data); send(OKAY, st.local, a0, EOF); }
                    else if (cmd == CLSE) st.end();
                }
            }
        } catch (Exception e) {
            // fall through: caller retries
        } finally {
            state = "off";
            sock = null;
            for (Stream s : streams.values()) s.end();
        }
    }

    void close() { Socket s = sock; if (s != null) try { s.close(); } catch (IOException ignored) { } }

    private synchronized void send(int cmd, int a0, int a1, byte[] data) throws IOException {
        int sum = 0;
        for (byte b : data) sum += b & 0xff;
        ByteBuffer b = ByteBuffer.allocate(24 + data.length).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(cmd).putInt(a0).putInt(a1).putInt(data.length).putInt(sum).putInt(~cmd).put(data);
        out.write(b.array());
        out.flush();
    }

    private byte[] sign(byte[] token) throws Exception {
        Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        c.init(Cipher.ENCRYPT_MODE, key);
        c.update(SHA1_PREFIX);
        return c.doFinal(token);
    }

    /** Android's own public key layout: word count, n0inv, modulus, R^2 mod n, exponent. */
    private byte[] publicKey() {
        BigInteger n = key.getModulus(), r32 = BigInteger.ONE.shiftLeft(32);
        ByteBuffer b = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(64).putInt(r32.subtract(n.modInverse(r32)).intValue());
        b.put(little(n)).put(little(BigInteger.ONE.shiftLeft(4096).mod(n)));
        b.putInt(65537); // what every Android key generator uses; Android 9 keys do not carry it
        return (Base64.encodeToString(b.array(), Base64.NO_WRAP) + " sofa@tv\0").getBytes();
    }

    private static byte[] little(BigInteger v) {
        byte[] be = v.toByteArray(), o = new byte[256];
        for (int i = 0; i < 256 && i < be.length; i++) o[i] = be[be.length - 1 - i];
        return o;
    }

    class Stream {
        final int local = ids.getAndIncrement();
        volatile int remote;
        volatile boolean closed;
        final LinkedBlockingQueue<byte[]> in = new LinkedBlockingQueue<>();
        final Semaphore ready = new Semaphore(0);

        void end() { closed = true; streams.remove(local); in.add(EOF); ready.release(); }

        void write(byte[] d) throws Exception {
            if (!ready.tryAcquire(4, TimeUnit.SECONDS) || closed) throw new IOException("stream closed");
            send(WRTE, local, remote, d);
        }

        void close() { try { if (!closed) send(CLSE, local, remote, EOF); } catch (IOException ignored) { } end(); }
    }

    private Stream open(String service) throws Exception {
        if (!"on".equals(state)) throw new IOException("not connected");
        Stream s = new Stream();
        streams.put(s.local, s);
        send(OPEN, s.local, 0, (service + "\0").getBytes("UTF-8"));
        return s;
    }

    /** Runs a command and returns its output. Callers only pass validated or fixed strings. */
    String shell(String cmd) throws Exception {
        Stream s = open("shell:" + cmd);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        long end = System.currentTimeMillis() + 10000;
        try {
            while (true) {
                byte[] d = s.in.poll(Math.max(1, end - System.currentTimeMillis()), TimeUnit.MILLISECONDS);
                if (d == null) throw new IOException("timed out");
                if (d == EOF) return o.toString("UTF-8");
                o.write(d);
            }
        } finally { if (!s.closed) s.close(); }
    }

    private String line(long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (true) {
            int nl = injBuf.indexOf("\n");
            if (nl >= 0) { String l = injBuf.substring(0, nl).trim(); injBuf.delete(0, nl + 1); return l; }
            byte[] d = injector.in.poll(Math.max(1, end - System.currentTimeMillis()), TimeUnit.MILLISECONDS);
            if (d == null) throw new IOException("injector timed out");
            if (d == EOF) throw new IOException("injector ended");
            injBuf.append(new String(d, "UTF-8"));
        }
    }

    private final Object injLock = new Object();

    /** Sends one line to the key helper, starting it when needed. */
    boolean input(String cmd) throws Exception {
        synchronized (injLock) {
            if (injector == null || injector.closed) {
                injBuf.setLength(0);
                injector = open("exec:CLASSPATH=" + apk + " exec app_process / tv.sofa.home.Injector 2>/dev/null");
                try {
                    String l;
                    do l = line(8000); while (!l.equals("ready"));
                } catch (Exception e) { injector.close(); injector = null; throw e; }
            }
            try {
                injector.write((cmd + "\n").getBytes("UTF-8"));
                return line(3000).equals("ok");
            } catch (Exception e) { injector.close(); injector = null; throw e; }
        }
    }
}
