# LuaHelper for IntelliJ / Rider

Full-featured Lua development environment for JetBrains IDEs (IntelliJ IDEA, Rider, CLion, etc.) with first-class Unreal Engine support.

## Features

### Language Support
- **Smart Code Completion** — context-aware suggestions powered by Go LSP server
- **Real-time Diagnostics** — 20+ configurable syntax and semantic checks
- **Code Navigation** — go to definition, find references, document/workspace symbols
- **Override Navigation** — EmmyLua-style separate markers: the upward marker navigates to the nearest parent method; the downward marker chooses descendant overrides using the IDE's native navigator
- **Class Method Usages** — Ctrl+Click a declaration opens native Show Usages; Alt+F7 opens Find Usages. Searches include ancestor/descendant definitions and resolved calls such as `base.OnInit(self)`, with scope filtering, occurrence highlighting, and read/write icons
- **Hover Documentation** — type info and function signatures
- **Code Formatting** — powered by LuaFormatter with 25+ configurable options
- **EmmyLua Annotations** — type annotation system support
- **Global Variable Coloring** — highlight global variables and functions with custom colors

### Unreal Engine Integration
- **Lua → C++ Navigation** — Ctrl+Click `UE4.UClassName.FunctionName` to jump to C++ header definition
- **UE Project Auto-Detection** — Detects `.uproject` and auto-configures `Content/Script` as workspace root
- **Global Variable Cross-File Navigation** — `_G.xxx` defined globals navigable from any file without require chain
- **IntelliSense Stub Filtering** — UE4 API jumps to real C++ source instead of generated Lua stubs
- **LSP4IJ Compatibility** — Full support for Rider's LSP protocol (workspaceFolders without rootUri)

### Debugger (LuaPanda)
- **Full Debugging** — breakpoints, step over/in/out, continue, pause
- **Debug Console** — evaluate Lua expressions during breakpoints
- **Watch Panel** — monitor expressions in real-time
- **Inline Values** — see variable values next to code lines while debugging
- **Conditional Breakpoints** — break only when condition is true
- **Log Points** — print messages without stopping execution
- **Hit Count** — break on Nth hit (condition: `hit:5`)
- **Set Variable Value** — modify variables at runtime
- **Run to Cursor** — execute until the cursor line
- **Auto Reconnect** — automatically reconnect when game process restarts
- **Traceback Links** — clickable file:line links in console output
- **Multiple Script Roots** — support semicolon-separated paths for large projects
- **Auto Deploy** — automatically sync LuaPanda.lua to your project on debug start

### Other
- **Copy as Lua Require Path** — right-click file to copy module path
- **File Templates** — Lua Empty, Class, Module templates
- **Large Project Support** — handles 7000+ file projects efficiently

## Installation

1. Download the latest release from [Releases](https://github.com/Whalesea-Gustav/Intellij-LuaHelper/releases)
2. In your JetBrains IDE: **Settings → Plugins → ⚙️ → Install Plugin from Disk**
3. Select the `.zip` file and restart the IDE

### Prerequisites
- **LSP4IJ** plugin must be installed (available from JetBrains Marketplace)

## Configuration

### Unreal Engine Projects
The plugin automatically detects UE projects (presence of `.uproject` file) and configures:
- `Lua Script Root` → `Content/Script`
- `luahelper.json` → `BaseDir: "./Content/Script"`

### Settings
**Settings → Tools → LuaHelper Settings**
- **Lua Script Root** — semicolon-separated paths for Lua source directories
- **Debug Host/Port** — LuaPanda debugger connection settings (default: `127.0.0.1:8818`)

## Architecture

```
┌─────────────────────────────────┐
│  JetBrains IDE (Rider/IntelliJ) │
├─────────────────────────────────┤
│  intellij-luahelper (Kotlin)    │
│  ├─ PSI Parser (Lua syntax)    │
│  ├─ LuaToCppGotoDeclaration    │
│  ├─ LuaPanda Debugger (DAP)    │
│  └─ LSP4IJ integration         │
├─────────────────────────────────┤
│  Go LSP Server (luahelper-lsp)  │
│  ├─ Code completion            │
│  ├─ Diagnostics                │
│  ├─ Go to definition           │
│  ├─ Find references            │
│  └─ Global variable indexing   │
└─────────────────────────────────┘
```

## Building from Source

```bash
# Prerequisites: JDK 17+, Go 1.19+
./gradlew clean buildPlugin

# Output: build/distributions/intellij-luahelper-<version>.zip
```

## License

Apache License 2.0 — see [LICENSE](LICENSE)

## Credits

Built upon:
- [Tencent/LuaHelper](https://github.com/Tencent/LuaHelper) — Go LSP server (BSD 3-Clause)
- [EmmyLua/IntelliJ-EmmyLua](https://github.com/EmmyLua/IntelliJ-EmmyLua) — Lua parser/PSI (Apache 2.0)
- [Tencent/LuaPanda](https://github.com/nickandsap/LuaPanda) — Lua debugger (BSD 3-Clause)
- [LSP4IJ](https://github.com/redhat-developer/lsp4ij) — LSP client for IntelliJ

See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for full attribution.
