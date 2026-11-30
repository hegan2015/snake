import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Paint;
import java.awt.RenderingHints;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * 视觉常量与小工具。棋盘自绘需要颜色、字体和几个几何辅助方法，集中在这里，
 * 保证 {@code BoardPanel} 里不出现硬编码色值。
 *
 * <p>配色与 FlatLaf Dark 主题同源（slate / cyan / rose 体系）。外壳控件的颜色
 * 由 FlatLaf 的 UIManager 键控制（见 {@link SnakeGame#installLookAndFeel}），
 * 这里只管画布内部的用色。两边刻意用同一套色值，避免"外壳是深蓝、画布是黑"的割裂感。
 *
 * <p><b>E 版（减法）：</b>移除了渐变、发光、暗角所需的工具方法
 * （{@code gradientTo} / {@code glow} / {@code vignette}）以及对应的
 * 颜色常量（{@code SNAKE_TAIL} / {@code SNAKE_GLOW} / {@code FOOD_LIGHT} /
 * {@code FOOD_GLOW} / {@code GRID}）。留下的是"形状与文字"必需的部分——
 * 删掉未使用的方法比留着更能说明这一版到底删了什么。
 */
final class Theme {

    private Theme() {
    }

    /** 窗口 / 画布最底层背景。 */
    static final Color BG = new Color(0x0F172A);
    /** 棋盘外框区域。 */
    static final Color BOARD_BG = new Color(0x131F33);
    /** 棋盘内部（真正的游戏场）。比外框再深一档，形成内嵌层次。 */
    static final Color BOARD_INNER = new Color(0x0B1220);
    static final Color BOARD_BORDER = new Color(0x24334A);

    /** 蛇头：比身体略亮一档，代替原来的三段渐变来区分头尾。 */
    static final Color SNAKE_HEAD = new Color(0x67E8F9);
    static final Color SNAKE_BODY = new Color(0x22D3EE);

    static final Color FOOD = new Color(0xF43F5E);

    /** HUD 统计卡片的底色，比窗口背景亮一档以浮起来。 */
    static final Color CARD = new Color(0x16233A);

    static final Color TEXT = new Color(0xF1F5F9);
    static final Color TEXT_DIM = new Color(0x94A3B8);
    static final Color ACCENT = new Color(0x22D3EE);
    /** 仅用于"完美通关"，全项目唯一的第三种色相。 */
    static final Color SUCCESS = new Color(0x34D399);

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
