import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * 位图素材的加载与拼接渲染。
 *
 * <p>存在理由：蛇是<b>可变长度连续体</b>（3 节到 400 节），没有任何一张图能覆盖，
 * 只能用「头 / 身 / 弯 / 尾」四类小图按格子拼接。拼接规则（谁该画弯、该转多少度）
 * 是全项目最容易写错、也最难靠眼睛发现的地方——两个格子用了同一个朝向看起来
 * 只是一格歪了，不盯着看根本注意不到。所以这段逻辑独立成类，由自测直接覆盖。
 *
 * <p><b>素材约定</b>（改了图就必须同步改这里，否则整个画面会错位）：
 * <table border="1">
 *   <caption>各部件的默认朝向</caption>
 *   <tr><th>部件</th><th>默认朝向</th></tr>
 *   <tr><td>{@code head}</td><td>面朝右（+x）</td></tr>
 *   <tr><td>{@code body}</td><td>连左右（水平带子）</td></tr>
 *   <tr><td>{@code corner}</td><td>连<b>左</b>与<b>下</b>（L 形）</td></tr>
 *   <tr><td>{@code tail}</td><td>尖端朝左，身体在右</td></tr>
 * </table>
 *
 * <p>四个 L 角彼此是 90° 旋转关系（不需要镜像），所以一张 {@code corner}
 * 足以覆盖全部四种转弯。
 *
 * <p><b>降级</b>：素材不存在时 {@link #isAvailable()} 返回 false，
 * 调用方应退回矢量绘制。这样删掉 assets 目录游戏仍能玩，只是回到代码画的样式。
 */
final class SpriteSheet {

    private final BufferedImage head;
    private final BufferedImage body;
    private final BufferedImage corner;
    private final BufferedImage tail;
    private final BufferedImage apple;

    private SpriteSheet(BufferedImage head, BufferedImage body, BufferedImage corner,
                        BufferedImage tail, BufferedImage apple) {
        this.head = head;
        this.body = body;
        this.corner = corner;
        this.tail = tail;
        this.apple = apple;
    }

    /**
     * 从目录加载素材。任何一个文件缺失或读失败都返回 null——
     * 拼图缺一张会让蛇身出现整格空洞，比整体退回矢量更难排查，
     * 所以采取「全有或全无」。
     */
    static SpriteSheet load(File dir) {
        if (dir == null || !dir.isDirectory()) {
            return null;
        }
        try {
            BufferedImage h = ImageIO.read(new File(dir, "head.png"));
            BufferedImage b = ImageIO.read(new File(dir, "body.png"));
            BufferedImage c = ImageIO.read(new File(dir, "corner.png"));
            BufferedImage t = ImageIO.read(new File(dir, "tail.png"));
            BufferedImage a = ImageIO.read(new File(dir, "apple.png"));
            if (h == null || b == null || c == null || t == null || a == null) {
                return null;
            }
            return new SpriteSheet(h, b, c, t, a);
        } catch (IOException e) {
            // 读不到就当没有素材：游戏仍可用矢量模式运行，不该因此启动失败
            return null;
        }
    }

    boolean isAvailable() {
        return head != null;
    }

    // --------------------------------------------------------- 拼接渲染

    /**
     * 逐格拼出整条蛇。
     *
     * <p>每格的部件与旋转由它和前后邻居的相对位置决定：
     * <ul>
     *   <li>第 0 节是头，朝向由「头 → 第 1 节」的方向反推；</li>
     *   <li>最后一节是尾，连接方向指向倒数第 2 节；</li>
     *   <li>中间各节：前后邻居若在相反方向 → 直线用 {@code body}；
     *       否则是转弯，用 {@code corner}。</li>
     * </ul>
     *
     * @param cells  蛇身，索引 0 是头
     * @param cell   格子边长（像素）
     * @param originX 棋盘左上角 x
     * @param originY 棋盘左上角 y
     */
    void paintSnake(Graphics2D g, List<SnakeModel.Cell> cells, double cell,
                    double originX, double originY) {
        if (!isAvailable() || cells == null || cells.isEmpty()) {
            return;
        }
        int n = cells.size();

        if (n == 1) {
            // 只剩头：没有邻居可推方向，按游戏当前朝向画
            drawTile(g, head, cells.get(0), cell, originX, originY, 0);
            return;
        }

        for (int i = 0; i < n; i++) {
            SnakeModel.Cell cur = cells.get(i);
            if (i == 0) {
                SnakeModel.Cell next = cells.get(1);
                int deg = angleFromDir(direction(cur, next));
                drawTile(g, head, cur, cell, originX, originY, deg);
            } else if (i == n - 1) {
                SnakeModel.Cell prev = cells.get(i - 1);
                int deg = angleForTail(direction(cur, prev));
                drawTile(g, tail, cur, cell, originX, originY, deg);
            } else {
                SnakeModel.Cell prev = cells.get(i - 1);
                SnakeModel.Cell next = cells.get(i + 1);
                SnakeModel.Dir toPrev = direction(cur, prev);
                SnakeModel.Dir toNext = direction(cur, next);
                if (toPrev == null || toNext == null) {
                    // 理论上不会发生（蛇身格必相邻），保守退回直线件
                    drawTile(g, body, cur, cell, originX, originY, 0);
                } else if (toPrev == opposite(toNext)) {
                    // 前后相反 → 直线
                    int deg = (toPrev == SnakeModel.Dir.UP || toPrev == SnakeModel.Dir.DOWN)
                            ? 90 : 0;
                    drawTile(g, body, cur, cell, originX, originY, deg);
                } else {
                    int deg = angleForCorner(toPrev, toNext);
                    drawTile(g, corner, cur, cell, originX, originY, deg);
                }
            }
        }
    }

    /** 画食物。苹果不需要拼接，直接放在格心。 */
    void paintApple(Graphics2D g, SnakeModel.Cell at, double cell,
                    double originX, double originY) {
        paintApple(g, at, cell, originX, originY, 1.0);
    }

    /**
     * 画食物，允许带一个缩放系数。
     *
     * <p>{@code scale} 只影响贴图大小，<b>不影响格心位置</b>——
     * 格心仍按原始 {@code cell} 算。这一点必须分开：若把 {@code cell} 直接乘上
     * 缩放再传给定位公式，格子越大偏得越多，苹果会绕着格心转圈。
     *
     * <p>存在理由：矢量模式下的苹果有"呼吸"脉冲（{@code BoardPanel} 按 sin 缩放），
     * 换成贴图后若不能缩放，这个呼吸感就丢了，画面会显得死板。
     */
    void paintApple(Graphics2D g, SnakeModel.Cell at, double cell,
                    double originX, double originY, double scale) {
        if (!isAvailable() || at == null) {
            return;
        }
        double x = originX + (at.x() + 0.5) * cell;
        double y = originY + (at.y() + 0.5) * cell;
        double size = cell * scale;
        g.drawImage(apple, (int) Math.round(x - size / 2), (int) Math.round(y - size / 2),
                (int) Math.round(size), (int) Math.round(size), null);
    }

    /** 把一张贴图按格心旋转绘制。 */
    private void drawTile(Graphics2D g, BufferedImage img, SnakeModel.Cell c,
                          double cell, double ox, double oy, int deg) {
        double x = ox + (c.x() + 0.5) * cell;
        double y = oy + (c.y() + 0.5) * cell;
        var old = g.getTransform();
        try {
            g.translate(x, y);
            if (deg % 360 != 0) {
                g.rotate(Math.toRadians(deg));
            }
            int s = (int) Math.round(cell);
            g.drawImage(img, -s / 2, -s / 2, s, s, null);
        } finally {
            g.setTransform(old);
        }
    }

    // ------------------------------------------------------------ 方向计算

    /** 从 {@code from} 指向 {@code to} 的方向；两者不相邻时返回 null。 */
    static SnakeModel.Dir direction(SnakeModel.Cell from, SnakeModel.Cell to) {
        int dx = to.x() - from.x();
        int dy = to.y() - from.y();
        if (dx == 1 && dy == 0) {
            return SnakeModel.Dir.RIGHT;
        }
        if (dx == -1 && dy == 0) {
            return SnakeModel.Dir.LEFT;
        }
        if (dx == 0 && dy == 1) {
            return SnakeModel.Dir.DOWN;
        }
        if (dx == 0 && dy == -1) {
            return SnakeModel.Dir.UP;
        }
        return null;
    }

    private static SnakeModel.Dir opposite(SnakeModel.Dir d) {
        switch (d) {
            case UP: return SnakeModel.Dir.DOWN;
            case DOWN: return SnakeModel.Dir.UP;
            case LEFT: return SnakeModel.Dir.RIGHT;
            default: return SnakeModel.Dir.LEFT;
        }
    }

    /**
     * 贴图默认朝右，转多少度才能朝到 {@code d}。
     *
     * <p>屏幕坐标 y 向下，所以 RIGHT→DOWN 是 +90°（顺时针）。
     */
    static int angleFromDir(SnakeModel.Dir d) {
        if (d == null) {
            return 0;
        }
        switch (d) {
            case RIGHT: return 0;
            case DOWN: return 90;
            case LEFT: return 180;
            default: return 270;   // UP
        }
    }

    /**
     * 尾部贴图默认「尖端朝左、连接方向朝右」。
     * {@code linkDir} 是它接向身体的方向，尖端应朝相反侧。
     */
    static int angleForTail(SnakeModel.Dir linkDir) {
        if (linkDir == null) {
            return 0;
        }
        // 需要让默认的 LEFT(尖端方向) 转到 linkDir 的反方向
        SnakeModel.Dir tip = opposite(linkDir);
        return angleFromDir(tip) - 180 + 360;
    }

    /**
     * 拐角贴图默认连通「左」与「下」。求使默认组合旋转后等于
     * {@code {a, b}} 的角度。
     *
     * <p>用穷举而不是推导公式：只有四个候选角度，穷举不易写错，
     * 且将来若改默认朝向只需改 {@link #CORNER_DEFAULT} 一处。
     */
    static int angleForCorner(SnakeModel.Dir a, SnakeModel.Dir b) {
        SnakeModel.Dir[] target = {a, b};
        for (int deg = 0; deg < 360; deg += 90) {
            SnakeModel.Dir r1 = rotateDir(CORNER_DEFAULT[0], deg);
            SnakeModel.Dir r2 = rotateDir(CORNER_DEFAULT[1], deg);
            if (sameSet(r1, r2, target[0], target[1])) {
                return deg;
            }
        }
        return 0;   // 不可达：四个 L 组合一定覆盖所有转弯
    }

    /** corner 贴图的默认连通方向。改素材朝向时必须同步改这里。 */
    private static final SnakeModel.Dir[] CORNER_DEFAULT = {
            SnakeModel.Dir.LEFT, SnakeModel.Dir.DOWN};

    /** 把方向按屏幕顺时针旋转 {@code deg} 度。 */
    static SnakeModel.Dir rotateDir(SnakeModel.Dir d, int deg) {
        int steps = ((deg % 360) + 360) % 360 / 90;
        SnakeModel.Dir[] order = {
                SnakeModel.Dir.RIGHT, SnakeModel.Dir.DOWN,
                SnakeModel.Dir.LEFT, SnakeModel.Dir.UP};
        int idx = 0;
        for (int i = 0; i < order.length; i++) {
            if (order[i] == d) {
                idx = i;
            }
        }
        return order[(idx + steps) % 4];
    }

    private static boolean sameSet(SnakeModel.Dir x1, SnakeModel.Dir y1,
                                   SnakeModel.Dir x2, SnakeModel.Dir y2) {
        return (x1 == x2 && y1 == y2) || (x1 == y2 && y1 == x2);
    }
}
