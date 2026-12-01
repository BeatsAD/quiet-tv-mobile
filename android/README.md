# QuietTV 助手 Android 工程

按需组件入口为工具 → 通用设置。天气下载到已核对的目标电视，组网核心分别下载到手机和电视，组网最低 ARM64/API26。基础 APK 不包含 `libquietremote.so`，常规构建无需 Go/NDK；下载、登录、电视批准与 ADB 授权分别执行。GitHub 组件目录需单独审核发布。

独立生成手机组件，不调用电视工程构建：

```sh
ANDROID_SDK_ROOT=<含NDK30.0.16248370的SDK路径> sh scripts/build-remote-core.sh
python3 scripts/build-components.py pack --core android/app/build/remoteJni/arm64-v8a/libquietremote.so --version <组件版本> --output <本仓库本地输出目录>
```

Go 固定1.27.3，依赖由本仓库 `android/remote-core/go.mod` 和 `go.sum` 固定。输出 ZIP 和公开 JSON 清单汇入版本化组件目录签名。公开信任根为 `app/src/main/assets/components/public-key.der`，组件签名私钥留在仓库外，独立于两端 APK 签名。下载地址为 `ComponentRepository.INDEX`；修改地址或信任根须与电视侧同步。页面关闭不取消下载，进程被系统终止后提示重新下载，失败不替换原版本；加载中的核心更新需重启生效。

2026-11-07交付构建68：修复成果签名冲突、静置前台检查和新建对比任务隔离，PSS新增进程启动标识。66项JVM、52项常规手机专项与2项跨进程恢复检查通过；本轮功能分支尚未合入main，电视验证暂停。最低API26运行环境及完整读屏体验的边界见[复核修复记录](../docs/AE_COMPLETION_FIXES.zh-CN.md)。后续新交付包构建号须高于68。

2026-11-06广告观察E阶段已交付构建67至Motorola，保留数据覆盖更新。默认待确认，两个当前人工未出现结果才显示双勾；旧观察失效、取消、目标隔离、保存和双主题检查通过，59项JVM及44项手机专项通过，原394条任务、2台设备、41项资料及136个偏好/凭据文件保持。A～E随后均已合入本地main（截至`17b89f1`），未远程同步或发布，电视验证暂停。见[本轮记录](../docs/AD_OBSERVATIONS_E.zh-CN.md)。

本目录为独立原生安卓应用，使用自身 Gradle Wrapper。不得调用父级电视工程构建或签名。

2026-11-06性能采集与前后对比：C、D阶段已实现只读CPU/可用内存/桌面PSS采集、可选基线、固定基线与重新测量、报告事务保存、场景可比性与旧结果失效。成果仍仅最终完成态显示；无基线或指标不可用不造数。构建65保留数据更新Motorola，53项JVM和31项手机专项通过，原394条任务、2台设备、41项资料及136个偏好/凭据文件保持。C、D随后已合入本地main，广告观察现已在E阶段实现；未远程同步或发布，电视验证暂停。见[开发与手机记录](../docs/PERFORMANCE_COMPARISON.zh-CN.md)。

2026-11-06开发包0.1.0构建63已保留数据更新Motorola：包含A、B阶段首页成果统计和两类名单，成果区仅在安装配置及原使用验证全部完成后的结果中显示。27项相关JVM和20项手机专项通过，原数据库、设备、资料、偏好与ADB身份保持；仅ARM64，安装字节已核对。该A、B阶段随后合入本地main；当时性能采集与广告观察未实现，电视验证继续暂停。见[开发与手机记录](../docs/OPTIMIZATION_RESULTS_AB.zh-CN.md)。后续新交付包构建号须高于63。

## 环境与首次配置

- JDK 17及以上，本轮使用JDK21。
- Gradle9.3.1、AGP9.1.1、内置Kotlin2.2.10；Wrapper固定发行SHA-256。
- SDK Platform37.0、Build Tools36.0.0，最低运行Android8/API26，仅支持ARM64（`arm64-v8a`）。
- Compose BOM2025.08.01、Room2.7.2、DataStore1.1.7；具体版本见[版本目录](gradle/libs.versions.toml)。

`local.properties`填写本机`sdk.dir`，或通过`ANDROID_HOME`指定SDK；该配置不提交。设置`JAVA_HOME`后，在手机仓库根目录生成独立调试签名：

