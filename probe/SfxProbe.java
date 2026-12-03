/**
 * 真设备探针：验证新 SoundPlayer 的「常开线 + 混音线程」在真声卡上的行为。
 *
 * <p>不是自测的一部分（自测不碰声卡）。手动跑：
 * <pre>javac -cp out -d out probe/SfxProbe.java &amp;&amp; java -cp out SfxProbe</pre>
 */
public final class SfxProbe {

    public static void main(String[] args) throws Exception {
        long t0 = System.nanoTime();
        var sp = new SoundPlayer(0.7f);
        System.out.printf("available=%s reason=%s init=%.2fms%n",
                sp.isAvailable(), sp.unavailableReason(), (System.nanoTime() - t0) / 1e6);
        if (!sp.isAvailable()) {
            return;
        }

        // 1. play() 必须立即返回：死亡音 420ms，老实现里后面每一个音都要等它播完
        long a = System.nanoTime();
        sp.play(SoundPlayer.Sfx.DIE);
        long b = System.nanoTime();
        sp.play(SoundPlayer.Sfx.TURN);
        long c = System.nanoTime();
        sp.play(SoundPlayer.Sfx.EAT);
        long d = System.nanoTime();
        System.out.printf("play 耗时: DIE=%.3fms TURN=%.3fms EAT=%.3fms%n",
                (b - a) / 1e6, (c - b) / 1e6, (d - c) / 1e6);

        // 2. 长音在播期间狂打转向音（模拟拖音量条），不许阻塞、不许抛
        long e = System.nanoTime();
        for (int i = 0; i < 30; i++) {
            sp.play(SoundPlayer.Sfx.TURN);
        }
        System.out.printf("30 次转向音共 %.3fms%n", (System.nanoTime() - e) / 1e6);

        // 3. 混音线程在长音播完后必须还活着（写设备异常会让它退出）
        Thread mixer = findMixer();
        System.out.println("mixer 存在并存活 = " + (mixer != null && mixer.isAlive()));
        Thread.sleep(600);
        System.out.println("420ms 长音播完后 mixer 仍存活 = " + (mixer != null && mixer.isAlive()));

        // 4. 静音要能立刻掐断在播的声音，且不报错
        sp.play(SoundPlayer.Sfx.WIN);
        Thread.sleep(60);
        sp.setEnabled(false);
        sp.play(SoundPlayer.Sfx.EAT);          // 静音期间应当完全不登记
        System.out.println("静音时 play 未抛异常，enabled=" + sp.isEnabled());
        sp.setEnabled(true);

        // 5. 关线：混音线程应退出
        sp.close();
        Thread.sleep(100);
        System.out.println("close 后 mixer 存活 = " + (mixer != null && mixer.isAlive()));
        System.out.println("探针结束");
    }

    private static Thread findMixer() {
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if ("snake-sfx-mixer".equals(t.getName())) {
                return t;
            }
        }
        return null;
    }
}
