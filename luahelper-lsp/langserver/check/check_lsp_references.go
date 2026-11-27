package check

import (
	"luahelper-lsp/langserver/check/analysis"
	"luahelper-lsp/langserver/check/common"
	"luahelper-lsp/langserver/check/compiler/lexer"
	"luahelper-lsp/langserver/check/results"
	"luahelper-lsp/langserver/log"
	"luahelper-lsp/langserver/pathpre"
	"reflect"
	"runtime"
	"time"
)

func (a *AllProject) handleFindferences(r *results.ReferenceFileResult) {
	strFile := pathpre.GetRemovePreStr(r.StrFile)
	fileStruct := a.getVailidCacheFileStruct(strFile)
	if fileStruct == nil {
		log.Error("handleOneFile luafile:%s not exist", strFile)
		return
	}
	fileResult := fileStruct.FileResult
	time1 := time.Now()

	// 创建第四轮遍历的包裹对象
	analysis := analysis.CreateAnalysis(results.CheckTermFour, r.StrFile)
	analysis.ReferenceResult = r
	analysis.Projects = a
	analysis.HandleTermTraverseAST(results.CheckTermFour, fileResult, nil)

	ftime := time.Since(time1).Milliseconds()
	log.Debug("handleFindferences handleOneFile %s, cost time=%d(ms)", strFile, ftime)
}

// 获取到有效的FileAnalysis
func (a *AllProject) getFileAnalysis(strFile string) *results.FileResult {
	// 1）先查找该文件是否存在
	fileStruct := a.getVailidCacheFileStruct(strFile)
	if fileStruct == nil {
		log.Error("getFileAnalysis luafile:%s not exist", strFile)
		return nil
	}

	return fileStruct.FileResult
}

