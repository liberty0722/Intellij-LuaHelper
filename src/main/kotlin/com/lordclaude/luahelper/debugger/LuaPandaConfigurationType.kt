package com.lordclaude.luahelper.debugger

import com.intellij.execution.configurations.ConfigurationFactory
import com.intellij.execution.configurations.ConfigurationType
import com.intellij.execution.configurations.RunConfiguration
import com.intellij.execution.configurations.RunProfileState
import com.intellij.execution.configurations.CommandLineState
import com.intellij.execution.process.ProcessHandler
import com.intellij.execution.process.NopProcessHandler
import com.intellij.execution.Executor
import com.intellij.execution.runners.ExecutionEnvironment
import com.intellij.execution.runners.RunConfigurationWithSuppressedDefaultRunAction
import com.intellij.openapi.module.Module
import com.intellij.openapi.options.SettingsEditor
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.JDOMExternalizerUtil
import com.intellij.execution.configuration.AbstractRunConfiguration
import com.intellij.execution.BeforeRunTask
import com.intellij.openapi.util.Key
import com.lordclaude.luahelper.lang.LuaIcons
import org.jdom.Element
import javax.swing.*

class LuaPandaConfigurationType : ConfigurationType {
    override fun getIcon(): Icon = LuaIcons.FILE
    override fun getConfigurationTypeDescription(): String = "LuaPanda Debugger"
    override fun getId(): String = "lua.luapanda.debugger"
    override fun getDisplayName(): String = "LuaPanda Debugger"
    override fun getConfigurationFactories(): Array<ConfigurationFactory> {
        return arrayOf(LuaPandaConfigurationFactory(this))
    }
}

class LuaPandaConfigurationFactory(type: LuaPandaConfigurationType) : ConfigurationFactory(type) {

    companion object {
        private const val DEFAULT_NAME = "Lua Debugger(run first for attach)"
    }

    override fun createTemplateConfiguration(project: Project): RunConfiguration {
        return LuaPandaConfiguration(project, this).apply {
            name = DEFAULT_NAME
        }
    }

    override fun getName(): String = DEFAULT_NAME

    override fun configureBeforeRunTaskDefaults(providerID: Key<out BeforeRunTask<*>>?, task: BeforeRunTask<*>?) {
        if ("Make" == providerID?.toString()) task?.isEnabled = false
    }

    override fun getId(): String = "LuaPandaDebugger"
}

class LuaPandaConfiguration(project: Project, factory: LuaPandaConfigurationFactory) :
    AbstractRunConfiguration(project, factory), RunConfigurationWithSuppressedDefaultRunAction {

    var host = "127.0.0.1"
    var port = 8818
    var stopOnEntry = true
    var useCHook = false

    override fun getConfigurationEditor(): SettingsEditor<out RunConfiguration> {
        return LuaPandaSettingsEditor(project)
    }

    override fun getState(executor: Executor, environment: ExecutionEnvironment): RunProfileState {
        return object : CommandLineState(environment) {
            override fun startProcess(): ProcessHandler {
                return NopProcessHandler()
            }
        }
    }

    override fun getValidModules(): Collection<Module> = emptyList()

    override fun writeExternal(element: Element) {
        super.writeExternal(element)
        JDOMExternalizerUtil.writeField(element, "HOST", host)
        JDOMExternalizerUtil.writeField(element, "PORT", port.toString())
        JDOMExternalizerUtil.writeField(element, "STOP_ON_ENTRY", stopOnEntry.toString())
        JDOMExternalizerUtil.writeField(element, "USE_CHOOK", useCHook.toString())
    }

    override fun readExternal(element: Element) {
        super.readExternal(element)
        JDOMExternalizerUtil.readField(element, "HOST")?.let { host = it }
        JDOMExternalizerUtil.readField(element, "PORT")?.let { port = it.toInt() }
        JDOMExternalizerUtil.readField(element, "STOP_ON_ENTRY")?.let { stopOnEntry = it.toBoolean() }
        JDOMExternalizerUtil.readField(element, "USE_CHOOK")?.let { useCHook = it.toBoolean() }
    }
}
