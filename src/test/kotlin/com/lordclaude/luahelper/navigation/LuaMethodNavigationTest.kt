package com.lordclaude.luahelper.navigation

import com.intellij.codeInsight.daemon.LineMarkerInfo
import com.intellij.codeInsight.navigation.actions.GotoDeclarationOrUsageHandler2
import com.intellij.codeInsight.highlighting.ReadWriteAccessDetector.Access
import com.intellij.find.findUsages.FindUsagesOptions
import com.intellij.icons.AllIcons
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.*
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.LocalSearchScope
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.openapi.application.ApplicationManager
import com.intellij.util.concurrency.AppExecutorUtil
import java.util.concurrent.Callable
import com.intellij.usageView.UsageInfo
import com.intellij.util.Processor
import com.intellij.util.ui.UIUtil
import com.lordclaude.luahelper.lang.LuaFileType
import com.lordclaude.luahelper.psi.LuaClassMethodDef
import com.lordclaude.luahelper.psi.LuaIndexExpr
import java.io.File
import javax.swing.JList

class LuaMethodNavigationTest : BasePlatformTestCase() {
    private fun declaration(): PsiElement {
        myFixture.configureByText(LuaFileType.INSTANCE, "function Shop:On<caret>Init() end")
        return PsiTreeUtil.findChildOfType(myFixture.file, LuaClassMethodDef::class.java)!!.classMethodName.id!!
    }

    fun testLspBridgeOpensNativeUsagesWithoutNavigatingOnHover() {
        val leaf = declaration()
        val targets = LuaClassMethodGotoDeclarationHandler().getGotoDeclarationTargets(leaf, leaf.textOffset, myFixture.editor)!!
        assertEquals(1, targets.size)
        assertTrue(targets.single() is LuaMethodUsagesTarget)
        assertNull(targets.single().containingFile)
        assertEquals(GotoDeclarationOrUsageHandler2.GTDUOutcome.GTD,
            GotoDeclarationOrUsageHandler2.testGTDUOutcomeInNonBlockingReadAction(myFixture.editor, myFixture.file, leaf.textOffset))
        val factory = LuaClassMethodFindUsagesHandlerFactory()
        assertNotNull(factory.createFindUsagesHandler(leaf.parent.parent, true))
    }

    private fun files(sources: Map<String, String>): Map<String, VirtualFile> {
        val root = FileUtil.createTempDirectory("luahelper-emmy-", "", true)
        val files = sources.mapValues { (name, text) ->
            val io = File(root, name + ".lua").apply { writeText(text.trimIndent()) }
            LocalFileSystem.getInstance().refreshAndFindFileByIoFile(io)!!
        }
        val index = project.getService(LuaOverrideIndex::class.java)
        val first = files.values.first()
        index.ensureFileIndexed(first, sources.values.first().trimIndent())
        index.ensureScannedSynchronously()
        PlatformTestUtil.waitWithEventsDispatching("Lua methods indexed", {
            sources.keys.all { name -> index.findMethodOrSuperDefinitions(name, "OnInit").isNotEmpty() }
        }, 15)
        return files
    }

    private fun psi(vf: VirtualFile) = PsiManager.getInstance(project).findFile(vf)!!
    private fun method(vf: VirtualFile): LuaClassMethodDef =
        PsiTreeUtil.findChildrenOfType(psi(vf), LuaClassMethodDef::class.java).first { it.name == "OnInit" }

