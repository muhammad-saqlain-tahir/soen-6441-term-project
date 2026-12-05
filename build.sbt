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
javadoc := {
  (Test / compile).value
  val output = target.value / "java-javadoc"
  IO.createDirectory(output)
  val sources = ((Compile / unmanagedSources).value ++ (Test / unmanagedSources).value)
    .filter(_.getName.endsWith(".java"))
  val classpath = (Test / fullClasspath).value.files.mkString(java.io.File.pathSeparator)
  val options = Seq("-quiet", "-private", "-Xdoclint:none", "-tag", "author:a:Author:", "-encoding", "UTF-8",
    "-d", output.getAbsolutePath, "-classpath", classpath) ++ sources.map(_.getAbsolutePath)
  val result = javax.tools.ToolProvider.getSystemDocumentationTool.run(null, null, null, options: _*)
  if (result != 0) sys.error("Javadoc generation failed")
  output
}

// Coverage counts only hand-written code: Play-generated routers, reverse routes and Twirl views are excluded.
jacocoExcludes := Seq(
  "router.*",
  "views.*",
  "controllers.routes*",
  "controllers.Reverse*",
  "controllers.javascript.*"
)