// FindReferences 查找引用 1111
func (a *AllProject) FindReferences(strFile string, varStruct *common.DefineVarStruct,
	checkSrc common.CheckReferenceSrc) (findVecs []DefineStruct) {
	lastDefine, oldInfoFlie, isWhole := a.FindReferenceVarDefine(strFile, varStruct)
	if oldInfoFlie == nil || oldInfoFlie.FileName == "" || oldInfoFlie.VarInfo == nil {
		return
	}

	luaInFile := oldInfoFlie.FileName
	defineLoc := lastDefine
	oldLocVar := oldInfoFlie.VarInfo

	ignoreDefineLoc := defineLoc
	if (checkSrc == common.CRSReference && common.GConfig.ReferenceDefineFlag) ||
		(checkSrc == common.CRSHighlight && strFile == luaInFile) ||
		(checkSrc == common.CRSRename && isWhole) {
		findVecs = append(findVecs, DefineStruct{
			StrFile: luaInFile,
			Loc:     defineLoc,
		})
	}

	// 对于类方法引用查找，扩展包含 EmmyLua @class 继承体系中的父类与子类方法定义及引用
	var extraTargets []results.ReferenceTarget
	if checkSrc == common.CRSReference && len(varStruct.StrVec) >= 2 {
		var extraDefines []DefineStruct
		extraTargets, extraDefines = a.collectClassHierarchyTargets(luaInFile, oldLocVar, varStruct)
		if common.GConfig.ReferenceDefineFlag && len(extraDefines) > 0 {
			findVecs = append(findVecs, extraDefines...)
		}
	}

	// 如果该文件属于多个第二阶段指针，返回第二阶段工程项目最多的文件
	secondProjecFileNum := 0
	// 引用的文件所需要处理的第二阶段工程名
	var secondProjectVec []*results.SingleProjectResult
	for strEntry, tempSecondProject := range a.analysisSecondMap {
		if _, ok := tempSecondProject.AllFiles[strFile]; !ok {
			continue
		}

		secondProjectVec = append(secondProjectVec, tempSecondProject)
		if len(tempSecondProject.AllFiles) > secondProjecFileNum {
			//secondProject = tempSecondProject
			secondProjecFileNum = len(tempSecondProject.AllFiles)
			log.Error("FindVarDefine, belong secondProject file=%s, entryFile=%s, filesNum=%d, entry=%s", strFile,
				tempSecondProject.EntryFile, secondProjecFileNum, strEntry)
		}
	}

	// 5) 文件属于的第三阶段的指针, 代码作用域已经函数域
	thirdStruct := a.thirdStruct

	// 判断是否在所有文件中查找引用
	allFileFind := false
	if oldLocVar.IsGlobal() || len(extraTargets) > 0 {
		allFileFind = true
	}

	if strFile != luaInFile {
		allFileFind = true
	}

	// 获取到这个文件返回，如果这个文件有返回这个变量的父变量，需要全局引用查找
	if !allFileFind {
		fileResult := a.getFileAnalysis(luaInFile)
		if fileResult != nil {
			locVar := fileResult.MainFunc.GetOneReturnVar()
			if oldLocVar.HasSubVarInfo(locVar) {
				allFileFind = true
			}
		}
	}

	// 查找的为局部变量，只在当前文件查找，不需要利用多协程。高亮同理
	dirManager := common.GConfig.GetDirManager()
	if !allFileFind || checkSrc == common.CRSHighlight || !dirManager.IsInDir(strFile) {
		// 如果为局部变量，只在当前文件查找
		inFile := luaInFile //变量定义的文件
		if checkSrc == common.CRSHighlight {
			inFile = strFile //变量当前的文件
		}

		analysisFour := results.CreateReferenceFileResult(inFile)
		var sendThirdStruct *results.AnalysisThird
		if thirdStruct != nil && thirdStruct.AllIncludeFile[inFile] {
			sendThirdStruct = thirdStruct
		}
		analysisFour.SetFindReferenceInfo(luaInFile, oldLocVar, secondProjectVec, varStruct.StrVec, ignoreDefineLoc,
			sendThirdStruct)
		if len(extraTargets) > 0 {
			analysisFour.SetExtraTargets(extraTargets)
		}

		a.handleFindferences(analysisFour)
		for _, oneLoc := range analysisFour.FindLocVec {
			if !ignoreDefineLoc.IsInitialLoc() && ignoreDefineLoc.IsInLocStruct(oneLoc.StartLine, oneLoc.StartColumn) &&
				ignoreDefineLoc.IsInLocStruct(oneLoc.EndLine, oneLoc.EndColumn) {
				continue
			}

			findVecs = append(findVecs, DefineStruct{
				StrFile: inFile,
				Loc:     oneLoc,
			})
		}
	} else {
		// 所有需要处理的文件，需要多协程分析
		targetFiles := map[string]struct{}{
			luaInFile: {},
		}
		for _, target := range extraTargets {
			if target.FileName != "" {
				targetFiles[target.FileName] = struct{}{}
			}
		}

		allFileMap := map[string]struct{}{}
		var secondProjectVec []*results.SingleProjectResult
		for _, secondProject := range a.analysisSecondMap {
			matched := false
			for tf := range targetFiles {
				if _, ok := secondProject.AllFiles[tf]; ok {
					matched = true
					break
				}
			}
			if !matched {
				continue
			}

			secondProjectVec = append(secondProjectVec, secondProject)
			for f := range secondProject.AllFiles {
				allFileMap[f] = struct{}{}
			}
		}

		includeThird := false
		if thirdStruct != nil {
			for tf := range targetFiles {
				if thirdStruct.AllIncludeFile[tf] {
					includeThird = true
					break
				}
			}
		}
		if includeThird {
			for f := range thirdStruct.AllIncludeFile {
				allFileMap[f] = struct{}{}
			}
		} else {
			// 第三阶段不需要查找该文件
			thirdStruct = nil
		}

		if len(extraTargets) > 0 {
			for f := range a.fileStructMap {
				allFileMap[f] = struct{}{}
			}
		}

		referenceParam := ReferenceParam{
			analysisThird:    thirdStruct,
			secondProjectVec: secondProjectVec,
			findSymbol:       oldLocVar,
			fileName:         luaInFile,
			suffStrVec:       varStruct.StrVec,
			ignoreDefineLoc:  ignoreDefineLoc,
			extraTargets:     extraTargets,
		}

		delete(allFileMap, luaInFile)
		var fileList []string
		// 定义的文件，放在对首
		fileList = append(fileList, luaInFile)
		for f := range allFileMap {
			fileList = append(fileList, f)
		}
		handleAllFilesReference(fileList, a, referenceParam, &findVecs)
	}

	return deduplicateDefineStructs(findVecs)
}

