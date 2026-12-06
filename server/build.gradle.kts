import groovy.json.JsonSlurper

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.ktor)
    alias(libs.plugins.shadow)
}

group = "com.commit451.drebin451"
version = "1.0.0"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(libs.versions.javaToolchain.get().toInt())
    }
}

application {
    mainClass = "com.commit451.drebin451.ApplicationKt"
}

val embedServerSecrets = providers.gradleProperty("embedServerSecrets")
    .map { it.toBooleanStrict() }
    .orElse(false)

tasks {
    processResources {
        // Credentials enter only the explicitly requested production fat jar, never the regular
        // resource output used by local builds, tests, or plain jars.
        exclude("*-firebase-adminsdk.json", "*service-account*.json", "drebin451-runtime-secrets.json")
    }
    shadowJar {
        inputs.property("embedServerSecrets", embedServerSecrets)
        if (embedServerSecrets.get()) {
            val secretsPath = providers.environmentVariable("SERVER_SECRETS_FILE")
                .orNull?.takeIf { it.isNotBlank() }
                ?: throw GradleException("SERVER_SECRETS_FILE is required when embedServerSecrets=true")
            val secretsFile = file(secretsPath)
            inputs.file(secretsFile).withPropertyName("serverSecretsFile")
            outputs.doNotCacheIf("The production jar contains runtime credentials") { true }
            notCompatibleWithConfigurationCache("Production credential packaging must not be cached")

            doFirst {
                val required = setOf(
                    "FIREBASE_SERVICE_ACCOUNT_BASE64",
                    "B2_KEY_ID",
                    "B2_APPLICATION_KEY",
                    "STRIPE_SECRET_KEY",
                    "STRIPE_WEBHOOK_SECRET",
                    "DREBIN451_CRON_SECRET",
                )
                val values = try {
                    JsonSlurper().parse(secretsFile, "UTF-8")
                } catch (_: Exception) {
                    // Parser errors can contain input fragments; never include the cause.
                    throw GradleException("SERVER_SECRETS_FILE must contain valid runtime credentials JSON")
                }
                if (values !is Map<*, *> || values.keys != required || required.any {
                        (values[it] as? String).isNullOrBlank()
                    }
                ) {
                    throw GradleException("SERVER_SECRETS_FILE must contain exactly the six required nonblank runtime credentials")
                }
            }
            from(secretsFile) {
                rename { "drebin451-runtime-secrets.json" }
            }
        }
        // Firebase Admin bundles many META-INF/services files (gRPC, Google API
        // client, etc.). They must be merged into the fat jar or the SDK fails at
        // runtime. INCLUDE must be set BEFORE mergeServiceFiles() so the duplicates
        // aren't dropped before they can be merged.
        duplicatesStrategy = DuplicatesStrategy.INCLUDE
        mergeServiceFiles()
    }
}

dependencies {
    api(projects.core)
    implementation(libs.logback)
    implementation(libs.ktor.serverCore)
    implementation(libs.ktor.serverNetty)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.server.cors)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.firebase.admin)
    implementation(libs.aws.s3)
    implementation(libs.apk.parser)
    testImplementation(libs.kotlin.testJunit)
    testImplementation(libs.ktor.server.test.host)
}
