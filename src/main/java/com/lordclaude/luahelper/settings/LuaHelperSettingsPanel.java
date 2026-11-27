package com.lordclaude.luahelper.settings;

import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.SearchableConfigurable;
import com.intellij.openapi.util.NlsContexts;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;

public class LuaHelperSettingsPanel implements SearchableConfigurable, Configurable.NoScroll {

    private JBCheckBox colorsEnable;
    private JBCheckBox useVSCodeHighlighting;
    private JBTextField globalFieldColor;
    private JBTextField globalFunColor;
    private JBTextField annotateTypeColor;
    private JBTextField requirePathSeparator;
    private JBTextField luaScriptRoot;
    private JBCheckBox warnAllEnable;
    private JBCheckBox warnCheckSyntax;
    private JBCheckBox warnCheckNoDefine;
    private JBCheckBox warnCheckLocalNoUse;
    private JBCheckBox warnCheckTableDuplicateKey;

    private final LuaHelperSettings settings = LuaHelperSettings.getInstance();

    @Override
    public @NotNull @NonNls String getId() {
        return "LuaHelper.Settings";
    }

    @Override
    public @NlsContexts.ConfigurableName String getDisplayName() {
        return "LuaHelper Settings";
    }

    @Override
    public @Nullable JComponent createComponent() {
        colorsEnable = new JBCheckBox("Enable Global Variable Coloring", settings.colorsEnable);
        useVSCodeHighlighting = new JBCheckBox("Use VSCode Rider Melon Dark highlighting (override IDE Color Scheme)", settings.useVSCodeHighlighting);
        globalFieldColor = new JBTextField(settings.globalFieldColor);
        globalFunColor = new JBTextField(settings.globalFunColor);
        annotateTypeColor = new JBTextField(settings.annotateTypeColor);
        requirePathSeparator = new JBTextField(settings.requirePathSeparator);
        luaScriptRoot = new JBTextField(settings.luaScriptRoot);
        warnAllEnable = new JBCheckBox("Enable All Warnings", settings.warnAllEnable);
        warnCheckSyntax = new JBCheckBox("Check Syntax", settings.warnCheckSyntax);
        warnCheckNoDefine = new JBCheckBox("Check No Define", settings.warnCheckNoDefine);
        warnCheckLocalNoUse = new JBCheckBox("Check Local No Use", settings.warnCheckLocalNoUse);
        warnCheckTableDuplicateKey = new JBCheckBox("Check Table Duplicate Key", settings.warnCheckTableDuplicateKey);

        return FormBuilder.createFormBuilder()
                .addComponent(new JBLabel("<html><b>Color Settings</b></html>"))
                .addComponent(colorsEnable)
                .addComponent(useVSCodeHighlighting)
                .addLabeledComponent("Global Field Color:", globalFieldColor)
                .addLabeledComponent("Global Function Color:", globalFunColor)
                .addLabeledComponent("Annotate Type Color:", annotateTypeColor)
                .addSeparator()
                .addComponent(new JBLabel("<html><b>Base Settings</b></html>"))
                .addLabeledComponent("Require Path Separator:", requirePathSeparator)
                .addLabeledComponent("Lua Script Root (absolute or relative):", luaScriptRoot)
                .addComponent(new JBLabel("<html><i style='color:gray'>Multiple paths separated by semicolons. e.g. Content/Script;Content/Script2 (used for debugger path matching)</i></html>"))
                .addSeparator()
                .addComponent(new JBLabel("<html><b>Diagnostic Settings</b></html>"))
                .addComponent(warnAllEnable)
                .addComponent(warnCheckSyntax)
                .addComponent(warnCheckNoDefine)
                .addComponent(warnCheckLocalNoUse)
                .addComponent(warnCheckTableDuplicateKey)
                .addComponentFillVertically(new JPanel(), 0)
                .getPanel();
    }

    @Override
    public boolean isModified() {
        return settings.colorsEnable != colorsEnable.isSelected()
                || settings.useVSCodeHighlighting != useVSCodeHighlighting.isSelected()
                || !settings.globalFieldColor.equals(globalFieldColor.getText())
                || !settings.globalFunColor.equals(globalFunColor.getText())
                || !settings.annotateTypeColor.equals(annotateTypeColor.getText())
                || !settings.requirePathSeparator.equals(requirePathSeparator.getText())
                || !settings.luaScriptRoot.equals(luaScriptRoot.getText())
                || settings.warnAllEnable != warnAllEnable.isSelected()
                || settings.warnCheckSyntax != warnCheckSyntax.isSelected()
                || settings.warnCheckNoDefine != warnCheckNoDefine.isSelected()
                || settings.warnCheckLocalNoUse != warnCheckLocalNoUse.isSelected()
                || settings.warnCheckTableDuplicateKey != warnCheckTableDuplicateKey.isSelected();
    }

    @Override
    public void apply() {
        boolean highlightingChanged = settings.useVSCodeHighlighting != useVSCodeHighlighting.isSelected();
        settings.colorsEnable = colorsEnable.isSelected();
        settings.useVSCodeHighlighting = useVSCodeHighlighting.isSelected();
        settings.globalFieldColor = globalFieldColor.getText();
        settings.globalFunColor = globalFunColor.getText();
        settings.annotateTypeColor = annotateTypeColor.getText();
        settings.requirePathSeparator = requirePathSeparator.getText();
        settings.luaScriptRoot = luaScriptRoot.getText();
        settings.warnAllEnable = warnAllEnable.isSelected();
        settings.warnCheckSyntax = warnCheckSyntax.isSelected();
        settings.warnCheckNoDefine = warnCheckNoDefine.isSelected();
        settings.warnCheckLocalNoUse = warnCheckLocalNoUse.isSelected();
        settings.warnCheckTableDuplicateKey = warnCheckTableDuplicateKey.isSelected();
        if (highlightingChanged) {
            com.lordclaude.luahelper.highlighting.LuaHighlightingData.INSTANCE.applyColorMode();
        }
    }

    @Override
    public void reset() {
        colorsEnable.setSelected(settings.colorsEnable);
        useVSCodeHighlighting.setSelected(settings.useVSCodeHighlighting);
        globalFieldColor.setText(settings.globalFieldColor);
        globalFunColor.setText(settings.globalFunColor);
        annotateTypeColor.setText(settings.annotateTypeColor);
        requirePathSeparator.setText(settings.requirePathSeparator);
        luaScriptRoot.setText(settings.luaScriptRoot);
        warnAllEnable.setSelected(settings.warnAllEnable);
        warnCheckSyntax.setSelected(settings.warnCheckSyntax);
        warnCheckNoDefine.setSelected(settings.warnCheckNoDefine);
        warnCheckLocalNoUse.setSelected(settings.warnCheckLocalNoUse);
        warnCheckTableDuplicateKey.setSelected(settings.warnCheckTableDuplicateKey);
    }
}
