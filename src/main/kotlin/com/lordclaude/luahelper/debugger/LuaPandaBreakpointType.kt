package com.lordclaude.luahelper.debugger

import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiManager
import com.intellij.psi.tree.TokenSet
import com.intellij.util.text.CharArrayUtil.isEmptyOrSpaces
import com.intellij.xdebugger.breakpoints.XLineBreakpointTypeBase
import com.lordclaude.luahelper.lang.LuaFileType
import com.lordclaude.luahelper.lang.LuaParserDefinition
import com.lordclaude.luahelper.psi.LuaTypes

class LuaPandaBreakpointType : XLineBreakpointTypeBase(ID, NAME, null) {

    override fun canPutAt(file: VirtualFile, line: Int, project: Project): Boolean {
        if (file.fileType !== LuaFileType.INSTANCE) return false

        val psiFile = PsiManager.getInstance(project).findFile(file) ?: return false
        val doc = FileDocumentManager.getInstance().getDocument(file) ?: return false
        if (line >= doc.lineCount) return false

        val lineStartOffset = doc.getLineStartOffset(line)
        val lineEndOffset = doc.getLineEndOffset(line)
        if (isEmptyOrSpaces(doc.charsSequence, lineStartOffset, lineEndOffset)) return false

        return generateSequence(psiFile.findElementAt(lineStartOffset)) { it.nextSibling }
            .takeWhile { it.textOffset < lineEndOffset }
            .map { it.node.elementType }
            .none {
                LuaParserDefinition.COMMENTS.contains(it) || INVALID_BREAKPOINT_ELEMENTS.contains(it)
            }
    }

    companion object {
        private const val ID = "lua-panda-line"
        private const val NAME = "lua-panda-line-breakpoint"

        private val INVALID_BREAKPOINT_ELEMENTS = TokenSet.create(
            LuaTypes.LCURLY, LuaTypes.RCURLY,
            LuaTypes.LPAREN, LuaTypes.RPAREN,
            LuaTypes.LBRACK, LuaTypes.RBRACK
        )
    }
}
