/*
 * Morgan Stanley makes this available to you under the Apache License, Version 2.0 (the "License").
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0.
 * See the NOTICE file distributed with this work for additional information regarding copyright ownership.
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package optimus;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.lang.instrument.ClassFileTransformer;
import java.nio.charset.StandardCharsets;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.LongAdder;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * An inventory of the code that uses Scala runtime reflection, which Scala 3 does not have. Finds
 * the calls in the classes that are loaded, libraries included, and counts how often each one runs.
 * A call that was loaded but never ran is listed with a count of 0.
 *
 * <p>Enabled by -Doptimus.monitor.scalaReflection=&lt;directory&gt;. Every process writes a CSV file
 * there when it exits normally.
 */
public final class ScalaReflectionCounter implements ClassFileTransformer {
  private static final String[] API = {
    "scala/reflect/api/",
    "scala/reflect/runtime/",
    "scala/reflect/internal/",
    "scala/tools/reflect/",
    "optimus/reflect/"
  };
  // The implementation of reflection, and the compiler
  private static final String[] SKIPPED_CALLERS = {
    "scala/reflect/", "scala/tools/", "optimus/reflect/"
  };
  private static final Set<String> TAG_METHODS =
      Set.of(
          "TypeTag", "WeakTypeTag", "typeTag", "weakTypeTag", "typeOf", "weakTypeOf", "symbolOf");
  private static final String SELF = Type.getInternalName(ScalaReflectionCounter.class);

  public enum Kind {
    /** The type is known at compile time, so metadata generated there can replace the call. */
    TAG,
    /** Compiles code at run time. */
    TOOLBOX,
    /** Anything else. Most of these start from a class, a value or a name found at run time. */
    OTHER
  }

  /** The calls of one method to one reflection method. */
  public static final class Use {
    public final String className, method, source, callee;
    public final int line; // of the first call, or -1
    public final Kind kind;
    private final LongAdder count = new LongAdder();

    private Use(
        String className, String method, String source, int line, Kind kind, String callee) {
      this.className = className;
      this.method = method;
      this.source = source;
      this.line = line;
      this.kind = kind;
      this.callee = callee;
    }

    public long count() {
      return count.sum();
    }

    private String key() {
      return className + ' ' + method + ' ' + kind + ' ' + callee;
    }
  }

  private static final Map<String, Integer> ids = new HashMap<>(); // guarded by ids
  private static volatile Use[] uses = new Use[0]; // replaced under ids
  private static final Map<ClassLoader, Boolean> seesCounter =
      Collections.synchronizedMap(new WeakHashMap<>());

  /** Called by instrumented code. */
  public static void hit(int id) {
    uses[id].count.increment();
  }

  public static List<Use> snapshot() {
    return List.of(uses);
  }

  private static int register(Use use) {
    synchronized (ids) {
      // A class can be transformed again, or loaded by several class loaders
      Integer known = ids.get(use.key());
      if (known != null) return known;
      int id = uses.length;
      Use[] more = java.util.Arrays.copyOf(uses, id + 1);
      more[id] = use;
      uses = more;
      ids.put(use.key(), id);
      return id;
    }
  }

  static void writeOnExit(String directory) {
    Runtime.getRuntime()
        .addShutdownHook(new Thread(() -> write(new File(directory)), "scala-reflection-uses"));
  }

  private static void write(File directory) {
    try {
      directory.mkdirs();
      // Processes in different containers can have the same pid
      File file =
          File.createTempFile(
              "scala-reflection-" + ProcessHandle.current().pid() + "-", ".csv", directory);
      try (PrintWriter out = new PrintWriter(file, StandardCharsets.UTF_8)) {
        out.println("class,method,source,line,kind,callee,count");
        for (Use u : uses)
          out.println(
              String.join(
                  ",",
                  u.className,
                  u.method,
                  u.source == null ? "" : u.source,
                  Integer.toString(u.line),
                  u.kind.name(),
                  u.callee,
                  Long.toString(u.count())));
      }
      EntityAgent.logMsg("uses of Scala reflection written to " + file);
    } catch (IOException e) {
      EntityAgent.logException("cannot write the uses of Scala reflection", e);
    }
  }

