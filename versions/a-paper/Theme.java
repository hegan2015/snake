import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.LinearGradientPaint;
import java.awt.MultipleGradientPaint;
import java.awt.Paint;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * 视觉常量与小工具：明色极简（纸面）。
 *
 * <p><b>A 版设计基调：</b>暖白纸面 + 单一墨色 + 一个赤陶强调色。
 * 不发光、不渐变、不画网格、不画暗角——层次全部由<i>留白</i>和
 * <i>1px 细描边</i>建立，而不是靠明暗对比。这是与前一版（深色霓虹）
 * 完全相反的一套语言：那一版靠"发光"突出重点，这一版靠"只有重点才不是白的"。
 *
 * <p>为什么强调色从青色换成赤陶（{@code #E5573F}）：暖白底上青色显得发脏、
 * 像未加载完的占位图；赤陶在暖白上既有足够识别度，又不刺眼，且和墨色蛇
 * 形成"冷墨 / 暖陶"的清晰对置——食物永远是画面里唯一暖色，扫一眼就能定位。
 *
 * <p>外壳与画布共用这套常量（见 {@link SnakeGame#installLookAndFeel}），
 * 所以这里新增了按钮与遮罩相关的色值，避免 {@code SnakeGame} 里出现硬编码。
 */
final class Theme {

    private Theme() {
    }

    /** 窗口最底层：暖白，不是纯白（纯白会让描边显得脏）。 */
    static final Color BG = new Color(0xF7F5F0);
    /** 棋盘外的过渡区，与窗口同色，靠描边与留白分隔。 */
    static final Color BOARD_BG = new Color(0xF7F5F0);
    /** 棋盘内部：用纯白压出"纸面上一块更亮的场"。 */
    static final Color BOARD_INNER = new Color(0xFFFFFF);
    /** 棋盘 1px 细描边。这一版唯一的"边界"表达。 */
    static final Color BOARD_BORDER = new Color(0xE8E4DC);

    /**
     * 蛇：绿色系三段渐变（头亮 → 身 → 尾深）。
     *
     * <p>为什么靠明度而不是靠色相区分头尾：整条蛇必须读作"同一只生物"，
     * 色相一变就成了两种东西。所以三个值都是 green 色相，只拉开明度——
     * 头 {@code #4ADE80}（亮）→ 身 {@code #16A34A}（中）→ 尾 {@code #15803D}（深）。
     * 明度跨度足够，加上头部半径更大、尾部锥形收窄，头尾一眼可分。
     *
     * <p>为什么比青色版更深：暖白底 {@code #F7F5F0} 上浅色对比不足。
     * 这一版蛇身更细，细线需要更高的对比度才有存在感——
     * {@code #16A34A} 与暖白的对比度约 3:1，刚够一条线"立住"。
     */
    static final Color SNAKE_HEAD = new Color(0x4ADE80);
    static final Color SNAKE_BODY = new Color(0x16A34A);
    static final Color SNAKE_TAIL = new Color(0x15803D);
    /** 蛇身外柔边与头部光晕的基色。 */
    static final Color SNAKE_GLOW = new Color(0x4ADE80);
    /**
     * 眼睛的深色部分（眼窝底 + 瞳孔）。
     *
     * <p>第一版直接用 {@code BOARD_INNER} 当眼睛底色，前提是"棋盘底色是深的"。
     * 现在棋盘是纯白，沿用旧写法会让瞳孔变成白色、眼睛整个消失，
     * 所以独立出一个固定的深色常量，与背景色无关。
     */
    static final Color SNAKE_EYE_DARK = new Color(0x0B1220);

    /** 食物：第一版玫红苹果。果身、受光面、外发光三色。 */
    static final Color FOOD = new Color(0xF43F5E);
    /** 果身受光面的亮色，用于苹果的果肩渐变与高光。 */
    static final Color FOOD_LIGHT = new Color(0xFB7185);
    static final Color FOOD_GLOW = new Color(0xF43F5E);

    /** HUD 统计卡片：白卡浮在暖白页面上，仅靠描边与 1px 层次区分。 */
    static final Color CARD = new Color(0xFFFFFF);

    static final Color TEXT = new Color(0x1F2933);
    static final Color TEXT_DIM = new Color(0x8A8578);
    /** 强调色：与食物同色，避免"按钮一个红、食物另一个红"。 */
    static final Color ACCENT = new Color(0xF43F5E);
    /** 仅用于"完美通关"，全项目唯一的第三种色相。 */
    static final Color SUCCESS = new Color(0x6B8E5A);

    /** 次级按钮：白底 + 描边，不用填充色，避免按钮比内容更抢眼。 */
    static final Color BUTTON_BG = new Color(0xFFFFFF);
    static final Color BUTTON_HOVER = new Color(0xF0EDE6);
    /** 强调色填充上的文字：白字在赤陶上对比度足够。 */
    static final Color ON_ACCENT = new Color(0xFFFFFF);

    /** 非运行态遮罩：暖白半透明，让棋盘"淡出"而不是"压黑"。 */
    static final Color OVERLAY = new Color(0xF7F5F0);

    // ------------------------------------------------------------------ 字体

    /**
     * 中文字体优先级。硬编码单个字体名在缺字体的机器上会被静默替换，
     * 中文可能渲染成方块且没有任何报错，所以运行时探测。
     */
    private static final String CJK = pickFont(
            "PingFang SC", "Microsoft YaHei", "Noto Sans CJK SC",
            "Source Han Sans SC", "Hiragino Sans GB", "SansSerif");

    static Font font(int style, float size) {
        return new Font(CJK, style, 1).deriveFont(style, size);
    }

    private static String pickFont(String... names) {
        // 用 HashSet 而不是 Set.of：字体名列表理论上可能重复，Set.of 遇重复会抛异常
        Set<String> available = new HashSet<>(Arrays.asList(
                java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
                        .getAvailableFontFamilyNames()));
        for (String n : names) {
            if (available.contains(n)) {
                return n;
            }
        }
        return Font.SANS_SERIF;
    }

    // ------------------------------------------------------------ 绘制工具

    /** 统一的抗锯齿设置。所有自绘入口第一件事就是调它。 */
    static void hint(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        // PURE：不把线条吸附到整数像素，否则圆角边缘会出现 1px 的软硬不均
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    }

    /** 圆角矩形路径，半径夹到短边一半以内，防止大圆角画变形。 */
    static RoundRectangle2D round(double x, double y, double w, double h, double r) {
        double rr = Math.max(0, Math.min(r, Math.min(w, h) / 2));
        return new RoundRectangle2D.Double(x, y, w, h, rr * 2, rr * 2);
    }

    static void fillRound(Graphics2D g, double x, double y, double w, double h,
                          double r, Paint p) {
        g.setPaint(p);
        g.fill(round(x, y, w, h, r));
    }

    static void strokeRound(Graphics2D g, double x, double y, double w, double h,
                            double r, Color c, float width) {
        g.setColor(c);
        g.setStroke(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(round(x, y, w, h, r));
    }

    /**
     * 从 (x1,y1) 到 (x2,y2) 的三段线性渐变，用于"头亮尾暗"。
     * 两点重合时退化为纯色——LinearGradientPaint 要求起点终点不同。
     */
    static Paint gradientTo(Color a, Color b, Color c,
                            double x1, double y1, double x2, double y2) {
        if (Math.abs(x1 - x2) < 0.01 && Math.abs(y1 - y2) < 0.01) {
            return b;
        }
        return new LinearGradientPaint(
                new Point2D.Double(x1, y1), new Point2D.Double(x2, y2),
                new float[]{0f, 0.45f, 1f}, new Color[]{a, b, c},
                MultipleGradientPaint.CycleMethod.NO_CYCLE);
    }

    /**
     * 径向发光：中心最亮，边缘完全透明。
     *
     * <p>在暖白底上，半透明彩色叠加出来的是"柔和光晕"而不是"发光"——
     * 白底没有可被照亮的暗部。所以这里的 alpha 比深色版低一档，
     * 否则会在白纸上糊出一圈脏色。
     */
    static Paint glow(double cx, double cy, double radius, Color color) {
        return new RadialGradientPaint(
                new Point2D.Double(cx, cy), (float) Math.max(radius, 0.01),
                new float[]{0f, 0.55f, 1f},
                new Color[]{
                        withAlpha(color, 0.26f),
                        withAlpha(color, 0.09f),
                        withAlpha(color, 0f)});
    }

    static Color withAlpha(Color c, float a) {
        int alpha = Math.round(Math.max(0f, Math.min(1f, a)) * 255);
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), alpha);
    }

    /**
     * 居中绘制文字，返回文字宽度。
     *
     * <p>垂直方向用 {@code cy - 高度/2 + ascent}，而不是把 cy 当基线：
     * 后者会让文字整体偏上约 ascent/2，在大字号标题上肉眼可见。
     */
    static int textCenter(Graphics2D g, String s, double cx, double cy) {
        var fm = g.getFontMetrics();
        Rectangle2D b = fm.getStringBounds(s, g);
        float x = (float) (cx - b.getWidth() / 2);
        float y = (float) (cy - b.getHeight() / 2 + fm.getAscent());
        g.drawString(s, x, y);
        return (int) Math.ceil(b.getWidth());
    }
}
