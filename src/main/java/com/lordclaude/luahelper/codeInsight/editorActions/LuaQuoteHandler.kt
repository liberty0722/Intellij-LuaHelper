package com.lordclaude.luahelper.codeInsight.editorActions

import com.intellij.codeInsight.editorActions.SimpleTokenSetQuoteHandler
import com.intellij.psi.tree.TokenSet
import com.lordclaude.luahelper.psi.LuaTypes

class LuaQuoteHandler : SimpleTokenSetQuoteHandler(TokenSet.create(LuaTypes.STRING))
