import sbt._

object Dependencies {
  val zioVersion = "2.1.26"
  val zioConfigVersion = "4.0.4"
  val zioLoggingVersion = "2.5.5"
  val akkaVersion = "2.6.20"
  val akkaHttpVersion = "10.2.10"
  val tapirVersion = "1.14.2"

  val all: Seq[ModuleID] = Seq(
    "dev.zio" %% "zio" % zioVersion,
    "dev.zio" %% "zio-config" % zioConfigVersion,
    "dev.zio" %% "zio-config-typesafe" % zioConfigVersion,
    "dev.zio" %% "zio-config-magnolia" % zioConfigVersion,
    "dev.zio" %% "zio-logging" % zioLoggingVersion,
    "dev.zio" %% "zio-logging-slf4j2" % zioLoggingVersion,
    "ch.qos.logback" % "logback-classic" % "1.5.16",
    "com.typesafe.akka" %% "akka-actor-typed" % akkaVersion,
    "com.typesafe.akka" %% "akka-stream" % akkaVersion,
    "com.typesafe.akka" %% "akka-http" % akkaHttpVersion,
    "dev.zio" %% "zio-json" % "1.1.3",
    "com.softwaremill.sttp.tapir" %% "tapir-akka-http-server" % tapirVersion,
    "com.softwaremill.sttp.tapir" %% "tapir-json-zio" % tapirVersion,
    "com.softwaremill.sttp.tapir" %% "tapir-swagger-ui-bundle" % tapirVersion
  )

  val test: Seq[ModuleID] = Seq(
    "dev.zio" %% "zio-test" % zioVersion,
    "dev.zio" %% "zio-test-sbt" % zioVersion,
    "info.senia" %% "zio-test-akka-http" % zioVersion
  ).map(_ % Test)
}
