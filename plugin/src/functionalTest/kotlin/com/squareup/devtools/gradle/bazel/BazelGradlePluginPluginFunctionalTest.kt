package com.squareup.devtools.gradle.bazel

import java.io.File
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.lang.management.ManagementFactory

class BazelGradlePluginFunctionalTest {

    @field:TempDir lateinit var projectDir: File

    private val buildFile by lazy { projectDir.resolve("build.gradle") }
    private val settingsFile by lazy { projectDir.resolve("settings.gradle") }

    // TODO: the build currently does not succeed because we have no Bazel infrastructure set up (therefore,
    //  BazelBuildTask will fail).
    @Test
    fun `can run task`() {
        // Set up the test build
        settingsFile.writeText("")
        buildFile.writeText(
            """
            plugins {
                id('java') // for standard configurations
                id('com.squareup.devtools.gradle.bazel')
            }
            
            dependencies {
              implementation(bazel.dep("foo"))
            }
            """
                .trimIndent()
        )

        // Run the build
        val result = GradleRunner.create()
          .forwardOutput()
          .withPluginClasspath()
          .withArguments(":jar")
          .withProjectDir(projectDir)
          // Java runtime magic to determine if we're in debug mode
          .withDebug(ManagementFactory.getRuntimeMXBean().inputArguments.toString().indexOf("-agentlib:jdwp") > 0)
//          .build()
          .buildAndFail()

        // Verify the result
        assertEquals(TaskOutcome.FAILED, result.task(":buildBazel_foo")?.outcome)
//        assertEquals(TaskOutcome.SUCCESS, result.task(":verifyBazelExtension")?.outcome)
    }
}
