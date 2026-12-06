import com.example.questadbmenu.AdbClient;
import java.security.*;

public class AdbClientTest {
    public static void main(String[] a) throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair kp = g.generateKeyPair();
        AdbClient c = new AdbClient(kp, "tester@quest");
        c.connect("127.0.0.1", Integer.parseInt(a[0]), 5000);
        String o = c.shell("setprop debug.oculus.showDepth 1", 5000);
        System.out.print("OUT1=" + o);
        String o2 = c.shell("echo hi", 5000);
        System.out.print("OUT2=" + o2);
        c.close();
        c.connect("127.0.0.1", Integer.parseInt(a[0]), 5000);
        System.out.print("OUT3=" + c.shell("id", 5000));
        c.close();
    }
}