// collectClassHierarchyTargets 查找与当前类方法存在继承关系的父类和子类目标（用于 Find References）
func (a *AllProject) collectClassHierarchyTargets(luaInFile string, oldLocVar *common.VarInfo,
	varStruct *common.DefineVarStruct) (extraTargets []results.ReferenceTarget, extraDefines []DefineStruct) {
	if oldLocVar == nil || len(varStruct.StrVec) < 2 {
		return
	}

	methodName := varStruct.StrVec[len(varStruct.StrVec)-1]
	if methodName == "" {
		return
	}

	// 1) 查找当前变量对应的 @class 名称
	startClasses := map[string]struct{}{}
	for className, typeList := range a.createTypeMap {
		for _, oneCreate := range typeList.List {
			ci := oneCreate.ClassInfo
			if ci == nil || ci.ClassState == nil {
				continue
			}
			if ci.RelateVar != nil && ci.LuaFile == luaInFile && lexer.CompareTwoLoc(&ci.RelateVar.Loc, &oldLocVar.Loc) {
				startClasses[className] = struct{}{}
			}
		}
	}
	if len(startClasses) == 0 && len(varStruct.StrVec) >= 2 {
		ownerName := varStruct.StrVec[len(varStruct.StrVec)-2]
		if _, ok := a.createTypeMap[ownerName]; ok {
			startClasses[ownerName] = struct{}{}
		}
	}
	if len(startClasses) == 0 {
		return
	}

	// 2) 构建反向子类索引 parent -> []child
	childrenMap := map[string][]string{}
	for className, typeList := range a.createTypeMap {
		for _, oneCreate := range typeList.List {
			ci := oneCreate.ClassInfo
			if ci == nil || ci.ClassState == nil {
				continue
			}
			for _, parentName := range ci.ClassState.ParentNameList {
				if parentName != "" && parentName != className {
					childrenMap[parentName] = append(childrenMap[parentName], className)
				}
			}
		}
	}

	// 3) 向上收集所有祖先类（如 ThemeActivityMainPanel -> PanelBase）
	relatedClasses := map[string]struct{}{}
	upQueue := make([]string, 0, len(startClasses))
	for c := range startClasses {
		relatedClasses[c] = struct{}{}
		upQueue = append(upQueue, c)
	}
	for len(upQueue) > 0 {
		cur := upQueue[0]
		upQueue = upQueue[1:]
		typeList, ok := a.createTypeMap[cur]
		if !ok {
			continue
		}
		for _, oneCreate := range typeList.List {
			ci := oneCreate.ClassInfo
			if ci == nil || ci.ClassState == nil {
				continue
			}
			for _, parentName := range ci.ClassState.ParentNameList {
				if parentName == "" {
					continue
				}
				if _, seen := relatedClasses[parentName]; !seen {
					relatedClasses[parentName] = struct{}{}
					upQueue = append(upQueue, parentName)
				}
			}
		}
	}

	// 4) 向下收集当前类的所有后代子类（如 PanelBase -> 所有重写了该方法的子类）
	downQueue := make([]string, 0, len(startClasses))
	for c := range startClasses {
		downQueue = append(downQueue, c)
	}
	for len(downQueue) > 0 {
		cur := downQueue[0]
		downQueue = downQueue[1:]
		for _, childName := range childrenMap[cur] {
			if _, seen := relatedClasses[childName]; !seen {
				relatedClasses[childName] = struct{}{}
				downQueue = append(downQueue, childName)
			}
		}
	}

	// 5) 为每个关联类构造额外的引用匹配目标，并收集对应方法定义位置
	seenTargets := map[string]struct{}{}
	for className := range relatedClasses {
		typeList, ok := a.createTypeMap[className]
		if !ok {
			continue
		}
		for _, oneCreate := range typeList.List {
			ci := oneCreate.ClassInfo
			if ci == nil || ci.ClassState == nil || ci.RelateVar == nil {
				continue
			}
			// 跳过已经作为主目标查找的同一个符号
			if ci.LuaFile == luaInFile && lexer.CompareTwoLoc(&ci.RelateVar.Loc, &oldLocVar.Loc) {
				continue
			}

			var methodLoc lexer.Location
			hasMethod := false
			if ci.RelateVar.SubMaps != nil {
				if subVar, ok := ci.RelateVar.SubMaps[methodName]; ok && subVar != nil {
					hasMethod = true
					methodLoc = subVar.Loc
					defFile := subVar.FileName
					if defFile == "" {
						defFile = ci.LuaFile
					}
					extraDefines = append(extraDefines, DefineStruct{
						StrFile: defFile,
						Loc:     subVar.Loc,
					})
				}
			}
			if !hasMethod && ci.FieldMap != nil {
				if fieldState, ok := ci.FieldMap[methodName]; ok && fieldState != nil {
					hasMethod = true
					methodLoc = fieldState.NameLoc
					extraDefines = append(extraDefines, DefineStruct{
						StrFile: ci.LuaFile,
						Loc:     fieldState.NameLoc,
					})
				}
			}
			if !hasMethod {
				continue
			}

			relateVarName := a.findVarNameInFile(ci.LuaFile, ci.RelateVar, className)
			targetKey := ci.LuaFile + ":" + relateVarName + ":" + methodName
			if _, dup := seenTargets[targetKey]; dup {
				continue
			}
			seenTargets[targetKey] = struct{}{}

			extraTargets = append(extraTargets, results.ReferenceTarget{
				FileName:        ci.LuaFile,
				FindSymbol:      ci.RelateVar,
				ReferSuffVec:    []string{relateVarName, methodName},
				IgnoreDefineLoc: methodLoc,
			})
		}
	}

	return extraTargets, extraDefines
}

