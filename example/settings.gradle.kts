pluginManagement {
    includeBuild("..")
}

plugins {
    id("com.squareup.devtools.gradle.bazel")
}

buildCache {
    remote<com.squareup.devtools.gradle.bazel.cache.ReapiBuildCache> {
        endpoint = "grpc://localhost:9092"
        instanceName = ""
        isPush = true
    }
}

rootProject.name = "example-project"

include("lib-core")
include("lib-utils")
include("app")
