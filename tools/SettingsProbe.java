import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 一次性探针：确认 Settings.load 面对各种坏文件都不崩、且回落到合理值。
 *
 * <p>与自检里的用例不是重复：探针先用来看实际行为，把真正有代表性的
 * 固化进 SnakeSelfTest 防回归。探针可以随便改，自检要保持稳定。
 *
 * 不属于游戏代码，不进 src，不参与编译。
 */
public class SettingsProbe {

    public static void main(String[] args) throws Exception {
        Path dir = Path.of("tools/out/_settings");
        Files.createDirectories(dir);

        Map<String, String> cases = new LinkedHashMap<>();
        cases.put("正常", "style=2\nvolume=35\nmuted=1\n");
        cases.put("空文件", "");
        cases.put("纯空白", "   \n\t\n");
        cases.put("乱码", "\u0000\u0001\uFFFD garbage");
        cases.put("缺等号", "style\nvolume\n");
        cases.put("未知键", "theme=dark\nstyle=1\n");
        cases.put("越界风格", "style=99\n");
        cases.put("越界音量", "volume=999\n");
        cases.put("负音量", "volume=-50\n");
        cases.put("非数字值", "style=abc\nvolume=xyz\n");
        cases.put("注释行", "# 这是注释\nstyle=3\n");
        cases.put("重复键", "style=1\nstyle=3\n");

        for (var e : cases.entrySet()) {
            Path f = dir.resolve("s_" + e.getKey());
            Files.writeString(f, e.getValue());
            try {
                Settings s = Settings.load(f);
                System.out.printf("%-8s → 风格=%d 音量=%d 静音=%s%n",
                        e.getKey(), s.style(), s.volume(), s.muted());
            } catch (Throwable t) {
                System.out.printf("%-8s → 抛异常 %s ✗%n", e.getKey(), t);
            }
        }

        // 文件不存在
        Settings none = Settings.load(dir.resolve("__不存在__"));
        System.out.printf("%-8s → 风格=%d 音量=%d 静音=%s%n",
                "不存在", none.style(), none.volume(), none.muted());

        // null 路径
        Settings nul = Settings.load(null);
        System.out.printf("%-8s → 风格=%d 音量=%d 静音=%s%n",
                "null路径", nul.style(), nul.volume(), nul.muted());

        System.out.println();
        System.out.println("判读：以上任何一行若抛异常或出现越界值（风格>3、音量>100 或 <0）即为问题。");
    }
}
