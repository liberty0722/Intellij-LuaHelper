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

public class LuaIfStatImpl extends LuaStatementImpl implements LuaIfStat {

  public LuaIfStatImpl(@NotNull ASTNode node) {
    super(node);
  }

  @Override
  public void accept(@NotNull LuaVisitor visitor) {
    visitor.visitIfStat(this);
  }

  @Override
  public void accept(@NotNull PsiElementVisitor visitor) {
    if (visitor instanceof LuaVisitor) accept((LuaVisitor)visitor);
    else super.accept(visitor);
  }

  @Override
  @Nullable
  public LuaElseClause getElseClause() {
    return findChildByClass(LuaElseClause.class);
  }

  @Override
  @NotNull
  public List<LuaElseifClause> getElseifClauseList() {
    return PsiTreeUtil.getChildrenOfTypeAsList(this, LuaElseifClause.class);
  }

  @Override
  @Nullable
  public LuaExpr getExpr() {
    return findChildByClass(LuaExpr.class);
  }

}