  @Override
  public byte[] transform(
      ClassLoader loader, String name, Class<?> prev, ProtectionDomain pd, byte[] bytes) {
    if (loader == null || name == null || startsWithAny(name, SKIPPED_CALLERS)) return null;
    ClassReader reader = new ClassReader(bytes);
    if (!mentionsReflection(reader) || !seesCounter(loader)) return null;

    ClassNode cls = new ClassNode();
    reader.accept(cls, 0);
    boolean changed = false;
    for (MethodNode method : cls.methods) changed |= instrument(cls, method);
    if (!changed) return null;
    // The added calls leave the stack as it was, so the existing frames stay valid
    ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
    cls.accept(writer);
    return writer.toByteArray();
  }

  private static boolean instrument(ClassNode cls, MethodNode method) {
    List<MethodInsnNode> calls = new ArrayList<>();
    List<Integer> lines = new ArrayList<>();
    int line = -1;
    for (AbstractInsnNode insn : method.instructions) {
      if (insn instanceof LineNumberNode) line = ((LineNumberNode) insn).line;
      else if (insn instanceof MethodInsnNode && isUse((MethodInsnNode) insn)) {
        calls.add((MethodInsnNode) insn);
        lines.add(line);
      }
    }
    for (int i = 0; i < calls.size(); i++) {
      MethodInsnNode call = calls.get(i);
      Kind kind = kind(cls, call);
      // The compiler gets a mirror for every type tag that it creates
      if (call.name.equals("runtimeMirror")
          && i + 1 < calls.size()
          && isTag(calls.get(i + 1))) kind = Kind.TAG;
      String callee = call.owner.replace('/', '.') + '.' + call.name;
      int id =
          register(
              new Use(
                  cls.name.replace('/', '.'),
                  method.name,
                  cls.sourceFile,
                  lines.get(i),
                  kind,
                  callee));
      InsnList count = new InsnList();
      count.add(new LdcInsnNode(id));
      count.add(new MethodInsnNode(Opcodes.INVOKESTATIC, SELF, "hit", "(I)V", false));
      method.instructions.insertBefore(call, count);
    }
    return !calls.isEmpty();
  }

  private static boolean isUse(MethodInsnNode call) {
    return startsWithAny(call.owner, API)
        && !call.name.startsWith("<")
        && !call.name.equals("$init$")
        // Reading the universe only leads to the call that uses it
        && !call.name.equals("universe");
  }

  private static Kind kind(ClassNode caller, MethodInsnNode call) {
    if (call.owner.startsWith("scala/tools/reflect/")) return Kind.TOOLBOX;
    // $typecreator classes build the type of a tag
    if (isTag(call) || caller.name.contains("$typecreator")) return Kind.TAG;
    return Kind.OTHER;
  }

  private static boolean isTag(MethodInsnNode call) {
    return TAG_METHODS.contains(call.name) || call.owner.contains("TypeTags");
  }

  private static boolean mentionsReflection(ClassReader reader) {
    char[] buffer = new char[reader.getMaxStringLength()];
    for (int i = 1; i < reader.getItemCount(); i++) {
      int offset = reader.getItem(i);
      if (offset != 0
          && reader.readByte(offset - 1) == 7 // CONSTANT_Class
          && startsWithAny(reader.readUTF8(offset, buffer), API)) return true;
    }
    return false;
  }

  // A class whose loader does not find the counter would fail to link
  private static boolean seesCounter(ClassLoader loader) {
    Boolean known = seesCounter.get(loader);
    if (known == null) {
      try {
        known =
            Class.forName(ScalaReflectionCounter.class.getName(), false, loader)
                == ScalaReflectionCounter.class;
      } catch (ClassNotFoundException | LinkageError e) {
        known = false;
      }
      if (!known)
        EntityAgent.logMsg("uses of Scala reflection are not counted in classes of " + loader);
      seesCounter.put(loader, known);
    }
    return known;
  }

  private static boolean startsWithAny(String s, String[] prefixes) {
    for (String prefix : prefixes) if (s.startsWith(prefix)) return true;
    return false;
  }
}
