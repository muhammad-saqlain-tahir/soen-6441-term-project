name := """mawa"""
organization := "com.example"

version := "1.0-SNAPSHOT"

lazy val root = (project in file(".")).enablePlugins(PlayJava)

scalaVersion := "2.13.18"

libraryDependencies += guice
libraryDependencies += "org.jsoup" % "jsoup" % "1.24.1"

Compile / doc / javacOptions += "-private"

lazy val javadoc = taskKey[File]("Generates HTML Javadoc (including private members)")
javadoc := (Compile / doc).value