    fun testLeafUsagesMatchEmmyAncestorsAndTheirCallsWithoutSiblingDefinitions() {
        val sources = mapOf(
            "Base" to "function Base:OnInit()\nend",
            "Shop" to "---@class Shop : Base\nfunction Shop:OnInit()\n    base.OnInit(self)\nend",
            "Sibling" to "---@class Sibling : Base\nfunction Sibling:OnInit()\n    base.OnInit(self)\n    self:OnInit()\nend",
            "Other" to "function Other:OnInit() end\nOther:OnInit()"
        )
        val files = files(sources)
        val index = project.getService(LuaOverrideIndex::class.java)
        val found = ArrayList<LuaOverrideIndex.UsageLocation>()
        index.findMethodUsages("Shop", "OnInit", files.getValue("Shop").path, 1) { found.add(it); true }
        assertEquals(setOf("Base.lua"), found.filter { it.isDefinition }.map { File(it.filePath).name }.toSet())
        assertEquals(setOf("Shop.lua" to 2, "Sibling.lua" to 2),
            found.filter { !it.isDefinition }.map { File(it.filePath).name to it.line }.toSet())
        assertEquals(3, found.size)
        val baseUsages = ArrayList<LuaOverrideIndex.UsageLocation>()
        index.findMethodUsages("Base", "OnInit", files.getValue("Base").path, 0) { baseUsages.add(it); true }
        assertEquals(setOf("Shop.lua", "Sibling.lua"), baseUsages.filter { it.isDefinition }.map { File(it.filePath).name }.toSet())
        assertEquals(5, baseUsages.size)
    }

    fun testMarkerDirectionsAreIndependentAndTargetsRespectDirection() {
        val files = files(mapOf("Base" to "function Base:OnInit() end",
            "Middle" to "---@class Middle : Base\n--- method docs\nfunction Middle:OnInit() end",
            "Leaf" to "---@class Leaf : Middle\nfunction Leaf:OnInit() end",
            "Sibling" to "---@class Sibling : Base\nfunction Sibling:OnInit() end"))
        val mid = method(files.getValue("Middle"))
        val markers = ArrayList<LineMarkerInfo<*>>()
        LuaOverrideLineMarkerProvider().collectSlowLineMarkers(listOf(mid.classMethodName.id!!), markers)
        assertEquals(2, markers.size)
        assertEquals(setOf(AllIcons.Gutter.OverridingMethod, AllIcons.Gutter.OverridenMethod), markers.map { it.icon }.toSet())
        assertTrue(markers.any { it.lineMarkerTooltip == "Overrides function in Base" })
        val index = project.getService(LuaOverrideIndex::class.java)
        assertEquals(listOf("Middle"), index.findSuperMethods("Leaf", "OnInit").map { it.className })
        assertEquals(listOf("Leaf"), index.findSubMethods("Middle", "OnInit").map { it.className })
        val popup = LuaOverrideLineMarkerProvider.createOverridingNavigator(project, "Base", "OnInit", files.getValue("Base").path)
            .createPopup(project, "Choose Overriding Method of OnInit")!!
        try {
            val list = UIUtil.findComponentOfType(popup.content, JList::class.java)!!
            assertEquals(3, list.model.size)
            assertFalse("Rider 2026 rejects raw PSI popup models", list.model.getElementAt(0) is PsiElement)
        } finally { popup.dispose() }
    }

