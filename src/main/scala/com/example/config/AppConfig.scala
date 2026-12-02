package com.example.config

import zio._
import zio.config.magnolia.deriveConfig
import zio.config.toKebabCase

final case class HttpConfig(host: String, port: Int, requestTimeoutSeconds: Int)

final case class AppConfig(http: HttpConfig)

object AppConfig {
  val layer: ZLayer[Any, Config.Error, AppConfig] =
    ZLayer.fromZIO(ZIO.config(deriveConfig[AppConfig]))
}
