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
package optimus.tools.scalacplugins.entity

import scala.tools.nsc.Global

trait StagingPluginDefinitions {
  val global: Global
  import global._
  import definitions._
  import rootMirror.getClassIfDefined

  lazy val CollectionSeqClass = getClassIfDefined("scala.collection.Seq")
  lazy val IterableOnceOpsClass = getClassIfDefined("scala.collection.IterableOnceOps")
  lazy val CanBuildFromClass = getClassIfDefined("scala.collection.generic.CanBuildFrom")
  lazy val IterableOnceOps_to = getMemberIfDefined(IterableOnceOpsClass, TermName("to"))
  lazy val StreamClass = getClassIfDefined("scala.collection.immutable.Stream")
  lazy val StreamModuleClass = StreamClass.companionModule.moduleClass
  lazy val LazyListClass = getClassIfDefined("scala.collection.immutable.LazyList")
  lazy val LazyListModuleClass = LazyListClass.companionModule.moduleClass
  lazy val SortedSetClass = symbolOf[collection.immutable.SortedSet[Any]]

  lazy val Predef_augmentString = getMemberIfDefined(definitions.PredefModule, TermName("augmentString"))
  lazy val Predef_wrapString = getMemberIfDefined(definitions.PredefModule, TermName("wrapString"))

  private def oneArg(s: Symbol) = s.paramss match {
    case List(List(_)) => true
    case _             => false
  }
  lazy val OptimusDoubleBuilderClass = getClassIfDefined("optimus.collection.OptimusDoubleBuilder")
  lazy val GrowablePlusEquals =
    getClassIfDefined("scala.collection.mutable.Growable").info.member(TermName("+=").encode).filter(oneArg)

  // Extractor for Apply and TypeApply. Applied.unapply matches any tree, not just applications
  object Application {
    def unapply(t: GenericApply): Some[(Tree, List[Tree], List[List[Tree]])] = {
      val applied = treeInfo.dissectApplied(t)
      Some((applied.core, applied.targs, applied.argss))
    }
  }

  object NeedsUnsorted {
    def unapply(tree: Tree): Option[Tree] = tree match {
      case Apply(Apply(x, _), List(buildFrom)) if tree.isInstanceOf[ApplyToImplicitArgs] =>
        def finish(collType: Type, sel: Select, col: Tree) = {
          val takesCanBuildFrom = buildFrom.tpe.typeSymbol.isNonBottomSubClass(CanBuildFromClass)
          val calledOnSortedSet = collType.typeSymbol.isNonBottomSubClass(SortedSetClass)

          if (calledOnSortedSet && takesCanBuildFrom) {
            val usesUnsorted = sel.name.string_==("unsorted")
            val resultIsSorted =
              buildFrom.tpe.baseType(CanBuildFromClass).typeArgs.last.typeSymbol.isNonBottomSubClass(SortedSetClass)
            if (!resultIsSorted && !usesUnsorted) {
              Some(col)
            } else None
          } else None
        }
        x match {
          case TypeApply(sel @ Select(Select(view @ Apply(TypeApply(_, List(_, collType)), col :: Nil), name), _), _)
              if view.symbol.name.string_==("collToAsyncMarker") =>
            finish(collType.tpe, sel, col)
          case TypeApply(sel @ Select(qual, _), _) =>
            finish(qual.tpe, sel, qual)
          case _ =>
            None
        }
      case _ => None
    }
  }

  def foreachParamsAndArgs(params: List[Symbol], args: List[Tree])(f: (Symbol, Tree) => Unit): Unit = args match {
    case Nil =>
    case a :: as =>
      params match {
        case p :: Nil => f(p, a); foreachParamsAndArgs(params, as)(f)
        case p :: ps  => f(p, a); foreachParamsAndArgs(ps, as)(f)
        case Nil      => throw new IllegalStateException() // empty params, nonempty args?
      }
  }
}
