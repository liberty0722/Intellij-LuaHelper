package com.lordclaude.luahelper.formatter

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.ide.plugins.PluginManagerCore
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.Document
import com.intellij.openapi.extensions.PluginId
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.SystemInfoRt
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiFile
import com.intellij.psi.codeStyle.CodeStyleManager
import com.lordclaude.luahelper.lang.LuaFileType
import com.lordclaude.luahelper.settings.LuaHelperSettings
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Formats Lua code using the external lua-format binary.
 * Can be invoked via: Code > Reformat Code (Ctrl+Alt+L)
 *
 * This is a utility class. The actual integration uses a PreFormatProcessor
 * or can be triggered via an Action.
 */
object LuaFormatUtil {

    fun format(project: Project, document: Document, file: PsiFile): Boolean {
        if (file.fileType !== LuaFileType.INSTANCE) return false

        val binaryPath = getLuaFmtPath() ?: return false
        if (!File(binaryPath).exists()) return false

        val text = document.text
        val args = buildFormatArgs()

        try {
            val cmd = GeneralCommandLine(binaryPath, "-i")
            args.forEach { cmd.addParameter(it) }
            cmd.charset = StandardCharsets.UTF_8

            val process = cmd.createProcess()
            process.outputStream.use { os ->
                os.write(text.toByteArray(StandardCharsets.UTF_8))
                os.flush()
            }

            val result = process.inputStream.bufferedReader(StandardCharsets.UTF_8).readText()
            val exitCode = process.waitFor()

            if (exitCode == 0 && result.isNotEmpty() && result != text) {
                WriteCommandAction.runWriteCommandAction(project) {
                    document.setText(result)
                }
                return true
            }
        } catch (_: Exception) {
            // Format failed silently
        }
        return false
    }

    private fun getLuaFmtPath(): String? {
        val plugin = PluginManagerCore.getPlugin(PluginId.getId("com.lordclaude.intellij-luahelper"))
        val pluginPath = plugin?.pluginPath?.toFile()?.path ?: return null
        val exe = when {
            SystemInfoRt.isWindows -> "win32/lua-format.exe"
            SystemInfoRt.isMac -> "darwin/lua-format"
            else -> "linux/lua-format"
        }
        return "$pluginPath/formatter/$exe"
    }

    private fun buildFormatArgs(): List<String> {
        val s = LuaHelperSettings.getInstance()
        val args = mutableListOf<String>()
        args.add("--column-limit=${s.formatColumnLimit}")
        args.add("--indent-width=${s.formatIndentWidth}")
        if (s.formatUseTab) args.add("--use-tab") else args.add("--no-use-tab")
        args.add("--tab-width=${s.formatTabWidth}")
        args.add("--continuation-indent-width=${s.formatContinuationIndentWidth}")
        if (s.formatKeepSimpleFunctionOneLine) args.add("--keep-simple-function-one-line") else args.add("--no-keep-simple-function-one-line")
        args.add("--spaces-before-call=${s.formatSpacesBeforeCall}")
        if (s.formatAlignArgs) args.add("--align-args") else args.add("--no-align-args")
        if (s.formatAlignTableField) args.add("--align-table-field") else args.add("--no-align-table-field")
        if (s.formatChopDownTable) args.add("--chop-down-table") else args.add("--no-chop-down-table")
        if (s.formatChopDownKvTable) args.add("--chop-down-kv-table") else args.add("--no-chop-down-kv-table")
        args.add("--table-sep=${s.formatTableSep}")
        if (s.formatExtraSepAtTableEnd) args.add("--extra-sep-at-table-end") else args.add("--no-extra-sep-at-table-end")
        if (s.formatBreakAfterOperator) args.add("--break-after-operator") else args.add("--no-break-after-operator")
        if (s.formatDoubleQuoteToSingleQuote) args.add("--double-quote-to-single-quote") else args.add("--no-double-quote-to-single-quote")
        if (s.formatSingleQuoteToDoubleQuote) args.add("--single-quote-to-double-quote") else args.add("--no-single-quote-to-double-quote")
        args.add("--line-breaks-after-function-body=${s.formatLineBreaksAfterFunctionBody}")
        return args
    }
}
