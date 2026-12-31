package tv.sofa.home;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * Arrows, OK, Back and typing without network debugging, on Android 13 and newer. Many TVs made since
 * then no longer offer the plain debugging port. It does nothing until the phone asks for a button.
 */
public class Keys extends AccessibilityService {
    private static volatile Keys live;

    @Override protected void onServiceConnected() { live = this; }
    @Override public boolean onUnbind(Intent i) { live = null; return false; }
    @Override public void onDestroy() { live = null; super.onDestroy(); }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }

    /** The D-pad actions arrived in Android 13. */
    static boolean ready() { return Build.VERSION.SDK_INT >= 33 && live != null; }

    /** False when this way cannot press that button. */
    static boolean press(String name) {
        Keys k = live;
        if (k == null || Build.VERSION.SDK_INT < 33) return false;
        switch (name) {
            case "up": return k.performGlobalAction(GLOBAL_ACTION_DPAD_UP);
            case "down": return k.performGlobalAction(GLOBAL_ACTION_DPAD_DOWN);
            case "left": return k.performGlobalAction(GLOBAL_ACTION_DPAD_LEFT);
            case "right": return k.performGlobalAction(GLOBAL_ACTION_DPAD_RIGHT);
            case "ok": return k.performGlobalAction(GLOBAL_ACTION_DPAD_CENTER);
            case "back": return k.performGlobalAction(GLOBAL_ACTION_BACK);
            case "delete": return type(1, "");
            case "enter": {
                AccessibilityNodeInfo box = k.box();
                return box != null && box.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId());
            }
            default: return false;
        }
    }

    /** Rubs out the last few characters and adds text in the box that has the cursor. False if there is none. */
    static boolean type(int rubOut, String text) {
        Keys k = live;
        if (k == null || Build.VERSION.SDK_INT < 33) return false;
        AccessibilityNodeInfo box = k.box();
        // A password box reads back as dots, so rewriting it would destroy what is there.
        if (box == null || box.isPassword()) return false;
        CharSequence old = box.isShowingHintText() ? null : box.getText();
        String s = old == null ? "" : old.toString();
        int keep = s.length();
        for (int i = 0; i < rubOut && keep > 0; i++) keep = s.offsetByCodePoints(keep, -1);
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, s.substring(0, keep) + text);
        return box.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
    }

    private AccessibilityNodeInfo box() {
        AccessibilityNodeInfo n = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        return n != null && n.isEditable() ? n : null;
    }
}
