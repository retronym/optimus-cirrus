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
package optimus.platform.relational.tree

import optimus.platform.util.ReflectUtils

import scala.language.experimental.macros
import scala.reflect.macros.blackbox
import scala.reflect.macros.whitebox

private[tree] trait TypeInfoMaterializer {
  implicit def summon[T]: TypeInfo[T] = macro SummonMacro.summonMacro[T]
}

final class SummonMacro(override val c: whitebox.Context) extends SummonImpl(c) {
  def summonMacro[T: c.WeakTypeTag]: c.Tree = this.summon(c.weakTypeOf[T])
}

class SummonImpl[C <: blackbox.Context](val c: C) {
  import c.universe._
  import internal._

  def PriqlSignature = Ident(typeOf[Signature.type].termSymbol)
  def PriqlTypeInfoParameterizedType = Ident(typeOf[TypeInfoParameterizedType.type].termSymbol)
  def PriqlTypeInfoRefinedType = Ident(typeOf[TypeInfoRefinedType.type].termSymbol)
  def PriqlTypeInfo = Ident(typeOf[TypeInfo.type].termSymbol)
  val TypeInfoCls = symbolOf[TypeInfo[_]]
  lazy val AnyClass = {
    definitions.ClassClass.info // SIDE EFFECT LOAD CLASSCLASS BECAUSE toType WON'T
    definitions.ClassClass.toType match { // tpe_*
      case tp @ TypeRef(_, _, tparam :: Nil) =>
        existentialType(tparam.typeSymbol :: Nil, tp)
      case tp =>
        tp
    }
  }

  def mkList(tpe: Type, elems: List[c.Tree]): c.Tree = {
    internal.gen.mkMethodCall(
      internal.gen.mkAttributedIdent(definitions.ListModule),
      definitions.List_apply,
      tpe :: Nil,
      elems
    )
  }
  def mkList(elems: List[c.Tree]): c.Tree = {
    internal.gen.mkMethodCall(
      internal.gen.mkAttributedIdent(definitions.ListModule),
      definitions.List_apply,
      Nil,
      elems
    )
  }

  def reifyRuntimeClass(tpe: Type): Tree =
    q"${Literal(Constant(tpe))}"

  def findImplicitGenericTypeInfo(tpe: Type, withMacrosDisabled: Boolean): Tree = {
    val pt = appliedType(TypeInfoCls, tpe :: Nil)
    val result = c.inferImplicitValue(pt, silent = true, withMacrosDisabled = true).orElse {
      // avoid going through macro infra again; assume we're the only materializer
      if (!withMacrosDisabled) summon(tpe) else EmptyTree
    }
    // avoid returning "t" for "implicit val t: TypeInfo[T] = typeInfo[T]"
    val ownerSym = c.internal.enclosingOwner
    val resultSym = result.symbol

    if (resultSym == ownerSym || isAccessor(resultSym, ownerSym))
      EmptyTree
    else
      result
  }

  private def isAccessor(maybeAccessor: Symbol, maybeAccessed: Symbol): Boolean =
    maybeAccessor != null && maybeAccessor.isMethod &&
      maybeAccessor.asMethod.isAccessor && maybeAccessor.asMethod.accessed == maybeAccessed

