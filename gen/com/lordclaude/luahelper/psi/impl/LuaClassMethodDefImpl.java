// This is a generated file. Not intended for manual editing.
package com.lordclaude.luahelper.psi.impl;

import java.util.List;
import org.jetbrains.annotations.*;
import com.intellij.lang.ASTNode;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.util.IncorrectOperationException;
import static com.lordclaude.luahelper.psi.LuaTypes.*;
import com.intellij.extapi.psi.ASTWrapperPsiElement;
import com.lordclaude.luahelper.psi.*;

public class LuaClassMethodDefImpl extends ASTWrapperPsiElement implements LuaClassMethodDef {

  public LuaClassMethodDefImpl(@NotNull ASTNode node) {
    super(node);
  }

  public void accept(@NotNull LuaVisitor visitor) {
    visitor.visitClassMethodDef(this);
  }

  @Override
  public void accept(@NotNull PsiElementVisitor visitor) {
    if (visitor instanceof LuaVisitor) accept((LuaVisitor)visitor);
    else super.accept(visitor);
  }

  @Override
  @NotNull
  public LuaClassMethodName getClassMethodName() {
    return findNotNullChildByClass(LuaClassMethodName.class);
  }

  @Override
  @Nullable
  public LuaFuncBody getFuncBody() {
    return findChildByClass(LuaFuncBody.class);
  }

  @Override
  @Nullable
  public PsiElement getNameIdentifier() {
    return getClassMethodName().getId();
  }

  @Override
  @Nullable
  public String getName() {
    PsiElement id = getNameIdentifier();
    return id != null ? id.getText() : null;
  }

  @Override
  public PsiElement setName(@NotNull String name) throws IncorrectOperationException {
    throw new IncorrectOperationException("Rename is handled via LSP");
  }

  @Override
  public int getTextOffset() {
    PsiElement id = getNameIdentifier();
    return id != null ? id.getTextOffset() : super.getTextOffset();
  }

}
