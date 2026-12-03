import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Random;

/**
 * 无头自测：不打开窗口、不碰声卡，只验证纯逻辑与波形。
 *
 * <p>覆盖两类东西：
 * <ol>
 *   <li>{@link SnakeModel} 的规则——尤其是"贴尾格不死""反向不掉头"这类
 *       手点很难复现、写反了也不容易发现的边界。</li>
 *   <li>{@link SoundSynth} 的波形不变量——样本不溢出、首尾不留爆音、
 *       静音时全零。</li>
 * </ol>
 *
 * <p>断言原则：只断言规格，不断言实现。例如测"反向被拒"时断言朝向没变，
 * 而不是断言 pending 字段的值——后者是实现细节，将来改成队列缓冲不该假失败。
 *
 * <p>运行：{@code java -cp out SnakeSelfTest}，全过时退出码 0。
 */
public final class SnakeSelfTest {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) {
        // 必须在任何 AWT 类加载之前设置：绘制测试用离屏 BufferedImage，不开窗口。
        System.setProperty("java.awt.headless", "true");

        modelBasics();
        modelSteering();
        modelFood();
        modelCollision();
        modelTerminal();
        soundInvariants();
        soundMixing();
        renderSmoke();
        spriteTiling();
        spriteWiring();
        settingsRobustness();

