import java.nio.file.*;
import java.util.*;

/** Compiles each file on its own, in one JVM. Many MAIN_CLASS OUT ARGS_FILE FILE... */
public class Many {
  public static void main(String[] a) throws Exception {
    System.setOut(System.err);
    var process = Class.forName(a[0]).getMethod("process", String[].class);
    var args = Files.readAllLines(Path.of(a[2]));
    for (int i = 3; i < a.length; i++) {
      var name = Path.of(a[i]).getFileName().toString().replace(".scala", "");
      var out = Files.createDirectories(Path.of(a[1], name));
      var all = new ArrayList<>(args); all.addAll(List.of("-d", out.toString(), a[i]));
      System.err.println("@@ " + name);
      try { process.invoke(null, (Object) all.toArray(new String[0])); }
      catch (java.lang.reflect.InvocationTargetException e) { System.err.println("CRASH " + e.getCause()); }
    }
  }
}
