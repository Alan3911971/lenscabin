import org.thymeleaf.web.IWebExchange;
import java.lang.reflect.Method;
public class IWebExchangeDump {
    public static void main(String[] a) {
        for (Method m : IWebExchange.class.getMethods()) System.out.println(m);
    }
}
