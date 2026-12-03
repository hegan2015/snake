import java.util.ArrayList;
import java.util.List;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;

/**
 * 音效播放器：把 {@link SoundSynth} 合成的 PCM 送去声卡。
 *
 * <p><b>结构：一条常开的 {@link SourceDataLine} + 一个混音线程。</b>
 * {@link #play} 只把波形放进声部表就返回；混音线程每次取 10ms 一块，
 * 把所有在播声部<b>逐样本相加</b>后写进设备。
 *
 * <p>四个必须处理好的现实问题：
 *
 * <p><b>1. 不能阻塞 EDT。</b>{@code SourceDataLine.write()} 会阻塞到缓冲区有空间为止，
 * 一个 400ms 的死亡音就能让界面卡死 400ms。所以写入一律交给后台线程。
 *
 * <p><b>2. 音效必须能叠加。</b>如果每声单独 open 一条线、写完 drain 再 close，
 * 则播放是严格串行的：420ms 的死亡音期间，玩家吃食物或转向的声音只能排队等它播完，
 * 听感上完全错位。真正的混音是「同时把每个声部的当前样本相加」，
 * 这也是商业游戏的基本做法——同一时刻可以有好几个声部并行。
 *
 * <p><b>3. 连打不能堆积。</b>玩家一秒能吃两个食物、拖音量条能一秒钟触发几十次转向音。
 * 声部表设上限 {@value #VOICE_LIMIT}，满了就丢弃<b>新来</b>的音——正在播的声部
 * 半途被掐会产生"咔"的爆音，而丢一个 16ms 的转向音人耳听不出来。
 *
 * <p><b>4. 没声卡不能崩。</b>CI、容器、SSH 环境、被独占的音频设备都可能让
 * {@code getLine} 抛 {@link LineUnavailableException}。构造时探测一次，
 * 失败则整体降级为静默——游戏功能一行不少，只是没声音。
 */
final class SoundPlayer implements AutoCloseable {

    /** 音效种类。具体波形参数集中在 {@link #samplesFor}，改音色只动那一个方法。 */
    enum Sfx { EAT, TURN, DIE, START, PAUSE, WIN }

    /** 全项目统一的音频格式：44.1kHz / 16bit / 单声道 / 小端有符号。 */
    private static final AudioFormat FORMAT =
            new AudioFormat(SoundSynth.RATE, 16, 1, true, false);

    /** 混音块大小（样本）。441 个样本 = 10ms，听觉上已是"即时"，也让音量改动 10ms 内生效。 */
    static final int BLOCK_FRAMES = SoundSynth.RATE / 100;

    /** 同时可存在的声部上限。正常游戏最多 3~4 个（吃食物 + 转向 + 死亡），16 只是防病态堆叠。 */
    static final int VOICE_LIMIT = 16;

    /** 设备缓冲字节数。2048 字节 ≈ 23ms：既够垫住调度抖动，又不会让音画明显不同步。 */
    private static final int LINE_BUFFER = 2048;

    /** 软限幅的拐点：低于它原样通过，高于它按 tanh 压缩。 */
    private static final double SOFT_KNEE = 0.7;

    /** 是否探测到可用输出设备。false 时所有 play() 都是空操作。 */
    private final boolean available;
    /** 探测失败的原因，供 UI 展示与排查。 */
    private final String unavailableReason;

    /** 常开的输出线；不可用时为 null。 */
    private final SourceDataLine line;

    /** 混音线程；不可用时为 null。 */
    private final Thread mixer;

    /**
     * 各音效的波形，按 {@link Sfx#ordinal()} 索引，构造时合成一次。
     *
     * <p>不每次 play 时现算：合成 420ms 的死亡音要跑 18522 次正弦 + 包络，实测约 2ms，
     * 且每次都要新分配 36KB 数组。play() 是在 EDT 上调用的，这个开销会直接变成掉帧和 GC 抖动。
     * 波形是固定常量，缓存下来最省。
     */
    private final short[][] bank;

    /** 在播声部。读写都必须在 {@link #lock} 内。 */
    private final List<Voice> voices = new ArrayList<>();
    private final Object lock = new Object();

    private volatile boolean enabled = true;
    private volatile float volume;
    private volatile boolean running;

    public SoundPlayer() {
        this(0.7f);
    }

