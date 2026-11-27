package com.lordclaude.luahelper.actions

import com.intellij.ide.actions.CreateFileFromTemplateAction
import com.intellij.ide.actions.CreateFileFromTemplateDialog
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiDirectory
import com.lordclaude.luahelper.lang.LuaIcons

class CreateLuaFileAction : CreateFileFromTemplateAction("Lua File", "Create a new Lua file", LuaIcons.FILE), DumbAware {

    override fun buildDialog(project: Project, directory: PsiDirectory, builder: CreateFileFromTemplateDialog.Builder) {
        builder.setTitle("New Lua Class/File")
            .addKind("Empty File", LuaIcons.FILE, "LuaEmpty.lua")
            .addKind("Class", LuaIcons.FILE, "LuaClass.lua")
            .addKind("Module", LuaIcons.FILE, "LuaModule.lua")
    }

    override fun getActionName(directory: PsiDirectory, newName: String, templateName: String): String {
        return "Create Lua File: $newName"
    }
}
