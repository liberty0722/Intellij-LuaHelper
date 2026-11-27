// This is a generated file. Not intended for manual editing.
package com.lordclaude.luahelper.psi;

import java.util.List;
import org.jetbrains.annotations.*;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiNameIdentifierOwner;

public interface LuaClassMethodDef extends LuaPsiElement, PsiNameIdentifierOwner {

  @NotNull
  LuaClassMethodName getClassMethodName();

  @Nullable
  LuaFuncBody getFuncBody();

}
