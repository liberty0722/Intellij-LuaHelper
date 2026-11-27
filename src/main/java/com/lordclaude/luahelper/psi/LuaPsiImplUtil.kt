@file:Suppress("UNUSED_PARAMETER")

package com.lordclaude.luahelper.psi

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiReference

/**
 * PSI impl utility methods referenced by lua.bnf psiImplUtilClass.
 * Most methods are stubs since we rely on LSP for intelligent features.
 */

fun getReferences(gotoStat: LuaGotoStat): Array<PsiReference> {
    return PsiReference.EMPTY_ARRAY
}
