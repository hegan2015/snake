import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Random;
import javax.imageio.ImageIO;

/**
 * 素材生成器：把蛇与苹果导出成 PNG，供游戏用 {@code ImageIO} 加载。
 *
 * <p>为什么需要它：{@code BoardPanel} 目前用矢量直接画，视觉上是"程序画的"
 * 那种规整感。导入位图素材是换成"美术资源"的唯一路径，而本项目不能联网
 * 下载第三方素材（检索时域名不可达），所以素材只能由代码生成。
 *
 * <p><b>生成器不是"把矢量图截屏"</b>——那样导出的 PNG 和现在看到的完全一样，
 * 换皮没有意义。真正决定观感的是这里的手绘化处理：
 * <ul>
 *   <li>{@link Style#HAND}：轮廓抖动 + 多次重描 + 内部颗粒，模仿马克笔手绘；</li>
 *   <li>{@link Style#PIXEL}：16×16 硬像素，最近邻放大，复古街机；</li>
 *   <li>{@link Style#WATER}：多层半透明同心形状，边缘大抖动，水彩晕染。</li>
 * </ul>
 *
 * <p>运行：{@code java -cp out AssetGen}，输出到 {@code assets/}。
 * 固定随机种子，保证每次生成结果一致（可复现）。
 */
public final class AssetGen {

    /** 单张贴图边长（像素）。游戏里一格约 28px，64 足够 2x 屏清晰。 */
    static final int TILE = 64;

    private AssetGen() {
    }

    enum Style {
        HAND, PIXEL, WATER;

        String dir() {
            return name().toLowerCase();
        }

        String label() {
            switch (this) {
                case HAND: return "A · 手绘马克笔";
                case PIXEL: return "B · 像素街机";
                default: return "C · 水彩晕染";
            }
        }
    }

    public static void main(String[] args) throws Exception {
        for (Style s : Style.values()) {
            writeSet(s);
        }
        writeOverview();
        System.out.println("素材已生成到 assets/");
        for (Style s : Style.values()) {
            File d = new File("assets/" + s.dir());
            File[] fs = d.listFiles();
            System.out.println("  " + s.dir() + "/ : " + (fs == null ? 0 : fs.length) + " 个文件");
        }
        System.out.println("  overview.png : 三种风格总览（先看这张）");
    }

    // ------------------------------------------------------------- 导出

    private static void writeSet(Style style) throws Exception {
        File dir = new File("assets/" + style.dir());
        dir.mkdirs();
        write(style, "head", AssetGen::drawHead);
        write(style, "body", AssetGen::drawBody);
        write(style, "corner", AssetGen::drawCorner);
        write(style, "tail", AssetGen::drawTail);
        write(style, "apple", AssetGen::drawApple);
    }

    private interface Part {
        void draw(Graphics2D g, Style style, Random rnd);
    }

    private static void write(Style style, String name, Part part) throws Exception {
        BufferedImage img = new BufferedImage(TILE, TILE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            // 固定种子：同一个部件每次生成必须完全一致，否则打包后无法复现
            part.draw(g, style, new Random(name.hashCode() * 31L + style.ordinal()));
        } finally {
            g.dispose();
        }
        ImageIO.write(img, "png", new File("assets/" + style.dir() + "/" + name + ".png"));
    }

    // --------------------------------------------------------- 各部件

    /** 头部：朝右。眼睛在右侧，形成明确的行进方向。 */
    private static void drawHead(Graphics2D g, Style style, Random rnd) {
        double cx = TILE / 2.0;
        double cy = TILE / 2.0;
        double r = TILE * 0.40;
        Color fill = new Color(0x4ADE80);
        Color edge = new Color(0x14532D);

        switch (style) {
            case HAND: {
                Shape s = roughCircle(cx, cy, r, rnd, 1.4);
                fillShape(g, s, fill, edge, rnd, 2.0f);
                break;
            }
            case WATER: {
                waterBlob(g, cx, cy, r, fill, rnd);
                break;
            }
            default: {
                pixelCircle(g, cx, cy, r, fill, edge);
                break;
            }
        }

        // 两只眼睛：朝右偏，一眼能看出朝向
        double ex = cx + r * 0.28;
        double eyOff = r * 0.44;
        double eyeR = r * 0.24;
        for (int s2 = -1; s2 <= 1; s2 += 2) {
            double ey = cy + eyOff * s2;
            if (style == Style.PIXEL) {
                g.setColor(new Color(0x0B1220));
                g.fillRect((int) (ex - eyeR), (int) (ey - eyeR),
                        (int) (eyeR * 2), (int) (eyeR * 2));
            } else {
                g.setColor(new Color(0x0B1220));
                g.fill(new Ellipse2D.Double(ex - eyeR, ey - eyeR, eyeR * 2, eyeR * 2));
                g.setColor(Color.WHITE);
                double wr = eyeR * 0.55;
                g.fill(new Ellipse2D.Double(ex - wr + eyeR * 0.2, ey - wr,
                        wr * 2, wr * 2));
            }
        }
    }