        System.out.println();
        if (failed == 0) {
            System.out.println("通过 " + passed + " 项，失败 0 项");
            System.out.println("全部通过。");
        } else {
            System.out.println("通过 " + passed + " 项，失败 " + failed + " 项");
            System.out.println("存在失败项。");
            System.exit(1);
        }
    }

    // ------------------------------------------------------------ 模型：基础

    private static void modelBasics() {
        var m = new SnakeModel(20, 20);
        check("初始长度 3", 3, m.body().size());
        check("初始朝右", SnakeModel.Dir.RIGHT, m.dir());
        check("初始未结束", false, m.isOver());
        check("初始得分 0", 0, m.score());

        var head = m.head();
        check("头是 body() 第一个", m.body().get(0), head);

        // 朝右走一步：头 x +1，长度不变（除非吃到食物）
        // 把食物挪到远处，保证这步不增长
        m.setFood(new SnakeModel.Cell(0, 0));
        var before = m.head();
        m.step();
        check("向右走一步头 x+1", before.x() + 1, m.head().x());
        check("走一步头 y 不变", before.y(), m.head().y());
        check("不吃食物长度不变", 3, m.body().size());

        // 棋盘尺寸校验：小于 5 应当直接拒绝，而不是运行到一半崩
        expectThrows("4x4 棋盘被拒绝", () -> new SnakeModel(4, 20));
        expectThrows("3x3 棋盘被拒绝", () -> new SnakeModel(3, 3));
        expectNoThrow("5x5 边界尺寸可用", () -> new SnakeModel(5, 5));
    }

    // ------------------------------------------------------------ 模型：转向

    private static void modelSteering() {
        // 四个合法方向都能转成功
        var m = new SnakeModel(20, 20);
        m.turn(SnakeModel.Dir.UP);
        m.step();
        check("向上转向生效", SnakeModel.Dir.UP, m.dir());

        var m2 = new SnakeModel(20, 20);
        m2.turn(SnakeModel.Dir.DOWN);
        m2.step();
        check("向下转向生效", SnakeModel.Dir.DOWN, m2.dir());

        // 反向必须被拒：朝右时按左
        var m3 = new SnakeModel(20, 20);
        m3.turn(SnakeModel.Dir.LEFT);
        check("反向输入不改朝向", SnakeModel.Dir.RIGHT, m3.dir());
        m3.step();
        check("反向被拒后仍按原方向走", SnakeModel.Dir.RIGHT, m3.dir());

        // 关键边界：同一 tick 内连按 上、左。
        // 若 turn 直接改 dir，第二次按左时 cur 已是 UP，LEFT 不算反向 → 掉头撞死。
        var m4 = new SnakeModel(20, 20);
        m4.setFood(new SnakeModel.Cell(0, 0));
        m4.turn(SnakeModel.Dir.UP);
        m4.turn(SnakeModel.Dir.LEFT);
        m4.step();
        check("连按上+左不会 180 度掉头", false, m4.isOver());
        check("连按后实际朝上（第一个被接受的转向）", SnakeModel.Dir.UP, m4.dir());

        // 同方向重复按不算转向，也不该报错
        var m5 = new SnakeModel(20, 20);
        m5.turn(SnakeModel.Dir.RIGHT);
        m5.step();
        check("按当前方向无副作用", SnakeModel.Dir.RIGHT, m5.dir());

        // 结束后 turn 应无效：朝向不能被改
        var m6 = new SnakeModel(5, 5);
        while (!m6.isOver()) {
            m6.step();
        }
        var dirBefore = m6.dir();
        m6.turn(SnakeModel.Dir.UP);
        m6.step();
        check("结束后 turn 不改变朝向", dirBefore, m6.dir());

        // turn() 的返回值是 UI 播放反馈音的依据，必须准确：
        // 只有"真会改变行进方向"的输入才算被接受。
        var rv = new SnakeModel(20, 20);
        check("合法转向返回 true", true, rv.turn(SnakeModel.Dir.UP));
        check("同方向返回 false", false, rv.turn(SnakeModel.Dir.RIGHT));
        check("反方向返回 false", false, rv.turn(SnakeModel.Dir.LEFT));
        // pending 已是 UP，此刻 dir 仍是 RIGHT；按 DOWN 相对 dir 是垂直方向，应被接受
        check("垂直方向返回 true", true, rv.turn(SnakeModel.Dir.DOWN));

        var rvOver = new SnakeModel(5, 5);
        while (!rvOver.isOver()) {
            rvOver.step();
        }
        check("结束后 turn 返回 false", false, rvOver.turn(SnakeModel.Dir.UP));
    }

    // ------------------------------------------------------------ 模型：食物

    private static void modelFood() {
        // 种子固定，食物位置可复现
        var m = new SnakeModel(10, 10, new Random(42));
        var f = m.food();
        check("食物存在", true, f != null);
        check("食物不在蛇身上", false, m.body().contains(f));

        // 把食物放到头正前方，走一步必吃
        var head = m.head();
        m.setFood(new SnakeModel.Cell(head.x() + 1, head.y()));
        int lenBefore = m.body().size();
        m.step();
        check("吃到食物长度 +1", lenBefore + 1, m.body().size());
        check("吃到食物得分 +10", SnakeModel.FOOD_SCORE, m.score());
        check("吃后仍有食物", true, m.food() != null);

        // 吃后食物不能落在蛇身上
        check("新食物不在蛇身上", false, m.body().contains(m.food()));

        // 非法食物位置要被拒绝（防御性：防止测试或未来代码置错）
        expectThrows("食物不能放在蛇身上", () -> m.setFood(m.head()));
        expectThrows("食物不能放在界外", () -> m.setFood(new SnakeModel.Cell(-1, 0)));

        // 随机放置多轮，验证永远不落在蛇身上
        var r = new SnakeModel(8, 8, new Random(7));
        boolean allFree = true;
        for (int i = 0; i < 40 && !r.isOver(); i++) {
            if (r.food() != null && r.body().contains(r.food())) {
                allFree = false;
            }
            r.step();
        }
        check("多步后食物始终不在蛇身", true, allFree);
    }

    // ------------------------------------------------------------ 模型：碰撞

    private static void modelCollision() {
        // 四面撞墙：从中间一直直走必然撞墙
        check("撞右墙结束", true, runIntoWall(SnakeModel.Dir.RIGHT));
        check("撞左墙结束", true, runIntoWall(SnakeModel.Dir.LEFT));
        check("撞下墙结束", true, runIntoWall(SnakeModel.Dir.DOWN));
        check("撞上墙结束", true, runIntoWall(SnakeModel.Dir.UP));

        // 撞自己：长度足够时绕一圈回到自己身上
        var m = new SnakeModel(10, 10);
        m.setFood(new SnakeModel.Cell(0, 0));   // 食物挪开，避免增长干扰
        // 让蛇先长到 5 格：连续吃 2 个食物
        var h = m.head();
        m.setFood(new SnakeModel.Cell(h.x() + 1, h.y()));
        m.step();
        var h2 = m.head();
        m.setFood(new SnakeModel.Cell(h2.x() + 1, h2.y()));
        m.step();
        check("长度涨到 5", 5, m.body().size());

        // 现在做一个 U 形回转：上、左、下 —— 第三步头会进入自身体内
        m.turn(SnakeModel.Dir.UP);
        m.step();
        m.turn(SnakeModel.Dir.LEFT);
        m.step();
        m.turn(SnakeModel.Dir.DOWN);
        m.step();
        check("U 形回转撞到自己", true, m.isOver());

        // 关键边界：头进入"当前尾格"不算撞，因为尾格同一步会让位。
        //
        // 构造要点（走错过一次，记下来）：
        //   · 长度 3 的直线蛇，头一步走不到尾格（尾距头两格）——测不到这个分支；
        //   · 必须长度 4 并绕成 2×2 环，头朝"尾格"走一步才真正落在尾格上。
        var v = new SnakeModel(10, 10);
        v.setFood(new SnakeModel.Cell(0, 0));       // 食物挪远，先不吃
        // 吃一个食物，长度 3 → 4
        v.setFood(new SnakeModel.Cell(v.head().x() + 1, v.head().y()));
        v.step();
        check("吃到食物后长度为 4", 4, v.body().size());

        // 此时 头(6,5) 身(5,5) (4,5) 尾(3,5)，朝右
        v.setFood(new SnakeModel.Cell(0, 0));       // 后续不要再吃
        v.turn(SnakeModel.Dir.UP);
        v.step();                                   // 头(6,4)，尾(4,5)
        v.turn(SnakeModel.Dir.LEFT);
        v.step();                                   // 头(5,4)，尾(5,5)
        // 现在 body = (5,4) (6,4) (6,5) (5,5)，尾是 (5,5)
        var tail = v.body().get(v.body().size() - 1);
        v.turn(SnakeModel.Dir.DOWN);
        v.step();                                   // 头走到 (5,5) == 尾格
        check("确实走进了尾格", tail, v.head());
        check("进入尾格不算撞（尾格会让位）", false, v.isOver());
        check("进入尾格后长度仍为 4", 4, v.body().size());
    }

    /** 从中心朝某个方向一直走，返回是否在预期内结束。 */
    private static boolean runIntoWall(SnakeModel.Dir d) {
        var m = new SnakeModel(9, 9);
        m.setFood(new SnakeModel.Cell(0, 0));
        m.turn(d);
        for (int i = 0; i < 200 && !m.isOver(); i++) {
            m.step();
        }
        return m.isOver();
    }

    // -------------------------------------------------------- 模型：结束态

    private static void modelTerminal() {
        var m = new SnakeModel(5, 5);
        m.setFood(new SnakeModel.Cell(0, 0));
        while (!m.isOver()) {
            m.step();
        }
        int len = m.body().size();
        int sc = m.score();

        // 结束后再 step 必须是空操作，否则会出现"尸体在动"
        m.step();
        m.step();
        check("结束后 step 不改变长度", len, m.body().size());
        check("结束后 step 不改变得分", sc, m.score());

        // 重置后一切复原
        m.reset();
        check("重置后长度回到 3", 3, m.body().size());
        check("重置后得分归零", 0, m.score());
        check("重置后未结束", false, m.isOver());
        check("重置后未胜利", false, m.isWon());
        check("重置后朝右", SnakeModel.Dir.RIGHT, m.dir());
        check("重置后有食物", true, m.food() != null);
    }

    // ------------------------------------------------------------ 声音波形

    private static void soundInvariants() {
        int rate = SoundSynth.RATE;
        check("采样率 44100", 44100, rate);

        // 时长换算：100ms 应得到 4410 个样本
        short[] pcm = SoundSynth.sweep(440, 440, 100, 0.5f);
        check("100ms 样本数", 4410, pcm.length);

        // 不允许溢出（内部夹取生效时，中等音量不该出现饱和到顶的样本）
        check("中等音量不饱和", true, peak(pcm) < Short.MAX_VALUE);
        // 首尾必须接近 0，否则播放时会有"咔"的爆音
        check("首样本近零", true, Math.abs(pcm[0]) < 2000);
        check("尾样本为零", 0, (int) pcm[pcm.length - 1]);

        // 非静音：必须真的振荡起来
        check("波形有幅度", true, peak(pcm) > 5000);

        // 音量 0 时全零
        short[] silent = SoundSynth.sweep(440, 880, 50, 0f);
        check("音量 0 时全零", 0, peak(silent));

        // 音量单调性：音量 1 的峰值不应低于音量 0.5 的峰值
        short[] half = SoundSynth.sweep(440, 880, 50, 0.5f);
        short[] full = SoundSynth.sweep(440, 880, 50, 1f);
        check("音量越大峰值越高", true, peak(full) >= peak(half));

        // 扫频：不同频率段波形必须不同（不是常数）
        short[] up = SoundSynth.sweep(200, 2000, 200, 0.6f);
        check("扫频有变化", true, distinctSamples(up) > 100);

        // 琶音：长度 = 音符数 × 每音时长
        var arp = SoundSynth.arpeggio(new double[]{523.25, 659.25, 783.99}, 80, 0.5f);
        // 80ms = round(80 × 44100 / 1000) = 3528 个样本，三个音符首尾相接
        check("琶音长度按音符数累加", 3528 * 3, arp.length);
        check("琶音不饱和", true, peak(arp) < Short.MAX_VALUE);
        check("琶音有幅度", true, peak(arp) > 5000);

        // mix：长度取较长者，且不越界
        short[] a = SoundSynth.sweep(440, 440, 30, 0.5f);
        short[] b = SoundSynth.sweep(880, 880, 60, 0.5f);
        short[] mixed = SoundSynth.mix(a, b);
        check("mix 取较长长度", b.length, mixed.length);
        check("mix 不饱和", true, peak(mixed) < Short.MAX_VALUE);

        // 非法参数必须抛异常，而不是产生一段怪音
        expectThrows("频率 0 被拒", () -> SoundSynth.sweep(0, 440, 50, 0.5f));
        expectThrows("频率超过奈奎斯特被拒", () -> SoundSynth.sweep(40000, 440, 50, 0.5f));
        expectThrows("时长为 0 被拒", () -> SoundSynth.sweep(440, 440, 0, 0.5f));
        expectThrows("音量越界被拒", () -> SoundSynth.sweep(440, 440, 50, 1.5f));
        expectThrows("空琶音被拒", () -> SoundSynth.arpeggio(new double[0], 50, 0.5f));
    }

    // ------------------------------------------------------- 叠音、混音与限幅

    /**
     * 混音是纯计算（{@link SoundPlayer#mixFrames} / {@link SoundPlayer#encodeFrames}），
     * 不碰声卡，所以能在无头环境断言。这里守的是"多个音效同时响"这条规格。
     */
    private static void soundMixing() {
        int block = SoundPlayer.BLOCK_FRAMES;

        // 核心规格：两个声部同时播放时是逐样本相加，而不是一个等另一个播完
        var longVoice = new SoundPlayer.Voice(constant(1000, 882));   // 20ms
        var shortVoice = new SoundPlayer.Voice(constant(2000, 441));  // 10ms
        var voices = new ArrayList<SoundPlayer.Voice>();
        voices.add(longVoice);
        voices.add(shortVoice);

        int[] acc = new int[block];
        SoundPlayer.mixFrames(voices, acc, block, 1f);
        check("叠音是相加而非串行", 3000, acc[0]);
        check("短声部播完后出表", 1, voices.size());
        check("长声部继续留在表内", longVoice, voices.get(0));

        SoundPlayer.mixFrames(voices, acc, block, 1f);
        check("出表的声部不再参与混音", 1000, acc[0]);
        check("长声部播完也出表", 0, voices.size());

        // 块长固定 10ms：声部比块短时，块尾必须是静音（上一块的残留会变成周期性嗡声）
        var brief = new ArrayList<SoundPlayer.Voice>();
        brief.add(new SoundPlayer.Voice(constant(500, 100)));
        SoundPlayer.mixFrames(brief, acc, block, 1f);
        check("声部结束后块内无残留", 0, acc[400]);
        check("声部区间内确实有值", 500, acc[99]);

        // 主音量在混音时施加，同一个波形按不同音量混出不同幅度
        var half = new ArrayList<SoundPlayer.Voice>();
        half.add(new SoundPlayer.Voice(constant(1000, block)));
        SoundPlayer.mixFrames(half, acc, block, 0.5f);
        check("主音量作用于混音", 500, acc[0]);

        // 溢出：20 个满幅声部相加会远超 16bit，编码后不许回绕成反相（听感上是爆裂）
        var many = new ArrayList<SoundPlayer.Voice>();
        for (int i = 0; i < 20; i++) {
            many.add(new SoundPlayer.Voice(constant(30000, block)));
        }
        SoundPlayer.mixFrames(many, acc, block, 1f);
        byte[] out = new byte[block * 2];
        SoundPlayer.encodeFrames(acc, block, out);
        int peakOut = 0;
        boolean sameSign = true;
        for (int i = 0; i < block; i++) {
            int s = (short) ((out[i * 2] & 0xFF) | (out[i * 2 + 1] << 8));
            peakOut = Math.max(peakOut, Math.abs(s));
            if (s <= 0) {
                sameSign = false;
            }
        }
        check("叠加溢出后不回绕", true, sameSign);
        check("叠加后压到满幅", (int) Short.MAX_VALUE, peakOut);
        check("叠加有声音（非静音）", true, peakOut > 30000);

        // 软限幅：小信号原样通过，大信号收敛到 ±满幅，且保持单调
        check("软限幅小信号直通", 0.5, SoundPlayer.softClip(0.5));
        check("软限幅上限为满幅", true, Math.abs(SoundPlayer.softClip(1e9) - 1.0) < 1e-9);
        check("软限幅保负号", true, Math.abs(SoundPlayer.softClip(-1e9) + 1.0) < 1e-9);
        check("软限幅单调", true, SoundPlayer.softClip(0.9) > SoundPlayer.softClip(0.8));
    }

    /** 生成长度 n、每个样本都是 v 的 PCM，用于断言混音的加法与限幅。 */
    private static short[] constant(int v, int n) {
        short[] out = new short[n];
        java.util.Arrays.fill(out, (short) v);
        return out;
    }

    private static int peak(short[] a) {
        int max = 0;
        for (short s : a) {
            max = Math.max(max, Math.abs(s));
        }
        return max;
    }

    private static int distinctSamples(short[] a) {
        var seen = new java.util.HashSet<Short>();
        for (short s : a) {
            seen.add(s);
        }
        return seen.size();
    }

    // ------------------------------------------------------------- 断言工具

    private static void check(String what, Object expected, Object actual) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("失败: " + what + "\n  期望: " + expected + "\n  实际: " + actual);
        }
    }

    private static void expectThrows(String what, Runnable r) {
        try {
            r.run();
            failed++;
            System.out.println("失败: " + what + "（期望抛异常，实际没有）");
        } catch (RuntimeException e) {
            passed++;
        }
    }

    private static void expectNoThrow(String what, Runnable r) {
        try {
            r.run();
            passed++;
        } catch (RuntimeException e) {
            failed++;
            System.out.println("失败: " + what + "（不该抛异常，实际抛了 " + e + "）");
        }
    }

    // ----------------------------------------------------- 绘制：离屏渲染冒烟

    /**
     * 把 {@link BoardPanel} 画进 BufferedImage，验证三件事：
     *
     * <ol>
     *   <li>四个状态 + 超长蛇都不抛异常——绘制代码抛异常会黑屏，
     *       而纯逻辑测试完全发现不了。</li>
     *   <li>极小/极大尺寸不崩——布局按短边算格子，容易出除零或负宽。</li>
     *   <li>蛇和食物确实被画到了画布上，而不是整屏只剩背景色。</li>
     * </ol>
     *
     * <p>只断言"该类像素存在且数量合理"，不断言具体坐标——
     * 否则调一下内边距就会假失败。同样地，不断言渐变/发光的像素数：
     * E 版减法移除了这些装饰，测试不该把某种视觉风格写死。
     */
    private static void renderSmoke() {
        for (var phase : SnakeGame.Phase.values()) {
            String name = phase.name();
            expectNoThrow("渲染不抛异常 " + name,
                () -> render(new SnakeModel(20, 20), phase, 600, 600));
        }

        expectNoThrow("渲染不抛异常 极小画布 60x60",
            () -> render(new SnakeModel(20, 20), SnakeGame.Phase.RUNNING, 60, 60));
        expectNoThrow("渲染不抛异常 极大画布 1600x1200",
            () -> render(new SnakeModel(20, 20), SnakeGame.Phase.RUNNING, 1600, 1200));
        expectNoThrow("渲染不抛异常 窄高画布 200x900",
            () -> render(new SnakeModel(20, 20), SnakeGame.Phase.RUNNING, 200, 900));

        // 长蛇：走满若干步后蛇身接近满屏，尾部收窄逻辑走的是极端分支
        var longSnake = new SnakeModel(20, 20);
        for (int i = 0; i < 40 && !longSnake.isOver(); i++) {
            longSnake.turn(SnakeModel.Dir.UP);
            longSnake.step();
            longSnake.turn(SnakeModel.Dir.RIGHT);
            longSnake.step();
            longSnake.turn(SnakeModel.Dir.DOWN);
            longSnake.step();
            longSnake.turn(SnakeModel.Dir.LEFT);
            longSnake.step();
        }
        expectNoThrow("渲染不抛异常 长蛇",
            () -> render(longSnake, SnakeGame.Phase.RUNNING, 600, 600));

        // 内容断言：RUNNING 态没有遮罩压暗，颜色最接近原色
        var img = render(new SnakeModel(20, 20), SnakeGame.Phase.RUNNING, 600, 600);
        check("画布不是全背景色", true, countNotBackground(img) > 500);
        // 按主题里的实际色值统计，而不是写死"青色/玫红"——
        // 换配色时这条测试不该假失败，它要验证的是"蛇和食物被画出来了"。
        int snakePx = countNear(img, Theme.SNAKE_BODY, 40) + countNear(img, Theme.SNAKE_HEAD, 40);
        check("画面有蛇的颜色", true, snakePx > 20);
        check("画面有食物的颜色", true, countNear(img, Theme.FOOD, 40) > 20);
        check("画面不是整片纯色（有形状与抗锯齿）", true, countDistinct(img) > 8);

        // 蛇头必须比蛇身粗——这是"看得出头在哪"的主要依据，
        // 只靠颜色差不够（色值一旦调整就可能拉平）。
        var m = new SnakeModel(20, 20);
        var img2 = render(m, SnakeGame.Phase.RUNNING, 600, 600);
        // 复算布局，与 BoardPanel.computeLayout 同式（pad=16，按短边取正方形）
        double side = Math.min(600 - 32, 600 - 32);
        double c = side / m.cols();
        double bx = (600 - side) / 2;
        double by = (600 - side) / 2;

        SnakeModel.Cell h = m.head();
        SnakeModel.Cell b = m.body().get(1);
        int headSpan = maxGreenSpanInHead(img2, bx + (h.x() + 0.5) * c, by + (h.y() + 0.5) * c, c);
        int bodySpan = greenSpan(img2, bx + (b.x() + 0.5) * c, by + (b.y() + 0.5) * c, c);

        // 阈值 1.05：头比身粗是规格，但不必差很多——
        // 头部半径 0.33 格 vs 身体半宽 0.26 格，理论比 1.27。
        // 抗锯齿会让测量值偏小几个像素，所以留出余量。
        check("蛇头确实比蛇身粗", true, headSpan > bodySpan * 1.05);
        check("蛇身足够细（不超过格宽 6 成）", true, bodySpan < c * 0.62);
    }

    /**
     * 头部直径：在头部格横向扫多列，取绿色跨度的最大值。
     *
     * <p>为什么不直接量中心列：蛇朝右时，眼睛正好压在头部中心列上，
     * 而眼白是纯白、与纯白棋盘无法区分，中心列会被切成"绿-白-绿"，
     * 只数绿色会把头量得比实际细（实测 11px vs 实际 18.7px）。
     *
     * <p>取最大值的依据：眼睛只遮住头部前方一段，头部后缘的列是纯绿色，
     * 那里的竖直跨度接近整个直径。所以最大值才是头的真实粗细。
     */
    private static int maxGreenSpanInHead(BufferedImage img, double cx, double cy, double r) {
        int best = 0;
        for (double dx = -r; dx <= r; dx += 0.5) {
            best = Math.max(best, greenSpan(img, cx + dx, cy, r));
        }
        return best;
    }

    /** 在给定 x 列上，统计以 (x,y) 为中心、上下各 {@code r} 范围内的绿色像素数。 */
    private static int greenSpan(BufferedImage img, double x, double y, double r) {
        int xi = (int) Math.round(x);
        if (xi < 0 || xi >= img.getWidth()) {
            return 0;
        }
        int y0 = Math.max(0, (int) Math.round(y - r));
        int y1 = Math.min(img.getHeight() - 1, (int) Math.round(y + r));
        int n = 0;
        for (int yy = y0; yy <= y1; yy++) {
            int p = rgb(img, xi, yy);
            int rr = (p >> 16) & 0xFF;
            int gg = (p >> 8) & 0xFF;
            int bb = p & 0xFF;
            // 偏绿：绿通道显著高于红与蓝。同时覆盖头(#4ADE80)与身(#16A34A)。
            if (gg > 90 && gg > rr + 25 && gg > bb + 25) {
                n++;
            }
        }
        return n;
    }

    /** 离屏画一帧，返回像素快照。 */
    private static BufferedImage render(SnakeModel model, SnakeGame.Phase phase,
                                        int w, int h) {
        var panel = new BoardPanel(model);
        panel.setSize(w, h);
        panel.setPhase(phase);
        panel.animate(80);   // 推进遮罩淡入，让非运行态画出完整遮罩
        var img = new BufferedImage(Math.max(1, w), Math.max(1, h), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            panel.paint(g);
        } finally {
            g.dispose();
        }
        return img;
    }

    private static int rgb(BufferedImage img, int x, int y) {
        return img.getRGB(x, y) & 0xFFFFFF;
    }

    private static int countNotBackground(BufferedImage img) {
        int bg = Theme.BOARD_BG.getRGB() & 0xFFFFFF;
        int n = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if (rgb(img, x, y) != bg) {
                    n++;
                }
            }
        }
        return n;
    }

    /**
     * 统计与目标颜色"接近"的像素数。容差 40 是刻意留宽的：
     * 抗锯齿边缘和圆形填充的次像素混合都会让颜色偏离纯值，
     * 只统计纯色像素会漏掉小尺寸画布上的整个蛇头。
     */
    private static int countNear(BufferedImage img, java.awt.Color target, int tol) {
        int tr = target.getRed();
        int tg = target.getGreen();
        int tb = target.getBlue();
        int n = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                int p = rgb(img, x, y);
                if (Math.abs(((p >> 16) & 0xFF) - tr) <= tol
                        && Math.abs(((p >> 8) & 0xFF) - tg) <= tol
                        && Math.abs((p & 0xFF) - tb) <= tol) {
                    n++;
                }
            }
        }
        return n;
    }

    private static int countDistinct(BufferedImage img) {
        var seen = new java.util.HashSet<Integer>();
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                seen.add(rgb(img, x, y));
            }
        }
        return seen.size();
    }

    // ------------------------------------------------- 素材拼接（sprite）

    /**
     * 素材拼接的方向计算。
     *
     * <p>为什么必须测：蛇是可变长度连续体，只能由「头/身/弯/尾」拼成。
     * 拼接规则里最容易错的是<b>拐角该转多少度</b>——转错了画面只是一格歪掉，
     * 不盯着看根本发现不了，但它确实是一个 bug。
     *
     * <p>这些断言只依赖方向几何，不需要素材文件，所以无头环境可跑。
     */
    private static void spriteTiling() {
        var R = SnakeModel.Dir.RIGHT;
        var D = SnakeModel.Dir.DOWN;
        var L = SnakeModel.Dir.LEFT;
        var U = SnakeModel.Dir.UP;

        // direction：相邻格的方向
        check("右邻方向为右", R, SpriteSheet.direction(new SnakeModel.Cell(1, 1),
                new SnakeModel.Cell(2, 1)));
        check("下邻方向为下", D, SpriteSheet.direction(new SnakeModel.Cell(1, 1),
                new SnakeModel.Cell(1, 2)));
        check("上邻方向为上", U, SpriteSheet.direction(new SnakeModel.Cell(1, 1),
                new SnakeModel.Cell(1, 0)));
        check("左邻方向为左", L, SpriteSheet.direction(new SnakeModel.Cell(1, 1),
                new SnakeModel.Cell(0, 1)));
        check("不相邻返回 null", null, SpriteSheet.direction(new SnakeModel.Cell(1, 1),
                new SnakeModel.Cell(5, 5)));

        // rotateDir：屏幕顺时针 90° 是 右→下→左→上
        check("右旋 90° 变下", D, SpriteSheet.rotateDir(R, 90));
        check("下旋 90° 变左", L, SpriteSheet.rotateDir(D, 90));
        check("左旋 90° 变上", U, SpriteSheet.rotateDir(L, 90));
        check("上旋 90° 变右", R, SpriteSheet.rotateDir(U, 90));
        check("旋 360° 回到自身", R, SpriteSheet.rotateDir(R, 360));
        check("旋 -90° 等于 270°", U, SpriteSheet.rotateDir(R, -90));

        // 头部角度：贴图默认朝右
        check("头朝右 0°", 0, SpriteSheet.angleFromDir(R));
        check("头朝下 90°", 90, SpriteSheet.angleFromDir(D));
        check("头朝左 180°", 180, SpriteSheet.angleFromDir(L));
        check("头朝上 270°", 270, SpriteSheet.angleFromDir(U));

        // 拐角：四种转弯必须给出四个互不相同的角度。
        // 这是真正的不变量——若两种转弯算出同一角度，其中一种必然画错。
        int cLeftDown = SpriteSheet.angleForCorner(L, D);
        int cDownRight = SpriteSheet.angleForCorner(D, R);
        int cRightUp = SpriteSheet.angleForCorner(R, U);
        int cUpLeft = SpriteSheet.angleForCorner(U, L);
        check("四种转弯角度互不相同", true,
                cLeftDown != cDownRight && cLeftDown != cRightUp && cLeftDown != cUpLeft
                        && cDownRight != cRightUp && cDownRight != cUpLeft
                        && cRightUp != cUpLeft);
        check("四种转弯角度都是 90 的倍数", true,
                cLeftDown % 90 == 0 && cDownRight % 90 == 0
                        && cRightUp % 90 == 0 && cUpLeft % 90 == 0);

        // 参数顺序无关：拐角只知道"连着哪两个方向"，不知道先后
        check("拐角参数顺序无关", SpriteSheet.angleForCorner(L, D),
                SpriteSheet.angleForCorner(D, L));

        // 尾尖必须指向"离开身体"的一侧。
        // 断言写成"默认尖端方向旋转后应等于哪个方向"，不写死角度数字：
        // tail.png 实测尖端朝左（像素列宽从左端 4px 单调递增到右端 38px），
        // 换成角度期望值时会被误读成"默认朝右"，从而与素材实际朝向打架。
        SnakeModel.Dir tailDefaultTip = L;
        check("尾接上方 → 尖朝下", D,
                SpriteSheet.rotateDir(tailDefaultTip, SpriteSheet.angleForTail(U)));
        check("尾接下方 → 尖朝上", U,
                SpriteSheet.rotateDir(tailDefaultTip, SpriteSheet.angleForTail(D)));
        check("尾接左方 → 尖朝右", R,
                SpriteSheet.rotateDir(tailDefaultTip, SpriteSheet.angleForTail(L)));
        check("尾接右方 → 尖朝左", L,
                SpriteSheet.rotateDir(tailDefaultTip, SpriteSheet.angleForTail(R)));

        // 降级路径：素材不存在时必须返回 null，让调用方退回矢量绘制，
        // 而不是抛异常导致游戏起不来。
        check("素材目录不存在时返回 null", null,
                SpriteSheet.load(new java.io.File("assets/__not_exist__")));
        check("素材目录为 null 时返回 null", null, SpriteSheet.load(null));

        // 用真实素材渲染一条 L 形蛇，确认整条链路（加载 → 拼接 → 绘制）不崩
        var sheet = SpriteSheet.load(new java.io.File("assets/hand"));
        if (sheet == null) {
            System.out.println("  [跳过] assets/hand 不存在，未跑素材渲染测试");
        } else {
            var img = new BufferedImage(400, 400, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            try {
                Theme.hint(g);
                var path = new java.util.ArrayList<SnakeModel.Cell>();
                path.add(new SnakeModel.Cell(0, 0));
                path.add(new SnakeModel.Cell(1, 0));
                path.add(new SnakeModel.Cell(2, 0));
                path.add(new SnakeModel.Cell(2, 1));
                path.add(new SnakeModel.Cell(2, 2));
                sheet.paintSnake(g, path, 40, 100, 100);
                sheet.paintApple(g, new SnakeModel.Cell(0, 2), 40, 100, 100);
            } finally {
                g.dispose();
            }
            check("素材渲染后画布非空", true, countNotTransparent(img) > 2000);
        }
    }

    /**
     * 偏好文件容错：坏文件必须回落默认值，越界值必须被夹回，且一律不抛异常。
     *
     * <p>为什么测这个：配置文件是"用户可能手改"的输入，也是最容易在
     * 升级后残留旧格式的地方。它的契约是<b>坏掉不影响主流程</b>——
     * 顶多回到默认皮肤和音量，绝不能让游戏起不来。
     *
     * <p>这些用例只依赖文件 IO，不需要 AWT，所以能在这里跑而不是靠探针。
     * 这正是把 Settings 从 SnakeGame 里拆出来的收益。
     */
    private static void settingsRobustness() {
        var dir = new java.io.File("out/_selftest_settings");
        dir.mkdirs();

        // 1. 正常往返：存进去什么，读出来就是什么
        var s = Settings.defaults();
        s.setStyle(2);
        s.setVolume(35);
        s.setMuted(true);
        var f = new java.io.File(dir, "normal");
        s.save(f.toPath());
        var back = Settings.load(f.toPath());
        check("偏好往返：风格", 2, back.style());
        check("偏好往返：音量", 35, back.volume());
        check("偏好往返：静音", true, back.muted());

        // 2. 越界值夹回区间，而不是原样接受
        var over = new java.io.File(dir, "over");
        write(over, "style=99\nvolume=999\n");
        var so = Settings.load(over.toPath());
        check("风格越界夹回上界", Settings.STYLE_COUNT - 1, so.style());
        check("音量越界夹回 100", 100, so.volume());

        var neg = new java.io.File(dir, "neg");
        write(neg, "volume=-50\n");
        check("音量负数夹回 0", 0, Settings.load(neg.toPath()).volume());

        // 3. 坏内容一律回落默认值，不抛异常
        var garbage = new java.io.File(dir, "garbage");
        write(garbage, "style=abc\nvolume=xyz\n");
        var sg = Settings.load(garbage.toPath());
        check("非数字值回落默认风格", Settings.defaults().style(), sg.style());
        check("非数字值回落默认音量", Settings.defaults().volume(), sg.volume());

        var noEq = new java.io.File(dir, "noeq");
        write(noEq, "style\nvolume\n");
        check("缺等号回落默认风格", Settings.defaults().style(),
                Settings.load(noEq.toPath()).style());

        // 4. 局部损坏不影响其他键：一个键写坏了，旁边好的键仍要生效
        var partial = new java.io.File(dir, "partial");
        write(partial, "style=abc\nvolume=42\n");
        var sp = Settings.load(partial.toPath());
        check("坏键不影响好键：风格回落", Settings.defaults().style(), sp.style());
        check("坏键不影响好键：音量仍生效", 42, sp.volume());

        // 5. 文件不存在与 null 路径
        check("偏好文件不存在返回默认音量", Settings.defaults().volume(),
                Settings.load(new java.io.File(dir, "__not_exist__").toPath()).volume());
        check("偏好路径为 null 返回默认", Settings.defaults().style(),
                Settings.load(null).style());
    }

    /** 写测试文件，忽略异常（父目录已建）。 */
    private static void write(java.io.File f, String content) {
        try {
            java.nio.file.Files.writeString(f.toPath(), content);
        } catch (java.io.IOException e) {
            System.out.println("  [注意] 写入测试文件失败: " + e.getMessage());
        }
    }

    /**
     * 素材接线：验证 {@code BoardPanel} 真的用上了 {@code setSprite} 传进来的素材。
     *
     * <p>为什么必须测：这段代码曾经「写完了但没接线」——{@code SpriteSheet} 的加载、
     * 拼接、角度计算全部由自检覆盖且全绿，唯独 {@code BoardPanel.paintSnake} 里
     * 没有调用它，于是换肤功能上线后画面仍是一模一样的矢量蛇。
     * 纯函数测得再全，也覆盖不到「有没有人调用它」。
     *
     * <p>判据只看像素：同一个局面渲染两次，接素材后画面必须变。
     * 不比较具体画法，所以以后调素材细节不会让这条测试假红。
     */
    private static void spriteWiring() {
        var model = new SnakeModel(20, 20);
        BufferedImage plain = render(model, SnakeGame.Phase.RUNNING, 600, 600);

        var sheet = SpriteSheet.load(new java.io.File("assets/hand"));
        if (sheet == null) {
            System.out.println("  [跳过] assets/hand 不存在，未跑素材接线测试");
            return;
        }

        var panel = new BoardPanel(model);
        panel.setSize(600, 600);
        panel.setPhase(SnakeGame.Phase.RUNNING);
        // 必须与 render() 的推进保持一致：食物有呼吸脉冲，timeMs 不同，
        // 苹果半径就差一点点，会留下上百像素的边缘差异被误判成"没退回矢量"。
        panel.animate(80);
        panel.setSprite(sheet);
        var img = new BufferedImage(600, 600, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            panel.paint(g);
        } finally {
            g.dispose();
        }

        int diff = countDiffPixels(plain, img);
        // 阈值取 500：蛇与苹果约占数千像素，真接上必然远超此数；
        // 若只是抗锯齿抖动则只有零散几十像素。
        check("接入素材后画面必须改变（防素材未接线）", true, diff > 500);

        // 传 null 必须退回矢量：画面要回到与初始一致的像素
        panel.setSprite(null);
        var back = new BufferedImage(600, 600, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = back.createGraphics();
        try {
            panel.paint(g2);
        } finally {
            g2.dispose();
        }
        check("setSprite(null) 退回矢量绘制", 0, countDiffPixels(plain, back));
    }

    private static int countDiffPixels(BufferedImage a, BufferedImage b) {
        int w = Math.min(a.getWidth(), b.getWidth());
        int h = Math.min(a.getHeight(), b.getHeight());
        int n = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    n++;
                }
            }
        }
        return n;
    }

    private static int countNotTransparent(BufferedImage img) {
        int n = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if ((img.getRGB(x, y) >>> 24) != 0) {
                    n++;
                }
            }
        }
        return n;
    }
}
