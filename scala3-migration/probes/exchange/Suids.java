import java.io.*; import java.lang.reflect.Modifier; import java.nio.file.*; import java.util.*;
/** Suids DIR...: the serialVersionUID of every serializable class in these directories, and how it comes about. Java serialization refuses a class whose number differs. */
public class Suids {
  public static void main(String[] a) throws Exception {
    var out = new TreeSet<String>(); var cl = Suids.class.getClassLoader();
    for (var dir : a) try (var files = Files.walk(Path.of(dir))) {
      for (var f : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".class"))::iterator) {
        var n = Path.of(dir).relativize(f).toString().replace(".class", "").replace('/', '.');
        if (n.equals("optimus.graph.JMXConnection$")) continue; // connects to a server when initialized
        try {
          var c = Class.forName(n, false, cl);
          if (!Serializable.class.isAssignableFrom(c) || c.isInterface() || Proxy(c)) continue;
          String how = "computed";
          for (var d : c.getDeclaredFields()) if (d.getName().equals("serialVersionUID") && Modifier.isStatic(d.getModifiers())) how = "declared";
          if (Externalizable.class.isAssignableFrom(c)) how += " externalizable";
          for (Class<?> k = c; k != null; k = k.getSuperclass()) for (var m : k.getDeclaredMethods()) if (m.getName().equals("writeReplace") && m.getParameterCount() == 0) { how += " replaced"; k = Object.class; break; }
          if (c.isEnum()) how = "enum";
          out.add(n + "\t" + how + "\t" + ObjectStreamClass.lookup(c).getSerialVersionUID() + "\t" + fields(c));
        } catch (Throwable t) { out.add(n + "\tfailed\t" + t); }
      }
    }
    out.forEach(System.out::println); System.exit(0);
  }
  static String fields(Class<?> c) { var s = new TreeSet<String>(); for (var f : ObjectStreamClass.lookup(c).getFields()) s.add(f.getName() + ":" + f.getType().getSimpleName()); return String.join(" ", s); }
  static boolean Proxy(Class<?> c) { return java.lang.reflect.Proxy.isProxyClass(c); }
}
