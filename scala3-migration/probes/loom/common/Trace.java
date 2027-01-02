package loomprobe;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.TreeMap;
import optimus.platform.EvaluationContext;

/** Counts body executions, and records the current graph node and the two innermost generated classes while each body ran. */
public class Trace {
  static final ConcurrentHashMap<String, AtomicInteger> runs = new ConcurrentHashMap<>();
  static final ConcurrentHashMap<String, String> nodes = new ConcurrentHashMap<>();

  public static void hit(String body) {
    runs.computeIfAbsent(body, k -> new AtomicInteger()).incrementAndGet();
    var n = EvaluationContext.currentNode();
    var generated = StackWalker.getInstance(StackWalker.Option.SHOW_HIDDEN_FRAMES).walk(s -> s.map(f -> f.getClassName())
        .filter(c -> c.startsWith("loomprobe.") && c.contains("/")).map(c -> c.replaceAll("/.*", "")).filter(c -> !c.contains("Main")).limit(2).collect(java.util.stream.Collectors.joining(" < ")));
    nodes.put(body, (n == null ? "none" : n.getClass().getSuperclass().getSimpleName()) + " generated=" + generated);
  }

  /** For cases where the scheduler decides which thread, and so which stack, runs a body. */
  public static void reportCounts() {
    new TreeMap<>(runs).forEach((k, v) -> System.out.println("  " + k + ": runs=" + v + " node=" + nodes.get(k).replaceAll(" .*", "")));
  }

  public static void report() {
    new TreeMap<>(runs).forEach((k, v) -> System.out.println("  " + k + ": runs=" + v + " node=" + nodes.get(k)));
  }
}
