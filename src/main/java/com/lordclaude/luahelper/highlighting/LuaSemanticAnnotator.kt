package com.lordclaude.luahelper.highlighting

import com.intellij.lang.annotation.AnnotationHolder
import com.intellij.lang.annotation.Annotator
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import com.lordclaude.luahelper.psi.*

/**
 * PSI-based semantic annotator for Lua.
 * Traverses the AST to colorize identifiers based on their semantic role:
 * local variables, parameters, globals, self, functions, fields, constants, etc.
 */
class LuaSemanticAnnotator : Annotator {

    override fun annotate(element: PsiElement, holder: AnnotationHolder) {
        when {
            // --- Name definitions (local x, function params) ---
            element is LuaParamNameDef -> {
                highlight(element, holder, LuaHighlightingData.PARAMETER)
            }

            element is LuaNameDef -> {
                // LuaNameDef appears in: local x = ..., for k,v in ...
                highlight(element, holder, LuaHighlightingData.LOCAL_VAR)
            }

            // --- Name expressions (references) ---
            element is LuaNameExpr -> {
                annotateNameExpr(element, holder)
            }

            // --- Index expressions (a.b, a:b, a["b"]) ---
            element is LuaIndexExpr -> {
                annotateIndexExpr(element, holder)
            }

            // --- Function definitions ---
            element is LuaLocalFuncDef -> {
                // local function <name>() ... end
                val nameId = element.node.findChildByType(LuaTypes.ID)
                if (nameId != null) {
                    highlight(nameId.psi, holder, LuaHighlightingData.LOCAL_FUNCTION)
                }
            }

            element is LuaGlobalFuncDef -> {
                // function <name>() ... end (top-level, global)
                val nameId = element.node.findChildByType(LuaTypes.ID)
                if (nameId != null) {
                    highlight(nameId.psi, holder, LuaHighlightingData.GLOBAL_FUNCTION)
                }
            }

            // --- Class method definitions: function obj:method() / function obj.method() ---
            element is LuaClassMethodDef -> {
                val methodName = element.classMethodName
                val id = methodName.id
                if (id != null) {
                    val isColon = methodName.colon != null
                    if (isColon) {
                        highlight(id, holder, LuaHighlightingData.INSTANCE_METHOD)
                    } else {
                        highlight(id, holder, LuaHighlightingData.STATIC_METHOD)
                    }
                }
            }

            // --- Global assignments: x = ... (not local) ---
            element is LuaGlobalDef -> {
                val nameList = element.nameList
                if (nameList != null) {
                    for (child in nameList.children) {
                        if (child is LuaNameExpr) {
                            highlight(child, holder, LuaHighlightingData.GLOBAL_VAR)
                        }
                    }
                }
            }

            // --- Table field keys ---
            element is LuaTableField -> {
                val nameId = element.node.findChildByType(LuaTypes.ID)
                if (nameId != null) {
                    highlight(nameId.psi, holder, LuaHighlightingData.TABLE_KEY)
                }
            }

            // --- Label (::name::) ---
            element is LuaLabelStat -> {
                val nameId = element.node.findChildByType(LuaTypes.ID)
                if (nameId != null) {
                    highlight(nameId.psi, holder, LuaHighlightingData.LABEL)
                }
            }
        }
    }

    private fun annotateNameExpr(element: LuaNameExpr, holder: AnnotationHolder) {
        val name = element.text

        // self keyword
        if (name == "self") {
            highlight(element, holder, LuaHighlightingData.SELF)
            return
        }

        // nil, true, false → constant
        if (name == "nil" || name == "true" || name == "false") {
            highlight(element, holder, LuaHighlightingData.CONSTANT)
            return
        }

        // Check if this name is a function call target
        val parent = element.parent
        if (parent is LuaCallExpr && element == getCallTarget(parent)) {
            // It's being called as a function: name(...)
            if (isLocallyDefined(element)) {
                highlight(element, holder, LuaHighlightingData.LOCAL_FUNCTION)
            } else {
                highlight(element, holder, LuaHighlightingData.GLOBAL_FUNCTION)
            }
            return
        }

        // Check if locally defined
        if (isLocallyDefined(element)) {
            // Check if it's a parameter reference
            if (isParameterReference(element)) {
                highlight(element, holder, LuaHighlightingData.PARAMETER)
            } else {
                highlight(element, holder, LuaHighlightingData.LOCAL_VAR)
            }
        } else {
            // Global variable reference
            highlight(element, holder, LuaHighlightingData.GLOBAL_VAR)
        }
    }