    public SoundPlayer(float volume) {
        this.volume = clamp01(volume);
        // --mute 由 run.sh 传 -Dsnake.mute=true，允许用户一启动就静音
        this.enabled = !Boolean.getBoolean("snake.mute");

        SourceDataLine opened = null;
        String reason = null;
        try {
            DataLine.Info info = new DataLine.Info(SourceDataLine.class, FORMAT);
            if (!AudioSystem.isLineSupported(info)) {
                reason = "声卡不支持 " + SoundSynth.RATE + "Hz/16bit 单声道输出";
            } else {
                // 与老实现不同：这里 open 之后不再 close，整条线常开供混音线程持续写入。
                // 每次播放都 open/close 会带来几毫秒延迟，而且线在关闭期间是无输出的。
                opened = (SourceDataLine) AudioSystem.getLine(info);
                opened.open(FORMAT, LINE_BUFFER);
                opened.start();
            }
        } catch (LineUnavailableException | IllegalArgumentException e) {
            reason = "无法打开音频设备: " + e.getMessage();
        } catch (Throwable t) {
            // 某些无头环境会抛 UnsatisfiedLinkError 一类的 Error，一并兜住
            reason = "音频初始化异常: " + t;
        }
        if (reason != null && opened != null) {
            opened.close();
            opened = null;
        }
        this.line = opened;
        this.unavailableReason = reason;
        this.available = reason == null;

        if (available) {
            this.bank = new short[Sfx.values().length][];
            for (Sfx s : Sfx.values()) {
                bank[s.ordinal()] = samplesFor(s);
            }
            running = true;
            Thread m = new Thread(this::mixLoop, "snake-sfx-mixer");
            m.setDaemon(true);   // 守护线程，关窗即退，不拖住 JVM
            m.start();
            this.mixer = m;
        } else {
            // 没有设备就不合成波形，省掉一次无谓的启动开销
            this.bank = null;
            this.mixer = null;
        }
    }

    /** 是否真的能出声。UI 用它决定要不要显示音频状态。 */
    boolean isAvailable() {
        return available;
    }

    String unavailableReason() {
        return unavailableReason;
    }

    boolean isEnabled() {
        return enabled;
    }

    /**
     * 开关静音。关掉时顺手清空在播声部——否则点了静音后还能听见上一声的尾巴，
     * 像是没生效。
     */
    void setEnabled(boolean on) {
        this.enabled = on;
        if (!on) {
            synchronized (lock) {
                voices.clear();
            }
        }
    }

    /** 切换静音，返回切换后的状态。 */
    boolean toggle() {
        setEnabled(!enabled);
        return enabled;
    }

    float volume() {
        return volume;
    }

    void setVolume(float v) {
        this.volume = clamp01(v);
    }

    /**
     * 异步播放一个音效。立即返回；实际发声在混音线程。
     *
     * <p>静音、音量 0、无设备三种情况都直接返回，不登记声部。
     */
    void play(Sfx sfx) {
        if (!available || !enabled || volume <= 0f) {
            return;
        }
        short[] pcm = bank[sfx.ordinal()];
        if (pcm == null || pcm.length == 0) {
            return;
        }
        synchronized (lock) {
            if (voices.size() >= VOICE_LIMIT) {
                return;   // 满了丢新的，见类注释第 3 点
            }
            voices.add(new Voice(pcm));
        }
    }

    /**
     * 各音效的波形定义。这里是唯一调音色的地方。
     *
     * <p>只在构造时被调用一次（结果存进 {@link #bank}），运行期不再重算。
     *
     * <p>设计意图：吃食物用上行双音（正反馈）、死亡用下行滑音（失落感）、
     * 开始用大三和弦琶音（明亮）、通关用更长的上行琶音（奖励感）。
     * 转向音的频率高、时长极短、音量很低——它的作用是给操作一个"手感反馈"，
     * 不能盖过主音效，否则高频操作时非常吵。
     */
    private short[] samplesFor(Sfx sfx) {
        return switch (sfx) {
            // 吃食物：880Hz 快速上行到 1320Hz，短促清脆
            case EAT -> SoundSynth.sweep(880, 1320, 90, 0.55f);
            // 转向：极轻的短促滴答，只做手感提示。
            // 由 SnakeGame.steer 在"转向真被接受"时播放（见 turn() 的返回值）
            case TURN -> SoundSynth.sweep(1500, 1500, 16, 0.10f);
            // 死亡：440Hz 长滑到 110Hz，一路下沉
            case DIE -> SoundSynth.sweep(440, 110, 420, 0.6f);
            // 开始：C5-E5-G5，三个短音符向上
            case START -> SoundSynth.arpeggio(new double[]{523.25, 659.25, 783.99}, 80, 0.5f);
            // 暂停：单个中音，轻微下行，表示"收起来"
            case PAUSE -> SoundSynth.sweep(420, 330, 70, 0.35f);
            // 通关：五音上行琶音，比开始更长更亮
            case WIN -> SoundSynth.arpeggio(
                    new double[]{523.25, 659.25, 783.99, 1046.50, 1318.51}, 110, 0.6f);
        };
    }

