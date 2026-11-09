# Brooks-Lint Review

**Mode:** PR Review
**Scope:** 手机仓库main `17b89f1`至`a52e51f`，52个文件；按安装、打开、缓存和此前构建68修复分组，重点抽查高风险状态及对应测试。签名清单信封不手改，以验签检查。
**Health Score:** 80/100（修复前诊断，4项Warning）

本地合并前发现4项行为问题，先记录诊断，再修复并验证；没有因方法长度、DTO或协议测试夹具规模提出额外重构。修复复用既有结构，未增加或升级依赖。评分保留修复前诊断，不把修复后的结果重新评分；这是本仓库首条Brooks趋势记录。

## Findings

### Warning

**R6 更新失败被当作安装读取完成 [quick-fix]**

Symptom: `AssistantApp.kt`的home-plan交接只检查busy/installRead，不检查error；已安装后检查更新失败会跳回结果浮窗。
Source: *Domain-Driven Design* — invariant ownership；*Code Complete* — explicit error paths。
Consequence: 用户丢失本地APK回退入口，无更新或来源失败不能在原计划内继续处理。
Remedy: 在`AssistantApp.kt`该交接条件保留错误分支，仅无错误的安装读取自动进入结果；覆盖已有安装、更新失败和取消后重进。

**R6 安装读取复用历史前台结论 [guided]**

Symptom: `readDesktopSetup`对匹配的旧安装记录只更新readAt，沿用LaunchStatus.VERIFIED。
Source: *Domain-Driven Design* — lifecycle invariants；*Software Engineering at Google* — observable behavior contracts。
Consequence: 重连后即使电视已离开QuietTV，只读APK也会显示“位于前台”。
Remedy: 在`AssistantViewModel.kt`安装读取时撤回旧打开结论，保留安装身份及原任务记录；未知打开仍由当前前台读取核对，不重发。

**R3 清单缓存与数据库修订号存在回退窗口 [guided]**

Symptom: `ReleaseRepository.catalog`先写新清单缓存，调用方随后才保存数据库修订号；下一次检查的floor没有包括有效缓存。
Source: *The Pragmatic Programmer* — DRY；*A Philosophy of Software Design* — Information Leakage。
Consequence: 缓存已接受较高修订但调用方中断时，较旧有效信封仍可覆盖缓存；并发获取也可能覆盖较新结果。
Remedy: 在`ReleaseRepository.kt`把有效缓存纳入最低修订，提交缓存前在短临界区重新核验；保留高floor下联网修复缺失缓存的路径，用真实12/15签名信封检查。

**R6 前台未匹配被当作通信失败 [quick-fix]**

Symptom: `ForegroundUnconfirmedException`进入通用断连分支，虽然刚完成的前台读取表明传输仍可用；通用启动拒绝文案还写死QuietTV。
Source: *Code Complete* — error-handling discipline；*Domain-Driven Design* — Ubiquitous Language。
Consequence: 打开已发出却未匹配时丢失当前连接，结果浮窗无法直接重读；其他应用的拒绝提示也显示错误名称。
Remedy: 在`AssistantViewModel.kt`保留健康传输，同时保持UNKNOWN账本及写入阻断，仅允许显式只读核对；在`InstallCompatibility.kt`恢复通用应用措辞。

## Fix Summary

| Finding | Tier | Target File | Action |
| --- | --- | --- | --- |
| 更新失败交接 | quick-fix | AssistantApp.kt | 成功交接排除错误状态 |
| 历史前台结论 | guided | AssistantViewModel.kt | 安装读取清除历史打开状态 |
| 缓存修订回退 | guided | ReleaseRepository.kt | 以有效缓存提高floor并再次验证写入 |
| 打开结果分类 | quick-fix | AssistantViewModel.kt、InstallCompatibility.kt | 未确认保留连接与UNKNOWN，通用文案 |

## Summary

合并范围包含原构建68修复`64e1ab5`和安装A至E（至`a52e51f`），已分组核对来源与数据边界。四项问题均已修复并有对应回归检查。修复复用现有执行器、记录、AtomicFile与浮窗，不增加通信库或电视适配规则。该记录随本次手机仓库本地main合并交付，不涉及父级电视仓库或远程同步。

