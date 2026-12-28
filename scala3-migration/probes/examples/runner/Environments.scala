package optimus.examplesrun

import com.ms.zookeeper.clientutils.ZkEnv
import optimus.config.RuntimeEnvironmentEnum
import optimus.platform.dal.config._

/** The platform looks this up as a service, and the public export has none. */
class Environments extends DALEnvsProvider {
  def getRuntimeEnvforDALEnv(dalEnv: DalEnv): RuntimeEnvironmentEnum = RuntimeEnvironmentEnum.test
  def envInfoRuntime(dalEnv: DalEnv): RuntimeEnvironmentEnum = RuntimeEnvironmentEnum.test
  def brokerVirtualHostname(env: DalEnv): String = "none"
  def getZkEnvForDALEnv(mode: String): ZkEnv = throw new UnsupportedOperationException
  def splunkInstanceQa: String = "none"
  def splunkInstanceSafe(dalEnv: String): String = "none"
}
