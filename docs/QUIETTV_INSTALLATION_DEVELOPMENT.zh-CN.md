# QuietTV 专用安装开发记录

日期：2026-11-09。实施分支：`codex/quiettv-installation`。

从手机本地main建立分支，纳入构建68复核修复`64e1ab5`及安装方案`a44dbeb`。本地main、父级电视仓库与电视设备保持独立。

## A 安装用途与独立结果

已加入通用/QuietTV安装用途、绑定设备/用户/操作代次的文件选择上下文，以及使用现有SavedItem保存的安装和打开结果。当前版本、签名、摘要、启用状态、设备与用户不匹配时不复用旧结果；读取与本次安装分别记录。未知写入仍优先核对，原完整设置完成判定保留。界面结果入口由C阶段接入。

13项HomeWorkflow JVM专项通过，含无HOME/配置记录仍能有安装结果、未知写入阻断、跨用户/设备拒绝及过期选择器回执。初轮新增用例暴露无配置记录时先进入未安装分支，调整判定顺序后复验通过。日志在忽略目录`output/quiettv-install-20261109/`。未运行电视操作。

B至E继续实施，F电视专项暂停。

## B QuietTV身份与选包

已加入经现有公开DER公钥核验的revision15清单作为离线发行者依据，联网获取的新版清单原信封原子缓存并继续防回退。QuietTV用途核对包名、发行者和唯一正常HOME入口，通用APK用途保留。自动更新分别返回可用、当前版本、本地更新、未知形态、签名冲突及无兼容包；未收录旧构建仅对已知标准组件和最低系统形态推导，不猜测OEM或中转。首页选择器来源在C阶段接入。

新增9项选包专项与A阶段13项共22项JVM检查通过，包含旧构建272、32位系统、无JNI包、legacy档位、四段测试版号、2.0本地版本、错误签名和未知入口。没有进行电视升级。原清单验签/镜像下载/安装读回流程保留。

## C 安装结果界面与原型

首页接入独立结果浮窗，提供打开、完成、检查更新及可选默认桌面设置，取消安装后自动转入配置。文件选择器保存目标、代次和用途，首页计划仅接受QuietTV用途；同版重装和覆盖升级分别显示。原完整设置和成果区门槛保持。打开使用原执行器和身份核对，D阶段继续补中断核对与系统差异。

原生生产及仪器Kotlin编译通过。原型模板完整性和TypeScript/Vite构建通过，保留既有JS大于500KB提示。新增5项手机专项已编译，实际运行列入E阶段；没有把界面受控状态记作电视验收。原型场景边界已写入design-qa。

## D 打开结果与系统差异

打开前再次核对包、签名、摘要与启用状态，只发送一次明确组件启动，最多5次短时只读观察。分别记录拒绝、未确认和已匹配；未知打开任务进入既有待核对队列，重新读取不会重发。明确安装拒绝提供空间、签名、版本、系统和ABI原因并保留连接。写入已发送但缺少可信回执时仍记结果未知，不宣称失败等于未发生。

对照AOSP旧版命令和状态输出，加入API14–15全局包状态、API16逐用户状态及现代前台字段解析。API16只有用户清单明确为用户0时才采用单用户语义；常规非root ADB可能无法读取该清单，保持受限。API17–20的安装命令不支持限定用户，必须再次核对只有用户0才使用无用户参数安装；存在其他用户、无权限或无法解析时停止。API21以上继续显式用户安装。未扩展厂商例外。

依据为[AOSP 4.0包状态](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-4.0.4_r2.1/services/java/com/android/server/pm/Settings.java)、[4.1包管理命令](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-4.1.2_r1/cmds/pm/src/com/android/commands/pm/Pm.java)、[4.2包管理命令](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-4.2.2_r1/cmds/pm/src/com/android/commands/pm/Pm.java)、[4.4包管理命令](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-4.4.4_r2/cmds/pm/src/com/android/commands/pm/Pm.java)与[5.0包管理命令](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-5.0.2_r1/cmds/pm/src/com/android/commands/pm/Pm.java)。没有复制这些项目的实现。

44项JVM检查通过，包括8项新增兼容/启动协议检查与4项包状态检查，以及原HOME、选包和协议专项。受控API14链路核对无用户参数查询、安装、打开；启动延迟、前台不明和拒绝均证明未重发启动。仍无真实电视验收。