## Verification

| 检查 | 最终结果与范围 |
| --- | --- |
| JVM | 全量153项通过，0失败、0跳过 |
| 手机后端 | 44项通过：安装协议10、签名清单5、成果存储6、性能存储12、桌面规则/恢复6、真实APK检查4、任务账本1 |
| 手机界面 | 37项通过：安装结果9、原配置9、共享连接6、性能6、成果界面7；无跳过 |
| 安装跨进程 | persist/verify两阶段各1次通过，进程变化；重开后只读核对，不重发上传、安装或打开 |
| 性能跨进程 | seed/reopen两阶段各1次通过，PID由16985变为17044；保留两侧样本，未完成采样标为中断 |
| 构建与产物 | 生产包、仪器包编译，独立手机签名，仅arm64-v8a与16KB ZIP对齐均通过 |
| Lint | 0错误、40警告、1提示；未增加抑制 |
| 原型 | 28个运行时保护文件检查、TypeScript/Vite构建通过，保留既有大于500KB的JS提示 |

实体手机为Motorola XT2201-2、Android14/API34、用户0、115%字体。81项常规手机检查和上述四次跨进程阶段调用分别记账，后者不写成四个独立业务场景。协议仅访问手机127.0.0.1，使用隔离内存DAO或独立QA数据库；没有电视客户端。

回归证据边界：旧构建72确实复现了重新读取沿用VERIFIED和前台不匹配误断连两项协议断言失败。更新错误界面的初轮运行因手机安全锁屏而未建立Compose树，属于环境阻碍，未记为业务复现；用户解锁后，构建73的更新错误回归及其余界面检查全部通过。清单检查使用真实签名revision12/15信封，在缓存提交边界验证旧修订拒收及原字节保持，也验证缺失缓存仍可在较高调用方floor下修复；未声称执行过旧版线上回退攻击。失败日志与最终日志分开保留。

## Phone data and artifact

覆盖安装72→73前备份当前手机内部资料，以本轮基线进行逐文件、逐表比较，未回滚上一轮之后增加的任务。原199个文件无缺失，原136个偏好/凭据文件摘要保持。生产库395条任务、2台设备、41项保存资料及其他原表、SQLite序列、结构、Room身份均保持，其他原数据库也保持。新增2个文件为本轮独立QA库，没有清理它们或改写生产记录。

唯一变化的原非数据库文件为AndroidX ProfileVerifier的`files/profileInstalled`编译缓存，24字节中的安装更新时间与系统lastUpdateTime一致。最终已安装APK摘要与归档73一致，检查结束后打开实际未连接首页，不保留受控电视界面。

| 项目 | 值 |
| --- | --- |
| 文件 | `QuietTV助手_0.1.0-73_安卓8及以上_arm64-v8a_测试版.apk` |
| applicationId | `home.quiet.mobile.debug` |
| 版本 / 构建 | `0.1.0` / `73` |
| 最低系统 / 架构 | Android8/API26 / `arm64-v8a` |
| 字节 | 52,735,827 |
| SHA-256 | `50bbd62b0f74b091a2aa3bd38e7cb6a4ba240ed83a71193c8e6971d57f2fbf04` |

APK、签名/对齐证明、手机截图、备份、比较摘要及失败/最终日志均保留在忽略目录`output/quiettv-install-review-20261109/`，不进入提交。已归档产物保持原字节。

## Remaining boundaries

全部电视验证继续暂停，包括只读Sony专项和现有电视模拟器。本轮没有电视安装、HOME切换、预装处理、重启、待机或现场恢复。旧系统命令与状态分支只有源码及受控协议依据；真实安装/升级/打开/中断核对仍待F阶段，不按品牌宣称兼容。精确固件审核规则仍为空，不影响通用QuietTV安装能力，也没有因此开放厂商桌面接管。

最低API26实际运行及完整TalkBack体验仍待对应环境验收；本轮未将普通Compose节点检查记作完整读屏验收。没有推送、公开源码、发布APK或部署服务。
