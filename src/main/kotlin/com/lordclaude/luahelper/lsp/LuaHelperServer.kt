package com.lordclaude.luahelper.lsp

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.lordclaude.luahelper.settings.LuaHelperSettings
import com.redhat.devtools.lsp4ij.server.OSProcessStreamConnectionProvider
import java.io.File

class LuaHelperServer(val project: Project) : OSProcessStreamConnectionProvider() {

    init {
        // Write marker file to bypass IntelliJ Logger issues
        try {
            val marker = java.io.File(System.getProperty("user.home"), "luahelper_lsp_marker.txt")
            val timestamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(java.util.Date())
            marker.appendText("[$timestamp] LuaHelperServer.init called, basePath=${project.basePath}\n")
            marker.appendText("[$timestamp] LSP binary: ${LuaHelperAdaptor.serverPath}, exists=${File(LuaHelperAdaptor.serverPath).exists()}\n")
        } catch (_: Exception) { }

        LOG.warn("[LuaHelper LSP] Initializing server for project: ${project.basePath}")

        if (!LuaHelperAdaptor.canExecute) {
            LOG.warn("[LuaHelper LSP] Adding execute permission to LSP binary")
            LuaHelperAdaptor.addExecutePermission()
        }

        LOG.warn("[LuaHelper LSP] LSP binary path: ${LuaHelperAdaptor.serverPath}")
        LOG.warn("[LuaHelper LSP] LSP binary exists: ${File(LuaHelperAdaptor.serverPath).exists()}")

        // Ensure luahelper.json exists with correct BaseDir before starting LSP
        ensureLuaHelperConfig(project)

        val commandLine = GeneralCommandLine(LuaHelperAdaptor.serverPath, "-mode=1", "-logflag=1")
        super.setCommandLine(commandLine)

        LOG.warn("[LuaHelper LSP] Server command: ${commandLine.commandLineString}")
    }

