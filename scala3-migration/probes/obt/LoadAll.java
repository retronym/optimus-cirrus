import java.nio.file.*;

/** Loads every class of the given folders, without running their initialisers. With the agent, this verifies what the agent made of them. */
public class LoadAll {
  public static void main(String[] folders) throws Exception {
    int loaded = 0, failed = 0;
    for (String folder : folders) {
      Path root = Paths.get(folder);
      for (Path p : (Iterable<Path>) Files.walk(root).filter(x -> x.toString().endsWith(".class"))::iterator) {
        String name = root.relativize(p).toString().replace(".class", "").replace('/', '.');
        try {
          Class.forName(name, false, LoadAll.class.getClassLoader()).getDeclaredMethods();
          loaded++;
        } catch (Throwable t) {
          failed++;
          System.out.println(name + ": " + t.toString().split("\n")[0]);
        }
      }
    }
    System.out.println(loaded + " classes loaded, " + failed + " failed");
    if (failed > 0 || loaded == 0) System.exit(1);
  }
}
