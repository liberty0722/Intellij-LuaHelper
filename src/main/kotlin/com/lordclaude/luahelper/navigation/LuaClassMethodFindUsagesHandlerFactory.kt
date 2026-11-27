/*
 * Copyright (c) 2017 tangzx (love.tangzx@qq.com).
 * Licensed under the Apache License, Version 2.0 (http://www.apache.org/licenses/LICENSE-2.0).
 * Adapted from EmmyLua LuaFindUsagesHandlerFactory / LuaOverridingMethodReference.
 * Modified to use LuaHelper's class index and PSI reference resolution.
 */
package com.lordclaude.luahelper.navigation

import com.intellij.find.findUsages.FindUsagesHandler
import com.intellij.find.findUsages.FindUsagesHandlerFactory
import com.intellij.find.findUsages.FindUsagesOptions
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.psi.*
import com.intellij.psi.search.SearchScope
import com.intellij.usageView.UsageInfo
import com.intellij.util.Processor
import com.lordclaude.luahelper.psi.LuaIndexExpr

class LuaClassMethodFindUsagesHandlerFactory : FindUsagesHandlerFactory() {
    override fun canFindUsages(element: PsiElement): Boolean =
        LuaOverrideLineMarkerProvider.methodElement(element) != null

    override fun createFindUsagesHandler(element: PsiElement, forHighlightUsages: Boolean): FindUsagesHandler? {
        val method = LuaOverrideLineMarkerProvider.methodElement(element) ?: return null
        return MethodHandler(method)
    }

    private class MethodHandler(private val method: PsiElement) : FindUsagesHandler(method) {
        private val ownerProject = method.project
        override fun getPrimaryElements(): Array<PsiElement> {
            val id = LuaOverrideLineMarkerProvider.methodId(method) ?: return arrayOf(method)
            val (owner, name) = LuaOverrideLineMarkerProvider.extractMethodDeclaration(id) ?: return arrayOf(method)
            val file = method.containingFile
            val index = method.project.getService(LuaOverrideIndex::class.java)
            file.virtualFile?.let { index.ensureFileIndexed(it, file.text) }
            val ancestors = index.findRelatedMethods(owner, name, file.virtualFile?.path)
                .filter { it.relation == LuaOverrideIndex.MethodRelation.PARENT }.map { it.location }
            return (listOf(method) + LuaOverrideLineMarkerProvider.resolveTargets(method.project, ancestors)
                .mapNotNull { LuaOverrideLineMarkerProvider.methodElement(it) }).distinct().toTypedArray()
        }

        override fun processElementUsages(
            element: PsiElement, processor: Processor<in UsageInfo>, options: FindUsagesOptions
        ): Boolean {
            // The indexed search below already searches references to every primary element once.
            if (element != method || !options.isUsages) return true
            return collectReferences(options.searchScope) { reference ->
                val usage = ReadAction.compute<UsageInfo?, RuntimeException> {
                    if (!reference.element.isValid) return@compute null
                    object : UsageInfo(reference) {
                        override fun getReference(): PsiReference = reference
                    }
                }
                usage == null || processor.process(usage)
            }
        }

        override fun findReferencesToHighlight(target: PsiElement, searchScope: SearchScope): MutableCollection<PsiReference> {
            val result = ArrayList<PsiReference>()
            // Caret highlighting can run on the EDT; never start a full disk scan there.
            val index = method.project.getService(LuaOverrideIndex::class.java)
            if (!index.isReadyForQuery) {
                index.requestRefresh()
                return result
            }
            collectReferences(searchScope) { result.add(it); true }
            return result
        }

        private fun collectReferences(scope: SearchScope, consumer: (PsiReference) -> Boolean): Boolean {
            val project = ownerProject
            val index = project.getService(LuaOverrideIndex::class.java)
            val query = ReadAction.compute<Query?, RuntimeException> {
                if (!method.isValid) return@compute null
                val id = LuaOverrideLineMarkerProvider.methodId(method) ?: return@compute null
                val (owner, name) = LuaOverrideLineMarkerProvider.extractMethodDeclaration(id) ?: return@compute null
                val file = method.containingFile
                val vf = file.virtualFile ?: return@compute null
                index.ensureFileIndexed(vf, file.text)
                val document = FileDocumentManager.getInstance().getDocument(vf) ?: return@compute null
                Query(owner, name, vf.path, document.getLineNumber(id.textOffset))
            } ?: return true
            var proceed = true
            index.findMethodUsages(query.owner, query.name, query.path, query.line, scope) { location ->
                val reference = ReadAction.compute<PsiReference?, RuntimeException> {
                    if (project.isDisposed) return@compute null
                    val vf = LocalFileSystem.getInstance().findFileByPath(location.filePath) ?: return@compute null
                    val file = PsiManager.getInstance(project).findFile(vf) ?: return@compute null
                    val doc = FileDocumentManager.getInstance().getDocument(vf) ?: return@compute null
                    if (location.line !in 0 until doc.lineCount) return@compute null
                    val offset = doc.getLineStartOffset(location.line) + location.startCol
                    val id = file.findElementAt(offset) ?: return@compute null
                    // Require the real identifier; never turn a string/comment match into a usage.
                    if (id.text != query.name) return@compute null
                    val owner = if (location.isDefinition) LuaOverrideLineMarkerProvider.methodElement(id)
                        else id.parent as? LuaIndexExpr
                    if (owner == null || !com.intellij.psi.search.PsiSearchScopeUtil.isInScope(scope, id)) return@compute null
                    val range = TextRange(id.textRange.startOffset - owner.textRange.startOffset,
                        id.textRange.endOffset - owner.textRange.startOffset)
                    MethodReference(owner, range, method)
                }
                if (reference != null) proceed = consumer(reference)
                proceed
            }
            return proceed
        }
        private data class Query(val owner: String, val name: String, val path: String, val line: Int)
    }

    private class MethodReference(element: PsiElement, range: TextRange, target: PsiElement)
        : PsiReferenceBase<PsiElement>(element, range) {
        private val pointer = SmartPointerManager.createPointer(target)
        override fun resolve(): PsiElement? = pointer.element
        override fun getVariants(): Array<Any> = emptyArray()
    }
}
