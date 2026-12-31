package tv.sofa.home;

import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;

/**
 * Runs as the shell user via app_process, and stays running. `input keyevent` starts a new
 * Java process for every press, which is slow on a TV; this answers in a few milliseconds.
 * Protocol, one line each: "k CODE" press, "l CODE" long press, "t TEXT" type. Replies ok / err.
 */
public class Injector {
    private static Object im;
    private static Method inject;

    public static void main(String[] a) throws Exception {
        Class<?> c;
        try { c = Class.forName("android.hardware.input.InputManagerGlobal"); }      // Android 14+
        catch (ClassNotFoundException e) { c = Class.forName("android.hardware.input.InputManager"); }
        im = c.getMethod("getInstance").invoke(null);
        inject = c.getMethod("injectInputEvent", InputEvent.class, int.class);
        System.out.println("ready");
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, "UTF-8"));
        for (String s; (s = in.readLine()) != null; ) {
            boolean ok = false;
            try {
                String arg = s.substring(2);
                if (s.charAt(0) == 't') ok = type(arg);
                else ok = press(Integer.parseInt(arg.trim()), s.charAt(0) == 'l');
            } catch (Exception e) { System.err.println(e); }
            System.out.println(ok ? "ok" : "err");
        }
    }

    private static boolean send(InputEvent e) throws Exception {
        return (Boolean) inject.invoke(im, e, 0);
    }

    private static KeyEvent key(long down, int action, int code, int repeat, int flags) {
        return new KeyEvent(down, SystemClock.uptimeMillis(), action, code, repeat, 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags, InputDevice.SOURCE_KEYBOARD);
    }

    private static boolean press(int code, boolean hold) throws Exception {
        long t = SystemClock.uptimeMillis();
        boolean ok = send(key(t, KeyEvent.ACTION_DOWN, code, 0, 0));
        if (hold) {
            Thread.sleep(600);
            send(key(t, KeyEvent.ACTION_DOWN, code, 1, KeyEvent.FLAG_LONG_PRESS));
        }
        return send(key(t, KeyEvent.ACTION_UP, code, 0, 0)) && ok;
    }

    private static boolean type(String text) throws Exception {
        KeyEvent[] ev = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(text.toCharArray());
        if (ev == null) return false;   // characters a key map cannot produce
        boolean ok = true;
        for (KeyEvent e : ev) ok &= send(KeyEvent.changeTimeRepeat(e, SystemClock.uptimeMillis(), 0));
        return ok;
    }
}
