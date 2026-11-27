package com.lordclaude.luahelper.lsp

import com.intellij.lang.annotation.AnnotationHolder
import com.intellij.lang.annotation.ExternalAnnotator
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.editor.markup.TextAttributes
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiFile
import com.intellij.ui.JBColor
import com.redhat.devtools.lsp4ij.LanguageServerManager
import com.lordclaude.luahelper.settings.LuaHelperSettings
import java.awt.Color
import java.util.concurrent.TimeUnit

/**
 * ExternalAnnotator that colorizes global variables, global functions, and annotate types.
 * Sends the custom `luahelper/getVarColor` request to the LSP server and applies colored
 * annotations to the editor.
 */
class VarColorManager : ExternalAnnotator<VarColorCollectInfo, List<VarColorResult>>() {

    override fun collectInformation(file: PsiFile): VarColorCollectInfo? {
        val settings = LuaHelperSettings.getInstance()
        if (!settings.colorsEnable) return null

        val virtualFile = file.virtualFile ?: return null
        val document = file.viewProvider.document ?: return null
        val project = file.project

        val uri = virtualFile.url
            .replace("file://", "file:///")

        return VarColorCollectInfo(project, uri, document)
    }

    override fun doAnnotate(info: VarColorCollectInfo?): List<VarColorResult>? {
        if (info == null) return null

        try {
            val serverItem = LanguageServerManager.getInstance(info.project)
                .getLanguageServer("LuaHelper")
                .get(5, TimeUnit.SECONDS)
                ?: return emptyList()

            val server = serverItem.server as? LuaHelperCustomApi
                ?: return emptyList()

            val response = server.getVarColor(VarColorParams(info.uri))
                .get(5, TimeUnit.SECONDS)
                ?: return emptyList()

            val results = mutableListOf<VarColorResult>()
            val document = info.document

            for (annotator in response) {
                for (range in annotator.ranges) {
                    val startLine = range.start.line
                    val startChar = range.start.character
                    val endLine = range.end.line
                    val endChar = range.end.character

                    // Convert LSP line/character to IntelliJ offset
                    if (startLine < 0 || startLine >= document.lineCount) continue
                    if (endLine < 0 || endLine >= document.lineCount) continue

                    val startOffset = document.getLineStartOffset(startLine) + startChar
                    val endOffset = document.getLineStartOffset(endLine) + endChar

                    if (startOffset < 0 || endOffset > document.textLength || startOffset >= endOffset) continue

                    results.add(VarColorResult(startOffset, endOffset, annotator.annotatorType))
                }
            }

            return results
        } catch (_: Exception) {
            return emptyList()
        }
    }

    override fun apply(file: PsiFile, results: List<VarColorResult>?, holder: AnnotationHolder) {
        if (results.isNullOrEmpty()) return

        val settings = LuaHelperSettings.getInstance()
        val document = file.viewProvider.document ?: return

        for (result in results) {
            val colorHex = when (result.annotatorType) {
                0 -> settings.globalFieldColor  // GlobalVar
                1 -> settings.globalFunColor    // GlobalFunc
                2 -> settings.annotateTypeColor // AnnotateType
                else -> null
            } ?: continue

            val textAttributes = createColorAttributes(colorHex) ?: continue

            val attrKey = TextAttributesKey.createTextAttributesKey(
                "LUAHELPER_VAR_COLOR_${result.annotatorType}",
                textAttributes
            )

            try {
                if (result.startOffset in 0 until result.endOffset
                    && result.endOffset <= document.textLength
                ) {
                    holder.newSilentAnnotation(HighlightSeverity.INFORMATION)
                        .range(TextRange(result.startOffset, result.endOffset))
                        .textAttributes(attrKey)
                        .create()
                }
            } catch (_: Exception) {
                // Skip invalid ranges
            }
        }
    }

    private fun createColorAttributes(colorHex: String): TextAttributes? {
        return try {
            val color = Color.decode(colorHex)
            TextAttributes().apply {
                foregroundColor = JBColor(color, color)
            }
        } catch (_: Exception) {
            null
        }
    }
}

data class VarColorCollectInfo(
    val project: com.intellij.openapi.project.Project,
    val uri: String,
    val document: Document
)

data class VarColorResult(
    val startOffset: Int,
    val endOffset: Int,
    val annotatorType: Int
)
