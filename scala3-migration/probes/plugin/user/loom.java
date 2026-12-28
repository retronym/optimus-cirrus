package opt;
import java.lang.annotation.*;
@Retention(RetentionPolicy.CLASS) @Target(ElementType.TYPE)
public @interface loom {
  String[] nodes() default {};
  String[] immutables() default {};
  String[] lambdas() default {};
  int[] lcn() default {};
}
