plugins {
    alias(libs.plugins.kotlin.jvm)
    id("com.squareup.devtools.gradle.bazel")
    application
}

group = "org.example"
version = "unspecified"

repositories {
    mavenCentral()
}

dependencies {
    implementation(bazel.dep("//lib"))
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
}
kotlin {
    jvmToolchain(21)
}

application {
    mainClass.set("com.squareup.example.binary.MainKt")
}

// Task to print runtime classpath in a clean format
tasks.register("printRuntimeClasspath") {
    description = "Prints the runtime classpath"
    group = "verification"

    // Use a provider to lazily resolve the classpath files
    val classpathFiles = configurations.getByName("runtimeClasspath").elements

    doLast {
        println("=== Runtime Classpath ===")
        classpathFiles.get().forEachIndexed { index, file ->
            println("${index + 1}. ${file.asFile.name}")
            println("   ${file.asFile.absolutePath}")
            when {
                file.asFile.absolutePath.contains("bazel-out") -> println("   [BAZEL DEPENDENCY]")
                file.asFile.absolutePath.contains("build/bazel/") -> println("   [BAZEL DEPENDENCY]")
                file.asFile.absolutePath.contains("build/libs") -> println("   [PROJECT DEPENDENCY]")
                file.asFile.absolutePath.contains(".gradle/caches") -> println("   [EXTERNAL DEPENDENCY]")
            }
            println()
        }
        println("Total: ${classpathFiles.get().size} files")
    }
}
