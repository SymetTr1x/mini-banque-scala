ThisBuild / scalaVersion := "3.9.0"

val tapirVersion = "1.14.2"

lazy val root = project
  .in(file("."))
  .settings(
    name := "mini-banque-scala",
    libraryDependencies ++= Seq(
      "dev.zio" %% "zio" % "2.1.26",
      // API HTTP : Tapir décrit les endpoints, zio-http les sert, zio-json gère le JSON
      "com.softwaremill.sttp.tapir" %% "tapir-zio-http-server" % tapirVersion,
      "com.softwaremill.sttp.tapir" %% "tapir-json-zio" % tapirVersion,
      // Swagger UI (bonus) : documentation interactive générée depuis les endpoints
      "com.softwaremill.sttp.tapir" %% "tapir-swagger-ui-bundle" % tapirVersion,
      "org.scalameta" %% "munit" % "1.3.6" % Test,
      "dev.zio" %% "zio-test" % "2.1.26" % Test,
      "dev.zio" %% "zio-test-sbt" % "2.1.26" % Test
    ),
    testFrameworks += new TestFramework("zio.test.sbt.ZTestFramework")
  )
