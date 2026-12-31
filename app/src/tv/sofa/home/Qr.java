package tv.sofa.home;

/** QR code, fixed at version 3 / error level L / mask 0: 29x29, up to 53 bytes. Enough for one URL. */
class Qr {
    static final int N = 29;
    private final boolean[][] m = new boolean[N][N], fixed = new boolean[N][N];

    static boolean[][] encode(String s) {
        byte[] t = s.getBytes();
        if (t.length > 53) throw new IllegalArgumentException("too long");
        return new Qr().build(t);
    }

    private void set(int x, int y, boolean v) { m[y][x] = v; fixed[y][x] = true; }

    private void finder(int cx, int cy) {
        for (int dy = -4; dy <= 4; dy++) for (int dx = -4; dx <= 4; dx++) {
            int x = cx + dx, y = cy + dy, d = Math.max(Math.abs(dx), Math.abs(dy));
            if (x >= 0 && y >= 0 && x < N && y < N) set(x, y, d != 2 && d != 4);
        }
    }

    private boolean[][] build(byte[] t) {
        for (int i = 0; i < N; i++) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0); }
        finder(3, 3); finder(N - 4, 3); finder(3, N - 4);
        for (int dy = -2; dy <= 2; dy++) for (int dx = -2; dx <= 2; dx++)
            set(22 + dx, 22 + dy, Math.max(Math.abs(dx), Math.abs(dy)) != 1);
        int f = 0x77C4;   // level L, mask 0
        for (int i = 0; i <= 5; i++) set(8, i, bit(f, i));
        set(8, 7, bit(f, 6)); set(8, 8, bit(f, 7)); set(7, 8, bit(f, 8));
        for (int i = 9; i < 15; i++) set(14 - i, 8, bit(f, i));
        for (int i = 0; i < 8; i++) set(N - 1 - i, 8, bit(f, i));
        for (int i = 8; i < 15; i++) set(8, N - 15 + i, bit(f, i));
        set(8, N - 8, true);

        byte[] d = new byte[70];
        // 4-bit mode, 8-bit length, then the bytes: everything is shifted by half a byte.
        d[0] = (byte) (0x40 | t.length >> 4);
        d[1] = (byte) (t.length << 4);
        for (int i = 0; i < t.length; i++) { d[i + 1] |= (t[i] & 0xff) >> 4; d[i + 2] = (byte) (t[i] << 4); }
        for (int i = t.length + 2, p = 0; i < 55; i++, p++) d[i] = (byte) (p % 2 == 0 ? 0xEC : 0x11);
        ecc(d);

        int i = 0;
        for (int right = N - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int v = 0; v < N; v++) for (int j = 0; j < 2; j++) {
                int x = right - j;
                int y = ((right + 1) & 2) == 0 ? N - 1 - v : v;
                if (fixed[y][x]) continue;
                boolean b = i < 560 && bit(d[i >> 3], 7 - (i & 7));
                i++;
                m[y][x] = b ^ (x + y) % 2 == 0;
            }
        }
        return m;
    }

    private static boolean bit(int v, int i) { return (v >> i & 1) != 0; }

    private static int mul(int a, int b) {
        int z = 0;
        for (int i = 7; i >= 0; i--) { z = z << 1 ^ (z >> 7) * 0x11D; z ^= (b >> i & 1) * a; }
        return z;
    }

    /** Reed-Solomon: 55 data bytes, 15 check bytes. */
    private static void ecc(byte[] d) {
        int[] g = new int[15];
        g[14] = 1;
        for (int i = 0, root = 1; i < 15; i++, root = mul(root, 2))
            for (int j = 0; j < 15; j++) { g[j] = mul(g[j], root); if (j + 1 < 15) g[j] ^= g[j + 1]; }
        int[] r = new int[15];
        for (int i = 0; i < 55; i++) {
            int k = (d[i] & 0xff) ^ r[0];
            System.arraycopy(r, 1, r, 0, 14);
            r[14] = 0;
            for (int j = 0; j < 15; j++) r[j] ^= mul(g[j], k);
        }
        for (int i = 0; i < 15; i++) d[55 + i] = (byte) r[i];
    }
}
