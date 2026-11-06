# QuietTV 手机助手

2026-11-06首页成果统计与名单：开发分支已实现A、B阶段，移除/停用数量进入对应名单，成果区仅在安装配置和原使用验证全部完成后的最终结果显示，初始和进行中隐藏。Motorola保留数据更新到构建63；27项相关JVM、20项手机专项通过，原394条任务、2台设备、41项资料及偏好/凭据保持。性能和广告功能留待后续阶段，电视验证继续暂停，见[开发与手机记录](docs/OPTIMIZATION_RESULTS_AB.zh-CN.md)。本轮未合入main。

2026-11-04默认桌面识别修复：区分默认禁用的启动入口与常规HOME候选，统一短/全组件身份比较，重新核对时修正旧空目标，并区分入口未知与接口缺失提示。Motorola保留数据更新构建59；23项相关JVM和13项手机专项通过，原394条任务、2台设备、41项资料保持。电视验证继续暂停，见[修复与手机记录](docs/DEFAULT_HOME_DETECTION_FIX.zh-CN.md)。

2026-11-04按问题显示配置帮助：正常配置仅保留默认桌面及必要操作，遇到问题才提供对应办法和选填AI；未开放方式隐藏，保留固定底部和原安装确认流程。Motorola保留数据更新构建58；12项相关JVM、13项手机专项最终通过，原383条任务、2台设备、41项资料逐行保持。电视验证继续暂停。见[实现与核对记录](docs/CONTEXTUAL_DESKTOP_HELP.zh-CN.md)。

2026-11-04配置浮窗精简：默认仅保留桌面设置和必要信息，主按钮固定底部，高级设置和AI详情默认收起，维护检查移至ADB工具。Motorola保留数据更新构建56；11项相关JVM、8项手机专项通过，原375条任务、2台设备、41项资料逐行保持。现有安装、确认及恢复流程保留，电视验证继续暂停。见[精简与验证记录](docs/COMPACT_DESKTOP_SHEET.zh-CN.md)。

2026-11-04桌面接管开发：新增精确固件规则加载、专项停用/恢复执行器、逐步记录与断连核对、整机停用建议和保留功能选择。首页保留现有浮窗，AI仍为可选；重启与冷启动分开记录，维护状态采用独立只读授权。63项JVM及15项手机专项通过，Motorola保留数据更新到构建55，原368条任务、2台设备、41项资料逐行保持。当前未纳入真实电视审核规则，中转/守护仍未开放执行，电视验证继续暂停。见[开发与验证记录](docs/DESKTOP_TAKEOVER_DEVELOPMENT.zh-CN.md)。

2026-11-04内置任务与可选AI：本地main已合入四类skill入口、可恢复Agent、选填Brave检索、同任务原生确认续办和独立研究证据保存。基础安装不依赖模型，保留现有流程、多电视及连接浮窗。Motorola已按保留数据方式覆盖更新到构建50；24项手机专项全部通过，原362条记录、2台设备、25项资料内容和偏好均核对保持，新增测试资料单列。真实模型/搜索服务及电视专项尚未验收，见[开发记录](docs/SKILL_AGENT_WORKFLOW.zh-CN.md)。

2026-11-04本地main整合与手机更新：安装协助分支已合入main，保留构建44共享连接浮窗及多电视管理。Motorola已保留数据更新44→45；46项JVM、20项手机专项及安装字节/数据核对通过，原362条记录、2台设备、25项资料和ADB身份保持。电视验证继续暂停，见[合并与手机记录](docs/MAIN_AI_INSTALL_PHONE_QA.zh-CN.md)。

2026-11-03统一连接更新：原型与手机端保留各页按需连接入口，复用连接浮窗与当前电视选择，连接后保留原页面；首页继续安装，应用/文件按需读取，个性化保留草稿且不自动应用。已纳入手机原构建42的指引和列表修改，Motorola保留数据更新到构建44，40项JVM、8项手机检查及数据核对通过。电视验证继续暂停。见[统一连接手机记录](docs/SHARED_CONNECTION_PHONE_QA.zh-CN.md)。

