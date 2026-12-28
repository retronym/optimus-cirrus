import java.io.*; import java.nio.file.*; import java.util.*; import org.objectweb.asm.*; import org.objectweb.asm.tree.*;
/** 2.13 puts the property infos of nested entities in the outermost object, hence the names without nested classes.
 *  Compares the property infos (name, class and flags) that two builds of the same sources create. InfoCheck <2.13 classes> <Scala 3 classes> */
public class InfoCheck {
  static Map<String, String> infos(String dirs) throws Exception {
    var out = new TreeMap<String, String>();
    for (var dir : dirs.split(":")) if (Files.exists(Path.of(dir))) try (var files = Files.walk(Path.of(dir))) {
      for (var f : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".class"))::iterator) {
        var c = new ClassNode(); new ClassReader(Files.readAllBytes(f)).accept(c, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        for (var m : c.methods) for (var i : m.instructions)
          if (i instanceof MethodInsnNode n && n.name.equals("<init>") && n.desc.contains("Ljava/lang/String;J") && n.owner.matches(".*Info[0-9]*")
              && !n.owner.equals(c.superName)) {
            Object name = null, flags = null;
            for (AbstractInsnNode p = i.getPrevious(); p != null && (name == null || flags == null); p = p.getPrevious()) {
              Object k = p instanceof LdcInsnNode l ? l.cst : p.getOpcode() == Opcodes.LCONST_0 ? (Object) 0L : p.getOpcode() == Opcodes.LCONST_1 ? (Object) 1L : null;
              if (k instanceof Long && flags == null) flags = k; else if (k instanceof String && name == null) name = k;
              if (p instanceof MethodInsnNode q && q.name.equals("<init>")) break;
            }
            if (name == null || flags == null) continue;
            var b = new StringBuilder(); String[] names = {"notNode", "tweakable", "stored", "indexed", "key", "si", "givenRuntimeEnv", "tweakHandler", "dontCache", "abstract", "job", "recursive"};
            for (int k = 0; k < names.length; k++) if (((Long) flags >> k & 1) != 0) b.append(' ').append(names[k]);
            out.merge(c.name.replaceAll("\\$.*", "") + " " + name, n.owner.replaceAll(".*/", "") + b, (p, q) -> p.compareTo(q) < 0 ? p + ", " + q : q + ", " + p);
          }
      }
    }
    return out;
  }
  public static void main(String[] a) throws Exception {
    var x = infos(a[0]); var y = infos(a[1]); int same = 0, differ = 0, missing = 0, extra = 0;
    for (var e : x.entrySet()) {
      var o = y.remove(e.getKey());
      if (o == null) { missing++; System.out.println("only 2.13  " + e.getKey() + ": " + e.getValue()); }
      else if (o.equals(e.getValue())) same++;
      else { differ++; System.out.println("differs    " + e.getKey() + ": " + e.getValue() + " | " + o); }
    }
    for (var e : y.entrySet()) { extra++; System.out.println("only 3     " + e.getKey() + ": " + e.getValue()); }
    System.out.println(same + " the same, " + differ + " differ, " + missing + " only in 2.13, " + extra + " only in Scala 3");
  }
}
