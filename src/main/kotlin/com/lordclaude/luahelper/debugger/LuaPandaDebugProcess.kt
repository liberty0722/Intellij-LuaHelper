package com.lordclaude.luahelper.debugger

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.intellij.execution.filters.Filter
import com.intellij.execution.filters.HyperlinkInfo
import com.intellij.execution.ui.ConsoleViewContentType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileTypes.FileType
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.SystemInfoRt
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiFileFactory
import com.intellij.xdebugger.XDebugProcess
import com.intellij.xdebugger.XDebugSession
import com.intellij.xdebugger.XSourcePosition
import com.intellij.xdebugger.breakpoints.XBreakpointHandler
import com.intellij.xdebugger.breakpoints.XBreakpointProperties
import com.intellij.xdebugger.breakpoints.XLineBreakpoint
import com.intellij.xdebugger.evaluation.XDebuggerEditorsProviderBase
import com.intellij.xdebugger.frame.*
import com.intellij.xdebugger.impl.XSourcePositionImpl
import com.lordclaude.luahelper.lang.LuaFileType
import com.lordclaude.luahelper.lang.LuaLanguage
import com.lordclaude.luahelper.settings.LuaHelperSettings
import com.intellij.xdebugger.evaluation.XDebuggerEvaluator
import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.TextEditor
import com.intellij.openapi.util.TextRange
import com.intellij.xdebugger.XDebuggerUtil
import java.io.*
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * LuaPanda debug process — full TCP transport + LuaPanda JSON protocol.
 *
 * Architecture:
 *   IntelliJ ↔ [TCP:8818, JSON + "|*|" separator] ↔ LuaPanda.lua (in user's Lua process)
 *
 * Flow:
 *   1. User presses Debug → LuaPandaDebugRunner creates this process
 *   2. sessionInitialized() → start TCP server on config.port
 *   3. Lua calls require('LuaPanda').start('127.0.0.1', 8818) → connects
 *   4. We send 'initSuccess' with config params
 *   5. We send all breakpoints
 *   6. We receive stop/step/breakpoint notifications
 */
class LuaPandaDebugProcess(session: XDebugSession, private val config: LuaPandaConfiguration) :
    XDebugProcess(session) {

    private val TCP_SPLIT = "|*|"
    private val gson = Gson()
    private val isRunning = AtomicBoolean(false)
    private val isConnected = AtomicBoolean(false)

    private var serverSocket: ServerSocket? = null
    private var clientSocket: Socket? = null
    private var writer: BufferedWriter? = null
    private var reader: BufferedReader? = null

    // Callback tracking (random ID → callback)
    private val callbackMap = ConcurrentHashMap<String, (JsonObject?) -> Unit>()

    // Pending breakpoints (set before connection established)
    private val pendingBreakpoints = mutableListOf<XLineBreakpoint<*>>()
    private val activeBreakpoints = mutableSetOf<XLineBreakpoint<*>>()

    // Current break stack for stack trace
    @Volatile
    private var currentBreakStack: JsonArray? = null

    private var isNeedB64EncodeStr = true

    override fun getEditorsProvider() = LuaDebuggerEditorsProvider()

    @Suppress("UNCHECKED_CAST")
    override fun getBreakpointHandlers(): Array<XBreakpointHandler<*>> {
        return arrayOf(LuaPandaBreakpointHandler(this))
    }

    override fun sessionInitialized() {
        super.sessionInitialized()
        session.setPauseActionSupported(true)

        // Add Lua traceback filter — makes file:line patterns clickable in console
        session.consoleView?.addMessageFilter(LuaTracebackFilter(session.project))

        print("[Listening] LuaPanda Debugger 已启动，正在等待连接。 Port: ${config.port}\n")
        print("[Tips] 请在 Lua 脚本中添加: require('LuaPanda').start('${config.host}', ${config.port})\n")
        print("[Tips] UAGame 请在命令行中输入 luapanda 连接调试器\n")
        print("[Tips] 安卓调试需要端口转发命令: adb reverse tcp:${config.port} tcp:${config.port}\n")

        // Auto-deploy LuaPanda.lua to project (find existing and overwrite)
        deployDebuggerScript()

        ApplicationManager.getApplication().executeOnPooledThread {
            startServer()
        }
    }

    /**
     * Auto-deploy the bundled LuaPanda.lua to the project.
     * Strategy: Find existing LuaPanda.lua in scriptRoots or basePath and overwrite it.
     * This ensures the project always has the latest debugger script matching the plugin version.
     */
    private fun deployDebuggerScript() {
        try {
            // Read bundled LuaPanda.lua from plugin resources
            val resourceStream = javaClass.classLoader.getResourceAsStream("debugger/LuaPanda.lua")
            if (resourceStream == null) {
                print("[Deploy] 未找到内置 LuaPanda.lua 资源\n")
                return
            }
            val bundledContent = resourceStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }

            val basePath = session.project.basePath?.replace("\\", "/") ?: return
            val scriptRoots = LuaHelperSettings.getInstance().luaScriptRoot
                .split(";")
                .map { it.trim().replace("\\", "/").trimEnd('/') }
                .filter { it.isNotEmpty() }

            // Search for existing LuaPanda.lua
            val searchDirs = mutableListOf<java.io.File>()
            for (root in scriptRoots) {
                val resolved = if (root.contains(":") || root.startsWith("/")) root else "$basePath/$root"
                searchDirs.add(java.io.File(resolved))
            }
            searchDirs.add(java.io.File(basePath))

            var targetFile: java.io.File? = null
            for (dir in searchDirs) {
                val found = findFileByNameIO(dir, "LuaPanda.lua")
                if (found != null) {
                    targetFile = found
                    break
                }
            }

            if (targetFile != null && targetFile.exists()) {
                // Compare content — only overwrite if different
                val existingContent = targetFile.readText(Charsets.UTF_8)
                if (existingContent != bundledContent) {
                    targetFile.writeText(bundledContent, Charsets.UTF_8)
                    print("[Deploy] LuaPanda.lua 已自动更新: ${targetFile.absolutePath}\n")
                } else {
                    print("[Deploy] LuaPanda.lua 已是最新版本\n")
                }
            } else {
                // No existing file found — deploy to first scriptRoot if available
                val deployDir = if (scriptRoots.isNotEmpty()) {
                    val root = scriptRoots.first()
                    if (root.contains(":") || root.startsWith("/")) root else "$basePath/$root"
                } else basePath

                val newFile = java.io.File(deployDir, "LuaPanda.lua")
                newFile.parentFile?.mkdirs()
                newFile.writeText(bundledContent, Charsets.UTF_8)
                print("[Deploy] LuaPanda.lua 已部署到: ${newFile.absolutePath}\n")
            }
        } catch (e: Exception) {
            print("[Deploy] 自动部署 LuaPanda.lua 失败: ${e.message}\n")
        }
    }

    // ========== TCP Server ==========

    private fun startServer() {
        isRunning.set(true)
        try {
            serverSocket = ServerSocket(config.port)
            print("[Listening] TCP Server 已在端口 ${config.port} 上启动，等待 Lua 连接...\n")

            // Loop: accept connections, handle disconnect, wait for reconnect
            while (isRunning.get()) {
                val socket = serverSocket!!.accept()
                clientSocket = socket
                writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8))
                reader = BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))

                isConnected.set(true)
                print("[Connected] Lua 调试器已连接! ${socket.remoteSocketAddress}\n")

                // Send init
                sendInitSuccess()

                // Send pending breakpoints
                synchronized(pendingBreakpoints) {
                    for (bp in pendingBreakpoints) {
                        sendBreakpoint(bp)
                    }
                    pendingBreakpoints.clear()
                }

                // Re-send all active breakpoints on reconnect
                val filePaths = activeBreakpoints.mapNotNull { it.sourcePosition?.file?.path?.replace("\\", "/") }.toSet()
                for (path in filePaths) {
                    sendBreakpointsForFile(path)
                }

                // Start receive loop (blocks until disconnect)
                receiveLoop()

                // Connection lost
                isConnected.set(false)
                callbackMap.clear()
                try { writer?.close() } catch (_: Exception) { }
                try { reader?.close() } catch (_: Exception) { }
                try { clientSocket?.close() } catch (_: Exception) { }
                writer = null
                reader = null
                clientSocket = null

                if (isRunning.get()) {
                    print("[Disconnected] 连接已断开，等待重新连接...\n")
                }
            }

        } catch (e: Exception) {
            if (isRunning.get()) {
                print("[Error] TCP Server 错误: ${e.message}\n", ConsoleViewContentType.ERROR_OUTPUT)
            }
        } finally {
            isConnected.set(false)
        }
    }

    private fun sendInitSuccess() {
        val info = JsonObject().apply {
            addProperty("stopOnEntry", config.stopOnEntry.toString())
            addProperty("luaFileExtension", "")
            addProperty("cwd", session.project.basePath ?: "")
            addProperty("isNeedB64EncodeStr", isNeedB64EncodeStr.toString())
            addProperty("TempFilePath", session.project.basePath ?: "")
            addProperty("logLevel", "1")
            addProperty("pathCaseSensitivity", "false")
            addProperty("OSType", if (SystemInfoRt.isWindows) "Windows_NT" else if (SystemInfoRt.isMac) "Darwin" else "Linux")
            addProperty("clibPath", "")
            addProperty("useCHook", config.useCHook.toString())
            addProperty("adapterVersion", "3.2.0")
            addProperty("autoPathMode", "true")
            addProperty("distinguishSameNameFile", "false")
            addProperty("truncatedOPath", "")
            addProperty("DevelopmentMode", "false")
        }
        sendCommand("initSuccess", info)
    }

    // ========== Send ==========

    private fun sendCommand(cmd: String, info: JsonObject, callback: ((JsonObject?) -> Unit)? = null) {
        try {
            val msg = JsonObject()
            if (callback != null) {
                val callbackId = (Math.random() * 999999990 + 10).toInt().toString()
                msg.addProperty("callbackId", callbackId)
                callbackMap[callbackId] = callback
            }
            msg.addProperty("cmd", cmd)
            msg.add("info", info)

            val str = gson.toJson(msg) + " $TCP_SPLIT\n"
            synchronized(this) {
                writer?.write(str)
                writer?.flush()
            }
        } catch (e: Exception) {
            if (isConnected.get()) {
                print("[Error] 发送消息失败: ${e.message}\n", ConsoleViewContentType.ERROR_OUTPUT)
            }
        }
    }

    // ========== Receive ==========

    private fun receiveLoop() {
        val buffer = StringBuilder()
        try {
            val charBuf = CharArray(4096)
            while (isRunning.get() && isConnected.get()) {
                val bytesRead = reader?.read(charBuf) ?: -1
                if (bytesRead == -1) break

                buffer.append(charBuf, 0, bytesRead)

                // Split by |*|
                var data = buffer.toString()
                var pos = data.indexOf(TCP_SPLIT)
                while (pos >= 0) {
                    val message = data.substring(0, pos).trim()
                    data = data.substring(pos + TCP_SPLIT.length)
                    if (message.isNotEmpty()) {
                        processMessage(message)
                    }
                    pos = data.indexOf(TCP_SPLIT)
                }
                buffer.clear()
                buffer.append(data)
            }
        } catch (e: Exception) {
            if (isRunning.get()) {
                print("[Error] 接收消息错误: ${e.message}\n", ConsoleViewContentType.ERROR_OUTPUT)
            }
        }
    }

    private fun processMessage(data: String) {
        try {
            val jsonElement = JsonParser.parseString(data)

            // LuaPanda may send JsonArray at top level (e.g. variable responses)
            if (!jsonElement.isJsonObject) return

            val json = jsonElement.asJsonObject

            // Check callback — info can be JsonObject OR JsonArray
            val callbackId = json.get("callbackId")?.asString
            if (callbackId != null && callbackId != "0") {
                val cb = callbackMap.remove(callbackId)
                val info = json.get("info")
                // Wrap in JsonObject if it's an array, so callback can handle both
                val infoObj = when {
                    info == null || info.isJsonNull -> null
                    info.isJsonObject -> info.asJsonObject
                    info.isJsonArray -> JsonObject().apply { add("info", info) }
                    else -> null
                }
                cb?.invoke(infoObj)
                return
            }

            val cmd = json.get("cmd")?.asString ?: return
            when (cmd) {
                "stopOnBreakpoint", "stopOnEntry", "stopOnStep", "stopOnStepIn", "stopOnStepOut", "stopOnCodeBreakpoint" -> {
                    val stack = json.getAsJsonArray("stack")
                    handleStop(stack, cmd)
                }
                "refreshLuaMemory" -> { /* ignore */ }
                "tip" -> {
                    val info = json.getAsJsonObject("info")
                    print("[Tip] ${info?.get("logInfo")?.asString ?: ""}\n")
                }
                "tipError" -> {
                    val info = json.getAsJsonObject("info")
                    print("[Error] ${info?.get("logInfo")?.asString ?: ""}\n", ConsoleViewContentType.ERROR_OUTPUT)
                }
                "output" -> {
                    val info = json.getAsJsonObject("info")
                    print("[Output] ${info?.get("logInfo")?.asString ?: ""}\n")
                }
                "debug_console" -> {
                    val info = json.getAsJsonObject("info")
                    print("${info?.get("logInfo")?.asString ?: ""}\n")
                }
            }
        } catch (e: Exception) {
            print("[Error] 解析消息失败: ${e.message}\n", ConsoleViewContentType.ERROR_OUTPUT)
        }
    }

    // ========== Stop Handler ==========

    private fun handleStop(stack: JsonArray?, reason: String) {
        if (stack == null || stack.size() == 0) return
        currentBreakStack = stack

        val frames = mutableListOf<XStackFrame>()
        for (i in 0 until stack.size()) {
            val frame = stack[i].asJsonObject
            val file = frame.get("file")?.asString ?: continue
            val line = frame.get("line")?.asInt ?: continue
            val rawName = frame.get("name")?.asString
            val lineDefined = frame.get("linedefined")?.asString?.toIntOrNull() ?: 0

            val sourcePosition = findSourcePosition(file, line - 1) // LuaPanda is 1-based

            val name = when {
                rawName.isNullOrEmpty() || rawName == "?" || rawName == "文件名" || rawName == "Lua" || rawName == "anonymous" ->
                    extractFunctionName(sourcePosition, lineDefined) ?: "<anonymous>"
                else -> rawName
            }

            frames.add(LuaPandaStackFrame(name, sourcePosition, i, this))
        }

        if (frames.isEmpty()) {
            // Can't find source, continue running
            sendContinue()
            return
        }

        val executionStack = LuaPandaExecutionStack(frames)
        val suspendContext = LuaPandaSuspendContext(executionStack)

        // Find matching breakpoint
        val topFrame = frames.first()
        val topPosition = topFrame.sourcePosition
        val matchingBp = if (topPosition != null && reason == "stopOnBreakpoint") {
            activeBreakpoints.find { bp ->
                bp.sourcePosition?.file == topPosition.file && bp.sourcePosition?.line == topPosition.line
            }
        } else null

        ApplicationManager.getApplication().invokeLater {
            if (matchingBp != null) {
                session.breakpointReached(matchingBp, null, suspendContext)
            } else {
                session.positionReached(suspendContext)
            }
        }
    }

    private fun findSourcePosition(filePath: String, line: Int): XSourcePosition? {
        val cleaned = filePath
            .removePrefix("@")           // Lua debug.getinfo often prefixes with @
            .replace("\\", "/")
            .trim()

        val basePath = session.project.basePath?.replace("\\", "/")
        val scriptRoots = LuaHelperSettings.getInstance().luaScriptRoot
            .split(";")
            .map { it.trim().replace("\\", "/").trimEnd('/') }
            .filter { it.isNotEmpty() }

        print("[PathResolve] input=\"$filePath\" cleaned=\"$cleaned\" basePath=\"$basePath\" scriptRoots=$scriptRoots\n")

        // 1. Try absolute path directly
        var vf = findVF(cleaned)
        if (vf != null) {
            print("[PathResolve] HIT level 1 (absolute): ${vf.path}\n")
            return XSourcePositionImpl.create(vf, line)
        }

        // 2. Try user-configured Lua Script Roots (supports multiple paths)
        for (scriptRoot in scriptRoots) {
            val resolvedRoot = if (scriptRoot.contains(":") || scriptRoot.startsWith("/")) {
                scriptRoot
            } else if (basePath != null) {
                "$basePath/$scriptRoot"
            } else continue

            // 2a. Direct: scriptRoot + cleaned (case-insensitive on Windows)
            vf = findVFCaseInsensitive("$resolvedRoot/$cleaned")
            if (vf != null) {
                print("[PathResolve] HIT level 2a (scriptRoot+path): ${vf.path}\n")
                return XSourcePositionImpl.create(vf, line)
            }

            // 2b. Strip overlapping prefix segments
            val segments = cleaned.split("/")
            for (i in 1 until segments.size) {
                val subPath = segments.subList(i, segments.size).joinToString("/")
                vf = findVF("$resolvedRoot/$subPath")
                if (vf != null) {
                    print("[PathResolve] HIT level 2b (scriptRoot+strip[$i]): ${vf.path}\n")
                    return XSourcePositionImpl.create(vf, line)
                }
            }

            // 2c. IO search within scriptRoot by filename
            val fileName = cleaned.substringAfterLast("/")
            if (fileName.isNotEmpty()) {
                val ioResult = findFileByNameIO(java.io.File(resolvedRoot), fileName)
                if (ioResult != null) {
                    vf = LocalFileSystem.getInstance().refreshAndFindFileByPath(
                        ioResult.absolutePath.replace("\\", "/"))
                    if (vf != null) {
                        print("[PathResolve] HIT level 2c (scriptRoot IO search): ${vf.path}\n")
                        return XSourcePositionImpl.create(vf, line)
                    }
                }
            }
        }

        // 3. Try combining with project basePath
        if (basePath != null) {
            vf = findVF("$basePath/$cleaned")
            if (vf != null) {
                print("[PathResolve] HIT level 3 (basePath+path): ${vf.path}\n")
                return XSourcePositionImpl.create(vf, line)
            }
        }

        // 4. Strip overlapping prefix segments and retry with basePath
        if (basePath != null) {
            val segments = cleaned.split("/")
            for (i in 1 until segments.size) {
                val subPath = segments.subList(i, segments.size).joinToString("/")
                vf = findVF("$basePath/$subPath")
                if (vf != null) {
                    print("[PathResolve] HIT level 4 (basePath+strip[$i]): ${vf.path}\n")
                    return XSourcePositionImpl.create(vf, line)
                }
            }
        }

        // 5. IO search from basePath by filename (no VFS dependency at all)
        if (basePath != null) {
            val fileName = cleaned.substringAfterLast("/")
            if (fileName.isNotEmpty()) {
                val ioResult = findFileByNameIO(java.io.File(basePath), fileName)
                if (ioResult != null) {
                    vf = LocalFileSystem.getInstance().refreshAndFindFileByPath(
                        ioResult.absolutePath.replace("\\", "/"))
                    if (vf != null) {
                        print("[PathResolve] HIT level 5 (basePath IO search): ${vf.path}\n")
                        return XSourcePositionImpl.create(vf, line)
                    }
                }
            }
        }

        print("[PathResolve] MISS — no match found for \"$cleaned\"\n", ConsoleViewContentType.ERROR_OUTPUT)
        return null
    }

    /** Try VFS findFileByPath. On Windows, VFS is case-insensitive so this usually works. */
    private fun findVF(path: String): com.intellij.openapi.vfs.VirtualFile? {
        val normalized = path.replace("//", "/")
        return LocalFileSystem.getInstance().findFileByPath(normalized)
    }

    /** Try VFS findFileByPath with case-insensitive fallback using IO */
    private fun findVFCaseInsensitive(path: String): com.intellij.openapi.vfs.VirtualFile? {
        // VFS on Windows is already case-insensitive, try directly first
        val vf = findVF(path)
        if (vf != null) return vf

        // Fallback: check if file exists on disk (case-insensitive) and refresh VFS for it
        val ioFile = java.io.File(path.replace("/", java.io.File.separator))
        if (ioFile.exists()) {
            return LocalFileSystem.getInstance().refreshAndFindFileByPath(
                ioFile.absolutePath.replace("\\", "/"))
        }
        return null
    }

    /** Pure java.io.File search — no VFS dependency, works even before project indexing.
     *  Case-insensitive filename matching (Windows/macOS file systems are case-insensitive). */
    private fun findFileByNameIO(dir: java.io.File, fileName: String): java.io.File? {
        val children = dir.listFiles() ?: return null
        for (child in children) {
            if (child.isDirectory) {
                if (child.name.startsWith(".")) continue
                val found = findFileByNameIO(child, fileName)
                if (found != null) return found
            } else if (child.name.equals(fileName, ignoreCase = true)) {
                return child
            }
        }
        return null
    }

    /**
     * Extract function name from source file at the given lineDefined.
     * Reads the line where the function is defined and uses regex to extract the name.
     * Handles: function xxx:yyy(), function xxx.yyy(), function yyy(), local function yyy()
     */
    private fun extractFunctionName(sourcePosition: XSourcePosition?, lineDefined: Int): String? {
        if (sourcePosition == null || lineDefined <= 0) return null

        try {
            val vf = sourcePosition.file
            val document = com.intellij.openapi.fileEditor.FileDocumentManager.getInstance().getDocument(vf)
                ?: return null

            // lineDefined is 1-based from Lua
            val lineIndex = lineDefined - 1
            if (lineIndex < 0 || lineIndex >= document.lineCount) return null

            val lineStart = document.getLineStartOffset(lineIndex)
            val lineEnd = document.getLineEndOffset(lineIndex)
            val lineText = document.getText(TextRange(lineStart, lineEnd))

            // Match patterns:
            //   function ClassName:MethodName(
            //   function ClassName.MethodName(
            //   function FuncName(
            //   local function FuncName(
            val patterns = listOf(
                Regex("""function\s+(\w+[.:]\w+)\s*\("""),
                Regex("""function\s+(\w+)\s*\("""),
                Regex("""local\s+(\w+)\s*=\s*function""")
            )

            for (pattern in patterns) {
                val match = pattern.find(lineText)
                if (match != null) {
                    return match.groupValues[1]
                }
            }
        } catch (_: Exception) {
            // Ignore errors
        }
        return null
    }

    // ========== Debug Actions ==========

    override fun startPausing() {
        // LuaPanda uses "stopOnStep" to break at next line (equivalent to pause)
        sendCommand("stopOnStep", JsonObject())
    }

    override fun startStepOver(context: XSuspendContext?) {
        sendCommand("stopOnStep", JsonObject())
    }

    override fun startStepInto(context: XSuspendContext?) {
        sendCommand("stopOnStepIn", JsonObject())
    }

    override fun startStepOut(context: XSuspendContext?) {
        sendCommand("stopOnStepOut", JsonObject())
    }

    override fun resume(context: XSuspendContext?) {
        sendContinue()
    }

    override fun runToPosition(position: XSourcePosition, context: XSuspendContext?) {
        // Send a temporary breakpoint at target position, then continue
        val filePath = position.file.path.replace("\\", "/")
        val line = position.line + 1 // to 1-based

        val bksArray = JsonArray()
        // Add all existing breakpoints for this file
        for (bp in activeBreakpoints) {
            val bpPath = bp.sourcePosition?.file?.path?.replace("\\", "/") ?: continue
            if (bpPath == filePath) {
                val bpObj = JsonObject().apply {
                    addProperty("line", (bp.sourcePosition?.line ?: 0) + 1)
                    addProperty("verified", true)
                    addProperty("type", 2)
                }
                bksArray.add(bpObj)
            }
        }
        // Add the "run to cursor" temporary breakpoint
        val tempBp = JsonObject().apply {
            addProperty("line", line)
            addProperty("verified", true)
            addProperty("type", 2)
        }
        bksArray.add(tempBp)

        val info = JsonObject().apply {
            addProperty("path", filePath)
            add("bks", bksArray)
        }
        sendCommand("setBreakPoint", info)
        sendContinue()
    }

    private fun sendContinue() {
        sendCommand("continue", JsonObject())
    }

    override fun stop() {
        isRunning.set(false)
        isConnected.set(false)
        try {
            sendCommand("stopRun", JsonObject())
        } catch (_: Exception) { }
        try { writer?.close() } catch (_: Exception) { }
        try { reader?.close() } catch (_: Exception) { }
        try { clientSocket?.close() } catch (_: Exception) { }
        try { serverSocket?.close() } catch (_: Exception) { }
        callbackMap.clear()
    }

    // ========== Breakpoints ==========

    fun addBreakpoint(breakpoint: XLineBreakpoint<*>) {
        activeBreakpoints.add(breakpoint)
        if (isConnected.get()) {
            sendBreakpoint(breakpoint)
        } else {
            synchronized(pendingBreakpoints) {
                pendingBreakpoints.add(breakpoint)
            }
        }
    }

    fun removeBreakpoint(breakpoint: XLineBreakpoint<*>) {
        activeBreakpoints.remove(breakpoint)
        // LuaPanda protocol: resend all breakpoints for that file
        if (isConnected.get()) {
            val pos = breakpoint.sourcePosition ?: return
            val filePath = pos.file.path.replace("\\", "/")
            sendBreakpointsForFile(filePath)
        }
    }

    private fun sendBreakpoint(breakpoint: XLineBreakpoint<*>) {
        val pos = breakpoint.sourcePosition ?: return
        val filePath = pos.file.path.replace("\\", "/")
        sendBreakpointsForFile(filePath)
    }

    private fun sendBreakpointsForFile(filePath: String) {
        val bksArray = JsonArray()
        for (bp in activeBreakpoints) {
            val bpPath = bp.sourcePosition?.file?.path?.replace("\\", "/") ?: continue
            if (bpPath == filePath) {
                val bpObj = JsonObject().apply {
                    addProperty("line", (bp.sourcePosition?.line ?: 0) + 1) // to 1-based
                    addProperty("verified", true)
                    addProperty("type", 2) // lineBreakpoint
                    // Conditional breakpoint support
                    // Format: plain expression → condition
                    //         "hit:N" or "hitcount:N" → hitCondition (N = number)
                    val rawCondition = bp.conditionExpression?.expression
                    if (!rawCondition.isNullOrBlank()) {
                        val hitMatch = Regex("""^(?:hit|hitcount|hitCount)\s*[:=]\s*(\d+)$""", RegexOption.IGNORE_CASE)
                            .matchEntire(rawCondition.trim())
                        if (hitMatch != null) {
                            addProperty("hitCondition", hitMatch.groupValues[1])
                        } else {
                            addProperty("condition", rawCondition)
                        }
                    }
                    // Log point support
                    val logMessage = bp.logExpressionObject?.expression
                    if (!logMessage.isNullOrBlank()) {
                        addProperty("logMessage", logMessage)
                    }
                }
                bksArray.add(bpObj)
            }
        }

        val info = JsonObject().apply {
            addProperty("path", filePath)
            add("bks", bksArray)
        }
        sendCommand("setBreakPoint", info)
    }

    // ========== Variable Display ==========

    fun getVariables(variableRef: Int, frameId: Int, callback: (JsonArray?) -> Unit) {
        val info = JsonObject().apply {
            addProperty("varRef", variableRef.toString())
            addProperty("stackId", frameId.toString())
        }
        sendCommand("getVariable", info) { responseInfo ->
            if (responseInfo != null) {
                try {
                    // Response comes as { "info": [...] } — the info IS the array
                    val infoArray = when {
                        responseInfo.isJsonArray -> responseInfo.asJsonArray
                        responseInfo.has("info") && responseInfo.get("info").isJsonArray -> responseInfo.getAsJsonArray("info")
                        else -> null
                    }
                    callback(infoArray)
                } catch (_: Exception) {
                    callback(null)
                }
            } else {
                callback(null)
            }
        }
    }

    /**
     * Set a variable's value via LuaPanda's setVariable command.
     */
    fun setVariable(varName: String, newValue: String, varRef: Int, stackId: Int, callback: (Boolean) -> Unit) {
        val info = JsonObject().apply {
            addProperty("varName", varName)
            addProperty("newValue", newValue)
            addProperty("varRef", varRef.toString())
            addProperty("stackId", stackId.toString())
        }
        sendCommand("setVariable", info) { responseInfo ->
            // LuaPanda responds with success info
            val success = responseInfo != null
            callback(success)
        }
    }

    // ========== Expression Evaluation ==========

    /**
     * Evaluate a Lua expression via LuaPanda's runREPLExpression command.
     * Used by LuaPandaEvaluator for Debug Console, Watch panel, and Hover.
     *
     * @param expression  The Lua expression to evaluate (e.g. "self.xxx", "#myTable")
     * @param stackLevel  Stack frame level (0-based from LuaPandaStackFrame.level)
     * @param callback    Receives the evaluation result callback
     */
    fun evaluateExpression(
        expression: String,
        stackLevel: Int,
        callback: XDebuggerEvaluator.XEvaluationCallback
    ) {
        val stackId = stackLevel + 2  // LuaPanda internal offset
        val info = JsonObject().apply {
            addProperty("Expression", expression)
            addProperty("stackId", stackId.toString())
        }
        sendCommand("runREPLExpression", info) { responseInfo ->
            ApplicationManager.getApplication().invokeLater {
                try {
                    // Response format: { "info": [{ name, type, value, variablesReference, isSuccess }] }
                    val infoArray = when {
                        responseInfo == null -> null
                        responseInfo.has("info") && responseInfo.get("info").isJsonArray ->
                            responseInfo.getAsJsonArray("info")
                        else -> null
                    }

                    if (infoArray == null || infoArray.size() == 0) {
                        callback.errorOccurred("No result")
                        return@invokeLater
                    }

                    val firstResult = infoArray[0].asJsonObject
                    val isSuccess = firstResult.get("isSuccess")?.asString
                    val value = firstResult.get("value")?.asString ?: "nil"
                    val type = firstResult.get("type")?.asString ?: ""
                    val varRef = firstResult.get("variablesReference")?.asString?.toIntOrNull() ?: 0

                    if (isSuccess == "false") {
                        callback.errorOccurred(value)
                        return@invokeLater
                    }

                    // Decode Base64 string values if needed
                    val displayValue = if (isNeedB64EncodeStr && type == "string") {
                        try {
                            String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8)
                        } catch (_: Exception) { value }
                    } else value

                    val xValue = LuaPandaValue(
                        expression, displayValue, type, varRef, stackId, this
                    )
                    callback.evaluated(xValue)
                } catch (e: Exception) {
                    callback.errorOccurred(e.message ?: "Evaluation error")
                }
            }
        }
    }

    // ========== Helpers ==========

    private fun print(text: String, contentType: ConsoleViewContentType = ConsoleViewContentType.SYSTEM_OUTPUT) {
        session.consoleView?.print(text, contentType)
    }
}

