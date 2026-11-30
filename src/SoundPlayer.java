import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;

/**
 * 音效播放器：把 {@link SoundSynth} 合成的 PCM 送去声卡。
 *
 * <p>三个必须处理好的现实问题：
 *
 * <p><b>1. 不能阻塞 EDT。</b>{@code SourceDataLine.write()} 会阻塞到缓冲区有空间为止，
 * 一个 400ms 的死亡音就能让界面卡死 400ms。所以播放一律交给后台线程。
 *
 * <p><b>2. 连打不能堆积。</b>玩家一秒能吃两个食物，任务排队会让"第二个音"在
 * 几百毫秒后才响，听感上完全错位。这里用容量 4 的队列 + 丢弃最旧策略：
 * 新音效永远优先，旧的没播就被扔掉。
 *
 * <p><b>3. 没声卡不能崩。</b>CI、容器、SSH 环境、被独占的音频设备都可能让
 * {@code getLine} 抛 {@link LineUnavailableException}。构造时探测一次，
 * 失败则整体降级为静默——游戏功能一行不少，只是没声音。
 */
final class SoundPlayer implements AutoCloseable {

    /** 音效种类。具体波形参数集中在 {@link #samplesFor}，改音色只动那一个方法。 */
    enum Sfx { EAT, TURN, DIE, START, PAUSE, WIN }

    /** 全项目统一的音频格式：44.1kHz / 16bit / 单声道 / 小端有符号。 */
    private static final AudioFormat FORMAT =
            new AudioFormat(SoundSynth.RATE, 16, 1, true, false);

    /** 是否探测到可用输出设备。false 时所有 play() 都是空操作。 */
    private final boolean available;
    /** 探测失败的原因，供 UI 展示与排查。 */
    private final String unavailableReason;

    private final ThreadPoolExecutor exec;

    private volatile boolean enabled = true;
    private volatile float volume;

    public SoundPlayer() {
        this(0.7f);
    }

    public SoundPlayer(float volume) {
        this.volume = Math.max(0f, Math.min(1f, volume));
        // --mute 由 run.sh 传 -Dsnake.mute=true，允许用户一启动就静音
        this.enabled = !Boolean.getBoolean("snake.mute");
        this.exec = new ThreadPoolExecutor(
                1, 1, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(4),
                r -> {
                    Thread t = new Thread(r, "snake-sfx");
                    t.setDaemon(true);   // 守护线程，关窗即退，不拖住 JVM
                    return t;
                },
                new ThreadPoolExecutor.DiscardOldestPolicy());

        String reason = null;
        try {
            DataLine.Info info = new DataLine.Info(SourceDataLine.class, FORMAT);
            if (!AudioSystem.isLineSupported(info)) {
                reason = "声卡不支持 " + SoundSynth.RATE + "Hz/16bit 单声道输出";
            } else {
                // 真正 open 一次再关，确认设备可用（isLineSupported 只查能力不查占用）
                try (SourceDataLine probe = (SourceDataLine) AudioSystem.getLine(info)) {
                    probe.open(FORMAT);
                }
            }
        } catch (LineUnavailableException | IllegalArgumentException e) {
            reason = "无法打开音频设备: " + e.getMessage();
        } catch (Throwable t) {
            // 某些无头环境会抛 UnsatisfiedLinkError 一类的 Error，一并兜住
            reason = "音频初始化异常: " + t;
        }
        this.unavailableReason = reason;
        this.available = reason == null;

        if (!available) {
            exec.shutdownNow();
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

    void setEnabled(boolean on) {
        this.enabled = on;
    }

    /** 切换静音，返回切换后的状态。 */
    boolean toggle() {
        enabled = !enabled;
        return enabled;
    }

    float volume() {
        return volume;
    }

    void setVolume(float v) {
        this.volume = Math.max(0f, Math.min(1f, v));
    }

    /**
     * 异步播放一个音效。立即返回；实际发声在后台线程。
     *
     * <p>静音、音量 0、无设备三种情况都直接返回，不排队——
     * 静音时还往队列里塞任务纯属浪费。
     */
    void play(Sfx sfx) {
        if (!available || !enabled || volume <= 0f) {
            return;
        }
        short[] pcm = samplesFor(sfx);
        if (pcm == null || pcm.length == 0) {
            return;
        }
        float gain = volume;
        exec.execute(() -> write(pcm, gain));
    }

    /**
     * 各音效的波形定义。这里是唯一调音色的地方。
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

    /**
     * 真正写设备。每个音效单独 open 一条 line、写完 drain 再 close。
     *
     * <p>为什么不复用一条常开的 line：音效之间需要能互相打断，
     * 复用一条线就得自己管理写入队列和中断标志，复杂度远超收益。
     * 这里的音效都很短（≤550ms），open/close 的开销（约几毫秒）可以接受。
     */
    private void write(short[] pcm, float gain) {
        DataLine.Info info = new DataLine.Info(SourceDataLine.class, FORMAT);
        try (SourceDataLine line = (SourceDataLine) AudioSystem.getLine(info)) {
            line.open(FORMAT);
            line.start();
            byte[] bytes = new byte[pcm.length * 2];
            for (int i = 0; i < pcm.length; i++) {
                // 音量在写设备时施加，这样同一个波形可以按不同音量复用
                int v = Math.round(pcm[i] * gain);
                v = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, v));
                bytes[i * 2] = (byte) (v & 0xFF);            // 小端：低字节在前
                bytes[i * 2 + 1] = (byte) ((v >> 8) & 0xFF);
            }
            line.write(bytes, 0, bytes.length);
            line.drain();   // 等缓冲区播完再 close，否则尾音被截断
        } catch (Exception ignored) {
            // 播放期间设备被拔了/被抢占了，静默放弃这一声，不影响游戏
        }
    }

    @Override
    public void close() {
        exec.shutdownNow();
    }
}