func (a *AllProject) findVarNameInFile(fileName string, targetVar *common.VarInfo, fallbackName string) string {
	fileResult := a.getFileAnalysis(fileName)
	if fileResult == nil || targetVar == nil {
		return fallbackName
	}

	for varName, oneVar := range fileResult.GlobalMaps {
		cur := oneVar
		for cur != nil {
			if lexer.CompareTwoLoc(&cur.Loc, &targetVar.Loc) {
				return varName
			}
			if cur.ExtraGlobal == nil {
				break
			}
			cur = cur.ExtraGlobal.Prev
		}
	}

	if fileResult.MainFunc != nil && fileResult.MainFunc.MainScope != nil {
		for varName, varList := range fileResult.MainFunc.MainScope.LocVarMap {
			for _, oneVar := range varList.VarVec {
				if oneVar != nil && lexer.CompareTwoLoc(&oneVar.Loc, &targetVar.Loc) {
					return varName
				}
			}
		}
	}

	return fallbackName
}

func deduplicateDefineStructs(list []DefineStruct) []DefineStruct {
	if len(list) <= 1 {
		return list
	}
	type locKey struct {
		file      string
		startLine int
		startCol  int
		endLine   int
		endCol    int
	}
	seen := make(map[locKey]struct{}, len(list))
	out := make([]DefineStruct, 0, len(list))
	for _, item := range list {
		k := locKey{
			file:      item.StrFile,
			startLine: item.Loc.StartLine,
			startCol:  item.Loc.StartColumn,
			endLine:   item.Loc.EndLine,
			endCol:    item.Loc.EndColumn,
		}
		if _, exists := seen[k]; exists {
			continue
		}
		seen[k] = struct{}{}
		out = append(out, item)
	}
	return out
}

// ReferenceParam 封装传递的结果
type ReferenceParam struct {
	analysisThird    *results.AnalysisThird
	secondProjectVec []*results.SingleProjectResult
	findSymbol       *common.VarInfo
	fileName         string
	suffStrVec       []string
	ignoreDefineLoc  lexer.Location
	extraTargets     []results.ReferenceTarget
}

// FourFileChan 第四阶段协成的检测工程的通信
type FourFileChan struct {
	sendRunFlag    bool   // 是否继续运行
	strFile        string // 需要处理的文件
	allProject     *AllProject
	referenceParam ReferenceParam   // 引用传递的参数
	findLocVec     []lexer.Location // 找到的引用关系位置
}