    /**
     * 身体：横向带子，上下各留 20% 透明，带宽占格宽 60%。
     *
     * <p><b>为什么不是满格填充</b>：蛇由头/身/弯/尾四种件拼成，它们在格心
     * 必须带宽一致，否则相邻两件接缝处会突然变粗变细。满格填充的 body
     * 与占一半宽度的 corner 无法拼接——这是第一版素材的结构错误。
     * 统一到 60% 带宽后，body/corner/tail 的粗细才连续。
     *
     * <p>代价是相邻两个 body 之间会有 1px 左右的接缝（因为每件上下都透明），
     * 但横向是满宽的，所以沿行进方向不会断。
     */
    private static void drawBody(Graphics2D g, Style style, Random rnd) {
        Color fill = new Color(0x16A34A);
        int bandY = (int) (TILE * BAND_TOP);
        int bandH = (int) (TILE * BAND_H);

        switch (style) {
            case HAND: {
                g.setColor(fill);
                g.fillRect(0, bandY, TILE, bandH);
                grain(g, new Rectangle2D.Double(0, bandY, TILE, bandH), rnd, 0.16, 200);
                // 上下两道略深的手绘描边，让带子有"笔画"的厚度感
                g.setColor(new Color(0x14532D));
                g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new java.awt.geom.Line2D.Double(0, bandY + 0.5, TILE, bandY + 0.5));
                g.draw(new java.awt.geom.Line2D.Double(0, bandY + bandH - 0.5, TILE,
                        bandY + bandH - 0.5));
                break;
            }
            case WATER: {
                g.setColor(fill);
                g.fillRect(0, bandY, TILE, bandH);
                for (int i = 0; i < 40; i++) {
                    int y = bandY + rnd.nextInt(bandH);
                    g.setColor(new Color(255, 255, 255, 6 + rnd.nextInt(10)));
                    g.fillRect(0, y, TILE, 1 + rnd.nextInt(3));
                }
                break;
            }
            default: {
                g.setColor(fill);
                g.fillRect(0, bandY, TILE, bandH);
                g.setColor(new Color(0x22C55E));
                for (int y = bandY; y < bandY + bandH; y += 8) {
                    for (int x = 0; x < TILE; x += 8) {
                        if (rnd.nextInt(3) == 0) {
                            g.fillRect(x + 2, y + 2, 4, 4);
                        }
                    }
                }
                break;
            }
        }
    }

    /** 带宽占格边长的比例。头/身/弯/尾必须共用同一个值。 */
    static final double BAND_H = 0.60;
    static final double BAND_TOP = 0.20;

    /**
     * 拐角：L 形管子，<b>连通左侧与下方</b>，带宽与 body 一致。
     *
     * <p>几何：横臂覆盖左侧整宽、纵臂覆盖下方整高，两者在格的左下角重叠。
     * 于是从左边进来的身体能顺着管子拐向下方，粗细不突变。
     *
     * <p>默认朝向定为「左进下出」只是为了有个基准，四个 L 角彼此是
     * 90° 旋转关系（不需要镜像），所以一张图足以靠旋转覆盖全部四种转弯。
     */
    private static void drawCorner(Graphics2D g, Style style, Random rnd) {
        Color fill = new Color(0x16A34A);
        Color edge = new Color(0x14532D);
        double t = TILE * BAND_TOP;
        double h = TILE * BAND_H;
        double far = TILE * (BAND_TOP + BAND_H);   // 带子的右/下边界

        // 两个矩形并集得到 L 形管子：横臂（从左侧伸入）+ 纵臂（向下伸出）
        java.awt.geom.Area area = new java.awt.geom.Area(
                new Rectangle2D.Double(0, t, far, h));
        area.add(new java.awt.geom.Area(
                new Rectangle2D.Double(t, t, h, TILE - t)));

        switch (style) {
            case HAND: {
                Shape rough2 = rough(area, rnd, 0.8);
                g.setColor(fill);
                g.fill(rough2);
                grain(g, area, rnd, 0.16, 200);
                g.setColor(edge);
                g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND,
                        BasicStroke.JOIN_ROUND));
                g.draw(area);
                break;
            }
            case WATER: {
                for (int i = 5; i >= 1; i--) {
                    g.setColor(withAlpha(fill, 0.20f));
                    g.fill(rough(area, rnd, 1.1));
                }
                break;
            }
            default: {
                g.setColor(fill);
                g.fill(area);
                g.setColor(new Color(0x22C55E));
                for (int i = 0; i < 30; i++) {
                    int x = rnd.nextInt(TILE / 8) * 8;
                    int y = rnd.nextInt(TILE / 8) * 8;
                    g.fillRect(x + 2, y + 2, 4, 4);
                }
                break;
            }
        }
    }

    /**
     * 尾部：尾尖朝左、身体在右，<b>带宽与 body 一致</b>，向右逐渐收到尖端。
     *
     * <p>右边缘的上下界和 body 带子完全对齐，所以接在 body 后面粗细不变；
     * 只有朝尖端方向才收窄。游戏里按实际方向旋转。
     */
    private static void drawTail(Graphics2D g, Style style, Random rnd) {
        Color fill = new Color(0x15803D);
        Color edge = new Color(0x0B3D20);

        double t = TILE * BAND_TOP;
        double b = TILE * (BAND_TOP + BAND_H);

        // 从右边满带宽收到左侧尖端
        Path2D p = new Path2D.Double();
        p.moveTo(TILE, t);
        p.lineTo(TILE, b);
        p.lineTo(0, TILE / 2.0);
        p.closePath();

        switch (style) {
            case HAND: {
                Shape s = rough(p, rnd, 1.2);
                fillShape(g, s, fill, edge, rnd, 1.8f);
                break;
            }
            case WATER: {
                for (int i = 0; i < 6; i++) {
                    g.setColor(withAlpha(fill, 0.20f));
                    Shape s = rough(p, rnd, 1.6);
                    g.fill(s);
                }
                break;
            }
            default: {
                g.setColor(fill);
                g.fill(p);
                g.setColor(edge);
                g.setStroke(new BasicStroke(2f));
                g.draw(p);
                break;
            }
        }
    }

    /** 苹果：带果柄与叶片。不需要拼接，可以完全自由造型。 */
    private static void drawApple(Graphics2D g, Style style, Random rnd) {
        double cx = TILE / 2.0;
        double cy = TILE * 0.55;
        double r = TILE * 0.30;
        Color fill = new Color(0xF43F5E);
        Color edge = new Color(0x7F1D1D);

        // 果柄
        g.setColor(new Color(0x6B4A2F));
        g.setStroke(new BasicStroke(style == Style.PIXEL ? 3f : 2.4f,
                BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new java.awt.geom.Line2D.Double(cx, cy - r * 0.8, cx + r * 0.18, cy - r * 1.5));

        // 叶片
        g.setColor(new Color(0x4ADE80));
        var oldT = g.getTransform();
        g.rotate(Math.toRadians(-30), cx + r * 0.4, cy - r * 1.35);
        g.fill(new Ellipse2D.Double(cx + r * 0.4 - r * 0.34, cy - r * 1.35 - r * 0.16,
                r * 0.68, r * 0.32));
        g.setTransform(oldT);

        switch (style) {
            case HAND: {
                Shape s = roughCircle(cx, cy, r, rnd, 1.3);
                fillShape(g, s, fill, edge, rnd, 2.0f);
                // 手绘高光：一道不规则的短弧
                g.setColor(new Color(255, 255, 255, 150));
                g.setStroke(new BasicStroke(3.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                Path2D hi = new Path2D.Double();
                hi.moveTo(cx - r * 0.55, cy - r * 0.15);
                hi.curveTo(cx - r * 0.6, cy - r * 0.6, cx - r * 0.2, cy - r * 0.7,
                        cx + r * 0.05, cy - r * 0.62);
                g.draw(hi);
                break;
            }
            case WATER: {
                waterBlob(g, cx, cy, r, fill, rnd);
                break;
            }
            default: {
                pixelCircle(g, cx, cy, r, fill, edge);
                // 像素高光：2×2 的白色硬块
                g.setColor(Color.WHITE);
                g.fillRect((int) (cx - r * 0.5), (int) (cy - r * 0.5), 6, 6);
                break;
            }
        }
    }

    // ------------------------------------------------------- 质感工具

    /** 手绘圆：半径逐点抖动，闭合。 */
    private static Shape roughCircle(double cx, double cy, double r, Random rnd, double amp) {
        int n = 28;
        Path2D p = new Path2D.Double();
        for (int i = 0; i <= n; i++) {
            double a = 2 * Math.PI * i / n;
            double rr = r + rnd.nextGaussian() * amp;
            double x = cx + Math.cos(a) * rr;
            double y = cy + Math.sin(a) * rr;
            if (i == 0) {
                p.moveTo(x, y);
            } else {
                p.lineTo(x, y);
            }
        }
        p.closePath();
        return p;
    }

    /** 给任意路径的每个顶点加抖动。 */
    private static Shape rough(Shape base, Random rnd, double amp) {
        var it = base.getPathIterator(null);
        Path2D p = new Path2D.Double();
        double[] c = new double[6];
        while (!it.isDone()) {
            int type = it.currentSegment(c);
            switch (type) {
                case PathIteratorCodes.MOVE: p.moveTo(c[0] + rnd.nextGaussian() * amp, c[1] + rnd.nextGaussian() * amp); break;
                case PathIteratorCodes.LINE: p.lineTo(c[0] + rnd.nextGaussian() * amp, c[1] + rnd.nextGaussian() * amp); break;
                case PathIteratorCodes.CLOSE: p.closePath(); break;
                default: p.lineTo(c[0], c[1]); break;
            }
            it.next();
        }
        return p;
    }

    /** PathIterator 常量别名，避免到处写全限定名。 */
    private static final class PathIteratorCodes {
        static final int MOVE = java.awt.geom.PathIterator.SEG_MOVETO;
        static final int LINE = java.awt.geom.PathIterator.SEG_LINETO;
        static final int CLOSE = java.awt.geom.PathIterator.SEG_CLOSE;
    }

    /**
     * 手绘填充：先按抖动路径填色，再用两条不同偏移的描边勾边。
     * 两条描边略微错位，是"马克笔描了两遍"的关键。
     */
    private static void fillShape(Graphics2D g, Shape s, Color fill, Color edge,
                                  Random rnd, float w) {
        g.setColor(fill);
        g.fill(s);
        grain(g, s, rnd, 0.14, 200);
        g.setColor(edge);
        g.setStroke(new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(s);
        // 第二遍：轻微偏移、半透明，制造描边不齐
        var t = g.getTransform();
        g.translate(rnd.nextGaussian() * 0.9, rnd.nextGaussian() * 0.9);
        g.setColor(withAlpha(edge, 0.45f));
        g.setStroke(new BasicStroke(w * 0.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(rough(s, rnd, 0.7));
        g.setTransform(t);
    }

    /** 水彩：多层同心抖动形状叠加，alpha 递减，边缘自然晕开。 */
    private static void waterBlob(Graphics2D g, double cx, double cy, double r,
                                  Color fill, Random rnd) {
        for (int i = 6; i >= 1; i--) {
            double rr = r * (0.72 + 0.28 * i / 6.0);
            Shape s = roughCircle(cx, cy, rr, rnd, 2.2);
            g.setColor(withAlpha(fill, 0.13f + 0.03f * (6 - i)));
            g.fill(s);
        }
        // 高光
        g.setColor(new Color(255, 255, 255, 70));
        g.fill(roughCircle(cx - r * 0.3, cy - r * 0.3, r * 0.26, rnd, 1.6));
    }

    /** 像素圆：关闭抗锯齿，用矩形近似。 */
    private static void pixelCircle(Graphics2D g, double cx, double cy, double r,
                                    Color fill, Color edge) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        int step = 4;
        for (int y = 0; y < TILE; y += step) {
            for (int x = 0; x < TILE; x += step) {
                double dx = x + step / 2.0 - cx;
                double dy = y + step / 2.0 - cy;
                double d = Math.hypot(dx, dy);
                if (d <= r - step * 0.5) {
                    g.setColor(fill);
                    g.fillRect(x, y, step, step);
                } else if (d <= r + step * 0.5) {
                    g.setColor(edge);
                    g.fillRect(x, y, step, step);
                }
            }
        }
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    }

    /** 颗粒：在形状内撒极低 alpha 的小点，模仿纸/笔的粗糙。 */
    private static void grain(Graphics2D g, Shape clip, Random rnd, double alpha, int count) {
        var old = g.getClip();
        g.clip(clip);
        for (int i = 0; i < count; i++) {
            double x = rnd.nextDouble() * TILE;
            double y = rnd.nextDouble() * TILE;
            boolean dark = rnd.nextBoolean();
            int a = (int) (255 * alpha * rnd.nextDouble());
            g.setColor(dark ? new Color(0, 0, 0, a) : new Color(255, 255, 255, a));
            g.fill(new Ellipse2D.Double(x, y, 1.3, 1.3));
        }
        g.setClip(old);
    }

    private static void grain(Graphics2D g, double w, double h, Random rnd,
                              double alpha, int count) {
        grain(g, new Rectangle2D.Double(0, 0, w, h), rnd, alpha, count);
    }

    private static Color withAlpha(Color c, float a) {
        int alpha = Math.round(Math.max(0f, Math.min(1f, a)) * 255);
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), alpha);
    }

    // ------------------------------------------------------------ 总览

    /**
     * 总览图：三种风格各画一条示例蛇 + 一个苹果，放在与游戏相同的
     * 暖白棋盘背景上。
     *
     * <p>为什么必须带棋盘背景：素材是透明底 PNG，单看一张图很难判断
     * 它贴到实际页面上的观感。这里模拟真实底色的对比度与留白。
     */
    private static void writeOverview() throws Exception {
        int w = 980;
        int h = 620;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            Theme.hint(g);
            g.setColor(new Color(0xF7F5F0));
            g.fillRect(0, 0, w, h);

            g.setColor(new Color(0x1F2933));
            g.setFont(Theme.font(Font.BOLD, 22));
            g.drawString("素材方案对比 · 蛇与苹果", 40, 46);
            g.setColor(new Color(0x8A8578));
            g.setFont(Theme.font(Font.PLAIN, 13));
            g.drawString("下方为实际棋盘底色上的观感（格子边长 44px）。旧图仅示意质感，非最终尺寸。",
                    40, 70);

            int y = 100;
            for (Style s : Style.values()) {
                drawStyleRow(g, s, 40, y, w - 80);
                y += 170;
            }
        } finally {
            g.dispose();
        }
        ImageIO.write(img, "png", new File("assets/overview.png"));
    }

    private static void drawStyleRow(Graphics2D g, Style style, int x, int y, int w) {
        // 标题
        g.setColor(new Color(0x1F2933));
        g.setFont(Theme.font(Font.BOLD, 15));
        g.drawString(style.label(), x, y + 4);

        // 单件大图（放大展示细节）
        String[] names = {"head", "body", "corner", "tail", "apple"};
        int px = x;
        int py = y + 16;
        for (String n : names) {
            try {
                BufferedImage part = ImageIO.read(new File("assets/" + style.dir() + "/" + n + ".png"));
                if (part != null) {
                    g.drawImage(part, px, py, 64, 64, null);
                }
            } catch (Exception ignored) {
                // 缺文件就在图上留白，不中断整张总览
            }
            g.setColor(new Color(0x8A8578));
            g.setFont(Theme.font(Font.PLAIN, 10));
            g.drawString(n, px, py + 78);
            px += 74;
        }

        // 拼接示例：画一条 L 形蛇，验证相邻格是否无缝
        double cell = 44;
        double sx = x + 420;
        double sy = py;
        drawSampleSnake(g, style, sx, sy, cell);
    }

    /**
     * 用素材拼一条 L 形蛇：头 + 2 身 + 弯 + 身 + 尾，旁边放一个苹果。
     *
     * <p>这里刻意<b>调用游戏实际使用的 {@link SpriteSheet}</b>，而不是另写一段
     * 示意代码——否则总览图好看而游戏里错位，是最难查的一类问题。
     */
    private static void drawSampleSnake(Graphics2D g, Style style,
                                        double x0, double y0, double cell) {
        SpriteSheet sheet = SpriteSheet.load(new File("assets/" + style.dir()));
        if (sheet == null || !sheet.isAvailable()) {
            return;
        }

        // 手工构造一条 L 形蛇的格子序列（索引 0 是头）。
        // 朝向按屏幕坐标：y 向下。
        var path = new java.util.ArrayList<SnakeModel.Cell>();
        path.add(new SnakeModel.Cell(0, 0));   // 头
        path.add(new SnakeModel.Cell(1, 0));   // 身
        path.add(new SnakeModel.Cell(2, 0));   // 身
        path.add(new SnakeModel.Cell(3, 0));   // 弯（左进 → 下出）
        path.add(new SnakeModel.Cell(3, 1));   // 身（竖直）
        path.add(new SnakeModel.Cell(3, 2));   // 尾（尖端朝下）

        sheet.paintSnake(g, path, cell, x0, y0);

        // 苹果单独放一格，展示真实尺寸下的相对大小
        sheet.paintApple(g, new SnakeModel.Cell(1, 2), cell, x0, y0);
    }
}
