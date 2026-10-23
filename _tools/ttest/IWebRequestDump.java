import org.thymeleaf.web.IWebRequest;
import java.lang.reflect.Method;
public class IWebRequestDump {
    public static void main(String[] a) {
        for (Method m : IWebRequest.class.getMethods()) System.out.println(m);
    }
}
