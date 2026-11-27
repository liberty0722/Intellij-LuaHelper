package com.lordclaude.luahelper.navigation

import com.intellij.codeInsight.CodeInsightActionHandler
import com.intellij.codeInsight.navigation.PsiTargetNavigator
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import com.lordclaude.luahelper.psi.LuaClassMethodDef

/**
 * Supports IntelliJ's "Go to Super Method" action (Ctrl+U) on overriding Lua class methods.
 */
class LuaGotoSuperHandler : CodeInsightActionHandler {
    override fun invoke(project: Project, editor: Editor, file: PsiFile) {
        val offset = editor.caretModel.offset
        val leaf = file.findElementAt(offset) ?: return
        val methodDef = PsiTreeUtil.getParentOfType(leaf, LuaClassMethodDef::class.java, false) ?: return
        val idLeaf = methodDef.classMethodName.id ?: return
        val (rawClassName, methodName) = LuaOverrideLineMarkerProvider.extractMethodDeclaration(idLeaf) ?: return

        val index = project.getService(LuaOverrideIndex::class.java)
        file.virtualFile?.let { index.ensureFileIndexed(it, file.text) }
        val superLocations = index.findSuperMethods(rawClassName, methodName, file.virtualFile?.path)
        if (superLocations.isEmpty()) return

        val targets = LuaOverrideLineMarkerProvider.resolveTargets(project, superLocations)
        if (targets.isEmpty()) return

        PsiTargetNavigator(targets)
            .navigate(editor, "Super methods of $methodName")
    }

    override fun startInWriteAction(): Boolean = false
}
