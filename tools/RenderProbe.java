import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * 一次性探针：证明 BoardPanel 真的在画素材，而不是还在走矢量路径。
 *
 * 做法：同一局面渲染两次（矢量 / 素材），逐像素比较。
 * 若两次输出完全相同，说明 setSprite 没接上——这正是"蛇长相没变"的症状。
 *
 * 不属于游戏代码，不进 src，不参与编译。
 */
public class RenderProbe {
    public static void main(String[] args) throws Exception {
        SnakeModel model = new SnakeModel(20, 20);
        BoardPanel board = new BoardPanel(model);
        board.setSize(620, 620);
        board.setPhase(SnakeGame.Phase.RUNNING);

        BufferedImage vector = render(board);
        ImageIO.write(vector, "png", new File("assets/_probe-vector.png"));

        String[] styles = {"hand", "pixel", "water"};
        int vectorInk = inkOf(vector, 0xFFFFFFFF);
        System.out.println("矢量: 非空白像素 " + vectorInk);

        for (String style : styles) {
            board.setSprite(SpriteSheet.load(new File("assets/" + style)));
            BufferedImage img = render(board);
            ImageIO.write(img, "png", new File("assets/_probe-" + style + ".png"));
            int diff = countDiff(vector, img);
            int ink = inkOf(img, 0xFFFFFFFF);
            System.out.printf("%-6s 与矢量差异像素=%d  非空白像素=%d  %s%n",
                    style, diff, ink, diff > 500 ? "已生效 ✓" : "⚠ 几乎没变，可能没接上");
        }

        // 素材模式内部也要能区分：三套风格两两不同
        BufferedImage a = renderWith(model, "hand");
        BufferedImage b = renderWith(model, "pixel");
        System.out.println("hand vs pixel 差异像素=" + countDiff(a, b)
                + (countDiff(a, b) > 500 ? " 三套素材确实不同 ✓" : " ⚠ 三套看起来一样"));

        // 关键复核：素材必须真的覆盖蛇格，而不是只画了个小点。
        // 若素材没接上或缩放错，蛇格内着色面积会明显小于矢量模式。
        System.out.println("蛇格着色覆盖（格内非底色像素占比）:");
        for (SnakeModel.Cell c : model.body()) {
            System.out.printf("  (%2d,%2d) 矢量=%.1f%%  素材=%.1f%%%n",
                    c.x(), c.y(), coverage(vector, c), coverage(a, c));
        }
    }

    /** 某格内非白色像素的占比。格心与格宽按 BoardPanel 的布局公式复算。 */
    private static double coverage(BufferedImage img, SnakeModel.Cell c) {
        double pad = 16;
        double side = Math.max(160, Math.min(620 - pad * 2, 620 - pad * 2));
        double cell = side / 20;
        double boardSide = cell * 20;
        double boardX = (620 - boardSide) / 2;
        double boardY = (620 - boardSide) / 2;
        int x0 = (int) Math.round(boardX + c.x() * cell);
        int y0 = (int) Math.round(boardY + c.y() * cell);
        int size = Math.max(1, (int) Math.round(cell));
        int ink = 0, total = 0;
        for (int y = y0; y < y0 + size && y < img.getHeight(); y++) {
            for (int x = x0; x < x0 + size && x < img.getWidth(); x++) {
                total++;
                int rgb = img.getRGB(x, y) & 0xFFFFFF;
                // 棋盘底色是纯白，明显偏离白即视为"上了色"
                if ((rgb >> 16 & 0xFF) < 245 || (rgb >> 8 & 0xFF) < 245
                        || (rgb & 0xFF) < 245) {
                    ink++;
                }
            }
        }
        return total == 0 ? 0 : 100.0 * ink / total;
    }

    private static BufferedImage renderWith(SnakeModel model, String style) throws Exception {
        BoardPanel board = new BoardPanel(model);
        board.setSize(620, 620);
        board.setPhase(SnakeGame.Phase.RUNNING);
        board.setSprite(SpriteSheet.load(new File("assets/" + style)));
        return render(board);
    }

    private static BufferedImage render(BoardPanel board) {
        BufferedImage img = new BufferedImage(620, 620, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            board.paint(g);
        } finally {
            g.dispose();
        }
        return img;
    }

    /** 统计与给定底色不同的像素数，用来确认"画了东西"。 */
    private static int inkOf(BufferedImage img, int bg) {
        int n = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if ((img.getRGB(x, y) & 0xFFFFFF) != (bg & 0xFFFFFF)) n++;
            }
        }
        return n;
    }

    private static int countDiff(BufferedImage a, BufferedImage b) {
        int n = 0;
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) n++;
            }
        }
        return n;
    }
}