// ========== Breakpoint Handler ==========

class LuaPandaBreakpointHandler(private val process: LuaPandaDebugProcess) :
    XBreakpointHandler<XLineBreakpoint<XBreakpointProperties<*>>>(LuaPandaBreakpointType::class.java) {

    override fun registerBreakpoint(breakpoint: XLineBreakpoint<XBreakpointProperties<*>>) {
        process.addBreakpoint(breakpoint)
    }

    override fun unregisterBreakpoint(breakpoint: XLineBreakpoint<XBreakpointProperties<*>>, temporary: Boolean) {
        process.removeBreakpoint(breakpoint)
    }
}

// ========== Editors Provider ==========

class LuaDebuggerEditorsProvider : XDebuggerEditorsProviderBase() {
    override fun createExpressionCodeFragment(
        project: Project, text: String, context: PsiElement?, isPhysical: Boolean
    ): PsiFile {
        return PsiFileFactory.getInstance(project)
            .createFileFromText("fragment.lua", LuaLanguage.INSTANCE, text)
    }

    override fun getFileType(): FileType = LuaFileType.INSTANCE
}

// ========== Stack Frame ==========

class LuaPandaStackFrame(
    private val functionName: String,
    private val position: XSourcePosition?,
    val level: Int,
    private val debugProcess: LuaPandaDebugProcess
) : XStackFrame() {

    private val evaluator = LuaPandaEvaluator(this, debugProcess)

    /** Cached variable name → source position mapping for inline values */
    val variablePositions: Map<String, XSourcePosition> by lazy { scanVariablePositions() }

    override fun getEvaluator(): XDebuggerEvaluator = evaluator

    override fun getSourcePosition(): XSourcePosition? = position

    /**
     * Scan the editor's syntax highlighter tokens to find identifier positions
     * up to the current breakpoint line. Used for inline variable display.
     * (Highlighter-based approach — same as EmmyLua2's LuaHighlighterDebugVariablePositionProvider)
     */
    private fun scanVariablePositions(): Map<String, XSourcePosition> {
        val result = mutableMapOf<String, XSourcePosition>()
        val pos = position ?: return result
        val project = debugProcess.session.project

        try {
            val editors = FileEditorManager.getInstance(project).getEditors(pos.file)
            val editor = editors.filterIsInstance<TextEditor>().firstOrNull()?.editor as? EditorEx
                ?: return result

            val endLineOffset = editor.document.getLineEndOffset(pos.line)
            val highlighter = editor.highlighter
            val iterator = highlighter.createIterator(0)

            while (!iterator.atEnd()) {
                if (iterator.end > endLineOffset) break

                val tokenType = iterator.tokenType
                val tokenStr = tokenType.toString()
                // Match identifier tokens (ID, IDENTIFIER, NAME)
                if (tokenStr.contains("ID", ignoreCase = true) ||
                    tokenStr.contains("IDENTIFIER", ignoreCase = true) ||
                    tokenStr.contains("NAME", ignoreCase = true)) {

                    val textRange = TextRange(iterator.start, iterator.end)
                    val varName = editor.document.getText(textRange).trim()

                    if (varName.isNotBlank() && varName !in LUA_KEYWORDS) {
                        // Keep the LAST occurrence (closest to breakpoint line)
                        val xPos = XDebuggerUtil.getInstance().createPosition(pos.file, 
                            editor.document.getLineNumber(iterator.start),
                            iterator.start - editor.document.getLineStartOffset(editor.document.getLineNumber(iterator.start)))
                        if (xPos != null) {
                            result[varName] = xPos
                        }
                    }
                }
                iterator.advance()
            }
        } catch (_: Exception) {
            // Ignore errors during scanning
        }
        return result
    }

    companion object {
        private val LUA_KEYWORDS = setOf(
            "and", "break", "do", "else", "elseif", "end", "false",
            "for", "function", "if", "in", "local", "nil", "not",
            "or", "repeat", "return", "then", "true", "until", "while",
            "goto", "self"
        )
    }

    override fun customizePresentation(component: com.intellij.ui.ColoredTextContainer) {
        val fileName = position?.file?.name ?: "?"
        val line = (position?.line ?: 0) + 1
        component.append("$functionName", com.intellij.ui.SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)
        component.append(" ($fileName:$line)", com.intellij.ui.SimpleTextAttributes.GRAYED_ATTRIBUTES)
        if (position != null) {
            component.setIcon(com.intellij.icons.AllIcons.Debugger.Frame)
        }
    }

    override fun computeChildren(node: XCompositeNode) {
        // LuaPanda varRef convention:
        //   10000-20000: local variables
        //   20000-30000: global variables
        //   30000+:      upvalues
        // stackId = level + 2 (offset for LuaPanda internal stack frames)
        val stackId = level + 2

        val childrenList = XValueChildrenList()
        val groupsToFetch = listOf(
            Triple("Local", 10001, stackId),
            Triple("Global", 20001, stackId),
            Triple("Upvalue", 30001, stackId)
        )

        var completed = 0
        val totalGroups = groupsToFetch.size

        for ((groupName, varRef, sId) in groupsToFetch) {
            debugProcess.getVariables(varRef, sId) { variables ->
                synchronized(childrenList) {
                    if (variables != null && variables.size() > 0) {
                        val group = LuaPandaVariableGroup(groupName, variables, sId, debugProcess, this@LuaPandaStackFrame)
                        childrenList.addTopGroup(group)
                    }
                    completed++
                    if (completed >= totalGroups) {
                        ApplicationManager.getApplication().invokeLater {
                            node.addChildren(childrenList, true)
                        }
                    }
                }
            }
        }
    }
}

