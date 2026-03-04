# Testing the REAPI Build Cache

## Quick Start with bazel-remote

### 1. Start bazel-remote in Docker

```bash
docker run -d --name bazel-cache \
  -p 9092:9092 -p 8080:8080 \
  -v /tmp/bazel-remote:/data \
  buchgr/bazel-remote-cache:latest \
  --max_size 5 --dir /data
```

Check it's running:

```bash
docker logs bazel-cache
curl http://localhost:8080/status
```

### 2. Create a test project

Create `test-project/settings.gradle.kts`:

```kotlin
pluginManagement {
    includeBuild("../..")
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

rootProject.name = "test-project"
```

Create `test-project/build.gradle.kts`:

```kotlin
plugins {
    kotlin("jvm") version "2.1.20"
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(kotlin("stdlib"))
    testImplementation(kotlin("test"))
}

tasks.test {
    useKotlinTest()
}
```

Create a simple test file `test-project/src/test/kotlin/SimpleTest.kt`:

```kotlin
import kotlin.test.Test
import kotlin.test.assertEquals

class SimpleTest {
    @Test
    fun testAddition() {
        assertEquals(4, 2 + 2)
    }
}
```

### 3. Test the cache

First build (should populate cache):

```bash
cd test-project
gradle test --build-cache
```

Clean and rebuild (should use cache):

```bash
gradle clean test --build-cache
```

Look for cache hits:

```
Task ':test' FROM-CACHE
```

### 4. Monitor the cache

Check bazel-remote logs:

```bash
docker logs -f bazel-cache
```

Check stats:

```bash
curl http://localhost:8080/status
```

### 5. Stop and cleanup

```bash
docker stop bazel-cache
docker rm bazel-cache
rm -rf /tmp/bazel-remote
```

## Debugging

### Enable debug logging

Add to `gradle.properties`:

```properties
org.gradle.logging.level=debug
```

Or run with `--debug` or `--info`:

```bash
gradle test --build-cache --info
```

### Check if plugin is loaded

```bash
gradle :plugin:build
ls -lh plugin/build/libs/
```

### Common issues

1. **Plugin not found**: Make sure `includeBuild("../..")` points to the plugin root
2. **Connection refused**: Check bazel-remote is running on port 9092
3. **No cache hits**: Verify `isPush = true` and check bazel-remote logs
4. **Build errors**: Run with `--stacktrace` to see full errors

## Expected Behavior

**First build:**

- Compiles all sources
- Runs all tests
- Uploads artifacts to REAPI cache
- bazel-remote logs show `CAS` and `ActionCache` writes

**Second build (after clean):**

- Skips compilation (FROM-CACHE)
- Skips tests (FROM-CACHE)
- Downloads artifacts from REAPI cache
- bazel-remote logs show `CAS` and `ActionCache` reads

## Verification

To verify the cache is working, you should see:

1. Gradle shows "FROM-CACHE" for tasks
2. bazel-remote shows HTTP requests in logs
3. Second build is significantly faster than first
4. Files in `/tmp/bazel-remote/cas/` directory
