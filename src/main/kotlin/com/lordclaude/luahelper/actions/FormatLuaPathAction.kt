package com.lordclaude.luahelper.actions

import com.intellij.ide.projectView.ProjectView
import com.intellij.ide.util.treeView.AbstractTreeNode
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiDirectory
import com.intellij.psi.PsiFile
import com.intellij.ui.tree.project.ProjectFileNode
import com.lordclaude.luahelper.lang.LuaIcons
import java.awt.datatransfer.StringSelection

/**
 * Formats the relative path of a Lua file as a dot-separated module path
 * (e.g. "R6Game/Content/Script/ui/main.lua" → "ui.main") and copies it to clipboard.
 *
 * Handles UE UnLua project layout: strips basePath, then removes common
 * prefix directories like "Content/Script", "Content/Scripts", "Content" etc.
 *
 * Migrated from VSCode lua-game-helper "formatPath" command.
 */
class FormatLuaPathAction : AnAction("Copy as Lua Require Path", "Format file path as Lua module path and copy to clipboard", LuaIcons.FILE), DumbAware {

    companion object {
        /** Common UE UnLua script root prefixes to strip (order matters: longest first) */
        private val STRIP_PREFIXES = listOf(
            "Content/Script/",
            "Content/Scripts/",
            "Content\\Script\\",
            "Content\\Scripts\\",
            "Content/",
            "Content\\",
        )
    }

    /**
     * Try to get the selected file from multiple sources.
     * In ProjectViewPopup, e.getData(VIRTUAL_FILE) may return null,
     * so we also check ProjectView's selectionPaths (same workaround as Tortoise-Integration).
     */
    private fun getSelectedFile(e: AnActionEvent): VirtualFile? {
        // 1. Try standard DataContext first
        e.getData(CommonDataKeys.VIRTUAL_FILE)?.let { return it }

        // 2. Try VIRTUAL_FILE_ARRAY
        e.getData(CommonDataKeys.VIRTUAL_FILE_ARRAY)?.firstOrNull()?.let { return it }

        // 3. Fallback: read from ProjectView selection (workaround for ProjectViewPopup bug)
        val project = e.project ?: return null
        try {
            val projectView = ProjectView.getInstance(project) ?: return null
            val pane = projectView.currentProjectViewPane ?: return null
            val paths = pane.selectionPaths ?: return null
            for (treePath in paths) {
                val node = treePath.lastPathComponent
                if (node is AbstractTreeNode<*>) {
                    val vf = when (val value = node.value) {
                        is PsiFile -> value.virtualFile
                        is PsiDirectory -> value.virtualFile
                        is VirtualFile -> value
                        is ProjectFileNode -> value.virtualFile
                        else -> null
                    }
                    if (vf != null) return vf
                }
            }
        } catch (_: Exception) {
            // ProjectView may not be available in all contexts
        }
        return null
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val virtualFile = getSelectedFile(e) ?: return
        val basePath = project.basePath ?: return

        val filePath = virtualFile.path
        var relativePath = if (filePath.startsWith(basePath)) {
            filePath.removePrefix(basePath).trimStart('/', '\\')
        } else {
            virtualFile.name
        }

        // Strip UE UnLua common prefix directories
        for (prefix in STRIP_PREFIXES) {
            if (relativePath.startsWith(prefix, ignoreCase = true)) {
                relativePath = relativePath.removeRange(0, prefix.length)
                break
            }
        }

        var formattedPath = relativePath.replace('\\', '.').replace('/', '.')
        if (formattedPath.endsWith(".lua")) {
            formattedPath = formattedPath.dropLast(4)
        }

        CopyPasteManager.getInstance().setContents(StringSelection(formattedPath))

        com.intellij.openapi.ui.Messages.showInfoMessage(
            project,
            "Copied: $formattedPath",
            "Lua Module Path"
        )
    }

    override fun update(e: AnActionEvent) {
        val project = e.project
        if (project == null) {
            e.presentation.isEnabledAndVisible = false
            return
        }

        val file = getSelectedFile(e)
        e.presentation.isEnabledAndVisible = file != null && file.name.endsWith(".lua")
    }
}
