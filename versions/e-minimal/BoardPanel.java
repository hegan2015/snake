import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.util.List;
import javax.swing.JPanel;

/**
 * 棋盘画布。只做一件事：把 {@link SnakeModel} 的当前状态画出来。
 *
 * <p>为什么棋盘必须自绘而不用控件：蛇、食物、网格都是"连续图形"，
 * 用 JLabel 拼装既无意义也无法做到管状蛇身。商业级 LAF 解决的是
 * <b>控件观感</b>（按钮、输入框、工具栏），游戏场面本来就得自己画。
 *
 * <p>本类<b>不含</b>游戏状态机，也不含计时器。状态由 {@link SnakeGame} 持有，
 * 这里只读不写——保证"规则与推进"集中在一处。
 */
final class BoardPanel extends JPanel {

    private final SnakeModel model;

    /** 外部状态，用于决定要不要画遮罩。由 SnakeGame 维护。 */
    private SnakeGame.Phase phase = SnakeGame.Phase.READY;
    /** 遮罩淡入进度 0..1。 */
    private double overlayAlpha;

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
     * 由主循环每帧调用，推进遮罩淡入。
     *
     * <p>E 版（减法）移除了食物脉冲与涟漪动画，此方法只保留遮罩过渡，
     * 接口保留是因为 {@link SnakeGame} 的帧循环与它耦合。
     */
    void animate(double dtMs) {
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

    private void paintBoard(Graphics2D g) {
        g.setColor(Theme.BOARD_BG);
        g.fillRect(0, 0, getWidth(), getHeight());

        // 棋盘底色略深一档，形成"面板里嵌了一块场"的层次
        g.setColor(Theme.BOARD_INNER);
        g.fill(Theme.round(boardX, boardY, boardSide, boardSide, 14));
        Theme.strokeRound(g, boardX, boardY, boardSide, boardSide, 14, Theme.BOARD_BORDER, 1f);
    }

    private double cx(SnakeModel.Cell c) {
        return boardX + (c.x() + 0.5) * cell;
    }

    private double cy(SnakeModel.Cell c) {
        return boardY + (c.y() + 0.5) * cell;
    }

    /**
     * 蛇身画成连续管：中心点连线 + 圆头 stroke。
     * 逐格画方块会露出格与格之间的接缝，观感廉价。
     *
     * <p>尾部做<i>锥形收窄</i>：从倒数第 4 节开始往前，线宽从满宽线性收到约 35%，
     * 末端用圆头封口，看起来是自然收尖的尾巴而不是一根被剪断的管子。
     * 收窄只影响最后几节，蛇短于此长度时整条保持满宽。
     *
     * <p>E 版（减法）要点：<b>去掉了一切发光与渐变</b>。原来有外层辉光、
     * 头→身→尾三段渐变、节段高光环三样装饰；现在只用两个平涂色——
     * 身体 {@link Theme#SNAKE_BODY}、头部 {@link Theme#SNAKE_HEAD} 一个圆。
     * 保留锥形尾是因为它属于<i>形态</i>而非装饰，删了尾端会像被剪断。
     */
    private void paintSnake(Graphics2D g) {
        List<SnakeModel.Cell> body = model.body();
        if (body.isEmpty()) {
            return;
        }
        double width = cell * 0.78;

        if (body.size() == 1) {
            // 单点路径 stroke 什么都不画，必须单独处理
            SnakeModel.Cell only = body.get(0);
            g.setColor(Theme.SNAKE_HEAD);
            g.fill(new Ellipse2D.Double(cx(only) - width / 2.0, cy(only) - width / 2.0,
                    width, width));
            paintHead(g, only);
            return;
        }

        SnakeModel.Cell head = body.get(0);

        // 主体：分段 stroke。每段单独设线宽，尾部才能逐节收细。
        int n = body.size();
        int taperFrom = Math.max(1, n - 4);   // 从倒数第 4 节开始收窄
        g.setColor(Theme.SNAKE_BODY);
        for (int i = 0; i < n - 1; i++) {
            float w0 = (float) (width * taperScale(i, n, taperFrom));
            float w1 = (float) (width * taperScale(i + 1, n, taperFrom));

            g.setStroke(new BasicStroke(w0, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            SnakeModel.Cell a = body.get(i);
            SnakeModel.Cell b = body.get(i + 1);
            g.draw(new Line2D.Double(cx(a), cy(a), cx(b), cy(b)));

            // 相邻段之间补一个小圆，消除不同线宽交接处的台阶
            if (Math.abs(w0 - w1) > 0.8) {
                g.fill(new Ellipse2D.Double(cx(b) - w1 / 2.0, cy(b) - w1 / 2.0, w1, w1));
            }
        }

        // 头部略亮：在头格盖一个亮色圆，代替原来的三段渐变
        g.setColor(Theme.SNAKE_HEAD);
        g.fill(new Ellipse2D.Double(cx(head) - width / 2.0, cy(head) - width / 2.0,
                width, width));

        paintHead(g, head);
    }

    /**
     * 某一段的宽度系数。头部到 {@code taperFrom} 之间是 1.0（满宽），
     * 之后线性收到 0.34，让尾巴尖而不至于细成一条线。
     */
    private double taperScale(int index, int n, int taperFrom) {
        if (index < taperFrom) {
            return 1.0;
        }
        int span = Math.max(1, n - 1 - taperFrom);
        double k = (double) (index - taperFrom) / span;
        return 1.0 - 0.66 * Math.min(1.0, k);
    }

    /** 朝向前方的双眼。眼睛跟随实际朝向，不跟随待生效方向。 */
    private void paintHead(Graphics2D g, SnakeModel.Cell head) {
        double hx = cx(head);
        double hy = cy(head);

        SnakeModel.Dir d = model.dir();
        double fx = d.dx;
        double fy = d.dy;
        double px = -fy;
        double py = fx;
        double eyeR = Math.max(1.5, cell * 0.11);
        double back = cell * 0.05;
        double side = cell * 0.19;

        for (int s = -1; s <= 1; s += 2) {
            double ex = hx + fx * back + px * side * s;
            double ey = hy + fy * back + py * side * s;
            g.setColor(Theme.BOARD_INNER);
            g.fill(new Ellipse2D.Double(ex - eyeR, ey - eyeR, eyeR * 2, eyeR * 2));
            g.setColor(Color.WHITE);
            double wr = eyeR * 0.62;
            g.fill(new Ellipse2D.Double(ex - wr, ey - wr, wr * 2, wr * 2));
            g.setColor(Theme.BOARD_INNER);
            double pr = eyeR * 0.30;
            g.fill(new Ellipse2D.Double(ex + fx * eyeR * 0.30 - pr,
                    ey + fy * eyeR * 0.30 - pr, pr * 2, pr * 2));
        }
    }

    /**
     * 食物：纯色苹果轮廓。
     *
     * <p>E 版（减法）删掉了外发光、果肩渐变与左上高光点，只留<b>形状语义</b>：
     * 果柄 + 叶片 + 扁圆果身。形状不是装饰——它让"要吃的目标"一眼可辨，
     * 而不像一个指示灯。
     */
    private void paintFood(Graphics2D g) {
        SnakeModel.Cell f = model.food();
        if (f == null) {
            return;   // 棋盘填满时没有食物
        }
        double x = cx(f);
        double y = cy(f);
        double r = cell * 0.29;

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

        // 果身：略扁的椭圆，平涂单色
        g.setColor(Theme.FOOD);
        g.fill(new Ellipse2D.Double(x - r, y - r * 0.92, r * 2, r * 1.84));
    }

    /** 非运行态画遮罩。只压暗棋盘区域，HUD 与工具栏保持可读。 */
    private void paintOverlay(Graphics2D g) {
        if (phase == SnakeGame.Phase.RUNNING) {
            return;
        }
        float a = (float) Math.min(1, overlayAlpha);

        g.setColor(Theme.withAlpha(Theme.BOARD_INNER, 0.78f * a));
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
