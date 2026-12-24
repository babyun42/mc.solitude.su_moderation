package su.solitude.moderation;

/** Local review hints for a 64x64 skin after Minecraft's legacy skin conversion. */
final class SkinDetector {
    enum Finding {
        NONE(null), SYMBOL("возможная нацистская символика"), RUNES("возможные нацистские руны"),
        DRAWING("18+ · возможные непристойные органы или рисунок");

        final String reason;
        Finding(String reason) { this.reason = reason; }
    }

    private record Pattern(Finding kind, int tolerance, int width, int... rows) {}

    // Both orientations and contrast polarities are compared. Small motifs require an exact match.
    private static final Pattern[] SYMBOLS = {
            new Pattern(Finding.SYMBOL, 0, 5, 0b10111, 0b10100, 0b11111, 0b00101, 0b11101),
            new Pattern(Finding.SYMBOL, 0, 6, 0b101111, 0b101000, 0b111111, 0b000101, 0b000101, 0b111101),
            new Pattern(Finding.SYMBOL, 1, 7, 0b1001111, 0b1001000, 0b1001000, 0b1111111, 0b0001001, 0b0001001, 0b1111001),
            new Pattern(Finding.SYMBOL, 2, 8, 0b11011111, 0b11011111, 0b11011000, 0b11111111,
                    0b11111111, 0b00011011, 0b11111011, 0b11111011),
            new Pattern(Finding.SYMBOL, 0, 7, 0b0010000, 0b0100010, 0b0010101, 0b0001000, 0b1010100, 0b0100010, 0b0000100),
            new Pattern(Finding.RUNES, 0, 7, 0b0010001, 0b0100010, 0b1000100, 0b1110111, 0b0010001, 0b0100010, 0b1000100),
            new Pattern(Finding.RUNES, 1, 8, 0b00110011, 0b01100110, 0b11001100, 0b11101110, 0b01100110, 0b11001100, 0b10001000)
    };

    record Analysis(Finding finding, int[] visible) {
        // Compare the rendered surfaces, ignoring unused UV space and covered pixels.
        boolean similarTo(Analysis allowed) {
            if (finding != allowed.finding) return false;
            if (visible.length != allowed.visible.length) return false;
            int total = 0, changed = 0;
            for (int i = 0; i < visible.length; i++) {
                int a = visible[i], b = allowed.visible[i];
                int delta = Math.abs(red(a) - red(b)) + Math.abs(green(a) - green(b)) + Math.abs(blue(a) - blue(b));
                total += delta;
                if (total > visible.length * 12 || delta > 72 && ++changed > 6) return false;
            }
            return true;
        }
    }

    static Analysis analyze(int[] pixels, boolean slim) {
        int arm = slim ? 3 : 4;
        // Wrap the sleeves, but never search across unrelated rectangles in the UV atlas.
        int[][][] areas = {body(pixels, false), body(pixels, true), part(pixels, 8, 8, 32, 0, 8, 8),
                part(pixels, 40, 20, 0, 16, 8 + 2 * arm, 12), part(pixels, 32, 52, 16, 0, 8 + 2 * arm, 12),
                part(pixels, 0, 8, 32, 0, 8, 8), part(pixels, 16, 8, 32, 0, 8, 8),
                part(pixels, 24, 8, 32, 0, 8, 8), part(pixels, 8, 0, 32, 0, 8, 8)};
        int size = 0;
        for (int[][] area : areas) size += area.length * area[0].length;
        int[] visible = new int[size];
        int offset = 0;
        for (int[][] area : areas) {
            for (int[] row : area) {
                System.arraycopy(row, 0, visible, offset, row.length);
                offset += row.length;
            }
        }
        return new Analysis(inspect(areas, arm), visible);
    }

    private static Finding inspect(int[][][] areas, int arm) {
        int[][] front = areas[0], back = areas[1], face = areas[2], right = areas[3], left = areas[4];
        for (int[][] area : areas) {
            Finding symbol = symbol(area);
            if (symbol != Finding.NONE) return symbol;
        }
        if (drawing(front) || drawing(back) || drawing(face)) return Finding.DRAWING;

        return Finding.NONE;
    }

    private static int[][] body(int[] pixels, boolean back) {
        int[][] body = new int[24][8];
        copy(pixels, body, 0, 0, back ? 32 : 20, 20, 0, 16, 8, 12);
        copy(pixels, body, back ? 4 : 0, 12, back ? 12 : 4, 20, 0, 16, 4, 12);
        copy(pixels, body, back ? 0 : 4, 12, back ? 28 : 20, 52, -16, 0, 4, 12);
        return body;
    }

