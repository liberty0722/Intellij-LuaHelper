package com.lordclaude.luahelper.lang

import com.intellij.openapi.util.IconLoader
import javax.swing.Icon

object LuaIcons {
    private fun getIcon(path: String): Icon = IconLoader.getIcon(path, LuaIcons::class.java)

    @JvmField
    val FILE = getIcon("/icons/lua.png")
}
