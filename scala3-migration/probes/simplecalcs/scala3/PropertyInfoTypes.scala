package optimus.graph

import optimus.platform.storable.Storable

/** Lets typer infer the type of a property info from the property. The plugin replaces every call with a constructor call,
 *  so this is not needed at run time. */
object PropertyInfoTypes {
  /** `info`, with the type of `like`. */
  def of[T](info: NodeTaskInfo)(like: T): T = ???
  def val0[E <: Storable, R](name: String, flags: Long, f: E => R): ReallyNontweakablePropertyInfo[E, R] = ???
  def info0[E, R](name: String, flags: Long, f: E => R): PropertyInfo0[E, R] = ???
  def info1[E, P1, R](name: String, flags: Long, f: E => P1 => R): PropertyInfo1[E, P1, R] = ???
  def twk0[E <: Storable, R](name: String, flags: Long, f: E => R): TwkPropertyInfo0[E, R] = ???
  def twk1[E, P1, R](name: String, flags: Long, f: E => P1 => R): TwkPropertyInfo1[E, P1, R] = ???
  def info2[E, P1, P2, R](name: String, flags: Long, f: E => (P1, P2) => R): PropertyInfo2[E, P1, P2, R] = ???
  def twk2[E, P1, P2, R](name: String, flags: Long, f: E => (P1, P2) => R): TwkPropertyInfo2[E, P1, P2, R] = ???
  def info3[E, P1, P2, P3, R](name: String, flags: Long, f: E => (P1, P2, P3) => R): PropertyInfo3[E, P1, P2, P3, R] = ???
  def twk3[E, P1, P2, P3, R](name: String, flags: Long, f: E => (P1, P2, P3) => R): TwkPropertyInfo3[E, P1, P2, P3, R] = ???
  def info4[E, P1, P2, P3, P4, R](name: String, flags: Long, f: E => (P1, P2, P3, P4) => R): PropertyInfo4[E, P1, P2, P3, P4, R] = ???
  def twk4[E, P1, P2, P3, P4, R](name: String, flags: Long, f: E => (P1, P2, P3, P4) => R): TwkPropertyInfo4[E, P1, P2, P3, P4, R] = ???
  def info5[E, P1, P2, P3, P4, P5, R](name: String, flags: Long, f: E => (P1, P2, P3, P4, P5) => R): PropertyInfo5[E, P1, P2, P3, P4, P5, R] = ???
  def twk5[E, P1, P2, P3, P4, P5, R](name: String, flags: Long, f: E => (P1, P2, P3, P4, P5) => R): TwkPropertyInfo5[E, P1, P2, P3, P4, P5, R] = ???
  def info6[E, P1, P2, P3, P4, P5, P6, R](name: String, flags: Long, f: E => (P1, P2, P3, P4, P5, P6) => R): PropertyInfo6[E, P1, P2, P3, P4, P5, P6, R] = ???
  def twk6[E, P1, P2, P3, P4, P5, P6, R](name: String, flags: Long, f: E => (P1, P2, P3, P4, P5, P6) => R): TwkPropertyInfo6[E, P1, P2, P3, P4, P5, P6, R] = ???
  def info7[E, P1, P2, P3, P4, P5, P6, P7, R](name: String, flags: Long, f: E => (P1, P2, P3, P4, P5, P6, P7) => R): PropertyInfo7[E, P1, P2, P3, P4, P5, P6, P7, R] = ???
  def twk7[E, P1, P2, P3, P4, P5, P6, P7, R](name: String, flags: Long, f: E => (P1, P2, P3, P4, P5, P6, P7) => R): TwkPropertyInfo7[E, P1, P2, P3, P4, P5, P6, P7, R] = ???
  def info8[E, P1, P2, P3, P4, P5, P6, P7, P8, R](name: String, flags: Long, f: E => (P1, P2, P3, P4, P5, P6, P7, P8) => R): PropertyInfo8[E, P1, P2, P3, P4, P5, P6, P7, P8, R] = ???
  def twk8[E, P1, P2, P3, P4, P5, P6, P7, P8, R](name: String, flags: Long, f: E => (P1, P2, P3, P4, P5, P6, P7, P8) => R): TwkPropertyInfo8[E, P1, P2, P3, P4, P5, P6, P7, P8, R] = ???
  def info9[E, P1, P2, P3, P4, P5, P6, P7, P8, P9, R](name: String, flags: Long, f: E => (P1, P2, P3, P4, P5, P6, P7, P8, P9) => R): PropertyInfo9[E, P1, P2, P3, P4, P5, P6, P7, P8, P9, R] = ???
  def info10[E, P1, P2, P3, P4, P5, P6, P7, P8, P9, P10, R](name: String, flags: Long, f: E => (P1, P2, P3, P4, P5, P6, P7, P8, P9, P10) => R): PropertyInfo10[E, P1, P2, P3, P4, P5, P6, P7, P8, P9, P10, R] = ???
}
