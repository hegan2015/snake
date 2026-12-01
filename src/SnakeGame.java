import com.formdev.flatlaf.FlatLightLaf;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;

/**
 * 应用外壳：FlatLaf 控件负责"商业化观感"，{@link BoardPanel} 负责游戏场面。
 *
 * <p><b>为什么用 FlatLaf</b>：Swing 默认的 Metal 观感停留在 2005 年。FlatLaf 是
 * IntelliJ IDEA / Android Studio 在用的 LAF（Apache-2.0），一个 jar 就能把
 * JButton / JSlider / JToggleButton 变成现代扁平风格。手写一套像素级的按钮、
 * 滑块、开关是重复造轮子，且做不出 hover / focus / disabled 的全套状态。
 *
 * <p><b>分工</b>：外壳（HUD 卡片、按钮、滑块）交给 FlatLaf；棋盘必须自绘，
 * 因为蛇和食物是连续图形，用控件拼不出来。
 *
 * <p><b>状态机</b>：{@code READY → RUNNING ⇄ PAUSED → OVER →(重开) RUNNING}。
 * 逻辑推进与渲染解耦：60fps 的 Timer 只负责渲染与累积，真正的步进由
 * {@link #stepMs()} 决定，所以改帧率不影响难度。
 */
public final class SnakeGame {

    /** 游戏阶段。BoardPanel 也读它来决定画不画遮罩。 */
    public enum Phase { READY, RUNNING, PAUSED, OVER }

    private static final int COLS = 20;
    private static final int ROWS = 20;

    /** 基准步进间隔与最快间隔（毫秒）。分数越高越快，但有下限。 */
    private static final double STEP_BASE_MS = 155;
    private static final double STEP_MIN_MS = 72;
    /** 每得多少分加速一档。 */
    private static final int SPEEDUP_PER = 10;

    /** 渲染帧间隔，约 60fps。只影响动画流畅度，不影响游戏速度。 */
    private static final int FRAME_MS = 16;

    private final SnakeModel model = new SnakeModel(COLS, ROWS);
    private final SoundPlayer sound;
    private final Path scoreFile;

    /** 偏好文件路径，与 {@link #scoreFile} 同目录。 */
    private final Path settingsFile;

    /** 玩家偏好。构造时读入，UI 变更时写回。 */
    private final Settings settings;
    private final BoardPanel board;

    private Phase phase = Phase.READY;
    private int highScore;

    private double accMs;
    private long lastNanos;

    // ---- 控件
    private JFrame frame;
    private JLabel scoreValue;
    private JLabel bestValue;
    private JLabel lengthValue;
    private JLabel speedValue;
    private JLabel audioStatus;
    private JButton primaryBtn;
    private JToggleButton soundBtn;
    private JSlider volumeSlider;
    private JComboBox<String> styleBox;

    public SnakeGame(SoundPlayer sound, Path scoreFile) {
        this.sound = sound;
        this.scoreFile = scoreFile;
        // 偏好文件与最高分同目录：状态跟着项目走，换目录复制一份就是新玩家
        this.settingsFile = scoreFile == null ? null : scoreFile.resolveSibling(".settings");
        this.settings = Settings.load(settingsFile);
        this.highScore = loadHighScore();
        this.board = new BoardPanel(model);

        // 音量与静音在构造期就应用：buildToolbar 里读 sound.volume() 做滑块初值，
        // 若此时还没设进去，滑块会先显示默认值再被改，肉眼可见地跳一下。
        sound.setVolume(settings.volume() / 100f);
        if (settings.muted() && sound.isEnabled()) {
            sound.toggle();
        }
    }

    // --------------------------------------------------------------- 入口

    public static void main(String[] args) {
        installLookAndFeel();
        SoundPlayer sound = new SoundPlayer(0.7f);
        Path scoreFile = Path.of(System.getProperty("snake.home", "."), ".highscore");

        SwingUtilities.invokeLater(() -> new SnakeGame(sound, scoreFile).show());
    }

