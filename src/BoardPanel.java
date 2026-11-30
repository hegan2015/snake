import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Paint;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.util.List;
import javax.swing.JPanel;

/**
 * 棋盘画布。只做一件事：把 {@link SnakeModel} 的当前状态画出来。
 *
 * <p>为什么棋盘必须自绘而不用控件：蛇、食物都是"连续图形"，
 * 用 JLabel 拼装既无意义也无法控制节段之间的间隙与圆角。
 * 商业级 LAF 解决的是<b>控件观感</b>（按钮、输入框、工具栏），
 * 游戏场面本来就得自己画。
 *
 * <p>本类<b>不含</b>游戏状态机，也不含计时器。状态由 {@link SnakeGame} 持有，
 * 这里只读不写——保证"规则与推进"集中在一处。
 */
final class BoardPanel extends JPanel {

    private final SnakeModel model;

    /**
     * 当前素材集。为 null 表示走矢量绘制。
     *
     * <p>矢量路径<b>必须保留</b>：素材目录缺失、读图失败、或玩家选了「矢量」时
     * 都靠它兜底。删掉就等于"没有 assets 游戏就打不开"。
     */
    private SpriteSheet sheet;

    /** 外部状态，用于决定要不要画遮罩。由 SnakeGame 维护。 */
    private SnakeGame.Phase phase = SnakeGame.Phase.READY;
    /** 遮罩淡入进度 0..1。 */
    private double overlayAlpha;
    /** 动画计时，驱动食物脉动。 */
    private double timeMs;

    // 每帧布局结果
    private double boardX, boardY, boardSide, cell;

    BoardPanel(SnakeModel model) {
        this.model = model;
        setOpaque(true);
        setBackground(Theme.BOARD_BG);
        setPreferredSize(new Dimension(620, 620));
        setMinimumSize(new Dimension(320, 320));
    }

    void setPhase(SnakeGame.Phase p) {
        this.phase = p;
        this.overlayAlpha = 0;   // 状态切换时遮罩重新淡入
    }

    /**
     * 切换素材集。传 null 退回矢量绘制。
     *
     * <p>立刻 {@code repaint()}：切换发生在暂停/就绪态也要马上看到效果，
     * 否则玩家会以为按钮没反应。
     */
    void setSprite(SpriteSheet s) {
        this.sheet = s;
        repaint();
    }

    /**
     * 由主循环每帧调用，推进动画时间与遮罩淡入。
     *
     * <p>{@code timeMs} 只服务食物的呼吸脉冲。画布本身（网格、暗角）保持静止，
     * 动的东西只有蛇、苹果的轻微缩放。
     */
    void animate(double dtMs) {
        timeMs += dtMs;
        if (phase != SnakeGame.Phase.RUNNING && overlayAlpha < 1) {
            overlayAlpha = Math.min(1, overlayAlpha + dtMs / 180.0);
        }
    }

