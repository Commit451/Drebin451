import com.android.ide.common.vectordrawable.Svg2Vector
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
}

// Compose's Android painter can't load SVGs. Convert the originals once at build time so
// both clients use the same vector drawables as the Drebin451 logo, without a runtime decoder.
val prepareSharedResources = tasks.register<Sync>("prepareSharedResources") {
    from("src/commonMain/composeResources")
    into(layout.buildDirectory.dir("generated/sharedResources"))
    val icons = fileTree("src/commonMain/projectIcons") { include("*.svg") }
    inputs.files(icons).withPathSensitivity(PathSensitivity.RELATIVE)
    doLast {
        val drawables = destinationDirectory.get().dir("drawable").asFile.apply { mkdirs() }
        icons.forEach { svg ->
            val xml = drawables.resolve("${svg.nameWithoutExtension}.xml")
            val errors = xml.outputStream().use { Svg2Vector.parseSvgToXml(svg.toPath(), it) }
            check(errors.isNullOrBlank()) { "Cannot convert ${svg.name}: $errors" }
        }
    }
}

compose.resources {
    customDirectory("commonMain", prepareSharedResources.flatMap { it.destinationDirectory })
}

// The notification worker has no Compose UI. Let Android inflate the same branded vectors.
val prepareNotificationIcons = tasks.register<Sync>("prepareNotificationIcons") {
    from(prepareSharedResources) { include("drawable/project_*.xml") }
    filter { line -> line.replace("512dp", "40dp") }
}
androidComponents.onVariants { variant ->
    variant.sources.res?.addGeneratedSourceDirectory(prepareNotificationIcons) { it.destinationDirectory }
}

abstract class GenerateFirebaseWebConfigTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val configFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val properties = Properties().apply {
            configFile.get().asFile.inputStream().use(::load)
        }
        val requiredKeys = listOf(
            "applicationId",
            "apiKey",
            "projectId",
            "gcmSenderId",
            "authDomain",
            "webClientId",
        )
        val values = requiredKeys.associateWith { key ->
            properties.getProperty(key)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: error("Missing Firebase web config property: $key")
        }
        val outputFile = outputDir.get()
            .file("com/commit451/drebin451/auth/FirebaseWebConfig.kt")
            .asFile
        outputFile.parentFile.mkdirs()
        val content =
            """
            package com.commit451.drebin451.auth

            public object FirebaseWebConfig {
                public const val APPLICATION_ID: String = "${values.getValue("applicationId").toKotlinStringLiteral()}"
                public const val API_KEY: String = "${values.getValue("apiKey").toKotlinStringLiteral()}"
                public const val PROJECT_ID: String = "${values.getValue("projectId").toKotlinStringLiteral()}"
                public const val GCM_SENDER_ID: String = "${values.getValue("gcmSenderId").toKotlinStringLiteral()}"
                public const val AUTH_DOMAIN: String = "${values.getValue("authDomain").toKotlinStringLiteral()}"
                public const val WEB_CLIENT_ID: String = "${values.getValue("webClientId").toKotlinStringLiteral()}"
            }
            """.trimIndent() + "\n"
        if (!outputFile.exists() || outputFile.readText() != content) {
            outputFile.writeText(content)
        }
    }

    private fun String.toKotlinStringLiteral(): String =
        replace("\\", "\\\\").replace("\"", "\\\"")
}

val generatedFirebaseWebConfigDir = layout.buildDirectory.dir("generated/source/firebaseWebConfig/wasmJsMain/kotlin")
val localFirebaseWebConfig = layout.projectDirectory.file("firebase-web-config.properties")
val exampleFirebaseWebConfig = layout.projectDirectory.file("firebase-web-config.example.properties")
val selectedFirebaseWebConfig = if (localFirebaseWebConfig.asFile.isFile) {
    localFirebaseWebConfig
} else {
    exampleFirebaseWebConfig
}

val generateFirebaseWebConfig = tasks.register<GenerateFirebaseWebConfigTask>("generateFirebaseWebConfig") {
    configFile.set(selectedFirebaseWebConfig)
    outputDir.set(generatedFirebaseWebConfigDir)
}

kotlin {
    jvmToolchain(libs.versions.javaToolchain.get().toInt())

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser {
            testTask { enabled = false }
        }
    }

    android {
        namespace = "com.commit451.drebin451.app.shared"
        compileSdk {
            version = release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()

        compilerOptions {
            jvmTarget = JvmTarget.JVM_21
        }
        androidResources {
            enable = true
        }
        withHostTest {
            isIncludeAndroidResources = true
        }
    }

    sourceSets {
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)

            // Ktor client engine (Android); the shared plugins live in commonMain.
            implementation(libs.ktor.client.cio)

            // Firebase + Google auth. The gitlive Firebase Auth fork is in wasmJsMain too;
            // Drebin451 keeps its custom Google credential-linking flow on Android.
            implementation(project.dependencies.platform(libs.firebase.bom))
            implementation(libs.firebase.auth.gitlive)
            // FCM: subscribe/unsubscribe to an app's update topic when following.
            implementation(libs.firebase.messaging)
            implementation(libs.kmpauth.google)
        }
        getByName("androidHostTest").dependencies {
            implementation(libs.robolectric)
        }
        commonMain.dependencies {
            api(projects.core)
            implementation(libs.androidx.datastore.preferences.core)
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.materialIconsExtended)
            implementation(libs.compose.ui)
            implementation(libs.compose.components.resources)
            implementation(libs.kmpauth.uihelper)
            implementation(libs.androidx.lifecycle.viewmodelCompose)
            implementation(libs.androidx.lifecycle.runtimeCompose)
            implementation(libs.androidx.lifecycle.viewmodelNavigation3)
            implementation(libs.androidx.navigation3.ui)

            // Ktor client — core + shared plugins are platform-agnostic; only the engine is
            // provided per-platform via expect/actual createHttpClient() (CIO on Android, Js on web).
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.client.auth)
            implementation(libs.ktor.serialization.kotlinx.json)

            // Coil — loads app launcher icons (App.imageUrl) over the network on every platform.
            // The Ktor fetcher reuses each target's existing engine (CIO on Android, Js on web).
            implementation(libs.coil.compose)
            implementation(libs.coil.network.ktor3)
            implementation(libs.kmpalette.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
        wasmJsMain {
            kotlin.srcDir(generateFirebaseWebConfig)
            dependencies {
                implementation(libs.firebase.auth.gitlive)
                implementation(libs.ktor.client.js)
            }
        }
    }
}
