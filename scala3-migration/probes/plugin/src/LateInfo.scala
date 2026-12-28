package dotty.tools.dotc.entityprobe

import dotty.tools.dotc.core.*, Contexts.*, SymDenotations.*, Types.*

/** Completes a symbol on first use. It is in this package because a plugin has no other access to `SymDenotation.info_=`. */
abstract class LateInfo extends LazyType:
  def computeInfo(d: SymDenotation)(using Context): Type
  final def complete(d: SymDenotation)(using Context): Unit = d.info = computeInfo(d)
