package optimus.security.akka.http.common

import com.typesafe.config.Config
import com.typesafe.config.ConfigFactory

/** Not in the export. */
object AkkaConfigurations {
  val BasicClientConfiguration: Config = ConfigFactory.load()
}
