package com.squareup.devtools.gradle.bazel

import org.gradle.api.Project
import org.gradle.api.artifacts.Dependency
import org.gradle.api.file.FileCollection
import org.gradle.api.tasks.TaskProvider
import javax.inject.Inject

/** Extension for adding bazel dependency support. */
abstract class BazelDependencyHandler @Inject constructor(private val project: Project) {

    private val taskMap = mutableMapOf<String, TaskProvider<BazelBuildTask>>()

    fun dep(target: String): Dependency {
        return project.dependencies.create(bazelFiles(target))
    }

    fun bazelFiles(target: String): FileCollection {
        val buildTask = getOrRegisterBuildTask(target)
        return project.files(buildTask.flatMap { it.jarFile })
    }

    private fun getOrRegisterBuildTask(target: String): TaskProvider<BazelBuildTask> {
        val sanitizedTarget = sanitize(target)
        val taskName = "buildBazel_$sanitizedTarget"

        val task = taskMap.computeIfAbsent(taskName) { name ->
          project.tasks.register(name, BazelBuildTask::class.java)
        }

        task.configure { t ->
            t.rootDir.set(project.rootDir)
            t.bazelTarget.set(target)
            t.jarFile.set(project.layout.buildDirectory.file("bazel/$taskName/output.jar"))
        }

        return task
    }

    private fun sanitize(target: String): String =
        target.replace("//", "").replace(":", "_").replace("/", "_")

    internal companion object {
        fun create(project: Project): BazelDependencyHandler {
            return project.extensions.create("bazel", BazelDependencyHandler::class.java, project)
        }
    }
}
