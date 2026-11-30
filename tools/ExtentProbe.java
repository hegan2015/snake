import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * 一次性探针：量每张贴图的不透明内容边界。
 *
 * 为什么重要：贴图按"一格"大小平铺。若内容只占 tile 中间的 52px（tile 64px），
 * 相邻两格的图形之间就会出现 12px 的透明缝，蛇看起来是一串断开的珠子，
 * 而不是 SpriteSheet 要求的"连续管状"。
 *
 * 不属于游戏代码，不进 src，不参与编译。
 */
public class ExtentProbe {
    public static void main(String[] args) throws Exception {
        for (String style : new String[]{"hand", "pixel", "water"}) {
            System.out.println("=== " + style + " ===");
            for (String name : new String[]{"head", "body", "corner", "tail", "apple"}) {
                BufferedImage img = ImageIO.read(new File("assets/" + style + "/" + name + ".png"));
                int w = img.getWidth(), h = img.getHeight();
                int minX = w, maxX = -1, minY = h, maxY = -1;
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        if ((img.getRGB(x, y) >>> 24) > 8) {
                            if (x < minX) minX = x;
                            if (x > maxX) maxX = x;
                            if (y < minY) minY = y;
                            if (y > maxY) maxY = y;
                        }
                    }
                }
                if (maxX < 0) {
                    System.out.println("  " + name + ": 全透明！");
                    continue;
                }
                System.out.printf("  %-6s x[%2d..%2d] y[%2d..%2d]  占幅 %dx%d / %d  贴边=%s%n",
                        name, minX, maxX, minY, maxY, maxX - minX + 1, maxY - minY + 1, w,
                        (minX <= 1 || maxX >= w - 2) ? "是" : "否（平铺会留缝）");
            }
        }
    }
}