// ========== Variable Group (Local / Global / Upvalue) ==========

class LuaPandaVariableGroup(
    private val groupName: String,
    private val variables: JsonArray,
    private val stackId: Int,
    private val debugProcess: LuaPandaDebugProcess,
    private val stackFrame: LuaPandaStackFrame? = null
) : XValueGroup(groupName) {

    override fun isAutoExpand(): Boolean = groupName == "Local"

    override fun computeChildren(node: XCompositeNode) {
        val list = XValueChildrenList()
        for (i in 0 until variables.size()) {
            try {
                val varObj = variables[i].asJsonObject
                val name = varObj.get("name")?.asString ?: "[$i]"
                val value = varObj.get("value")?.asString ?: ""
                val type = varObj.get("type")?.asString ?: ""
                val varRef = varObj.get("variablesReference")?.asString?.toIntOrNull() ?: 0

                list.add(name, LuaPandaValue(name, value, type, varRef, stackId, debugProcess, stackFrame))
            } catch (_: Exception) {
                // Skip malformed entries
            }
        }
        node.addChildren(list, true)
    }
}

// ========== Variable Value ==========

class LuaPandaValue(
    private val varName: String,
    private val varValue: String,
    private val varType: String,
    private val variablesReference: Int,
    private val stackId: Int,
    private val debugProcess: LuaPandaDebugProcess,
    private val stackFrame: LuaPandaStackFrame? = null
) : XNamedValue(varName) {

    override fun getEvaluationExpression(): String = varName

    override fun computeSourcePosition(navigatable: XNavigatable) {
        val frame = stackFrame ?: return
        val pos = frame.variablePositions[varName]
        if (pos != null) {
            navigatable.setSourcePosition(pos)
        }
    }

    override fun computePresentation(node: XValueNode, place: XValuePlace) {
        val icon = when (varType) {
            "table" -> com.intellij.icons.AllIcons.Debugger.Db_array
            "function" -> com.intellij.icons.AllIcons.Nodes.Function
            "string" -> com.intellij.icons.AllIcons.Debugger.Db_primitive
            "number" -> com.intellij.icons.AllIcons.Debugger.Db_primitive
            "boolean" -> com.intellij.icons.AllIcons.Debugger.Db_primitive
            else -> com.intellij.icons.AllIcons.Debugger.Value
        }
        val hasChildren = variablesReference > 0 && variablesReference < 10000
        node.setPresentation(icon, varType, varValue, hasChildren)
    }

    override fun getModifier(): XValueModifier? {
        // Only allow modification for simple types (not table/function)
        if (varType == "table" || varType == "function" || varType == "userdata") return null
        return object : XValueModifier() {
            override fun getInitialValueEditorText(): String = varValue

            override fun setValue(expression: String, callback: XModificationCallback) {
                debugProcess.setVariable(varName, expression, variablesReference, stackId) { success ->
                    ApplicationManager.getApplication().invokeLater {
                        if (success) {
                            callback.valueModified()
                        } else {
                            callback.errorOccurred("Failed to set variable value")
                        }
                    }
                }
            }
        }
    }

    override fun computeChildren(node: XCompositeNode) {
        if (variablesReference <= 0 || variablesReference >= 10000) {
            node.addChildren(XValueChildrenList.EMPTY, true)
            return
        }

        debugProcess.getVariables(variablesReference, stackId) { variables ->
            ApplicationManager.getApplication().invokeLater {
                if (variables != null && variables.size() > 0) {
                    val list = XValueChildrenList()
                    for (i in 0 until variables.size()) {
                        try {
                            val varObj = variables[i].asJsonObject
                            val name = varObj.get("name")?.asString ?: "[$i]"
                            val value = varObj.get("value")?.asString ?: ""
                            val type = varObj.get("type")?.asString ?: ""
                            val ref = varObj.get("variablesReference")?.asString?.toIntOrNull() ?: 0
                            list.add(name, LuaPandaValue(name, value, type, ref, stackId, debugProcess))
                        } catch (_: Exception) {}
                    }
                    node.addChildren(list, true)
                } else {
                    node.addChildren(XValueChildrenList.EMPTY, true)
                }
            }
        }
    }
}

