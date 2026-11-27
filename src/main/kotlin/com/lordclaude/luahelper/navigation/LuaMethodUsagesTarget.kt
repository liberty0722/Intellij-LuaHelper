package com.lordclaude.luahelper.navigation

import com.intellij.codeInsight.navigation.actions.GotoDeclarationAction
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.psi.SmartPointerManager
import com.intellij.psi.impl.FakePsiElement

/**
 * LSP4IJ otherwise treats declaration names as Go to Definition requests before IntelliJ can
 * dispatch Show Usages. This bridge invokes the native action on the real declaration only
 * when clicked; hover performs no UI action. The UI and usage handler are the native ones.
 */
internal class LuaMethodUsagesTarget(source: PsiElement, private val editor: Editor) : FakePsiElement() {
    private val origin = SmartPointerManager.createPointer(source)
    private val targetProject = source.project
    private val methodName = source.text

    override fun getParent(): PsiElement? = origin.element?.parent
    override fun getContainingFile(): PsiFile? = null
    override fun getProject(): Project = targetProject
    override fun getManager(): PsiManager = PsiManager.getInstance(targetProject)
    override fun getName(): String = "Show usages of " + methodName
    override fun isValid(): Boolean = !targetProject.isDisposed && origin.element != null
    override fun canNavigate(): Boolean = isValid && !editor.isDisposed
    override fun canNavigateToSource(): Boolean = canNavigate()
    override fun navigate(requestFocus: Boolean) {
        if (!canNavigate()) return
        val source = origin.element ?: return
        val method = LuaOverrideLineMarkerProvider.methodElement(source) ?: return
        GotoDeclarationAction.startFindUsages(editor, targetProject, method)
    }
}
