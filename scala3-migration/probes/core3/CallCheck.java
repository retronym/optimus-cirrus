import java.io.*; import java.nio.file.*; import java.util.*; import java.util.stream.*; import org.objectweb.asm.*; import org.objectweb.asm.tree.*;
/** CallCheck nodes|implicits <implicit names> <2.13 classes> <Scala 3 classes>: compares what two builds of the same sources call, per top-level class.
 *  Methods that only forward to a trait or a static, and specialized copies, are left out: the compilers differ there by design.
 *  nodes: what @loom tells the agent: the calls that are nodes, how many lambdas are lifted, and the methods marked as nodes.
 *  implicits: how often each implicit member is used. Names are taken from the sources, so a non-implicit member of the same name counts too. */
public class CallCheck {
  static Set<String> names;
  static String top(String c) { int i = c.indexOf('$', c.lastIndexOf('/') + 2); return i < 0 ? c : c.substring(0, i); }
  static String tidy(String n) { return n.replaceAll(".*\\$\\$(?=\\w)", "").replaceAll("(\\$lzy\\w*|\\$adapted|\\$extension\\d*|\\$)+$", ""); }
  static final Set<String> forwarders = new HashSet<>();
  static Map<String, TreeMap<String, Integer>> read(boolean nodes, String dirs) throws Exception {
    var out = new TreeMap<String, TreeMap<String, Integer>>();
    for (var dir : dirs.split(":")) if (Files.exists(Path.of(dir))) try (var files = Files.walk(Path.of(dir))) {
      for (var f : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".class"))::iterator) {
        var c = new ClassNode(); new ClassReader(Files.readAllBytes(f)).accept(c, ClassReader.SKIP_FRAMES);
        var here = out.computeIfAbsent(top(c.name), k -> new TreeMap<>());
        if (nodes) {
          for (var m : c.methods) { MethodInsnNode only = null; int n = 0; for (var i : m.instructions) if (i instanceof MethodInsnNode q) { only = q; n++; } if (n == 1 && tidy(only.name).equals(tidy(m.name))) forwarders.add(top(c.name) + " " + tidy(m.name)); }
          for (var an : all(c.visibleAnnotations, c.invisibleAnnotations)) if (an.desc.equals("Loptimus/platform/loom;") && an.values != null) {
            for (int i = 0; i < an.values.size(); i += 2) {
              var vs = (List<?>) an.values.get(i + 1);
              if (an.values.get(i).equals("lambdas")) here.merge("lifted lambdas", vs.size(), Integer::sum);
              if (an.values.get(i).equals("nodes")) { String owner = ""; for (var v : vs) { var s = (String) v; if (s.contains("/") && !s.startsWith("(")) owner = s; else if (!s.startsWith("(")) here.put("calls " + owner.replaceAll(".*/", "") + "." + tidy(s), 1); } }
            }
          }
          for (var m : c.methods) for (var an : all(m.visibleAnnotations, m.invisibleAnnotations)) if (an.desc.endsWith("annotations/nodeSync;") && !m.name.contains("$anonfun")) here.put("node " + tidy(m.name) + "/" + Type.getArgumentTypes(m.desc).length, 1);
        } else for (var m : c.methods) if (!((m.access & Opcodes.ACC_BRIDGE) != 0) && !((m.access & Opcodes.ACC_STATIC) != 0 && forwards(c, m)))
          for (var i : m.instructions) {
            if (i instanceof MethodInsnNode q) { var n = tidy(q.name); if (names.contains(n) && !top(q.owner).equals(top(c.name))) here.merge(n, 1, Integer::sum); }
            else if (i instanceof FieldInsnNode q && q.name.equals("MODULE$")) { var n = q.owner.replaceAll("\\$$", "").replaceAll(".*[/$]", ""); if (names.contains(n) && !top(q.owner).equals(top(c.name))) here.merge("object " + n, 1, Integer::sum); }
          }
      }
    }
    return out;
  }
  static boolean forwards(ClassNode c, MethodNode m) { int n = 0; for (var i : m.instructions) if (i instanceof MethodInsnNode) n++; return n == 1 && !m.name.contains("$anonfun") && c.name.indexOf('$') < 0; }
  static List<AnnotationNode> all(List<AnnotationNode> a, List<AnnotationNode> b) { var r = new ArrayList<AnnotationNode>(); if (a != null) r.addAll(a); if (b != null) r.addAll(b); return r; }
  public static void main(String[] a) throws Exception {
    boolean nodes = a[0].equals("nodes"); names = new HashSet<>(Files.readAllLines(Path.of(a[1])));
    var x = read(nodes, a[2]); var y = read(nodes, a[3]); int same = 0, differ = 0; var kinds = new TreeMap<String, Integer>();
    var keys = new TreeSet<>(x.keySet()); keys.retainAll(y.keySet());
    for (var k : keys) {
      var p = x.get(k); var q = y.get(k); var all = new TreeSet<>(p.keySet()); all.addAll(q.keySet());
      for (var n : all) { if (n.contains("$mc") || forwarders.contains(k + " " + n.replaceAll("/\\d+$", "").replaceAll("^node |^calls [^.]*\\.", ""))) continue; int i = p.getOrDefault(n, 0), j = q.getOrDefault(n, 0); if (i == j) same++; else { differ++; System.out.println(k + " | " + n + " | " + i + " | " + j); } }
    }
    System.out.println(same + " the same, " + differ + " differ, in " + keys.size() + " classes. Only in one build: " + (x.size() + y.size() - 2 * keys.size()));
  }
}
