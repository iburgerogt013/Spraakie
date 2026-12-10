import java.io.File
import java.net.URI
import java.security.MessageDigest
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Hexagon SDK (Qualcomm) for the NPU of Snapdragon phones: -Pspraakie.hexagonSdk=/path/6.7.0.0 or the
// environment variable HEXAGON_SDK_ROOT. Without it the app is built without NPU support.
val hexagonSdk: String? = (findProperty("spraakie.hexagonSdk") as String?) ?: System.getenv("HEXAGON_SDK_ROOT")
// The programs that run on the NPU itself; packaged as assets (they are not ARM code).
val htpAssets = layout.buildDirectory.dir("generated/htp-assets")

// ABIs to build native code for. Override with -Pspraakie.abis=arm64-v8a for a faster local build.
val targetAbis: List<String> = (findProperty("spraakie.abis") as String? ?: "arm64-v8a,x86_64")
    .split(",").map { it.trim() }.filter { it.isNotEmpty() }

// ---------------------------------------------------------------------------
// sherpa-onnx (speaker diarization): prebuilt Android libraries from the official release,
// downloaded once into the Gradle cache and verified by SHA-256. Only libonnxruntime.so and
// libsherpa-onnx-c-api.so are packaged; our own libspraakie-diarize.so links against them.
// ---------------------------------------------------------------------------
val sherpaOnnxVersion = "2.0.4"
val sherpaOnnxSha256 = "f173fd0253aba5a2258816a72dc2789e34f9a7ac27d29994e347adb9bdfe7305"
val sherpaOnnxLibs = layout.buildDirectory.dir("sherpa-onnx/jniLibs")

abstract class PrepareSherpaOnnx : DefaultTask() {
    @get:Input abstract val version: Property<String>
    @get:Input abstract val sha256: Property<String>
    @get:Input abstract val abis: ListProperty<String>
    @get:Internal abstract val cacheDir: DirectoryProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty
    @get:Inject abstract val fs: FileSystemOperations
    @get:Inject abstract val archives: ArchiveOperations

