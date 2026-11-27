package com.lordclaude.luahelper.navigation

import com.lordclaude.luahelper.navigation.LuaOverrideIndex.MethodRelation
import org.junit.Assert.*
import org.junit.Test

class LuaRelatedMethodsTest {
    private fun snapshot(vararg sources: Pair<String, String>) = LuaOverrideIndex.buildSnapshot(
        sources.map { (name, source) -> LuaOverrideIndex.parseFileContent("/scripts/" + name + ".lua", source.trimIndent()) }
    )

    @Test fun leafIncludesAncestorsAndDescendantsButNotSiblingDefinitions() {
        val data = snapshot(
            "Root" to "function Root:OnInit() end",
            "PanelBase" to "---@class PanelBase : Root\nfunction PanelBase:OnInit() end",
            "Shop" to "---@class Shop : PanelBase\nfunction Shop:OnInit() end",
            "ShopChild" to "---@class ShopChild : Shop\nfunction ShopChild:OnInit() end",
            "Sibling" to "---@class Sibling : PanelBase\nfunction Sibling:OnInit() end",
            "Unrelated" to "function Unrelated:OnInit() end",
            "OtherMethod" to "---@class OtherMethod : PanelBase\nfunction OtherMethod:OnClose() end"
        )
        val result = LuaOverrideIndex.findRelatedMethodsInSnapshot(data, "Shop", "OnInit")
        assertEquals(listOf("PanelBase", "Root", "Shop", "ShopChild"), result.map { it.location.className })
        assertEquals(listOf(MethodRelation.PARENT, MethodRelation.PARENT, MethodRelation.CURRENT,
            MethodRelation.OVERRIDE), result.map { it.relation })
        assertEquals(1, result.first().location.line)
    }

    @Test fun rootMethodIncludesItselfAndAllOverrides() {
        val data = snapshot("Base" to "function Base:Tick() end",
            "A" to "---@class A : Base\nfunction A:Tick() end",
            "B" to "---@class B : A\nfunction B:Tick() end")
        assertEquals(listOf("Base", "A", "B"),
            LuaOverrideIndex.findRelatedMethodsInSnapshot(data, "Base", "Tick").map { it.location.className })
    }

    @Test fun aliasDotAssignmentAndRuntimeInheritanceShareTheSameFamily() {
        val data = snapshot("Base" to "function Base.OnInit(self) end", "Shop" to """
            ---@class Shop : Base
            local M, base = BaseClass(Base)
            M.OnInit = function(self) end
        """, "Sibling" to "local Sibling = Class(Base)\nfunction Sibling:OnInit() end")
        assertEquals("Shop", data.fileAliases["/scripts/Shop.lua"]?.get("M"))
        assertEquals(listOf("Base", "Shop"),
            LuaOverrideIndex.findRelatedMethodsInSnapshot(data, "Shop", "OnInit").map { it.location.className })
    }

    @Test fun commonAncestorWithoutThisMethodDoesNotJoinUnrelatedBranches() {
        val data = snapshot("Root" to "function Root:Other() end",
            "A" to "---@class A : Root\nfunction A:Tick() end",
            "B" to "---@class B : Root\nfunction B:Tick() end")
        val result = LuaOverrideIndex.findRelatedMethodsInSnapshot(data, "A", "Tick")
        assertEquals(listOf("A"), result.map { it.location.className })
        assertEquals(MethodRelation.CURRENT, result.single().relation)
    }

    @Test fun diamondAndCyclicInheritanceAreDeduplicatedAndTerminate() {
        val data = snapshot("A" to "---@class A : D\nfunction A:Tick() end",
            "B" to "---@class B : A\nfunction B:Tick() end",
            "C" to "---@class C : A\nfunction C:Tick() end",
            "D" to "---@class D : B, C\nfunction D:Tick() end")
        val result = LuaOverrideIndex.findRelatedMethodsInSnapshot(data, "D", "Tick")
        assertEquals(4, result.size)
        assertEquals(setOf("A", "B", "C", "D"), result.map { it.location.className }.toSet())
    }

    @Test fun hundredsOfOverridesAreNotTruncated() {
        val sources = mutableListOf("Base" to "function Base:OnSetWrapper() end")
        repeat(262) { sources.add("Panel" + it to "---@class Panel" + it + " : Base\nfunction Panel" + it + ":OnSetWrapper() end") }
        val data = snapshot(*sources.toTypedArray())
        assertEquals(263, LuaOverrideIndex.findRelatedMethodsInSnapshot(data, "Base", "OnSetWrapper").size)
        assertEquals(2, LuaOverrideIndex.findRelatedMethodsInSnapshot(data, "Panel10", "OnSetWrapper").size)
    }

    @Test fun longStringsAndCommentsDoNotDeclareMethodsOrClasses() {
        val data = snapshot("Real" to """
            local example = [=[
            ---@class Fake : Base
            function Fake:Tick() end
            ]=]
            --[==[
            ---@class Comment : Base
            function Comment:Tick() end
            ]==]
            ---@class Real : Base
            function Real:Tick() end
        """)
        assertEquals(setOf("Real"), data.methods.keys.map { it.className }.toSet())
        assertEquals(setOf("Real"), data.parents.keys)
    }
}
