package com.lordclaude.luahelper.navigation

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.editor.Document
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileDocumentManagerListener
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectRootManager
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.openapi.vfs.newvfs.BulkFileListener
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import com.intellij.util.concurrency.AppExecutorUtil
import com.lordclaude.luahelper.settings.LuaHelperSettings
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Indexes EmmyLua-style @class inheritance, variable/require/base aliases, and Lua/UnLua Class(...)
 * inheritance along with class method declarations across the project for gutter navigation,
 * Ctrl+Click / Go to Super, and hierarchy-aware Find/Show Usages.
 */
class LuaOverrideIndex(private val project: Project) : Disposable {
    data class MethodKey(val className: String, val methodName: String)
    data class MethodLocation(
        val filePath: String,
        val line: Int,
        val className: String,
        val methodName: String
    ) {
        fun resolveVirtualFile(): VirtualFile? = LocalFileSystem.getInstance().findFileByPath(filePath)
    }

    data class UsageLocation(
        val filePath: String,
        val line: Int,
        val startCol: Int,
        val endCol: Int,
        val isDefinition: Boolean
    )

    internal data class FileEntry(
        val filePath: String,
        val parents: Map<String, Set<String>>,
        val methods: List<MethodLocation>,
        val aliases: Map<String, String>,
        val declaredClasses: Set<String>
    )

    internal data class Snapshot(
        val filePaths: Set<String> = emptySet(),
        val parents: Map<String, Set<String>> = emptyMap(),
        val children: Map<String, Set<String>> = emptyMap(),
        val methods: Map<MethodKey, List<MethodLocation>> = emptyMap(),
        val fileAliases: Map<String, Map<String, String>> = emptyMap(),
        val fileDeclaredClasses: Map<String, Set<String>> = emptyMap()
    )

    @Volatile
    private var snapshot = Snapshot()
    private val fileEntries = ConcurrentHashMap<String, FileEntry>()
    private val extraRoots = ConcurrentHashMap.newKeySet<String>()
    private val scanRunning = AtomicBoolean(false)
    private val scanRequested = AtomicBoolean(false)
    private val initialScanCompleted = AtomicBoolean(false)
    val isReadyForQuery: Boolean get() = initialScanCompleted.get()
    private val indexLock = Any()
    private var revision = 0L
    private val fileRevisions = HashMap<String, Long>()
    private var scanSequence = 0L
    private var publishedScan = 0L

    init {
        val connection = project.messageBus.connect(this)
        connection.subscribe(VirtualFileManager.VFS_CHANGES, object : BulkFileListener {
            override fun after(events: List<VFileEvent>) {
                val luaEvents = events.filter { it.path.endsWith(".lua", ignoreCase = true) }
                if (luaEvents.isEmpty()) return

                var needsFullScan = false
                for (event in luaEvents) {
                    val vFile = event.file
                    if (vFile == null || !vFile.isValid || vFile.isDirectory) {
                        needsFullScan = true
                        break
                    }
                }
                if (needsFullScan || !initialScanCompleted.get()) {
                    requestRefresh()
                } else {
                    for (event in luaEvents) {
                        val vFile = event.file ?: continue
                        val normalizedPath = normalizePath(vFile.path)
                        val docText = ReadAction.compute<String?, RuntimeException> {
                            FileDocumentManager.getInstance().getCachedDocument(vFile)?.text
                        }
                        if (docText != null) {
                            updateSingleFile(normalizedPath, docText)
                        } else {
                            val ioFile = File(vFile.path)
                            if (ioFile.isFile) {
                                AppExecutorUtil.getAppExecutorService().execute {
                                    try {
                                        updateSingleFile(normalizedPath, ioFile.readText(StandardCharsets.UTF_8))
                                        restartDaemon()
                                    } catch (t: Exception) {
                                        LOG.debug("Failed to incrementally index ${vFile.path}", t)
                                    }
                                }
                            }
                        }
                    }
                    restartDaemon()
                }
            }
        })

        connection.subscribe(FileDocumentManagerListener.TOPIC, object : FileDocumentManagerListener {
            override fun beforeDocumentSaving(document: Document) {
                val vFile = FileDocumentManager.getInstance().getFile(document) ?: return
                if (!vFile.extension.equals("lua", ignoreCase = true)) return
                updateSingleFile(normalizePath(vFile.path), document.text)
                restartDaemon()
            }
        })

        requestRefresh()
    }

    override fun dispose() {
        fileEntries.clear()
        extraRoots.clear()
    }

    /**
     * Ensures the given Lua file's latest in-memory content is reflected in the index, and if its
     * parent script root wasn't previously covered, triggers a background scan including it.
     */
    fun ensureFileIndexed(file: VirtualFile, liveText: String? = null) {
        val normalizedPath = normalizePath(file.path)
        val wasUnknown = !fileEntries.containsKey(normalizedPath)
        if (liveText != null) {
            updateSingleFile(normalizedPath, liveText)
        }
        if (wasUnknown) {
            val inferredRoot = inferScriptRoot(File(file.path))
            if (inferredRoot != null && extraRoots.add(normalizePath(inferredRoot.absolutePath))) {
                requestRefresh()
            } else if (!initialScanCompleted.get()) {
                requestRefresh()
            }
        }
    }

