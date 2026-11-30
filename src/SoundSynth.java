/**
 * 音效的波形合成：只做数学运算，返回 PCM 样本数组，<b>不接触任何音频设备</b>。
 *
 * <p>这样分层是为了可测：合成是纯函数（输入频率/时长 → 输出样本），
 * 可以在没有声卡的 CI 上直接断言波形性质；而真正"把样本送去发声"的
 * 脏活全在 {@link SoundPlayer} 里。
 *
 * <p>为什么不放 wav 资源：本项目约束是"零外部资源文件"，音频二进制要么进仓库
 * （体积 + 无法 review），要么运行时下载（要联网）。实时合成两个问题都没有，
 * 而且改音色只改一行参数。
 *
 * <p><b>格式</b>：44100Hz、16bit、单声道、signed little-endian。
 * 这是 {@code javax.sound.sampled} 在各平台上兼容性最好的组合。
 */
final class SoundSynth {

    private SoundSynth() {
    }

    /** 采样率。CD 级，听感足够，计算量对本项目可忽略。 */
    static final int RATE = 44100;

    /** 淡入时长（毫秒）。太小会产生"咔"的起始爆音。 */
    private static final double ATTACK_MS = 3.0;

    /** 结尾强制归零的时长（毫秒）。防止波形被硬切在非零点而产生爆音。 */
    private static final double RELEASE_MS = 4.0;

    /**
     * 生成一段扫频音：频率从 {@code f0} 线性滑到 {@code f1}。
     *
     * <p>用<b>相位累积</b>而不是直接算 {@code sin(2π f t)}：后者在频率变化时
     * 相位会跳变，听感上是"咔哒"一声。累积法每步只加当前相位增量，相位天然连续。
     *
     * @param f0   起始频率（Hz）
     * @param f1   结束频率（Hz）；等于 f0 时就是定频音
     * @param ms   时长（毫秒）
     * @param vol  峰值音量 0..1
     * @return 16bit PCM 样本
     */
    static short[] sweep(double f0, double f1, double ms, float vol) {
        checkArgs(f0, f1, ms, vol, "sweep");
        int n = samples(ms);
        short[] out = new short[n];
        double phase = 0;
        double v = clampVolume(vol);
        for (int i = 0; i < n; i++) {
            double t = (double) i / n;
            double f = f0 + (f1 - f0) * t;
            phase += 2 * Math.PI * f / RATE;
            // 基频 + 少量二次谐波：纯正弦听起来"电子味"太薄，加一点谐波更厚实
            double s = Math.sin(phase) + 0.18 * Math.sin(2 * phase);
            out[i] = toSample(s * envelope(i, n) * v);
        }
        return out;
    }

    /**
     * 生成一段琶音：{@code freqs} 里的频率依次响起，每个持续 {@code noteMs}。
     *
     * <p>相邻音符之间不做静音分隔——靠每个音符自身的衰减包络形成"一颗一颗"的分隔。
     * 插入静音反而会让琶音听起来断裂。
     *
     * @param freqs  依次发声的频率（Hz）
     * @param noteMs 每个音符时长（毫秒）
     * @param vol    峰值音量 0..1
     */
    static short[] arpeggio(double[] freqs, double noteMs, float vol) {
        if (freqs == null || freqs.length == 0) {
            throw new IllegalArgumentException("arpeggio 需要至少一个频率");
        }
        for (double f : freqs) {
            checkArgs(f, f, noteMs, vol, "arpeggio");
        }
        int per = samples(noteMs);
        int n = per * freqs.length;
        short[] out = new short[n];
        double v = clampVolume(vol);
        for (int k = 0; k < freqs.length; k++) {
            double phase = 0;
            double f = freqs[k];
            for (int i = 0; i < per; i++) {
                phase += 2 * Math.PI * f / RATE;
                double s = Math.sin(phase) + 0.18 * Math.sin(2 * phase);
                // 包络按"单个音符"的局部位置算，所以每个音符都重新起落
                out[k * per + i] = toSample(s * envelope(i, per) * v);
            }
        }
        return out;
    }

    /** 把两段样本叠加成一段，长度取较长者。用于把音效叠在背景音上。 */
    static short[] mix(short[] a, short[] b) {
        int n = Math.max(a.length, b.length);
        short[] out = new short[n];
        for (int i = 0; i < n; i++) {
            int sum = 0;
            if (i < a.length) {
                sum += a[i];
            }
            if (i < b.length) {
                sum += b[i];
            }
            out[i] = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, sum));
        }
        return out;
    }

    /**
     * 幅度包络，形状为「快速淡入 → 指数衰减 → 末尾强制归零」。
     *
     * <p>衰减指数取 1.6：线性衰减听起来像被切断，指数衰减接近真实的
     * "敲击后余音消散"，1.6 比 2.0 稍微拖尾一点，更适合短促的音效。
     */
    private static double envelope(int i, int n) {
        if (n <= 0) {
            return 0;
        }
        double attackN = Math.min(samples(ATTACK_MS), n / 4.0);
        double releaseN = Math.min(samples(RELEASE_MS), n / 4.0);
        double t = i;

        double env;
        if (t < attackN && attackN > 0) {
            env = t / attackN;
        } else {
            double span = Math.max(1, n - attackN);
            env = Math.pow(Math.max(0, 1 - (t - attackN) / span), 1.6);
        }
        // 末尾线性压到 0，保证最后一个样本恰为 0
        double fromEnd = n - 1 - t;
        if (releaseN > 0 && fromEnd < releaseN) {
            env *= fromEnd / releaseN;
        }
        return env;
    }

    /** 毫秒 → 样本数，至少 1 个。 */
    private static int samples(double ms) {
        return Math.max(1, (int) Math.round(ms * RATE / 1000.0));
    }

    /** 浮点样本 → 16bit。夹住防溢出，溢出会产生刺耳的爆音。 */
    private static short toSample(double s) {
        double clipped = Math.max(-1.0, Math.min(1.0, s));
        return (short) Math.round(clipped * Short.MAX_VALUE);
    }

    private static float clampVolume(float vol) {
        return Math.max(0f, Math.min(1f, vol));
    }

    private static void checkArgs(double f0, double f1, double ms, float vol, String who) {
        if (!(f0 > 0) || !(f1 > 0) || f0 > RATE / 2.0 || f1 > RATE / 2.0) {
            throw new IllegalArgumentException(
                    who + ": 频率须在 (0, " + (RATE / 2) + "] 内，当前 " + f0 + "→" + f1);
        }
        if (!(ms > 0) || ms > 10_000) {
            throw new IllegalArgumentException(who + ": 时长须在 (0, 10000]ms 内，当前 " + ms);
        }
        if (vol < 0 || vol > 1) {
            throw new IllegalArgumentException(who + ": 音量须在 [0,1] 内，当前 " + vol);
        }
    }
}