// ========== Execution Stack ==========

class LuaPandaExecutionStack(private val frames: List<XStackFrame>) : XExecutionStack("LuaPandaStack") {

    override fun getTopFrame(): XStackFrame? = frames.firstOrNull()

    override fun computeStackFrames(firstFrameIndex: Int, container: XStackFrameContainer) {
        container.addStackFrames(frames, true)
    }
}

// ========== Suspend Context ==========

class LuaPandaSuspendContext(private val stack: LuaPandaExecutionStack) : XSuspendContext() {
    override fun getActiveExecutionStack(): XExecutionStack = stack
}

// ========== Expression Evaluator ==========

/**
 * Evaluator for LuaPanda debugger — enables Debug Console, Watch panel, and Hover evaluation.
 *
 * Sends 'runREPLExpression' command to LuaPanda.lua which uses loadstring() + env sandbox
 * to evaluate expressions in the context of the current stack frame.
 */
class LuaPandaEvaluator(
    private val frame: LuaPandaStackFrame,
    private val process: LuaPandaDebugProcess
) : XDebuggerEvaluator() {

    override fun evaluate(expression: String, callback: XEvaluationCallback, expressionPosition: XSourcePosition?) {
        // Preprocess: convert a:xx → a.xx (Lua method sugar), unless it's a method call a:xx()
        var expr = expression.trim()
        if (!expr.endsWith(')')) {
            val lastColon = expr.lastIndexOf(':')
            val lastDot = expr.lastIndexOf('.')
            if (lastColon > lastDot) {
                expr = expr.replaceRange(lastColon, lastColon + 1, ".")
            }
        }

        process.evaluateExpression(expr, frame.level, callback)
    }
}

