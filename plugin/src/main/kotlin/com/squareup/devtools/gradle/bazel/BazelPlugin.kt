package com.squareup.devtools.gradle.bazel

import com.squareup.devtools.gradle.bazel.cache.ReapiBuildCache
import com.squareup.devtools.gradle.bazel.cache.ReapiBuildCacheServiceFactory
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.initialization.Settings

/**
 * Unified Bazel plugin that works in both Settings and Project contexts.
 *
 * When applied in settings.gradle.kts:
 * - Registers REAPI build cache
 *
 * When applied in build.gradle.kts:
 * - Provides Bazel dependency support
 */
class BazelPlugin : Plugin<Any> {
    override fun apply(target: Any) {
        when (target) {
            is Settings -> applyToSettings(target)
            is Project -> applyToProject(target)
            else ->
                throw IllegalArgumentException(
                    "BazelPlugin can only be applied to Settings or Project, not ${target::class.simpleName}"
                )
        }
    }

    private fun applyToSettings(settings: Settings) {
        // Register REAPI build cache
        settings.buildCache.registerBuildCacheService(
            ReapiBuildCache::class.java,
            ReapiBuildCacheServiceFactory::class.java,
        )
    }

    private fun applyToProject(project: Project) {
        // Create the bazel dependency handler extension
        BazelDependencyHandler.create(project)
    }
}
