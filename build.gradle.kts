plugins {
    id("java")
    id("org.jetbrains.kotlin.jvm") version "2.1.20"
    id("org.jetbrains.intellij.platform") version "2.6.0"
}

group = "com.lordclaude"
version = "0.2.7"

repositories {
    mavenCentral()
    google()
    gradlePluginPortal()

    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        intellijIdeaCommunity("2025.1")
        plugins("com.redhat.devtools.lsp4ij:0.18.0")
        testFramework(org.jetbrains.intellij.platform.gradle.TestFrameworkType.Platform)
    }
    testImplementation("junit:junit:4.13.2")
}

sourceSets {
    main {
        java.srcDirs("gen")
    }
}

intellijPlatform {
    buildSearchableOptions = false
    projectName = "intellij-luahelper"

    pluginConfiguration {
        name = "LuaHelper"
    }
}

// ========== Go LSP Server Build Configuration ==========

val lspSourceDir = file("luahelper-lsp")
val lspOutputDir = file("build/lsp-binaries")

// Cross-compile targets: GOOS/GOARCH -> output filename
data class GoBuildTarget(val goos: String, val goarch: String, val outputName: String, val outputDir: String)

val goBuildTargets = listOf(
    GoBuildTarget("windows", "amd64", "lualsp.exe", "win32"),
    GoBuildTarget("linux", "amd64", "linuxlualsp", "linux"),
    GoBuildTarget("darwin", "amd64", "maclualsp", "darwin-x64"),
    GoBuildTarget("darwin", "arm64", "armmaclualsp", "darwin-arm64"),
)

// Detect if Go is available
val goExecutable: String? = try {
    val process = ProcessBuilder("go", "version").redirectErrorStream(true).start()
    val result = process.inputStream.bufferedReader().readText()
    process.waitFor()
    if (process.exitValue() == 0) "go" else null
} catch (e: Exception) { null }

// Register a build task for each Go target
val goBuildTasks = goBuildTargets.map { target ->
    tasks.register<Exec>("buildLsp_${target.goos}_${target.goarch}") {
        group = "build"
        description = "Cross-compile LuaHelper LSP server for ${target.goos}/${target.goarch}"
        enabled = goExecutable != null

        val outputFile = file("${lspOutputDir}/${target.outputDir}/${target.outputName}")
        inputs.dir(lspSourceDir)
        outputs.file(outputFile)

        workingDir = lspSourceDir
        commandLine("go", "build", "-o", outputFile.absolutePath, "-ldflags", "-s -w", ".")
        environment("GOOS", target.goos)
        environment("GOARCH", target.goarch)
        environment("CGO_ENABLED", "0")

        doFirst {
            outputFile.parentFile.mkdirs()
        }
    }
}

// Umbrella task to build all platforms
val buildAllLsp = tasks.register("buildAllLsp") {
    group = "build"
    description = "Build LuaHelper LSP server for all platforms (requires Go)"
    dependsOn(goBuildTasks)
    doFirst {
        if (goExecutable == null) {
            logger.warn("WARNING: Go is not installed. LSP server binaries will NOT be built.")
            logger.warn("Install Go from https://go.dev/dl/ and ensure 'go' is in PATH.")
        }
    }
}

// Build only current platform (fast dev builds)
val buildCurrentPlatformLsp = tasks.register("buildCurrentPlatformLsp") {
    group = "build"
    description = "Build LuaHelper LSP server for the current platform only (requires Go)"

    if (goExecutable != null) {
        val osName = System.getProperty("os.name").lowercase()
        val osArch = System.getProperty("os.arch").lowercase()

        val target = when {
            osName.contains("win") -> goBuildTargets.first { it.goos == "windows" }
            osName.contains("mac") && (osArch.contains("aarch64") || osArch.contains("arm64")) ->
                goBuildTargets.first { it.goos == "darwin" && it.goarch == "arm64" }
            osName.contains("mac") -> goBuildTargets.first { it.goos == "darwin" && it.goarch == "amd64" }
            else -> goBuildTargets.first { it.goos == "linux" }
        }
        dependsOn("buildLsp_${target.goos}_${target.goarch}")
    }

    doFirst {
        if (goExecutable == null) {
            logger.warn("WARNING: Go is not installed. Skipping LSP server build.")
            logger.warn("Install Go from https://go.dev/dl/ and ensure 'go' is in PATH.")
        }
    }
}

