package langserver

import (
	"context"
	"luahelper-lsp/langserver/check"
	"luahelper-lsp/langserver/check/common"
	"luahelper-lsp/langserver/log"
	"luahelper-lsp/langserver/lspcommon"
	lsp "luahelper-lsp/langserver/protocol"
	"luahelper-lsp/langserver/stringutil"
	"strings"
)

// TextDocumentDefine 文件中查找变量的的定义
func (l *LspServer) TextDocumentDefine(ctx context.Context, vs lsp.TextDocumentPositionParams) (locList []lsp.Location, err error) {
	l.requestMutex.Lock()
	defer l.requestMutex.Unlock()

	fileRequest := l.beginFileRequest(vs.TextDocument.URI, vs.Position)
	if !fileRequest.result {
		log.Error("TextDocumentDefine beginFileRequest false, uri=%s", vs.TextDocument.URI)
		return
	}

	if len(fileRequest.contents) == 0 || fileRequest.offset >= len(fileRequest.contents) {
		return
	}

	strFile := fileRequest.strFile
	project := l.getAllProject()

	// 1）判断查找的定义是否为打开一个文件
	fileList := stringutil.GetOpenFileStr(fileRequest.contents, fileRequest.offset, (int)(fileRequest.pos.Character), common.GConfig.GetFrameReferFiles())
	if len(fileList) > 0 {
		var openDefineVecs []check.DefineStruct
		for _, strItem := range fileList {
			openDefineVecs = project.FindOpenFileDefine(strFile, strItem)
			if len(openDefineVecs) > 0 {
				locList = defineVecConvert(openDefineVecs)
				return locList, nil
			}
		}

		return locList, nil
	}

	// 2) 判断是否为---@ 注解引入的查找里面的类型定义
	defineAnnotateVecs, flag := l.handleAnnotateTypeDefine(strFile, fileRequest.contents, fileRequest.offset,
		(int)(fileRequest.pos.Line), (int)(fileRequest.pos.Character))
	if flag {
		locList = defineVecConvert(defineAnnotateVecs)
		return locList, nil
	}

	// 3) 其他的查找定义
	varStruct := check.GetVarStruct(fileRequest.contents, fileRequest.offset, fileRequest.pos.Line, fileRequest.pos.Character)
	if !varStruct.ValidFlag || len(varStruct.StrVec) == 0 {
		log.Error("TextDocumentDefine not valid")
		return
	}

	defineVecs := project.FindVarDefineInfo(strFile, &varStruct)
	if len(defineVecs) > 0 {
		// Filter out IntelliSense stub results for UE4 API calls.
		// When the definition target is in IntelliSenseForUnLua directory,
		// return empty so IDE falls back to GotoDeclarationHandler (C++ navigation).
		defineVecs = filterIntelliSenseStubs(defineVecs)
		if len(defineVecs) > 0 {
			locList = defineVecConvert(defineVecs)
			return locList, nil
		}
	}

	return locList, nil
}

// handleAnnotateTypeDefine 处理注解系统带来的类型定义
func (l *LspServer) handleAnnotateTypeDefine(strFile string, contents []byte, offset int,
	posLine int, posCharacter int) (defineVecs []check.DefineStruct, flag bool) {
	strLine := stringutil.GetCompeleteLineStr(contents, offset)
	if strLine == "" {
		return
	}

	posCh := contents[offset]
	if offset > 0 && posCh != '_' && !stringutil.IsDigit(posCh) && !stringutil.IsLetter(posCh) {
		// 如果offset为非有效的字符，offset向前找一个字符
		posCharacter--
	}

	beginIndex := strings.LastIndex(strLine, "---@")
	if beginIndex == -1 {
		return
	}

	flag = true
	col := posCharacter - (beginIndex + 2)
	annotateStr := strLine[beginIndex+2:]
	project := l.getAllProject()
	defineVecs = project.AnnotateTypeDefine(strFile, annotateStr, posLine, col)
	return
}

// defineVecConvert 转换为返回的定义结构
func defineVecConvert(defineVecs []check.DefineStruct) (locList []lsp.Location) {
	for _, defineVarInfo := range defineVecs {
		locList = append(locList, lsp.Location{
			URI:   lspcommon.GetFileDocumentURI(defineVarInfo.StrFile),
			Range: lspcommon.LocToRange(&defineVarInfo.Loc),
		})
	}

	return locList
}

// filterIntelliSenseStubs filters out definition results that point to
// IntelliSenseForUnLua stub files. These stubs are auto-generated type hints
// for UE4/UE API calls; for Go to Definition we want the IDE to fall back
// to the C++ GotoDeclarationHandler instead.
func filterIntelliSenseStubs(defineVecs []check.DefineStruct) []check.DefineStruct {
	filtered := make([]check.DefineStruct, 0, len(defineVecs))
	for _, d := range defineVecs {
		if strings.Contains(d.StrFile, "IntelliSenseForUnLua") {
			log.Debug("[Definition] Filtered IntelliSense stub: %s", d.StrFile)
			continue
		}
		filtered = append(filtered, d)
	}
	return filtered
}
