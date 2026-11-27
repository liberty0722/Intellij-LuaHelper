package com.lordclaude.luahelper.editor;

import com.intellij.codeInsight.editorActions.enter.EnterHandlerDelegateAdapter;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.actionSystem.EditorActionHandler;
import com.intellij.openapi.util.Ref;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.lordclaude.luahelper.lang.LuaLanguage;
import com.lordclaude.luahelper.psi.*;
import org.jetbrains.annotations.NotNull;

public class LuaEnterHandlerDelegate extends EnterHandlerDelegateAdapter {

    @Override
    public Result preprocessEnter(@NotNull PsiFile file,
                                  @NotNull Editor editor,
                                  @NotNull Ref<Integer> caretOffset,
                                  @NotNull Ref<Integer> caretAdvance,
                                  @NotNull DataContext dataContext,
                                  EditorActionHandler originalHandler) {
        if (!file.getLanguage().is(LuaLanguage.INSTANCE)) {
            return Result.Continue;
        }

        int offset = caretOffset.get();
        if (offset <= 0) {
            return Result.Continue;
        }

        Document document = editor.getDocument();
        PsiDocumentManager psiDocManager = PsiDocumentManager.getInstance(file.getProject());
        psiDocManager.commitDocument(document);

        PsiElement element = file.findElementAt(offset - 1);
        if (element == null) {
            return Result.Continue;
        }

        if (isAfterEndKeyword(element, document, offset)) {
            String targetIndent = findMatchingBlockIndent(element);
            if (targetIndent != null) {
                int currentLine = document.getLineNumber(offset);
                int lineStartOffset = document.getLineStartOffset(currentLine);
                int lineEndOffset = document.getLineEndOffset(currentLine);

                String lineText = document.getText(new TextRange(lineStartOffset, lineEndOffset));

                String keyword = lineText.contains("end") ? "end" : "until";
                int keywordPos = lineText.indexOf(keyword);
                if (keywordPos >= 0) {
                    String afterKeyword = lineText.substring(keywordPos + keyword.length()).trim();

                    document.replaceString(lineStartOffset, lineEndOffset,
                            targetIndent + keyword + (afterKeyword.isEmpty() ? "" : " " + afterKeyword));

                    caretOffset.set(lineStartOffset + targetIndent.length() + keyword.length() +
                            (afterKeyword.isEmpty() ? 0 : 1 + afterKeyword.length()));
                }
            }
        }

        return Result.Continue;
    }

    private boolean isAfterEndKeyword(PsiElement element, Document document, int offset) {
        int currentLine = document.getLineNumber(offset);
        int lineStartOffset = document.getLineStartOffset(currentLine);
        String lineText = document.getText(new TextRange(lineStartOffset, offset)).trim();

        return lineText.equals("end") || lineText.equals("until");
    }

    private String findMatchingBlockIndent(PsiElement endElement) {
        PsiElement current = endElement.getParent();
        int maxIterations = 50;
        int iterations = 0;

        while (current != null && iterations++ < maxIterations) {
            if (current instanceof LuaStatement ||
                    current instanceof LuaFuncDef ||
                    current instanceof LuaLocalFuncDef ||
                    current instanceof LuaClassMethodDef ||
                    current instanceof LuaLocalDef
            ) {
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
