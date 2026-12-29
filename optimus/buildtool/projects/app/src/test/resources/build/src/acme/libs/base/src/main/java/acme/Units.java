package acme; public class Units { public static final String NAME = "cm"; public static String of(Shape s) { return s.area() + NAME; } }