    /**
     * 配置 FlatLaf。必须在创建任何 Swing 组件之前调用。
     *
     * <p>{@code defaultFont} 这一项是关键：FlatLaf 自带的字体不含中文字形，
     * 不覆盖的话所有中文都会退回系统默认字体，粗细和行高与本项目其他文字不一致。
     *
     * <p><b>A 版（明色）：</b>外壳从 {@code FlatDarkLaf} 换成 {@code FlatLightLaf}。
     * 这一步不能省——画布改成暖白后，若外壳仍是深蓝，边框与画布会像两个程序拼在一起。
     */
    static void installLookAndFeel() {
        FlatLightLaf.setup();

        // FlatLaf 的圆角与控件外观通过 UIManager 键控制，不用改任何组件代码
        UIManager.put("Component.arc", 12);
        UIManager.put("Button.arc", 12);
        UIManager.put("TextComponent.arc", 10);
        UIManager.put("Component.focusWidth", 1);
        UIManager.put("Button.margin", new java.awt.Insets(8, 18, 8, 18));
        UIManager.put("Slider.thumbWidth", 14);
        UIManager.put("Slider.trackWidth", 4);

        // 与画布同一套色板：暖白页面 + 细描边 + 赤陶强调
        UIManager.put("Panel.background", Theme.BG);
        UIManager.put("Component.borderColor", Theme.BOARD_BORDER);
        UIManager.put("Button.background", Theme.BUTTON_BG);
        UIManager.put("Button.hoverBackground", Theme.BUTTON_HOVER);
        UIManager.put("Button.foreground", Theme.TEXT);
        UIManager.put("Label.foreground", Theme.TEXT);
        UIManager.put("ToggleButton.background", Theme.BUTTON_BG);
        UIManager.put("ToggleButton.selectedBackground", Theme.ACCENT);
        UIManager.put("ToggleButton.selectedForeground", Theme.ON_ACCENT);
        UIManager.put("Slider.thumbColor", Theme.ACCENT);
        UIManager.put("Slider.trackColor", Theme.BOARD_BORDER);

        UIManager.put("defaultFont", Theme.font(Font.PLAIN, 13));
    }

    private void show() {
        frame = new JFrame("贪吃蛇 · Snake");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setLayout(new BorderLayout());
        ((JComponent) frame.getContentPane()).setBackground(Theme.BG);

        frame.add(buildHeader(), BorderLayout.NORTH);
        frame.add(board, BorderLayout.CENTER);
        frame.add(buildToolbar(), BorderLayout.SOUTH);

        installKeyBindings();
        applyStyle(styleBox.getSelectedIndex());   // 启动即套用默认素材风格

        frame.setSize(980, 880);
        frame.setMinimumSize(new Dimension(720, 700));
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);

        lastNanos = System.nanoTime();
        Timer timer = new Timer(FRAME_MS, e -> tick());
        timer.setCoalesce(true);
        timer.start();

