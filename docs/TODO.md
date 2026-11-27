# intellij-luahelper 待完成事项

> 最后更新：2026-04-02

## 一、工具链依赖（安装后自动工作）

### 1. 安装 Go → 编译 LSP Server
- [ ] 安装 Go（https://go.dev/dl/），确保 `go` 在 PATH 中
- [ ] 运行 `./gradlew buildCurrentPlatformLsp` 编译当前平台 LSP 二进制
- [ ] 运行 `./gradlew buildAllLsp` 编译全平台（win32/linux/darwin-x64/darwin-arm64）
- [ ] 验证：`build/lsp-binaries/` 下生成对应二进制文件
- **影响**：无 LSP 二进制 → 无代码补全、诊断、悬浮文档、定义跳转、引用查找、重命名

### 2. 安装 Node.js → 编译 Debug Adapter
- [ ] 安装 Node.js（https://nodejs.org/），确保 `npm` 在 PATH 中
- [ ] 运行 `./gradlew buildDebugAdapter` 编译 LuaPanda TypeScript 调试适配器
- [ ] 验证：`luapanda-debugger/out/debug/debugAdapter.js` 已生成
- **影响**：无 Debug Adapter → 无法调试

---

## 二、代码层面待完成

### 3. ~~修复 LuaPandaDapDescriptorFactory.kt 的 LSP4IJ DAP API~~
- [x] ✅ 已完成 — 基于 LSP4IJ 0.18.0 源码重写，编译通过

### 4. ~~清理 LuaPanda TypeScript 源码中的 vscode API 依赖~~
- [x] ✅ 已完成 — 添加 `@types/vscode` 作为 devDependency，tsc 编译通过

### 5. ~~实现 VarColorManager 的 LSP 自定义请求~~
- [x] ✅ 已完成 — 通过 `LanguageServerManager.getInstance(project).getLanguageServer("LuaHelper")` 获取 LSP 实例
- [x] ✅ 转型为 `LuaHelperCustomApi` 调用 `getVarColor(VarColorParams(uri))`
- [x] ✅ LSP Range (line/character) → IntelliJ TextRange (offset) 转换
- [x] ✅ 从 `LuaHelperSettings` 读取颜色配置 (globalFieldColor/globalFunColor/annotateTypeColor)
- **文件**：`src/main/kotlin/com/lordclaude/luahelper/lsp/VarColorManager.kt`

---

## 三、缺失的二进制/资源文件

### 6. ~~Windows 版 lua-format~~
- [x] ✅ 从 `LuaFormatter` submodule 使用 CMake + VS2022 编译成功
- [x] ✅ `lua-format.exe` (1.1MB) 已复制到 `src/main/resources/formatter/win32/lua-format.exe`
- **构建方式**：`cd LuaFormatter && git submodule update --init && mkdir build && cd build && cmake .. -G "Visual Studio 17 2022" -A x64 -DBUILD_TESTS=OFF && cmake --build . --config Release`

### 7. ~~LuaPanda 调试器辅助文件~~
- [x] ✅ `debugger/LuaPanda.lua`（149KB）已有
- [x] ✅ `debugger/debugger_lib/`（C++ 源码 + plugins 目录结构）已复制
- [x] ✅ `debugger/luasocket/`（目录结构 + readme）已复制
- **注意**：`luasocket` 和 `debugger_lib/plugins` 下的预编译二进制（.dll/.so）在原项目中也是空的，需要从 luasocket submodule 单独编译（需要 Lua 头文件/库）

---

## 四、Rider 兼容性

### 8. 验证 Rider 兼容性
- [ ] 确认 Rider 2025.1 的 build number 是否在 `sinceBuild=251` ~ `untilBuild=252.*` 范围内
- [ ] 如 Rider build number 不同（如 `RD-251.xxx`），需调整 `plugin.xml` 或 `build.gradle.kts`
- [ ] 添加 `<depends>com.intellij.modules.rider</depends>`（可选，如需 Rider 特有功能）
- [ ] 测试 `./gradlew runIde` 能否正常启动 Rider sandbox

---

## 五、可选优化（非阻塞）

### 9. 格式化功能集成到快捷键
- [ ] 当前 `LuaFormatUtil` 是工具类，需创建 Action 或 `FormattingModelBuilder` 接入 Ctrl+Alt+L
- [ ] 方案：注册 `lang.formatter` 或 `reformat.preFormatProcessor`

### 10. 设置面板完善
- [ ] 当前设置面板只暴露了 ~10 个配置项，`LuaHelperSettings` 有 80+ 字段
- [ ] 添加格式化参数 Tab（25+ 选项）
- [ ] 添加完整诊断开关 Tab（20+ 选项）

### 11. LSP 设置同步到 Go Server
- [ ] `LuaHelperSettings` 中的配置变更需通过 `workspace/didChangeConfiguration` 通知 LSP Server
- [ ] 实现 `SettingsChangeListener` 监听配置变化并推送

### 12. 项目模板（New Project）
- [ ] 当前只有文件模板，缺少 `LuaDirectoryProjectGenerator`（Plain/Game/Library 项目结构）
- [ ] 可从 EmmyLua2 的实现适配

---

## 快速验证命令

```bash
# 仅编辑器功能（无需额外工具链）
cd intellij-luahelper && ./gradlew runIde --no-daemon

# 带 LSP（需 Go）
./gradlew buildCurrentPlatformLsp runIde --no-daemon

# 完整构建（需 Go + Node.js）
./gradlew buildAllLsp buildDebugAdapter buildPlugin --no-daemon

# 编译检查
./gradlew compileJava compileKotlin --no-daemon
```
