package com.squareup.devtools.gradle.bazel

import java.io.ByteArrayOutputStream
import java.io.File
import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import java.nio.charset.Charset
import javax.inject.Inject

/** Task that builds a Bazel target and resolves its JAR output. */
@CacheableTask
abstract class BazelBuildTask @Inject constructor(private val execOps: ExecOperations) : DefaultTask() {

   init {
       description = "Builds a Bazel target and resolves its JAR output"
       group = "bazel"
   }

    @get:Input abstract val bazelTarget: Property<String>

    @get:OutputFile abstract val jarFile: RegularFileProperty

    @get:Internal abstract val rootDir: RegularFileProperty

    @TaskAction
    fun buildBazelTarget() {
        // Clean prior output
        val output = jarFile.get().asFile
        output.delete()

        val rootDir = rootDir.get().asFile

        val target = bazelTarget.get()
        logger.info("Building Bazel target: $target")

        // First, build the target
        val buildResult = executeBazelCommand(rootDir, "build", target)
        if (buildResult.exitCode != 0) {
            throw RuntimeException("Bazel build failed for target $target:\n${buildResult.stdErr}")
        }

        // Then, query for the JAR file
        val queryResult = executeBazelCommand(rootDir, "cquery", "--output", "files", target)
        if (queryResult.exitCode != 0) {
            throw RuntimeException("Bazel cquery failed for target $target:\n${queryResult.stdErr}")
        }

        // Parse the JAR file path
        val jarPath =
            queryResult.stdOut
                .trim()
                .split("\n")
                .filter { it.isNotBlank() }
                .filter { it.contains("/") }
                .firstOrNull { it.endsWith(".jar") }
                ?: throw RuntimeException("No JAR file found in Bazel output for target $target")

        // Set the JAR file output
        val actualJarFile =
            if (jarPath.startsWith("/")) {
                File(jarPath)
            } else {
                File(rootDir, jarPath)
            }

        // Copy the Bazel JAR to our output location
        actualJarFile.copyTo(output, overwrite = true)

        logger.info("Bazel target $target built successfully. JAR copied to: ${output.absolutePath}")
    }

    private fun executeBazelCommand(rootDir: File, vararg args: String): CommandResult {
        val stdOut = ByteArrayOutputStream()
        val stdErr = ByteArrayOutputStream()
        val result = execOps.exec { spec ->
            spec.workingDir(rootDir)
            spec.commandLine("bazel", *args)
            spec.standardOutput = stdOut
            spec.errorOutput = stdErr
            spec.isIgnoreExitValue = true
        }

        return CommandResult(
            exitCode = result.exitValue,
            stdOut = String(stdOut.toByteArray(), Charset.defaultCharset()),
            stdErr = String(stdErr.toByteArray(), Charset.defaultCharset()),
        ).also { result ->
          logger.debug("Bazel output:\n stdOut = ${result.stdOut}\n stdErr = ${result.stdErr}")
        }
    }

    private data class CommandResult(
        val exitCode: Int,
        val stdOut: String,
        val stdErr: String,
    )
}
