package com.lordclaude.luahelper.highlighting

import com.intellij.lexer.Lexer
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.fileTypes.SyntaxHighlighterBase
import com.intellij.psi.StringEscapesTokenTypes
import com.intellij.psi.tree.IElementType
import com.lordclaude.luahelper.comment.psi.LuaDocTokenType
import com.lordclaude.luahelper.lang.LuaParserDefinition.Companion.KEYWORD_TOKENS
import com.lordclaude.luahelper.lang.LuaParserDefinition.Companion.PRIMITIVE_TYPE_SET
import com.lordclaude.luahelper.psi.LuaRegionTypes
import com.lordclaude.luahelper.psi.LuaStringTypes
import com.lordclaude.luahelper.psi.LuaTypes

class LuaSyntaxHighlighter : SyntaxHighlighterBase() {

    override fun getHighlightingLexer(): Lexer {
        return LuaFileLexer()
    }

    override fun getTokenHighlights(type: IElementType): Array<TextAttributesKey> {
        return when {
            ourMap1.containsKey(type) -> pack(ourMap1[type], ourMap2[type])
            type is LuaDocTokenType -> pack(LuaHighlightingData.DOC_COMMENT)
            type === LuaStringTypes.NEXT_LINE -> pack(DefaultLanguageHighlighterColors.VALID_STRING_ESCAPE)
            type === StringEscapesTokenTypes.VALID_STRING_ESCAPE_TOKEN -> pack(
                DefaultLanguageHighlighterColors.VALID_STRING_ESCAPE
            )
            type === StringEscapesTokenTypes.INVALID_CHARACTER_ESCAPE_TOKEN -> pack(
                DefaultLanguageHighlighterColors.INVALID_STRING_ESCAPE
            )
            type === LuaStringTypes.INVALID_NEXT_LINE -> pack(DefaultLanguageHighlighterColors.INVALID_STRING_ESCAPE)
            else -> pack(null)
        }
    }

    companion object {
        private val ourMap1: Map<IElementType, TextAttributesKey>
        private val ourMap2: Map<IElementType, TextAttributesKey>

        init {
            ourMap1 = HashMap()
            ourMap2 = HashMap()

            fillMap(ourMap1, KEYWORD_TOKENS, LuaHighlightingData.KEYWORD)
            fillMap(ourMap1, LuaHighlightingData.SEMICOLON, LuaTypes.SEMI)
            fillMap(ourMap1, LuaHighlightingData.COMMA, LuaTypes.COMMA)
            fillMap(ourMap1, LuaHighlightingData.OPERATORS, LuaTypes.BINARY_OP, LuaTypes.UNARY_OP)
            fillMap(ourMap1, LuaHighlightingData.BRACKETS, LuaTypes.LBRACK, LuaTypes.RBRACK)
            fillMap(ourMap1, LuaHighlightingData.BRACES, LuaTypes.LCURLY, LuaTypes.RCURLY)
            fillMap(ourMap1, LuaHighlightingData.PARENTHESES, LuaTypes.LPAREN, LuaTypes.RPAREN)
            fillMap(ourMap1, LuaHighlightingData.DOT, LuaTypes.DOT)
            fillMap(ourMap1, LuaHighlightingData.LINE_COMMENT, LuaTypes.SHEBANG)
            fillMap(ourMap1, LuaHighlightingData.DOC_COMMENT, LuaTypes.SHEBANG_CONTENT)
            fillMap(ourMap1, LuaHighlightingData.LINE_COMMENT, LuaTypes.SHORT_COMMENT, LuaTypes.BLOCK_COMMENT)
            fillMap(ourMap1, LuaHighlightingData.DOC_COMMENT, LuaTypes.REGION, LuaTypes.ENDREGION)
            fillMap(ourMap1, LuaHighlightingData.NUMBER, LuaTypes.NUMBER)
            fillMap(ourMap1, LuaHighlightingData.STRING, LuaTypes.STRING)
            fillMap(ourMap1, PRIMITIVE_TYPE_SET, LuaHighlightingData.PRIMITIVE_TYPE)

            fillMap(ourMap1, LuaHighlightingData.REGION_HEADER, LuaRegionTypes.REGION_START)
            fillMap(ourMap1, LuaHighlightingData.REGION_DESC, LuaRegionTypes.REGION_DESC)
            fillMap(ourMap1, LuaHighlightingData.REGION_HEADER, LuaRegionTypes.REGION_END)
        }
    }
}
