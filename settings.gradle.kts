rootProject.name = "bazel-gradle-plugin"

dependencyResolutionManagement {
  repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
  repositories {
    mavenCentral()
  }
}

include("plugin")
include("reapi-protos")
include("reapi-cache")
