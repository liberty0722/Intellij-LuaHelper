package com.lordclaude.luahelper.editor;

import com.intellij.lang.Language;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.TokenType;
import com.intellij.psi.codeStyle.lineIndent.LineIndentProvider;
import com.intellij.psi.tree.IElementType;
import com.lordclaude.luahelper.lang.LuaLanguage;
import com.lordclaude.luahelper.psi.*;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public class LuaLineIndentProvider implements LineIndentProvider {

    @Override
    public @Nullable String getLineIndent(@NotNull Project project, @NotNull Editor editor, @Nullable Language language, int offset) {
        if (!isSuitableFor(language)) {
            return null;
        }

        PsiFile file = PsiDocumentManager.getInstance(project).getPsiFile(editor.getDocument());
        if (file == null) {
            return null;
        }

        return calculateIndent(project, editor, file, offset);
    }

    @Override
    public boolean isSuitableFor(@Nullable Language language) {
        return language instanceof LuaLanguage;
    }

    private @Nullable String calculateIndent(@NotNull Project project, @NotNull Editor editor, @NotNull PsiFile file, int offset) {
        Document document = editor.getDocument();

        if (offset == 0) {
            return "";
        }

        int lineNumber = document.getLineNumber(offset);
        if (lineNumber == 0) {
            return "";
        }

        String previousLineIndent = getPreviousLineIndent(document, lineNumber);

        PsiElement elementAtPrevLine = getLastMeaningfulElementInPreviousLine(file, document, lineNumber);

        if (elementAtPrevLine == null) {
            return previousLineIndent;
        }

        return calculateIndentBasedOnPreviousLine(editor, project, elementAtPrevLine, previousLineIndent);
    }

    private String getPreviousLineIndent(Document document, int currentLineNumber) {
        if (currentLineNumber <= 0) {
            return "";
        }

        int prevLineStartOffset = document.getLineStartOffset(currentLineNumber - 1);
        int prevLineEndOffset = document.getLineEndOffset(currentLineNumber - 1);
        String prevLineText = document.getText(new TextRange(prevLineStartOffset, prevLineEndOffset));

        StringBuilder indent = new StringBuilder();
        for (char c : prevLineText.toCharArray()) {
            if (c == ' ' || c == '\t') {
                indent.append(c);
            } else {
                break;
            }
        }
        return indent.toString();
    }

    private @Nullable PsiElement getLastMeaningfulElementInPreviousLine(PsiFile file, Document document, int currentLineNumber) {
        if (currentLineNumber <= 0) {
            return null;
        }

        int prevLineStartOffset = document.getLineStartOffset(currentLineNumber - 1);
        int prevLineEndOffset = document.getLineEndOffset(currentLineNumber - 1);

        for (int offset = prevLineEndOffset - 1; offset >= prevLineStartOffset; offset--) {
            PsiElement element = file.findElementAt(offset);
            if (element != null && !isWhitespaceOrComment(element)) {
                return element;
            }
        }

        return null;
    }

    private boolean isWhitespaceOrComment(PsiElement element) {
        IElementType elementType = element.getNode().getElementType();
        return
                elementType == LuaTypes.SHORT_COMMENT ||
                        elementType == LuaTypes.DOC_COMMENT ||
                        elementType == LuaTypes.BLOCK_COMMENT ||
                        elementType == TokenType.WHITE_SPACE;
    }

    private String calculateIndentBasedOnPreviousLine(Editor editor, Project project, PsiElement element, String baseIndent) {
        String indentUnit = getIndentUnit(editor, project);

        IElementType elementType = element.getNode().getElementType();

        if (elementType == LuaTypes.END || elementType == LuaTypes.UNTIL) {
            String blockIndent = findBlockBaseIndent(element);
            if (blockIndent != null) {
                return blockIndent;
            }
        }

        String tableIndent = calculateTableIndent(element, baseIndent, indentUnit);
        if (tableIndent != null) {
            return tableIndent;
        }

        PsiElement parent = element;
        while (parent != null) {
            if (shouldIncreaseIndent(parent)) {
                return baseIndent + indentUnit;
            }

            if (parent instanceof LuaBlock) {
                break;
            }

            parent = parent.getParent();
        }

        if (elementType == LuaTypes.DO ||
                elementType == LuaTypes.THEN ||
                elementType == LuaTypes.ELSE ||
                elementType == LuaTypes.ELSEIF ||
                elementType == LuaTypes.FUNCTION ||
                elementType == LuaTypes.LOCAL ||
                elementType == LuaTypes.REPEAT ||
                elementType == LuaTypes.LCURLY ||
                elementType == LuaTypes.LPAREN ||
                elementType == LuaTypes.AND ||
                elementType == LuaTypes.OR
        ) {
            return baseIndent + indentUnit;
        }
        return baseIndent;
    }

    private @Nullable String findBlockBaseIndent(PsiElement endElement) {
        PsiElement current = endElement;
        while (current != null) {
            if (current instanceof LuaDoStat ||
                    current instanceof LuaIfStat ||
                    current instanceof LuaWhileStat ||
                    current instanceof LuaForAStat ||
                    current instanceof LuaForBStat ||
                    current instanceof LuaRepeatStat ||
                    current instanceof LuaFuncDef ||
                    current instanceof LuaLocalFuncDef ||
                    current instanceof LuaClassMethodDef) {

                PsiElement parent = current.getParent();
                if (parent != null) {
                    while (parent instanceof LuaBlock) {
                        parent = parent.getParent();
                    }

                    if (parent != null) {
                        int startOffset = parent.getTextRange().getStartOffset();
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
                }

                return "";
            }

            current = current.getParent();
        }

        return null;
    }

    private boolean shouldIncreaseIndent(PsiElement element) {
        return element instanceof LuaIfStat ||
                element instanceof LuaWhileStat ||
                element instanceof LuaForAStat ||
                element instanceof LuaForBStat ||
                element instanceof LuaRepeatStat ||
                element instanceof LuaFuncBody ||
                element instanceof LuaDoStat;
    }

    private @Nullable String calculateTableIndent(PsiElement element, String baseIndent, String indentUnit) {
        IElementType elementType = element.getNode().getElementType();

        if (elementType == LuaTypes.LCURLY || elementType == LuaTypes.LPAREN) {
            return baseIndent + indentUnit;
        }

        if (elementType == LuaTypes.COMMA || elementType == LuaTypes.SEMI) {
            if (isDirectTableSeparator(element)) {
                return baseIndent;
            }
        }

        return null;
    }

    private boolean isDirectTableSeparator(PsiElement separator) {
        PsiElement current = separator.getParent();
        while (current != null) {
            if (current instanceof LuaTableExpr) {
                return true;
            }
            if (current instanceof LuaFuncBody ||
                    current instanceof LuaIfStat ||
                    current instanceof LuaWhileStat ||
                    current instanceof LuaForAStat ||
                    current instanceof LuaForBStat ||
                    current instanceof LuaRepeatStat ||
                    current instanceof LuaDoStat) {
                return false;
            }
            current = current.getParent();
        }
        return false;
    }

    private String getIndentUnit(Editor editor, Project project) {
        var settings = editor.getSettings();
        if (settings.isUseTabCharacter(project)) {
            return "\t";
        } else {
            int indentSize = settings.getTabSize(project);
            if (indentSize <= 0) {
                indentSize = settings.getTabSize(project);
            }
            return " ".repeat(Math.max(0, indentSize));
        }
    }
}
