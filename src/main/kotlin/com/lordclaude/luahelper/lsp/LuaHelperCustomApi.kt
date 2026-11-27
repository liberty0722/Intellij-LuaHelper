package com.lordclaude.luahelper.lsp

import org.eclipse.lsp4j.jsonrpc.services.JsonRequest
import org.eclipse.lsp4j.services.LanguageServer
import java.util.concurrent.CompletableFuture

interface LuaHelperCustomApi : LanguageServer {
    @JsonRequest("luahelper/getVarColor")
    fun getVarColor(params: VarColorParams): CompletableFuture<List<VarColorInfo>>
}

data class VarColorParams(val uri: String)

data class VarColorInfo(
    val uri: String,
    val ranges: List<org.eclipse.lsp4j.Range>,
    val annotatorType: Int  // 0=GlobalVar, 1=GlobalFunc, 2=AnnotateType
)
