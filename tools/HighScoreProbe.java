import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 一次性探针：测 .highscore 读入的健壮性。
 *
 * <p>为什么值得测：loadHighScore 用 catch (Exception ignored) 兜底，
 * 看起来"什么都不崩"，但"不崩"不等于"结果正确"。比如负数能被
 * Integer.parseInt 正常解析，不会抛异常，于是会被当成合法最高分读进来。
 *
 * <p>判据是"读出来的值是否落在合理区间"，而不是"有没有抛异常"。
 *
 * 不属于游戏代码，不进 src，不参与编译。
 */
public class HighScoreProbe {

    private record Case(String name, String content, boolean isDir) { }

    public static void main(String[] args) throws Exception {
        Path dir = Path.of("tools/out/_hs");
        Files.createDirectories(dir);

        List<Case> cases = new ArrayList<>();
        cases.add(new Case("正常值", "260", false));
        cases.add(new Case("空文件", "", false));
        cases.add(new Case("纯空白", "   \n\t ", false));
        cases.add(new Case("非数字", "abc", false));
        cases.add(new Case("负数", "-100", false));
        cases.add(new Case("超大数", "9999999999", false));
        cases.add(new Case("带空格", "  260  ", false));
        cases.add(new Case("路径是目录", null, true));

        int problems = 0;
        for (Case c : cases) {
            Path f = dir.resolve("hs_" + c.name()).resolve("score");
            Files.createDirectories(f.getParent());
            if (c.isDir()) {
                Files.createDirectories(f);          // 让 score 本身成为目录
            } else {
                if (Files.isDirectory(f)) {
                    f.toFile().delete();
                }
                Files.writeString(f, c.content());
            }

            int value;
            try {
                value = load(f.toFile());
            } catch (Throwable t) {
                System.out.printf("%-12s → 抛异常 %s%n", c.name(), t.getClass().getSimpleName());
                problems++;
                continue;
            }

            boolean sane = value >= 0;
            System.out.printf("%-12s → 读得 %d %s%n", c.name(), value, sane ? "✓" : "⚠ 负分");
            if (!sane) {
                problems++;
            }
        }

        System.out.println();
        System.out.println("异常/异常值共 " + problems + " 个");
        System.out.println(problems == 0
                ? "结论：所有边界都落在合理区间"
                : "结论：存在需要处理的值，见上面 ⚠/异常 行");
    }

    /** 复刻 SnakeGame.loadHighScore 的逻辑（该类私有，不能直接调）。 */
    private static int load(File scoreFile) throws Exception {
        try {
            if (scoreFile != null && Files.isReadable(scoreFile.toPath())) {
                return Integer.parseInt(Files.readString(scoreFile.toPath()).trim());
            }
        } catch (Exception ignored) {
            // 与源码一致
        }
        return 0;
    }
}
