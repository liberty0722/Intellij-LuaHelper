package com.lordclaude.luahelper.navigation

import com.intellij.find.findUsages.FindUsagesOptions
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiElement
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.usageView.UsageInfo
import com.intellij.util.Processor
import com.intellij.util.concurrency.AppExecutorUtil
import com.intellij.util.ui.UIUtil
import com.lordclaude.luahelper.psi.LuaClassMethodDef
import com.lordclaude.luahelper.psi.LuaIndexExpr
import org.junit.Assume
import java.io.File
import java.util.concurrent.Callable
import javax.swing.JList

/** Opt-in local acceptance sample. Game files are copied to a disposable test directory, never edited. */
class LuaActivitySampleTest : BasePlatformTestCase() {
    fun testActivityMethodsProduceTheExpectedNativeUsageRows() {
        val sourcePath = System.getenv("LUAHELPER_SAMPLE_ROOT")
        Assume.assumeTrue("Set LUAHELPER_SAMPLE_ROOT to validate a local game sample", sourcePath != null)
        val source = File(sourcePath!!)
        val temp = FileUtil.createTempDirectory("luahelper-activity-", "", true)
        source.walkTopDown().filter { it.isFile && it.extension == "lua" }.forEach { original ->
            val destination = File(temp, original.relativeTo(source).path)
            destination.parentFile.mkdirs()
            original.copyTo(destination)
        }
        val lfs = LocalFileSystem.getInstance()
        val vfRoot = lfs.refreshAndFindFileByIoFile(temp)!!
        vfRoot.refresh(false, true)
        val shop = temp.walkTopDown().first { it.name == "ThemeActivity_SGradeShop.lua" }
        val base = temp.walkTopDown().first { it.name == "Activity_Base.lua" }
        val shopFile = lfs.refreshAndFindFileByIoFile(shop)!!
        val baseFile = lfs.refreshAndFindFileByIoFile(base)!!
        val index = project.getService(LuaOverrideIndex::class.java)
        // Register the root by a direct child to avoid inferring only the Shop/View subdirectory.
        val anchor = File(temp, "LuaHelperTestAnchor.lua").apply { writeText("local anchor = {}") }
        index.ensureFileIndexed(lfs.refreshAndFindFileByIoFile(anchor)!!, anchor.readText())
        index.ensureScannedSynchronously()
        PlatformTestUtil.waitWithEventsDispatching("Activity sample indexed", {
            index.findSubMethods("Activity_Base", "OnInit").size > 100
        }, 30)
        val scope = object : GlobalSearchScope(project) {
            override fun contains(file: VirtualFile): Boolean {
                check(ApplicationManager.getApplication().isReadAccessAllowed) { "Solution scope requires a read action" }
                return file.path.startsWith(vfRoot.path + "/")
            }
            override fun isSearchInModuleContent(module: com.intellij.openapi.module.Module) = true
            override fun isSearchInLibraries() = false
        }
        fun runSearch(file: VirtualFile): List<UsageInfo> {
            val psi = PsiManager.getInstance(project).findFile(file)!!
            val method = PsiTreeUtil.findChildrenOfType(psi, LuaClassMethodDef::class.java).first { it.name == "OnInit" }
            val handler = LuaClassMethodFindUsagesHandlerFactory().createFindUsagesHandler(method, false)!!
            val options = FindUsagesOptions(project).apply { searchScope = scope; isUsages = true }
            val result = ArrayList<UsageInfo>()
            val future = AppExecutorUtil.getAppExecutorService().submit(Callable {
                check(!ApplicationManager.getApplication().isReadAccessAllowed)
                handler.processElementUsages(method, Processor { result.add(it); true }, options)
            })
            PlatformTestUtil.waitWithEventsDispatching("Activity background usages", { future.isDone }, 60)
            assertTrue(future.get())
            return result
        }
        val fromShop = runSearch(shopFile)
        val fromBase = runSearch(baseFile)
        assertTrue("Expected 100+ parent-call rows from the leaf, got " + fromShop.size, fromShop.size > 100)
        assertTrue(fromShop.any { it.element is LuaClassMethodDef && it.element!!.containingFile.name == "Activity_Base.lua" })
        assertTrue(fromShop.any { it.element is LuaIndexExpr && it.element!!.containingFile.name == "ActivityCenter_HungerGames.lua" })
        assertTrue("Expected 100+ derived declarations", fromBase.count { it.element is LuaClassMethodDef } > 100)
        assertTrue(fromBase.any { it.element is LuaClassMethodDef && it.element!!.containingFile.name == "ThemeActivity_SGradeShop.lua" })
        val popup = LuaOverrideLineMarkerProvider.createOverridingNavigator(project, "Activity_Base", "OnInit", baseFile.path)
            .createPopup(project, "Choose Overriding Method of OnInit")!!
        try {
            val list = UIUtil.findComponentOfType(popup.content, JList::class.java)!!
            assertTrue(list.model.size > 100)
            assertFalse(list.model.getElementAt(0) is PsiElement)
            println("Activity sample: leaf usages=" + fromShop.size + ", base usages=" + fromBase.size +
                ", derived method choices=" + list.model.size)
        } finally { popup.dispose() }
    }
}
