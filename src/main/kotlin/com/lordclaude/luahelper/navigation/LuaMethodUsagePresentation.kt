/*
 * Copyright (c) 2017 tangzx (love.tangzx@qq.com).
 * Licensed under the Apache License, Version 2.0 (http://www.apache.org/licenses/LICENSE-2.0).
 * Adapted from EmmyLua LuaReadWriteAccessDetector / UsageTypeProvider for LuaHelper PSI.
 */
package com.lordclaude.luahelper.navigation

import com.intellij.codeInsight.highlighting.ReadWriteAccessDetector
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiReference
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.usages.UsageTarget
import com.intellij.usages.impl.rules.UsageType
import com.intellij.usages.impl.rules.UsageTypeProviderEx
import com.lordclaude.luahelper.psi.*

class LuaMethodReadWriteAccessDetector : ReadWriteAccessDetector() {
    override fun isReadWriteAccessible(element: PsiElement): Boolean = element is LuaPsiElement
    override fun isDeclarationWriteAccess(element: PsiElement): Boolean = element is LuaPsiElement
    override fun getReferenceAccess(element: PsiElement, reference: PsiReference): Access = getExpressionAccess(reference.element)
    override fun getExpressionAccess(element: PsiElement): Access {
        if (element is LuaClassMethodDef) return Access.ReadWrite
        if (element is LuaNameDef) return Access.Write
        val expression = if (element is LuaExpr) element else PsiTreeUtil.getParentOfType(element, LuaExpr::class.java)
        if (expression != null) {
            val assignment = PsiTreeUtil.getParentOfType(expression, LuaAssignStat::class.java)
            if (assignment?.varExprList?.exprList?.any { it == expression } == true) return Access.Write
            return Access.Read
        }
        return Access.ReadWrite
    }
}

class LuaMethodUsageTypeProvider : UsageTypeProviderEx {
    override fun getUsageType(element: PsiElement, targets: Array<out UsageTarget>): UsageType? = getUsageType(element)
    override fun getUsageType(element: PsiElement): UsageType? {
        if (element !is LuaPsiElement) return null
        val call = element.parent as? LuaCallExpr ?: return null
        return if (call.expr == element) FUNCTION_CALL else null
    }
    companion object { val FUNCTION_CALL = UsageType { "Function call" } }
}
