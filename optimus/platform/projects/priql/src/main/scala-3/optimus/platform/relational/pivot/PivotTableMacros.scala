/*
 * Morgan Stanley makes this available to you under the Apache License, Version 2.0 (the "License").
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0.
 * See the NOTICE file distributed with this work for additional information regarding copyright ownership.
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package optimus.platform.relational.pivot

import optimus.platform._
import optimus.platform.relational.QM
import scala.language.`3.4`
import scala.quoted.*

/**
 * Port of PivotTableMacros. The fields still available to pivot or group on, and the fields of a row, are refinements of
 * PivotRow: Scala 3 does not let the members of a class made by a macro escape in the type of the result.
 */
object PivotTableMacros {
  private type Fields[R] = List[(String, R)]
  private val notFields = Set("$asInstanceOf", "$isInstanceOf", "##", "finalize", "wait", "notifyAll", "notify", "toString", "clone", "hashCode", "getClass", "asInstanceOf", "isInstanceOf")

  def pivotOn[T: Type, U: Type](q: Expr[Query[T]], f: Expr[T => U])(using Quotes): Expr[Any] =
    pivot[T](q, selected(f, "pivotOn", many = true))
  def pivotOnTyped[T: Type, P: Type](q: Expr[Query[T]])(using Quotes): Expr[Any] = pivot[T](q, fieldsOfType[P, T])

  def addPivotField[L: Type, R <: DynamicObject: Type, T: Type, U: Type](p: Expr[PivotTable[L, R, T]], f: Expr[L => U])(using Quotes): Expr[Any] = {
    val names = selected(f, "addPivotField", many = false)
    remaining[L](names) match { case '[l] => '{ PivotSteps.pivot[l, R, T]($p, ${ Expr(names) }) } }
  }

  def addRowField[L: Type, R <: DynamicObject: Type, T: Type, U: Type](p: Expr[PivotTable[L, R, T]], f: Expr[L => U])(using Quotes): Expr[Any] =
    group(p, selected(f, "addRowField", many = false))
  def groupOn[L: Type, R <: DynamicObject: Type, T: Type, U: Type](p: Expr[PivotTable[L, R, T]], f: Expr[L => U])(using Quotes): Expr[Any] =
    group(p, selected(f, "groupOn", many = true))
  def groupOnTyped[L: Type, R <: DynamicObject: Type, T: Type, G: Type](p: Expr[PivotTable[L, R, T]])(using Quotes): Expr[Any] =
    group(p, fieldsOfType[G, L])

