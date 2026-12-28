package org.kohsuke.args4j.spi;

import java.lang.reflect.*;
import java.util.List;
import org.kohsuke.args4j.CmdLineParser;

/** Optimus uses args4j 2.0.29, which can set the vals of its command line classes. The version the probes compile against, 2.33, refuses to. */
public class Setters {
  @SuppressWarnings({"rawtypes", "unchecked"})
  public static Setter create(CmdLineParser parser, AccessibleObject member, Object bean) {
    if (member instanceof Method) return new MethodSetter(parser, bean, (Method) member);
    return create((Field) member, bean);
  }
  public static Setter create(Field f, Object bean) {
    f.setAccessible(true);
    if (f.getType().isArray()) return new ArrayFieldSetter(bean, f);
    if (List.class.isAssignableFrom(f.getType())) return new MultiValueFieldSetter(bean, f);
    return new FieldSetter(bean, f);
  }
}
