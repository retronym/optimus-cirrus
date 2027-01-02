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
package optimus.buildtool.cache

import optimus.buildtool.artifacts.PathedArtifact
import optimus.buildtool.artifacts.CachedArtifactType
import optimus.buildtool.config.ScopeId
import optimus.buildtool.files.FileAsset
import optimus.platform._

import java.net.URL

@entity class EmptyCache extends SimpleArtifactCache(EmptyStore)

object EmptyStore extends SearchableArtifactStore with WriteableArtifactStore {
  @async override protected[buildtool] def write[T <: PathedArtifact](
      tpe: CachedArtifactType.Of[T]
  )(id: ScopeId, fingerprintHash: String, discriminator: Option[String], artifact: T): T =
    artifact
  @async override def get[T <: PathedArtifact](
      id: ScopeId,
      fingerprintHash: String,
      tpe: CachedArtifactType.Of[T],
      discriminator: Option[String]
  ): Option[T] = None
  @async override def getAll[T <: PathedArtifact](
      id: ScopeId, tpe: CachedArtifactType.Of[T], discriminator: Option[String]): Seq[T] =
    Nil
  @async override def check[T <: PathedArtifact](
      id: ScopeId,
      fingerprintHashes: Set[String],
      tpe: CachedArtifactType.Of[T],
      discriminator: Option[String]
  ): Set[String] =
    Set.empty
  override def flush(timeoutMillis: Long): Unit = ()
  @async override def close(): Unit = ()
  @async override def get(url: URL, destination: FileAsset): Option[FileAsset] = None
  @async override def put(url: URL, file: FileAsset): FileAsset = file
  @async override def check(url: URL): Boolean = false
  override def logStatus(): Seq[String] = Seq.empty
  override def incompleteWrites: Int = 0
  override def cacheMode: CacheMode = CacheMode.ReadWrite
}
