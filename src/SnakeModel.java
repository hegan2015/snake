import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Random;

/**
 * 贪吃蛇的纯逻辑层：不含任何 Swing / 图形代码，因此可以无头自测（见 {@link SnakeSelfTest}）。
 *
 * <p>坐标约定：左上角为 (0,0)，x 向右、y 向下。蛇身用 {@code Deque} 保存，
 * <b>头部在队首</b>，所以 {@link #body()} 的第一个元素就是蛇头。
 *
 * <p>规则（经典款）：
 * <ul>
 *   <li>撞墙即结束，不穿墙。</li>
 *   <li>撞到自己即结束；但尾巴末端那一格会让位，撞它是合法的。</li>
 *   <li>不允许 180° 反向；同一 tick 内连按两次方向键也不能凑出反向。</li>
 *   <li>吃到食物长度 +1、得分 +10，食物重新随机落到空格子上。</li>
 *   <li>棋盘被填满时结束并标记为胜利。</li>
 * </ul>
 */
public final class SnakeModel {

    /** 棋盘最小边长。蛇初始占 3 格，再小就摆不下了。 */
    public static final int MIN_SIZE = 5;

    /** 每次吃到食物的得分。 */
    public static final int FOOD_SCORE = 10;

    /** 四个方向。dx/dy 是"朝这个方向走一格"的增量。 */
    public enum Dir {
        UP(0, -1), DOWN(0, 1), LEFT(-1, 0), RIGHT(1, 0);

        final int dx;
        final int dy;

        Dir(int dx, int dy) {
            this.dx = dx;
            this.dy = dy;
        }

        /** 判断两个方向是否互为反向（禁止 180° 掉头就用它）。 */
        boolean isOpposite(Dir other) {
            return dx + other.dx == 0 && dy + other.dy == 0;
        }
    }

    /** 棋盘上的一个格子。用 record 自带 equals，直接参与碰撞判断。 */
    public record Cell(int x, int y) {}

    private final int cols;
    private final int rows;
    private final Random random;
    private final Deque<Cell> body = new ArrayDeque<>();

    private Dir dir;
    private Dir pending;
    private Cell food;
    private int score;
    private boolean over;
    private boolean won;

    public SnakeModel(int cols, int rows) {
        this(cols, rows, new Random());
    }

    /**
     * @param random 食物随机源。可注入是为了让"吃到食物"这类分支在测试里可复现。
     */
    public SnakeModel(int cols, int rows, Random random) {
        if (cols < MIN_SIZE || rows < MIN_SIZE) {
            throw new IllegalArgumentException(
                    "棋盘至少 " + MIN_SIZE + "x" + MIN_SIZE + "，当前 " + cols + "x" + rows);
        }
        this.cols = cols;
        this.rows = rows;
        this.random = random;
        reset();
    }

    /** 回到初始局面：长度 3 的蛇横在中间、朝右，分数归零，重新放食物。 */
    public void reset() {
        body.clear();
        int cy = rows / 2;
        int hx = Math.max(2, cols / 2);
        body.addFirst(new Cell(hx, cy));          // 头
        body.addLast(new Cell(hx - 1, cy));
        body.addLast(new Cell(hx - 2, cy));       // 尾
        dir = Dir.RIGHT;
        pending = Dir.RIGHT;
        score = 0;
        over = false;
        won = false;
        food = null;
        spawnFood();
    }

    /**
     * 请求转向。非法请求（反向、原地不动、已结束）会被静默忽略——
     * 游戏里连按按键很常见，报错反而会炸掉主循环。
     *
     * <p>方向写在 {@code pending} 里而不是直接改 {@code dir}：等到下一次
     * {@link #step()} 才生效，这样同一 tick 内的多次按键不会叠加成反向。
     *
     * @return 转向是否被接受。UI 层用它决定要不要给反馈音——
     *         被忽略的输入不该发出"已转向"的声音，否则玩家会误判操作生效了。
     */
    public boolean turn(Dir d) {
        if (over || d == dir || d.isOpposite(dir)) {
            return false;
        }
        pending = d;
        return true;
    }

    /** 推进一格。游戏已结束时是空操作。 */
    public void step() {
        if (over) {
            return;
        }
        dir = pending;
        Cell head = body.peekFirst();
        Cell next = new Cell(head.x() + dir.dx, head.y() + dir.dy);

        if (!inBounds(next)) {
            over = true;
            return;
        }
        boolean grow = next.equals(food);
        if (hitsBody(next, grow)) {
            over = true;
            return;
        }

        body.addFirst(next);
        if (grow) {
            score += FOOD_SCORE;
            if (!spawnFood()) {
                // 棋盘被填满：没有空格子放食物了
                over = true;
                won = true;
            }
        } else {
            body.removeLast();
        }
    }

    /**
     * 判断某个格子是否被蛇身占用。
     *
     * @param grow 本次是否增长。不增长时尾巴会移走，所以尾格不算碰撞。
     */
    private boolean hitsBody(Cell c, boolean grow) {
        int n = body.size();
        int i = 0;
        for (Cell b : body) {
            i++;
            if (!grow && i == n) {
                continue;   // 尾格会让位
            }
            if (b.equals(c)) {
                return true;
            }
        }
        return false;
    }

    /** 在空格子里均匀随机放一个食物；没有空格子时返回 false。 */
    private boolean spawnFood() {
        List<Cell> free = new ArrayList<>();
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < cols; x++) {
                Cell c = new Cell(x, y);
                if (!body.contains(c)) {
                    free.add(c);
                }
            }
        }
        if (free.isEmpty()) {
            food = null;
            return false;
        }
        food = free.get(random.nextInt(free.size()));
        return true;
    }

    private boolean inBounds(Cell c) {
        return c.x() >= 0 && c.x() < cols && c.y() >= 0 && c.y() < rows;
    }

    /**
     * 仅供自测：把食物放到指定格子。
     * 生产路径只走 {@link #spawnFood()} 的随机放置，这个方法不改游戏规则。
     */
    void setFood(Cell c) {
        if (!inBounds(c) || body.contains(c)) {
            throw new IllegalArgumentException("非法食物位置: " + c);
        }
        food = c;
    }

    public int cols() {
        return cols;
    }

    public int rows() {
        return rows;
    }

    /** 蛇身快照，头在第一个。返回不可变副本，外部改不动内部状态。 */
    public List<Cell> body() {
        return List.copyOf(body);
    }

    public Cell head() {
        return body.peekFirst();
    }

    public Dir dir() {
        return dir;
    }

    public Cell food() {
        return food;
    }

    public int score() {
        return score;
    }

    public boolean isOver() {
        return over;
    }

    /** 只有"棋盘填满"这种结束才算胜利；撞墙撞自己都只是 {@code isOver}。 */
    public boolean isWon() {
        return won;
    }
}
