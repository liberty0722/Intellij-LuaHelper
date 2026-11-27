package com.lordclaude.luahelper.navigation

import com.intellij.codeInsight.navigation.actions.GotoDeclarationHandler
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiManager
import com.intellij.psi.search.FilenameIndex
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.util.PsiTreeUtil
import com.lordclaude.luahelper.lang.LuaLanguage

/**
 * Enables Lua → C++ navigation for Unreal Engine API calls.
 *
 * Recognizes patterns like:
 *   UE4.UDataTableFunctionLibrary.GetDataTableRowNames
 *   UE4.APlayerController.GetPlayerViewPoint
 *   UE.UKismetMathLibrary.Abs
 *
 * Navigates to the corresponding C++ header file and function definition.
 */
class LuaToCppGotoDeclarationHandler : GotoDeclarationHandler {

    // UE4.UClassName.FunctionName or UE4.AClassName.FunctionName
    // Also supports UE. prefix (UnLua uses both)
    private val ueCallPattern = Regex("""(UE4?)\s*\.\s*([UAF]\w+)\s*\.\s*(\w+)""")

    override fun getGotoDeclarationTargets(
        sourceElement: PsiElement?,
        offset: Int,
        editor: Editor?
    ): Array<PsiElement>? {
        if (sourceElement == null || editor == null) return null

        // Only handle Lua files
        val file = sourceElement.containingFile ?: return null
        if (file.language != LuaLanguage.INSTANCE) return null

        val project = sourceElement.project

        // Get the full line text around the cursor to find UE4.XXX.YYY pattern
        val document = editor.document
        val lineNumber = document.getLineNumber(offset)
        val lineStart = document.getLineStartOffset(lineNumber)
        val lineEnd = document.getLineEndOffset(lineNumber)
        val lineText = document.getText(com.intellij.openapi.util.TextRange(lineStart, lineEnd))

        // Find the UE4 call pattern in the line
        val offsetInLine = offset - lineStart
        val matches = ueCallPattern.findAll(lineText)

        for (match in matches) {
            // Check if cursor is within or near this match
            if (offsetInLine >= match.range.first && offsetInLine <= match.range.last + 1) {
                val className = match.groupValues[2]   // e.g. "UDataTableFunctionLibrary"
                val functionName = match.groupValues[3] // e.g. "GetDataTableRowNames"

                val targets = findCppTargets(project, className, functionName)
                if (targets.isNotEmpty()) {
                    return targets.toTypedArray()
                }
            }
        }

        // Also handle: cursor is on the function name part only (e.g. user clicks "GetDataTableRowNames")
        // Try to find context by looking backward for UE4.ClassName. pattern
        val elementText = sourceElement.text
        if (elementText.isNotBlank() && elementText.first().isLetter()) {
            val textBefore = lineText.substring(0, offsetInLine.coerceAtMost(lineText.length))
            val contextPattern = Regex("""(UE4?)\s*\.\s*([UAF]\w+)\s*\.\s*$""")
            val contextMatch = contextPattern.find(textBefore)
            if (contextMatch != null) {
                val className = contextMatch.groupValues[2]
                val functionName = elementText.takeWhile { it.isLetterOrDigit() || it == '_' }
                val targets = findCppTargets(project, className, functionName)
                if (targets.isNotEmpty()) {
                    return targets.toTypedArray()
                }
            }
        }

        return null
    }

    private fun findCppTargets(project: Project, className: String, functionName: String): List<PsiElement> {
        // Strip UE prefix: UClassName → ClassName, AClassName → ClassName, FClassName → ClassName
        val strippedName = stripUEPrefix(className)
        val headerFileName = "$strippedName.h"

        val results = mutableListOf<PsiElement>()
        val psiManager = PsiManager.getInstance(project)

        // Search for the header file in the project
        val scope = GlobalSearchScope.projectScope(project)
        val headerFiles = FilenameIndex.getVirtualFilesByName(headerFileName, scope)

        for (headerFile in headerFiles) {
            val psiFile = psiManager.findFile(headerFile) ?: continue

            // Search for the function name in the header file
            val text = psiFile.text
            val functionPattern = Regex("""(?:UFUNCTION[^)]*\)\s*\n\s*)?(?:static\s+)?(?:virtual\s+)?\w[\w<>,\s*&]*\s+${Regex.escape(functionName)}\s*\(""")
            val funcMatch = functionPattern.find(text)

            if (funcMatch != null) {
                // Find the PsiElement at the function name position
                val nameStart = text.indexOf(functionName, funcMatch.range.first)
                if (nameStart >= 0) {
                    val element = psiFile.findElementAt(nameStart)
                    if (element != null) {
                        results.add(element)
                    }
                }
            }

            // If no precise match, at least jump to the file
            if (results.isEmpty() && text.contains(functionName)) {
                val namePos = text.indexOf(functionName)
                if (namePos >= 0) {
                    val element = psiFile.findElementAt(namePos)
                    if (element != null) {
                        results.add(element)
                    }
                }
            }
        }

        // Also try .cpp file if header not found or function not in header
        if (results.isEmpty()) {
            val cppFileName = "$strippedName.cpp"
            val cppFiles = FilenameIndex.getVirtualFilesByName(cppFileName, scope)
            for (cppFile in cppFiles) {
                val psiFile = psiManager.findFile(cppFile) ?: continue
                val text = psiFile.text
                val namePos = text.indexOf(functionName)
                if (namePos >= 0) {
                    val element = psiFile.findElementAt(namePos)
                    if (element != null) {
                        results.add(element)
                        break
                    }
                }
            }
        }

        return results
    }

    /**
     * Strip Unreal Engine class prefix.
     * U prefix → stripped (UDataTableFunctionLibrary → DataTableFunctionLibrary)
     * A prefix → stripped (APlayerController → PlayerController)
     * F prefix → stripped (FVector → Vector)
     * No prefix or other → keep as-is
     */
    private fun stripUEPrefix(className: String): String {
        if (className.length <= 1) return className

        val firstChar = className[0]
        val secondChar = className[1]

        // UE convention: U/A/F prefix followed by uppercase letter
        if ((firstChar == 'U' || firstChar == 'A' || firstChar == 'F') && secondChar.isUpperCase()) {
            return className.substring(1)
        }

        return className
    }
}