    fun testNativeHandlerProvidesPrimaryAncestorsReferencesHighlightsAndScopeFiltering() {
        val files = files(mapOf("Base" to "function Base:OnInit() end",
            "Shop" to "---@class Shop : Base\nfunction Shop:OnInit()\n    base.OnInit(self)\nend"))
        val method = method(files.getValue("Shop"))
        val handler = LuaClassMethodFindUsagesHandlerFactory().createFindUsagesHandler(method, false)!!
        assertEquals(listOf("Shop:OnInit", "Base:OnInit"), handler.primaryElements.map { (it as LuaClassMethodDef).classMethodName.text })
        val options = FindUsagesOptions(project).apply { searchScope = GlobalSearchScope.filesScope(project, files.values); isUsages = true }
        val usages = ArrayList<UsageInfo>()
        assertTrue(handler.processElementUsages(method, Processor { usages.add(it); true }, options))
        assertEquals(2, usages.size)
        val detector = LuaMethodReadWriteAccessDetector()
        val call = usages.single { it.element is LuaIndexExpr }
        val definition = usages.single { it.element is LuaClassMethodDef }
        assertEquals(Access.Read, detector.getReferenceAccess(method, call.reference!!))
        assertEquals(Access.ReadWrite, detector.getReferenceAccess(method, definition.reference!!))
        assertNotNull(LuaMethodUsageTypeProvider().getUsageType(call.element!!))
        assertNotNull(call.reference!!.resolve())
        val highlights = handler.findReferencesToHighlight(method, LocalSearchScope(method.containingFile))
        assertEquals(1, highlights.size)
        assertEquals("OnInit", highlights.single().rangeInElement.substring(highlights.single().element.text))
        options.searchScope = GlobalSearchScope.fileScope(psi(files.getValue("Base")))
        val scoped = ArrayList<UsageInfo>()
        handler.processElementUsages(method, Processor { scoped.add(it); true }, options)
        assertEquals(1, scoped.size)
        assertEquals("Base.lua", scoped.single().element!!.containingFile.name)
    }

    fun testOnlyRealPsiReferencesCountNotCommentsStringsOrUnresolvedSameNames() {
        val files = files(mapOf("Base" to "function Base:OnInit() end", "Shop" to """
            ---@class Shop : Base
            function Shop:OnInit()
                base.OnInit(self)
                local example = "base.OnInit(self)"
                -- base.OnInit(self)
                --[=[ base.OnInit(self) ]=]
                local multiline = [=[
            base.OnInit(self)
            ]=]
                unknown:OnInit()
                local callback = self.OnInit
            end
        """))
        val found = ArrayList<LuaOverrideIndex.UsageLocation>()
        val index = project.getService(LuaOverrideIndex::class.java)
        val parsed = LuaOverrideIndex.parseFileContent(files.getValue("Shop").path, File(files.getValue("Shop").path).readText())
        assertEquals(parsed.toString(), listOf("Shop"), parsed.methods.map { it.className })
        assertEquals(parsed.toString(), setOf("Base"), parsed.parents["Shop"])
        assertEquals(index.findRelatedMethods("Base", "OnInit").toString(), 2, index.findRelatedMethods("Base", "OnInit").size)
        index.findMethodUsages("Base", "OnInit", files.getValue("Base").path, 0) { found.add(it); true }
        assertEquals(found.toString(), 1, found.count { it.isDefinition })
        assertEquals(2, found.count { !it.isDefinition })
    }

    fun testBackgroundUsagesHoldReadAccessForRiderSolutionScope() {
        val files = files(mapOf("Base" to "function Base:OnInit() end",
            "Shop" to "---@class Shop : Base\nfunction Shop:OnInit()\n base.OnInit(self)\nend"))
        val declaration = method(files.getValue("Shop"))
        val handler = LuaClassMethodFindUsagesHandlerFactory().createFindUsagesHandler(declaration, false)!!
        val solutionScope = object : GlobalSearchScope(project) {
            override fun contains(file: VirtualFile): Boolean {
                check(ApplicationManager.getApplication().isReadAccessAllowed) { "RiderSolutionScope requires read access" }
                return file in files.values
            }
            override fun isSearchInModuleContent(module: com.intellij.openapi.module.Module) = true
            override fun isSearchInLibraries() = false
        }
        val options = FindUsagesOptions(project).apply { searchScope = solutionScope; isUsages = true }
        val usages = ArrayList<UsageInfo>()
        val future = AppExecutorUtil.getAppExecutorService().submit(Callable {
            check(!ApplicationManager.getApplication().isReadAccessAllowed)
            handler.processElementUsages(declaration, Processor { usages.add(it); true }, options)
        })
        PlatformTestUtil.waitWithEventsDispatching("Background usage search", { future.isDone }, 20)
        assertTrue(future.get())
        assertEquals(2, usages.size)
    }
}
