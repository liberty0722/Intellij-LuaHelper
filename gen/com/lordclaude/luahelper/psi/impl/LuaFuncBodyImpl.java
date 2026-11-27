// This is a generated file. Not intended for manual editing.
package com.lordclaude.luahelper.psi.impl;

import java.util.List;
import org.jetbrains.annotations.*;
import com.intellij.lang.ASTNode;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.util.PsiTreeUtil;
import static com.lordclaude.luahelper.psi.LuaTypes.*;
import com.intellij.extapi.psi.ASTWrapperPsiElement;
import com.lordclaude.luahelper.psi.*;

public class LuaFuncBodyImpl extends ASTWrapperPsiElement implements LuaFuncBody {

  public LuaFuncBodyImpl(@NotNull ASTNode node) {
    super(node);
  }

  public void accept(@NotNull LuaVisitor visitor) {
    visitor.visitFuncBody(this);
  }

  @Override
  public void accept(@NotNull PsiElementVisitor visitor) {
    if (visitor instanceof LuaVisitor) accept((LuaVisitor)visitor);
    else super.accept(visitor);
  }

  @Override
  @NotNull
  public List<LuaParamNameDef> getParamNameDefList() {
    return PsiTreeUtil.getChildrenOfTypeAsList(this, LuaParamNameDef.class);
  }

  @Override
  @Nullable
  public PsiElement getId() {
    return findChildByType(ID);
  }

}
