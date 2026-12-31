package tv.sofa.home;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Shader;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Build;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The home screen: movie art, a dock of favourites and every other app below. Before that, the screens that connect a phone. */
public class HomeActivity extends Activity {
    private static final int TEXT = 0xFFF5F5F5, DIM = 0xFFA8A8AD, INK = 0xFF111111;
    private static final int EDGE = 48, GAP = 24, ACROSS = 5, GLASS = 0x2BFFFFFF, HAIR = 0x24FFFFFF;
    private FrameLayout root, home, setup, card;
    private LinearLayout rows, corner;
    private Glide scroll;
    private ImageView back, front, logo;
    private TextView title, info, watch, pill;
    private View dim, shade;
    private String shown = "";
    private float dp;
    private int width;
    private final SharedPreferences.OnSharedPreferenceChangeListener onPref = (p, k) -> runOnUiThread(() -> { fill(); step(); });
    private final BroadcastReceiver onApps = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { shown = ""; fill(); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        RemoteService.start(this);
        dp = getResources().getDisplayMetrics().density;
        width = getResources().getDisplayMetrics().widthPixels;

        root = new FrameLayout(this);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF34373D, 0xFF17181B, 0xFF0B0B0C}));
        setContentView(root);
        root.addView(back = picture());
        root.addView(front = picture());
        dim = new View(this);
        dim.setBackgroundColor(0xFF0B0B0C);
        dim.setAlpha(0);
        root.addView(dim, fill(-1));

        home = new FrameLayout(this);
        root.addView(home, fill(-1));
        scroll = new Glide();
        home.addView(scroll, fill(-1));
        rows = column();
        rows.setPadding(0, 0, 0, px(140));   // so the last row can rest where the others do
        scroll.addView(rows);
        shade = new View(this);   // tiles fade away before they reach the clock
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF0B0B0C, 0xFF0B0B0C, 0xFF0B0B0C, 0xF00B0B0C, 0x000B0B0C}));
        shade.setAlpha(0);
        home.addView(shade, fill(px(112)));
        corner();

        setup = new FrameLayout(this);
        setup.setBackgroundColor(0xD90B0B0C);
        setup.setFocusable(true);
        setup.setFocusableInTouchMode(true);
        if (Build.VERSION.SDK_INT >= 26) setup.setDefaultFocusHighlightEnabled(false);
        setup.setVisibility(View.GONE);
        root.addView(setup, fill(-1));

        IntentFilter f = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(onApps, f);
        RemoteService.prefs(this).registerOnSharedPreferenceChangeListener(onPref);
    }

    @Override protected void onDestroy() {
        unregisterReceiver(onApps);
        RemoteService.prefs(this).unregisterOnSharedPreferenceChangeListener(onPref);
        artist.shutdownNow();
        super.onDestroy();
    }

    @Override protected void onResume() { super.onResume(); fill(); step(); clockwork.removeCallbacks(next); clockwork.post(next); }
    /** Not onPause: the TV's question pauses this screen, which must keep up with the answer. */
    @Override protected void onStop() { super.onStop(); clockwork.removeCallbacks(tick); clockwork.removeCallbacks(next); }
    /** There is nothing behind home. On the setup screens, Back means "not now". */
    @Override public void onBackPressed() { if (!screen.equals("home")) later(); }

    private int px(float v) { return Math.round(v * dp); }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setClipChildren(false);
        l.setClipToPadding(false);
        return l;
    }

    private TextView text(String s, float size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    private TextView bold(TextView t, float size, int color) {
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif-medium", 0));
        if (size >= 28) t.setLetterSpacing(-.02f);
        return t;
    }

    private void fill() {
        List<Apps.App> apps = Apps.list(this);
        StringBuilder now = new StringBuilder();
        for (Apps.App a : apps) now.append(a.pkg).append(a.pinned);
        if (now.toString().equals(shown)) return;   // keep focus where it was
        shown = now.toString();

        rows.removeAllViews();
        shelf();
        int w = (width - px(EDGE) * 2 - px(GAP) * (ACROSS - 1)) / ACROSS;
        List<View> tiles = new ArrayList<>();
        for (Apps.App a : apps) tiles.add(app(a, w));
        tiles.add(tool("Phone remote", R.drawable.phone, w, v -> { byHand = true; step(); }));
        tiles.add(tool("TV settings", R.drawable.sliders, w, v -> go(new Intent(Settings.ACTION_SETTINGS))));
        LinearLayout row = null;
        for (int i = 0; i < tiles.size(); i++) {
            if (i % ACROSS == 0) {
                row = new LinearLayout(this);
                row.setClipChildren(false);
                row.setClipToPadding(false);
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
                if (i == 0) {   // the dock: favourites first, on frosted glass
                    row.setBackground(new Frost());
                    row.setPadding(px(EDGE / 2), px(22), 0, 0);
                    p.setMargins(px(EDGE / 2), 0, px(EDGE / 2), px(22));
                } else row.setPadding(px(EDGE), 0, 0, 0);
                rows.addView(row, p);
            }
            row.addView(tiles.get(i));
        }
        focusTile();
    }

    /** Something must always be highlighted, or the first arrow press seems to do nothing. */
    private void focusTile() {
        rows.post(() -> {
            if (home.getVisibility() != View.VISIBLE || getCurrentFocus() != null) return;
            if (rows.getChildCount() > 1) ((ViewGroup) ((ViewGroup) rows.getChildAt(1)).getChildAt(0)).getChildAt(0).requestFocus();
        });
    }

    @Override public void onWindowFocusChanged(boolean on) { super.onWindowFocusChanged(on); if (on) focusTile(); }

    private void go(Intent i) {
        try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Exception e) { Toast.makeText(this, "That would not open", Toast.LENGTH_SHORT).show(); }
    }

    private static FrameLayout.LayoutParams fill(int h) { return new FrameLayout.LayoutParams(-1, h); }

    private ImageView picture() {
        ImageView v = new ImageView(this);
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        v.setLayoutParams(fill(-1));
        v.setAlpha(0f);
        return v;
    }

    private GradientDrawable glass(float radius) {
        GradientDrawable g = shape(0x66101012, radius);
        g.setStroke(Math.max(1, px(.75f)), HAIR);
        return g;
    }

    /* Tiles: full-colour art, lifted and named when selected. */

    /** Icons as Apple TV shows them: the icon's own colour fills the tile and its picture sits in the middle. */
    private Drawable wideIcon(Drawable d, int w, int h) {
        if (Build.VERSION.SDK_INT < 26 || !(d instanceof AdaptiveIconDrawable)) return null;
        AdaptiveIconDrawable a = (AdaptiveIconDrawable) d;
        if (a.getBackground() == null || a.getForeground() == null) return null;
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        int big = w * 3 / 2, tall = h * 3 / 2;   // an icon's outer third is only there to be cropped
        a.getBackground().setBounds((w - big) / 2, (h - big) / 2, (w + big) / 2, (h + big) / 2);
        a.getBackground().draw(c);
        a.getForeground().setBounds((w - tall) / 2, (h - tall) / 2, (w + tall) / 2, (h + tall) / 2);
        a.getForeground().draw(c);
        return new BitmapDrawable(getResources(), b);
    }

    private View app(Apps.App a, int w) {
        int h = w * 3 / 5;
        Drawable d = Apps.art(this, a.pkg), full = a.wide ? d : wideIcon(d, w, h);
        View cell = tile(a.name, full != null ? full : d, full != null, w, v -> { Intent i = Apps.launch(this, a.pkg); if (i != null) go(i); });
        ((ViewGroup) cell).getChildAt(0).setOnLongClickListener(v -> {
            new AlertDialog.Builder(this).setTitle(a.name)
                    .setPositiveButton(a.pinned ? "Remove from favourites" : "Add to favourites",
                            (x, y) -> Apps.pin(this, a.pkg, !a.pinned))
                    .setNegativeButton("Cancel", null).show();
            return true;
        });
        return cell;
    }

    private View tool(String name, int icon, int w, View.OnClickListener click) { return tile(name, getDrawable(icon), false, w, click); }

    private View tile(String name, Drawable art, boolean full, int w, View.OnClickListener click) {
        int h = w * 3 / 5, room = px(34);
        FrameLayout cell = new FrameLayout(this), f = new FrameLayout(this);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h + room);
        p.setMargins(0, 0, px(GAP), 0);
        cell.setLayoutParams(p);
        cell.setClipChildren(false);

        f.setFocusable(true);
        f.setFocusableInTouchMode(false);
        if (Build.VERSION.SDK_INT >= 26) f.setDefaultFocusHighlightEnabled(false);
        f.setContentDescription(name);
        f.setClipToOutline(true);
        f.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), px(14)); }
        });
        f.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF55585F, 0xFF33353A}));
        ImageView i = new ImageView(this);
        i.setImageDrawable(art);
        if (full) i.setScaleType(ImageView.ScaleType.CENTER_CROP);
        f.addView(i, full ? fill(-1) : new FrameLayout.LayoutParams(h * 52 / 100, h * 52 / 100, Gravity.CENTER));
        GradientDrawable edge = shape(0, px(14));
        edge.setStroke(Math.max(1, px(.75f)), 0x26FFFFFF);
        f.setForeground(edge);
        cell.addView(f, fill(h));

        TextView label = bold(text(name, 0, 0), 15, Color.WHITE);
        label.setGravity(Gravity.CENTER);
        label.setSingleLine();
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setShadowLayer(px(4), 0, px(1), 0xB0000000);
        label.setAlpha(0);
        cell.addView(label, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        label.setPadding(0, 0, 0, px(5));

        f.setOnFocusChangeListener((v, on) -> {
            if (on) scroll.show((View) cell.getParent());
            edge.setStroke(on ? px(2.5f) : Math.max(1, px(.75f)), on ? Color.WHITE : 0x26FFFFFF);
            v.animate().scaleX(on ? 1.1f : 1).scaleY(on ? 1.1f : 1).translationY(on ? -px(2) : 0).translationZ(on ? px(14) : 0).setDuration(180);
            label.animate().alpha(on ? 1 : 0).setDuration(180);
        });
        f.setOnClickListener(click);
        return cell;
    }

    /** Scrolls to fixed resting places, so rows always line up instead of stopping wherever a tile happens to fit. */
    private class Glide extends ScrollView {
        private android.animation.ValueAnimator run;
        private int to;

        Glide() {
            super(HomeActivity.this);
            setVerticalScrollBarEnabled(false);
            setFocusable(false);   // only tiles take focus, never the list itself
            setOverScrollMode(OVER_SCROLL_NEVER);
            setClipChildren(false);
        }

        /** Its own arrow handling drops quick presses while the list is still gliding. */
        @Override public boolean executeKeyEvent(android.view.KeyEvent e) { return false; }
        @Override protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect r) { return 0; }

        void show(View row) {
            int i = rows.indexOfChild(row);
            post(() -> {
                int end = Math.max(0, rows.getHeight() - getHeight()), y = i < 2 ? 0 : Math.min(end, row.getTop() - px(268));
                if (y == to && run != null || y == getScrollY()) return;
                to = y;
                if (run != null) run.cancel();
                run = android.animation.ValueAnimator.ofInt(getScrollY(), y);
                run.setDuration(280);
                run.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
                run.addUpdateListener(a -> scrollTo(0, (int) a.getAnimatedValue()));
                run.start();
            });
        }

        @Override protected void onScrollChanged(int x, int y, int ox, int oy) {
            super.onScrollChanged(x, y, ox, oy);
            float t = Math.min(1, y / (float) px(200));
            dim.setAlpha(t * .8f);
            shade.setAlpha(t);
            if (card != null) { card.setAlpha(Math.max(0, 1 - t * 2)); pill.setAlpha(t); }
            if (rows.getChildCount() > 1) rows.getChildAt(1).invalidate();
        }
    }

    /** Frosted glass: a blurred copy of the picture that stays lined up with the real one behind it. */
    private class Frost extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        private final android.graphics.RectF box = new android.graphics.RectF();
        private final Matrix place = new Matrix();
        private Bitmap last;
        private BitmapShader shader;

        @Override public void draw(Canvas c) {
            box.set(getBounds());
            float half = px(.5f), r = px(26);
            if (blur != null) {
                if (blur != last) shader = new BitmapShader(last = blur, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                View dock = (View) getCallback();
                float s = root.getWidth() / (float) blur.getWidth();
                place.setScale(s, root.getHeight() / (float) blur.getHeight());
                place.postTranslate(-dock.getLeft(), scroll.getScrollY() - dock.getTop());
                shader.setLocalMatrix(place);
                paint.setShader(shader);
                paint.setAlpha(Math.round(255 * (1 - dim.getAlpha())));
                c.drawRoundRect(box, r, r, paint);
                paint.setShader(null);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(GLASS);
            c.drawRoundRect(box, r, r, paint);
            box.inset(half, half);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(half * 2);
            paint.setColor(HAIR);
            c.drawRoundRect(box, r, r, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter f) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /* The shelf: a popular movie fills the screen behind everything. */

    private final ExecutorService artist = Executors.newSingleThreadExecutor();
    private final Runnable next = () -> turn(1);
    private List<Shelf.Film> films;
    private Shelf.Picture now;
    private Bitmap blur;
    private int at = -1;
    private boolean busy;

    private void shelf() {
        LinearLayout l = column();
        l.setPadding(px(EDGE), px(40), 0, 0);
        rows.addView(l, new LinearLayout.LayoutParams(-1, px(342)));
        logo = new ImageView(this);
        logo.setScaleType(ImageView.ScaleType.FIT_START);
        logo.setAdjustViewBounds(true);
        logo.setMaxWidth(px(300));
        logo.setMaxHeight(px(96));
        l.addView(logo, new LinearLayout.LayoutParams(-2, -2));
        title = bold(text("", 0, 0), 38, Color.WHITE);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        l.addView(title, new LinearLayout.LayoutParams(px(460), -2));
        info = text("", 17, 0xD9FFFFFF);
        info.setPadding(0, px(12), 0, px(18));
        l.addView(info);
        watch = bold(text("Watch", 0, 0), 17, Color.WHITE);
        watch.setPadding(px(26), px(9), px(26), px(9));
        watch.setFocusable(true);
        if (Build.VERSION.SDK_INT >= 26) watch.setDefaultFocusHighlightEnabled(false);
        watch.setBackground(shape(0x40FFFFFF, px(24)));
        watch.setOnFocusChangeListener((v, on) -> {
            if (on) scroll.show(l);
            watch.setBackground(shape(on ? Color.WHITE : 0x40FFFFFF, px(24)));
            watch.setTextColor(on ? INK : Color.WHITE);
            v.animate().scaleX(on ? 1.06f : 1).scaleY(on ? 1.06f : 1).setDuration(180);
        });
        watch.setOnKeyListener((v, k, e) -> {   // left and right leaf through the movies
            if (k != android.view.KeyEvent.KEYCODE_DPAD_LEFT && k != android.view.KeyEvent.KEYCODE_DPAD_RIGHT) return false;
            if (e.getAction() == android.view.KeyEvent.ACTION_DOWN) turn(k == android.view.KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
            return true;
        });
        watch.setOnClickListener(v -> {
            if (now != null) go(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("stremio:///detail/movie/" + now.film.id + "/" + now.film.id)).setPackage(RemoteService.STREMIO));
        });
        l.addView(watch, new LinearLayout.LayoutParams(-2, -2));
        caption();
    }

    private void caption() {
        boolean any = now != null;
        logo.setVisibility(any && now.logo != null ? View.VISIBLE : View.GONE);
        title.setVisibility(any && now.logo == null ? View.VISIBLE : View.GONE);
        info.setVisibility(any ? View.VISIBLE : View.GONE);
        watch.setVisibility(any && Apps.installed(this, RemoteService.STREMIO) ? View.VISIBLE : View.GONE);
        if (!any) return;
        logo.setImageBitmap(now.logo);
        logo.setContentDescription(now.film.name);
        title.setText(now.film.name);
        info.setText(now.film.info);
    }

    /** Fetches and shows the next picture. Without internet the plain backdrop simply stays. */
    private void turn(int by) {
        clockwork.removeCallbacks(next);
        if (busy || artist.isShutdown()) return;
        busy = true;
        artist.execute(() -> {
            Shelf.Picture p = null;
            try {
                if (films == null) films = Shelf.films();
                for (int tries = 0; p == null && tries < 4 && !films.isEmpty(); tries++) {
                    at = Math.floorMod(at + by, films.size());
                    try { p = Shelf.picture(films.get(at)); } catch (Exception missing) { }
                }
            } catch (Exception offline) { }
            Shelf.Picture got = p;
            runOnUiThread(() -> {
                busy = false;
                if (isDestroyed()) return;
                if (got != null) reveal(got);
                if (hasWindowFocus() || got == null) clockwork.postDelayed(next, got == null ? 30000 : 15000);
            });
        });
    }

    private void reveal(Shelf.Picture p) {
        back.setImageDrawable(front.getDrawable());
        back.setAlpha(front.getDrawable() == null ? 0f : 1f);
        front.animate().cancel();
        front.setAlpha(0f);
        front.setImageBitmap(p.art);
        front.animate().alpha(1).setDuration(700);
        now = p;
        blur = p.blur;
        caption();
        rows.getChildAt(1).invalidate();
    }

    /* Top right: the time, and the code whenever no phone is connected. */

    private ImageView linked;
    private String cornered = "";

    private void corner() {
        corner = new LinearLayout(this);
        corner.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        p.setMargins(0, px(28), px(EDGE), 0);
        home.addView(corner, p);
        pill = bold(text("", 0, 0), 16, Color.WHITE);
        pill.setPadding(px(16), px(7), px(16), px(7));
        pill.setBackground(glass(px(20)));
        pill.setAlpha(0);
        LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(-2, -2);
        q.setMargins(0, 0, px(10), 0);
        corner.addView(pill, q);
        LinearLayout time = new LinearLayout(this);
        time.setGravity(Gravity.CENTER_VERTICAL);
        time.setPadding(px(16), px(7), px(16), px(7));
        time.setBackground(glass(px(20)));
        TextClock clock = new TextClock(this);
        clock.setFormat12Hour("h:mm a");
        bold(clock, 16, Color.WHITE);
        time.addView(clock);
        linked = new ImageView(this);
        linked.setImageResource(R.drawable.phone);
        linked.setContentDescription("Phone connected");
        LinearLayout.LayoutParams i = new LinearLayout.LayoutParams(px(18), px(18));
        i.setMargins(px(10), 0, 0, 0);
        time.addView(linked, i);
        corner.addView(time);
        card = new FrameLayout(this);
        FrameLayout.LayoutParams c = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        c.setMargins(0, px(76), px(EDGE), 0);
        home.addView(card, c);
    }

    private void code() {
        String ip = RemoteService.address(), key = RemoteService.key(this);
        boolean on = RemoteService.phoneHere();
        String want = on + ip + key;
        if (want.equals(cornered)) return;
        cornered = want;
        linked.setVisibility(on ? View.VISIBLE : View.GONE);
        card.removeAllViews();
        card.setVisibility(on || ip == null ? View.GONE : View.VISIBLE);
        pill.setVisibility(on || ip == null ? View.GONE : View.VISIBLE);
        if (on || ip == null) return;
        String spaced = key.substring(0, 4) + " " + key.substring(4);
        pill.setText("Phone code  " + spaced);
        LinearLayout l = column();
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        l.setPadding(px(12), px(12), px(12), px(12));
        l.setBackground(glass(px(20)));
        View q = qr(ip, key, 112, 10);
        l.addView(q);
        TextView t = text("Scan for the remote", 14, 0xE6FFFFFF);
        t.setPadding(0, px(9), 0, 0);
        t.setGravity(Gravity.CENTER);
        l.addView(t);
        TextView u = bold(text(spaced, 0, 0), 17, Color.WHITE);
        u.setGravity(Gravity.CENTER);
        l.addView(u);
        card.addView(l, new FrameLayout.LayoutParams(-2, -2));
    }

    private View qr(String ip, String key, int size, int radius) {
        boolean[][] q = Qr.encode("http://" + ip + ":" + RemoteService.PORT + "/?k=" + key);
        int n = q.length, dot = px(size) / n, pad = dot * 4;   // whole pixels per square keep the code crisp
        Bitmap b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) b.setPixel(x, y, q[y][x] ? Color.BLACK : Color.WHITE);
        BitmapDrawable d = new BitmapDrawable(getResources(), b);
        d.setFilterBitmap(false);
        d.setAntiAlias(false);
        ImageView v = new ImageView(this);
        v.setImageDrawable(d);
        v.setScaleType(ImageView.ScaleType.FIT_XY);
        v.setPadding(pad, pad, pad, pad);
        v.setBackground(shape(Color.WHITE, px(radius)));
        v.setLayoutParams(new LinearLayout.LayoutParams(dot * n + pad * 2, dot * n + pad * 2));
        return v;
    }

    /* Connecting a phone: welcome, then allow, then done, then home. */

    private final Handler clockwork = new Handler();
    private final Runnable tick = this::step;
    private String screen = "home", drawn = "";
    private boolean byHand;      // opened from the "Phone remote" tile
    private long since;          // when the current screen appeared

    private void remember(String what) { RemoteService.prefs(this).edit().putBoolean(what, true).apply(); }
    private boolean known(String what) { return RemoteService.prefs(this).getBoolean(what, false); }

    private void later() {
        if (screen.equals("welcome")) remember("later"); else remember("ready");
        byHand = false;
        step();
    }

    private void step() {
        clockwork.removeCallbacks(tick);
        String control = RemoteService.control(), was = screen;
        boolean paired = known("paired"), ready = known("ready");
        if (byHand && (ready || !paired)) screen = "welcome";
        else if (!paired) screen = known("later") ? "home" : "welcome";
        else if (ready) screen = "home";
        else if (control.equals("on")) {
            if (was.equals("allow")) screen = "done";
            else if (!was.equals("done") || now() - since > 3500) { screen = "home"; remember("ready"); }
        } else screen = "allow";
        if (!screen.equals(was)) since = now();
        if (!screen.equals("welcome")) byHand = false;

        boolean at = screen.equals("home");
        home.setVisibility(at ? View.VISIBLE : View.GONE);
        setup.setVisibility(at ? View.GONE : View.VISIBLE);
        if (at) { drawn = ""; code(); focusTile(); clockwork.postDelayed(tick, 1500); return; }

        String ip = RemoteService.address();
        // The question sits on top of this screen. Being in front again means it was closed.
        if (control.equals("waiting") && hasWindowFocus() && RemoteService.askedFor() > 3000) control = "closed";
        String want = screen + control + ip + byHand;
        if (!want.equals(drawn)) {
            drawn = want;
            setup.removeAllViews();
            if (screen.equals("welcome")) welcome(ip); else if (screen.equals("allow")) allow(control); else done();
        }
        setup.requestFocus();
        clockwork.postDelayed(tick, 700);
    }

    private static long now() { return android.os.SystemClock.elapsedRealtime(); }

    private static GradientDrawable shape(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        return g;
    }

    private void gap(LinearLayout l, int h) { l.addView(new View(this), new LinearLayout.LayoutParams(1, px(h))); }

    private void welcome(String ip) {
        LinearLayout page = new LinearLayout(this);
        setup.addView(page, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout left = column();
        left.setGravity(Gravity.CENTER_VERTICAL);
        left.setPadding(px(64), 0, px(40), 0);
        page.addView(left, new LinearLayout.LayoutParams(0, -1, 1));
        TextView title = bold(text(ip == null ? "First, connect the TV to Wi-Fi" : "Use your phone\nas the remote", 0, 0), 40, TEXT);
        title.setLineSpacing(0, .95f);
        left.addView(title);
        if (ip == null) {
            gap(left, 16);
            left.addView(text("Your phone and the TV need to be on the same Wi-Fi.", 20, DIM));
            gap(left, 40);
            left.addView(hint("OK", "Open Wi-Fi settings"));
            setup.setOnClickListener(v -> go(new Intent(Settings.ACTION_WIFI_SETTINGS)));
            return;
        }
        gap(left, 28);
        String[] steps = {"Join the same Wi-Fi as the TV", "Point your phone\u2019s camera at the code", "Tap the link that appears"};
        for (int i = 0; i < steps.length; i++) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, px(9), 0, px(9));
            TextView n = bold(text("" + (i + 1), 0, 0), 17, TEXT);
            n.setGravity(Gravity.CENTER);
            n.setBackground(shape(0x33FFFFFF, px(18)));
            row.addView(n, new LinearLayout.LayoutParams(px(36), px(36)));
            TextView t = text(steps[i], 20, TEXT);
            t.setPadding(px(16), 0, 0, 0);
            row.addView(t);
            left.addView(row);
        }
        gap(left, 36);
        left.addView(hint("OK", byHand ? "Go to your apps" : "Do this later"));
        setup.setOnClickListener(v -> later());

        LinearLayout right = column();
        right.setGravity(Gravity.CENTER);
        right.setBackgroundColor(0x1FFFFFFF);
        page.addView(right, new LinearLayout.LayoutParams(px(400), -1));
        String key = RemoteService.key(this);
        right.addView(qr(ip, key, 232, 20));
        gap(right, 24);
        TextView u = text("Or open  " + ip + ":" + RemoteService.PORT, 17, DIM);
        u.setGravity(Gravity.CENTER);
        right.addView(u);
        gap(right, 4);
        TextView c = bold(text("Code  " + key.substring(0, 4) + " " + key.substring(4), 0, 0), 22, TEXT);
        c.setGravity(Gravity.CENTER);
        right.addView(c);
    }

    /** The button to press, drawn as a key, then what it does. */
    private View hint(String button, String what) {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        TextView k = bold(text(button, 0, 0), 14, INK);
        k.setBackground(shape(TEXT, px(8)));
        k.setPadding(px(10), px(4), px(10), px(4));
        l.addView(k);
        TextView t = text(what, 18, TEXT);
        t.setPadding(px(12), 0, px(32), 0);
        l.addView(t);
        return l;
    }

    /** Android's own question appears in the middle, so the words stay at the top and the buttons at the bottom. */
    private void allow(String control) {
        boolean off = control.equals("off"), closed = control.equals("closed");
        LinearLayout top = column();
        top.setGravity(Gravity.CENTER_HORIZONTAL);
        setup.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        top.setPadding(px(48), px(44), px(48), 0);
        TextView t = bold(text(off ? "Turn on the arrow buttons" : closed ? "Let\u2019s try that again" : "Phone connected. One last thing", 0, 0), 34, TEXT);
        t.setGravity(Gravity.CENTER);
        top.addView(t);
        gap(top, 8);
        TextView s = text(off ? "Switch on USB debugging in the TV\u2019s Developer options."
                : closed ? "Choose Ask again. Then tick Always allow and choose Allow."
                : "The TV will ask a question. Tick Always allow, then choose Allow.", 20, control.equals("waiting") ? TEXT : DIM);
        s.setGravity(Gravity.CENTER);
        top.addView(s, new LinearLayout.LayoutParams(px(700), -2));

        if (control.equals("soon") || closed) {   // what to look for, until the real one takes its place
            LinearLayout card = column();
            card.setPadding(px(28), px(24), px(28), px(24));
            card.setBackground(shape(0x26FFFFFF, px(20)));
            LinearLayout one = new LinearLayout(this);
            one.setGravity(Gravity.CENTER_VERTICAL);
            TextView tick = bold(text("\u2713", 0, 0), 16, INK);
            tick.setGravity(Gravity.CENTER);
            tick.setBackground(shape(Color.WHITE, px(5)));
            one.addView(tick, new LinearLayout.LayoutParams(px(26), px(26)));
            TextView a = text("Always allow from this computer", 20, TEXT);
            a.setPadding(px(14), 0, 0, 0);
            one.addView(a);
            card.addView(one);
            gap(card, 20);
            TextView ok = bold(text("Allow", 0, 0), 18, INK);
            ok.setBackground(shape(Color.WHITE, px(10)));
            ok.setPadding(px(24), px(8), px(24), px(8));
            LinearLayout.LayoutParams end = new LinearLayout.LayoutParams(-2, -2);
            end.gravity = Gravity.END;
            card.addView(ok, end);
            setup.addView(card, new FrameLayout.LayoutParams(px(420), -2, Gravity.CENTER));
        }
        setup.setOnClickListener(null);
        if (!off && !closed) return;
        LinearLayout keys = new LinearLayout(this);
        keys.setPadding(px(32), 0, 0, px(52));
        keys.addView(hint("OK", off ? "Open TV settings" : "Ask again"));
        keys.addView(hint("Back", "Do this later"));
        setup.addView(keys, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        setup.setOnClickListener(v -> { if (off) go(new Intent(Settings.ACTION_SETTINGS)); else RemoteService.askAgain(); });
    }

    private void done() {
        LinearLayout l = column();
        l.setGravity(Gravity.CENTER);
        TextView t = bold(text("You\u2019re all set", 0, 0), 44, TEXT);
        t.setGravity(Gravity.CENTER);
        l.addView(t);
        gap(l, 10);
        TextView m = text("Search for a movie on your phone and it opens here.", 22, DIM);
        m.setGravity(Gravity.CENTER);
        l.addView(m);
        setup.addView(l, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        setup.setOnClickListener(v -> { since = 0; step(); });
    }
}