    // ------------------------------------------------------------------ 混音

    /**
     * 混音线程：每 10ms 取一块，把在播声部相加后写设备。
     *
     * <p>没有声部时也照常写静音块。常开的线一旦断流就会欠载，下次再写要重新填充缓冲区，
     * 那一声就会迟上几十毫秒；而写静音的代价只是每 10ms 一次 882 字节的 memset。
     */
    private void mixLoop() {
        int[] acc = new int[BLOCK_FRAMES];
        byte[] out = new byte[BLOCK_FRAMES * 2];
        while (running) {
            // 静音时按增益 0 混音：仍然走同一条路，声部会正常播完并出表，只是听不见
            float gain = enabled ? volume : 0f;
            synchronized (lock) {
                mixFrames(voices, acc, BLOCK_FRAMES, gain);
            }
            encodeFrames(acc, BLOCK_FRAMES, out);
            try {
                line.write(out, 0, out.length);
            } catch (Exception e) {
                // 播放期间设备被拔了/被抢占了：停止混音，游戏其余部分不受影响
                break;
            }
        }
    }

    /**
     * 把一个声部登记进来。声部本身只记波形与播放进度，音量在混音时按主音量施加。
     */
    static final class Voice {
        final short[] pcm;
        int pos;

        Voice(short[] pcm) {
            this.pcm = pcm;
        }

        int remaining() {
            return pcm.length - pos;
        }
    }

    /**
     * 把 {@code voices} 各自的当前样本相加写进 {@code acc} 的前 {@code frames} 个位置，
     * 并推进各声部进度、移除已播完的声部。
     *
     * <p>{@code acc} 会被整块清零后再累加：块的长度固定，声部比块短时后面的位置必须是静音，
     * 否则上一块的残留会变成周期性"嗡嗡"声。
     *
     * <p>纯计算、不碰设备，所以可以被无头自测直接调用。
     *
     * @return 是否还有声部在播（供调用方判断要不要写静音块）
     */
    static boolean mixFrames(List<Voice> voices, int[] acc, int frames, float gain) {
        java.util.Arrays.fill(acc, 0, frames, 0);
        for (var it = voices.iterator(); it.hasNext(); ) {
            Voice v = it.next();
            int n = Math.min(v.remaining(), frames);
            for (int i = 0; i < n; i++) {
                acc[i] += Math.round(v.pcm[v.pos + i] * gain);
            }
            v.pos += n;
            if (v.remaining() <= 0) {
                it.remove();   // 播完即摘，不再参与后续块的混音
            }
        }
        return !voices.isEmpty();
    }

    /**
     * 把累加结果编码成 16bit 小端字节。
     *
     * <p>多个声部相加可能超出 16bit 范围，这里先归一到 ±1 再走 {@link #softClip}：
     * 直接强转 {@code (short)} 会让溢出回绕成反相，听感上是"啪"的一声爆裂。
     */
    static void encodeFrames(int[] acc, int frames, byte[] out) {
        for (int i = 0; i < frames; i++) {
            double s = acc[i] / (double) Short.MAX_VALUE;
            int v = (int) Math.round(softClip(s) * Short.MAX_VALUE);
            v = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, v));
            out[i * 2] = (byte) (v & 0xFF);            // 小端：低字节在前
            out[i * 2 + 1] = (byte) ((v >> 8) & 0xFF);
        }
    }

    /**
     * 软限幅：|s| ≤ {@value #SOFT_KNEE} 时原样通过，超过部分按 tanh 压到 1.0 以内。
     *
     * <p>叠音时的峰值得有个上限，但硬削波会产生刺耳的高次谐波；tanh 是平滑饱和，
     * 过载时听感更接近"变响"而不是"破音"。
     */
    static double softClip(double s) {
        double a = Math.abs(s);
        if (a <= SOFT_KNEE) {
            return s;
        }
        double over = (a - SOFT_KNEE) / (1 - SOFT_KNEE);
        double compressed = SOFT_KNEE + (1 - SOFT_KNEE) * Math.tanh(over);
        return Math.copySign(Math.min(compressed, 1.0), s);
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    @Override
    public void close() {
        running = false;
        // 混音线程阻塞在 write 上最多一个缓冲的时长（≈23ms），join 后关线不会与之打架
        if (mixer != null) {
            try {
                mixer.join(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        synchronized (lock) {
            voices.clear();
        }
        if (line != null) {
            try {
                line.drain();
            } catch (Exception ignored) {
                // 设备已被释放，drain 失败无所谓
            }
            line.close();
        }
    }
}
