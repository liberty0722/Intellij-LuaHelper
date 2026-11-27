package com.lordclaude.luahelper.lsp

import com.intellij.ide.plugins.PluginManagerCore
import com.intellij.openapi.extensions.PluginId
import com.intellij.openapi.util.SystemInfoRt
import java.io.File

object LuaHelperAdaptor {
    private val pluginPath: String?
        get() {
            val plugin = PluginManagerCore.getPlugin(PluginId.getId("com.lordclaude.intellij-luahelper"))
            return plugin?.pluginPath?.toFile()?.path
        }

    private val exe: String
        get() = when {
            SystemInfoRt.isWindows -> "win32/lualsp.exe"
            SystemInfoRt.isMac -> if (System.getProperty("os.arch") == "aarch64" || System.getProperty("os.arch") == "arm64")
                "darwin-arm64/armmaclualsp" else "darwin-x64/maclualsp"
            else -> "linux/linuxlualsp"
        }

    val serverPath: String
        get() = "$pluginPath/server/$exe"

    val canExecute: Boolean
        get() {
            val file = File(serverPath)
            return file.exists() && file.canExecute()
        }

    fun addExecutePermission() {
        val file = File(serverPath)
        if (file.exists() && !file.canExecute()) {
            Runtime.getRuntime().exec(arrayOf("chmod", "u+x", file.absolutePath)).waitFor()
        }
    }
}
