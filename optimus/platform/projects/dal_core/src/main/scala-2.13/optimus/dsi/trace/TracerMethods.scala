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
package optimus.dsi.trace

import scala.language.experimental.macros
import scala.reflect.macros.blackbox.Context

private[trace] trait TracerMethods {

  /**
   * For a given traceId, records the beginning and end of an event.
   */
  def recordEvent[A](id: TraceId, event: TraceEvent.Event)(f: A): A = macro TracerMacros.recordEventImpl[A]

  /**
   * For a given bunch of traceId, records the beginning and end of an event.
   */
  def recordBatchEvent[A](ids: Set[TraceId], event: TraceEvent.Event)(f: A): A =
    macro TracerMacros.recordBatchEventImpl[A]

  def recordEventsBatch[A](events: Seq[(TraceId, TraceEvent.Event)])(f: A): A =
    macro TracerMacros.recordEventsBatchImpl[A]
}

class TracerMacros(val c: Context) {
  import Tracer._
  import c.universe._

  def recordEventImpl[A: c.WeakTypeTag](id: c.Expr[TraceId], event: c.Expr[TraceEvent.Event])(
      f: c.Expr[A]): c.Expr[A] = {

    reify {
      val st = patch.MilliInstant.now()
      // We can't use f.splice directly because it can be re-ordered to run
      // after doRecordTrace, so the recorded time would be bogus - almost
      // certainly 0. So we pass result of f.splice to doRecordTrace to inhibit reordering.
      doRecordTrace(id.splice, event.splice, st, f.splice)
    }
  }

  def recordBatchEventImpl[A: c.WeakTypeTag](ids: c.Expr[Set[TraceId]], event: c.Expr[TraceEvent.Event])(
      f: c.Expr[A]): c.Expr[A] = {
    reify {
      val st = patch.MilliInstant.now()
      // We can't use f.splice directly because it can be re-ordered to run
      // after doRecordTrace, so the recorded time would be bogus - almost
      // certainly 0. So we pass result of f.splice to doBatchRecordTrace to inhibit reordering.
      doBatchRecordTrace(ids.splice, event.splice, st, f.splice)
    }
  }

  def recordEventsBatchImpl[A: c.WeakTypeTag](events: c.Expr[Seq[(TraceId, TraceEvent.Event)]])(
      f: c.Expr[A]): c.Expr[A] = {
    reify {
      val st = patch.MilliInstant.now()
      // We can't use f.splice directly because it can be re-ordered to run
      // after doRecordTrace, so the recorded time would be bogus - almost
      // certainly 0. So we pass result of f.splice to doBatchRecordTrace to inhibit reordering.
      doRecordEventsBatchTrace(events.splice, st, f.splice)
    }
  }

}