  def summon(tpe: Type): c.Tree = {
    val tpeTree = TypeTree(tpe)
    val typeInfoTree = findImplicitGenericTypeInfo(tpe, true) orElse {

      // return list of TypeInfo[_] tree
      def genTypeArgumentGenericTypeInfos(tpe: Type): List[Tree] = {
        tpe match {
          case _: SingleType => Nil // fine - objects have no type args anyway

          case TypeRef(_, tSym, tArgs) =>
            if (isSkolem(tSym) || (tSym.isAbstract && !tSym.isClass))
              c.abort(
                c.enclosingPosition,
                s"Can't create GenericTypeInfo from type $tpe because it's an abstract or a skolem type"
              )

            for (arg <- tArgs) yield {
              // N.B. we allow macro expansion so we may be called recursively
              if (arg.takesTypeArgs) {
                // higherkind
                val PolyType(typeParams, resultType) = arg.etaExpand
                // Literal(Constant(tpe)) == classOf[tpe]; see gen.mkClassOf
                val clazz = Literal(Constant(internal.existentialType(typeParams, resultType)))
                val typeArgs = typeParams.map(t => q"$PriqlTypeInfo.noInfo")
                q"$PriqlTypeInfo.javaTypeInfo($clazz).copy(typeParams = ${mkList(typeArgs)})"
              } else
                findImplicitGenericTypeInfo(arg, false) orElse {
                  c.abort(
                    c.enclosingPosition,
                    s"Can't create GenericTypeInfo from type $tpe because it has abstract or skolem argument $arg"
                  )
                }
            }

          case _ => Nil
        }
      }

      def genStructuralMethodInfo(pureStructuralMethods: List[MethodSymbol]) = {
        val trees: List[Tree] = pureStructuralMethods.map { sym =>
          val paramTypes = sym.paramLists.flatten.map(_.typeSignature)
          val returnType = sym.returnType
          val returnClass = reifyRuntimeClass(returnType)
          val richReturnType = extractJavaType(returnType)
          val argumentClasses = paramTypes.map { t =>
            reifyRuntimeClass(t)
          }
          val argumentClassesSeq = mkList(AnyClass, argumentClasses)
          val name = Literal(Constant(sym.name.toString))
          q"$PriqlSignature.apply($name, $returnClass, $argumentClassesSeq, $richReturnType)"
        }

        mkList(trees)
      }

      // return type is the tree of Seq[(String, Class[_])]
      def extractConstructorParams(tpe: Type) = {
        val sym = tpe.decl(termNames.CONSTRUCTOR)

        val exprs =
          if (sym == NoSymbol) Nil
          else {
            val ctor = if (sym.asTerm.isOverloaded) sym.asTerm.alternatives.head.asMethod else sym.asMethod

            ctor.paramLists.flatten map { p =>
              val clazz = reifyRuntimeClass(p.typeSignature)
              q"(${p.name.toString}, $clazz)"
            }
          }

        mkList(appliedType(definitions.TupleClass(2), definitions.StringClass.toType :: AnyClass :: Nil), exprs)
      }

      // return type is tree of JavaReflectType
      def extractJavaType(tpe: Type, knownTypes: Map[Symbol, Tree] = Map.empty): Tree = {
        if (tpe =:= typeOf[Any]) reifyRuntimeClass(typeOf[Any])
        else
          knownTypes.getOrElse(
            tpe.typeSymbol, {
              tpe.dealias match {
                case dealiased @ TypeRef(_, _, realArgTypes) =>
                  val javaCls = reifyRuntimeClass(dealiased)
                  realArgTypes match {
                    case Nil => javaCls
                    case args =>
                      val argTrees = args.map(a => extractJavaType(a, knownTypes))
                      val argsList = mkList(argTrees)
                      q"$PriqlTypeInfoParameterizedType.apply($argsList, $javaCls)"
                  }
                case TypeBounds(lo, hi)        => extractJavaType(hi, knownTypes)
                case t @ SingleType(_, symbol) => extractJavaType(symbol.typeSignature, knownTypes)
                case ExistentialType(quantified, underlying) =>
                  val quantifiedJavaTypes: Map[Symbol, Tree] =
                    quantified.iterator.map(sym => sym -> extractJavaType(sym.typeSignature, knownTypes)).toMap
                  extractJavaType(underlying, quantifiedJavaTypes ++ knownTypes)
                case t @ RefinedType(parents, _) =>
                  val parentTrees = parents.map(p => extractJavaType(p))
                  val parentList = mkList(parentTrees)
                  q"$PriqlTypeInfoRefinedType.apply($parentList)"
              }
            }
          )
      }

      tpe match {
        case RefinedType(h1 :: h2 :: tail, decls) =>
          val t1 = findImplicitGenericTypeInfo(h1, false).orElse {
            c.abort(
              c.enclosingPosition,
              s"Can't create GenericTypeInfo from type $tpe because it has abstract or skolem argument"
            )
          }

          // decls does not contain structural types defined in t1 .
          val rightTpe =
            if (tail.isEmpty && decls.isEmpty) h2 else refinedType(h2 :: tail, NoSymbol, decls, c.enclosingPosition)

          val t2 = findImplicitGenericTypeInfo(rightTpe, false).orElse {
            c.abort(
              c.enclosingPosition,
              s"Can't create GenericTypeInfo from type $tpe because it has abstract or skolem argument"
            )
          }

          q"$PriqlTypeInfo.intersect($t1, $t2).cast[$tpeTree]"

        case _ =>
          val argumentGenericTypeInfos = genTypeArgumentGenericTypeInfos(tpe)

          val (types, structuralMethods) = ReflectUtils.extractRealTypesAndStructuralMethods(c.universe)(tpe)

          val filteredTypes = types.filterNot(t => t =:= typeOf[Any] || t.typeSymbol == definitions.ObjectClass)

          val runtimeClasses: Tree = { // tree of Seq[Class[_]]
            val classes: List[Tree] = filteredTypes.map(reifyRuntimeClass(_))
            mkList(AnyClass, classes)
          }

          // XXX Filter out overridden methods in nominal types
          val pureStructuralMethods = structuralMethods.filter(_.overrides.isEmpty)

          val ctorParams = extractConstructorParams(tpe)

          val typeParamsList = mkList(argumentGenericTypeInfos)

          if (pureStructuralMethods.isEmpty) {
            q"$PriqlTypeInfo.createTypeInfo[$tpeTree]($runtimeClasses, $ctorParams, $typeParamsList)"

          } else {
            // we don't bother with caching for structural methods yet... it's a rarer case
            val signatures = genStructuralMethodInfo(pureStructuralMethods)
            q"$PriqlTypeInfo.createNormalized[$tpeTree]($runtimeClasses, $signatures, $ctorParams, $typeParamsList)"

          }

      }
    }
    typeInfoTree
  }
}
