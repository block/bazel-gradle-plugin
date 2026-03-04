# Gradle Bazel Plugin

A Gradle plugin that provides two key features:

1. **Bazel Dependency Support** - Allows Gradle builds to depend on Bazel targets
2. **REAPI Build Cache** - Uses Bazel's Remote Execution API as a distributed build cache backend

## Features

### Bazel Dependencies

Depend on Bazel targets directly from your Gradle build:

```kotlin
plugins {
    id("com.squareup.devtools.gradle.bazel")
}

dependencies {
    implementation(bazel.dep("//path/to:target"))
}
```

This allows Gradle and Bazel to co-exist in the same repository without maintaining parallel builds.

### REAPI Build Cache

Store Gradle build artifacts in a content-addressable storage (CAS) using the Bazel Remote Execution API. This provides:

- **Efficient deduplication** - Files are stored only once across all artifacts
- **Distributed caching** - Share cache across teams and CI/CD
- **Standard protocol** - Works with any REAPI-compatible cache server (bazel-remote, BuildBuddy, etc.)
- **Deterministic reconstruction** - Guarantees byte-identical artifact reconstruction
- **Large file support** - Automatic ByteStream API for files >2MB
- **Automatic retries** - Built-in retry policies for transient network failures (3 attempts with exponential backoff)

## Installation

Add the plugin to your `settings.gradle.kts`:

```kotlin
plugins {
    id("com.squareup.devtools.gradle.bazel")
}

buildCache {
    remote<com.squareup.devtools.gradle.bazel.cache.ReapiBuildCache> {
        endpoint = "grpcs://cache.example.com:443"  // or grpc:// for plaintext
        instanceName = ""  // optional, for multi-tenant servers
        isPush = true      // enable writes to cache
    }
}

// Authentication is configured via environment variables (see Authentication section below)
// NEVER commit credentials to version control!
```

And optionally in your `build.gradle.kts` for Bazel dependency support:

```kotlin
plugins {
    id("com.squareup.devtools.gradle.bazel")
}

dependencies {
    implementation(bazel.dep("//path/to:target"))
}
```

## Configuration

### REAPI Build Cache Options

| Property       | Type    | Default    | Description                                               |
|----------------|---------|------------|-----------------------------------------------------------|
| `endpoint`     | String  | (required) | REAPI server endpoint (`grpc://` or `grpcs://`)           |
| `instanceName` | String  | `""`       | Optional instance name for multi-tenant servers           |
| `isPush`       | Boolean | `false`    | Enable cache writes (set to `true` for CI/build machines) |

### Authentication

**Important: Never commit credentials to version control!**

The plugin reads authentication credentials from environment variables or Gradle properties:

**Environment Variables (Recommended for CI/CD):**

```bash
# Option 1: Full Authorization header
export BAZEL_CACHE_AUTH_HEADER="Bearer your-token-here"

# Option 2: Token only (automatically prefixed with "Bearer ")
export BAZEL_CACHE_TOKEN="your-token-here"

# Then run gradle normally
gradle build --build-cache
```

**Gradle Properties (For local development):**

Add to `~/.gradle/gradle.properties` (user-level, NOT project's gradle.properties):

```properties
# Option 1: Full header
bazelCacheAuthHeader=Bearer your-token-here

# Option 2: Token only
bazelCacheToken=your-token-here
```

The plugin automatically picks up these credentials. No configuration needed in `settings.gradle.kts`!

## Compatible Cache Servers

The plugin works with any REAPI-compatible cache server:

- **[bazel-remote](https://github.com/buchgr/bazel-remote)** - Lightweight, simple to deploy
- **[BuildBuddy](https://www.buildbuddy.io/)** - Feature-rich with UI and analytics
- **[Buildbarn](https://github.com/buildbarn/bb-remote-execution)** - Full remote execution support

### Quick Start with bazel-remote

```bash
# Start cache server
docker run -d --name bazel-cache \
  -p 9092:9092 \
  buchgr/bazel-remote-cache:latest

# Configure in settings.gradle.kts
buildCache {
    remote<com.squareup.devtools.gradle.bazel.cache.ReapiBuildCache> {
        endpoint = "grpc://localhost:9092"
        isPush = true
    }
}

# Build with cache
gradle build --build-cache
```

## Development

### Building

```bash
. ./bin/activate-hermit
gradle build
```

### Testing

```bash
# Unit tests
gradle test

# Integration tests  
gradle functionalTest

# All tests
gradle check
```

### Project Structure

```
bazel-gradle-plugin/
├── reapi-protos/        # REAPI protocol buffer definitions
├── reapi-cache/         # Cache implementation (shaded)
├── plugin/              # Main plugin (Settings + Project)
└── test-project/        # Example/test project
```

## Troubleshooting

### Cache not working

1. Verify cache server is running and accessible
2. Check endpoint URL format (`grpc://` or `grpcs://`)
3. Enable debug logging: `gradle build --build-cache --debug`
4. Verify `isPush = true` if you want to write to cache

### Authentication errors

Verify your credentials are set correctly:

```bash
echo $BAZEL_CACHE_TOKEN
# or
grep bazelCacheToken ~/.gradle/gradle.properties
```

If using a custom header format, use `BAZEL_CACHE_AUTH_HEADER` with the full header value:

```bash
export BAZEL_CACHE_AUTH_HEADER="X-API-Key: your-key"
```

### See also

- [TESTING.md](TESTING.md) - Detailed testing instructions with Docker

## License

This project is licensed under the Apache License, Version 2.0 - see the [LICENSE](LICENSE) file for details.
