import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Checks synthetic detached Android renders. Ignore variable clock text and font antialiasing. */
class SplitVisualCheck {
    private final BufferedImage screen;
    private final double scale;

    SplitVisualCheck(File file, int width) throws Exception {
        screen = ImageIO.read(file);
        scale = width / 1920.0;
        check(screen != null && screen.getWidth() == (int)(1768 * scale)
            && screen.getHeight() == (int)(761 * scale), "unexpected stage dimensions");
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    private int channel(int x, int y) {
        return (screen.getRGB((int)(x * scale), (int)(y * scale)) >> 16) & 255;
    }

    private int ink(int x, int y, int right, int bottom) {
        int pixels = 0;
        for (int yy = y; yy < bottom; yy++)
            for (int xx = x; xx < right; xx++)
                if (channel(xx, yy) > 130) pixels++;
        return pixels;
    }

    void verify() {
        check(ink(0, 20, 630, 73) > 500, "missing heading");
        check(ink(641, 30, 680, 580) == 0, "elements crossing the central gutter");
        check(ink(700, 310, 1510, 460) > 2000, "missing feature title");
        check(ink(0, 595, 1766, 609) == 0, "shortcut strip overlaps content");
        for (int i = 0; i < 4; i++) {
            int y = 90 + i * 128;
            String row = "row " + (i + 1);
            check(channel(92, y + 54) == 48, row + " thumbnail moved");
            check(ink(197, y, 211, y + 107) == 0, row + " thumbnail gutter collapsed");
            check(ink(217, y, 625, y + 46) > 240, row + " missing title");
            check(ink(217, y + 50, 410, y + 86) > 80, row + " missing provider");
            check(ink(500, y + 50, 633, y + 86) > 60, row + " missing episode");
            int filled = 0;
            for (int x = 217; x < 633; x++) {
                if (ink(x, y + 94, x + 1, y + 102) > 0) filled++;
            }
            check(Math.abs(filled - 416 * 0.08 * (i + 2)) < 8, row + " progress width " + filled);
            check(ink(0, y + 110, 632, y + 125) == 0, row + " overlaps the next row");
        }
        for (int i = 0; i < 3; i++) {
            int x = i * 597;
            check(ink(x + 24, 662, x + 64, 716) > 25, "missing shortcut glyph " + i);
            check(ink(x + 68, 651, x + 450, 726) > 200, "missing shortcut label " + i);
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Pass the directory of Split PNGs");
        for (int width : new int[]{1280, 1920}) {
            new SplitVisualCheck(new File(args[0], "split-" + width + ".png"), width).verify();
            System.out.println("PASS Split render " + width);
        }
    }
}