    @TaskAction
    fun run() {
        val v = version.get()
        val archive = cacheDir.get().file("sherpa-onnx-v$v-android.tar.bz2").asFile
        fun sha(f: File): String = MessageDigest.getInstance("SHA-256").let { md ->
            f.inputStream().use { input ->
                val buf = ByteArray(1 shl 16)
                while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }
        if (!archive.exists() || sha(archive) != sha256.get()) {
            archive.parentFile.mkdirs()
            val url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$v/sherpa-onnx-v$v-android.tar.bz2"
            logger.lifecycle("Downloading $url")
            val part = File(archive.path + ".part")
            URI(url).toURL().openStream().use { input -> part.outputStream().use { input.copyTo(it) } }
            val actual = sha(part)
            if (actual != sha256.get()) {
                part.delete()
                throw GradleException("sherpa-onnx archive checksum mismatch: $actual")
            }
            part.renameTo(archive)
        }
        fs.delete { delete(outputDir) }
        fs.copy {
            from(archives.tarTree(archives.bzip2(archive)))
            include(abis.get().flatMap { abi ->
                listOf("jniLibs/$abi/libonnxruntime.so", "jniLibs/$abi/libsherpa-onnx-c-api.so")
            })
            eachFile { path = path.removePrefix("jniLibs/") }
            includeEmptyDirs = false
            into(outputDir)
        }
    }
}

val prepareSherpaOnnx = tasks.register<PrepareSherpaOnnx>("prepareSherpaOnnx") {
    version.set(sherpaOnnxVersion)
    sha256.set(sherpaOnnxSha256)
    abis.set(targetAbis)
    cacheDir.set(File(gradle.gradleUserHomeDir, "caches/spraakie"))
    outputDir.set(sherpaOnnxLibs)
}

// Release signing. Values come from Gradle properties (e.g. ~/.gradle/gradle.properties)
// or environment variables, never from the repository. Without them, release builds
// fall back to the debug key so anyone can still build and install a test version.
fun secret(name: String): String? =
    (findProperty(name) as String?) ?: System.getenv(name.uppercase().replace('.', '_'))
val releaseStoreFile = secret("spraakie.storeFile")?.let { file(it) }

android {
    namespace = "nl.spraakie"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = "nl.spraakie"
        minSdk = 28
        targetSdk = 36
        // One version for all platforms: spraakie.versionName / versionCode in gradle.properties.
        versionCode = providers.gradleProperty("spraakie.versionCode").get().toInt()
        versionName = providers.gradleProperty("spraakie.versionName").get()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += targetAbis
        }
        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DCMAKE_BUILD_TYPE=Release",
                    "-DANDROID_STL=c++_shared",
                    "-DBUILD_SHARED_LIBS=ON",
                    "-DGGML_NATIVE=OFF",
                    "-DGGML_BACKEND_DL=ON",
                    "-DGGML_CPU_ALL_VARIANTS=ON",
                    "-DGGML_LLAMAFILE=OFF",
                    "-DGGML_CPU_KLEIDIAI=OFF",
                    "-DSPRAAKIE_SHERPA_LIB_DIR=${sherpaOnnxLibs.get().asFile.absolutePath}",
                    "-DLLAMA_BUILD_COMMON=OFF",
                    "-DLLAMA_BUILD_TESTS=OFF",
                    "-DLLAMA_BUILD_TOOLS=OFF",
                    "-DLLAMA_BUILD_EXAMPLES=OFF",
                    "-DLLAMA_BUILD_SERVER=OFF",
                    "-DLLAMA_BUILD_APP=OFF",
                    "-DLLAMA_OPENSSL=OFF",
                    "-DSPRAAKIE_HTP_OUT_DIR=${htpAssets.get().dir("htp").asFile.absolutePath}",
                )
                if (hexagonSdk != null) arguments += "-DHEXAGON_SDK_ROOT=$hexagonSdk"
                cppFlags += "-std=c++17"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path("../native/CMakeLists.txt")
            version = "3.31.6"
        }
    }

    signingConfigs {
        create("release") {
            if (releaseStoreFile != null) {
                storeFile = releaseStoreFile
                storePassword = secret("spraakie.storePassword")
                keyAlias = secret("spraakie.keyAlias") ?: "spraakie"
                keyPassword = secret("spraakie.keyPassword") ?: storePassword
            }
        }
    }

    buildTypes {
        // Test builds install next to the real app (own package name), e.g. to try the NPU on a phone.
        debug {
            applicationIdSuffix = ".test"
            versionNameSuffix = "-test"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (releaseStoreFile != null) {
                signingConfigs.getByName("release")
            } else {
                logger.warn("spraakie.storeFile not set: signing the release build with the debug key.")
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    sourceSets {
        getByName("main") {
            jniLibs.directories.add(sherpaOnnxLibs.get().asFile.absolutePath)
            assets.directories.add(htpAssets.get().asFile.absolutePath)
        }
    }

    packaging {
        jniLibs {
            // Model files are memory-mapped; extracted libs keep backend discovery simple.
            useLegacyPackaging = true
            // The OpenCL loader is only needed for linking: on the phone the GPU backend uses the
            // phone's own libOpenCL.so (Snapdragon/Adreno), declared in the manifest.
            excludes += "**/libOpenCL.so"
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.kotlinx.coroutines.android)
    debugImplementation(libs.androidx.compose.ui.tooling)

    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
}

// The NPU programs are made by the native build; the assets are merged after it.
tasks.configureEach {
    if (name.startsWith("merge") && name.endsWith("Assets")) {
        dependsOn(tasks.matching { it.name.startsWith("externalNativeBuild") })
    }
}

// The native build links against the prebuilt sherpa-onnx libraries, and packaging includes them.
tasks.configureEach {
    if (name.startsWith("configureCMake") || name.startsWith("buildCMake") ||
        (name.startsWith("merge") && name.endsWith("JniLibFolders"))
    ) {
        dependsOn(prepareSherpaOnnx)
    }
}
