ThisBuild / scalaVersion := "2.13.18"
ThisBuild / version := "0.1.0"

lazy val root = (project in file("."))
  .settings(
    name := "tapir-zio-akka-bookstore-seed",
    libraryDependencies ++= Dependencies.all ++ Dependencies.test,
    scalacOptions ++= Seq("-deprecation", "-feature"),
    testFrameworks += new TestFramework("zio.test.sbt.ZTestFramework"),
    Compile / run / fork := true,
    Test / run / fork := true,
    Test / fork := true
  )

addCommandAlias("format", "scalafmtAll; scalafmtSbt")
addCommandAlias("checkFormat", "scalafmtCheckAll; scalafmtSbtCheck")
addCommandAlias("test-unit", "testOnly *.unit.*")
addCommandAlias("test-funct", "testOnly *.functional.*")
addCommandAlias("test-integ", "testOnly *.integration.*")
addCommandAlias("load-test", "Test/runMain com.example.books.performance.LoadTest")
