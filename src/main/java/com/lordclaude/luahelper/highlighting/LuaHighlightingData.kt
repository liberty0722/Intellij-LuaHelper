package com.lordclaude.luahelper.highlighting

import com.intellij.openapi.editor.DefaultLanguageHighlighterColors
import com.intellij.openapi.editor.HighlighterColors
import com.intellij.openapi.editor.colors.EditorColorsManager
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.editor.markup.TextAttributes
import com.intellij.ui.JBColor
import com.lordclaude.luahelper.settings.LuaHelperSettings
import java.awt.Color
import java.awt.Font

/**
 * Lua Highlighting Data — color definitions for all token/semantic types.
 *
 * Supports two modes controlled by LuaHelperSettings.useVSCodeHighlighting:
 * - false (default): All keys fallback to [DefaultLanguageHighlighterColors], colors follow IDE theme
 * - true: Override with hardcoded VSCode "Rider Melon Dark" colors
 */
object LuaHighlightingData {

    // ===== Lexer-level (token) highlights =====
    val KEYWORD = key("LUA_KEYWORD", DefaultLanguageHighlighterColors.KEYWORD)
    val LINE_COMMENT = key("LUA_LINE_COMMENT", DefaultLanguageHighlighterColors.LINE_COMMENT)
    val DOC_COMMENT = key("LUA_DOC_COMMENT", DefaultLanguageHighlighterColors.DOC_COMMENT)
    val NUMBER = key("LUA_NUMBER", DefaultLanguageHighlighterColors.NUMBER)
    val STRING = key("LUA_STRING", DefaultLanguageHighlighterColors.STRING)
    val BRACKETS = key("LUA_BRACKETS", DefaultLanguageHighlighterColors.BRACKETS)
    val BRACES = key("LUA_BRACES", DefaultLanguageHighlighterColors.BRACES)
    val PARENTHESES = key("LUA_PARENTHESES", DefaultLanguageHighlighterColors.PARENTHESES)
    val DOT = key("LUA_DOT", DefaultLanguageHighlighterColors.DOT)
    val OPERATORS = key("LUA_OPERATORS", DefaultLanguageHighlighterColors.OPERATION_SIGN)
    val SEMICOLON = key("LUA_SEMICOLON", DefaultLanguageHighlighterColors.SEMICOLON)
    val COMMA = key("LUA_COMMA", DefaultLanguageHighlighterColors.COMMA)
    val PRIMITIVE_TYPE = key("LUA_PRIMITIVE_TYPE", DefaultLanguageHighlighterColors.KEYWORD)

    // Region folding
    val REGION_HEADER = key("LUA_REGION_START", DefaultLanguageHighlighterColors.DOC_COMMENT)
    val REGION_DESC = key("LUA_REGION_DESC", HighlighterColors.TEXT)

    // ===== Semantic-level (annotator) highlights =====
    val LOCAL_VAR = key("LUA_LOCAL_VAR", DefaultLanguageHighlighterColors.LOCAL_VARIABLE)
    val PARAMETER = key("LUA_PARAMETER", DefaultLanguageHighlighterColors.PARAMETER)
    val GLOBAL_VAR = key("LUA_GLOBAL_VAR", DefaultLanguageHighlighterColors.GLOBAL_VARIABLE)
    val SELF = key("LUA_SELF", DefaultLanguageHighlighterColors.KEYWORD)
    val GLOBAL_FUNCTION = key("LUA_GLOBAL_FUNCTION", DefaultLanguageHighlighterColors.FUNCTION_DECLARATION)
    val LOCAL_FUNCTION = key("LUA_LOCAL_FUNCTION", DefaultLanguageHighlighterColors.FUNCTION_DECLARATION)
    val INSTANCE_METHOD = key("LUA_INSTANCE_METHOD", DefaultLanguageHighlighterColors.INSTANCE_METHOD)
    val STATIC_METHOD = key("LUA_STATIC_METHOD", DefaultLanguageHighlighterColors.STATIC_METHOD)
    val FIELD = key("LUA_FIELD", DefaultLanguageHighlighterColors.INSTANCE_FIELD)
    val CLASS_NAME = key("LUA_CLASS_NAME", DefaultLanguageHighlighterColors.CLASS_NAME)
    val CONSTANT = key("LUA_CONSTANT", DefaultLanguageHighlighterColors.CONSTANT)
    val TABLE_KEY = key("LUA_TABLE_KEY", DefaultLanguageHighlighterColors.INSTANCE_FIELD)
    val LABEL = key("LUA_LABEL", DefaultLanguageHighlighterColors.LABEL)
    val UPVALUE = key("LUA_UPVALUE", DefaultLanguageHighlighterColors.REASSIGNED_LOCAL_VARIABLE)

