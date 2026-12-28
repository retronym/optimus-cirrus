package md.inherited
import optimus.platform._
import optimus.datatype._
import optimus.datatype.Classification._
@entity class T1(val name: FullName[Client])
@entity class T2(nm: FullName[Client]) extends T1(nm)
@entity class T3(name: FullName[Client]) extends T1(name)
@stored @entity class S1(val name: FullName[Client])
@stored @entity class S2(nm: FullName[Client]) extends S1(nm)
@stored @entity class S3(name: FullName[Client]) extends S1(name)
@stored @entity class S4(val k: Int) extends S1(FullName("x"))
@stored @entity class S5(override val name: FullName[Client]) extends S1(name)
@stored @entity trait U { val name: Int }
@stored @entity class U1(val c: City[Client], val name: Int) extends U
@embeddable final case class Em(c: City[Client])
@stored @entity class U2(val e: Em)
@stored @entity class U3(ee: Em) extends U2(ee)
@stored @entity class U4(e: Em) extends U2(e)
