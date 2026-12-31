package tv.sofa.home;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/** Serves the phone remote on the home network and carries out what it asks. */
public class RemoteService extends Service {
    static final int PORT = 8765;
    static final String STREMIO = "com.stremio.one";
    private static final Map<String, Integer> KEYS = new HashMap<>();
    static {
        Object[] k = {"up", 19, "down", 20, "left", 21, "right", 22, "ok", 23, "back", 4, "menu", 82,
                "play", 85, "rewind", 89, "forward", 90, "next", 87, "previous", 88, "volup", 24, "voldown", 25,
                "mute", 164, "power", 26, "wake", 224, "input", 178, "delete", 67, "enter", 66, "settings", 176,
                "chup", 166, "chdown", 167};
        for (int i = 0; i < k.length; i += 2) KEYS.put((String) k[i], (Integer) k[i + 1]);
        for (int i = 0; i < 10; i++) KEYS.put("" + i, KeyEvent.KEYCODE_0 + i);
    }

    private static class Fail extends Exception {
        final int code;
        Fail(int code, String m) { super(m); this.code = code; }
    }

    private volatile Adb adb;
    private volatile boolean stopped, askAgain, soon = true;
    private static volatile RemoteService live;
    private ServerSocket server;
    private String key;
    private ExecutorService pool;

    static void start(Context c) {
        Intent i = new Intent(c, RemoteService.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
    }

    /** on, waiting (the TV's question is open), soon (about to connect or ask) or off (debugging is off). */
    static String control() {
        RemoteService s = live;
        if (s == null || s.adb == null) return "soon";
        String a = s.adb.state;
        if (!a.equals("waiting") && Keys.ready()) return "on";
        return a.equals("off") && (s.soon || s.askAgain) ? "soon" : a;
    }

    private static volatile long heard = -1;

    /** Whether a phone has the remote open. It says hello every 25 seconds while it does. */
    static boolean phoneHere() { return heard >= 0 && SystemClock.elapsedRealtime() - heard < 60000; }

    /** How long the TV's question has been open, in milliseconds. */
    static long askedFor() {
        RemoteService s = live;
        return s == null || s.adb == null ? 0 : SystemClock.elapsedRealtime() - s.adb.askedAt;
    }

    /** Brings back the TV's "Allow debugging?" question after it was closed. */
    static void askAgain() {
        RemoteService s = live;
        if (s == null || s.adb == null || s.adb.state.equals("on")) return;
        s.askAgain = true;
        s.adb.close();
    }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("sofa", 0); }