    private fun annotateIndexExpr(element: LuaIndexExpr, holder: AnnotationHolder) {
        // a.b → highlight 'b' as FIELD
        // a:b() → highlight 'b' as INSTANCE_METHOD (colon call)
        val id = element.node.findChildByType(LuaTypes.ID)?.psi ?: return

        val parent = element.parent
        val isColon = element.node.findChildByType(LuaTypes.COLON) != null

        if (parent is LuaCallExpr) {
            // This index expr is being called
            if (isColon) {
                highlight(id, holder, LuaHighlightingData.INSTANCE_METHOD)
            } else {
                highlight(id, holder, LuaHighlightingData.STATIC_METHOD)
            }
        } else {
            highlight(id, holder, LuaHighlightingData.FIELD)
        }
    }

    /**
     * Check if a LuaNameExpr refers to a locally defined variable.
     * Walk up the scope chain looking for LuaLocalDef or LuaForAStat/LuaForBStat
     * that defines this name.
     */
    private fun isLocallyDefined(nameExpr: LuaNameExpr): Boolean {
        val name = nameExpr.text
        var scope: PsiElement? = nameExpr.parent

        while (scope != null) {
            // Check local definitions in block
            if (scope is LuaBlock) {
                for (child in scope.children) {
                    // Stop if we've passed the nameExpr position
                    if (child.textOffset >= nameExpr.textOffset) break

                    if (child is LuaLocalDef) {
                        val nameList = PsiTreeUtil.findChildOfType(child, LuaNameList::class.java)
                        if (nameList != null) {
                            for (nameDef in PsiTreeUtil.findChildrenOfType(nameList, LuaNameDef::class.java)) {
                                if (nameDef.text == name) return true
                            }
                        }
                    }
                    if (child is LuaLocalFuncDef) {
                        val funcName = child.node.findChildByType(LuaTypes.ID)
                        if (funcName != null && funcName.text == name) return true
                    }
                }
            }

            // Check for-loop variables
            if (scope is LuaForAStat) {
                val paramName = scope.node.findChildByType(LuaTypes.ID) // for i = ...
                if (paramName != null && paramName.text == name) return true
            }
            if (scope is LuaForBStat) {
                val nameList = PsiTreeUtil.findChildOfType(scope, LuaNameList::class.java)
                if (nameList != null) {
                    for (nameDef in PsiTreeUtil.findChildrenOfType(nameList, LuaNameDef::class.java)) {
                        if (nameDef.text == name) return true
                    }
                }
            }

            // Check function parameters
            if (scope is LuaFuncBody || scope is LuaFuncDef || scope is LuaLocalFuncDef || scope is LuaGlobalFuncDef || scope is LuaClosureExpr) {
                val funcBody = if (scope is LuaFuncBody) scope
                else PsiTreeUtil.findChildOfType(scope, LuaFuncBody::class.java)
                if (funcBody != null) {
                    for (param in PsiTreeUtil.findChildrenOfType(funcBody, LuaParamNameDef::class.java)) {
                        if (param.text == name) return true
                    }
                }
            }

            scope = scope.parent
        }
        return false
    }

    /**
     * Check if the name references a function parameter specifically.
     */
    private fun isParameterReference(nameExpr: LuaNameExpr): Boolean {
        val name = nameExpr.text
        var scope: PsiElement? = nameExpr.parent

        while (scope != null) {
            // First check if it's defined as a local before the enclosing function
            if (scope is LuaBlock) {
                for (child in scope.children) {
                    if (child.textOffset >= nameExpr.textOffset) break
                    if (child is LuaLocalDef) {
                        val nameList = PsiTreeUtil.findChildOfType(child, LuaNameList::class.java)
                        if (nameList != null) {
                            for (nameDef in PsiTreeUtil.findChildrenOfType(nameList, LuaNameDef::class.java)) {
                                if (nameDef.text == name) return false // shadowed by local
                            }
                        }
                    }
                    if (child is LuaLocalFuncDef) {
                        val funcName = child.node.findChildByType(LuaTypes.ID)
                        if (funcName != null && funcName.text == name) return false
                    }
                }
            }

            // Check function parameters
            if (scope is LuaFuncBody || scope is LuaFuncDef || scope is LuaLocalFuncDef || scope is LuaGlobalFuncDef || scope is LuaClosureExpr) {
                val funcBody = if (scope is LuaFuncBody) scope
                else PsiTreeUtil.findChildOfType(scope, LuaFuncBody::class.java)
                if (funcBody != null) {
                    for (param in PsiTreeUtil.findChildrenOfType(funcBody, LuaParamNameDef::class.java)) {
                        if (param.text == name) return true
                    }
                }
                // Reached enclosing function boundary without finding param
                return false
            }

            scope = scope.parent
        }
        return false
    }

    private fun getCallTarget(callExpr: LuaCallExpr): PsiElement? {
        // CallExpr = expr args; the first child expr is the call target
        return callExpr.children.firstOrNull { it is LuaExpr }
    }

    private fun highlight(element: PsiElement, holder: AnnotationHolder, key: TextAttributesKey) {
        holder.newSilentAnnotation(HighlightSeverity.INFORMATION)
            .range(element)
            .textAttributes(key)
            .create()
    }
}
