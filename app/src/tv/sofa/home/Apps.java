package tv.sofa.home;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The apps on this TV, favourites first. */
class Apps {
    /** Favourites until someone changes them. Whatever is not installed is skipped. */
    private static final String[] START = {"com.stremio.one", "com.google.android.youtube.tv", "com.netflix.ninja",
            "com.amazon.amazonvideo.livingroom", "in.startv.hotstar", "com.sonyliv", "com.graymatrix.did",
            "com.jio.media.stb.ondemand", "com.spotify.tv.android"};

    static class App { String pkg, name; ComponentName comp; boolean pinned, wide; }

    private static List<String> pins(Context c) {
        String s = RemoteService.prefs(c).getString("pins", null);
        return new ArrayList<>(s == null ? Arrays.asList(START) : Arrays.asList(s.split(",")));
    }

    static synchronized void pin(Context c, String pkg, boolean on) {
        if (!installed(c, pkg)) return;
        List<String> p = pins(c);
        p.remove(pkg);
        if (on) p.add(pkg);
        RemoteService.prefs(c).edit().putString("pins", android.text.TextUtils.join(",", p)).apply();
    }

    static List<App> list(Context c) {
        PackageManager pm = c.getPackageManager();
        Map<String, App> found = new LinkedHashMap<>();
        // TV entries first; the second pass adds sideloaded phone apps that have no TV entry.
        for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER})
            for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat), 0)) {
                String pkg = r.activityInfo.packageName;
                if (pkg.equals(c.getPackageName()) || found.containsKey(pkg)) continue;
                App a = new App();
                a.pkg = pkg;
                a.name = r.loadLabel(pm).toString();
                a.comp = new ComponentName(pkg, r.activityInfo.name);
                a.wide = r.activityInfo.getBannerResource() != 0;
                found.put(pkg, a);
            }
        List<App> out = new ArrayList<>();
        for (String p : pins(c)) { App a = found.remove(p); if (a != null) { a.pinned = true; out.add(a); } }
        List<App> rest = new ArrayList<>(found.values());
        java.util.Collections.sort(rest, (x, y) -> x.name.compareToIgnoreCase(y.name));
        out.addAll(rest);
        return out;
    }

    static boolean installed(Context c, String pkg) {
        try { return c.getPackageManager().getApplicationInfo(pkg, 0).enabled; }
        catch (PackageManager.NameNotFoundException e) { return false; }
    }

    static Intent launch(Context c, String pkg) {
        for (App a : list(c)) if (a.pkg.equals(pkg))
            return new Intent(Intent.ACTION_MAIN).setComponent(a.comp).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return null;
    }

    static Drawable art(Context c, String pkg) {
        PackageManager pm = c.getPackageManager();
        for (App a : list(c)) if (a.pkg.equals(pkg)) try {
            Drawable d = a.wide ? pm.getActivityBanner(a.comp) : null;
            return d != null ? d : pm.getActivityIcon(a.comp);
        } catch (PackageManager.NameNotFoundException e) { return null; }
        return null;
    }
}
