package com.lordclaude.luahelper.editor.statusbar

import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.StatusBarWidget
import com.intellij.openapi.wm.StatusBarWidget.WidgetPresentation
import com.intellij.openapi.wm.StatusBarWidgetFactory

class LuaHelperStatusBarWidgetFactory : StatusBarWidgetFactory {
    override fun getId(): String = ID
    override fun getDisplayName(): String = "LuaHelper"
    override fun createWidget(project: Project): StatusBarWidget = LuaHelperBar()
    override fun isEnabledByDefault(): Boolean = true
    override fun isAvailable(project: Project): Boolean = true

    class LuaHelperBar : StatusBarWidget, StatusBarWidget.TextPresentation {
        var toolTip = "LuaHelper LSP"
        var message = "Lua"

        override fun ID(): String = ID
        override fun getPresentation(): WidgetPresentation = this
        override fun getAlignment(): Float = 0.0f
        override fun getText(): String = message
        override fun getTooltipText(): String = toolTip
    }

    companion object {
        private const val ID: String = "LuaHelperStatus"
    }
}
