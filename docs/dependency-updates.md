# Stable dependency refresh

Release availability checked on **2026-12-02** against the publishers' Maven metadata,
exact release POMs, Gradle's release API, npm, Node.js, and GitHub release tags. Alpha,
beta, RC, milestone, EAP, development, and snapshot versions were excluded from upgrades.

## Build toolchain

- Kotlin and the Compose compiler: **2.4.10 → 2.5.0**.
  [Official release history](https://kotlinlang.org/docs/releases.html) and
  [published KGP metadata](https://repo.maven.apache.org/maven2/org/jetbrains/kotlin/kotlin-gradle-plugin/maven-metadata.xml).
- Gradle wrapper: **9.5.0 → 9.9.3**. Regenerated the scripts/JAR with the new wrapper
  task, pinned the distribution SHA-256, and checked the wrapper JAR against the
  [official release checksums](https://services.gradle.org/versions/current).
- Android Gradle Plugin: **9.3.1 → 9.5.3**.
  [Google Maven metadata](https://dl.google.com/dl/android/maven2/com/android/tools/build/gradle/maven-metadata.xml)
  and [release/compatibility notes](https://developer.android.com/build/releases/agp-9-5-0-release-notes).
- Android compile SDK: **37 → 37.1**, required by
  [Compose Multiplatform 1.13.0](https://github.com/JetBrains/compose-multiplatform/releases/tag/v1.13.0).
  Minimum SDK **24**, target SDK **37**, Java **21**, app identity, and app release version
  are unchanged. This uses the released SDK, not a preview SDK.

Kotlin's [fully tested compatibility matrix](https://kotlinlang.org/docs/gradle-configure-project.html)
lists Gradle through 9.8.1 and AGP through 9.4.1 for Kotlin 2.5.0, and explicitly permits
newer versions with possible warnings/limitations. The newer stable Gradle/AGP versions
above therefore require the project-specific build, test, and packaging checks; they
are not claimed to be inside that fully tested upstream matrix.

## Libraries

Each linked metadata document was filtered for stable versions, and the selected release's
POM was also fetched successfully. Families with multiple artifacts were checked individually.

- Compose Multiplatform: **1.11.1 → 1.13.0** ([source](https://repo.maven.apache.org/maven2/org/jetbrains/compose/compose-gradle-plugin/maven-metadata.xml)).
- Material 3: **1.11.0-alpha07 → 1.13.0**, replacing the existing alpha ([source](https://repo.maven.apache.org/maven2/org/jetbrains/compose/material3/material3/maven-metadata.xml)).
- Navigation 3: **1.1.1 → 1.2.0** ([source](https://repo.maven.apache.org/maven2/org/jetbrains/androidx/navigation3/navigation3-ui/maven-metadata.xml)).
- DataStore: **1.2.1 → 1.3.0** ([source](https://dl.google.com/dl/android/maven2/androidx/datastore/datastore-preferences/maven-metadata.xml)).
- Ktor client, server, serialization, and plugin: **3.5.1 → 3.6.2** ([Maven](https://repo.maven.apache.org/maven2/io/ktor/ktor-server-core-jvm/maven-metadata.xml), [plugin](https://plugins.gradle.org/plugin/io.ktor.plugin)).
- Logback: **1.6.0 → 1.6.8** ([source](https://repo.maven.apache.org/maven2/ch/qos/logback/logback-classic/maven-metadata.xml)).
- KMPalette: **4.0.0-beta02 → 4.0.0**, replacing the existing beta ([source](https://repo.maven.apache.org/maven2/com/materialkolor/palette/core/maven-metadata.xml)).
- Firebase Admin: **9.6.0 → 9.12.0** ([source](https://repo.maven.apache.org/maven2/com/google/firebase/firebase-admin/maven-metadata.xml)).
- Firebase Android BoM: **34.16.0 → 35.2.0** ([source](https://dl.google.com/dl/android/maven2/com/google/firebase/firebase-bom/maven-metadata.xml)). FCM remains BoM-managed.
- KMPAuth: **3.0.5 → 3.0.6** ([source](https://repo.maven.apache.org/maven2/io/github/mirzemehdi/kmpauth-google/maven-metadata.xml)).
- Google Services plugin: **4.5.0 → 4.6.0** ([source](https://dl.google.com/dl/android/maven2/com/google/gms/google-services/maven-metadata.xml)).
- AWS Kotlin SDK/S3: **1.8.16 → 1.9.51** ([source](https://repo.maven.apache.org/maven2/aws/sdk/kotlin/s3/maven-metadata.xml)).
- Coil: **3.5.0 → 3.6.3** ([source](https://repo.maven.apache.org/maven2/io/coil-kt/coil3/coil-compose/maven-metadata.xml)).

Already at their latest published stable version: Activity **1.13.0**, JetBrains Lifecycle
**2.11.0**, coroutines **1.11.0**, APK Parser **2.6.10**, and Foojay **1.0.0**.
Material Icons remains at its final published version **1.7.3**, now explicitly cataloged
instead of using the deprecated Compose convenience accessor.

The existing `com.jawnnypoo:firebase-auth:2.4.0-wasm` fork is deliberately unchanged:
[its published metadata](https://repo.maven.apache.org/maven2/com/jawnnypoo/firebase-auth/maven-metadata.xml)
contains no newer release, and the app relies on its JS/Wasm variants. The `-wasm` suffix
is a custom fork identifier; this refresh does not introduce a new prerelease auth dependency.
Shadow continues to use the version bundled by the Ktor plugin rather than a conflicting
independently versioned plugin declaration.

### Transitive prerelease audit

The resolved graphs were compared against the pre-update `c0f72d4` checkout. No new
prerelease module/version was introduced. Credential Manager is constrained to stable
**1.6.0** on both compile and runtime classpaths: Firebase otherwise requests **1.2.0-rc01**
for compilation even though KMPAuth already selects stable **1.6.0** at runtime.
[Google Maven metadata](https://dl.google.com/dl/android/maven2/androidx/credentials/credentials/maven-metadata.xml)
confirms 1.6.0 is the latest stable release.

Six existing upstream prerelease components remain at their **unchanged** versions:

- Google Play services identity credentials **16.0.0-alpha08**, required by stable
  Credential Manager 1.6.0. That coordinate has no published stable release.
- Firebase Admin/Google Cloud's OpenTelemetry extension incubator **1.35.0-alpha**,
  GCP resources **1.37.0-alpha**, gRPC instrumentation **2.1.0-alpha**, instrumentation
  API incubator **2.1.0-alpha**, and semantic conventions **1.29.0-alpha**. Most of these
  coordinates are alpha-only; the SDK-selected telemetry family is deliberately not
  independently forced to incompatible versions or excluded from the server.

This is a stable-only **upgrade**, not a claim that the entire upstream dependency graph
contains no historical prereleases. CI checks every selected application module/version
and permits only those exact six inherited coordinates; a newer alpha, beta, or RC fails:

```shell
./gradlew -I scripts/check-dependency-stability.gradle checkDependencyStability --no-configuration-cache
```


## CI and deployment tooling

- `actions/setup-node`: **v7.2.0**, pinned to its verified commit
  ([release](https://github.com/actions/setup-node/releases/tag/v7.2.0)).
- `softprops/action-gh-release`: **v3.0.4 → v3.0.5**, pinned to its verified commit
  ([release](https://github.com/softprops/action-gh-release/releases/tag/v3.0.5)).
- Hosting deployment Node.js: **20 → 26.14.0**, the current LTS release in
  [Node's distribution index](https://nodejs.org/dist/index.json).
- Firebase CLI: previously floating; now pinned to stable **15.37.0**
  ([npm metadata](https://registry.npmjs.org/firebase-tools/15.37.0)).
- Checkout **v7.0.1**, setup-java **v6.3.0**, paths-filter **v4.0.3**, setup-gcloud
  **v3.0.1**, and drebin451-release **v1.0.2** already use the latest stable release commits.

CI explicitly runs the shared/core target test suites and additionally builds the production
JS/Wasm compatibility distribution without production credentials. The shared web targets
declare `binaries.executable()` so Compose 1.13's browser-test configuration check can bundle
Skiko through webpack ([upstream issue](https://youtrack.jetbrains.com/issue/CMP-4906)).
CI uses the runner's preinstalled Android SDK and AGP's normal missing-package handling,
without a separate SDK installation step, and prints executed JUnit test totals by target.
Server credential-packaging checks continue
to use synthetic test values. Local compilation/testing remains Android-only,
as required by `AGENTS.md`; refreshing npm lockfiles is dependency resolution only, not a
local web compilation or browser run.
