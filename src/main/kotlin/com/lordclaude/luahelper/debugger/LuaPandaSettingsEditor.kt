package com.lordclaude.luahelper.debugger

import com.intellij.openapi.options.SettingsEditor
import com.intellij.openapi.project.Project
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import javax.swing.JComponent
import javax.swing.JPanel

class LuaPandaSettingsEditor(private val project: Project) : SettingsEditor<LuaPandaConfiguration>() {

    private val hostField = JBTextField("127.0.0.1")
    private val portField = JBTextField("8818")
    private val stopOnEntryCheckbox = JBCheckBox("Stop on Entry", true)
    private val useCHookCheckbox = JBCheckBox("Use C Hook", false)

    override fun createEditor(): JComponent {
        return FormBuilder.createFormBuilder()
            .addLabeledComponent("Host:", hostField)
            .addLabeledComponent("Port:", portField)
            .addComponent(stopOnEntryCheckbox)
            .addComponent(useCHookCheckbox)
            .addComponentFillVertically(JPanel(), 0)
            .getPanel()
    }

    override fun resetEditorFrom(config: LuaPandaConfiguration) {
        hostField.text = config.host
        portField.text = config.port.toString()
        stopOnEntryCheckbox.isSelected = config.stopOnEntry
        useCHookCheckbox.isSelected = config.useCHook
    }

    override fun applyEditorTo(config: LuaPandaConfiguration) {
        config.host = hostField.text
        config.port = portField.text.toIntOrNull() ?: 8818
        config.stopOnEntry = stopOnEntryCheckbox.isSelected
        config.useCHook = useCHookCheckbox.isSelected
    }
}
