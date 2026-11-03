# 指引浮窗、应用列表与构建42手机更新

日期：2026-11-03。Motorola已保留数据覆盖安装40→42。本轮只交付本地手机开发包，没有公开发布或发起电视验证。

## 修改与来源

- ADB指引采用实际窗口高度的92%，通过`LocalWindowInfo.containerSize`换算dp，沿用系统Insets与内部滚动。品牌Tab未选中增加主题底色/边框，选中蓝底白字；上下正文间距各16dp。
- 应用读取改为添加左侧的刷新图标，48dp触控区、12dp按钮间距；未连接或任务忙时禁用。列表辅助信息只保留版本/构建号、大小，隐藏包名及来源/操作说明；详情和关键状态保留。
- 保留构建40多电视、备注、设备隔离、统一确认及既有连接/应用修复。本分支纳入已交付的构建36、40历史，包括`65a9e46`。与40的158项生产输入相比，只改变构建配置、`AdbGuideScreen.kt`、`AssistantApp.kt`、`CoreScreens.kt`；合并后输入仍与构建42一致。
- 候选41未安装：Lint提示屏幕高度取值的兼容性问题，改用实际窗口尺寸后以42重新构建，未复用41号交付不同字节。

## 最终产物

| 项目 | 结果 |
| --- | --- |
| 包名/版本/构建 | `home.quiet.mobile.debug` / `0.1.0` / 42 |
| 平台 | Android8/API26及以上，仅`arm64-v8a` |
| 文件 | `output/ui-phone-build42/QuietTV助手_0.1.0-42_安卓8及以上_arm64-v8a_实验版.apk`及同名SHA-256文件 |
| 大小 | 52,344,860字节，约52.3MB |
| SHA-256 | `df365ef6bd96833ee4ac75eccea69d3590007cb69bdf85b256f6ccf48ccc6c90` |
| 手机独立签名SHA-256 | `83d7e230f76a6c444b9924ab411f43da0166277c3369a339b2666ff4e40b5886` |

同一字节另存`/Users/changwenbin/Downloads/QuietTV-Mobile/`，与电视包目录分开。

APK/仪器包、40项JVM和Lint通过；Lint为0错误、41警告、1提示，无新增抑制。验签、包名/版本/最低系统、仅ARM64的ZIP/ELF与16KB zipalign通过。五个原生库均与手机原构建40逐字节相同，未重编译未改动的远程核心，没有启动远程服务。

## 安装与数据

唯一目标Motorola XT2201-2，Android14/API34、用户0。现场原40的安装字节与归档相同；生产包和仪器包均以明确USB目标`install -r`，返回Success。读回42生产及仪器APK与本次归档匹配，首次安装时间及数据目录保留，没有卸载、清数据或降级。

首轮严格文件摘要检查未通过，不能宣称“首次启动前全部文件不变”：安装间隙检测到两条已完成`READ_DEVICE`、`READ_SETUP`记录，设备读取时间、设备选择时间和SETUP版本/修订更新，另有Android profile安装标记变化。这些现场记录未归因，不计作本轮电视验收，没有回滚或覆盖新增资料。

随后按原始数据行和关键文件核对，最终原357条任务逐行保持、共359条；两台设备均保留，身份字段未变，仅一项`readAt`变化。25项保存记录的键全部保留，仅`DEVICE_SELECTION`及`SETUP`两行有上述时间/状态更新，其余内容保持。偏好DataStore与受保护ADB身份在安装后及检查结束后均与更新前逐字节相同，Room/Android元数据保持。

备份、私有文件、数据库和转储只在本项目忽略目录，未进入提交。记录为`installation-verification.json`、`after-install-logical-comparison.json`、`final-data-verification.json`；没有将字节检查失败写为通过。

## 手机检查与边界

既有专项`OK (3 tests)`：`SearchRadarPhoneTest`、`PrototypeParityTest#rootScreensUseSharedPrototypeComponentsInBothThemes`、`FoundationTest#themeSwitchWorksBothWaysAndSurvivesRecreation`，分别检查受控雷达、双主题根页与外观/Activity重建，不发起电视请求。已查看双主题应用页测试截图，刷新位于添加左侧，未连接时禁用；不以截图中其他未检区域代替完整视觉验收。

实际深色ADB指引已查看：1080×2400屏幕中浮窗y=132至2340，保留状态栏与系统导航；Tab上下实测各40px，对应现有400dpi下16dp。115%字体下Tab自然增高约50dp，保留48dp最小触控区。证据为`guide-dark.png/xml`、`guide-layout-metrics.json`。

Sony切换检查期间手机被切到文件页，断言未完成；`guide-dark-sony.*`不作为切换通过证据。检测到现场页面变化后停止手动点击，保留当前页面，没有强制回首页或继续切浅色。浅色指引人工目视及连接后真实列表仍未验收；列表精简沿用此前原型验证和本次源码/编译检查，不为此连接电视。

最终只读核对安装字节仍为42。证据在`output/ui-phone-build42/`；原型28个受保护文件、TypeScript/Vite与Git空白检查通过，保留既有主JS体积提示。没有修改父电视工程、操作模拟器、推送远程或部署。
