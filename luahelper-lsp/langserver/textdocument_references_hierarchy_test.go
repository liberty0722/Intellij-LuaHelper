package langserver

import (
	"context"
	lsp "luahelper-lsp/langserver/protocol"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestReferencesClassHierarchy(t *testing.T) {
	tmpDir := t.TempDir()

	panelBaseCode := `---@class PanelBase
PanelBase = {}

--- 当界面关闭
function PanelBase:OnClose()
end

return PanelBase
`
	themePanelCode := `---@class ThemeActivityMainPanel : PanelBase
local ThemeActivityMainPanel = {}

-- 当界面关闭
function ThemeActivityMainPanel:OnClose()
    PanelBase.OnClose(self)
end

return ThemeActivityMainPanel
`
	mutationPanelCode := `---@class MutationWeaponSwitchPanel : PanelBase
local MutationWeaponSwitchPanel = {}

function MutationWeaponSwitchPanel:OnClose()
    PanelBase.OnClose(self)
end

return MutationWeaponSwitchPanel
`

	panelBaseFile := filepath.Join(tmpDir, "PanelBase.lua")
	themePanelFile := filepath.Join(tmpDir, "ThemeActivityMainPanel.lua")
	mutationPanelFile := filepath.Join(tmpDir, "MutationWeaponSwitchPanel.lua")

	if err := os.WriteFile(panelBaseFile, []byte(panelBaseCode), 0644); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(themePanelFile, []byte(themePanelCode), 0644); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(mutationPanelFile, []byte(mutationPanelCode), 0644); err != nil {
		t.Fatal(err)
	}

	rootURI := "file://" + filepath.ToSlash(tmpDir)
	lspServer := createLspTest(tmpDir, rootURI)
	ctx := context.Background()

	openDoc := func(path string, content string) {
		if err := lspServer.TextDocumentDidOpen(ctx, lsp.DidOpenTextDocumentParams{
			TextDocument: lsp.TextDocumentItem{
				URI:  lsp.DocumentURI(path),
				Text: content,
			},
		}); err != nil {
			t.Fatalf("TextDocumentDidOpen(%s) failed: %v", path, err)
		}
	}
	openDoc(panelBaseFile, panelBaseCode)
	openDoc(themePanelFile, themePanelCode)
	openDoc(mutationPanelFile, mutationPanelCode)

	// 1. Find references on subclass method definition: ThemeActivityMainPanel:OnClose (line 4, 0-based)
	themeRefs, err := lspServer.TextDocumentReferences(ctx, lsp.ReferenceParams{
		TextDocumentPositionParams: lsp.TextDocumentPositionParams{
			TextDocument: lsp.TextDocumentIdentifier{URI: lsp.DocumentURI(themePanelFile)},
			Position:     lsp.Position{Line: 4, Character: 34}, // OnClose
		},
	})
	if err != nil {
		t.Fatalf("TextDocumentReferences on ThemeActivityMainPanel:OnClose failed: %v", err)
	}

	hasPanelBaseDef := false
	hasThemeCall := false
	hasMutationCall := false
	for _, loc := range themeRefs {
		uri := string(loc.URI)
		if strings.HasSuffix(uri, "PanelBase.lua") && loc.Range.Start.Line == 4 {
			hasPanelBaseDef = true
		}
		if strings.HasSuffix(uri, "ThemeActivityMainPanel.lua") && loc.Range.Start.Line == 5 {
			hasThemeCall = true
		}
		if strings.HasSuffix(uri, "MutationWeaponSwitchPanel.lua") && loc.Range.Start.Line == 4 {
			hasMutationCall = true
		}
	}

	if !hasPanelBaseDef || !hasThemeCall || !hasMutationCall {
		t.Fatalf("Expected parent def + hierarchy calls in subclass references, got %+v (parentDef=%v, themeCall=%v, mutationCall=%v)",
			themeRefs, hasPanelBaseDef, hasThemeCall, hasMutationCall)
	}

	// 2. Find references on base class method definition: PanelBase:OnClose (line 4, 0-based)
	baseRefs, err := lspServer.TextDocumentReferences(ctx, lsp.ReferenceParams{
		TextDocumentPositionParams: lsp.TextDocumentPositionParams{
			TextDocument: lsp.TextDocumentIdentifier{URI: lsp.DocumentURI(panelBaseFile)},
			Position:     lsp.Position{Line: 4, Character: 21}, // OnClose
		},
	})
	if err != nil {
		t.Fatalf("TextDocumentReferences on PanelBase:OnClose failed: %v", err)
	}

	hasThemeDef := false
	hasMutationDef := false
	for _, loc := range baseRefs {
		uri := string(loc.URI)
		if strings.HasSuffix(uri, "ThemeActivityMainPanel.lua") && loc.Range.Start.Line == 4 {
			hasThemeDef = true
		}
		if strings.HasSuffix(uri, "MutationWeaponSwitchPanel.lua") && loc.Range.Start.Line == 3 {
			hasMutationDef = true
		}
	}

	if !hasThemeDef || !hasMutationDef {
		t.Fatalf("Expected overriding subclass definitions in base class references, got %+v (themeDef=%v, mutationDef=%v)",
			baseRefs, hasThemeDef, hasMutationDef)
	}
}

func TestReferencesClassHierarchyWithRequireAndClassCall(t *testing.T) {
	tmpDir := t.TempDir()

	panelBaseCode := `---@class PanelBase
local M = Class()

--- 关闭
function M:OnClose()
end

return M
`
	themePanelCode := `local PanelBase = require("PanelBase")

---@class ThemeActivityMainPanel : PanelBase
local ThemeActivityMainPanel = Class()

function ThemeActivityMainPanel:OnClose()
    PanelBase.OnClose(self)
end

return ThemeActivityMainPanel
`
	mutationPanelCode := `local PanelBase = require("PanelBase")

---@class MutationWeaponSwitchPanel : PanelBase
local MutationWeaponSwitchPanel = Class()

function MutationWeaponSwitchPanel:OnClose()
    PanelBase.OnClose(self)
end

return MutationWeaponSwitchPanel
`

	panelBaseFile := filepath.Join(tmpDir, "PanelBase.lua")
	themePanelFile := filepath.Join(tmpDir, "ThemeActivityMainPanel.lua")
	mutationPanelFile := filepath.Join(tmpDir, "MutationWeaponSwitchPanel.lua")

	if err := os.WriteFile(panelBaseFile, []byte(panelBaseCode), 0644); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(themePanelFile, []byte(themePanelCode), 0644); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(mutationPanelFile, []byte(mutationPanelCode), 0644); err != nil {
		t.Fatal(err)
	}

	rootURI := "file://" + filepath.ToSlash(tmpDir)
	lspServer := createLspTest(tmpDir, rootURI)
	ctx := context.Background()

	openDoc := func(path string, content string) {
		if err := lspServer.TextDocumentDidOpen(ctx, lsp.DidOpenTextDocumentParams{
			TextDocument: lsp.TextDocumentItem{
				URI:  lsp.DocumentURI(path),
				Text: content,
			},
		}); err != nil {
			t.Fatalf("TextDocumentDidOpen(%s) failed: %v", path, err)
		}
	}
	openDoc(panelBaseFile, panelBaseCode)
	openDoc(themePanelFile, themePanelCode)
	openDoc(mutationPanelFile, mutationPanelCode)

	themeRefs, err := lspServer.TextDocumentReferences(ctx, lsp.ReferenceParams{
		TextDocumentPositionParams: lsp.TextDocumentPositionParams{
			TextDocument: lsp.TextDocumentIdentifier{URI: lsp.DocumentURI(themePanelFile)},
			Position:     lsp.Position{Line: 5, Character: 34}, // OnClose
		},
	})
	if err != nil {
		t.Fatalf("TextDocumentReferences failed: %v", err)
	}

	hasPanelBaseDef := false
	hasThemeCall := false
	hasMutationCall := false
	for _, loc := range themeRefs {
		uri := string(loc.URI)
		if strings.HasSuffix(uri, "PanelBase.lua") && loc.Range.Start.Line == 4 {
			hasPanelBaseDef = true
		}
		if strings.HasSuffix(uri, "ThemeActivityMainPanel.lua") && loc.Range.Start.Line == 6 {
			hasThemeCall = true
		}
		if strings.HasSuffix(uri, "MutationWeaponSwitchPanel.lua") && loc.Range.Start.Line == 6 {
			hasMutationCall = true
		}
	}

	if !hasPanelBaseDef || !hasThemeCall || !hasMutationCall {
		t.Fatalf("Expected parent def + require-based hierarchy calls, got %+v (parentDef=%v, themeCall=%v, mutationCall=%v)",
			themeRefs, hasPanelBaseDef, hasThemeCall, hasMutationCall)
	}
}
