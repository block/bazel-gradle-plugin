import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.protobuf)
}

dependencies {
    api(libs.protobuf.java)
    api(libs.protobuf.kotlin)
    api(libs.grpc.protobuf)
    api(libs.grpc.stub)
    api(libs.grpc.kotlin.stub)
    api(libs.kotlinx.coroutines.core)
}

protobuf {
    protoc { artifact = libs.protobuf.protoc.get().toString() }

    plugins {
        create("grpc") {
          artifact = libs.grpc.protoc.gen.grpc.java.get().toString()
        }
        create("grpckt") {
          artifact = "${libs.grpc.protoc.gen.grpc.kotlin.get()}:jdk8@jar"
        }
    }

    generateProtoTasks {
        all().forEach { task ->
            task.plugins {
                create("grpc")
                create("grpckt")
            }
        }
    }
}

val target = libs.versions.jvmTarget.get()
tasks.withType<KotlinJvmCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(JvmTarget.fromTarget(target))
        freeCompilerArgs.add("-Xjdk-release=$target")
    }
}
