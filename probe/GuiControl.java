import javax.swing.JFrame;
import javax.swing.SwingUtilities;

/** 对照实验：不含本项目代码，只开一个空窗口，看 GUI 能否在本 shell 环境中存活。 */
public final class GuiControl {
    public static void main(String[] args) throws Exception {
        System.out.println("headless=" + java.awt.GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeLater(() -> {
            JFrame f = new JFrame("GuiControl");
            f.setSize(200, 120);
            f.setVisible(true);
            System.out.println("frame visible=" + f.isVisible() + " displayable=" + f.isDisplayable());
        });
        Thread.sleep(6000);
        System.out.println("6 秒后仍存活，窗口可用");
        System.exit(0);
    }
}
