import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * 玩家偏好：皮肤风格、音量、静音。
 *
 * <p>为什么单独一个类而不塞进 {@code SnakeGame}：
 * 这里全是文件 IO 和数值校正，不碰 AWT。放在 UI 类里就只能靠反射探针测，
 * 独立出来之后是纯函数，可以直接进 {@code SnakeSelfTest} 在 headless 下跑。
 *
 * <p>为什么不用 {@code java.util.prefs.Preferences}：它把数据写进系统级
 * 配置（macOS 上是 ~/Library/Preferences 下的 plist），与项目「状态跟着
 * 目录走」的既有做法（{@code .highscore}）不一致——换个目录复制一份项目，
 * 偏好会跟着全局走而不是跟着项目走。而且那套 API 在测试里很难隔离。
 *
 * <p>格式是逐行 {@code key=value}。三种容错都在 {@link #load} 里：
 * 坏行跳过、未知键忽略、越界值夹回默认区间。理由都写在对应位置。
 */
final class Settings {

    /** 皮肤风格索引，对应 SnakeGame 里下拉框的顺序。 */
    private int style;
    /** 音量百分比 0..100。存百分比而不是 0..1 的浮点，文件更可读。 */
    private int volume;
    /** 是否静音。 */
    private boolean muted;

    private static final int DEFAULT_STYLE = 0;
    private static final int DEFAULT_VOLUME = 70;

    /** 风格选项总数，与 SnakeGame 的下拉框保持一致。越界时用来夹回。 */
    static final int STYLE_COUNT = 4;

    private Settings(int style, int volume, boolean muted) {
        this.style = style;
        this.volume = volume;
        this.muted = muted;
    }

    static Settings defaults() {
        return new Settings(DEFAULT_STYLE, DEFAULT_VOLUME, false);
    }

    int style() {
        return style;
    }

    int volume() {
        return volume;
    }

    boolean muted() {
        return muted;
    }

    void setStyle(int v) {
        this.style = clamp(v, 0, STYLE_COUNT - 1);
    }

    void setVolume(int v) {
        this.volume = clamp(v, 0, 100);
    }

    void setMuted(boolean v) {
        this.muted = v;
    }

    /**
     * 读配置。文件不存在、不可读、内容损坏，一律返回默认值。
     *
     * <p>注意这里<b>不抛异常也不报错</b>：配置文件是锦上添花，
     * 它坏了顶多回到默认皮肤和音量，没有理由让游戏起不来。
     */
    static Settings load(Path file) {
        Settings s = defaults();
        if (file == null || !Files.isReadable(file)) {
            return s;
        }
        try {
            Map<String, String> kv = parse(Files.readAllLines(file));
            // 逐键取值，每个键独立容错：某个键写坏了不影响其他键。
            if (kv.containsKey("style")) {
                s.setStyle(number(kv.get("style"), DEFAULT_STYLE));
            }
            if (kv.containsKey("volume")) {
                s.setVolume(number(kv.get("volume"), DEFAULT_VOLUME));
            }
            if (kv.containsKey("muted")) {
                s.setMuted(number(kv.get("muted"), 0) != 0);
            }
        } catch (IOException | RuntimeException ignored) {
            // 读盘失败或内容异常：保留已经解析出的部分（或默认值）
        }
        return s;
    }

    /**
     * 写配置。失败静默。
     *
     * <p>与 {@code saveHighScore} 同样的取舍：磁盘满了、目录只读，
     * 都不该弹框打断游戏。玩家的偏好丢了是小事，游戏崩了才是大事。
     */
    void save(Path file) {
        if (file == null) {
            return;
        }
        String text = "style=" + style + "\n"
                + "volume=" + volume + "\n"
                + "muted=" + (muted ? 1 : 0) + "\n";
        try {
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(file, text);
        } catch (IOException | RuntimeException ignored) {
            // 见方法注释
        }
    }

    /** 解析 key=value。空行、无等号、键为空的行直接跳过。 */
    private static Map<String, String> parse(java.util.List<String> lines) {
        Map<String, String> kv = new HashMap<>();
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            int eq = line.indexOf('=');
            if (eq <= 0) {
                continue;   // 无等号，或键为空
            }
            kv.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
        }
        return kv;
    }

    /** 取值失败返回 fallback，不抛异常。 */
    private static int number(String v, int fallback) {
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
