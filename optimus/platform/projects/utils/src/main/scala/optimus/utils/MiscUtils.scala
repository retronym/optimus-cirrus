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
package optimus.utils

import java.util.concurrent.atomic.AtomicLong
import org.slf4j
import msjava.slf4jutils.scalalog
import msjava.slf4jutils.scalalog.getLogger

import java.time.Instant
import scala.collection.LinearSeq
import scala.collection.generic.CanBuildFrom
import scala.collection.immutable
import scala.util.Failure
import scala.util.Random
import scala.util.Success
import scala.util.Try

/** @see [[TypeClasses]] */
object MiscUtils extends SourceCodeMacros {
  private val log = getLogger(this)

  private val useTestingTimestampProp = "optimus.miscUtils.useTestingTimestamp"

  private def useTestingTimestamp: Boolean = System.getProperty(useTestingTimestampProp) match {
    case "true" | "1" => true
    case _            => false
  }

  val timestampGen: AtomicLong = new AtomicLong(Instant.now.toEpochMilli)

  def nextTimestamp: Long = if (useTestingTimestamp) timestampGen.incrementAndGet() else Instant.now.toEpochMilli

  def nextTimestampAsInstant: Instant = if (useTestingTimestamp) Instant.ofEpochMilli(nextTimestamp)
  else
    throw new IllegalArgumentException(
      "you must set -D" + useTestingTimestampProp + "=true to use MiscUtils.nextTimestampAsInstant")

  //  The idea is that you can call niceBreak from code you're actively developing,
  // and the breakpoints you set here will not move around as you edit.
  def niceBreak(s: String, index: Int = 0, log: Option[slf4j.Logger] = None): Unit = {
    def breakHere() = log.foreach(_.debug(s))
    def orHere() = breakHere() // absolutely necessary
    index match {
      case 1 =>
        breakHere()
      case 2 =>
        orHere()
      case 3 =>
        orHere()
      case 4 =>
        orHere()
      case 5 =>
        orHere()
      case _ =>
        orHere()
    }
  }

  object NullCandy {
    // Instead of
    // if (Objects.nonNull(foo) && Objects.nonNull(foo.bar) && Objects.nonNull(foo.bar.baz)) ...
    // you can write
    // val bazOpt = foo.nonNull(_.bar).nonNull(_.baz)

    implicit class NonEmptyOption[A <: AnyRef](val o: Option[A]) extends AnyVal {
      def nonNull[B](f: A => B): Option[B] = o.flatMap(a => Option(f(a)))
      def `&?`[B](f: A => B): Option[B] = nonNull(f)
    }

    implicit class NullableToOption[A <: AnyRef](val a: A) extends AnyVal {
      def nonNull: Option[A] = Option(a)
      def `&?` : Option[A] = nonNull
      def nonNull[B](f: A => B): Option[B] = Option(a).flatMap(a => Option(f(a)))
      def `&?`[B](f: A => B): Option[B] = nonNull(f)
    }
  }

  implicit class OptionalToOption[A](j: java.util.Optional[A]) {
    def asScala: Option[A] = if (j.isPresent) Some(j.get()) else None
  }

