package com.lordclaude.luahelper.navigation

import com.intellij.lang.cacheBuilder.WordsScanner
import com.intellij.lang.cacheBuilder.DefaultWordsScanner
import com.intellij.lang.findUsages.FindUsagesProvider
import com.intellij.psi.PsiElement
import com.lordclaude.luahelper.psi.LuaClassMethodDef
import com.lordclaude.luahelper.lang.LuaParserDefinition
import com.lordclaude.luahelper.lexer.LuaLexerAdapter
import com.lordclaude.luahelper.psi.LuaTypes
import com.intellij.psi.tree.TokenSet

/**
 * Provides EmmyLua-style element descriptions ("Class Function") for IntelliJ's
 * Show Usages / Find Usages popups and tool windows.
 */
class LuaFindUsagesProvider : FindUsagesProvider {
    override fun getWordsScanner(): WordsScanner = DefaultWordsScanner(LuaLexerAdapter(),
        TokenSet.create(LuaTypes.ID), LuaParserDefinition.COMMENTS, LuaParserDefinition.STRINGS)

    override fun canFindUsagesFor(psiElement: PsiElement): Boolean {
        return LuaOverrideLineMarkerProvider.methodElement(psiElement) != null
    }

    override fun getHelpId(psiElement: PsiElement): String? = null

    override fun getType(element: PsiElement): String {
        return when (element) {
            is LuaClassMethodDef -> "Class Function"
            else -> if (LuaOverrideLineMarkerProvider.methodElement(element) != null) "Class Function" else "Lua Symbol"
        }
    }

    override fun getDescriptiveName(element: PsiElement): String {
        return when (element) {
            is LuaClassMethodDef -> element.name ?: element.classMethodName.text
            else -> LuaOverrideLineMarkerProvider.methodId(element)?.text ?: element.text
        }
    }

    override fun getNodeText(element: PsiElement, useFullName: Boolean): String {
        return when (element) {
            is LuaClassMethodDef -> if (useFullName) element.classMethodName.text else (element.name ?: element.classMethodName.text)
            else -> element.text
        }
    }
}