    companion object {
        private val LOG = Logger.getInstance(LuaHelperServer::class.java)

        /**
         * Ensure luahelper.json config exists in project root with correct BaseDir.
         */
        fun ensureLuaHelperConfig(project: Project) {
            val basePath = project.basePath ?: run {
                LOG.warn("[LuaHelper LSP] project.basePath is null!")
                return
            }

            LOG.warn("[LuaHelper LSP] Project basePath: $basePath")

            val configFile = File(basePath, "luahelper.json")
            val baseDir = resolveBaseDir(basePath)

            LOG.warn("[LuaHelper LSP] Resolved BaseDir: $baseDir")
            LOG.warn("[LuaHelper LSP] Config file path: ${configFile.absolutePath}")
            LOG.warn("[LuaHelper LSP] Config file exists: ${configFile.exists()}")

            // Only write if config doesn't exist or BaseDir changed
            if (configFile.exists()) {
                try {
                    val existing = configFile.readText()
                    if (existing.contains("\"BaseDir\"") && existing.contains(baseDir)) {
                        LOG.warn("[LuaHelper LSP] luahelper.json already has correct BaseDir, skipping write")
                        return
                    }
                    LOG.warn("[LuaHelper LSP] luahelper.json exists but BaseDir differs, updating...")
                } catch (e: Exception) {
                    LOG.warn("[LuaHelper LSP] Error reading existing config: ${e.message}")
                }
            }

            // Write luahelper.json
            val config = """
{
    "BaseDir": "$baseDir",
    "ShowWarnFlag": 0,
    "ReferMatchPathFlag": 0,
    "IgnoreFileNameVarFlag": 1,
    "IgnoreFileOrFloder": [
        ".git",
        ".svn",
        "LuaPanda.lua"
    ]
}
""".trimIndent()

            try {
                configFile.writeText(config)
                LOG.warn("[LuaHelper LSP] Successfully wrote luahelper.json with BaseDir=$baseDir")
            } catch (e: Exception) {
                LOG.error("[LuaHelper LSP] Failed to write luahelper.json: ${e.message}")
            }

            // Verify the actual scan directory
            val scanDir = if (baseDir.startsWith("./")) {
                File(basePath, baseDir.removePrefix("./"))
            } else if (baseDir.contains(":") || baseDir.startsWith("/")) {
                File(baseDir)
            } else {
                File(basePath, baseDir)
            }
            LOG.warn("[LuaHelper LSP] LSP will scan directory: ${scanDir.absolutePath}")
            LOG.warn("[LuaHelper LSP] Scan directory exists: ${scanDir.exists()}")
            if (scanDir.exists()) {
                val luaFileCount = scanDir.walkTopDown()
                    .filter { it.isFile && it.extension == "lua" }
                    .take(5000)
                    .count()
                LOG.warn("[LuaHelper LSP] Lua files found in scan dir: $luaFileCount")
            }
        }

        private fun resolveBaseDir(basePath: String): String {
            // 1. Check user-configured script root
            val settings = LuaHelperSettings.getInstance()
            val rawScriptRoot = settings.luaScriptRoot
            LOG.warn("[LuaHelper LSP] Settings.luaScriptRoot = '$rawScriptRoot'")

            val configuredRoot = rawScriptRoot
                .split(";")
                .map { it.trim().replace("\\", "/").trimEnd('/') }
                .firstOrNull { it.isNotEmpty() }

            if (configuredRoot != null) {
                LOG.warn("[LuaHelper LSP] Using configured root: '$configuredRoot'")
                // If absolute path, try to convert to relative if it's under basePath
                if (configuredRoot.contains(":") || configuredRoot.startsWith("/")) {
                    val normalizedBase = basePath.replace("\\", "/").trimEnd('/')
                    val normalizedRoot = configuredRoot.replace("\\", "/").trimEnd('/')
                    if (normalizedRoot.startsWith(normalizedBase, ignoreCase = true)) {
                        val relativePart = normalizedRoot.removePrefix(normalizedBase).trimStart('/')
                        LOG.warn("[LuaHelper LSP] Converted absolute to relative: './$relativePart'")
                        return "./$relativePart"
                    }
                    // Absolute path not under project — use as-is
                    LOG.warn("[LuaHelper LSP] Configured root is absolute path outside project")
                    return configuredRoot
                }
                // Relative path — check it exists
                val resolved = File(basePath, configuredRoot)
                LOG.warn("[LuaHelper LSP] Resolved relative path: ${resolved.absolutePath}, exists=${resolved.isDirectory}")
                if (resolved.isDirectory) {
                    return "./$configuredRoot"
                }
                LOG.warn("[LuaHelper LSP] Configured root directory does NOT exist: ${resolved.absolutePath}")
            }

            // 2. Auto-detect Unreal Engine project
            val baseDir = File(basePath)
            val uprojectFiles = baseDir.listFiles()?.filter { it.extension == "uproject" }
            val isUnrealProject = uprojectFiles?.isNotEmpty() == true
            LOG.warn("[LuaHelper LSP] UE project detection: isUnreal=$isUnrealProject, .uproject files=${uprojectFiles?.map { it.name }}")

            if (isUnrealProject) {
                val contentScript = File(baseDir, "Content/Script")
                LOG.warn("[LuaHelper LSP] Checking Content/Script: ${contentScript.absolutePath}, exists=${contentScript.isDirectory}")
                if (contentScript.isDirectory) {
                    if (settings.luaScriptRoot.isBlank()) {
                        settings.luaScriptRoot = "Content/Script"
                        LOG.warn("[LuaHelper LSP] Auto-filled Settings.luaScriptRoot = 'Content/Script'")
                    }
                    return "./Content/Script"
                }
            }

            // 3. Default
            LOG.warn("[LuaHelper LSP] Using default BaseDir: ./")
            return "./"
        }
    }
}