    /** Ensures initial scan has populated [fileEntries] when called from background Find Usages. */
    fun ensureScannedSynchronously() {
        if (initialScanCompleted.get() && fileEntries.isNotEmpty()) return
        try {
            scanProject()
            initialScanCompleted.set(true)
        } catch (t: Exception) {
            LOG.warn("Synchronous Lua override scan failed", t)
        }
    }

    /** Resolves a file-local variable name (e.g. `M` or `base`) to its class name if aliased. */
    fun resolveClassName(rawClassName: String, filePath: String?): String {
        if (filePath == null) return rawClassName
        val normalizedPath = normalizePath(filePath)
        val aliases = snapshot.fileAliases[normalizedPath]
        if (aliases != null) {
            aliases[rawClassName]?.let { return it }
        }
        // Fallback: `base` / `super` / `Super` inside a file declaring a subclass refers to its parent class
        if (BASE_ALIAS_NAMES.contains(rawClassName)) {
            val declared = snapshot.fileDeclaredClasses[normalizedPath].orEmpty()
            for (cls in declared) {
                val parent = snapshot.parents[cls]?.firstOrNull()
                if (parent != null) return parent
            }
        }
        return rawClassName
    }

    fun findSuperMethods(className: String, methodName: String, filePath: String? = null): List<MethodLocation> {
        val resolvedClass = resolveClassName(className, filePath)
        return findSuperMethodsInSnapshot(snapshot, resolvedClass, methodName)
    }

    fun findSubMethods(className: String, methodName: String, filePath: String? = null): List<MethodLocation> {
        val resolvedClass = resolveClassName(className, filePath)
        return findSubMethodsInSnapshot(snapshot, resolvedClass, methodName)
    }

    enum class MethodRelation(val label: String) {
        PARENT("parent"), CURRENT("current"), OVERRIDE("override")
    }

    data class RelatedMethod(val location: MethodLocation, val relation: MethodRelation)

    fun findRelatedMethods(className: String, methodName: String, filePath: String? = null): List<RelatedMethod> {
        return findRelatedMethodsInSnapshot(snapshot, resolveClassName(className, filePath), methodName)
    }

    /** Finds method definition(s) directly on [className] or walking up its parent chain. */
    fun findMethodOrSuperDefinitions(
        rawClassName: String,
        methodName: String,
        filePath: String? = null
    ): List<MethodLocation> {
        val current = snapshot
        val resolvedClass = resolveClassName(rawClassName, filePath)
        val direct = current.methods[MethodKey(resolvedClass, methodName)].orEmpty()
        if (direct.isNotEmpty()) return direct
        return findSuperMethodsInSnapshot(current, resolvedClass, methodName)
    }