    /** The code a phone needs before the TV will listen to it. Carried in the QR link. */
    static synchronized String key(Context c) {
        String k = prefs(c).getString("key", null);
        if (k == null) {
            String abc = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
            SecureRandom r = new SecureRandom();
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 8; i++) b.append(abc.charAt(r.nextInt(abc.length())));
            prefs(c).edit().putString("key", k = b.toString()).commit();
        }
        return k;
    }

    static String address() {
        String found = null;
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback()) continue;
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()
                            && (found == null || n.getName().startsWith("wlan") || n.getName().startsWith("eth")))
                        found = a.getHostAddress();
            }
        } catch (Exception ignored) { }
        return found;
    }

    @Override public IBinder onBind(Intent i) { return null; }
    @Override public int onStartCommand(Intent i, int f, int id) { return START_STICKY; }

    @Override public void onCreate() {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager.class).createNotificationChannel(
                    new NotificationChannel("remote", "Phone remote", NotificationManager.IMPORTANCE_MIN));
            b = new Notification.Builder(this, "remote");
        } else b = new Notification.Builder(this);
        startForeground(1, b.setSmallIcon(R.drawable.notify).setContentTitle("Phone remote is ready").build());
        key = key(this);
        live = this;
        pool = new ThreadPoolExecutor(0, 24, 30, TimeUnit.SECONDS, new SynchronousQueue<Runnable>());
        new Thread(this::serve, "http").start();
        new Thread(this::keepAdb, "adb").start();
    }

    @Override public void onDestroy() {
        stopped = true;
        if (live == this) live = null;
        try { server.close(); } catch (Exception ignored) { }
        if (adb != null) adb.close();
        pool.shutdownNow();
    }

    private void keepAdb() {
        while (adb == null && !stopped) {
            try { adb = new Adb(getFilesDir(), getPackageCodePath()); }
            catch (Exception e) { android.util.Log.e("Sofa", "No key yet, trying again", e); SystemClock.sleep(5000); }
        }
        if (stopped) return;
        // Nothing needs control until a phone connects. Asking then lets the home screen explain the question first.
        if (!prefs(this).getBoolean("paired", false)) {
            while (!stopped && !prefs(this).getBoolean("paired", false)) SystemClock.sleep(250);
            SystemClock.sleep(5000);
        }
        while (!stopped) {
            long t = SystemClock.elapsedRealtime();
            adb.run(5555);
            soon = false;
            // Refused question or closed port: do not nag. Dropped connection: come straight back.
            long wait = askAgain || SystemClock.elapsedRealtime() - t > 60000 ? 1000 : 15000;
            for (long w = 0; w < wait && !(askAgain && w >= 1000); w += 250) SystemClock.sleep(250);
            askAgain = false;
        }
    }

    private void serve() {
        while (!stopped) {
            try {
                server = new ServerSocket(PORT);
                while (true) {
                    Socket s = server.accept();
                    try { pool.execute(() -> handle(s)); } catch (RuntimeException full) { s.close(); }
                }
            } catch (IOException e) { SystemClock.sleep(2000); }
        }
    }

    private void handle(Socket sock) {
        try (Socket s = sock) {
            s.setSoTimeout(15000);
            s.setTcpNoDelay(true);
            InputStream in = new BufferedInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();
            while (one(in, out)) { }
        } catch (Exception ignored) { }
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder b = new StringBuilder();
        for (int c; (c = in.read()) != '\n'; ) {
            if (c < 0) return null;
            if (b.length() > 8192) throw new IOException("line too long");
            if (c != '\r') b.append((char) c);
        }
        return b.toString();
    }

    private boolean one(InputStream in, OutputStream out) throws IOException {
        String req = readLine(in);
        if (req == null) return false;
        String[] r = req.split(" ");
        if (r.length < 3) return false;
        int len = 0;
        String given = "";
        for (String h; (h = readLine(in)) != null && !h.isEmpty(); ) {
            int c = h.indexOf(':');
            if (c < 0) continue;
            String n = h.substring(0, c).toLowerCase(), v = h.substring(c + 1).trim();
            if (n.equals("content-length")) try { len = Integer.parseInt(v); } catch (NumberFormatException e) { return false; }
            if (n.equals("x-key")) given = v;
        }
        if (len < 0 || len > 4096) return false;
        byte[] body = new byte[len];
        for (int n = 0, k; n < len; n += k) if ((k = in.read(body, n, len - n)) < 0) return false;

        int q = r[1].indexOf('?');
        String path = q < 0 ? r[1] : r[1].substring(0, q);
        Map<String, String> p = new HashMap<>();
        int code = 200;
        String type = "application/json";
        byte[] res;
        try {
            if (q >= 0) for (String kv : r[1].substring(q + 1).split("&")) {
                int e = kv.indexOf('=');
                if (e > 0) p.put(kv.substring(0, e), URLDecoder.decode(kv.substring(e + 1), "UTF-8"));
            }
            boolean icon = path.equals("/icon");
            if (path.startsWith("/api/") || icon) {
                // Pages elsewhere cannot send X-Key without our permission, so this also stops forged requests.
                if (icon) given = arg(p, "k");
                if (!MessageDigest.isEqual(given.toUpperCase().getBytes("UTF-8"), key.getBytes("UTF-8"))) {
                    SystemClock.sleep(700);
                    throw new Fail(401, "This phone needs the code shown on the TV.");
                }
                if (icon) { type = "image/png"; res = icon(arg(p, "app")); }
                else {
                    if (!r[0].equals("POST") && !path.equals("/api/status")) throw new Fail(405, "POST only");
                    res = api(path.substring(5), p, new String(body, "UTF-8")).toString().getBytes("UTF-8");
                }
            } else if (path.equals("/")) { type = "text/html; charset=utf-8"; res = asset("index.html"); }
            else if (path.equals("/icon.png")) { type = "image/png"; res = asset("icon.png"); }
            else if (path.equals("/manifest.webmanifest")) {
                type = "application/manifest+json";
                String k = p.get("k");
                // The home-screen app has its own storage on iPhone, so its start link must carry the code.
                res = new JSONObject().put("name", "TV Remote").put("short_name", "TV Remote").put("display", "standalone")
                        .put("start_url", k == null ? "/" : "/?k=" + Uri.encode(k)).put("scope", "/")
                        .put("background_color", "#0E0E0F").put("theme_color", "#0E0E0F")
                        .put("icons", new JSONArray().put(new JSONObject().put("src", "/icon.png")
                                .put("sizes", "512x512").put("type", "image/png"))).toString().getBytes("UTF-8");
            } else throw new Fail(404, "Not found");
        } catch (Fail e) {
            code = e.code; type = "application/json"; res = err(e.getMessage());
        } catch (Exception e) {
            code = 500; type = "application/json"; res = err("The TV could not do that: " + e.getMessage());
        }
        String cache = path.equals("/icon") || path.equals("/icon.png") ? "max-age=86400" : "no-store";
        out.write(("HTTP/1.1 " + code + " X\r\nContent-Type: " + type + "\r\nContent-Length: " + res.length
                + "\r\nCache-Control: " + cache + "\r\nReferrer-Policy: no-referrer\r\nX-Frame-Options: DENY\r\n\r\n").getBytes());
        out.write(res);
        out.flush();
        return true;
    }

    private static byte[] err(String m) {
        return ("{\"error\":" + JSONObject.quote(m) + "}").getBytes();
    }

    private static String arg(Map<String, String> p, String n) throws Fail {
        String v = p.get(n);
        if (v == null || v.isEmpty()) throw new Fail(400, "Missing " + n);
        return v;
    }

    private byte[] asset(String n) throws IOException {
        try (InputStream i = getAssets().open(n)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            for (int k; (k = i.read(b)) > 0; ) o.write(b, 0, k);
            return o.toByteArray();
        }
    }

    private byte[] icon(String pkg) throws Exception {
        Drawable d = Apps.art(this, pkg);
        if (d == null) throw new Fail(404, "No such app");
        int w = d.getIntrinsicWidth() > d.getIntrinsicHeight() * 1.3 ? 320 : 180;
        Bitmap b = Bitmap.createBitmap(w, 180, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, w, 180);
        d.draw(new Canvas(b));
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, o);
        return o.toByteArray();
    }

    private JSONObject api(String what, Map<String, String> p, String body) throws Exception {
        JSONObject ok = new JSONObject().put("ok", true);
        if (!prefs(this).getBoolean("paired", false)) prefs(this).edit().putBoolean("paired", true).apply();
        heard = SystemClock.elapsedRealtime();
        switch (what) {
            case "ping": return ok;
            case "status": {
                JSONArray apps = new JSONArray();
                for (Apps.App a : Apps.list(this))
                    apps.put(new JSONObject().put("id", a.pkg).put("name", a.name).put("pinned", a.pinned).put("wide", a.wide));
                return ok.put("tv", Build.MODEL).put("control", control().equals("soon") ? "waiting" : control())
                        .put("stremio", Apps.installed(this, STREMIO)).put("apps", apps);
            }
            case "key": press(arg(p, "c"), "1".equals(p.get("hold"))); return ok;
            case "text": type(p.get("del"), body); return ok;
            case "ask": askAgain(); return ok;
            case "open": {
                String pkg = arg(p, "app");
                Intent i = Apps.launch(this, pkg);
                if (i == null) throw new Fail(404, "That app is not on the TV.");
                start(i, "am start -n '" + i.getComponent().flattenToString() + "'");
                return ok;
            }
            case "pin": Apps.pin(this, arg(p, "app"), "1".equals(p.get("on"))); return ok;
            case "watch": {
                String type = arg(p, "type"), id = arg(p, "id"), v = p.get("v");
                if (!type.matches("movie|series") || !id.matches("tt\\d{1,12}")
                        || v != null && !v.matches("tt\\d{1,12}(:\\d{1,5}:\\d{1,5})?")) throw new Fail(400, "Unknown title");
                stremio("stremio:///detail/" + type + "/" + id + (v == null ? "" : "/" + v + "?autoPlay=true"));
                return ok;
            }
            case "search": stremio("stremio:///search?search=" + Uri.encode(arg(p, "q")).replace("'", "%27")); return ok;
        }
        throw new Fail(404, "Not found");
    }

    /** Android shows its question once. If another screen covers it, it will not ask again until a restart. */
    private void keepQuestionVisible() throws Fail {
        if (adb != null && adb.state.equals("waiting") && SystemClock.elapsedRealtime() - adb.askedAt < 60000)
            throw new Fail(409, "First answer the question on the TV: tick Always allow, then choose Allow.");
    }

    private void stremio(String url) throws Exception {
        if (!Apps.installed(this, STREMIO)) throw new Fail(409, "Stremio is not installed on the TV yet.");
        start(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(STREMIO).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                "am start -a android.intent.action.VIEW -d '" + url + "' -p " + STREMIO);
    }

    /** Prefers the shell, which may always open apps. Otherwise starts it as this app. */
    private void start(Intent i, String cmd) throws Exception {
        keepQuestionVisible();
        if (adb != null && adb.state.equals("on")) {
            press("wake", false);
            String o = adb.shell(cmd);
            if (o.contains("Error")) throw new Fail(500, "The TV could not open that.");
        } else startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private void press(String name, boolean hold) throws Exception {
        boolean on = adb != null && adb.state.equals("on");
        if (name.equals("home")) {   // our own home screen, whatever the TV thinks the default is
            keepQuestionVisible();
            Intent i = new Intent(this, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (on) adb.shell("am start -n tv.sofa.home/.HomeActivity"); else startActivity(i);
            return;
        }
        Integer code = KEYS.get(name);
        if (code == null) throw new Fail(400, "Unknown button");
        if (on) {
            if (!adb.input((hold ? "l " : "k ") + code)) throw new Fail(500, "The TV ignored that button.");
            return;
        }
        if (Keys.press(name)) return;
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        int dir = name.equals("volup") ? AudioManager.ADJUST_RAISE : name.equals("voldown") ? AudioManager.ADJUST_LOWER
                : name.equals("mute") ? AudioManager.ADJUST_TOGGLE_MUTE : 99;
        if (dir != 99) am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI);
        else if (code >= 85 && code <= 90) {
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
        } else if (Keys.ready() && !control().equals("waiting")) {
            throw new Fail(503, name.equals("enter") || name.equals("delete") ? "Select a text box on the TV first."
                    : "This button needs USB debugging turned on on the TV.");
        } else throw new Fail(503, !control().equals("off")
                ? "Look at the TV and choose Always allow, then try again."
                : "Turn on USB debugging in the TV's developer options to use this button.");
    }

    /** Rubs out the last few characters, then types. */
    private void type(String del, String t) throws Exception {
        t = t == null ? "" : t.replaceAll("[\\r\\n]+", " ");
        int n = del != null && del.matches("\\d{1,3}") ? Integer.parseInt(del) : 0;
        if (t.isEmpty() && n == 0) return;
        if ((adb == null || !adb.state.equals("on")) && Keys.ready()) {
            if (!Keys.type(n, t)) throw new Fail(409, "Select a text box on the TV first. Passwords need the TV's own keyboard.");
            return;
        }
        if (adb == null || !adb.state.equals("on")) throw new Fail(503, !control().equals("off")
                ? "Look at the TV and choose Always allow, then try again." : "Typing needs USB debugging turned on on the TV.");
        // Checked first, so a character the TV cannot take does not leave the text half changed.
        if (!t.isEmpty() && KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(t.toCharArray()) == null)
            throw new Fail(422, "The TV can only take English letters, numbers and symbols here.");
        for (int i = 0; i < n; i++) if (!adb.input("k 67")) throw new Fail(500, "The TV ignored that button.");
        if (t.isEmpty()) return;
        if (!adb.input("t " + t)) throw new Fail(422, "The TV can only take English letters, numbers and symbols here.");
    }
}