  /** `items => new { val a = ..; val b = .. }`: each val is a data field, computed by its own lambda. */
  def map[L: Type, R <: DynamicObject: Type, T: Type, U: Type](p: Expr[PivotTable[L, R, T]], f: Expr[Query[T] => U])(using Quotes): Expr[PivotTable[L, R, T]] = {
    import quotes.reflect.*
    strip(f.asTerm) match {
      case Block(List(d @ DefDef(_, _, _, Some(body))), closure: Closure) => strip(body) match {
          case Block(List(cls: ClassDef), _) =>
            val columns = cls.body.collect { case v @ ValDef(name, _, Some(rhs)) =>
              otherVal(cls.body.map(_.symbol), rhs).foreach(r => report.errorAndAbort(s"$name in PivotTable.map cannot use ${r.symbol.name}: each val is computed on its own", r.pos))
              val only = Block(List(DefDef.copy(d)(d.name, d.paramss, d.returnTpt, Some(rhs.changeOwner(d.symbol)))), closure)
              // Beta reduction renews the parameter in the types of the body too, which substituting it with a TreeMap does not.
              val lambda = '{ (items: Query[T]) => ${ Term.betaReduce(only.select(defn.FunctionClass(1).methodMember("apply").head).appliedTo('{ items }.asTerm)).get.asExprOf[Any] } }
              '{ DataField[T, Any](${ Expr(name) }, QM.clientLambda1[Query[T], Any]($lambda)) }
            }
            '{ $p.addDataFieldList(${ Expr.ofList(columns) }) }
          case _ => badMap
        }
      case _ => badMap
    }
  }
  private def otherVal(using Quotes)(members: List[quotes.reflect.Symbol], t: quotes.reflect.Term): Option[quotes.reflect.Ref] = {
    import quotes.reflect.*
    new TreeAccumulator[Option[Ref]] {
      def foldTree(found: Option[Ref], t: Tree)(o: Symbol) = t match {
        case r: Ref if members.contains(r.symbol) => Some(r)
        case _ => found.orElse(foldOverTree(None, t)(o))
      }
    }.foldTree(None, t)(Symbol.spliceOwner)
  }
  private def badMap(using Quotes) =
    quotes.reflect.report.errorAndAbort("Expression in PivotTable.map is not supported. Only anonymous classes can be returned, e.g. pivot map { items => new { val c = ??? } }")

  private def pivot[T: Type](q: Expr[Query[T]], names: List[String])(using Quotes): Expr[Any] = remaining[T](names) match { case '[l] =>
    '{ PivotSteps.start[l, T]($q, ${ Expr(names) }) }
  }

  private def group[L: Type, R <: DynamicObject: Type, T: Type](p: Expr[PivotTable[L, R, T]], names: List[String])(using Quotes): Expr[Any] = {
    import quotes.reflect.*
    val src = declared(TypeRepr.of[T])
    val before = declared(TypeRepr.of[R]).map(_._1).toSet.intersect(src.map(_._1).toSet)
    val row = src.filter((n, _) => before(n) || names.contains(n))
    val factory = rowFactory(row)
    (remaining[L](names), refined(row).asType) match { case ('[l], '[type r <: DynamicObject; r]) =>
      '{ PivotSteps.group[l, r, T]($p, ${ Expr(names) }, $factory) }
    }
  }

  private def remaining[L: Type](used: List[String])(using Quotes): Type[?] = {
    import quotes.reflect.*
    refined(declared(TypeRepr.of[L]).filterNot((n, _) => n == "map" || used.contains(n))).asType
  }
  private def refined(using Quotes)(fields: Fields[quotes.reflect.TypeRepr]): quotes.reflect.TypeRepr = {
    import quotes.reflect.*
    fields.foldLeft(TypeRepr.of[PivotRow]) { case (t, (n, r)) => Refinement(t, n, ByNameType(r)) }
  }

  private def result(using Quotes)(t: quotes.reflect.TypeRepr): quotes.reflect.TypeRepr = {
    import quotes.reflect.*
    t match { case ByNameType(r) => r; case MethodType(Nil, _, r) => r; case r => r.widen }
  }
  private def isField(using Quotes)(s: quotes.reflect.Symbol): Boolean = {
    import quotes.reflect.*
    def flag(f: Flags) = s.flags.is(f)
    (s.isValDef || s.isDefDef && s.paramSymss.flatten.isEmpty) && !s.isClassConstructor && !flag(Flags.Module) && !flag(Flags.Private) && !flag(Flags.Protected) && !flag(Flags.Synthetic) && !s.name.contains("$") && !notFields(s.name)
  }

  /** The fields that `t` itself declares. As on 2.13, inherited ones do not count. */
  private def declared(using Quotes)(t: quotes.reflect.TypeRepr): Fields[quotes.reflect.TypeRepr] = {
    import quotes.reflect.*
    def refinements(t: TypeRepr, acc: Fields[TypeRepr]): Fields[TypeRepr] = t match {
      case Refinement(p, n, _: TypeBounds) => refinements(p, acc)
      case Refinement(p, n, i)             => refinements(p, (n, result(i)) :: acc)
      case _                               => acc
    }
    t.dealias match {
      case r: Refinement => refinements(r, Nil)
      case _: AndType    => Nil
      case c             => c.typeSymbol.declarations.filter(isField).map(s => (s.name, result(c.memberType(s))))
    }
  }

  /** The fields of P, inherited ones included, in the order 2.13 lists them: it decides how the pivot columns nest. */
  private def fieldsOfType[P: Type, L: Type](using Quotes): List[String] = {
    import quotes.reflect.*
    val t = TypeRepr.of[P].dealias
    val own = t match { case r: Refinement => declared(r).map(_._1).reverse; case _ => Nil }
    val names = (own ++ t.baseClasses.flatMap(_.declarations.filter(isField).map(_.name).reverse)).distinct
    val left = declared(TypeRepr.of[L]).map(_._1).toSet - "map"
    names.filterNot(left).foreach(n => report.errorAndAbort(s"you can not use any field which is not in RemainingType: $n"))
    names
  }

  private def strip(using Quotes)(t: quotes.reflect.Term): quotes.reflect.Term = {
    import quotes.reflect.*
    t match { case Inlined(_, Nil, b) => strip(b); case Block(Nil, b) => strip(b); case Typed(b, _) => strip(b); case _ => t }
  }

  private def selected(f: Expr[Any], method: String, many: Boolean)(using Quotes): List[String] = {
    import quotes.reflect.*
    def name(t: Term): Option[String] = strip(t) match {
      case TypeApply(Select(Apply(Select(_, "selectDynamic"), List(Literal(StringConstant(n)))), _), _) => Some(n) // a refinement's field
      case Select(_, n) => Some(n)
      case _            => None
    }
    val names = strip(f.asTerm) match {
      case Lambda(_, body) => name(body).map(List(_)).getOrElse(strip(body) match {
          case Apply(_, args) if many && args.forall(name(_).isDefined) => args.flatMap(name)
          case _ => Nil
        })
      case _ => Nil
    }
    if (names.isEmpty) report.errorAndAbort(s"Do not support $method on multi-level call, e.g. $method(t => t.area.log), only support one level call e.g. $method(t => t.area)" + (if (many) s", $method(t => (t.area, t.book))" else ""))
    names
  }

  /** Rows get a class with a method for each field, as on 2.13, for code that inspects `rowClass`. */
  private def rowFactory(using Quotes)(fields: Fields[quotes.reflect.TypeRepr]): Expr[PivotRow] = {
    import quotes.reflect.*
    val (row, map) = (TypeRepr.of[PivotRow], TypeRepr.of[Map[String, Any]])
    // newClass cannot give the class a constructor parameter without experimental API, so it captures this method's.
    val make = Symbol.newMethod(Symbol.spliceOwner, "newPivotRow", MethodType(List("m"))(_ => List(map), _ => row))
    val makeDef = DefDef(make, { case List(List(m: Term)) =>
      val create = row.typeSymbol.methodMember("createPivotRow").head
      val cls = Symbol.newClass(make, "PivotRowTypeClass", List(row), c =>
        Symbol.newMethod(c, create.name, row.memberType(create), Flags.Override, Symbol.noSymbol) ::
          fields.map((n, t) => Symbol.newMethod(c, n, ByNameType(t))), None)
      val get = This(cls).select(row.typeSymbol.fieldMember("map")).asExprOf[Map[String, Any]]
      val methods = fields.map { (n, t) => t.asType match { case '[t] =>
        val s = cls.declaredMethod(n).head
        DefDef(s, _ => Some('{ $get.get(${ Expr(n) }).get.asInstanceOf[t] }.asTerm.changeOwner(s)))
      } }
      val again = DefDef(cls.declaredMethod(create.name).head, { case List(List(m: Term)) => Some(Ref(make).appliedTo(m)); case _ => None })
      val sup = New(TypeTree.of[PivotRow]).select(row.typeSymbol.primaryConstructor).appliedTo(m)
      Some(Block(List(ClassDef(cls, List(sup), again :: methods)), New(TypeIdent(cls)).select(cls.primaryConstructor).appliedToNone))
    case _ => None })
    Block(List(makeDef), Ref(make).appliedTo('{ null: Map[String, Any] }.asTerm)).asExprOf[PivotRow]
  }
}

/** What the macros expand to. */
object PivotSteps {
  def start[L, T](q: Query[T], names: List[String]): PivotTable[L, DynamicObject, T] =
    new PivotTable(q, names.map(new PivotField(_)), Nil, Nil, new DefaultPivotRow(Map.empty))
  def pivot[L, R <: DynamicObject, T](p: PivotTable[?, R, T], names: List[String]): PivotTable[L, R, T] =
    new PivotTable(p.data, p.pivotFields ++ names.map(new PivotField(_)), p.rowFields, p.dataFields, p.rowFactory)
  def group[L, R <: DynamicObject, T](p: PivotTable[?, ?, T], names: List[String], rows: PivotRowFactory): PivotTable[L, R, T] =
    new PivotTable(p.data, p.pivotFields, p.rowFields ++ names.map(new RowField(_)), p.dataFields, rows)
}