2026-11-03界面包更新：0.1.0构建42已在Motorola保留数据覆盖安装，包含加高ADB指引、品牌Tab及16dp间距、标题栏刷新图标和精简应用列表，保留构建40多电视功能。40项JVM、3项手机专项及安装字节核对通过；原357条任务、设备和保存项保留，现场新增2条读取记录单独核对。仅ARM64，约52.3MB；详见[构建42手机记录](docs/GUIDE_APPS_PHONE_QA.zh-CN.md)。

2026-11-03安装流程源码更新：独立分支已接入首页自动核对与适配包准备、AI受限安装工具请求、未知写入读回及恢复资料保留。已同步本地main的多电视功能，构建42通过46项JVM及13项手机模拟器专项；未更新实体手机、连接电视或发布。构建与专项结果见[安装闭环记录](docs/AI_INSTALL_WORKFLOW.zh-CN.md)。

2026-11-03重要操作确认：9类补充确认与已有弹窗已统一为用户批准的精简居中样式，并合入本地main。0.1.0构建36已保留数据更新到Motorola，保留构建33/34功能与界面修复；40项JVM、8项手机专项、构建及数据核对通过，115%字体标签换行已修正。未连接电视或公开发布。见[手机更新记录](docs/CONFIRMATION_PHONE_QA.zh-CN.md)及[确认实施范围](docs/OPERATION_CONFIRMATION.zh-CN.md)。

安卓手机端的独立开发空间，用于 QuietTV 安装配置、电视应用管理、文件传输、维护恢复及可选的 Tailscale 远程访问。

2026-11-03多电视更新：原型与原生已支持添加、备注、切换多台电视及左滑确认删除，草稿/绑定按设备分开，历史可按当前电视或全部设备查看。Motorola已保留数据更新到0.1.0构建40，保留原设备、历史及ADB身份；40项JVM和6项手机专项、产物摘要与未验证范围见[多电视手机记录](docs/MULTI_TELEVISION_PHONE_QA.zh-CN.md)。未进行电视现场操作或公开发布。

2026-11-03界面更新：0.1.0构建34已保留数据覆盖更新到Motorola，同步连接浮窗等高、重新搜索主按钮及IP/端口输入框样式，保留构建33功能修复。双主题实机界面、三项手机专项及数据保留核对见[构建34记录](docs/CONNECTION_SHEET_PHONE_QA.zh-CN.md)。本轮未连接电视或公开发布。

2026-11-03问题修复：0.1.0构建33已保留数据更新到Motorola，修复缺设置授权误断ADB、设备信息占位、列表信息缺失/详情反复下载及普通APK安装误报QuietTV状态。Sony实测220项真实元数据，缓存详情约1.1～1.3秒，手机进程重启后仍无需重复下载。复验范围、测试包生命周期和未完成能力见[构建33修复记录](docs/SONY_FIXES_BUILD33.zh-CN.md)。个性化同步、远程、AI及自更新仍有授权或配置条件。

此前构建31已在BRAVIA VH1实测发现/连接、应用读取与APK导出、目录、单文件收发删除、截图和左右遥控。仅对授权独立测试包完成安装、升级、打开、停止、停用、原状态恢复、卸载及副本重装。历史结果见[索尼功能实测](docs/SONY_LAN_FUNCTION_AUDIT.zh-CN.md)及[安装恢复补测](docs/SONY_FIXTURE_LIFECYCLE_QA.zh-CN.md)。

历史构建31：0.1.0构建31已在Motorola保留数据覆盖安装30→31；当前仅支持Android8及以上ARM64（`arm64-v8a`）。安装包由124.5MB降至52.2MB，减少约58%，原生库仅含ARM64，4项手机检查及安装字节/数据核对通过。详见[ARM64构建31记录](docs/ARM64_ONLY_PHONE_QA.zh-CN.md)。

