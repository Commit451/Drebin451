import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

val appVersionName: String by project(":app").extra
val appVersionCode: Int by project(":app").extra
val appCommitHash: String by project(":app").extra

// Unlike the Android application, the web entry point has no generated BuildConfig.
val generateWebBuildInfo = tasks.register("generateWebBuildInfo") {
    val destination = layout.buildDirectory.dir("generated/source/webBuildInfo/wasmJsMain/kotlin").get()
    val source = """
        package com.commit451.drebin451

        import com.commit451.drebin451.appinfo.AppBuildInfo

        internal val webBuildInfo = AppBuildInfo("$appVersionName", $appVersionCode, "$appCommitHash")
    """.trimIndent() + "\n"
    inputs.property("source", source)
    outputs.dir(destination)
    doLast {
        destination.file("WebBuildInfo.kt").asFile.writeText(source)
    }
}

kotlin {
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser {
            testTask { enabled = false }
        }
        binaries.executable()
    }

    sourceSets {
        wasmJsMain {
            kotlin.srcDir(generateWebBuildInfo)
            dependencies {
                implementation(projects.app.shared)
                implementation(libs.compose.ui)
            }
        }
    }
}
