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

public class LuaBinaryExprImpl extends LuaExprImpl implements LuaBinaryExpr {

  public LuaBinaryExprImpl(@NotNull ASTNode node) {
    super(node);
  }

  @Override
  public void accept(@NotNull LuaVisitor visitor) {
    visitor.visitBinaryExpr(this);
  }

  @Override
  public void accept(@NotNull PsiElementVisitor visitor) {
    if (visitor instanceof LuaVisitor) accept((LuaVisitor)visitor);
    else super.accept(visitor);
  }

  @Override
  @NotNull
  public LuaBinaryOp getBinaryOp() {
    return findNotNullChildByClass(LuaBinaryOp.class);
  }

  @Override
  @Nullable
  public LuaExpr getExpr() {
    return findChildByClass(LuaExpr.class);
  }

}