```sh
python3 scripts/prepare_android_debug.py
cd android
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

调试签名及随机密码只保存到仓库忽略的`private/`，不复用电视或全局Android调试签名。脚本沿用已有材料，发现缺失不会覆盖或批量清理。release APK 在 Gradle 组装后使用独立的持久发布签名。

### 手机助手独立更新渠道

正式包使用 `home.quiet.mobile`，通过 [GitHub Releases](https://github.com/BeatsAD/quiet-tv-mobile/releases) 分发。客户端从 `mobile-updates` 分支的 `updates/mobile-v1.json` 读取独立签名清单。正式版默认信任配置为 `app/release-config/mobile_update_trust.json`，其中只保存公钥与公开地址。开发版使用独立包名与签名，测试可用 `-PquietTvMobileUpdateTrustFile=/绝对路径/mobile-update-trust.json` 注入对应配置。

后续发版时，递增 `quietTvMobileBuildCode` 对应的构建号。组装并签署正式 APK 后，使用 `scripts/sign-mobile-update.py` 从最终 APK 读取版本、包名、架构、签名证书和文件摘要，并生成更高修订的签名清单。先发布 APK 到 `mobile-v<版本>-<构建号>`，核对匿名下载的摘要，再更新公开清单。签名清单的私钥和 APK 签名材料保存在 Git 忽略的私有目录。

## 运行与检查

历史开发包为0.1.0构建59，仅ARM64。修复双HOME声明与短/全组件比较导致的默认桌面误判，保留原配置/恢复流程。Motorola保留数据更新58→59，23项相关JVM、13项手机专项通过，原394条任务、2台设备、41项资料及全部原数据库内容保持。后续不同字节交付包构建号须高于59，电视验证继续暂停，见[默认桌面修复记录](../docs/DEFAULT_HOME_DETECTION_FIX.zh-CN.md)。

历史开发包为0.1.0构建58，仅ARM64。正常配置只保留必要操作，问题处理和AI按需显示；Motorola保留数据更新56→57→58，12项相关JVM、13项手机专项最终通过，原383条任务、2台设备、41项资料保持。电视验证继续暂停，见[按问题显示配置帮助](../docs/CONTEXTUAL_DESKTOP_HELP.zh-CN.md)。

历史开发包为0.1.0构建56，仅ARM64。配置浮窗已固定底部主按钮，高级设置和AI详情默认收起；Motorola保留数据更新55→56，11项相关JVM、8项手机专项及数据核对通过。后续不同字节交付包构建号须高于56，详见[配置浮窗精简](../docs/COMPACT_DESKTOP_SHEET.zh-CN.md)。

历史开发包为0.1.0构建55，仅ARM64。新增接管方案、专项恢复执行器、停用建议、独立冷启动记录和维护只读客户端；审核固件规则为空，电视中转/守护未开放，电视验证继续暂停。验证与手机更新见[接管开发记录](../docs/DESKTOP_TAKEOVER_DEVELOPMENT.zh-CN.md)。后续不同字节的交付包构建号必须高于55。

历史手机包为本地main整合后的0.1.0构建45，Motorola已保留数据更新44→45，保留最新多电视、共享连接浮窗及AI安装协助。46项JVM、20项手机专项和安装字节/数据保留通过；电视验证继续暂停。见[合并与手机记录](../docs/MAIN_AI_INSTALL_PHONE_QA.zh-CN.md)。后续新生产包构建号应高于45。

此前手机包为0.1.0构建44，已保留数据更新Motorola。各页按需连接复用同一浮窗，显示共享的当前电视与状态，成功后保留来源页；首页继续安装，原设备、记录、草稿及ADB身份保持。包含构建42指引/列表与构建40多电视等原功能。8项手机检查与交付边界见[统一连接记录](../docs/SHARED_CONNECTION_PHONE_QA.zh-CN.md)。后续不同字节的生产包构建号必须高于45。

此前手机包0.1.0构建42已在Motorola保留数据覆盖更新，包含ADB指引高度/Tab/间距与应用列表精简，保留构建40多电视功能；仅ARM64，约52.3MB。40项JVM、3项手机专项、签名/对齐和安装字节核对通过，现场新增记录与数据保留边界见[构建42手机记录](../docs/GUIDE_APPS_PHONE_QA.zh-CN.md)。

历史多电视手机包0.1.0构建40包含多设备备注/切换、左滑确认移除、独立草稿和记录筛选，并保留构建36及此前修复；6项手机专项与数据核对见[多电视记录](../docs/MULTI_TELEVISION_PHONE_QA.zh-CN.md)。

当前构建配置只保留`arm64-v8a`：应用`ndk.abiFilters`同时过滤远程、加密、ADB配对等所有JNI库，远程构建脚本只编译ARM64。已有忽略目录中其他ABI的历史文件不进入新APK，无需清理缓存；新包名称注明`arm64-v8a`。

历史手机包0.1.0构建36已在Motorola保留数据覆盖更新，统一重要操作确认并修正115%字体标签换行，保留构建33功能修复及构建34连接浮窗样式。APK仅含ARM64，40项JVM、8项手机专项、构建/签名/对齐及数据保留通过，见[构建36记录](../docs/CONFIRMATION_PHONE_QA.zh-CN.md)。

此前构建34同步连接浮窗等高、重新搜索主按钮及连接输入框样式，三项手机专项与双主题实机检查见[构建34记录](../docs/CONNECTION_SHEET_PHONE_QA.zh-CN.md)。

历史构建31在Motorola保留数据覆盖更新30→31，APK仅含ARM64，52.2MB（较原通用包减少58%）。重新构建ARM64远程核心，4项手机检查及数据保留通过，见[构建31记录](../docs/ARM64_ONLY_PHONE_QA.zh-CN.md)。

历史组合包0.1.0构建30已在Motorola保留数据覆盖安装29→30，包含首页浮窗、搜索雷达、统一间距、关于页修复和缺省插画。4项手机专项及安装字节/数据核对通过，见[构建30手机记录](../docs/RADAR_FLOAT_PHONE_QA.zh-CN.md)。此前main整合任务只合并源码，见[整合记录](../docs/MAIN_EMPTY_STATE_MERGE.zh-CN.md)。

历史插画手机包为0.1.0构建29，9张缺省插画缩为600×420透明WebP共236KB，在后台解码，仅插画以50%不透明度显示。保留数据手机更新、4项专项和实际页面检查见[插画记录](../docs/EMPTY_STATE_ILLUSTRATIONS.zh-CN.md)。

间距专项构建28统一组件内部关系与页面外距，去掉根页空顶栏；关于页改为直接读取原始玻璃PNG。历史构建、手机更新与实际边界见[实施记录](../docs/SPACING_UPDATE.zh-CN.md)。

debug包名`home.quiet.mobile.debug`，显示名“QuietTV 助手开发版”，版本`0.1.0`，构建号以当前Gradle配置为准。产物在`app/build/outputs/apk/debug/`。构建22修复个性化未连接状态，已在API28手机模拟器检查，并完成Motorola手机保留数据覆盖安装与主要未连接检查；其后同机由并行任务升级为23，见[修复记录](../docs/PERSONAL_OFFLINE_STATE.zh-CN.md)。当前为分阶段实现的原生开发包，尚未通过完整电视使用验收。开发包在前台保持亮屏便于真机验证，release没有该调试行为。构建19的手机范围见[文案清理记录](../docs/UI_COPY_CLEANUP.zh-CN.md)，核心功能基线见[手机与模拟器验收](../docs/PHONE_EMULATOR_QA.zh-CN.md)。

构建23已包含本轮 ADB 指引和样式修改，已在 Motorola XT2201-2 保留数据覆盖安装22→23，完成深浅色与指引相关实机检查；来源、归档、摘要和验收范围见[ADB页面手机验收](../docs/ADB_PAGE_PHONE_QA.zh-CN.md)。

历史构建25，已包含统一连接状态/独立连接方式，以及合入的构建24工具图标和文件模块，保留数据覆盖安装24→25，手机专项3项及安装字节/数据核对通过。来源、归档与实际范围见[连接状态手机记录](../docs/CONNECTION_STATUS_PHONE_QA.zh-CN.md)。后续不同字节的新包构建号需高于45。

历史构建24复用工具图标任务的已验证归档原字节，重新保留数据覆盖安装并核对文件入口、历史及返回，没有从当时工作区构建23配置重新生成同号不同内容的包，详见[文件模块手机记录](../docs/FILE_MODULE_PHONE_QA.zh-CN.md)。

构建24的工具图标源码已纳入当前开发分支，12项图形与5种底色继续保留，见[工具图标记录](../docs/TOOL_ICON_UPDATE.zh-CN.md)。

先用ADB设备清单确认手机唯一目标，再以明确序列号安装，不对清单中的其他设备执行：

```sh
adb devices -l
adb -s <手机序列号> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <手机序列号> shell am start -n home.quiet.mobile.debug/home.quiet.mobile.MainActivity
```

真机仪器测试先指定唯一手机：

```sh
ANDROID_SERIAL=<手机序列号> ./gradlew :app:connectedDebugAndroidTest
```

该命令只用于授权的手机；测试安装仅涉及手机助手及其测试包，不包含电视APK。测试结果和截图保留在本仓库忽略的`output/`及本工程`build/`。

## 安装流程与AI工具更新（独立分支）

构建42来自`codex/ai-install-workflow`，从本地main `138079a`开发后同步`65a9e46`的多电视功能，仅在手机模拟器测试，不覆盖实体手机或纳入另一个任务尚未提交的连接界面修改。首页可自动核对并准备官方适配包，AI协助默认为关闭；开启后可读取当前安装状态、准备包并转入原有写入确认。厂商接管与ADB保持未解锁。详见[安装闭环记录](../docs/AI_INSTALL_WORKFLOW.zh-CN.md)。

## 已实现的职责

- Compose五入口、深浅色、真实系统Insets、返回、文件选择器和明确的不可用状态。
- 独立传统TCP ADB认证，手机RSA身份由Keystore密钥加密保护；无Root或电脑ADB私钥依赖。
- ADB协议帧长度、校验、流标识和输出上限；类型化查询/Sync/按键/英文文字/截图与受限单文件操作，不提供任意命令输入。
- 广播服务发现和IP连接；连接后读取设备、固件身份、实际ABI与当前安卓用户。无唯一标识时不保存设备绑定，同地址身份变化不自动沿用。
- Room v3保存设备/任务、目标/原状态/预期/当前用户，发送前原子保存，发送后中断不重放；v1→v2→v3保留历史。DataStore保存主题与个性化草稿，系统备份关闭。
- 原型同源组件及个性化五页、手机素材/头像、真实视频预览、两屏独立效果与草稿放弃；同步仍需电视接口。
- 电视实际可读目录的多级浏览、返回上一级及路径层级导航，包含可读共享存储和U盘路径；其他目录当前仅浏览与查看文件信息。单文件收发、APK安装和删除仍限Download直接普通文件，上传新文件并读回SHA-256；遥控与当前截图支持真实ADB通道，尚未做电视功能验收。

APK安装/升级、桌面配置、应用单项处理与恢复、认证设置与素材客户端、内置远程及可选模型客户端已按阶段接入。电视配套与真实使用验收仍有条件，以下各阶段记录分别说明。搜索不到广播可用IP连接；未读取状态不会显示虚构的索尼数据或安装结论。传统ADB使用兼容校验帧与串行服务流；受限Shell指令使用本次随机结束标识核对退出码，回执缺失保持结果待核对。

原型`0.1.0 → 0.1.1`的更新场景不进入此工程。当前版本仅登记本次实际开发包，未建立公开更新渠道。

首页电视外观素材独立复制自本仓库原型的`tv-coast.png`及`tv-coast-light.png`，用于连接场景示意，不是电视当前截图。启动图标已替换为用户确认的白色半透明磨砂玻璃成稿，带自适应彩色和单色主题层，素材及导出验证见[图标说明](artwork/README.md)。构建21已保留数据覆盖安装到授权Motorola XT2201-2手机，包信息与已安装APK摘要已读回核对；上文构建19的功能检查保留为历史验收，本轮仅做更新与字节核对。

技术依据：[AGP9.1.1兼容表](https://developer.android.com/build/releases/agp-9-1-0-release-notes)、[ADB官方文档](https://developer.android.com/tools/adb)。后续范围和待验收项见[实施状态](../docs/IMPLEMENTATION_STATUS.zh-CN.md)。

传统流处理另对照[AOSP协议](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/docs/dev/protocol.md)：收到CLSE后不再回复，已关闭流的在途消息不能污染下一条串行查询。历史只读路径曾通过索尼实测；当前暂停电视验证，新功能只做本机协议与手机检查；TLS与配对现在使用独立手机适配及固定原生依赖，见[连接实现与验证](../docs/TLS_CONNECTION.zh-CN.md)。

Sync实现对照[AOSP文件协议](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/docs/dev/sync.md)。当前目录映射限定用户0；非零用户尚未适配时停止文件操作。手机文件选择后的设备身份再次核对，不能跨目标沿用。

安装来源、完整APK验签、绑定目标的安装计划、默认HOME与原桌面恢复、逐项观察记录、前台传输及当前边界见[安装实施记录](../docs/INSTALLATION_PIPELINE.zh-CN.md)。

应用资格、单项操作、APK副本、当前用户恢复与边界见[应用实施记录](../docs/APPLICATION_MANAGEMENT.zh-CN.md)。

助手独立更新客户端、当前缺少的信任材料与系统安装边界见[手机更新协议](../docs/MOBILE_UPDATE_PROTOCOL.zh-CN.md)。

个性化手机认证客户端、设置修订/冲突、完整素材提交、按设备加密草稿与原请求核对已接入；构建11手机6项通过。电视配套与真实同步未验收，见[设置候选协议](../docs/PERSONAL_SERVICE_PROTOCOL.zh-CN.md)。

内置Tailscale用户态核心、独立远程绑定/受限TLS桥接、暂停及异地检查客户端已接入。构建12手机9项通过，未真实入网/连接电视，见[远程手机实施](../docs/REMOTE_CLIENT.zh-CN.md)。

可选模型SSE、请求内容预览、按服务地址密钥隔离及同一任务入口见[模型客户端](../docs/AI_CLIENT.zh-CN.md)。

内置远程构建另需Go1.27.3及NDK30.0.16248370；将Go加入PATH，SDK可通过`ANDROID_SDK_ROOT`指定。Gradle自动调用本仓库`scripts/build-remote-core.sh`仅生成ARM64库，不运行父工程。固定模块版本和校验见`remote-core/go.mod/go.sum`。
