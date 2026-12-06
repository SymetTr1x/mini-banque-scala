ThisBuild / scalaVersion := "3.9.0"

val zioVersion = "2.1.26"
val tapirVersion = "1.14.2"

lazy val root = project
  .in(file("."))
  .settings(
    name := "mini-banque-scala",
    libraryDependencies ++= Seq(
      "dev.zio" %% "zio" % zioVersion,
      "com.softwaremill.sttp.tapir" %% "tapir-zio-http-server" % tapirVersion,
      "com.softwaremill.sttp.tapir" %% "tapir-json-zio" % tapirVersion,
      "com.softwaremill.sttp.tapir" %% "tapir-swagger-ui-bundle" % tapirVersion,
      "dev.zio" %% "zio-test" % zioVersion % Test,
      "dev.zio" %% "zio-test-sbt" % zioVersion % Test
    ),
    testFrameworks += new TestFramework("zio.test.sbt.ZTestFramework"),
    // Lance le serveur dans une JVM séparée : Ctrl+C l'arrête sans fermer sbt.
    run / fork := true
  )