    /**
     * Finds all usages of a class method across the inheritance hierarchy (parent definitions,
     * overriding subclass definitions, calls like `PanelBase.OnClose(self)`, `base.OnOpen(self)`,
     * `self:OnOpen()`, and typed calls), streaming results to [consumer].
     */
    fun findMethodUsages(
        rawClassName: String,
        methodName: String,
        originFilePath: String?,
        originLine: Int,
        searchScope: com.intellij.psi.search.SearchScope? = null,
        consumer: (UsageLocation) -> Boolean
    ) {
        ensureScannedSynchronously()
        // Incorporate unsaved edits before deciding the hierarchy and resolving references.
        val openDocTexts = ReadAction.compute<Map<String, String>, RuntimeException> {
            val fdm = FileDocumentManager.getInstance()
            fdm.unsavedDocuments.mapNotNull { doc ->
                val vf = fdm.getFile(doc) ?: return@mapNotNull null
                if (!vf.extension.equals("lua", true)) return@mapNotNull null
                normalizePath(vf.path) to doc.text
            }.toMap()
        }
        for ((path, text) in openDocTexts) updateSingleFile(path, text)
        val current = snapshot
        val resolvedClass = resolveClassName(rawClassName, originFilePath)
        val related = findRelatedMethodsInSnapshot(current, resolvedClass, methodName)
        fun key(location: MethodLocation) = normalizePath(location.filePath).lowercase() to location.line
        val targetKeys = related.mapTo(HashSet()) { key(it.location) }
        val seen = HashSet<Triple<String, Int, Int>>()
        fun emit(loc: UsageLocation): Boolean {
            if (loc.isDefinition && loc.line == originLine &&
                loc.filePath.equals(originFilePath?.let { normalizePath(it) }, true)) return true
            if (!seen.add(Triple(loc.filePath.lowercase(), loc.line, loc.startCol))) return true
            return consumer(loc)
        }
        // EmmyLua merges the origin's ancestors and descendants, not siblings' declarations.
        for (method in related) {
            if (method.relation == MethodRelation.CURRENT) continue
            val def = method.location
            if (!isPathInScope(def.filePath, searchScope)) continue
            val text = readFileText(def.filePath, openDocTexts) ?: continue
            val (startCol, endCol) = findMethodNameColumns(text, def.line, methodName)
            if (!emit(UsageLocation(def.filePath, def.line, startCol, endCol, true))) return
        }
        for (path in current.filePaths.sorted()) {
            ProgressManager.checkCanceled()
            if (!isPathInScope(path, searchScope)) continue
            val text = readFileText(path, openDocTexts) ?: continue
            if (!text.contains(methodName)) continue
            val matches = ReadAction.compute<List<UsageLocation>, RuntimeException> {
                val vf = LocalFileSystem.getInstance().findFileByPath(path) ?: return@compute emptyList()
                val file = com.intellij.psi.PsiManager.getInstance(project).findFile(vf) ?: return@compute emptyList()
                val doc = FileDocumentManager.getInstance().getDocument(vf) ?: return@compute emptyList()
                val aliases = current.fileAliases[path].orEmpty()
                val found = ArrayList<UsageLocation>()
                for (expr in com.intellij.psi.util.PsiTreeUtil.findChildrenOfType(file, com.lordclaude.luahelper.psi.LuaIndexExpr::class.java)) {
                    ProgressManager.checkCanceled()
                    val id = expr.id ?: continue
                    if (id.text != methodName || LuaOverrideLineMarkerProvider.extractMethodDeclaration(id) != null) continue
                    val separator = maxOf(expr.text.lastIndexOf(':'), expr.text.lastIndexOf('.'))
                    if (separator < 0) continue
                    val rawReceiver = expr.text.substring(0, separator).trim()
                    val containingMethod = com.intellij.psi.util.PsiTreeUtil.getParentOfType(expr, com.lordclaude.luahelper.psi.LuaClassMethodDef::class.java)
                    val ownerName = containingMethod?.classMethodName?.id?.let {
                        LuaOverrideLineMarkerProvider.extractMethodDeclaration(it)?.first
                    }
                    val owner = ownerName?.let { aliases[it] ?: it }
                    val receivers: Set<String> = when {
                        rawReceiver == "self" -> setOfNotNull(owner)
                        aliases.containsKey(rawReceiver) -> setOf(aliases.getValue(rawReceiver))
                        BASE_ALIAS_NAMES.contains(rawReceiver) && owner != null -> current.parents[owner].orEmpty()
                        else -> setOf(rawReceiver)
                    }
                    // Resolve the *actual* method, so a sibling's base.Foo() is included while
                    // sibling:Foo() (its own override) is excluded when searching from a leaf.
                    val refersToTarget = receivers.any { receiver ->
                        val direct = current.methods[MethodKey(receiver, methodName)].orEmpty()
                        val definitions = direct.ifEmpty { findSuperMethodsInSnapshot(current, receiver, methodName) }
                        definitions.any { key(it) in targetKeys }
                    }
                    if (!refersToTarget) continue
                    val line = doc.getLineNumber(id.textOffset)
                    val column = id.textOffset - doc.getLineStartOffset(line)
                    found.add(UsageLocation(path, line, column, column + id.textLength, false))
                }
                found
            }
            for (match in matches) if (!emit(match)) return
        }
    }

    private fun isPathInScope(path: String, scope: com.intellij.psi.search.SearchScope?): Boolean {
        if (scope == null) return true
        // RiderSolutionScope reads its workspace model, even though contains() looks like a filter.
        return ReadAction.compute<Boolean, RuntimeException> {
            val file = LocalFileSystem.getInstance().findFileByPath(path) ?: return@compute false
            scope.contains(file)
        }
    }

