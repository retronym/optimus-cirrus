package optimus.graph

import optimus.platform.storable.Storable

/** Lets typer infer the type of a property info from the property. The plugin replaces every call with a constructor call,
 *  so this is not needed at run time. A real port needs one pair for each number of parameters. */
object PropertyInfoTypes {
  def val0[E <: Storable, R](name: String, flags: Long, f: E => R): ReallyNontweakablePropertyInfo[E, R] = ???
  def info0[E, R](name: String, flags: Long, f: E => R): PropertyInfo0[E, R] = ???
  def info1[E, P1, R](name: String, flags: Long, f: E => P1 => R): PropertyInfo1[E, P1, R] = ???
  def twk0[E <: Storable, R](name: String, flags: Long, f: E => R): TwkPropertyInfo0[E, R] = ???
  def twk1[E, P1, R](name: String, flags: Long, f: E => P1 => R): TwkPropertyInfo1[E, P1, R] = ???
  def info2[E, P1, P2, R](name: String, flags: Long, f: E => (P1, P2) => R): PropertyInfo2[E, P1, P2, R] = ???
  def twk2[E, P1, P2, R](name: String, flags: Long, f: E => (P1, P2) => R): TwkPropertyInfo2[E, P1, P2, R] = ???
}
