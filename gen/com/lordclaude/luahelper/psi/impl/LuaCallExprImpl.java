// This is a generated file. Not intended for manual editing.
package com.lordclaude.luahelper.psi.impl;

import java.util.List;
import org.jetbrains.annotations.*;
import com.intellij.lang.ASTNode;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.util.PsiTreeUtil;
import static com.lordclaude.luahelper.psi.LuaTypes.*;
import com.lordclaude.luahelper.psi.*;

public class LuaCallExprImpl extends LuaExprImpl implements LuaCallExpr {

  public LuaCallExprImpl(@NotNull ASTNode node) {
    super(node);
  }

  @Override
  public void accept(@NotNull LuaVisitor visitor) {
    visitor.visitCallExpr(this);
  }

  @Override
  public void accept(@NotNull PsiElementVisitor visitor) {
    if (visitor instanceof LuaVisitor) accept((LuaVisitor)visitor);
    else super.accept(visitor);
  }

  @Override
  @NotNull
  public LuaArgs getArgs() {
    return findNotNullChildByClass(LuaArgs.class);
  }

  @Override
  @NotNull
  public LuaExpr getExpr() {
    return findNotNullChildByClass(LuaExpr.class);
  }

}