    @Override
    protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        Graphics2D g = (Graphics2D) g0.create();
        try {
            Theme.hint(g);
            computeLayout();
            paintBoard(g);
            paintFood(g);
            paintSnake(g);
            paintOverlay(g);
        } finally {
            g.dispose();
        }
    }

    /** 按短边等比算格子大小，棋盘居中。 */
    private void computeLayout() {
        int w = getWidth();
        int h = getHeight();
        double pad = 16;
        double side = Math.max(160, Math.min(w - pad * 2, h - pad * 2));
        cell = side / model.cols();
        boardSide = cell * model.cols();
        boardX = (w - boardSide) / 2;
        boardY = (h - boardSide) / 2;
    }

    /**
     * 棋盘：暖白页面上浮一块纯白 + 1px 细描边。
     *
     * <p><b>A 版不画网格。</b>网格的作用是"帮玩家数格子"，但深色版里它是
     * 靠低 alpha 才不刺眼；放到白底上，任何可见的网格线都会立刻变成表格。
     * 极简风格里宁可玩家数不清格子，也不要一条抢戏的线。
     */
    private void paintBoard(Graphics2D g) {
        g.setColor(Theme.BOARD_BG);
        g.fillRect(0, 0, getWidth(), getHeight());

        g.setColor(Theme.BOARD_INNER);
        g.fill(Theme.round(boardX, boardY, boardSide, boardSide, 14));
        // 描边内缩半像素，让 1px 线正好落在像素中心，避免糊成 2px 灰边
        Theme.strokeRound(g, boardX + 0.5, boardY + 0.5,
                boardSide - 1, boardSide - 1, 14, Theme.BOARD_BORDER, 1f);
    }

    private double cx(SnakeModel.Cell c) {
        return boardX + (c.x() + 0.5) * cell;
    }

    private double cy(SnakeModel.Cell c) {
        return boardY + (c.y() + 0.5) * cell;
    }

    /**
     * 蛇身画成连续管：中心点连线 + 圆头 stroke。逐格画方块会露出格与格之间的
     * 接缝，观感廉价。
     *
     * <p><b>一是蛇身细</b>：线宽取格宽的 0.52（原来 0.78）。细管让画面透气，
     * 也让蛇在棋盘上留下更多留白——粗管会把格子填满，像一整条色带。
     *
     * <p><b>二是头尾分明</b>，靠三重视觉差建立，不单靠颜色：
     * <ol>
     *   <li>头部半径比身体半径大一圈（约 1.24 倍），形成"头大身细"的轮廓；</li>
     *   <li>头部是正圆，尾端是收窄的圆头；</li>
     *   <li>头亮尾深的三段明度渐变，配合两只眼睛指向行进方向。</li>
     * </ol>
     *
     * <p>尾部从倒数第 4 节开始锥形收窄到 22%（比粗管版的 34% 更尖）——
     * 细管若收得不够尖，尾巴会看起来像"被截断"而不是"收尖"。
     */
    private void paintSnake(Graphics2D g) {
        List<SnakeModel.Cell> body = model.body();
        if (body.isEmpty()) {
            return;
        }
        // 有素材就用素材拼接，整条蛇交给 SpriteSheet；否则继续往下走矢量路径
        if (sheet != null && sheet.isAvailable()) {
            sheet.paintSnake(g, body, cell, boardX, boardY);
            return;
        }
        double width = cell * 0.52;    // 比初版细：初版是 0.78
        double headR = cell * 0.33;    // 头部半径，大于 width/2 = cell*0.26

        if (body.size() == 1) {
            // 单点路径 stroke 什么都不画，必须单独处理
            SnakeModel.Cell only = body.get(0);
            g.setColor(Theme.SNAKE_HEAD);
            g.fill(new Ellipse2D.Double(cx(only) - headR, cy(only) - headR,
                    headR * 2, headR * 2));
            paintEyes(g, only, headR);
            return;
        }

        SnakeModel.Cell head = body.get(0);
        SnakeModel.Cell tail = body.get(body.size() - 1);

        // 外层：加宽的半透明管线垫底，给细管一圈柔和的边。
        // 细管的柔边不能太宽，否则"细"会糊成"粗且脏"，所以只放大到 1.45 倍。
        Paint glowPaint = Theme.gradientTo(
                Theme.withAlpha(Theme.SNAKE_GLOW, 0.26f),
                Theme.withAlpha(Theme.SNAKE_GLOW, 0.16f),
                Theme.withAlpha(Theme.SNAKE_GLOW, 0.00f),
                cx(head), cy(head), cx(tail), cy(tail));
        g.setPaint(glowPaint);
        g.setStroke(new BasicStroke((float) (width * 1.45), BasicStroke.CAP_ROUND,
                BasicStroke.JOIN_ROUND));
        g.draw(polyline(body));

        // 主体：分段 stroke。每段单独设线宽与颜色，尾部因此能逐节收细、
        // 颜色也能逐节过渡，比一次整条 stroke 的观感细腻得多。
        int n = body.size();
        int taperFrom = Math.max(1, n - 4);   // 从倒数第 4 节开始收窄
        for (int i = 0; i < n - 1; i++) {
            double t0 = (double) i / Math.max(1, n - 1);
            double t1 = (double) (i + 1) / Math.max(1, n - 1);

            float w0 = (float) (width * taperScale(i, n, taperFrom));
            float w1 = (float) (width * taperScale(i + 1, n, taperFrom));

            g.setColor(lerpColor(Theme.SNAKE_HEAD, Theme.SNAKE_BODY, Theme.SNAKE_TAIL, t0));
            g.setStroke(new BasicStroke(w0, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            SnakeModel.Cell a = body.get(i);
            SnakeModel.Cell b = body.get(i + 1);
            g.draw(new Line2D.Double(cx(a), cy(a), cx(b), cy(b)));

            // 相邻段之间补一个小圆，消除不同线宽交接处的台阶
            if (Math.abs(w0 - w1) > 0.8) {
                g.setColor(lerpColor(Theme.SNAKE_HEAD, Theme.SNAKE_BODY, Theme.SNAKE_TAIL, t1));
                g.fill(new Ellipse2D.Double(cx(b) - w1 / 2.0, cy(b) - w1 / 2.0, w1, w1));
            }
        }

        paintSegments(g, body, width);

        // 头部的绘制顺序必须是：光晕 → 头圆 → 眼睛。
        // 光晕若压在头圆之上，会把亮绿的头冲淡，头反而不像"头"。
        double glowR = headR * 2.6;
        double hx = cx(head);
        double hy = cy(head);
        g.setPaint(Theme.glow(hx, hy, glowR, Theme.SNAKE_GLOW));
        g.fill(new Ellipse2D.Double(hx - glowR, hy - glowR, glowR * 2, glowR * 2));

        // 头部圆：比身体粗一圈，压在所有身体段之上。
        // 不加这一步，头身同宽，"蛇头在哪"就只能靠形状猜。
        g.setColor(Theme.SNAKE_HEAD);
        g.fill(new Ellipse2D.Double(hx - headR, hy - headR, headR * 2, headR * 2));

        paintEyes(g, head, headR);
    }

    /** 把蛇身各段中心连成一条折线路径。 */
    private Path2D polyline(List<SnakeModel.Cell> body) {
        Path2D path = new Path2D.Double();
        path.moveTo(cx(body.get(0)), cy(body.get(0)));
        for (int i = 1; i < body.size(); i++) {
            path.lineTo(cx(body.get(i)), cy(body.get(i)));
        }
        return path;
    }

    /**
     * 某一段的宽度系数。头部到 {@code taperFrom} 之间是 1.0（满宽），
     * 之后线性收到 0.22。
     *
     * <p>收到 0.22 而不是初版的 0.34：细管本身只有格宽的一半左右，
     * 若只收到 34%，尾巴末端仍有格宽的 18%，看起来像"突然被截断"。
     * 收到 22% 才真正形成渐细的尖端。
     */
    private double taperScale(int index, int n, int taperFrom) {
        if (index < taperFrom) {
            return 1.0;
        }
        int span = Math.max(1, n - 1 - taperFrom);
        double k = (double) (index - taperFrom) / span;
        return 1.0 - 0.78 * Math.min(1.0, k);
    }

    /** 三段色标插值：t=0 取 head，t=0.45 取 body，t=1 取 tail。 */
    private static Color lerpColor(Color head, Color body, Color tail, double t) {
        if (t <= 0.45) {
            return mix(head, body, t / 0.45);
        }
        return mix(body, tail, (t - 0.45) / 0.55);
    }

    private static Color mix(Color a, Color b, double k) {
        double f = Math.max(0, Math.min(1, k));
        return new Color(
                (int) Math.round(a.getRed() + (b.getRed() - a.getRed()) * f),
                (int) Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * f),
                (int) Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * f));
    }

    /**
     * 节段高光：每隔一节在格心点一个小圆点，颜色比所在段略亮。
     *
     * <p>作用是把"速度感"视觉化——玩家能一眼数出蛇在移动，
     * 否则一条均匀管子在快速移动时看起来像在滑动而不是在爬行。
     *
     * <p>暖白底上把 alpha 从 0.22 压到 0.16：白色高光在白底上几乎不可见，
     * 真正起作用的是它挖出的"环"形——环内填回段色，形成明暗交替的节律。
     */
    private void paintSegments(Graphics2D g, List<SnakeModel.Cell> body, double width) {
        int n = body.size();
        for (int i = 1; i < n - 1; i += 2) {
            double t = (double) i / Math.max(1, n - 1);
            SnakeModel.Cell c = body.get(i);
            Color base = lerpColor(Theme.SNAKE_HEAD, Theme.SNAKE_BODY, Theme.SNAKE_TAIL, t);
            double r = Math.max(1.0, width * 0.17);
            g.setColor(Theme.withAlpha(Color.WHITE, 0.16f));
            g.fill(new Ellipse2D.Double(cx(c) - r, cy(c) - r, r * 2, r * 2));
            // 用底色画出中心，形成"环"而不是实心点，避免和蛇头的眼睛混淆
            double ir = r * 0.55;
            g.setColor(base);
            g.fill(new Ellipse2D.Double(cx(c) - ir, cy(c) - ir, ir * 2, ir * 2));
        }
    }

    /**
     * 双眼：朝向前方，跟随实际朝向而不跟着待生效方向转。
     *
     * <p>眼睛三层：深色眼窝 → 白色眼白 → 深色瞳孔。深色用
     * {@link Theme#SNAKE_EYE_DARK} 而不是棋盘底色——暖白棋盘上
     * 若用底色当瞳孔，瞳孔会变成白色，眼睛整个糊掉。
     *
     * <p>尺寸按 {@code headR} 等比缩放，而不是写死 {@code cell} 的比例：
     * 头部半径将来再调，眼睛会自己跟着变，不需要两处同步改。
     */
    private void paintEyes(Graphics2D g, SnakeModel.Cell head, double headR) {
        double hx = cx(head);
        double hy = cy(head);

        SnakeModel.Dir d = model.dir();
        double fx = d.dx;
        double fy = d.dy;
        double px = -fy;
        double py = fx;
        // 眼睛按头半径比例取，约占据头部 1/3 宽度
        double eyeR = Math.max(1.5, headR * 0.34);
        double back = headR * 0.10;
        double side = headR * 0.52;

        for (int s = -1; s <= 1; s += 2) {
            double ex = hx + fx * back + px * side * s;
            double ey = hy + fy * back + py * side * s;
            g.setColor(Theme.SNAKE_EYE_DARK);
            g.fill(new Ellipse2D.Double(ex - eyeR, ey - eyeR, eyeR * 2, eyeR * 2));
            g.setColor(Color.WHITE);
            double wr = eyeR * 0.62;
            g.fill(new Ellipse2D.Double(ex - wr, ey - wr, wr * 2, wr * 2));
            g.setColor(Theme.SNAKE_EYE_DARK);
            double pr = eyeR * 0.30;
            g.fill(new Ellipse2D.Double(ex + fx * eyeR * 0.30 - pr,
                    ey + fy * eyeR * 0.30 - pr, pr * 2, pr * 2));
        }
    }

    /**
     * 食物：苹果造型。
     *
     * <p>纯圆在白底上容易被看成"某个标记"；加上果柄和叶片后，形状语义立刻明确，
     * 画面也更像"游戏"而不是"数据可视化"。
     *
     * <p>果身不是正圆而是略扁，并叠一层从果肩向下淡出的高光，
     * 制造"圆球受光"的体感。外发光在暖白底上收得很低（见 {@link Theme#glow}），
     * 只当作果身与白纸之间的一层过渡。
     */
    private void paintFood(Graphics2D g) {
        SnakeModel.Cell f = model.food();
        if (f == null) {
            return;   // 棋盘填满时没有食物
        }
        double x = cx(f);
        double y = cy(f);
        double pulse = 1 + 0.06 * Math.sin(timeMs / 280.0);
        double r = cell * 0.29 * pulse;

        // 外发光：呼吸感的主要来源。素材模式也保留这一层，
        // 因为贴图本身不脉动，只靠缩放会显得太硬。
        double glowR = cell * 1.30;
        g.setPaint(Theme.glow(x, y, glowR, Theme.FOOD_GLOW));
        g.fill(new Ellipse2D.Double(x - glowR, y - glowR, glowR * 2, glowR * 2));

        if (sheet != null && sheet.isAvailable()) {
            // 贴图缩放宽一点（1.16 倍格宽）：素材留白比矢量圆多，
            // 按原格宽画会在棋盘上显得偏小
            sheet.paintApple(g, f, cell, boardX, boardY, 1.16 * pulse);
            return;
        }

        // 果柄：从果顶向左上斜出的一条短线
        g.setColor(new Color(0x6B4A2F));
        g.setStroke(new BasicStroke((float) Math.max(1.2, cell * 0.055),
                BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(x, y - r * 0.82, x + r * 0.20, y - r * 1.42));

        // 叶片：柄顶端一个小的旋转椭圆
        var oldT = g.getTransform();
        g.setColor(new Color(0x4ADE80));
        g.rotate(Math.toRadians(-32), x + r * 0.30, y - r * 1.32);
        double lw = r * 0.62;
        double lh = r * 0.30;
        g.fill(new Ellipse2D.Double(x + r * 0.30 - lw / 2, y - r * 1.32 - lh / 2, lw, lh));
        g.setTransform(oldT);

        // 果身：略扁的椭圆
        g.setColor(Theme.FOOD);
        g.fill(new Ellipse2D.Double(x - r, y - r * 0.92, r * 2, r * 1.84));
        // 果肩高光：上半部一层更亮的弧形
        g.setPaint(Theme.gradientTo(
                Theme.FOOD_LIGHT, Theme.withAlpha(Theme.FOOD_LIGHT, 0.0f),
                Theme.withAlpha(Theme.FOOD, 0.0f),
                x, y - r * 0.9, x, y + r * 0.2));
        g.fill(new Ellipse2D.Double(x - r * 0.92, y - r * 0.86, r * 1.84, r * 1.7));

        // 左上高光点
        double hr = r * 0.26;
        g.setColor(new Color(255, 255, 255, 165));
        g.fill(new Ellipse2D.Double(x - r * 0.42 - hr, y - r * 0.40 - hr, hr * 2, hr * 2));
    }

    /**
     * 非运行态遮罩：暖白半透明，让棋盘"淡出"而不是"压黑"。
     *
     * <p>深色版用压黑遮罩是唯一选择；明色版里压黑会瞬间破坏纸面感，
     * 所以改用与页面同色的高不透明度覆盖——棋盘still 在上层，但已经退到背景，
     * 文字用墨色直接写，不需要额外的对比度处理。
     */
    private void paintOverlay(Graphics2D g) {
        if (phase == SnakeGame.Phase.RUNNING) {
            return;
        }
        float a = (float) Math.min(1, overlayAlpha);

        g.setColor(Theme.withAlpha(Theme.OVERLAY, 0.90f * a));
        g.fill(Theme.round(boardX, boardY, boardSide, boardSide, 14));

        String title;
        String hint;
        Color accent;
        switch (phase) {
            case READY -> {
                title = "准备好了吗";
                hint = "按空格或点击「开始」";
                accent = Theme.ACCENT;
            }
            case PAUSED -> {
                title = "已暂停";
                hint = "按空格继续";
                accent = Theme.ACCENT;
            }
            default -> {
                if (model.isWon()) {
                    title = "完美通关";
                    hint = "整个棋盘都填满了";
                    accent = Theme.SUCCESS;
                } else {
                    title = "游戏结束";
                    hint = "得分 " + model.score() + " · 按空格再来一局";
                    accent = Theme.FOOD;
                }
            }
        }

        double midX = boardX + boardSide / 2;
        double midY = boardY + boardSide / 2;
        // 淡入时轻微上浮，140ms 的位移比纯淡入更有质感
        double rise = (1 - a) * 12;

        g.setColor(Theme.withAlpha(Theme.TEXT, a));
        g.setFont(Theme.font(Font.BOLD, Math.max(18f, (float) (boardSide * 0.055))));
        Theme.textCenter(g, title, midX, midY - 18 + rise);

        g.setColor(Theme.withAlpha(accent, a));
        g.setFont(Theme.font(Font.PLAIN, Math.max(11f, (float) (boardSide * 0.030))));
        Theme.textCenter(g, hint, midX, midY + 26 + rise);
    }
}
