# Third-Party Notices

This project incorporates code from the following open-source projects:

---

## IntelliJ-EmmyLua (Parser, PSI, Lexer)

- **Source**: https://github.com/EmmyLua/IntelliJ-EmmyLua
- **License**: Apache License 2.0
- **Copyright**: Copyright (c) 2017 tangzx (love.tangzx@qq.com)
- **Files affected**: `src/main/java/com/lordclaude/luahelper/psi/`, `lexer/`, `lang/`, `comment/`, `highlighting/LuaFileLexer.kt`, `gen/`
- **Navigation adaptations (0.2.6)**: `src/main/kotlin/com/lordclaude/luahelper/navigation/LuaOverrideLineMarkerProvider.kt`, `LuaClassMethodFindUsagesHandlerFactory.kt`, and `LuaMethodUsagePresentation.kt` adapt the upstream line-marker navigator, method usage handler/reference, read/write detector and usage-type provider. Source reference: commit `7f72caa2bec7287165bd704a3700ffb331561749`. LuaHelper uses its own indexed class resolver and an LSP4IJ declaration-click bridge.

---

## LuaPanda (Debugger)

- **Source**: https://github.com/Tencent/LuaPanda
- **License**: BSD 3-Clause License
- **Copyright**: Copyright (C) 2019 THL A29 Limited, a Tencent company. All rights reserved.
- **Files affected**: `src/main/resources/debugger/LuaPanda.lua`, `src/main/resources/debugger/debugger_lib/`, `luapanda-debugger/`

```
BSD 3-Clause License

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are met:

1. Redistributions of source code must retain the above copyright notice,
   this list of conditions and the following disclaimer.
2. Redistributions in binary form must reproduce the above copyright notice,
   this list of conditions and the following disclaimer in the documentation
   and/or other materials provided with the distribution.
3. Neither the name of the copyright holder nor the names of its contributors
   may be used to endorse or promote products derived from this software
   without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE
FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL
DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR
SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER
CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY,
OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
```

---

## LuaHelper (LSP Server)

- **Source**: https://github.com/Tencent/LuaHelper
- **License**: BSD 3-Clause License
- **Copyright**: Copyright (C) Tencent. All rights reserved.
- **Files affected**: `luahelper-lsp/`

---

## json.lua (JSON Parser embedded in LuaPanda.lua)

- **Source**: https://github.com/rxi/json.lua
- **License**: MIT License
- **Copyright**: Copyright (c) 2020 rxi
- **Files affected**: Embedded within `src/main/resources/debugger/LuaPanda.lua`

---

## base64 (Base64 encoder embedded in LuaPanda.lua)

- **Source**: http://lua-users.org/wiki/BaseSixtyFour
- **License**: LGPL 2.0
- **Copyright**: Copyright (c) 2009 Alex Kloss <alexthkloss@web.de>
- **Files affected**: Embedded within `src/main/resources/debugger/LuaPanda.lua` (lines ~3567+)

---

## jrpc2 (JSON-RPC 2.0 library for Go)

- **Source**: https://github.com/yinfei8/jrpc2
- **License**: BSD License
- **Files affected**: `luahelper-lsp/go.mod` (as dependency)

---

## Go LSP Protocol Types

- **Source**: golang.org/x/tools
- **License**: BSD License
- **Copyright**: Copyright 2019 The Go Authors. All rights reserved.
- **Files affected**: `luahelper-lsp/langserver/protocol/tsprotocol.go`