  def retryWithExponentialBackoff[A](
      attempts: Int = 3,
      delayMs: Long = 500,
      exceptionClasses: List[Class[_ <: Throwable]],
      expectedResult: Option[A] = None,
      cappedDelay: Option[Long] = None)(f: () => A): A = {
    log.warn(
      s"Sleep time could reach ${(delayMs * Math.pow(2, attempts - 1)).toLong}ms with exponential backoff. Consider raising the base delayMs or reducing the number of attempts.")
    val r = new Random()
    var result = Try(f())
    var exceptionMessage = s""
    var exception: Throwable = null
    var attemptCount = 1
    var updatedDelayMs = delayMs
    def retryAttempt(): Unit = {
      if (attemptCount < attempts) {
        val updatedCappedDelayMs = Math.min(updatedDelayMs, cappedDelay.getOrElse(updatedDelayMs))

        // Keep the randomness (even if we've lost the backoff)
        val sleepTime = updatedCappedDelayMs + r.nextLong(updatedCappedDelayMs)
        if (updatedCappedDelayMs < updatedDelayMs)
          log.warn(s"Capped sleep time to $sleepTime (exponential backoff is now disabled).")

        Thread.sleep(sleepTime)
        updatedDelayMs *= 2
        attemptCount += 1
        checkResult(Try(f()))
      } else {
        val toThrow = new RuntimeException(exceptionMessage)
        if (exception ne null) throw toThrow.initCause(exception) else throw toThrow
      }
    }
    def checkResult(midResult: Try[A]): Unit = {
      midResult match {
        case Success(value) =>
          if (expectedResult.forall(_ == value)) result = midResult
          else {
            exceptionMessage = s"Attempt $attemptCount failed; expected ${expectedResult.get} but got $value"
            // log.warn(exceptionMessage)
            retryAttempt()
          }
        case Failure(ex) =>
          if (!exceptionClasses.contains(ex.getClass)) throw ex
          else {
            exceptionMessage = s"Attempt $attemptCount failed with: ${ex.getMessage} (type: ${ex.getClass.getName})"
            exception = ex
            // log.warn(exceptionMessage, ex)
            retryAttempt()
          }
      }
    }
    checkResult(result)
    result.get
  }

  // For codeString
  implicit def codeStringCandy[X](t: (() => X, String)): String = t._2

  object Endoish {

    implicit final class Optish(val b: Boolean) extends AnyVal with OptishMacros

    /**
     * Utility implicit macros to treat functions like monoids: appended left to right rather than composed right to
     * left The typical use case is when you need to apply sequential transformations and have considered using a var
     * var x: X = x0 x = foo(x) + 5 if(hmm(x)) { x = blah(x/3) } x = postProcess(x) but hate introducing mutation to
     * your code, some monad, Some(x). map(foo(_) + 5). map { x => if(hmm(x)) blah(x/3) else x }. map(postProcess). get
     * which seems both arbitrary (in that _any_ monad or functor would do) and a wasteful proliferation of closures,
     * which may introduce sync stacks.
     *
     * Instead, you can write
     *
     * x0 |> { x => foo(x) +5 }.applyIf(hmm(_)) { x => blah(x/3) } |> postProcess
     *
     * All the functions applications get inlined, so the result is efficient and sync-stack-free.
     */
    implicit final class Endoish[T](val t: T) extends AnyVal with EndoishMacros[T] {
      // applyIf is nifty, this one is not
      def boringApplyIf[U >: T](cond: Boolean)(f: T => U): U = if (cond) f(t) else t
    }

    implicit final class EndoList[A](val l: List[A]) extends AnyVal with EndoListMacros[A]
  }

  implicit final class Traversablish[CC[X] <: Traversable[X], A](private val self: CC[A]) extends AnyVal {
    // alas, we have no Applicative, and must do this manually
    /**
     * Map over `self` using `f`, returning a result only if `f` is defined for every element of `self`. Otherwise,
     * return the first error found.
     */
    def traverseEither[E, B](f: A => Either[E, B])(implicit cbf: CanBuildFrom[CC[A], B, CC[B]]): Either[E, CC[B]] = {
      val res = cbf(self); res.sizeHint(self) // result will be the same size as `self`, if we return a result
      self match { // this could just be the "exotic" case, but I feel ashamed to traverse the whole collection
        case linear: LinearSeq[A] =>
          var curr: LinearSeq[A] = linear
          while (curr.nonEmpty) {
            f(curr.head) match {
              case Right(b) => res += b
              case Left(e)  => return Left(e) // do NOT move into a closure
            }
            curr = curr.tail
          }
        case indexed: IndexedSeq[A] =>
          var ix = 0
          while (ix < indexed.size) {
            f(indexed(ix)) match {
              case Right(b) => res += b
              case Left(e)  => return Left(e) // do NOT move into a closure
            }
            ix += 1
          }
        case exotic => // no good way to bail early
          var err: Left[E, CC[B]] = null
          exotic.foreach { a =>
            if (err eq null) f(a) match {
              case Right(b) => res += b
              case Left(e)  => err = Left(e)
            }
          }
          if (err ne null) return err
      }
      Right(res.result())
    }
    // Again avoiding CT idioms by using the `Option <~> Either[Unit, ?]` natural iso
    def traverseOption[B](f: A => Option[B])(implicit cbf: CanBuildFrom[CC[A], B, CC[B]]): Option[CC[B]] =
      traverseEither(f(_).fold[Either[Unit, B]](Left(()))(Right(_))).toOption
  }

