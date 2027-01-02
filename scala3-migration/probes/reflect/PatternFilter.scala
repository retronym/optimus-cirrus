object F { def main(a: Array[String]): Unit = { val xs: List[Any] = List((1, 2), "x", (3, 4)); println(for ((a: Int, b: Int) <- xs) yield a + b) } }