// ========== Lua Traceback Console Filter ==========

/**
 * Console filter that makes Lua file:line patterns clickable.
 * Matches patterns like:
 *   - path/to/file.lua:123
 *   - [string "path/to/file.lua"]:123
 *   - @path/to/file.lua:123
 */
class LuaTracebackFilter(private val project: Project) : Filter {

    // Match: optional @, path with .lua extension, colon, line number
    private val pattern = Regex("""@?([^\s:"\]]+\.lua):(\d+)""")

    override fun applyFilter(line: String, entireLength: Int): Filter.Result? {
        val lineStart = entireLength - line.length
        val results = mutableListOf<Filter.ResultItem>()

        for (match in pattern.findAll(line)) {
            val filePath = match.groupValues[1]
            val lineNum = match.groupValues[2].toIntOrNull() ?: continue
            val startOffset = lineStart + match.range.first
            val endOffset = lineStart + match.range.last + 1

            val hyperlink = LuaFileHyperlinkInfo(project, filePath, lineNum - 1) // to 0-based
            results.add(Filter.ResultItem(startOffset, endOffset, hyperlink))
        }

        return if (results.isNotEmpty()) Filter.Result(results) else null
    }
}

/**
 * Hyperlink that navigates to a Lua file at a specific line.
 * Uses the same path resolution logic as the debugger.
 */
