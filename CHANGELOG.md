# Changelog

## v0.2.7 (2026-11-27)

- 修复 Rider 后台用法查询缺少读锁导致搜索中断、弹出“找不到用法”的问题；覆盖解决方案范围检查、PSI 项目访问及 UsageInfo 构造。
- 子类重写列表迁移至 PsiTargetNavigator，兼容 Rider 2026.2 对弹窗数据模型的要求。
- 增加无读锁后台线程、强制读锁的解决方案范围、新版弹窗模型回归测试；支持通过 LUAHELPER_SAMPLE_ROOT 对本地游戏源码副本进行验收。

## v0.2.6 (2026-11-27)

- 对照 EmmyLua 的 LuaLineMarkerProvider / LuaLineMarkerNavigator，恢复独立的上下箭头：上箭头定位最近父类方法，下箭头选择子类重写，两种关系可同时显示。
- 按 FindMethodUsagesHandler 的父类主目标与祖先/后代搜索方式调整用法范围，移除 0.2.5 的混合方法列表。
- 基于真实 PSI 成员引用区分调用、定义和普通文本，排除字符串、注释及无法解析的同名调用，保留兄弟类对父类方法的调用。
- 增加当前文件用法高亮、读写标识、Function call 用法分类和范围过滤。
- 原子发布索引快照，保留扫描期间的编辑。

## v0.2.5 (2026-11-27)

- Ctrl+点击类方法声明，打开 Rider/IDEA 原生用法列表，包含父类定义、相关重写定义及调用位置。
- 点击左侧重写图标，始终弹出方法选择列表，展示父类、当前类、同级和下级重写方法的类名、文件及行号，选择后跳转。
- 从子类发起查询时补齐同一父类方法的其他重写实现，并排除无继承关系的同名方法。
- 用法搜索遵循选定的搜索范围。

## v0.2.0 (2026-04-30)

### 重大修复
- **全局变量跨文件跳转修复** — 修复 `_G.xxx` 定义的全局变量（如 UnLua.lua 中的函数）在其他文件中无法跳转的问题
  - 根因：LSP4IJ (Rider 2026.1) 发送 `rootUri: null` + `workspaceFolders`，Go LSP 依赖 `rootUri` 设置 `vSRootDir`，为空导致第三阶段全局符号表 (`thirdStruct`) 未构建
  - 修复：Go LSP 初始化时从 `workspaceFolders` 中智能选择游戏项目路径

### 新增功能
- **UE 项目智能选择** — 当 workspaceFolders 包含多个目录（游戏项目 + 引擎）时，自动识别含 `.uproject` 的目录作为 LSP 根
- **Lua → C++ 跳转优先级** — UE4 API 调用现在跳转到真实 C++ 源码而非 IntelliSense stub 文件。Go LSP 在 definition 结果中过滤 `IntelliSenseForUnLua` 目录，IDE fallback 到 C++ GotoDeclarationHandler
- **绝对路径自动转换** — Settings 中的绝对路径 Lua Script Root 自动转换为相对路径，确保 Go LSP 正确拼接 mainDir

### 改进
- 添加 LSP 启动诊断日志（WARN 级别），可通过 Help → Show Log 查看
- `luahelper.json` 配置写入优化，正确处理 BaseDir 格式

---

## v0.1.9 (2026-04-30)

### 新增功能
- **Lua → C++ 跳转** — 在 Lua 中 Ctrl+Click `UE4.UClassName.FunctionName`，跳转到对应 C++ 头文件中的函数定义（支持 U/A/F 前缀的 UE 类）
- **UE 项目自动检测** — 检测到 `.uproject` 文件时自动设置 `Content/Script` 为 LSP 扫描目录和调试器路径根
- **全局变量跳转修复** — 自动生成 `luahelper.json`，使 LSP 精确索引 Lua 目录，修复跨文件 Go to Definition 失败

### 改进
- 插件描述页面和 What's New 页面更新，补全 0.1.4~0.1.7 的功能说明

---

## v0.1.7 (2026-04-30)

### 新增功能
- **堆栈帧函数名解析优化** — 利用 `debug.getinfo` 的 `linedefined` 字段，从源文件中提取函数名，解决间接调用时显示 `<anonymous>` 的问题
- **LuaPanda.lua 自动部署** — 调试启动时自动将插件内置的最新 LuaPanda.lua 同步到项目中，确保调试器脚本始终与插件版本匹配

### 改进
- LuaPanda.lua 新增 `ss.linedefined` 字段传递函数定义行号

---

## v0.1.6 (2026-04-29)

### 新增功能
- **调试控制台表达式求值** — 在 Debug Console 中输入 Lua 表达式（如 `self.xxx`、`#myTable`）
- **Watch 面板** — 添加监视表达式实时查看
- **鼠标悬停查看变量** — Hover 在代码中的变量上显示值
- **Inline Values** — 编辑器中断点行旁显示变量值（Highlighter-based 方案）
- **条件断点** — 右键断点设置 Condition 表达式
- **日志断点 (Logpoint)** — 不中断程序只输出日志（右键断点 → "Evaluate and log"）
- **Hit Count 断点** — 在 Condition 中输入 `hit:N` 或 `hitcount:N`，第 N 次命中才暂停
- **Set Variable Value** — Variables 面板中双击变量值进行修改
- **重连支持** — 游戏进程重启后自动重新连接，无需重启调试会话
- **Pause 暂停** — 程序运行中可点击 Pause 按钮暂停执行
- **Run to Cursor** — 右键 "Run to Cursor" 或 Alt+F9 运行到光标所在行
- **Traceback 过滤器** — 控制台中 `xxx.lua:123` 格式自动变为可点击链接，跳转到源文件
- **多源码根路径** — Settings 中支持分号分隔多个 Lua Script Root（如 `Content/Script;ThirdParty/Lua`）

---

## v0.1.5 (2026-04-28)

### 新增功能
- **变量面板分组显示** — Local/Global/Upvalue 三组分类展示
- **Table 子项展开** — 支持展开 table 类型变量查看子属性
- **Base64 字符串解码** — 正确显示包含中文/特殊字符的字符串变量

---

## v0.1.4 (2026-04-27)

### 改进
- 路径匹配算法优化（大小写不敏感、前缀剥离、IO 搜索）
- 调试连接稳定性改进

---

## v0.1.3 (2026-04-26)

### 新增功能
- 禁用 Run 模式（仅支持 Debug 模式启动）
- 调试器配置面板（host/port/scriptRoot）

---

## v0.1.2 (2026-04-25)

### 初始调试功能
- TCP Server 模式连接 LuaPanda
- 基础断点设置与命中
- Step Over / Step Into / Step Out
- 堆栈查看
- Continue / Stop
