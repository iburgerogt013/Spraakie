import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.io.File
import java.nio.file.Files
import java.net.URI
import java.security.MessageDigest
import javax.inject.Inject

// Spraakie for Windows, Linux and macOS (Compose Multiplatform). All screens and logic come from
// :shared, so every change there reaches the desktop app and the Android app alike.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    jvm {
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }
    sourceSets {
        jvmMain.dependencies {
            implementation(project(":shared"))
            implementation(compose.desktop.currentOs)
            implementation(libs.kotlinx.coroutines.swing)
        }
        jvmTest.dependencies {
            implementation(libs.junit)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Native libraries for the machine that builds: whisper.cpp + llama.cpp (from ../native, built
// with CMake) and the prebuilt sherpa-onnx runtime for speaker recognition. Each OS/CPU is built
// on its own runner in CI (.github/workflows/desktop.yml).
// ---------------------------------------------------------------------------------------------
data class SherpaPackage(val name: String, val sha256: String)

val hostOs: String = System.getProperty("os.name").lowercase().let {
    when {
        it.startsWith("windows") -> "windows"
        it.startsWith("mac") -> "macos"
        else -> "linux"
    }
}
val hostArch: String = System.getProperty("os.arch").lowercase().let {
    if (it == "aarch64" || it == "arm64") "arm64" else "x64"
}
val sherpaVersionValue = "2.0.4"
val sherpaPackages = mapOf(
    "linux-x64" to SherpaPackage("linux-x64-shared", "941e4d2617bd6cc7a57c0b5db13d1066cecaf1972c500e885bbfd754d441f4d0"),
    "windows-x64" to SherpaPackage("win-x64-shared-MD-Release", "5a1ad01f99cc4ccb4dfd2078d55bd96a3b22b369e9c55d293202f5851919a84a"),
    "windows-arm64" to SherpaPackage("win-arm64-shared-MD-Release", "e1c27b950c57cbcee6486805e832862b00c24f24b2740bf88f111529aca758b6"),
    "macos-x64" to SherpaPackage("osx-universal2-shared", "b1bc569a86bedb086561a3545eade4516387938b76c5ad28bbff092e61812e2a"),
    "macos-arm64" to SherpaPackage("osx-universal2-shared", "b1bc569a86bedb086561a3545eade4516387938b76c5ad28bbff092e61812e2a"),
)

// OpenVINO runtime for the NPU of Intel Core Ultra processors (x64 Windows and Linux), taken from the
// openvino package on PyPI: it holds the libraries, headers and CMake files needed to build against it.
data class OpenVinoWheel(val url: String, val sha256: String)
val openVinoWheels = mapOf(
    "linux-x64" to OpenVinoWheel(
        "https://files.pythonhosted.org/packages/f3/ff/3a5d14755dd0ff549544f1119981d47d4bf1f26a7dac54f79be0b1c4a283/openvino-2026.5.1-23908-cp312-cp312-manylinux_2_28_x86_64.whl",
        "e5861b1d6cc8ad199fe47700a5fe30b181d33363c8ad01663ee76f414b558d00",
    ),
    "windows-x64" to OpenVinoWheel(
        "https://files.pythonhosted.org/packages/ae/4f/8f8da7581d2e96dff8f372cc5fc452799a407789e7a0922abf4e702a2896/openvino-2026.5.1-23908-cp312-cp312-win_amd64.whl",
        "4820625a8b4e1070738ada559b0007200e6942fd73694102cef897397a1aa969",
    ),
)

abstract class BuildDesktopNative : DefaultTask() {
    @get:Input abstract val platformId: Property<String>
    @get:Input abstract val sherpaVersion: Property<String>
    @get:Input abstract val sherpaPackage: Property<String>
    @get:Input abstract val sherpaSha256: Property<String>
    /** Build the GPU backends (Vulkan/OpenCL/Metal); -Pspraakie.gpu=false builds without. */
    @get:Input abstract val gpu: Property<Boolean>
    /** OpenVINO package (PyPI wheel) for the Intel NPU; unset where there is none (or -Pspraakie.npu=false). */
    @get:Input @get:Optional abstract val openVinoUrl: Property<String>
    @get:Input @get:Optional abstract val openVinoSha256: Property<String>
    @get:InputDirectory abstract val sourceDir: DirectoryProperty
    @get:Internal abstract val workDir: DirectoryProperty
    @get:Internal abstract val cacheDir: DirectoryProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty
    @get:Inject abstract val exec: ExecOperations
    @get:Inject abstract val fs: FileSystemOperations
    @get:Inject abstract val archives: ArchiveOperations

    @TaskAction
    fun run() {
        val sherpaDir = prepareSherpa()
        val openVinoDir = if (openVinoUrl.isPresent) prepareOpenVino() else null
        val build = workDir.get().dir("cmake").asFile.apply { mkdirs() }
        val windows = platformId.get().startsWith("windows")
        val configure = mutableListOf(
            "cmake", "-S", sourceDir.get().asFile.absolutePath, "-B", build.absolutePath,
            "-DCMAKE_BUILD_TYPE=Release", "-DSPRAAKIE_SHERPA_LIB_DIR=${sherpaDir.absolutePath}",
            "-DSPRAAKIE_GPU=${if (gpu.get()) "ON" else "OFF"}",
        )
        if (openVinoDir != null) configure += "-DOpenVINO_DIR=${File(openVinoDir, "cmake").absolutePath}"
        if (!windows) configure += listOf("-G", "Ninja")
        if (windows) configure += listOf("-A", if (platformId.get().endsWith("arm64")) "ARM64" else "x64")
        // llama.cpp needs Clang for Windows on ARM (MSVC lacks the ARM intrinsics it uses).
        if (platformId.get() == "windows-arm64") configure += listOf("-T", "ClangCL")
        exec.exec { commandLine(configure) }
        exec.exec { commandLine("cmake", "--build", build.absolutePath, "--config", "Release", "--parallel") }

        val out = outputDir.get().asFile
        fs.delete { delete(out) }
        out.mkdirs()
        // OpenCL.dll / libOpenCL.so: the OpenCL loader (Snapdragon GPU on Windows ARM64; ggml-openvino).
        val libPattern = Regex("""^(lib)?(spraakie|spraakie-diarize|spraakie-openvino|llama|ggml.*)\.(so|dylib|dll)$|^OpenCL\.dll$|^libOpenCL\.so$""")
        build.walkTopDown().filter { it.isFile && !Files.isSymbolicLink(it.toPath()) && libPattern.matches(it.name) }.forEach { it.copyTo(File(out, it.name), true) }
        // Of OpenVINO only what the Intel NPU needs: the core, its C API (to find the NPU), the NPU
        // plugin, TBB and the ONNX reader (whisper's encoder). Not the CPU and GPU plugins (ggml has
        // its own), nor the other model importers.
        if (openVinoDir != null && File(out, System.mapLibraryName("ggml-openvino")).exists()) {
            val openVinoLibs = Regex("""^(lib)?(openvino|openvino_c|openvino_intel_npu_plugin|openvino_onnx_frontend|tbb(12)?)(\.so(\.\d+)?|\.dll)$""")
            File(openVinoDir, "libs").listFiles().orEmpty().filter { openVinoLibs.matches(it.name) }.forEach { it.copyTo(File(out, it.name), true) }
        }
        val sherpaLibs = Regex("""^(lib)?(sherpa-onnx-c-api|onnxruntime|onnxruntime_providers_shared)\.(so|dylib|dll)$""")
        sherpaDir.listFiles().orEmpty().filter { sherpaLibs.matches(it.name) }.forEach { it.copyTo(File(out, it.name), true) }
        logger.lifecycle("Native libraries for ${platformId.get()}: ${out.list()?.sorted()}")
    }

    /** Downloads (once, cached and SHA-256 checked) and unpacks the OpenVINO package; returns its openvino dir. */
    private fun prepareOpenVino(): File {
        val url = openVinoUrl.get()
        val archive = cacheDir.get().file(url.substringAfterLast('/')).asFile
        if (!archive.exists() || sha256(archive) != openVinoSha256.get()) {
            archive.parentFile.mkdirs()
            logger.lifecycle("Downloading $url")
            val part = File(archive.path + ".part")
            URI(url).toURL().openStream().use { input -> part.outputStream().use { input.copyTo(it) } }
            check(sha256(part) == openVinoSha256.get()) { "OpenVINO checksum mismatch for ${archive.name}" }
            part.renameTo(archive)
        }
        val dest = workDir.get().dir("openvino").asFile
        fs.delete { delete(dest) }
        fs.copy {
            from(archives.zipTree(archive))
            include("openvino/libs/**", "openvino/include/**", "openvino/cmake/**", "openvino/lib/**")
            into(dest)
        }
        return File(dest, "openvino")
    }

    private fun sha256(f: File): String = MessageDigest.getInstance("SHA-256").let { md ->
        f.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }
        md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Downloads (once, cached and SHA-256 checked) and unpacks the sherpa-onnx package; returns its lib dir. */
    private fun prepareSherpa(): File {
        val name = "sherpa-onnx-v${sherpaVersion.get()}-${sherpaPackage.get()}"
        val archive = cacheDir.get().file("$name.tar.bz2").asFile
        fun sha(f: File) = MessageDigest.getInstance("SHA-256").let { md ->
            f.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }
            md.digest().joinToString("") { "%02x".format(it) }
        }
        if (!archive.exists() || sha(archive) != sherpaSha256.get()) {
            archive.parentFile.mkdirs()
            val url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v${sherpaVersion.get()}/$name.tar.bz2"
            logger.lifecycle("Downloading $url")
            val part = File(archive.path + ".part")
            URI(url).toURL().openStream().use { input -> part.outputStream().use { input.copyTo(it) } }
            check(sha(part) == sherpaSha256.get()) { "sherpa-onnx checksum mismatch for $name" }
            part.renameTo(archive)
        }
        val dest = workDir.get().dir("sherpa").asFile
        fs.delete { delete(dest) }
        fs.copy {
            from(archives.tarTree(archives.bzip2(archive)))
            include("*/lib/**")
            eachFile { path = path.substringAfter("/lib/") }
            includeEmptyDirs = false
            into(dest)
        }
        return dest
    }
}

val hostPlatformId = "$hostOs-$hostArch"
val resourcesRoot = layout.buildDirectory.dir("compose-resources")
val buildNative = tasks.register<BuildDesktopNative>("buildNative") {
    group = "build"
    description = "Builds whisper.cpp, llama.cpp and the JNI bridge for this computer."
    val pkg = sherpaPackages[hostPlatformId] ?: error("No sherpa-onnx package for $hostPlatformId")
    platformId.set(hostPlatformId)
    sherpaVersion.set(sherpaVersionValue)
    sherpaPackage.set(pkg.name)
    sherpaSha256.set(pkg.sha256)
    gpu.set(providers.gradleProperty("spraakie.gpu").map { it.toBoolean() }.orElse(true))
    val npu = providers.gradleProperty("spraakie.npu").map { it.toBoolean() }.getOrElse(true)
    openVinoWheels[hostPlatformId]?.takeIf { npu }?.let {
        openVinoUrl.set(it.url)
        openVinoSha256.set(it.sha256)
    }
    sourceDir.set(rootProject.layout.projectDirectory.dir("native"))
    // SPRAAKIE_NATIVE_DIR: a short build folder for Windows, where the deep folders of the Vulkan
    // shader generator would otherwise pass the 260-character path limit of MSBuild.
    workDir.fileProvider(
        providers.environmentVariable("SPRAAKIE_NATIVE_DIR").map { File(it, hostPlatformId) }
            .orElse(layout.buildDirectory.dir("native/$hostPlatformId").map { it.asFile })
    )
    cacheDir.set(File(gradle.gradleUserHomeDir, "caches/spraakie"))
    // Compose packs <root>/<os>-<arch>/ into the app; at runtime it is compose.application.resources.dir.
    outputDir.set(resourcesRoot.map { it.dir(hostPlatformId) })
}

val versionName = providers.gradleProperty("spraakie.versionName").get()
val appDescription = "Spraak naar tekst en samenvattingen, volledig op je computer."
val appCopyright = "© 2026 Spraakie"

compose.desktop {
    application {
        mainClass = "nl.spraakie.desktop.MainKt"
        jvmArgs += listOf("-Xss4m")
        System.getProperty("spraakie.window")?.let { jvmArgs += "-Dspraakie.window=$it" }

        nativeDistributions {
            appResourcesRootDir.set(resourcesRoot)
            // Installers: MSI/EXE for Windows (MSIX for the Microsoft Store is made from the app image
            // in CI), DEB for Linux, DMG/PKG for macOS. The RPM is made by our own packageRpm task below.
            targetFormats(TargetFormat.Msi, TargetFormat.Exe, TargetFormat.Deb, TargetFormat.Dmg, TargetFormat.Pkg)
            packageName = "Spraakie"
            // Installers need a numeric x.y.z version.
            packageVersion = versionName
            description = appDescription
            vendor = "Spraakie"
            copyright = appCopyright
            licenseFile.set(rootProject.file("desktopApp/LICENSE-THIRD-PARTY.txt"))
            modules("java.desktop", "java.naming", "jdk.unsupported", "java.net.http")

            windows {
                menuGroup = "Spraakie"
                shortcut = true
                dirChooser = true
                perUserInstall = true
                // Fixed upgrade code so new versions replace old ones.
                upgradeUuid = "6f2b1c0e-8f4a-4d2e-9a43-5b7e0c3d9a11"
                iconFile.set(project.file("icons/spraakie.ico"))
            }
            macOS {
                bundleID = "nl.spraakie"
                iconFile.set(project.file("icons/spraakie.icns"))
                infoPlist {
                    extraKeysRawXml = """
                        <key>NSMicrophoneUsageDescription</key>
                        <string>Spraakie neemt op met de microfoon en zet je stem op deze Mac om in tekst. Er gaat niets naar internet.</string>
                    """.trimIndent()
                }
            }
            linux {
                packageName = "spraakie"
                debMaintainer = "Igor.burger@gmail.com"
                appCategory = "Office"
                menuGroup = "Office"
                iconFile.set(project.file("icons/spraakie.png"))
            }
        }
    }
}

// RPM: jpackage from the app image with our own spec (linux/spraakie.spec). jpackage's standard
// spec removes the menu entry when the *old* package is removed during an upgrade, so after
// "dnf install" of a new version Spraakie vanished from the menu. Compose cannot pass a resource
// directory to jpackage, hence this task instead of Compose's RPM format.
val packageRpm = tasks.register<Exec>("packageRpm") {
    group = "compose desktop"
    description = "Builds the Linux RPM (jpackage with a spec that keeps the menu entry on upgrades)."
    onlyIf { hostOs == "linux" }
    dependsOn("createDistributable")
    val appImage = layout.buildDirectory.dir("compose/binaries/main/app/Spraakie")
    val dest = layout.buildDirectory.dir("compose/binaries/main/rpm")
    val specDir = project.file("linux")
    inputs.dir(appImage)
    inputs.dir(specDir)
    inputs.property("version", versionName)
    outputs.dir(dest)
    executable = File(System.getProperty("java.home"), "bin/jpackage").path
    args(
        "--type", "rpm",
        "--app-image", appImage.get().asFile.path,
        "--dest", dest.get().asFile.path,
        "--resource-dir", specDir.path,
        "--name", "Spraakie",
        "--app-version", versionName,
        "--vendor", "Spraakie",
        "--description", appDescription,
        "--copyright", appCopyright,
        "--license-file", rootProject.file("desktopApp/LICENSE-THIRD-PARTY.txt").path,
        "--icon", project.file("icons/spraakie.png").path,
        "--linux-package-name", "spraakie",
        "--linux-app-category", "Office",
        "--linux-menu-group", "Office",
        "--verbose",
    )
    doFirst { dest.get().asFile.let { it.deleteRecursively(); it.mkdirs() } }
    doLast {
        // Make sure jpackage really used our spec (its placeholders could change in a newer JDK).
        val rpm = dest.get().asFile.listFiles { f -> f.name.endsWith(".rpm") }?.singleOrNull()
            ?: throw GradleException("packageRpm: no .rpm in ${dest.get().asFile}")
        val scripts = ProcessBuilder("rpm", "-qp", "--scripts", rpm.path).redirectErrorStream(true).start()
            .let { p -> p.inputStream.bufferedReader().readText().also { p.waitFor() } }
        if ("posttrans" !in scripts || "xdg-desktop-menu install" !in scripts.substringAfter("posttrans")) {
            throw GradleException("packageRpm: ${rpm.name} lacks the %posttrans menu fix:\n$scripts")
        }
        if (scripts.contains("[A-Z]{2,}_[A-Z_]{2,}".toRegex())) {
            throw GradleException("packageRpm: unreplaced placeholder in ${rpm.name}:\n$scripts")
        }
    }
}
tasks.matching { it.name == "packageDistributionForCurrentOS" }.configureEach {
    if (hostOs == "linux") dependsOn(packageRpm)
}

// Running or packaging the app needs the native libraries first.
tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(buildNative) }

// The smoke test loads the real native libraries built for this computer.
tasks.matching { it.name == "jvmTest" }.configureEach {
    dependsOn(buildNative)
    (this as Test).systemProperty("spraakie.nativeDir", resourcesRoot.get().dir(hostPlatformId).asFile.absolutePath)
    // whisper.cpp's sample recordings (jfk.wav), used by the Neural Engine test.
    (this as Test).systemProperty(
        "spraakie.whisperSamples",
        buildNative.get().workDir.get().dir("cmake/_deps/whisper_cpp-src/samples").asFile.absolutePath,
    )
    // The native runtime is set up once per process (GPU on or off): one JVM per test class.
    forkEvery = 1
    (this as Test).testLogging { showStandardStreams = true }
}
