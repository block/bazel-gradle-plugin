import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
    implementation(project(":reapi-protos"))
    implementation(kotlin("stdlib"))
    implementation(libs.grpc.netty.shaded)
    implementation(libs.grpc.protobuf)
    implementation(libs.grpc.stub)
    implementation(libs.grpc.kotlin.stub)
    implementation(libs.protobuf.java)
    implementation(libs.protobuf.kotlin)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.commons.compress)
    implementation(libs.commons.codec)
    implementation(libs.guava)

    compileOnly(gradleApi())
    compileOnly(libs.slf4j.api)

    // TODO: why do we have these declarations here, when we're also using `testing {}` below?
    testImplementation(gradleTestKit())
    testImplementation(libs.grpc.testing)
    testImplementation(libs.kotlinx.coroutines.test)
}

testing {
    suites {
        val test by getting(JvmTestSuite::class) { useJUnitJupiter() }

        val functionalTest by
            registering(JvmTestSuite::class) {
                useJUnitJupiter()

                dependencies {
                    implementation(project())
                    implementation(project(":reapi-protos"))
                    implementation(gradleTestKit())
                    implementation(libs.grpc.testing)
                    implementation(libs.grpc.inprocess)
                    implementation(libs.grpc.netty.shaded)
                    implementation(libs.grpc.protobuf)
                    implementation(libs.grpc.stub)
                    implementation(libs.protobuf.java)
                    implementation(libs.commons.compress)
                    implementation(libs.commons.codec)
                }

                targets { all { testTask.configure { shouldRunAfter(test) } } }
            }
    }
}

tasks.named("check") {
  dependsOn(testing.suites.named("functionalTest"))
}

val target = libs.versions.jvmTarget.get()
tasks.withType<KotlinJvmCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(JvmTarget.fromTarget(target))
        freeCompilerArgs.add("-Xjdk-release=$target")
    }
}
