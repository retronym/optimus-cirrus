package optimus.reflect

import tastyquery.{Symbols as ts, Types as tt, Names as tn, Contexts as tc}
import scala.quoted.*

/** A type captured at compile time. It is looked up in TASTy only when used. */
enum Enc:
  case Pkg(name: String)
  case Sel(pre: Enc, name: String, module: Boolean)
  case TermSel(pre: Enc, name: String)
  case App(tycon: Enc, args: List[Enc])
  case And(a: Enc, b: Enc)
  case Wild(lo: Enc, hi: Enc)
  case Bottom

  def resolve(using ctx: tc.Context): tt.Type = this match
    case Bottom => ctx.defn.NothingType
    case App(f, as) => f.resolve.appliedTo(as.map { case Wild(l, h) => tt.WildcardTypeArg(tt.AbstractTypeBounds(l.resolve, h.resolve)); case a => a.resolve })
    case And(a, b) => tt.AndType(a.resolve, b.resolve)
    case Sel(p, n, m) => tt.TypeRef(p.prefix, if m then tn.moduleClassName(n) else tn.typeName(n))
    case TermSel(p, n) => tt.TermRef(p.prefix, tn.termName(n))
    case w => throw new IllegalArgumentException(w.toString)
  def prefix(using ctx: tc.Context): tt.NonEmptyPrefix = this match
    case Pkg(n) => ctx.findPackage(n).packageRef
    case o => o.resolve

object TagMacro:
  def impl[T: Type](using Quotes): Expr[universe.TypeTag[T]] =
    import quotes.reflect.*
    given ToExpr[Enc] with
      def apply(e: Enc)(using Quotes): Expr[Enc] = e match
        case Enc.Pkg(n) => '{ Enc.Pkg(${ Expr(n) }) }
        case Enc.Sel(p, n, m) => '{ Enc.Sel(${ Expr(p) }, ${ Expr(n) }, ${ Expr(m) }) }
        case Enc.TermSel(p, n) => '{ Enc.TermSel(${ Expr(p) }, ${ Expr(n) }) }
        case Enc.App(f, as) => '{ Enc.App(${ Expr(f) }, ${ Expr(as) }) }
        case Enc.And(a, b) => '{ Enc.And(${ Expr(a) }, ${ Expr(b) }) }
        case Enc.Wild(l, h) => '{ Enc.Wild(${ Expr(l) }, ${ Expr(h) }) }
        case Enc.Bottom => '{ Enc.Bottom }
    def static(s: Symbol): Enc =
      if s.isPackageDef then Enc.Pkg(s.fullName)
      else if s.isClassDef && s.flags.is(Flags.Module) then Enc.TermSel(static(s.owner), s.name.stripSuffix("$"))
      else Enc.Sel(static(s.owner), s.name, false)
    def pre(t: TypeRepr, s: Symbol): Enc = t match
      case NoPrefix() => report.errorAndAbort(s"No TypeTag for local type ${s.name}")
      case ThisType(_) => static(s.owner)
      case t => enc(t)
    def enc(t: TypeRepr): Enc = t match
      case t if t =:= TypeRepr.of[Nothing] => Enc.Bottom
      case t: TermRef => if t.termSymbol.isPackageDef then Enc.Pkg(t.termSymbol.fullName) else Enc.TermSel(pre(t.qualifier, t.termSymbol), t.name)
      case t: TypeRef if t.typeSymbol.isPackageDef => Enc.Pkg(t.typeSymbol.fullName)
      case t: TypeRef if t.typeSymbol.isTypeParam => report.errorAndAbort(s"No TypeTag available for ${t.show}")
      case t: TypeRef => Enc.Sel(pre(t.qualifier, t.typeSymbol), t.name.stripSuffix("$"), t.typeSymbol.flags.is(Flags.Module))
      case AppliedType(f, as) => Enc.App(enc(f), as.map(enc))
      case AndType(a, b) => Enc.And(enc(a), enc(b))
      case TypeBounds(l, h) => Enc.Wild(enc(l), enc(h))
      case AnnotatedType(u, _) => enc(u)
      case t: ConstantType => enc(t.widen)
      case t => report.errorAndAbort(s"No TypeTag for ${t.show}")
    '{ universe.TypeTag.fromEnc[T](${ Expr(enc(TypeRepr.of[T])) }) }
