import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
    `java-gradle-plugin`
    kotlin("jvm")
}

dependencies {
    implementation(kotlin("stdlib"))
    implementation(project(":reapi-cache"))
}

testing {
    suites {
        val test by getting(JvmTestSuite::class) { useJUnitJupiter() }

        val functionalTest by
            registering(JvmTestSuite::class) {
                useJUnitJupiter()

                dependencies { implementation(project()) }

                targets { all { testTask.configure { shouldRunAfter(test) } } }
            }
    }
}

gradlePlugin {
    val bazel by
        plugins.creating {
            id = "com.squareup.devtools.gradle.bazel"
            implementationClass = "com.squareup.devtools.gradle.bazel.BazelPlugin"
        }
}

gradlePlugin.testSourceSets.add(sourceSets["functionalTest"])

tasks.named("check") {
    // Include functionalTest as part of the check lifecycle
    dependsOn(testing.suites.named("functionalTest"))
}

val target = libs.versions.jvmTarget.get()
tasks.withType<KotlinJvmCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(JvmTarget.fromTarget(target))
        freeCompilerArgs.add("-Xjdk-release=$target")
    }
}
