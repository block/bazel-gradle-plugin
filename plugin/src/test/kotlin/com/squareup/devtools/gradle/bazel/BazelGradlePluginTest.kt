package com.squareup.devtools.gradle.bazel

import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

class BazelGradlePluginTest {
    @Test
    fun `plugin creates extension`() {
        // Create a test project and apply the plugin
        val project = ProjectBuilder.builder().build()
        project.plugins.apply("com.squareup.devtools.gradle.bazel")

        // Verify the result
        assertNotNull(project.extensions.findByName("bazel"))
    }
}