历史构建30：0.1.0构建30已在Motorola保留数据覆盖安装29→30，包含首页流程浮窗、连接分段Tab与搜索雷达，并保留统一间距、关于页修复、缺省插画与压缩优化。4项手机专项、安装字节及数据保留核对通过，见[浮窗与雷达手机记录](docs/RADAR_FLOAT_PHONE_QA.zh-CN.md)。

此前main整合：保留上述修改并纳入插画分支，原整合任务只合并源码；下述构建29记录对应插画专项原归档。合并与检查范围见[main整合记录](docs/MAIN_EMPTY_STATE_MERGE.zh-CN.md)。

历史插画专项：9张缺省插画由用户压缩PNG约1.96MB优化为600×420透明WebP共236KB，使用时不透明度50%，文字与按钮保持原对比度。开发包0.1.0构建29已保留数据更新到Motorola，4项专项与实际页面检查通过，见[插画压缩与手机记录](docs/EMPTY_STATE_ILLUSTRATIONS.zh-CN.md)。

间距基线：原生与原型已按4、8、12、16、24五档统一标题、说明、表单、分组、按钮和空态留白。构建28记录见[统一间距实施记录](docs/SPACING_UPDATE.zh-CN.md)。

## 从这里开始

- [开发与协作规则](AGENTS.md)
- [完整功能设计](docs/FUNCTIONAL_DESIGN.zh-CN.md)
- [具体开发方案与里程碑](docs/DEVELOPMENT_PLAN.zh-CN.md)
- [优化成果与性能前后对比开发方案](docs/OPTIMIZATION_RESULTS_PLAN.zh-CN.md)
- [视觉、交互与 Android 设计规范](docs/DESIGN_SPEC.zh-CN.md)
- [开发 APK 所需准备、当前缺口与放行条件](docs/APK_READINESS.zh-CN.md)
- [Android 工程与构建](android/README.md)
- [原生开发实施状态](docs/IMPLEMENTATION_STATUS.zh-CN.md)
- [原型还原与后续开发进度](docs/DEVELOPMENT_PROGRESS.zh-CN.md)

已加入[可交互手机原型](prototypes/assistant/README.md)，支持深浅色主题和安装配置、应用管理、文件、工具、恢复与远程访问流程。浏览器原型以Sony既有记录和场景数据展示体验；`android/`已按M0～M7接入手机端分阶段实现，使用真实连接与本机状态，不把原型计时或样例数据迁入生产逻辑。当前实现及构建/手机/电视验证范围分别见[实施状态](docs/IMPLEMENTATION_STATUS.zh-CN.md)，完整产品仍按开发方案分阶段完成。

首页连接识别与安装配置已在源码中改为精简浮窗流程，原型与原生同步；编译及浏览器检查范围见[首页浮窗记录](docs/HOME_FLOW_SHEETS.zh-CN.md)。现已随构建30交付手机；此前构建25及插画专项构建29均不包含这组首页修改。

历史构建25已将统一连接状态文案/颜色及独立连接方式更新到Motorola XT2201-2，保留构建24的工具图标、文件模块及其他任务修改，保留数据覆盖安装24→25。构建、相关JVM18项、手机专项3项及安装字节/数据核对见[连接状态手机记录](docs/CONNECTION_STATUS_PHONE_QA.zh-CN.md)。电视验证继续暂停，未公开发布。

历史构建24包含文件模块与工具页图标更新，完成Motorola XT2201-2保留数据覆盖安装，核对文件页、独立传输记录、历史保留及返回；版本、安装字节与偏好/ADB身份均已读回，详见[文件模块手机记录](docs/FILE_MODULE_PHONE_QA.zh-CN.md)。

构建24的12项工具图标与5种常规底色，以及此前手机检查见[工具图标记录](docs/TOOL_ICON_UPDATE.zh-CN.md)；本次打包继续保留这些设计。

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
