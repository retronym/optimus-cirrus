import java.net.*;
import java.nio.file.*;

/** Keeps the compiler off the application's class path: args are the shim and compiler jars, for a loader below the application's. */
class Isolated {
  public static void main(String[] a) throws Exception {
    var urls = new java.util.ArrayList<URL>(); for (String s : a[0].split(":")) urls.add(Path.of(s).toUri().toURL());
    ClassLoader app = Isolated.class.getClassLoader(), own = new URLClassLoader(urls.toArray(new URL[0]), app);
    try { app.loadClass("dotty.tools.dotc.Compiler"); System.out.println("the application can see the compiler"); } catch (ClassNotFoundException e) { System.out.println("the application cannot see the compiler"); }
    Class<?> u = own.loadClass("optimus.reflect.universe$"); Object universe = u.getField("MODULE$").get(null);
    Object mirror = u.getMethod("runtimeMirror", ClassLoader.class).invoke(universe, app);
    Object type = null; for (var m : mirror.getClass().getMethods()) if (m.getName().equals("staticClass")) type = m.invoke(mirror, "m.Trade");
    Object t = type.getClass().getMethod("toType").invoke(type);
    System.out.println(t + " " + t.getClass().getMethod("decls").invoke(t).toString().length() + " characters of members, read by " + own.getClass().getSimpleName());
  }
}
