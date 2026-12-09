// Code shared by every platform: logic, models, speech/summary engines (JNI) and the Compose UI.
//
// Source sets:
//   jvmCommonMain  – everything shared; Android and desktop are both JVM, so it may use java.io etc.
//   androidMain    – Android specifics (microphone, MediaCodec, pickers, share sheet, ...)
//   desktopMain    – Windows/Linux/macOS specifics (Java Sound, file dialogs, clipboard, ...)
//   desktopTest    – platform-independent unit tests (run on the JVM, fast)
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

// One version for all platforms, from gradle.properties.
val versionName = providers.gradleProperty("spraakie.versionName").get()
val versionCode = providers.gradleProperty("spraakie.versionCode").get()
val contactEmail = providers.gradleProperty("spraakie.contactEmail").orElse("").get().trim()

val generateBuildInfo by tasks.registering {
    val out = layout.buildDirectory.dir("generated/buildinfo")
    inputs.property("versionName", versionName)
    inputs.property("versionCode", versionCode)
    inputs.property("contactEmail", contactEmail)
    outputs.dir(out)
    doLast {
        val file = out.get().file("nl/spraakie/BuildInfo.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            """
            |package nl.spraakie
            |
            |/** Generated from gradle.properties; the same on every platform. */
            |object BuildInfo {
            |    const val VERSION_NAME = "$versionName"
            |    const val VERSION_CODE = $versionCode
            |    const val CONTACT_EMAIL = "$contactEmail"
            |}
            |""".trimMargin(),
        )
    }
}

kotlin {
    android {
        namespace = "nl.spraakie.shared"
        compileSdk {
            version = release(37) { minorApiLevel = 1 }
        }
        minSdk = 28
    }
    jvm("desktop") {
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }

    applyDefaultHierarchyTemplate()

    sourceSets {
        val jvmCommonMain by creating {
            dependsOn(commonMain.get())
            kotlin.srcDir(generateBuildInfo)
            dependencies {
                api(libs.cmp.runtime)
                api(libs.cmp.foundation)
                api(libs.cmp.ui)
                api(libs.cmp.material3)
                api(libs.cmp.material.icons.extended)
                api(libs.jb.lifecycle.viewmodel.compose)
                api(libs.jb.lifecycle.runtime.compose)
                api(libs.jb.navigation.compose)
                api(libs.androidx.datastore.preferences.core)
                api(libs.kotlinx.coroutines.core)
                api(libs.kotlinx.serialization.json)
            }
        }
        androidMain {
            dependsOn(jvmCommonMain)
            dependencies {
                implementation(libs.androidx.core.ktx)
                implementation(libs.androidx.activity.compose)
                implementation(libs.kotlinx.coroutines.android)
            }
        }
        val desktopMain by getting {
            dependsOn(jvmCommonMain)
            dependencies {
                implementation(compose.desktop.common)
                implementation(libs.kotlinx.coroutines.swing)
            }
        }
        val desktopTest by getting {
            dependencies {
                implementation(libs.junit)
                implementation(compose.desktop.currentOs)
            }
        }
    }
}
