package com.lordclaude.luahelper.highlighting

import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.options.colors.AttributesDescriptor
import com.intellij.openapi.options.colors.ColorDescriptor
import com.intellij.openapi.options.colors.ColorSettingsPage
import com.intellij.psi.codeStyle.DisplayPriority
import com.intellij.psi.codeStyle.DisplayPrioritySortable
import com.lordclaude.luahelper.lang.LuaIcons
import javax.swing.Icon

/**
 * Color settings page for Lua — Settings > Editor > Color Scheme > Lua
 */
class LuaColorSettingsPage : ColorSettingsPage, DisplayPrioritySortable {

    companion object {
        private val DESCRIPTORS = arrayOf(
            // Semantic highlights
            AttributesDescriptor("Variables//Local variable", LuaHighlightingData.LOCAL_VAR),
            AttributesDescriptor("Variables//Parameter", LuaHighlightingData.PARAMETER),
            AttributesDescriptor("Variables//Global variable", LuaHighlightingData.GLOBAL_VAR),
            AttributesDescriptor("Variables//self", LuaHighlightingData.SELF),
            AttributesDescriptor("Variables//Upvalue", LuaHighlightingData.UPVALUE),
            AttributesDescriptor("Variables//Constant (nil/true/false)", LuaHighlightingData.CONSTANT),

            // Functions
            AttributesDescriptor("Functions//Global function", LuaHighlightingData.GLOBAL_FUNCTION),
            AttributesDescriptor("Functions//Local function", LuaHighlightingData.LOCAL_FUNCTION),
            AttributesDescriptor("Functions//Method (colon call)", LuaHighlightingData.INSTANCE_METHOD),
            AttributesDescriptor("Functions//Static method (dot call)", LuaHighlightingData.STATIC_METHOD),

            // Types & Fields
            AttributesDescriptor("Types//Class name", LuaHighlightingData.CLASS_NAME),
            AttributesDescriptor("Types//Field / Property", LuaHighlightingData.FIELD),
            AttributesDescriptor("Types//Table key", LuaHighlightingData.TABLE_KEY),
            AttributesDescriptor("Types//Label (goto)", LuaHighlightingData.LABEL),

            // Syntax
            AttributesDescriptor("Syntax//Keyword", LuaHighlightingData.KEYWORD),
            AttributesDescriptor("Syntax//Number", LuaHighlightingData.NUMBER),
            AttributesDescriptor("Syntax//String", LuaHighlightingData.STRING),
            AttributesDescriptor("Syntax//Operator", LuaHighlightingData.OPERATORS),
            AttributesDescriptor("Syntax//Dot", LuaHighlightingData.DOT),
            AttributesDescriptor("Syntax//Comma", LuaHighlightingData.COMMA),
            AttributesDescriptor("Syntax//Semicolon", LuaHighlightingData.SEMICOLON),
            AttributesDescriptor("Syntax//Brackets []", LuaHighlightingData.BRACKETS),
            AttributesDescriptor("Syntax//Braces {}", LuaHighlightingData.BRACES),
            AttributesDescriptor("Syntax//Parentheses ()", LuaHighlightingData.PARENTHESES),

            // Comments
            AttributesDescriptor("Comments//Line comment", LuaHighlightingData.LINE_COMMENT),
            AttributesDescriptor("Comments//Doc comment", LuaHighlightingData.DOC_COMMENT),
        )

        private const val DEMO_TEXT = """-- Lua Semantic Highlighting Demo

local <local_var>count</local_var> = 0
local <local_var>name</local_var> = "hello"

<global_var>print</global_var>(<local_var>name</local_var>)

function <global_func>globalFunc</global_func>(<param>x</param>, <param>y</param>)
    local <local_var>sum</local_var> = <param>x</param> + <param>y</param>
    <global_var>print</global_var>(<local_var>sum</local_var>)
    return <local_var>sum</local_var>
end

local function <local_func>localFunc</local_func>(<param>msg</param>)
    return <param>msg</param> .. "!"
end

local <local_var>obj</local_var> = {
    <table_key>name</table_key> = "world",
    <table_key>value</table_key> = 42,
}

<local_var>obj</local_var>.<field>name</field> = <local_func>localFunc</local_func>(<local_var>obj</local_var>.<field>name</field>)

function <local_var>obj</local_var>:<instance_method>greet</instance_method>()
    <global_var>print</global_var>(<self>self</self>.<field>name</field>)
end

<local_var>obj</local_var>:<instance_method>greet</instance_method>()

local <local_var>result</local_var> = <constant>nil</constant>
if <local_var>result</local_var> == <constant>true</constant> then
    <global_var>print</global_var>("yes")
elseif <local_var>result</local_var> == <constant>false</constant> then
    <global_var>print</global_var>("no")
end

for <local_var>i</local_var> = 1, 10 do
    <local_var>count</local_var> = <local_var>count</local_var> + <local_var>i</local_var>
end

::<label>restart</label>::
"""
    }

    override fun getAttributeDescriptors(): Array<AttributesDescriptor> = DESCRIPTORS
    override fun getColorDescriptors(): Array<ColorDescriptor> = ColorDescriptor.EMPTY_ARRAY
    override fun getDisplayName(): String = "Lua"
    override fun getIcon(): Icon = LuaIcons.FILE
    override fun getHighlighter() = LuaSyntaxHighlighterFactory().getSyntaxHighlighter(null, null)
    override fun getDemoText(): String = DEMO_TEXT

    override fun getAdditionalHighlightingTagToDescriptorMap(): Map<String, TextAttributesKey> {
        return mapOf(
            "local_var" to LuaHighlightingData.LOCAL_VAR,
            "param" to LuaHighlightingData.PARAMETER,
            "global_var" to LuaHighlightingData.GLOBAL_VAR,
            "self" to LuaHighlightingData.SELF,
            "global_func" to LuaHighlightingData.GLOBAL_FUNCTION,
            "local_func" to LuaHighlightingData.LOCAL_FUNCTION,
            "instance_method" to LuaHighlightingData.INSTANCE_METHOD,
            "field" to LuaHighlightingData.FIELD,
            "table_key" to LuaHighlightingData.TABLE_KEY,
            "constant" to LuaHighlightingData.CONSTANT,
            "label" to LuaHighlightingData.LABEL,
        )
    }

    override fun getPriority(): DisplayPriority = DisplayPriority.LANGUAGE_SETTINGS
}
