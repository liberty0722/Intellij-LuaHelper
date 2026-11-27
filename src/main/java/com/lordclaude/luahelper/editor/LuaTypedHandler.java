package com.lordclaude.luahelper.editor;

import com.intellij.codeInsight.editorActions.TypedHandlerDelegate;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.lordclaude.luahelper.lang.LuaLanguage;
import com.lordclaude.luahelper.psi.*;
import org.jetbrains.annotations.NotNull;

public class LuaTypedHandler extends TypedHandlerDelegate {

    @Override
    public @NotNull Result charTyped(char c, @NotNull Project project, @NotNull Editor editor, @NotNull PsiFile file) {
        if (!file.getLanguage().is(LuaLanguage.INSTANCE)) {
            return Result.CONTINUE;
        }

        if (c != 'd' && c != 'l') {
            return Result.CONTINUE;
        }

        Document document = editor.getDocument();
        int caretOffset = editor.getCaretModel().getOffset();

        if (caretOffset < 3) {
            return Result.CONTINUE;
        }

        PsiDocumentManager psiDocManager = PsiDocumentManager.getInstance(project);
        psiDocManager.commitDocument(document);

        int currentLine = document.getLineNumber(caretOffset);
        int lineStartOffset = document.getLineStartOffset(currentLine);
        String lineText = document.getText(new TextRange(lineStartOffset, caretOffset));

        String trimmedLine = lineText.trim();
        String keyword = null;
        if (trimmedLine.equals("end")) {
            keyword = "end";
        } else if (trimmedLine.equals("until")) {
            keyword = "until";
        }

        if (keyword == null) {
            return Result.CONTINUE;
        }

        PsiElement element = file.findElementAt(caretOffset - 1);
        if (element == null) {
            return Result.CONTINUE;
        }

        String targetIndent = findMatchingBlockIndent(element);
        if (targetIndent != null) {
            String currentIndent = lineText.substring(0, lineText.indexOf(keyword));

            if (!currentIndent.equals(targetIndent)) {
                int lineEndOffset = document.getLineEndOffset(currentLine);
                String afterKeyword = document.getText(new TextRange(caretOffset, lineEndOffset));

                document.replaceString(lineStartOffset, lineEndOffset, targetIndent + keyword + afterKeyword);

                editor.getCaretModel().moveToOffset(lineStartOffset + targetIndent.length() + keyword.length());
            }
        }

        return Result.CONTINUE;
    }

    private String findMatchingBlockIndent(PsiElement endElement) {
        PsiElement current = endElement.getParent();
        int maxIterations = 50;
        int iterations = 0;

        while (current != null && iterations++ < maxIterations) {
            if (current instanceof LuaDoStat ||
                    current instanceof LuaIfStat ||
                    current instanceof LuaWhileStat ||
                    current instanceof LuaForAStat ||
                    current instanceof LuaForBStat ||
                    current instanceof LuaRepeatStat ||
                    current instanceof LuaFuncDef ||
                    current instanceof LuaLocalFuncDef ||
                    current instanceof LuaClassMethodDef) {

                PsiElement statement = current;
                PsiElement parent = current.getParent();

                while (parent != null && !(parent instanceof LuaPsiFile) && !(parent instanceof LuaBlock)) {
                    if (parent instanceof LuaExprStat ||
                            parent instanceof LuaLocalDef ||
                            parent instanceof LuaAssignStat) {
                        statement = parent;
                    }
                    parent = parent.getParent();
                }

                int startOffset = statement.getTextRange().getStartOffset();
                Document document = PsiDocumentManager.getInstance(current.getProject())
                        .getDocument(current.getContainingFile());
                if (document != null) {
                    int lineNumber = document.getLineNumber(startOffset);
                    int lineStartOffset = document.getLineStartOffset(lineNumber);
                    String lineText = document.getText(new TextRange(lineStartOffset, startOffset));

                    StringBuilder indent = new StringBuilder();
                    for (char c : lineText.toCharArray()) {
                        if (c == ' ' || c == '\t') {
                            indent.append(c);
                        } else {
                            break;
                        }
                    }
                    return indent.toString();
                }
            }

            current = current.getParent();
        }

        return null;
    }
}
