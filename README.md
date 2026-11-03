# QuietTV 手机助手

安卓手机端的独立开发空间，用于 QuietTV 安装配置、电视应用管理、文件传输、维护恢复及可选的 Tailscale 远程访问。

最新手机更新：9张缺省插画由用户压缩PNG约1.96MB优化为600×420透明WebP共236KB，使用时不透明度50%，文字与按钮保持原对比度。开发包0.1.0构建29已保留数据更新到Motorola，4项专项与实际页面检查通过，见[插画压缩与手机记录](docs/EMPTY_STATE_ILLUSTRATIONS.zh-CN.md)。

间距基线：原生与原型已按4、8、12、16、24五档统一标题、说明、表单、分组、按钮和空态留白。构建28记录见[统一间距实施记录](docs/SPACING_UPDATE.zh-CN.md)。

## 从这里开始

- [开发与协作规则](AGENTS.md)
- [完整功能设计](docs/FUNCTIONAL_DESIGN.zh-CN.md)
- [具体开发方案与里程碑](docs/DEVELOPMENT_PLAN.zh-CN.md)
- [视觉、交互与 Android 设计规范](docs/DESIGN_SPEC.zh-CN.md)
- [开发 APK 所需准备、当前缺口与放行条件](docs/APK_READINESS.zh-CN.md)
- [Android 工程与构建](android/README.md)
- [原生开发实施状态](docs/IMPLEMENTATION_STATUS.zh-CN.md)
- [原型还原与后续开发进度](docs/DEVELOPMENT_PROGRESS.zh-CN.md)

已加入[可交互手机原型](prototypes/assistant/README.md)，支持深浅色主题和安装配置、应用管理、文件、工具、恢复与远程访问流程。浏览器原型以Sony既有记录和场景数据展示体验；`android/`已按M0～M7接入手机端分阶段实现，使用真实连接与本机状态，不把原型计时或样例数据迁入生产逻辑。当前实现及构建/手机/电视验证范围分别见[实施状态](docs/IMPLEMENTATION_STATUS.zh-CN.md)，完整产品仍按开发方案分阶段完成。

工具图标归档：当时开发包为`0.1.0`构建24，已将确认的12项工具图标与5种常规底色更新到实体Motorola手机，保留数据覆盖安装23→24，APK摘要及身份/偏好保留核对通过；2项相关手机UI检查及4张深浅色截图复核通过。见[工具图标设计同步与安装记录](docs/TOOL_ICON_UPDATE.zh-CN.md)。本包保留当前已提交的个性化离线修复、ADB指引紧凑样式及文件模块。

构建24已包含文件模块与工具页图标更新。本轮复用已验证归档包，完成Motorola XT2201-2保留数据覆盖安装，核对文件页、独立传输记录、历史保留及返回；版本、安装字节与偏好/ADB身份均已读回，详见[文件模块手机记录](docs/FILE_MODULE_PHONE_QA.zh-CN.md)。电视验证继续暂停，未公开发布。

构建23已将本轮 ADB 品牌指引和样式修改保留数据覆盖安装到 Motorola XT2201-2，完成深浅色、品牌切换、长步骤滚动及底部按钮检查；安装字节、版本和数据保留已读回，详见[ADB页面手机验收](docs/ADB_PAGE_PHONE_QA.zh-CN.md)。

构建22修正个性化首次空态、离线草稿文案和同步可用条件；11项相关模拟器检查、29项JVM测试通过，随后已完成Motorola手机21→22保留数据覆盖安装与主要未连接页面检查。检查期间同机由并行任务升级为23，构建22的证据范围见[个性化状态修复记录](docs/PERSONAL_OFFLINE_STATE.zh-CN.md)。

构建21接入用户确认的[磨砂玻璃启动图标](android/artwork/README.md)，已在Motorola XT2201-2保留数据覆盖安装，读回版本及APK摘要与交付文件一致。构建19精简28组重复说明，12项相关手机竖屏检查通过，详见[文案清理记录](docs/UI_COPY_CLEANUP.zh-CN.md)。核心功能的构建17基线见[手机与模拟器验收](docs/PHONE_EMULATOR_QA.zh-CN.md)。保留深色外观开关和个性化图标；电视配套、完整逐状态视觉/设备及异地验收仍有待办，当前暂停电视验证。没有远程发布或付费模型调用。详见[开发进度](docs/DEVELOPMENT_PROGRESS.zh-CN.md)。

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
├── android/      # 独立 Gradle / Compose 工程
├── scripts/      # 手机工程自己的本地工具
├── docs/
│   ├── FUNCTIONAL_DESIGN.zh-CN.md
│   ├── DEVELOPMENT_PLAN.zh-CN.md
│   ├── DESIGN_SPEC.zh-CN.md
│   ├── APK_READINESS.zh-CN.md
│   └── IMPLEMENTATION_STATUS.zh-CN.md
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

原型运行与验证命令见[原型说明](prototypes/assistant/README.md)，原生构建与真机验证命令见[Android工程说明](android/README.md)。这些命令只作用于手机仓库，不构建或操作父级电视应用。
