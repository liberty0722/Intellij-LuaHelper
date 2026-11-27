package com.lordclaude.luahelper.debugger

import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.RunConfigurationOptions
import com.intellij.execution.process.ProcessHandler
import com.intellij.execution.runners.ExecutionEnvironment
import com.intellij.openapi.fileTypes.FileType
import com.intellij.openapi.util.SystemInfoRt
import com.redhat.devtools.lsp4ij.dap.DebugMode
import com.redhat.devtools.lsp4ij.dap.LaunchConfiguration
import com.redhat.devtools.lsp4ij.dap.client.LaunchUtils
import com.redhat.devtools.lsp4ij.dap.configurations.options.FileOptionConfigurable
import com.redhat.devtools.lsp4ij.dap.configurations.options.WorkingDirectoryConfigurable
import com.redhat.devtools.lsp4ij.dap.definitions.DebugAdapterServerDefinition
import com.redhat.devtools.lsp4ij.dap.descriptors.DebugAdapterDescriptor
import com.redhat.devtools.lsp4ij.dap.descriptors.DebugAdapterDescriptorFactory
import com.redhat.devtools.lsp4ij.dap.descriptors.ServerReadyConfig
import com.lordclaude.luahelper.lang.LuaFileType
import java.nio.file.Path

/**
 * Factory that creates LuaPanda DAP descriptors.
 * Registered in plugin.xml via the debugAdapterServer extension point.
 */
class LuaPandaDapDescriptorFactory : DebugAdapterDescriptorFactory() {

    override fun createDebugAdapterDescriptor(
        options: RunConfigurationOptions,
        environment: ExecutionEnvironment
    ): DebugAdapterDescriptor {
        return LuaPandaDapDescriptor(options, environment, serverDefinition)
    }

    override fun getLaunchConfigurations(): List<LaunchConfiguration> {
        return listOf(
            LaunchConfiguration(
                "luapanda_attach",
                "LuaPanda Attach",
                // language=json
                """
                {
                    "type": "LuaHelper-Debug",
                    "request": "launch",
                    "name": "LuaHelper-Attach",
                    "stopOnEntry": true,
                    "cwd": "${'$'}{workspaceFolder}",
                    "connectionPort": 8818,
                    "logLevel": 1,
                    "autoReconnect": false,
                    "useCHook": true,
                    "pathCaseSensitivity": false,
                    "autoPathMode": true,
                    "program": "",
                    "tag": "normal",
                    "TempFilePath": "${'$'}{workspaceFolder}",
                    "isNeedB64EncodeStr": true,
                    "luaFileExtension": "",
                    "packagePath": [],
                    "luaPath": "",
                    "args": []
                }
                """.trimIndent(),
                DebugMode.LAUNCH
            ),
            LaunchConfiguration(
                "luapanda_debug_file",
                "LuaPanda Debug File",
                // language=json
                """
                {
                    "type": "LuaHelper-Debug",
                    "request": "launch",
                    "name": "LuaHelper-DebugFile",
                    "stopOnEntry": true,
                    "cwd": "${'$'}{workspaceFolder}",
                    "connectionPort": 8818,
                    "logLevel": 1,
                    "useCHook": true,
                    "program": "${'$'}{file}",
                    "tag": "independent_file",
                    "TempFilePath": "${'$'}{workspaceFolder}",
                    "luaFileExtension": "",
                    "luaPath": "",
                    "args": []
                }
                """.trimIndent(),
                DebugMode.LAUNCH
            )
        )
    }
}

/**
 * LuaPanda Debug Adapter Descriptor.
 *
 * Launches the LuaPanda debug adapter (Node.js) and configures DAP parameters.
 * The adapter communicates with LuaPanda.lua running in the user's Lua process
 * via TCP (default port 8818).
 *
 * Architecture:
 *   IntelliJ ↔ [DAP over stdio] ↔ Node.js debugAdapter.js ↔ [TCP:8818] ↔ LuaPanda.lua
 */
class LuaPandaDapDescriptor(
    options: RunConfigurationOptions,
    environment: ExecutionEnvironment,
    serverDefinition: DebugAdapterServerDefinition?
) : DebugAdapterDescriptor(options, environment, serverDefinition) {

    companion object {
        private const val PLUGIN_ID = "com.lordclaude.intellij-luahelper"

        private val debugAdapterPath: Path? by lazy {
            try {
                DebugAdapterDescriptorFactory.getDebugAdapterServerPath(
                    PLUGIN_ID,
                    "luapanda-debugger/out/debug/debugAdapter.js"
                )
            } catch (_: Exception) {
                null
            }
        }
    }

    @Throws(ExecutionException::class)
    override fun startServer(): ProcessHandler {
        val adapterPath = debugAdapterPath
            ?: throw ExecutionException(
                "LuaPanda debug adapter not found. " +
                "Please ensure Node.js is installed and run: ./gradlew buildDebugAdapter"
            )

        val nodeCmd = if (SystemInfoRt.isWindows) "node.exe" else "node"
        val command = "$nodeCmd ${adapterPath.toAbsolutePath()}"
        val commandLine = createStartServerCommandLine(command)
        return startServer(commandLine)
    }

    override fun getDapParameters(): Map<String, Any> {
        val file = if (options is FileOptionConfigurable) {
            (options as FileOptionConfigurable).file ?: ""
        } else ""

        val workspaceFolder = if (options is WorkingDirectoryConfigurable) {
            (options as WorkingDirectoryConfigurable).workingDirectory ?: ""
        } else ""

        val launchJson = """
        {
            "type": "LuaHelper-Debug",
            "request": "launch",
            "name": "LuaHelper-Attach",
            "stopOnEntry": true,
            "cwd": "$workspaceFolder",
            "connectionPort": 8818,
            "logLevel": 1,
            "autoReconnect": false,
            "useCHook": true,
            "pathCaseSensitivity": false,
            "autoPathMode": true,
            "program": "$file",
            "tag": "normal",
            "TempFilePath": "$workspaceFolder",
            "isNeedB64EncodeStr": true,
            "luaFileExtension": "",
            "packagePath": [],
            "luaPath": "",
            "args": []
        }
        """.trimIndent()

        return LaunchUtils.getDapParameters(launchJson, mapOf(
            "file" to file,
            "workspaceFolder" to workspaceFolder
        ))
    }

    override fun getFileType(): FileType {
        return LuaFileType.INSTANCE
    }

    override fun getServerReadyConfig(debugMode: DebugMode): ServerReadyConfig {
        // LuaPanda debug adapter starts immediately, use short timeout
        return ServerReadyConfig(500)
    }
}
