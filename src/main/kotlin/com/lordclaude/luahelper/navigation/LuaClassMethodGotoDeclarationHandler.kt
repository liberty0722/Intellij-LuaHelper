package com.lordclaude.luahelper.navigation

import com.intellij.codeInsight.navigation.actions.GotoDeclarationHandler
import com.intellij.openapi.editor.Editor
import com.intellij.psi.PsiElement
import com.lordclaude.luahelper.lang.LuaLanguage
import com.lordclaude.luahelper.psi.LuaIndexExpr
import com.lordclaude.luahelper.psi.LuaTypes

/** Ctrl+Click on a declaration opens native Show Usages; base calls still resolve normally. */
class LuaClassMethodGotoDeclarationHandler : GotoDeclarationHandler {
    override fun getGotoDeclarationTargets(
        sourceElement: PsiElement?,
        offset: Int,
        editor: Editor?
    ): Array<PsiElement>? {
        if (sourceElement == null) return null
        val file = sourceElement.containingFile ?: return null
        if (file.language != LuaLanguage.INSTANCE) return null
        if (sourceElement.node?.elementType != LuaTypes.ID) return null

        val parent = sourceElement.parent ?: return null

        // Bridge declaration clicks to native Show Usages ahead of LSP4IJ's definition handler.
        if (editor != null && LuaOverrideLineMarkerProvider.extractMethodDeclaration(sourceElement) != null) {
            return arrayOf(LuaMethodUsagesTarget(sourceElement, editor))
        }

        // Case 2: Ctrl+Click on `OnOpen` in `base.OnOpen(self)` / `super.OnOpen(self)`
        if (parent is LuaIndexExpr && parent.id == sourceElement) {
            val fullText = parent.text
            val sepIdx = maxOf(fullText.lastIndexOf(':'), fullText.lastIndexOf('.'))
            if (sepIdx > 0) {
                val rawReceiver = fullText.substring(0, sepIdx).trim()
                if (BASE_RECEIVERS.contains(rawReceiver)) {
                    val project = sourceElement.project
                    val index = project.getService(LuaOverrideIndex::class.java)
                    file.virtualFile?.let { index.ensureFileIndexed(it, file.text) }
                    val locations = index.findMethodOrSuperDefinitions(
                        rawReceiver,
                        sourceElement.text,
                        file.virtualFile?.path
                    )
                    if (locations.isNotEmpty()) {
                        val targets = LuaOverrideLineMarkerProvider.resolveTargets(project, locations)
                        if (targets.isNotEmpty()) {
                            return targets.toTypedArray()
                        }
                    }
                }
            }
        }

        return null
    }

    companion object {
        private val BASE_RECEIVERS = setOf("base", "super", "Super", "Base", "_base", "_super")
    }
}