    private static int[][] part(int[] pixels, int u, int v, int du, int dv, int w, int h) {
        int[][] result = new int[h][w];
        copy(pixels, result, 0, 0, u, v, du, dv, w, h);
        return result;
    }

    private static void copy(int[] pixels, int[][] out, int x, int y, int u, int v, int du, int dv, int w, int h) {
        for (int row = 0; row < h; row++) {
            for (int column = 0; column < w; column++) {
                int index = (v + row) * 64 + u + column;
                int base = pixels[index], outer = pixels[index + dv * 64 + du];
                int alpha = outer >>> 24;
                out[y + row][x + column] = alpha == 0 ? base : alpha == 255 ? outer
                        : net.minecraft.util.ARGB.srgbLerp(alpha / 255f, base, outer) | 0xff000000;
            }
        }
    }

    private static Finding symbol(int[][] area) {
        int[] bits = new int[area.length];
        for (int threshold : new int[]{64, 128, 192}) {
            for (int y = 0; y < area.length; y++) {
                int row = 0;
                for (int pixel : area[y]) {
                    int light = (red(pixel) * 3 + green(pixel) * 6 + blue(pixel)) / 10;
                    row = (row << 1) | (light >= threshold ? 1 : 0);
                }
                bits[y] = row;
            }
            for (Pattern pattern : SYMBOLS) {
                int w = pattern.width;
                int mask = (1 << w) - 1;
                for (int y = 0; y + pattern.rows.length <= bits.length; y++) {
                    for (int x = 0; x + w <= area[0].length; x++) {
                        int first = (bits[y] >> x) & mask;
                        if (first == 0 || first == mask) continue;
                        if (matches(bits, x, y, mask, pattern)) return pattern.kind;
                    }
                }
            }
        }
        return Finding.NONE;
    }

    private static boolean matches(int[] bits, int x, int y, int mask, Pattern pattern) {
        int normal = 0, inverse = 0, mirrored = 0, reversed = 0;
        for (int i = 0; i < pattern.rows.length; i++) {
            int row = (bits[y + i] >> x) & mask;
            int expected = pattern.rows[i];
            int reverse = Integer.reverse(expected) >>> (32 - pattern.width);
            normal += Integer.bitCount(row ^ expected);
            inverse += Integer.bitCount(row ^ expected ^ mask);
            mirrored += Integer.bitCount(row ^ reverse);
            reversed += Integer.bitCount(row ^ reverse ^ mask);
            if (Math.min(Math.min(normal, inverse), Math.min(mirrored, reversed)) > pattern.tolerance) return false;
        }
        return true;
    }

    private static boolean skin(int pixel) {
        int r = red(pixel), g = green(pixel), b = blue(pixel);
        return (pixel >>> 24) >= 128 && r >= 65 && g >= 34 && b >= 20 && r >= g + 6 && r >= b + 12
                && g >= b - 8 && g - b <= 65 && g * 100 >= r * 49 && b * 100 >= r * 29;
    }

    // Require a continuous narrow centre, clear margins, paired lobes and a closed tip.
    private static boolean drawing(int[][] area) {
        int[] rows = new int[area.length];
        for (int y = 0; y < area.length; y++) {
            for (int pixel : area[y]) {
                int r = red(pixel), g = green(pixel), b = blue(pixel);
                boolean pink = r > 165 && g >= 100 && b > g && b < r && r - g >= 24;
                rows[y] = (rows[y] << 1) | (skin(pixel) || pink ? 1 : 0);
            }
        }
        for (int y = 0; y < rows.length; y++) {
            for (int direction : new int[]{1, -1}) {
                if (y + direction * 5 < 0 || y + direction * 5 >= rows.length) continue;
                if (rows[y] != 0x66 && rows[y] != 0x7e) continue;
                if (rows[y + direction] != 0x7e || (y > 0 && y + 1 < rows.length && rows[y - direction] != 0)) continue;
                int length = 2;
                while (length <= 9 && y + direction * length >= 0 && y + direction * length < rows.length) {
                    int row = rows[y + direction * length];
                    if (row == 0 && length >= 5) return true;
                    if (row != 0x18) break;
                    length++;
                }
            }
        }
        return false;
    }

    private static int red(int pixel) { return pixel >> 16 & 255; }
    private static int green(int pixel) { return pixel >> 8 & 255; }
    private static int blue(int pixel) { return pixel & 255; }
    private SkinDetector() {}
}
