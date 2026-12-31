package tv.sofa.home;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.json.JSONArray;
import org.json.JSONObject;

/** Popular movies and their artwork, for the top of the home screen. Network calls: never on the main thread. */
class Shelf {
    static class Film { String id, name, info, art, logo; }
    /** Artwork ready to draw: darkened where text and tiles sit, plus a blurred copy for the frosted dock. */
    static class Picture { Film film; Bitmap art, blur, logo; }

    private static final String LIST = "https://v3-cinemeta.strem.io/catalog/movie/top.json";
    private static final int W = 1280, H = 720;
    private static final Map<String, byte[]> kept = new ConcurrentHashMap<>();   // still compressed, so small

    static List<Film> films() throws Exception {
        JSONArray a = new JSONObject(new String(get(LIST, 4 << 20), "UTF-8")).getJSONArray("metas");
        List<Film> out = new ArrayList<>();
        for (int i = 0; i < a.length() && out.size() < 10; i++) {
            JSONObject o = a.getJSONObject(i);
            Film f = new Film();
            f.id = o.optString("id");
            f.name = o.optString("name");
            f.art = o.optString("background");
            f.logo = o.optString("logo");
            if (!f.id.matches("tt\\d{1,12}") || !f.art.startsWith("https://")) continue;
            String year = o.optString("releaseInfo"), stars = o.optString("imdbRating");
            f.info = year + (stars.isEmpty() ? "" : (year.isEmpty() ? "" : "  \u00b7  ") + "IMDb " + stars);
            out.add(f);
        }
        return out;
    }

    static Picture picture(Film f) throws Exception {
        Bitmap raw = decode(f.art, W);
        if (raw == null) throw new IOException("no picture");
        Picture p = new Picture();
        p.film = f;
        p.art = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(p.art);
        // Fill the screen whatever shape the picture has.
        float s = Math.max(W / (float) raw.getWidth(), H / (float) raw.getHeight());
        int w = Math.round(raw.getWidth() * s), h = Math.round(raw.getHeight() * s);
        c.drawBitmap(raw, null, new Rect((W - w) / 2, (H - h) / 2, (W + w) / 2, (H + h) / 2), new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG));
        shade(c, 0, 0, W * .62f, 0, 0xB0000000);
        shade(c, 0, 0, 0, H * .32f, 0x70000000);
        shade(c, 0, H, 0, H * .42f, 0xD8000000);
        p.blur = blur(p.art);
        try { p.logo = trim(decode(f.logo, 800)); } catch (Exception ignored) { }
        if (p.logo != null && !bright(p.logo)) p.logo = null;   // a dark logo would vanish: use the name instead
        return p;
    }

    private static void shade(Canvas c, float x0, float y0, float x1, float y1, int from) {
        Paint p = new Paint(Paint.DITHER_FLAG);
        p.setShader(new LinearGradient(x0, y0, x1, y1, from, from & 0xFFFFFF, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, p);
    }

    private static Bitmap blur(Bitmap b) {
        int w = 80, h = 45, r = 4;
        int[] px = new int[w * h], to = new int[w * h];
        Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(b, 320, 180, true), w, h, true).getPixels(px, 0, w, 0, 0, w, h);
        for (int pass = 0; pass < 4; pass++) {
            boolean across = pass % 2 == 0;
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                int red = 0, green = 0, blue = 0;
                for (int k = -r; k <= r; k++) {
                    int q = across ? px[y * w + Math.max(0, Math.min(w - 1, x + k))] : px[Math.max(0, Math.min(h - 1, y + k)) * w + x];
                    red += q >> 16 & 255; green += q >> 8 & 255; blue += q & 255;
                }
                int n = 2 * r + 1;
                to[y * w + x] = 0xFF000000 | red / n << 16 | green / n << 8 | blue / n;
            }
            int[] t = px; px = to; to = t;
        }
        return Bitmap.createScaledBitmap(Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888), 640, 360, true);
    }

    /** Logos come with uneven empty borders, which would push them out of line with the text. */
    private static Bitmap trim(Bitmap b) {
        if (b == null) return null;
        int w = b.getWidth(), h = b.getHeight(), l = w, t = h, r = -1, m = -1;
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (px[y * w + x] >>> 24 > 24) {
            l = Math.min(l, x); r = Math.max(r, x); t = Math.min(t, y); m = Math.max(m, y);
        }
        return r < l ? null : Bitmap.createBitmap(b, l, t, r - l + 1, m - t + 1);
    }

    private static boolean bright(Bitmap b) {
        Bitmap s = Bitmap.createScaledBitmap(b, 40, 16, true);
        long sum = 0, n = 0;
        for (int y = 0; y < 16; y++) for (int x = 0; x < 40; x++) {
            int p = s.getPixel(x, y);
            if (Color.alpha(p) < 100) continue;
            sum += (Color.red(p) * 3 + Color.green(p) * 6 + Color.blue(p)) / 10;
            n++;
        }
        return n > 0 && sum / n > 90;
    }

    private static Bitmap decode(String url, int want) throws IOException {
        if (!url.startsWith("https://")) return null;
        byte[] b = kept.get(url);
        if (b == null) { b = get(url, 3 << 20); kept.put(url, b); }
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(b, 0, b.length, o);
        o.inJustDecodeBounds = false;
        for (o.inSampleSize = 1; o.outWidth / (o.inSampleSize * 2) >= want; ) o.inSampleSize *= 2;
        return BitmapFactory.decodeByteArray(b, 0, b.length, o);
    }

    private static byte[] get(String url, int max) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            for (int n; (n = in.read(b)) > 0; ) { o.write(b, 0, n); if (o.size() > max) throw new IOException("too big"); }
            return o.toByteArray();
        } finally { c.disconnect(); }
    }
}
