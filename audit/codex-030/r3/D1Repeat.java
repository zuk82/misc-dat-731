import org.junit.runner.JUnitCore;
import org.junit.runner.Request;
import org.junit.runner.Result;

/** Independent repetitions of the unchanged frozen method. No replacement of regression XML. */
public class D1Repeat {
    public static void main(String[] args) throws Exception {
        Class<?> suite = Class.forName("com.example.asu.chat.Continuity30Test");
        for (int i = 1; i <= 24; i++) {
            Result r = new JUnitCore().run(Request.method(suite, "reserved_D1"));
            System.out.printf("D1_RUN %d tests=%d failures=%d ignored=%d%n",
                i, r.getRunCount(), r.getFailureCount(), r.getIgnoreCount());
            if (!r.wasSuccessful() || r.getRunCount()!=1 || r.getIgnoreCount()!=0) {
                r.getFailures().forEach(f -> System.err.println(f.getTrace()));
                System.exit(1);
            }
        }
        System.exit(0);
    }
}