  implicit def toImmutableSet[T](cs: collection.Set[T]): immutable.Set[T] = cs match {
    case is: collection.immutable.Set[T] => is
    case x                               => x.toSet
  }

  implicit class OrderingChain[T](private val self: Ordering[T]) extends AnyVal {

    /**
     * Construct a derived ordering on [[T]] which breaks ties based on a second [[Ordering]].
     */
    // this should be called `then` but They insist on keeping `if ... then ... else ... fi` syntax a possibility.
    def orElse(other: Ordering[T]): Ordering[T] = (x: T, y: T) => {
      val bySelf = self.compare(x, y)
      if (bySelf == 0) other.compare(x, y) else bySelf
    }
    def orElseBy[U: Ordering](view: T => U): Ordering[T] = orElse(Ordering.by(view))
  }

  implicit class NumericFoldable[A](private val self: Iterable[A]) extends AnyVal {
    def sumOf[B](f: A => B)(implicit B: Numeric[B]): B = self.foldLeft(B.zero)((b, a) => B.plus(b, f(a)))
  }

  // blah.optionally(pred) = Some(blah) if pred(blah)
  implicit class Optionable[T](private val t: T) extends AnyVal {
    def optionally(pred: T => Boolean): Option[T] = if (pred(t)) Some(t) else None

    def orIfNull(u: T): T = if (t.asInstanceOf[AnyRef] ne null) t else u
  }
  // bool.thenSome(blah) = Some(blah) if bool
  implicit class ThenSome(private val pred: Boolean) extends AnyVal {
    def thenSome[T](t: => T): Option[T] = if (pred) Some(t) else None
  }

  def isPowerOfTwo(n: Long): Boolean = n > 0 && (n & (n - 1)) == 0
  implicit class LongCandy(val n: Long) extends AnyVal {
    def isPowerOfTwo: Boolean = MiscUtils.isPowerOfTwo(n)
  }
}

/*
Run something at a maximum per-minute rate over the lifetime of the squelcher
 */
class Squelch(maxPerMinute: Int) {
  private val t0 = System.currentTimeMillis()
  private val n = new AtomicLong(0)
  def apply[T](f: => T): Option[T] = {
    val dt = (System.currentTimeMillis() - t0) / (60 * 1000) + 1
    val rate = (n.get() + 1) / dt
    if (rate > maxPerMinute)
      None
    else {
      n.incrementAndGet()
      Some(f)
    }
  }
}

/**
 * Utility class for periodically logging while we perform some large number of tasks.
 */
class CountLogger(label: => String, intervalMs: Long, log: slf4j.Logger) {

  def this(label: => String, intervalMs: Long, log: scalalog.Logger) =
    this(label, intervalMs, log.javaLogger)

  def this(label: => String, intervalMs: Long) =
    this(label, intervalMs, scalalog.getLogger(classOf[CountLogger]).javaLogger)

  log.info(s"$label...")
  private val t0 = System.currentTimeMillis()
  private var t = 0L
  private var tPrint = t0 + intervalMs
  private var n = 0
  private def elapsed: Long = (t - t0) / 1000L
  private def rate: Long = if (t <= t0) 0L else 1000L * n / (t - t0)
  def apply(dn: Int): Unit = synchronized {
    n += dn
    t = System.currentTimeMillis()
    if (t > tPrint) {
      tPrint = t + intervalMs
      log.info(s"${label} n=$n elapsed=${elapsed}s rate=${rate}/s)")
    }
  }
  def apply(): Unit = apply(1)
  def done(): Int = synchronized {
    t = System.currentTimeMillis()
    log.info(s"${label} complete, n=$n, elapsed=${elapsed}s, rate=${rate}/s")
    n
  }
}
