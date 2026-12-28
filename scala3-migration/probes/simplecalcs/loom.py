"""Prints the @loom metadata of a class from javap -v, with each lambda given as its column, since names differ by compiler."""
import re, sys
a = sys.stdin.read().split("\nRuntimeInvisibleAnnotations")[-1]
get = lambda k: (re.search(k + r"=\[(.*?)\]", a) or [None, ""])[1]
print("nodes", get("nodes")); print("immutables", get("immutables"))
print("columns", sorted(map(int, get("lcn").split(",")))); print("bridges listed", get("lambdas").count("adapted"))
