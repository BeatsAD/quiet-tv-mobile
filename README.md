# QuietTV 手机助手

安卓手机端的独立开发空间，用于 QuietTV 安装配置、电视应用管理、文件传输、维护恢复及可选的 Tailscale 远程访问。

## 从这里开始

- [开发与协作规则](AGENTS.md)
- [完整功能设计](docs/FUNCTIONAL_DESIGN.zh-CN.md)
- [具体开发方案与里程碑](docs/DEVELOPMENT_PLAN.zh-CN.md)
- [视觉、交互与 Android 设计规范](docs/DESIGN_SPEC.zh-CN.md)
- [开发 APK 所需准备、当前缺口与放行条件](docs/APK_READINESS.zh-CN.md)

已加入[可交互手机原型](prototypes/assistant/README.md)，支持深浅色主题和安装配置、应用管理、文件、工具、恢复与远程访问流程。原型运行于浏览器，以 Sony KD-65X9000H 的既有设备记录和合理场景数据展示产品体验；尚未创建 Android/Gradle 工程或可安装 APK，未连接真实电视、模型 API 或组网服务。

## 独立边界

- 本目录具有自己的 `.git/`、`main` 分支和提交历史，默认没有远程仓库；不是电视项目的模块、submodule 或 worktree。
- 打开 IDE 或开始后续任务时，将本目录作为项目根目录。运行 Git 或未来构建命令前确认当前目录，不能借用父级工程的脚本、签名或输出目录。
- 父级电视仓库通过其本地 `info/exclude` 的 `/quiet-tv-mobile/` 规则忽略本目录，父级的构建配置和公开 `.gitignore` 保持原样。
- 本仓库中 `docs/FUNCTIONAL_DESIGN.zh-CN.md` 是后续手机开发的设计基线；父级原文件保留为历史资料，不作为构建输入，也不要求同步编辑。
- 手机助手独立确定包名、版本与签名；与电视只通过明确的 ADB 或版本化维护接口交互。

## 当前目录

```text
quiet-tv-mobile/
├── .git/
├── .gitignore
├── AGENTS.md
├── README.md
├── docs/
│   ├── FUNCTIONAL_DESIGN.zh-CN.md
│   ├── DEVELOPMENT_PLAN.zh-CN.md
│   ├── DESIGN_SPEC.zh-CN.md
│   └── APK_READINESS.zh-CN.md
└── prototypes/
    └── assistant/  # 可交互手机原型，独立依赖与素材
```

后续源码、原型、工具和构建配置均在本仓库内增加。构建产物及调试资料使用本地忽略目录，不写入父级电视项目。

## 当前可执行检查

```sh
git rev-parse --show-toplevel
git status --short --branch
git diff --check
git diff --cached --check
```

原型运行与验证命令见[原型说明](prototypes/assistant/README.md)。这些命令只作用于手机仓库，不构建或操作父级电视应用。
