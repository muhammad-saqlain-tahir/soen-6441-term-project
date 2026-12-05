name := """mawa"""
organization := "com.example"

version := "1.0-SNAPSHOT"

lazy val root = (project in file(".")).enablePlugins(PlayJava)

scalaVersion := "2.13.18"

libraryDependencies += guice
libraryDependencies += "org.jsoup" % "jsoup" % "1.24.1"
libraryDependencies += "org.apache.pekko" %% "pekko-actor-typed" % "1.0.3"
libraryDependencies += "org.apache.pekko" %% "pekko-actor-testkit-typed" % "1.0.3" % Test

Compile / doc / javacOptions += "-private"

lazy val javadoc = taskKey[File]("Generates HTML Javadoc (including private members)")
javadoc := (Compile / doc).value

// Coverage counts only hand-written code: Play-generated routers, reverse routes and Twirl views are excluded.
jacocoExcludes := Seq(
  "router.*",
  "views.*",
  "controllers.routes*",
  "controllers.Reverse*",
  "controllers.javascript.*"
)

val pekkoVersion = "1.0.3"
libraryDependencies ++= Seq(
  "org.apache.pekko" %% "pekko-actor-typed" % pekkoVersion,
  "org.apache.pekko" %% "pekko-actor-testkit-typed" % pekkoVersion % Test
)
