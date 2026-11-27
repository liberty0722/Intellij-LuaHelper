/*
 * Copyright (c) 2017 tangzx (love.tangzx@qq.com).
 * Licensed under the Apache License, Version 2.0 (http://www.apache.org/licenses/LICENSE-2.0).
 * Adapted from EmmyLua LuaLineMarkerProvider / LuaLineMarkerNavigator; modified for LuaHelper.
 */
package com.lordclaude.luahelper.navigation

import com.intellij.codeInsight.daemon.LineMarkerInfo
import com.intellij.codeInsight.daemon.LineMarkerProvider
import com.intellij.openapi.editor.markup.GutterIconRenderer
import com.intellij.icons.AllIcons
import com.intellij.codeInsight.navigation.NavigationGutterIconBuilder
import com.intellij.codeInsight.navigation.PsiTargetNavigator
import com.intellij.platform.backend.presentation.TargetPresentation
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiManager
import com.intellij.psi.util.PsiTreeUtil
import com.lordclaude.luahelper.psi.LuaAssignStat
import com.lordclaude.luahelper.psi.LuaClassMethodDef
import com.lordclaude.luahelper.psi.LuaClassMethodName
import com.lordclaude.luahelper.psi.LuaClosureExpr
import com.lordclaude.luahelper.psi.LuaIndexExpr
import com.lordclaude.luahelper.psi.LuaTypes

/**
 * Shows EmmyLua-style gutter markers on Lua class methods:
 * - Upward arrow (`OverridingMethod`) when a method overrides a parent class method
 * - Downward arrow (`OverridenMethod`) when a method is overridden by subclass methods
 */
class LuaOverrideLineMarkerProvider : LineMarkerProvider, DumbAware {
    override fun getLineMarkerInfo(element: PsiElement): LineMarkerInfo<*>? = null

    override fun collectSlowLineMarkers(
        elements: List<PsiElement>,
        result: MutableCollection<in LineMarkerInfo<*>>
    ) {
        if (elements.isEmpty()) return

        val firstFile = elements.first().containingFile ?: return
        val project = firstFile.project
        val index = project.getService(LuaOverrideIndex::class.java)
        val virtualFile = firstFile.virtualFile
        if (virtualFile != null) {
            index.ensureFileIndexed(virtualFile, firstFile.text)
        }
        val currentFilePath = virtualFile?.path

        for (element in elements) {
            // Only attach markers to leaf ID elements (IntelliJ Platform LineMarkerProvider contract)
            if (element.node?.elementType != LuaTypes.ID) continue

            val methodInfo = extractMethodDeclaration(element) ?: continue
            val (rawClassName, methodName) = methodInfo
            if (!CLASS_NAME.matches(rawClassName)) continue

            val superLocations = index.findSuperMethods(rawClassName, methodName, currentFilePath)
            val subLocations = index.findSubMethods(rawClassName, methodName, currentFilePath)
            if (superLocations.isNotEmpty()) {
                val targets = resolveTargets(project, superLocations)
                if (targets.isNotEmpty()) {
                    result.add(NavigationGutterIconBuilder.create(AllIcons.Gutter.OverridingMethod)
                        .setTargets(targets)
                        .setTooltipText("Overrides function in " + superLocations.map { it.className }.distinct().joinToString(", "))
                        .createLineMarkerInfo(element))
                }
            }
            // EmmyLua keeps this marker separate, including when the method also overrides a parent.
            if (subLocations.isNotEmpty()) {
                result.add(LineMarkerInfo(
                    element, element.textRange, AllIcons.Gutter.OverridenMethod,
                    { "Choose Overriding Method of " + methodName },
                    { event, _ ->
                        createOverridingNavigator(project, rawClassName, methodName, currentFilePath)
                            .navigate(event, "Choose Overriding Method of " + methodName, project)
                    },
                    GutterIconRenderer.Alignment.CENTER,
                    { "Choose Overriding Method" }
                ))
            }
        }
    }

