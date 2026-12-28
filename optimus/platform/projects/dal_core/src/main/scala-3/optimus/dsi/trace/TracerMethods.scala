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

private[trace] trait TracerMethods {

  /**
   * For a given traceId, records the beginning and end of an event.
   */
  inline def recordEvent[A](inline id: TraceId, inline event: TraceEvent.Event)(inline f: A): A = {
    val st = patch.MilliInstant.now()
    Tracer.doRecordTrace(id, event, st, f)
  }

  /**
   * For a given bunch of traceId, records the beginning and end of an event.
   */
  inline def recordBatchEvent[A](inline ids: Set[TraceId], inline event: TraceEvent.Event)(inline f: A): A = {
    val st = patch.MilliInstant.now()
    Tracer.doBatchRecordTrace(ids, event, st, f)
  }

  inline def recordEventsBatch[A](inline events: Seq[(TraceId, TraceEvent.Event)])(inline f: A): A = {
    val st = patch.MilliInstant.now()
    Tracer.doRecordEventsBatchTrace(events, st, f)
  }
}
