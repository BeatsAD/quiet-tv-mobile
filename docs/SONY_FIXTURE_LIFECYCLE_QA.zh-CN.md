# 索尼普通应用安装与恢复补测

后续修复：本页保留构建31当时的审计结果。确认的问题已在手机构建33修复并复验，当前结论与限制见[构建33记录](SONY_FIXES_BUILD33.zh-CN.md)。

日期：2026-11-03。用户明确授权仅对`home.quiet.mobile.qafixture`执行安装、升级、打开、停用、恢复和卸载。本轮12个独立阶段全部通过；测试应用最终已卸载，电视原有应用、版本、启用/停用集合、默认HOME及音量前后保持。

## 现场与输入

仍为Motorola XT2201-2（Android14、用户0）的助手`home.quiet.mobile.debug`，0.1.0构建31；电视为Sony BRAVIA VH1，Android12/API31、用户0、S137固件、32位ARM系统。电视原有QuietTV1.3.4/272和默认`home.quiet.tv/.HomeActivity`保持。本轮手机生产APK前后摘要均为`311a39f39a96c41b1fa6c6565b47632e6d45516273ab3339560991a3a3720212`。

测试目标来自本仓库既有`android/qa-fixture/`，不是用户的应用。两包各12,691字节，minSdk26、target31，无JNI、网络权限、HOME角色或用户资料；v1/v2分别为1.0.0/1.0.1、构建1/2，使用相同的独立手机调试证书。沿用首轮已准备的原字节，没有覆盖或重编这些测试APK。

| 输入 | SHA-256 |
| --- | --- |
| manager-v1.apk | `841152c08a79d4cd7652a80ec5815da75064dc510affd5c9beb3d6c07f16a27d` |
| manager-v2.apk | `1c4c4ce73f9355b81faba5855c1fcd8338d27953f4303af917c0b44cc4eaadb6` |

执行前独立确认电视身份/固件/用户、目标包连卸载保留记录都不存在，保存其他包及版本、启用/停用集合、HOME、音量和手机APK摘要。每个阶段重新核对同一身份，目标包、输入摘要和版本固定；失败不会自动重试或执行清理。电脑只用于现场读回、记录与调度，安装和应用变更通过手机构建31的真实ADB业务实现发送。

## 实测结果

| 阶段 | 结果 | 读回证据 |
| --- | --- | --- |
| 首次安装v1 | 通过 | 验签、安装计划、上传摘要、系统安装和安装后APK身份核对；电视版本1、installed=true |
| 打开v1 | 通过 | 手机应用详情页确认打开，实际前台为测试Activity、stopped=false；保存电视截图和首个私有数据标记 |
| v1→v2升级 | 通过 | 同签名保留数据覆盖，电视版本2；数据目录标识及私有标记摘要保持 |
| 打开升级后的v2 | 通过 | 实际打开并截图，原数据标记保持 |
| 结束运行 | 通过 | 手机真实确认按钮，电视stopped=true，启用状态仍0 |
| 停用 | 通过 | 保存原启用状态，电视enabled=3；包、版本和数据仍保留 |
| 恢复原启用状态 | 通过 | 跨手机Activity/任务重新连接后使用原记录，电视准确恢复enabled=0，未统一设为显式启用1 |
| 打开恢复启用后的v2 | 通过 | 能实际启动，数据标记仍与v1一致 |
| 当前用户卸载 | 通过 | 手机真实确认，先保存并核验单APK副本，电视当前用户包消失；记录为APPLIED |
| 从该记录的APK副本重装 | 通过 | 核对同一设备/用户与原已发送记录，安装v2，关联记录变为RESTORED；电脑独立读取电视APK的SHA-256也与v2相同 |
| 打开重装后的v2 | 通过 | 能实际启动，生成新的私有数据标记；与卸载前不同，符合APK重装不恢复应用私有数据的边界 |
| 最终卸载 | 通过 | 再次通过手机确认仅卸载测试包；独立查询确认当前用户及保留包列表均无测试包 |

安装、升级和APK副本重装通过生产`chooseApk/prepareInstall/installPrepared/prepareAppRecovery`入口调用，输入使用手机FileProvider，没有替代安装器或电脑直接安装电视APK。打开、结束运行、停用、恢复启用、卸载还经过手机实际应用详情页及确认弹层。各阶段采用独立仪器调用，为了隔离结果直接建立业务连接；本轮没有重复验收SAF选文件、安装确认页和恢复中心全部导航。首轮首页连接UI另有证据。

## 证据与收尾

[SonyLanFixtureTest.kt](../android/app/src/androidTest/java/home/quiet/mobile/SonyLanFixtureTest.kt)仅在显式授权参数开启时运行，每次只执行一个指定阶段；目标固定为上述测试包，并强制校验设备/固件摘要、用户、包、版本、归档摘要和原HOME。测试没有自动恢复或卸载的finally分支，断开时不重放写入。

- 12次阶段调用均为`OK (1 test)`，测试时间合计138.785秒，包含连接、读回、部分UI与截图。
- 本轮新增61条手机任务，12条已发送写任务均为COMPLETED，目标全部属于该测试包，没有待核对写任务。
- 最终电视所有原有包及版本、启用/停用集合与基线一致，默认HOME和前台均为原QuietTV，音量仍5；测试包不存在。已目视确认电视回到原桌面。
- 手机生产APK未替换；只编译/安装测试APK，没有改生产代码、升级QuietTV、修改其他电视应用、权限、默认桌面、重启/待机或组网。
- 手机管理会话和本轮电脑电视连接结束，保留既有调试授权。安装包、副本、阶段记录和截图保留，不执行批量清理。

原始资料仅在本仓库忽略目录`output/sony-fixture-audit-20261103/`：`stages.json`、各阶段日志/前后JSON、`baseline.json/after.json/final-checks.json`、`tasks.json`、`phone-final/`截图、`recovered-tv-apk.sha256`及`tv-final.png`。原始设备标识与转储不进入提交。

## 附加状态问题与未验收边界

在本轮为了隔离阶段而直接调用业务连接、尚未读取QuietTV安装状态的路径中，安装普通测试APK后首页错误显示“QuietTV 未安装/开始安装”；现场QuietTV一直存在且为默认HOME。截图`install-*/phone-home-after-install.png`可复现，升级后也出现。

源码原因是[AssistantViewModel.kt](../android/app/src/main/java/home/quiet/mobile/task/AssistantViewModel.kt)的`installPrepared()`对普通APK也将`installRead=true`，而此时`setup`仍为空；首页将“未核对QuietTV”误解为“未安装”。这是已复现的业务状态一致性问题；常规首页连接会自动读取QuietTV状态，本轮尚未证明用户沿常规连接页面也能触发同一路径，不能写成每次安装其他应用都会出现。此次只记录，未修复。

上述成功仅覆盖该无JNI的小型完整单APK和本台固件。不外推大型APK、split集合、其他系统/架构、多用户、断网未知结果、系统预装包、QuietTV自身覆盖升级/数据迁移或默认桌面恢复。个性化授权导致ADB断开、设备信息固定占位、列表信息及详情性能问题仍见[首轮审计](SONY_LAN_FUNCTION_AUDIT.zh-CN.md)，没有因本轮安装闭环通过而解决。
