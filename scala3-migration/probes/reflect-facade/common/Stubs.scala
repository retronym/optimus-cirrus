// Stand-ins for the parts of Optimus that the schema code imports but that don't touch reflection.
package optimus {
  package core.utils {
    object RuntimeMirror {
      def forClassLoader(l: ClassLoader): optimus.reflect.universe.Mirror = optimus.reflect.universe.runtimeMirror(l)
    }
  }
  package exceptions { object RTException extends RuntimeException { override def equals(o: Any): Boolean = o.isInstanceOf[Exception] } }
  package graph { trait Node[+A] }
  package datatype { object DatatypeUtil { def extractPiiElementsList(fs: Array[java.lang.reflect.Field]): Seq[platform.metadatas.internal.PIIDetails] = Nil } }
  package platform {
    class projected(val indexed: Boolean = false, val queryable: Boolean = true) extends scala.annotation.StaticAnnotation
    class async extends scala.annotation.StaticAnnotation
    object NodeTry {
      def apply[A](a: => A): NodeTry[A] = new NodeTry(scala.util.Try(a))
    }
    class NodeTry[A](t: scala.util.Try[A]) { def getOrRecover[B >: A](f: PartialFunction[Throwable, B]): B = t.recover(f).get }
    object AdvancedUtils { def timed[A](a: A): (Long, A) = (0L, a) }
    package annotations {
      class handle extends scala.annotation.StaticAnnotation
      class valAccessor extends scala.annotation.StaticAnnotation
    }
    // No class has a record, so that all answers come from reflection
    package pickling {
      case class AnnotationDesc(name: String, args: Map[String, Any])
      case class TypeDesc(name: String, simpleName: String, args: List[TypeDesc])
      case class ClassDesc(tpe: TypeDesc, annotations: List[AnnotationDesc])
      object ClassDesc { def of(cls: Class[_]): Option[ClassDesc] = None }
    }
    package cm { sealed abstract class Knowable[+A] }
    package metadatas.internal {
      case class PIIDetails(name: String)
      case class MetaAnnotationAttributes(owner: String)
      case class ClassMetaData(fullClassName: String, isEntity: Boolean = false, isEmbeddable: Boolean = false, isEvent: Boolean = false, isTrait: Boolean = false,
          isAbstract: Boolean = false, isObject: Boolean = false, isMeta: Boolean = false, parents: Seq[ClassMetaData] = Nil, children: Seq[ClassMetaData] = Nil) {
        def allParents: Seq[ClassMetaData] = parents.flatMap(p => p +: p.allParents)
        def allChildren: Seq[ClassMetaData] = children.flatMap(p => p +: p.allChildren)
        def catalogingInfo: Option[MetaAnnotationAttributes] = None
        def piiElements: Seq[PIIDetails] = Nil
      }
    }
    package util {
      import metadatas.internal.ClassMetaData
      trait ResourceFinder
      object CurrentClasspathResourceFinder extends ResourceFinder
      object ClassLoaderHook { def currentClassLoader: ClassLoader = getClass.getClassLoader }
      trait Log { object log { def info(s: String): Unit = () } }
      object Registered { var all: Map[String, ClassMetaData] = Map.empty; def apply(f: ClassMetaData => Boolean) = all.filter(kv => f(kv._2)) }
      class EntityHierarchyManager(r: ResourceFinder, c: ClassLoader) { def metaData = Registered(_.isEntity) }
      class StoredHierarchyManager(r: ResourceFinder, c: ClassLoader) { def metaData = Registered(_.isEntity) }
      class EmbeddableHierarchyManager(r: ResourceFinder, c: ClassLoader) { def metaData = Registered(_.isEmbeddable) }
      class EventHierarchyManager(r: ResourceFinder, c: ClassLoader) { def metaData = Registered(_.isEvent) }
      class MetaHierarchyManager(r: ResourceFinder, c: ClassLoader) { def metaData = Registered(_.isMeta) }
    }
  }
  package scalacompat { package collection { object Unused } }
  package scalacompat.reflect {
    import optimus.reflect.universe._
    object NamedArgTree {
      def unapply(tree: Tree): Option[(Tree, Tree)] = tree match { case NamedArg(l, r) => Some((l, r)); case _ => None }
    }
  }
}