    private fun readFileText(filePath: String, openDocTexts: Map<String, String>): String? {
        openDocTexts[filePath]?.let { return it }
        val ioFile = File(filePath)
        if (!ioFile.isFile) return null
        return try {
            ioFile.readText(StandardCharsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun requestRefresh() {
        scanRequested.set(true)
        if (!scanRunning.compareAndSet(false, true)) return

        AppExecutorUtil.getAppExecutorService().execute {
            try {
                do {
                    scanRequested.set(false)
                    scanProject()
                } while (scanRequested.get() && !project.isDisposed)
                initialScanCompleted.set(true)
            } catch (t: Exception) {
                LOG.warn("Unable to index Lua class overrides", t)
            } finally {
                scanRunning.set(false)
                if (scanRequested.get() && !project.isDisposed) {
                    requestRefresh()
                }
                restartDaemon()
            }
        }
    }

    private fun updateSingleFile(normalizedPath: String, text: String) {
        val parsed = parseFileContent(normalizedPath, text)
        synchronized(indexLock) {
            if (fileEntries[normalizedPath] != parsed) {
                fileEntries[normalizedPath] = parsed
                fileRevisions[normalizedPath] = ++revision
                snapshot = buildSnapshot(fileEntries.values)
            }
        }
    }

    private fun restartDaemon() {
        if (project.isDisposed) return
        ApplicationManager.getApplication().invokeLater({
            if (!project.isDisposed) {
                DaemonCodeAnalyzer.getInstance(project).restart()
            }
        }, ModalityState.any())
    }

    private fun scanProject() {
        val (scanId, startRevision) = synchronized(indexLock) { (++scanSequence) to revision }
        val roots = collectScanRoots()
        val seenPaths = HashSet<String>()
        val newEntries = HashMap<String, FileEntry>()

        // Snapshot unsaved open Lua documents first so edits are always reflected
        val openDocTexts = ReadAction.compute<Map<String, String>, RuntimeException> {
            val map = HashMap<String, String>()
            val fdm = FileDocumentManager.getInstance()
            for (doc in fdm.unsavedDocuments) {
                val vf = fdm.getFile(doc) ?: continue
                if (vf.extension.equals("lua", ignoreCase = true)) {
                    map[normalizePath(vf.path)] = doc.text
                }
            }
            map
        }

        for (root in roots) {
            if (!root.exists()) continue
            root.walkTopDown()
                .onEnter { dir -> !shouldSkipDir(dir) }
                .forEach { file ->
                    if (project.isDisposed) return
                    if (!file.isFile || !file.name.endsWith(".lua", ignoreCase = true)) return@forEach
                    val normalizedPath = normalizePath(file.absolutePath)
                    if (!seenPaths.add(normalizedPath)) return@forEach
                    try {
                        val text = openDocTexts[normalizedPath] ?: file.readText(StandardCharsets.UTF_8)
                        newEntries[normalizedPath] = parseFileContent(normalizedPath, text)
                    } catch (t: Exception) {
                        LOG.debug("Skipping unreadable Lua file ${file.path}", t)
                    }
                }
        }

        // Also index any open Lua documents outside discovered roots
        for ((path, text) in openDocTexts) {
            if (seenPaths.add(path)) {
                newEntries[path] = parseFileContent(path, text)
            }
        }

        val built = synchronized(indexLock) {
            if (project.isDisposed || scanId < publishedScan) return
            // Keep edits made after this disk scan began, and publish entries + snapshot atomically.
            for ((path, rev) in fileRevisions) {
                if (rev > startRevision) fileEntries[path]?.let { newEntries[path] = it }
            }
            fileEntries.clear()
            fileEntries.putAll(newEntries)
            publishedScan = scanId
            buildSnapshot(newEntries.values).also { snapshot = it }
        }
        LOG.info(
            "[LuaOverrideIndex] Indexed ${newEntries.size} Lua files " +
                "(${built.parents.size} classes with parents, ${built.methods.size} class methods) " +
                "from roots=${roots.map { it.absolutePath }}"
        )
    }

    private fun collectScanRoots(): List<File> {
        val roots = LinkedHashMap<String, File>()

        fun addRoot(dir: File?) {
            if (dir == null || !dir.isDirectory) return
            val canonical = try {
                dir.canonicalFile
            } catch (_: Exception) {
                dir.absoluteFile
            }
            val key = normalizePath(canonical.path).lowercase()
            if (roots.keys.any { existing -> key == existing || key.startsWith("$existing/") }) {
                return
            }
            val toRemove = roots.keys.filter { existing -> existing.startsWith("$key/") }
            toRemove.forEach { roots.remove(it) }
            roots[key] = canonical
        }

        val basePath = project.basePath

        // 1. User-configured Lua script roots (Settings -> LuaHelper)
        val configuredRoots = LuaHelperSettings.getInstance().luaScriptRoot
            .split(";")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        for (rawRoot in configuredRoots) {
            addRoot(resolveRootPath(basePath, rawRoot))
        }

        // 2. luahelper.json BaseDir (if present in project root)
        if (basePath != null) {
            val configFile = File(basePath, "luahelper.json")
            if (configFile.isFile) {
                try {
                    val content = configFile.readText(StandardCharsets.UTF_8)
                    BASE_DIR_JSON.find(content)?.groupValues?.getOrNull(1)?.let { baseDirVal ->
                        addRoot(resolveRootPath(basePath, baseDirVal))
                    }
                } catch (_: Exception) {
                }
            }

            // 3. Unreal Engine Content/Script (in project root or direct child game folder)
            val baseDir = File(basePath)
            addRoot(File(baseDir, "Content/Script"))
            baseDir.listFiles()?.forEach { child ->
                if (child.isDirectory && !shouldSkipDir(child)) {
                    val childScript = File(child, "Content/Script")
                    if (childScript.isDirectory) {
                        addRoot(childScript)
                    }
                }
            }
        }

        // 4. IntelliJ / Rider module content roots
        val contentRoots = ReadAction.compute<List<String>, RuntimeException> {
            if (project.isDisposed) emptyList()
            else ProjectRootManager.getInstance(project).contentRoots.mapNotNull { it.path }
        }
        for (contentRootPath in contentRoots) {
            addRoot(File(contentRootPath))
        }

        // 5. Extra roots discovered from opened files
        for (extra in extraRoots) {
            addRoot(File(extra))
        }

        // 6. Fallback to project.basePath if nothing narrower was found
        if (roots.isEmpty() && basePath != null) {
            addRoot(File(basePath))
        }

        return roots.values.toList()
    }

    private fun resolveRootPath(basePath: String?, rawRoot: String): File? {
        val cleaned = rawRoot.trim().replace("\\", "/")
        if (cleaned.isEmpty()) return null
        val candidate = if (cleaned.contains(":") || cleaned.startsWith("/")) {
            File(cleaned)
        } else if (basePath != null) {
            File(basePath, cleaned.removePrefix("./"))
        } else {
            return null
        }
        return if (candidate.isDirectory) candidate else null
    }

    private fun inferScriptRoot(luaFile: File): File? {
        var current = luaFile.parentFile
        var depth = 0
        while (current != null && depth < 12) {
            val name = current.name
            if (name.equals("Script", ignoreCase = true) ||
                name.equals("Scripts", ignoreCase = true) ||
                name.equals("Lua", ignoreCase = true)
            ) {
                return current
            }
            current = current.parentFile
            depth++
        }
        return luaFile.parentFile
    }

    companion object {
        private val LOG = Logger.getInstance(LuaOverrideIndex::class.java)

        private val SKIP_DIRS = setOf(
            ".git", ".svn", ".hg", ".idea", ".vs", ".gradle", ".kotlin", ".intellijPlatform",
            "binaries", "deriveddatacache", "intermediate", "saved", "node_modules",
            "build", "out", "target", "thirdparty"
        )

        private val BASE_ALIAS_NAMES = setOf("base", "super", "Super", "Base", "_base", "_super")

        private val BASE_DIR_JSON = Regex(""""BaseDir"\s*:\s*"([^"]+)"""")

        // Supports:
        //   ---@class Child : ParentA, ParentB
        //   ---@class (exact) Child<T> : Parent<T> @comment
        //   -- @class Child : Parent
        private val CLASS_DECLARATION = Regex(
            """^\s*--+\s*@class\s+(?:\([^)]*\)\s*)?([A-Za-z_][A-Za-z0-9_.]*)(?:<[^>]*>)?(?:\s*:\s*([^@#\r\n]*))?"""
        )

        // Supports: ---@type ClassName
        private val TYPE_DECLARATION = Regex(
            """^\s*--+\s*@type\s+([A-Za-z_][A-Za-z0-9_.]*)"""
        )

        // Supports: ---@param varName ClassName
        private val PARAM_DECLARATION = Regex(
            """^\s*--+\s*@param\s+([A-Za-z_][A-Za-z0-9_]*)\s+([A-Za-z_][A-Za-z0-9_.]*)"""
        )

        private val COMMENT_OR_BLANK = Regex("""^\s*(?:--.*)?$""")

        // Matches single or two-variable assignment:
        //   local Foo = ...
        //   local Foo, base = ...
        //   Foo = ...
        private val VAR_ASSIGNMENT = Regex(
            """^\s*(?:local\s+)?([A-Za-z_][A-Za-z0-9_.]*)(?:\s*,\s*([A-Za-z_][A-Za-z0-9_]*))?\s*=\s*(.+)$"""
        )

        // Matches: require("UAGame.Common.PanelBase") or Import("...")
        private val REQUIRE_CALL = Regex(
            """^(?:require|Import|import)\s*\(?\s*["']([^"']+)["']\s*\)?"""
        )

        // UnLua / Lua OOP runtime inheritance (RHS of assignment):
        //   Class("UAGame.Common.PanelBase") / UnLua.Class("PanelBase")
        //   BaseClass(PanelBase) / Class(base) / class("Child", PanelBase)
        private val RUNTIME_CLASS_STRING_PARENT = Regex(
            """^(?:[A-Za-z_][A-Za-z0-9_.]*\.)?(?:Class|BaseClass|class|Extend|DefineClass|NewClass)\s*\(\s*["']([^"']+)["']\s*(?:,|\))"""
        )
        private val RUNTIME_CLASS_IDENT_PARENT = Regex(
            """^(?:[A-Za-z_][A-Za-z0-9_.]*\.)?(?:Class|BaseClass|class|Extend|DefineClass|NewClass)\s*\(\s*(?:["'][^"']*["']\s*,\s*)?([A-Za-z_][A-Za-z0-9_.]*)\s*(?:,|\))"""
        )

        // Matches: ClassName.Super / ClassName.super / ClassName.__super
        private val SUPER_FIELD_RHS = Regex(
            """^([A-Za-z_][A-Za-z0-9_.]*)\.(?:Super|super|__super|Base|base)\b"""
        )

        // Matches simple identifier alias: local base = PanelBase
        private val SIMPLE_IDENT_RHS = Regex("""^([A-Za-z_][A-Za-z0-9_.]*)\s*(?:--.*)?$""")

        private val PARENT_TOKEN = Regex("""([A-Za-z_][A-Za-z0-9_.]*)""")

        // Matches:
        //   function ClassName:MethodName(
        //   function ClassName.MethodName(
        private val METHOD_DEF = Regex(
            """^\s*function\s+([A-Za-z_][A-Za-z0-9_.]*)\s*[:.]\s*([A-Za-z_][A-Za-z0-9_]*)\s*\("""
        )

        // Matches: ClassName.MethodName = function(
        private val METHOD_ASSIGN = Regex(
            """^\s*([A-Za-z_][A-Za-z0-9_.]*)\s*\.\s*([A-Za-z_][A-Za-z0-9_]*)\s*=\s*function\s*\("""
        )

        private val NON_CLASS_IDENTIFIERS = setOf(
            "nil", "true", "false", "self", "table", "any", "object",
            "string", "number", "boolean", "function", "userdata", "thread"
        )

        internal fun normalizePath(path: String): String = path.replace('\\', '/')

        private fun shouldSkipDir(dir: File): Boolean {
            return SKIP_DIRS.contains(dir.name.lowercase())
        }

        private fun findMethodNameColumns(text: String, lineIndex: Int, methodName: String): Pair<Int, Int> {
            val line = text.lineSequence().drop(lineIndex).firstOrNull() ?: return 0 to 0
            val declaration = METHOD_DEF.find(line) ?: METHOD_ASSIGN.find(line)
            val idx = declaration?.groups?.get(2)?.takeIf { it.value == methodName }?.range?.first ?: -1
            return if (idx >= 0) idx to (idx + methodName.length) else 0 to 0
        }

        internal fun parseFileContent(filePath: String, text: String): FileEntry {
            val parents = HashMap<String, MutableSet<String>>()
            val methods = ArrayList<MethodLocation>()
            val aliases = HashMap<String, String>()
            val declaredClasses = LinkedHashSet<String>()

            var pendingClassName: String? = null
            var pendingTypeName: String? = null

            declarationSource(text).lineSequence().forEachIndexed { lineNumber, line ->
                val classMatch = CLASS_DECLARATION.find(line)
                if (classMatch != null) {
                    val className = classMatch.groupValues[1]
                    declaredClasses.add(className)
                    pendingClassName = className
                    pendingTypeName = null

                    val rawParents = classMatch.groupValues.getOrElse(2) { "" }
                        .substringBefore("--")
                        .substringBefore("|")
                        .trim()
                    if (rawParents.isNotEmpty()) {
                        for (part in rawParents.split(",")) {
                            val cleanedPart = part.substringBefore('<').trim()
                            val parentName = PARENT_TOKEN.find(cleanedPart)?.groupValues?.get(1) ?: continue
                            if (parentName != className && !NON_CLASS_IDENTIFIERS.contains(parentName)) {
                                parents.getOrPut(className) { LinkedHashSet() }.add(parentName)
                            }
                        }
                    }
                    return@forEachIndexed
                }

                val typeMatch = TYPE_DECLARATION.find(line)
                if (typeMatch != null) {
                    if (pendingClassName == null) {
                        val tName = typeMatch.groupValues[1]
                        if (!NON_CLASS_IDENTIFIERS.contains(tName)) {
                            pendingTypeName = tName
                        }
                    }
                    return@forEachIndexed
                }

                val paramMatch = PARAM_DECLARATION.find(line)
                if (paramMatch != null) {
                    val paramVar = paramMatch.groupValues[1]
                    val paramType = paramMatch.groupValues[2]
                    if (!NON_CLASS_IDENTIFIERS.contains(paramType) && !aliases.containsKey(paramVar)) {
                        aliases[paramVar] = paramType
                    }
                    return@forEachIndexed
                }

                if (COMMENT_OR_BLANK.matches(line)) {
                    return@forEachIndexed
                }

                // Check method definitions first so `Foo.Bar = function(` isn't treated as a class var binding
                val methodMatch = METHOD_DEF.find(line) ?: METHOD_ASSIGN.find(line)
                if (methodMatch != null) {
                    pendingClassName = null
                    pendingTypeName = null
                    val rawOwner = methodMatch.groupValues[1]
                    val methodName = methodMatch.groupValues[2]
                    val resolvedOwner = aliases[rawOwner] ?: rawOwner
                    declaredClasses.add(resolvedOwner)
                    methods.add(MethodLocation(filePath, lineNumber, resolvedOwner, methodName))
                    return@forEachIndexed
                }

                // Check variable assignment
                val varMatch = VAR_ASSIGNMENT.find(line)
                if (varMatch != null) {
                    val varName = varMatch.groupValues[1]
                    val secondVar = varMatch.groupValues.getOrNull(2).orEmpty()
                    val rhs = varMatch.groupValues[3].trim()

                    val boundClass = pendingClassName ?: pendingTypeName
                    if (boundClass != null && boundClass != varName) {
                        aliases[varName] = boundClass
                    }
                    val effectiveClassName = boundClass ?: varName

                    // 1) local base = require("UAGame.Common.PanelBase")
                    val reqMatch = REQUIRE_CALL.find(rhs)
                    if (reqMatch != null) {
                        val modPath = reqMatch.groupValues[1].trim()
                        val modShort = modPath.substringAfterLast('.').substringAfterLast('/')
                        if (modShort.isNotEmpty() &&
                            PARENT_TOKEN.matches(modShort) &&
                            !NON_CLASS_IDENTIFIERS.contains(modShort)
                        ) {
                            aliases[varName] = boundClass ?: modShort
                        }
                        pendingClassName = null
                        pendingTypeName = null
                        return@forEachIndexed
                    }

                    // 2) Runtime inheritance: Class("...PanelBase") / BaseClass(PanelBase) / Class(base)
                    val runtimeIdentMatch = RUNTIME_CLASS_IDENT_PARENT.find(rhs)
                    val runtimeStrMatch = RUNTIME_CLASS_STRING_PARENT.find(rhs)
                    var resolvedRuntimeParent: String? = null

                    if (runtimeIdentMatch != null) {
                        val parentIdent = runtimeIdentMatch.groupValues[1]
                        if (parentIdent != effectiveClassName && !NON_CLASS_IDENTIFIERS.contains(parentIdent)) {
                            val resolvedParent = aliases[parentIdent] ?: parentIdent
                            if (resolvedParent != effectiveClassName) {
                                resolvedRuntimeParent = resolvedParent
                            }
                        }
                    } else if (runtimeStrMatch != null) {
                        val rawParentPath = runtimeStrMatch.groupValues[1].trim()
                        val shortParent = rawParentPath.substringAfterLast('.').substringAfterLast('/')
                        if (shortParent.isNotEmpty() &&
                            PARENT_TOKEN.matches(shortParent) &&
                            shortParent != effectiveClassName &&
                            !NON_CLASS_IDENTIFIERS.contains(shortParent)
                        ) {
                            resolvedRuntimeParent = shortParent
                        }
                    }

                    if (resolvedRuntimeParent != null) {
                        declaredClasses.add(effectiveClassName)
                        parents.getOrPut(effectiveClassName) { LinkedHashSet() }.add(resolvedRuntimeParent)
                        // e.g. `local ThemeActivity_SGradeShop, base = BaseClass(PanelBase)`
                        if (secondVar.isNotEmpty()) {
                            aliases[secondVar] = resolvedRuntimeParent
                        }
                    } else {
                        // 3) local base = Child.Super / Child.__super
                        val superFieldMatch = SUPER_FIELD_RHS.find(rhs)
                        if (superFieldMatch != null) {
                            val owner = aliases[superFieldMatch.groupValues[1]] ?: superFieldMatch.groupValues[1]
                            val parent = parents[owner]?.firstOrNull()
                            if (parent != null) {
                                aliases[varName] = parent
                            }
                        } else {
                            // 4) local base = PanelBase
                            val simpleIdentMatch = SIMPLE_IDENT_RHS.find(rhs)
                            if (simpleIdentMatch != null) {
                                val target = simpleIdentMatch.groupValues[1]
                                if (!NON_CLASS_IDENTIFIERS.contains(target) && target != varName) {
                                    aliases[varName] = aliases[target] ?: target
                                }
                            }
                        }
                    }
                }

                pendingClassName = null
                pendingTypeName = null
            }

            return FileEntry(
                filePath = filePath,
                parents = parents.mapValues { it.value.toSet() },
                methods = methods,
                aliases = aliases,
                declaredClasses = declaredClasses
            )
        }

        // Preserve offsets and annotation lines, but never index fake definitions in long strings/comments.
        private fun declarationSource(text: String): String {
            val lexer = com.lordclaude.luahelper.lexer.LuaLexerAdapter()
            val result = StringBuilder(text)
            lexer.start(text)
            while (lexer.tokenType != null) {
                val type = lexer.tokenType
                if (type == com.lordclaude.luahelper.psi.LuaTypes.BLOCK_COMMENT ||
                    (type == com.lordclaude.luahelper.psi.LuaTypes.STRING &&
                        text.substring(lexer.tokenStart, lexer.tokenEnd).contains('\n'))) {
                    for (i in lexer.tokenStart until lexer.tokenEnd) {
                        if (result[i] != '\n' && result[i] != '\r') result.setCharAt(i, ' ')
                    }
                }
                lexer.advance()
            }
            return result.toString()
        }

        internal fun buildSnapshot(entries: Collection<FileEntry>): Snapshot {
            val parents = HashMap<String, MutableSet<String>>()
            val children = HashMap<String, MutableSet<String>>()
            val methods = HashMap<MethodKey, MutableList<MethodLocation>>()
            val fileAliases = HashMap<String, Map<String, String>>()
            val fileDeclaredClasses = HashMap<String, Set<String>>()

            for (entry in entries) {
                if (entry.aliases.isNotEmpty()) {
                    fileAliases[entry.filePath] = entry.aliases
                }
                if (entry.declaredClasses.isNotEmpty()) {
                    fileDeclaredClasses[entry.filePath] = entry.declaredClasses
                }
                for ((child, parentSet) in entry.parents) {
                    val targetParents = parents.getOrPut(child) { LinkedHashSet() }
                    for (parent in parentSet) {
                        targetParents.add(parent)
                        children.getOrPut(parent) { LinkedHashSet() }.add(child)
                    }
                }
                for (method in entry.methods) {
                    val key = MethodKey(method.className, method.methodName)
                    methods.getOrPut(key) { ArrayList() }.add(method)
                }
            }

            return Snapshot(
                filePaths = entries.mapTo(HashSet()) { it.filePath },
                parents = parents.mapValues { it.value.toSet() },
                children = children.mapValues { it.value.toSet() },
                methods = methods.mapValues { it.value.toList() },
                fileAliases = fileAliases,
                fileDeclaredClasses = fileDeclaredClasses
            )
        }

        internal fun collectConnectedHierarchyClasses(current: Snapshot, startClass: String): Set<String> {
            // Walk ancestors and descendants of the origin independently.
            val result = LinkedHashSet<String>()
            result.add(startClass)

            // Ancestors
            val upQueue = ArrayDeque<String>()
            upQueue.add(startClass)
            while (upQueue.isNotEmpty()) {
                val cur = upQueue.removeFirst()
                for (parent in current.parents[cur].orEmpty()) {
                    if (result.add(parent)) {
                        upQueue.add(parent)
                    }
                }
            }

            // Descendants of startClass
            val downQueue = ArrayDeque<String>()
            downQueue.add(startClass)
            while (downQueue.isNotEmpty()) {
                val cur = downQueue.removeFirst()
                for (child in current.children[cur].orEmpty()) {
                    if (result.add(child)) {
                        downQueue.add(child)
                    }
                }
            }

            return result
        }

        /** EmmyLua searches definitions above and below the origin, and references to those definitions. */
        internal fun findRelatedMethodsInSnapshot(
            current: Snapshot,
            className: String,
            methodName: String
        ): List<RelatedMethod> {
            val ancestors = LinkedHashSet<String>()
            val visitedUp = hashSetOf(className)
            val upQueue = ArrayDeque<String>().apply { add(className) }
            while (upQueue.isNotEmpty()) {
                for (parent in current.parents[upQueue.removeFirst()].orEmpty()) {
                    if (visitedUp.add(parent)) {
                        ancestors.add(parent)
                        upQueue.add(parent)
                    }
                }
            }

            val family = collectConnectedHierarchyClasses(current, className)

            return family.flatMap { owner ->
                val relation = when (owner) {
                    className -> MethodRelation.CURRENT
                    in ancestors -> MethodRelation.PARENT
                    else -> MethodRelation.OVERRIDE
                }
                current.methods[MethodKey(owner, methodName)].orEmpty().map { RelatedMethod(it, relation) }
            }.distinctBy { normalizePath(it.location.filePath).lowercase() to it.location.line }
                .sortedWith(compareBy({ it.relation.ordinal }, { it.location.className },
                    { it.location.filePath }, { it.location.line }))
        }

        internal fun findSuperMethodsInSnapshot(
            current: Snapshot,
            className: String,
            methodName: String
        ): List<MethodLocation> {
            val result = LinkedHashMap<String, MethodLocation>()

            fun searchAncestors(name: String, visited: MutableSet<String>): List<MethodLocation> {
                if (!visited.add(name)) return emptyList()
                val directParents = current.parents[name].orEmpty()
                val found = ArrayList<MethodLocation>()
                for (parent in directParents) {
                    val direct = current.methods[MethodKey(parent, methodName)].orEmpty()
                    if (direct.isNotEmpty()) {
                        found += direct
                    } else {
                        found += searchAncestors(parent, visited)
                    }
                }
                return found
            }

            for (method in searchAncestors(className, HashSet())) {
                result.putIfAbsent("${method.filePath}:${method.line}", method)
            }
            return result.values.toList()
        }

        internal fun findSubMethodsInSnapshot(
            current: Snapshot,
            className: String,
            methodName: String
        ): List<MethodLocation> {
            val result = LinkedHashMap<String, MethodLocation>()
            val visited = HashSet<String>()
            val queue = ArrayDeque<String>()
            visited.add(className)
            queue.add(className)

            while (queue.isNotEmpty()) {
                val cur = queue.removeFirst()
                for (child in current.children[cur].orEmpty()) {
                    if (!visited.add(child)) continue
                    for (method in current.methods[MethodKey(child, methodName)].orEmpty()) {
                        result.putIfAbsent("${method.filePath}:${method.line}", method)
                    }
                    queue.add(child)
                }
            }
            return result.values.toList()
        }
    }
}
