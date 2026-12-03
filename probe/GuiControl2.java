import javax.swing.JFrame;
import javax.swing.SwingUtilities;

/**
 * 对照实验二：与 {@code SnakeGame.main} 同构——main 用 invokeLater 建窗后立即返回，
 * 不手动保持存活。用来区分「JVM 自己退出」是环境特性还是项目代码的问题。
 */
public final class GuiControl2 {
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            JFrame f = new JFrame("GuiControl2");
            f.setSize(200, 120);
            f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            f.setVisible(true);
            System.out.println("frame visible=" + f.isVisible() + " displayable=" + f.isDisplayable());
        });
    }
}