class LuaFileHyperlinkInfo(
    private val project: Project,
    private val filePath: String,
    private val line: Int
) : HyperlinkInfo {

    override fun navigate(project: Project) {
        val basePath = project.basePath?.replace("\\", "/") ?: return
        val scriptRoot = LuaHelperSettings.getInstance().luaScriptRoot.trim().replace("\\", "/").trimEnd('/')
        val cleaned = filePath.removePrefix("@").replace("\\", "/").trim()

        // Try to find the file using multiple strategies
        var vf: com.intellij.openapi.vfs.VirtualFile? = null

        // 1. Absolute path
        vf = LocalFileSystem.getInstance().findFileByPath(cleaned)

        // 2. scriptRoot + path
        if (vf == null && scriptRoot.isNotEmpty()) {
            val resolvedRoot = if (scriptRoot.contains(":") || scriptRoot.startsWith("/")) scriptRoot
                else "$basePath/$scriptRoot"
            vf = LocalFileSystem.getInstance().findFileByPath("$resolvedRoot/$cleaned")
        }

        // 3. basePath + path
        if (vf == null) {
            vf = LocalFileSystem.getInstance().findFileByPath("$basePath/$cleaned")
        }

        // 4. IO filename search in scriptRoot or basePath
        if (vf == null) {
            val fileName = cleaned.substringAfterLast("/")
            if (fileName.isNotEmpty()) {
                val searchRoot = if (scriptRoot.isNotEmpty()) {
                    if (scriptRoot.contains(":") || scriptRoot.startsWith("/")) scriptRoot
                    else "$basePath/$scriptRoot"
                } else basePath

                val ioFile = findFileByNameIO(java.io.File(searchRoot), fileName)
                if (ioFile != null) {
                    vf = LocalFileSystem.getInstance().refreshAndFindFileByPath(
                        ioFile.absolutePath.replace("\\", "/"))
                }
            }
        }

        if (vf != null) {
            val pos = XSourcePositionImpl.create(vf, line)
            if (pos != null) {
                pos.createNavigatable(project).navigate(true)
            }
        }
    }

    private fun findFileByNameIO(dir: java.io.File, fileName: String): java.io.File? {
        val children = dir.listFiles() ?: return null
        for (child in children) {
            if (child.isDirectory) {
                if (child.name.startsWith(".")) continue
                val found = findFileByNameIO(child, fileName)
                if (found != null) return found
            } else if (child.name.equals(fileName, ignoreCase = true)) {
                return child
            }
        }
        return null
    }
}