// ========== LuaPanda Debug Adapter Build (Node.js/TypeScript) ==========

val debugAdapterDir = file("luapanda-debugger")
val npmCmd = if (System.getProperty("os.name").lowercase().contains("win")) "npm.cmd" else "npm"

// Detect if Node.js/npm is available
val npmAvailable: Boolean = try {
    val process = ProcessBuilder(npmCmd, "--version").redirectErrorStream(true).start()
    process.inputStream.bufferedReader().readText()
    process.waitFor()
    process.exitValue() == 0
} catch (e: Exception) { false }

val npmInstallDebugAdapter = tasks.register<Exec>("npmInstallDebugAdapter") {
    group = "build"
    description = "Install LuaPanda debug adapter npm dependencies"
    enabled = npmAvailable
    workingDir = debugAdapterDir
    commandLine(npmCmd, "install", "--no-audit", "--no-fund")
    inputs.file("$debugAdapterDir/package.json")
    outputs.dir("$debugAdapterDir/node_modules")
}

val buildDebugAdapter = tasks.register<Exec>("buildDebugAdapter") {
    group = "build"
    description = "Compile LuaPanda debug adapter TypeScript to JavaScript"
    enabled = npmAvailable
    dependsOn(npmInstallDebugAdapter)
    workingDir = debugAdapterDir
    commandLine(npmCmd, "run", "compile")
    inputs.dir("$debugAdapterDir/src")
    outputs.dir("$debugAdapterDir/out")
    doFirst {
        if (!npmAvailable) {
            logger.warn("WARNING: Node.js/npm not installed. Debug adapter will NOT be built.")
        }
    }
}

// ========== Copy binaries into plugin sandbox ==========

val pluginName = "intellij-luahelper"

// Register a separate task to copy extra binaries into sandbox (for runIde)
val copyExtraBinaries = tasks.register<Copy>("copyExtraBinaries") {
    group = "build"
    description = "Copy LSP server, formatter, debugger, and debug adapter into plugin sandbox"

    from(lspOutputDir) { into("$pluginName/server") }
    from("src/main/resources/formatter") { into("$pluginName/formatter") }
    from("src/main/resources/debugger") { into("$pluginName/debugger") }
    from("src/main/resources/server/meta") { into("$pluginName/server/meta") }

    if (file("$debugAdapterDir/out").exists()) {
        from("$debugAdapterDir/out") { into("$pluginName/luapanda-debugger/out") }
        from("$debugAdapterDir/node_modules") { into("$pluginName/luapanda-debugger/node_modules") }
    }

    into(layout.buildDirectory.dir("idea-sandbox/plugins"))
    dependsOn(buildCurrentPlatformLsp)
    if (npmAvailable) dependsOn(buildDebugAdapter)
}

tasks.named("prepareSandbox") {
    finalizedBy(copyExtraBinaries)
}

// Ensure buildPlugin zip includes the extra binaries
tasks.named<Zip>("buildPlugin") {
    dependsOn(copyExtraBinaries)
    from("LICENSE", "THIRD_PARTY_NOTICES.md")

    from(lspOutputDir) { into("server") }
    from("src/main/resources/formatter") { into("formatter") }
    from("src/main/resources/debugger") { into("debugger") }
    from("src/main/resources/server/meta") { into("server/meta") }

    if (file("$debugAdapterDir/out").exists()) {
        from("$debugAdapterDir/out") { into("luapanda-debugger/out") }
        from("$debugAdapterDir/node_modules") { into("luapanda-debugger/node_modules") }
    }
}

// For release builds, use: ./gradlew buildAllLsp buildPlugin

// ========== Standard Java/Kotlin Configuration ==========

tasks {
    withType<JavaCompile> {
        sourceCompatibility = "17"
        targetCompatibility = "17"
        options.encoding = "UTF-8"
    }

    withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile> {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    patchPluginXml {
        sinceBuild.set("251")
    }
}
