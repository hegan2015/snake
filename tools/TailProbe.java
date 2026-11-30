import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * 一次性探针：核对 assets/ 下每套素材是否满足 SpriteSheet 的朝向约定。
 *
 * 约定（见 SpriteSheet 类注释）：
 *   head   面朝右      → 眼睛/尖角在右半
 *   body   连左右      → 水平带，纵向中间集中、横向铺满
 *   corner 连左与下    → 左上角与右下角缺块
 *   tail   尖端朝左    → 每列不透明像素从左端细到右端粗
 *
 * 不属于游戏代码，不进 src，不参与编译。
 */
public class TailProbe {
    public static void main(String[] args) throws Exception {
        String[] styles = {"hand", "pixel", "water"};
        String[] parts = {"head", "body", "corner", "tail"};
        for (String style : styles) {
            System.out.println("=== " + style + " ===");
            for (String name : parts) {
                File f = new File("assets/" + style + "/" + name + ".png");
                BufferedImage img = ImageIO.read(f);
                if (img == null) {
                    System.out.println("  " + name + ": 读取失败");
                    continue;
                }
                int w = img.getWidth(), h = img.getHeight();
                int left = 0, right = 0, top = 0, bottom = 0;
                int[] col = new int[w];
                int[] row = new int[h];
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        if ((img.getRGB(x, y) >>> 24) > 8) {
                            col[x]++;
                            row[y]++;
                            if (x < w / 2) left++; else right++;
                            if (y < h / 2) top++; else bottom++;
                        }
                    }
                }
                System.out.printf("  %-6s L/R=%-11s T/B=%-11s %s%n",
                        name, left + "/" + right, top + "/" + bottom,
                        verdict(name, img, col, row));
            }
        }
    }

    /** 只做粗判：给出可人工复核的结论，不假装是断言。 */
    private static String verdict(String name, BufferedImage img, int[] col, int[] row) {
        int w = img.getWidth(), h = img.getHeight();
        switch (name) {
            case "tail": {
                // 尖端一侧每列像素少。比较首 8 列与末 8 列的平均值
                double a = avg(col, 0, 8), b = avg(col, w - 8, w);
                return a < b ? "尖端朝左 ✓" : "尖端朝右 ✗";
            }
            case "body": {
                // 水平带：中段行像素多，上下边缘行少
                double mid = avg(row, h / 2 - 8, h / 2 + 8);
                double edge = (avg(row, 0, 4) + avg(row, h - 4, h)) / 2;
                return mid > edge * 1.5 ? "水平带 ✓" : "非水平带 ✗（可能是竖直）";
            }
            case "corner": {
                boolean tl = col[1] > 0 && row[1] > 0;
                boolean br = col[w - 2] > 0 && row[h - 2] > 0;
                if (tl && br) return "左上+右下都有内容 ✗（不像 L 形）";
                if (!tl && !br) return "缺左上与右下 ✓（连左+下）";
                return "缺块分布异常，需人工看图";
            }
            default: {
                // head：眼睛是深色像素。取亮度低于阈值的像素的 x 重心，
                // 重心偏右说明眼睛在右侧 → 面朝右
                double sumX = 0, n = 0;
                int threshold = 110;   // 0..255 亮度下限，过滤掉浅色蛇身
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        int argb = img.getRGB(x, y);
                        if ((argb >>> 24) <= 8) continue;
                        int lum = (int) (0.299 * ((argb >> 16) & 0xFF)
                                + 0.587 * ((argb >> 8) & 0xFF)
                                + 0.114 * (argb & 0xFF));
                        if (lum < threshold) {
                            sumX += x;
                            n++;
                        }
                    }
                }
                if (n == 0) return "未检出深色像素（阈值 " + threshold + "）";
                double centroid = sumX / n;
                return String.format("深色重心 x=%.1f/%d %s (深色像素 %d)",
                        centroid, w, centroid > w / 2.0 ? "偏右 ✓" : "偏左 ✗", (int) n);
            }
        }
    }

    private static double avg(int[] v, int from, int to) {
        double s = 0;
        for (int i = from; i < to; i++) s += v[i];
        return s / Math.max(1, to - from);
    }
}
