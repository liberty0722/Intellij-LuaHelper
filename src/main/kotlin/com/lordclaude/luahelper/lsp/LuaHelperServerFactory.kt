package com.lordclaude.luahelper.lsp

import com.intellij.openapi.project.Project
import com.redhat.devtools.lsp4ij.LanguageServerFactory
import com.redhat.devtools.lsp4ij.server.StreamConnectionProvider
import org.eclipse.lsp4j.services.LanguageServer
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date

class LuaHelperServerFactory : LanguageServerFactory {
    override fun createConnectionProvider(project: Project): StreamConnectionProvider {
        // Write a marker file to confirm this method is called
        try {
            val marker = File(System.getProperty("user.home"), "luahelper_lsp_marker.txt")
            val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(Date())
            marker.appendText("[$timestamp] createConnectionProvider called, project=${project.basePath}\n")
        } catch (_: Exception) { }

        return LuaHelperServer(project)
    }

    override fun getServerInterface(): Class<out LanguageServer?> {
        return LuaHelperCustomApi::class.java
    }
}