    /**
     * VSCode Rider Melon Dark color mapping.
     * Key = TextAttributesKey, Value = (foreground hex, fontStyle)
     */
    private val MELON_DARK_COLORS: Map<TextAttributesKey, Pair<String, Int>> = mapOf(
        KEYWORD to Pair("#6C95EB", Font.PLAIN),
        LINE_COMMENT to Pair("#5D6E77", Font.ITALIC),
        DOC_COMMENT to Pair("#5D6E77", Font.ITALIC),
        NUMBER to Pair("#ED94C0", Font.PLAIN),
        STRING to Pair("#C9A26D", Font.PLAIN),
        BRACKETS to Pair("#BDBDBD", Font.PLAIN),
        BRACES to Pair("#BDBDBD", Font.PLAIN),
        PARENTHESES to Pair("#BDBDBD", Font.PLAIN),
        DOT to Pair("#BDBDBD", Font.PLAIN),
        OPERATORS to Pair("#BDBDBD", Font.PLAIN),
        SEMICOLON to Pair("#BDBDBD", Font.PLAIN),
        COMMA to Pair("#BDBDBD", Font.PLAIN),
        PRIMITIVE_TYPE to Pair("#6C95EB", Font.PLAIN),
        LOCAL_VAR to Pair("#A1F6CC", Font.PLAIN),
        PARAMETER to Pair("#38CB96", Font.PLAIN),
        GLOBAL_VAR to Pair("#AAEA95", Font.PLAIN),
        SELF to Pair("#7A58A5", Font.PLAIN),
        GLOBAL_FUNCTION to Pair("#C191FF", Font.PLAIN),
        LOCAL_FUNCTION to Pair("#C191FF", Font.PLAIN),
        INSTANCE_METHOD to Pair("#C191FF", Font.PLAIN),
        STATIC_METHOD to Pair("#C191FF", Font.PLAIN),
        FIELD to Pair("#85C46C", Font.PLAIN),
        CLASS_NAME to Pair("#AAEA95", Font.PLAIN),
        CONSTANT to Pair("#72F9FB", Font.PLAIN),
        TABLE_KEY to Pair("#85C46C", Font.PLAIN),
        LABEL to Pair("#6C95EB", Font.PLAIN),
        UPVALUE to Pair("#A1F6CC", Font.ITALIC),
    )

    /**
     * Apply or remove VSCode Melon Dark colors on the current editor color scheme.
     * Called when user toggles the setting.
     */
    fun applyColorMode() {
        val scheme = EditorColorsManager.getInstance().globalScheme
        val useVSCode = try {
            LuaHelperSettings.getInstance().useVSCodeHighlighting
        } catch (_: Exception) {
            false
        }

        if (useVSCode) {
            // Apply Melon Dark colors
            for ((attrKey, colorInfo) in MELON_DARK_COLORS) {
                val (hex, fontStyle) = colorInfo
                val attrs = TextAttributes().apply {
                    foregroundColor = Color.decode(hex)
                    this.fontType = fontStyle
                }
                scheme.setAttributes(attrKey, attrs)
            }
        } else {
            // Reset to inherit from fallback (IDE theme)
            for (attrKey in MELON_DARK_COLORS.keys) {
                scheme.setAttributes(attrKey, TextAttributes())
            }
        }
    }

    // ===== Helper =====
    private fun key(name: String, fallback: TextAttributesKey): TextAttributesKey =
        TextAttributesKey.createTextAttributesKey(name, fallback)
}