        syncUi();
    }

    // ------------------------------------------------------------- 界面搭建

    /** 顶部：标题 + 四张统计卡。 */
    private JComponent buildHeader() {
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.setBorder(BorderFactory.createEmptyBorder(18, 22, 6, 22));

        JPanel titleBox = new JPanel(new GridLayout(2, 1, 0, 2));
        titleBox.setOpaque(false);
        JLabel title = new JLabel("贪吃蛇");
        title.setFont(Theme.font(Font.BOLD, 22));
        JLabel sub = new JLabel("SNAKE · 方向键 / WASD 控制");
        sub.setFont(Theme.font(Font.PLAIN, 11.5f));
        sub.setForeground(Theme.TEXT_DIM);
        titleBox.add(title);
        titleBox.add(sub);
        header.add(titleBox, BorderLayout.WEST);

        scoreValue = valueLabel(Theme.ACCENT);
        bestValue = valueLabel(Theme.TEXT);
        lengthValue = valueLabel(Theme.TEXT);
        speedValue = valueLabel(Theme.SUCCESS);

        JPanel cards = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        cards.setOpaque(false);
        cards.add(card("本局得分", scoreValue));
        cards.add(card("最高分", bestValue));
        cards.add(card("长度", lengthValue));
        cards.add(card("速度", speedValue));
        header.add(cards, BorderLayout.EAST);
        return header;
    }

    private JLabel valueLabel(Color c) {
        JLabel l = new JLabel("0");
        l.setFont(Theme.font(Font.BOLD, 20));
        l.setForeground(c);
        return l;
    }

    /** 一张统计卡：小标题在上，数值在下，圆角深色底。 */
    private JComponent card(String label, JLabel value) {
        JPanel p = new CardPanel();
        p.setLayout(new GridLayout(2, 1, 0, 1));
        p.setBorder(BorderFactory.createEmptyBorder(9, 15, 9, 15));

        JLabel l = new JLabel(label);
        l.setFont(Theme.font(Font.PLAIN, 10.5f));
        l.setForeground(Theme.TEXT_DIM);
        p.add(l);
        p.add(value);
        p.setPreferredSize(new Dimension(96, 58));
        return p;
    }

    /** 底部工具栏：主操作 + 声音开关 + 音量 + 音频状态。 */
    private JComponent buildToolbar() {
        JPanel bar = new JPanel(new BorderLayout(12, 0));
        bar.setOpaque(false);
        bar.setBorder(BorderFactory.createEmptyBorder(8, 22, 16, 22));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        left.setOpaque(false);

        primaryBtn = new JButton("开始游戏");
        primaryBtn.setFont(Theme.font(Font.BOLD, 13));
        primaryBtn.setBackground(Theme.ACCENT);
        primaryBtn.setForeground(Theme.ON_ACCENT);
        primaryBtn.setFocusable(false);   // 避免空格键被按钮抢走
        primaryBtn.addActionListener(e -> primaryAction());
        left.add(primaryBtn);

        JButton restart = new JButton("重新开始");
        restart.setFocusable(false);
        restart.addActionListener(e -> restart());
        left.add(restart);

        bar.add(left, BorderLayout.WEST);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        right.setOpaque(false);

        // 素材风格：放在声音控件左侧。切换立即生效，不需要重开一局——
        // 素材只影响"怎么画"，与规则无关，也就没有理由要求重启。
        styleBox = new JComboBox<>(new String[]{"手绘马克笔", "像素街机", "水彩晕染", "矢量绘制"});
        styleBox.setFont(Theme.font(Font.PLAIN, 12));
        styleBox.setFocusable(false);
        styleBox.setPreferredSize(new Dimension(116, 28));
        // 先设初值再挂监听：反过来的话设初值本身就会触发一次 action，
        // 刚启动就写盘一次，既没必要也会把用户改坏的文件悄悄"修好"。
        styleBox.setSelectedIndex(settings.style());
        styleBox.addActionListener(e -> {
            applyStyle(styleBox.getSelectedIndex());
            settings.setStyle(styleBox.getSelectedIndex());
            settings.save(settingsFile);
        });
        right.add(styleBox);

        audioStatus = new JLabel();
        audioStatus.setFont(Theme.font(Font.PLAIN, 11));
        audioStatus.setForeground(Theme.TEXT_DIM);
        right.add(audioStatus);

        soundBtn = new JToggleButton(sound.isEnabled() ? "声音 开" : "声音 关");
        soundBtn.setSelected(sound.isEnabled());
        soundBtn.setFocusable(false);
        soundBtn.addActionListener(e -> toggleSound());
        right.add(soundBtn);

        volumeSlider = new JSlider(0, 100, Math.round(sound.volume() * 100));
        volumeSlider.setPreferredSize(new Dimension(110, 28));
        volumeSlider.setOpaque(false);
        volumeSlider.setFocusable(false);
        volumeSlider.addChangeListener(e -> {
            sound.setVolume(volumeSlider.getValue() / 100f);
            // 调音量时给个即时反馈。拖到 0 就不响，避免用户以为坏了
            if (!volumeSlider.getValueIsAdjusting() && volumeSlider.getValue() > 0) {
                sound.play(SoundPlayer.Sfx.TURN);
            }
            // 只在松手时写盘：拖动过程中会连续触发 change 事件，
            // 每帧都写一次文件纯属浪费，而且频繁小文件写有损坏风险。
            if (!volumeSlider.getValueIsAdjusting()) {
                settings.setVolume(volumeSlider.getValue());
                settings.save(settingsFile);
            }
        });
        right.add(volumeSlider);

        bar.add(right, BorderLayout.EAST);
        return bar;
    }

    /**
     * 套用素材风格。{@code index} 对应 {@link #buildToolbar()} 里下拉框的顺序，
     * 最后一项是「矢量绘制」。
     *
     * <p>素材路径基于 {@code snake.home} 而不是当前工作目录：从别的目录启动时
     * 相对路径 {@code assets/hand} 会解析到错误位置，画面就悄悄退回矢量了。
     *
     * <p>加载失败（目录没了、png 损坏）时 {@link SpriteSheet#load} 返回 null，
     * 这里直接转成矢量绘制，不弹错误框——素材是表现层，坏了不该拦住游戏。
     */
    private void applyStyle(int index) {
        if (index < 0 || index >= STYLE_DIRS.length) {
            return;
        }
        String dir = STYLE_DIRS[index];
        if (dir == null) {
            board.setSprite(null);   // 「矢量绘制」
            return;
        }
        Path assets = Path.of(System.getProperty("snake.home", "."), "assets", dir);
        board.setSprite(SpriteSheet.load(assets.toFile()));
    }

    /** 与下拉框选项一一对应的素材目录；{@code null} 表示矢量绘制。 */
    private static final String[] STYLE_DIRS = {"hand", "pixel", "water", null};

    /**
     * 键盘绑定用 InputMap，而不是 KeyListener。
     *
     * <p>KeyListener 要求组件持有焦点，一旦焦点跑到按钮上（哪怕只是 Tab 一下）
     * 方向键就失灵了，是很常见的"游戏突然不能操作"来源。InputMap 配
     * {@code WHEN_IN_FOCUSED_WINDOW} 后，只要窗口在前台就能响应。
     */
    private void installKeyBindings() {
        JComponent root = frame.getRootPane();
        bind(root, KeyEvent.VK_UP, "up", () -> steer(SnakeModel.Dir.UP));
        bind(root, KeyEvent.VK_W, "w", () -> steer(SnakeModel.Dir.UP));
        bind(root, KeyEvent.VK_DOWN, "down", () -> steer(SnakeModel.Dir.DOWN));
        bind(root, KeyEvent.VK_S, "s", () -> steer(SnakeModel.Dir.DOWN));
        bind(root, KeyEvent.VK_LEFT, "left", () -> steer(SnakeModel.Dir.LEFT));
        bind(root, KeyEvent.VK_A, "a", () -> steer(SnakeModel.Dir.LEFT));
        bind(root, KeyEvent.VK_RIGHT, "right", () -> steer(SnakeModel.Dir.RIGHT));
        bind(root, KeyEvent.VK_D, "d", () -> steer(SnakeModel.Dir.RIGHT));

        bind(root, KeyEvent.VK_SPACE, "space", this::primaryAction);
        bind(root, KeyEvent.VK_ENTER, "enter", () -> {
            if (phase == Phase.OVER) {
                restart();
            } else {
                primaryAction();
            }
        });
        bind(root, KeyEvent.VK_ESCAPE, "esc", () -> {
            if (phase == Phase.RUNNING) {
                setPhase(Phase.PAUSED);
            }
        });
        bind(root, KeyEvent.VK_M, "mute", this::toggleSound);
    }

    private interface Action {
        void run();
    }

    private void bind(JComponent c, int keyCode, String name, Action action) {
        String id = "snake." + name;
        c.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(keyCode, 0), id);
        c.getActionMap().put(id, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                action.run();
            }
        });
    }

    // ------------------------------------------------------------- 状态控制

    private void primaryAction() {
        switch (phase) {
            case READY -> start();
            case RUNNING -> setPhase(Phase.PAUSED);
            case PAUSED -> setPhase(Phase.RUNNING);
            case OVER -> restart();
        }
    }

    private void start() {
        accMs = 0;
        setPhase(Phase.RUNNING);
        sound.play(SoundPlayer.Sfx.START);
    }

    private void restart() {
        model.reset();
        accMs = 0;
        setPhase(Phase.RUNNING);
        sound.play(SoundPlayer.Sfx.START);
        syncUi();
    }

    /**
     * 方向输入。READY 态按方向键直接开局并朝那个方向，省掉"先点开始"，
     * OVER 态按方向键重开——玩家输了第一反应就是接着按方向键。
     */
    private void steer(SnakeModel.Dir d) {
        switch (phase) {
            case READY -> {
                setPhase(Phase.RUNNING);
                sound.play(SoundPlayer.Sfx.START);
                model.turn(d);
            }
            // 只在转向真被接受时给反馈音：反向/同向输入是被忽略的，
            // 若照样响一声，玩家会以为操作生效了却看到蛇没转，反而更困惑
            case RUNNING -> {
                if (model.turn(d)) {
                    sound.play(SoundPlayer.Sfx.TURN);
                }
            }
            case OVER -> restart();
            case PAUSED -> { /* 暂停时不响应方向，避免误触改向 */ }
        }
    }

    private void setPhase(Phase p) {
        if (phase == p) {
            return;
        }
        // 暂停音只在"主动暂停"时响；进入 OVER 时由 onGameOver 放死亡音
        if (p == Phase.PAUSED) {
            sound.play(SoundPlayer.Sfx.PAUSE);
        }
        phase = p;
        board.setPhase(p);
        syncUi();
    }

    private void toggleSound() {
        boolean on = sound.toggle();
        soundBtn.setSelected(on);
        soundBtn.setText(on ? "声音 开" : "声音 关");
        if (on) {
            sound.play(SoundPlayer.Sfx.TURN);
        }
        settings.setMuted(!on);
        settings.save(settingsFile);
    }

    /** 把状态同步到所有控件。所有 UI 文案变化都收在这一个方法里。 */
    private void syncUi() {
        primaryBtn.setText(switch (phase) {
            case READY -> "开始游戏";
            case RUNNING -> "暂停";
            case PAUSED -> "继续";
            case OVER -> "再来一局";
        });
        scoreValue.setText(String.valueOf(model.score()));
        bestValue.setText(String.valueOf(highScore));
        lengthValue.setText(String.valueOf(model.body().size()));
        speedValue.setText(String.format("%.1fx", STEP_BASE_MS / stepMs()));

        if (!sound.isAvailable()) {
            audioStatus.setText("无音频设备");
            audioStatus.setForeground(Theme.FOOD);
            soundBtn.setEnabled(false);
            volumeSlider.setEnabled(false);
        } else if (!sound.isEnabled()) {
            audioStatus.setText("已静音");
            audioStatus.setForeground(Theme.TEXT_DIM);
        } else {
            audioStatus.setText("音频就绪");
            audioStatus.setForeground(Theme.SUCCESS);
        }
        if (frame != null) {
            frame.setTitle("贪吃蛇 · Snake   " + model.score() + " 分");
        }
    }

    // -------------------------------------------------------------- 主循环

    private void tick() {
        long now = System.nanoTime();
        double dt = (now - lastNanos) / 1_000_000.0;
        lastNanos = now;
        if (dt < 0) {
            dt = 0;
        }
        // 拖动窗口标题栏会让事件循环停摆，恢复后 dt 可能是几百毫秒。
        // 不夹住的话累积器一口气走好几步，玩家看到蛇"瞬移"并撞墙。
        if (dt > 120) {
            dt = 120;
        }

        board.animate(dt);

        if (phase == Phase.RUNNING) {
            accMs += dt;
            int guard = 0;
            while (accMs >= stepMs() && guard++ < 3) {
                accMs -= stepMs();
                int before = model.body().size();
                model.step();
                if (model.body().size() > before) {
                    sound.play(SoundPlayer.Sfx.EAT);
                    // 吃到食物必须立刻刷新统计卡：得分、长度、速度都在这一步变化。
                    //
                    // 这里原本只播了音效。因为 tick() 不调 syncUi()，而 syncUi()
                    // 又只在开局/重开/状态切换/结束时被调用，结果是整局游玩中顶部
                    // 四张卡片的数字停在开局值，直到死亡遮罩出现才跳到总分——
                    // 玩家在吃到食物时看不到任何数字反馈。
                    //
                    // 不放在每帧末尾调用：那会以 60fps 的频率对 5 个 JLabel 重复
                    // setText 并改一次窗口标题，而这些值绝大多数帧都不变。
                    // 吃食物是低频事件，就地刷新最省。
                    syncUi();
                }
                if (model.isOver()) {
                    onGameOver();
                    break;
                }
            }
            if (accMs >= stepMs()) {
                accMs = 0;
            }
        }
        board.repaint();
    }

    /**
     * 当前步进间隔。分数越高越快，但有下限。
     *
     * <p>下限的意义：不设下限时高分段每帧走好几格，玩家没有任何反应窗口，
     * 体验是"突然暴毙"而不是"变难了"。
     */
    private double stepMs() {
        double s = STEP_BASE_MS - (model.score() / SPEEDUP_PER) * 8.0;
        return Math.max(STEP_MIN_MS, s);
    }

    private void onGameOver() {
        if (model.score() > highScore) {
            highScore = model.score();
            saveHighScore(highScore);
        }
        setPhase(Phase.OVER);
        sound.play(model.isWon() ? SoundPlayer.Sfx.WIN : SoundPlayer.Sfx.DIE);
        syncUi();
    }

    // ------------------------------------------------------- 最高分持久化

    private int loadHighScore() {
        try {
            if (scoreFile != null && Files.isReadable(scoreFile)) {
                // clamp 到 0：Integer.parseInt 能正常解析负数，不会抛异常，
                // 于是文件里若写着 -100，最高分卡片就真的显示 -100。
                // catch 兜不住这条——它不是异常，是一个"合法但无意义"的值。
                // 分数是计数，不可能为负，读进来就夹回去。
                return Math.max(0, Integer.parseInt(Files.readString(scoreFile).trim()));
            }
        } catch (Exception ignored) {
            // 文件损坏或内容不是数字，当作没有记录。最高分不值得让程序启动失败
        }
        return 0;
    }

    private void saveHighScore(int v) {
        if (scoreFile == null) {
            return;
        }
        try {
            Path parent = scoreFile.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(scoreFile, Integer.toString(v));
        } catch (Exception ignored) {
            // 只读目录、磁盘满都不该影响游戏本身
        }
    }

    // ------------------------------------------------------------- 内部类

    /** 圆角卡片容器。FlatLaf 的 JPanel 画直角，这里补上圆角与描边。 */
    private static final class CardPanel extends JPanel {
        CardPanel() {
            setOpaque(false);
            setBackground(Theme.CARD);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            try {
                Theme.hint(g);
                Theme.fillRound(g, 0, 0, getWidth(), getHeight(), 12, Theme.CARD);
                Theme.strokeRound(g, 0.5, 0.5, getWidth() - 1.0, getHeight() - 1.0,
                        12, Theme.BOARD_BORDER, 1f);
            } finally {
                g.dispose();
            }
            super.paintComponent(g0);
        }
    }

    /** 供 BoardPanel 等外部读取的只读视图，避免把整个 SnakeGame 暴露出去。 */
    Phase phase() {
        return phase;
    }
}