// GoRoutineFourFile 第四轮分析lua单个文件，接受主协程发送需要分析的文件
func GoRoutineFourFile(ch chan FourFileChan) {
	for {
		request := <-ch
		if !request.sendRunFlag {
			// 协程停止运行
			break
		}

		analysisFour := results.CreateReferenceFileResult(request.strFile)
		referParam := request.referenceParam
		analysisFour.SetFindReferenceInfo(referParam.fileName, referParam.findSymbol, referParam.secondProjectVec,
			referParam.suffStrVec, referParam.ignoreDefineLoc, referParam.analysisThird)
		if len(referParam.extraTargets) > 0 {
			analysisFour.SetExtraTargets(referParam.extraTargets)
		}

		request.allProject.handleFindferences(analysisFour)

		chanResult := FourFileChan{
			strFile:    request.strFile,
			findLocVec: analysisFour.FindLocVec,
		}

		ch <- chanResult
	}
}

func recvFourFile(defineVecs *[]DefineStruct, fourFileChan FourFileChan, primaryFileName string, ignoreDefineLoc lexer.Location) {
	// 所有结构放入进去
	for _, oneLoc := range fourFileChan.findLocVec {
		if fourFileChan.strFile == primaryFileName &&
			!ignoreDefineLoc.IsInitialLoc() &&
			ignoreDefineLoc.IsInLocStruct(oneLoc.StartLine, oneLoc.StartColumn) &&
			ignoreDefineLoc.IsInLocStruct(oneLoc.EndLine, oneLoc.EndColumn) {
			continue
		}

		*defineVecs = append(*defineVecs, DefineStruct{
			StrFile: fourFileChan.strFile,
			Loc:     oneLoc,
		})
	}
}

//  多协程分析所有的文件
func handleAllFilesReference(fileList []string, allProject *AllProject, referenceParam ReferenceParam,
	defineVecs *[]DefineStruct) {
	listLen := len(fileList)
	if listLen == 0 {
		return
	}

	//获取本机核心数
	corNum := runtime.NumCPU() + 2
	if listLen < corNum {
		corNum = listLen
	}

	//协程组的通道
	chs := make([]chan FourFileChan, corNum)
	//创建反射对象集合，用于监听
	selectCase := make([]reflect.SelectCase, corNum)
	//开启协程池
	for i := 0; i < corNum; i++ {
		chs[i] = make(chan FourFileChan)
		selectCase[i].Dir = reflect.SelectRecv
		selectCase[i].Chan = reflect.ValueOf(chs[i])
		go GoRoutineFourFile(chs[i])
	}
	//初始化协程
	for i := 0; i < corNum; i++ {
		chanRequest := FourFileChan{
			sendRunFlag:    true,
			allProject:     allProject,
			strFile:        fileList[i],
			referenceParam: referenceParam,
		}
		chs[i] <- chanRequest
	}

	//reflect接收数据
	taskDone := 0
	for recvNum := 0; recvNum < listLen; {
		chosen, recv, recvOK := reflect.Select(selectCase)
		if !recvOK {
			log.Error("ch%d error\n", chosen)
			//确保循环退出
			recvNum++
			continue
		}
		recvFourFile(defineVecs, recv.Interface().(FourFileChan), referenceParam.fileName, referenceParam.ignoreDefineLoc)

		if recvNum+corNum < listLen {
			chanRequest := FourFileChan{
				sendRunFlag:    true,
				allProject:     allProject,
				strFile:        fileList[recvNum+corNum],
				referenceParam: referenceParam,
			}
			chs[chosen] <- chanRequest
		} else {
			chanRequest := FourFileChan{
				sendRunFlag: false,
			}
			chs[chosen] <- chanRequest
		}
		//任务完成数
		taskDone++
		//确保循环退出
		recvNum++
	}
	if taskDone == listLen-1 {
		log.Debug("all files has send work...")
	}
	//关闭所有的子协程
	for i := 0; i < corNum; i++ {
		close(chs[i])
	}
}