    companion object {
        private val CLASS_NAME = Regex("""[A-Za-z_][A-Za-z0-9_.]*""")

        /**
         * If [idLeaf] is the method-name identifier of a class method declaration:
         * - `function ClassName:MethodName(...)`
         * - `function ClassName.MethodName(...)`
         * - `ClassName.MethodName = function(...)`
         * returns `(rawClassName, methodName)`.
         */
        internal fun extractMethodDeclaration(idLeaf: PsiElement): Pair<String, String>? {
            val parent = idLeaf.parent ?: return null

            // Case 1: function ClassName:MethodName(...) or function ClassName.MethodName(...)
            if (parent is LuaClassMethodName && parent.id == idLeaf && parent.parent is LuaClassMethodDef) {
                val fullText = parent.text
                val sepIndex = maxOf(fullText.lastIndexOf(':'), fullText.lastIndexOf('.'))
                if (sepIndex <= 0) return null
                val rawClassName = fullText.substring(0, sepIndex).trim()
                val methodName = idLeaf.text
                return rawClassName to methodName
            }

            // Case 2: ClassName.MethodName = function(...)
            if (parent is LuaIndexExpr && parent.id == idLeaf) {
                val assign = PsiTreeUtil.getParentOfType(parent, LuaAssignStat::class.java) ?: return null
                val valueExpr = assign.valueExprList?.exprList?.firstOrNull() ?: return null
                if (valueExpr !is LuaClosureExpr) return null
                val varExpr = assign.varExprList?.exprList?.firstOrNull() ?: return null
                if (varExpr != parent) return null

                val fullText = parent.text
                val sepIndex = fullText.lastIndexOf('.')
                if (sepIndex <= 0) return null
                val rawClassName = fullText.substring(0, sepIndex).trim()
                val methodName = idLeaf.text
                return rawClassName to methodName
            }

            return null
        }

        internal fun methodElement(element: PsiElement): PsiElement? {
            if (element is LuaClassMethodDef) return element
            if (element is LuaIndexExpr && element.id?.let { extractMethodDeclaration(it) } != null) return element
            val id = if (element is LuaClassMethodName) element.id else element
            if (id == null || extractMethodDeclaration(id) == null) return null
            return if (id.parent is LuaClassMethodName) id.parent.parent else id.parent
        }

        internal fun methodId(element: PsiElement): PsiElement? = when (val method = methodElement(element)) {
            is LuaClassMethodDef -> method.classMethodName.id
            is LuaIndexExpr -> method.id
            else -> null
        }

        internal fun createOverridingNavigator(
            project: Project, owner: String, name: String, filePath: String?
        ): PsiTargetNavigator<PsiElement> = PsiTargetNavigator<PsiElement> {
            val index = project.getService(LuaOverrideIndex::class.java)
            resolveTargets(project, index.findSubMethods(owner, name, filePath)).mapNotNull { methodElement(it) }
        }.presentationProvider { element ->
            val text = if (element is LuaClassMethodDef) element.classMethodName.text
                else element.text.substringBefore('(').trim()
            val file = element.containingFile
            val doc = file?.virtualFile?.let { FileDocumentManager.getInstance().getDocument(it) }
            val line = doc?.getLineNumber(methodId(element)?.textOffset ?: element.textOffset)?.plus(1)
            TargetPresentation.builder(text).icon(AllIcons.Nodes.Method)
                .containerText(file?.name.orEmpty() + (line?.let { ":" + it } ?: ""))
                .presentation()
        }

        internal fun resolveTargets(
            project: Project,
            locations: List<LuaOverrideIndex.MethodLocation>
        ): List<PsiElement> {
            val psiManager = PsiManager.getInstance(project)
            val docManager = FileDocumentManager.getInstance()

            return locations.mapNotNull { location ->
                val vFile = location.resolveVirtualFile() ?: return@mapNotNull null
                val psiFile = psiManager.findFile(vFile) ?: return@mapNotNull null
                val document = docManager.getDocument(vFile) ?: return@mapNotNull null
                if (location.line < 0 || location.line >= document.lineCount) return@mapNotNull null

                // Match using classMethodName.textOffset (NOT LuaClassMethodDef.textOffset,
                // because MY_LEFT_COMMENT_BINDER includes leading `---` doc comments in LuaClassMethodDef!)
                val targetMethod = PsiTreeUtil.findChildrenOfType(psiFile, LuaClassMethodDef::class.java)
                    .firstOrNull { methodDef ->
                        val nameOffset = methodDef.classMethodName.id?.textOffset
                            ?: methodDef.classMethodName.textOffset
                        document.getLineNumber(nameOffset) == location.line
                    }
                if (targetMethod != null) {
                    return@mapNotNull targetMethod.classMethodName.id ?: targetMethod.classMethodName
                }

                // Fallback for `ClassName.MethodName = function(...)` or line-based match
                val lineStart = document.getLineStartOffset(location.line)
                val lineEnd = document.getLineEndOffset(location.line)
                val lineText = document.charsSequence.subSequence(lineStart, lineEnd).toString()
                val methodIdx = lineText.indexOf(location.methodName)
                val targetOffset = if (methodIdx >= 0) lineStart + methodIdx else lineStart
                psiFile.findElementAt(targetOffset)
            }.distinct()
        }
    }


}
