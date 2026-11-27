package com.lordclaude.luahelper.settings;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.util.xmlb.XmlSerializerUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

@State(
    name = "LuaHelperSettings",
    storages = @Storage("luahelper.xml")
)
public class LuaHelperSettings implements PersistentStateComponent<LuaHelperSettings> {

    // === Color settings ===
    public boolean colorsEnable = true;
    public String globalFieldColor = "#ee9d28";
    public String globalFunColor = "#ee9d28";
    public String annotateTypeColor = "#569CD6";

    // === Highlighting mode ===
    // true = use VSCode Rider Melon Dark colors; false = follow IDE Color Scheme
    public boolean useVSCodeHighlighting = false;

    // === Base settings ===
    public String requirePathSeparator = ".";
    // Lua script root path (absolute or relative to project root)
    // e.g. "Content/Script" or "T:/R6Game/Content/Script"
    public String luaScriptRoot = "";
    public List<String> ignoreFileOrDir = new ArrayList<>();
    public List<String> ignoreFileOrDirError = new ArrayList<>();
    public int referenceMaxNum = 3000;
    public boolean referenceIncludeDefine = true;

    // === Format settings ===
    public int formatColumnLimit = 120;
    public int formatIndentWidth = 4;
    public boolean formatUseTab = false;
    public int formatTabWidth = 4;
    public int formatContinuationIndentWidth = 4;
    public boolean formatKeepSimpleFunctionOneLine = false;
    public int formatSpacesBeforeCall = 1;
    public boolean formatKeepSimpleControlBlockOneLine = false;
    public boolean formatAlignArgs = false;
    public boolean formatBreakAfterFunctioncallLp = false;
    public boolean formatBreakBeforeFunctioncallRp = false;
    public boolean formatAlignParameter = false;
    public boolean formatChopDownParameter = false;
    public boolean formatBreakAfterFunctiondefLp = false;
    public boolean formatBreakBeforeFunctiondefRp = false;
    public boolean formatAlignTableField = true;
    public boolean formatBreakAfterTableLb = false;
    public boolean formatBreakBeforeTableRb = false;
    public boolean formatChopDownTable = false;
    public boolean formatChopDownKvTable = true;
    public String formatTableSep = ",";
    public boolean formatExtraSepAtTableEnd = false;
    public boolean formatBreakAfterOperator = true;
    public boolean formatDoubleQuoteToSingleQuote = false;
    public boolean formatSingleQuoteToDoubleQuote = false;
    public boolean formatSpacesInsideFunctiondefParens = false;
    public boolean formatSpacesInsideFunctioncallParens = false;
    public boolean formatSpacesInsideTableBraces = false;
    public boolean formatSpacesAroundEqualsInField = true;
    public int formatLineBreaksAfterFunctionBody = 1;

    // === Diagnostic/Warning settings ===
    public boolean warnAllEnable = true;
    public boolean warnCheckSyntax = true;
    public boolean warnCheckNoDefine = false;
    public boolean warnCheckAfterDefine = false;
    public boolean warnCheckLocalNoUse = false;
    public boolean warnCheckTableDuplicateKey = true;
    public boolean warnCheckReferNoFile = false;
    public boolean warnCheckAssignParamNum = true;
    public boolean warnCheckLocalDefineParamNum = true;
    public boolean warnCheckGotoLabel = true;
    public boolean warnCheckFuncParam = false;
    public boolean warnCheckImportModuleVar = false;
    public boolean warnCheckIfNotVar = false;
    public boolean warnCheckFunctionDuplicateParam = true;
    public boolean warnCheckBinaryExpressionDuplicate = false;
    public boolean warnCheckErrorOrAlwaysTrue = false;
    public boolean warnCheckErrorAndAlwaysFalse = false;
    public boolean warnCheckNoUseAssign = false;
    public boolean warnCheckAnnotateType = true;
    public boolean warnCheckDuplicateIf = true;
    public boolean warnCheckSelfAssign = false;
    public boolean warnCheckFloatEq = false;

    public static LuaHelperSettings getInstance() {
        return ApplicationManager.getApplication().getService(LuaHelperSettings.class);
    }

    @Override
    public @Nullable LuaHelperSettings getState() {
        return this;
    }

    @Override
    public void loadState(@NotNull LuaHelperSettings state) {
        XmlSerializerUtil.copyBean(state, this);
    }
}
