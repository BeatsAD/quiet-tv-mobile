# 首页浮窗与搜索雷达构建30手机更新

日期：2026-11-03。按用户要求更新手机安装包，保留现有功能和数据；电视验证继续暂停。

## 源码和安装包

手机现场已是构建29，而本聊天旧记录仍为25。本次采用已完成整合的main `dce3fcc`，保留构建29的统一间距、深色浮窗边框定位、关于页修复、9张压缩WebP及50%不透明度，也包含首页流程浮窗、连接Tab、搜索雷达、原生深色开关和AutoAwesome图标。当前交付在`codex/mobile-prototype-parity`分支递增为构建30，没有修改其他工作区或将旧包降级安装。

统一间距组件已移除Tab自带外距，因此原生雷达上内边距从4dp补为16dp，维持此前确认的间隔。未改变实际发现、授权、安装和恢复模型。

| 项目 | 结果 |
| --- | --- |
| 包名 | `home.quiet.mobile.debug` |
| 版本与构建 | `0.1.0`，30，Android8/API26及以上 |
| 归档 | `output/radar-phone-build30/QuietTV助手_0.1.0-30_安卓8及以上_实验版.apk`及同名SHA-256文件 |
| 大小 | 124,468,218字节 |
| SHA-256 | `b27ffafb0454635f79fb2ba1fbb13fc343367fbfbc4b8860d252daad106cc447` |
| 独立手机debug证书SHA-256 | `83d7e230f76a6c444b9924ab411f43da0166277c3369a339b2666ff4e40b5886`，与原构建29相同 |
| 验签及16KB zipalign | 通过 |

远程核心源码/构建脚本未改变，本次跳过`buildRemoteCore`，使用已安装构建29的4ABI `libquietremote.so`原字节，打包后逐项核对一致；没有重编或声称重新验收远程核心。9张WebP的包内字节与源码一致，雷达两层PNG均已打包。生产输入摘要在构建期间与归档前一致。

## 构建和手机检查

- 本工程`assembleDebug`、`assembleDebugAndroidTest`、`lintDebug`通过；Lint XML为0错误、40警告，未增加抑制规则。
- 相关连接状态与身份策略JVM6项通过；整合main此前35项JVM检查见[整合记录](MAIN_EMPTY_STATE_MERGE.zh-CN.md)，未重复运行未改动的全部逻辑测试。
- 唯一安装目标Motorola XT2201-2，Android14/API34、用户0、1080×2400、400dpi、字体115%。明确USB目标`install -r`返回Success，29→30保留数据覆盖安装；首次启动前及检查结束后，已安装APK摘要均与归档一致。
- 首次启动前UID、首次安装时间、数据目录及inode保持，数据库/WAL/SHM、DataStore和受保护ADB身份共5个关键文件摘要全部未变。原包、关键文件备份和摘要仅保存在本仓库忽略目录。

手机专项`OK (4 tests)`：

1. `SearchRadarPhoneTest`：在受控QtSheet/Tab中渲染真实SearchRadar组件，深浅色均可见；推进500ms后的实际像素发生变化，确认扫描层旋转；移除组件后状态文案消失。没有启动发现服务或建立电视连接。两个主题的无损PNG已目视复核，环线、扇面、中心图标和文字清晰。
2. `PrototypeParityTest#rootScreensUseSharedPrototypeComponentsInBothThemes`：五个根页在两种主题下可打开和渲染，保留原生深色外观控件。
3. `FoundationTest#themeSwitchWorksBothWaysAndSurvivesRecreation`：真实开关双向切换与Activity重建保持，结束恢复原主题。
4. `AboutScreenTest`：关于页玻璃图标及文字在双主题下正常，保留之前资源加载修复。

测试APK也在安装返回Success后核对已安装字节，未把旧测试包结果当作本轮通过。手机检查结束后，偏好与受保护ADB身份仍与更新前一致；全部6张数据库表逐行指纹相同，保留123条任务、2个设备档案和11条保存项。原有待核对记录保留，首页仍如实显示橙色“结果待核对”，没有伪造已连接或清理历史。

手机最终已恢复深色并停留助手首页，应用进程日志中没有FATAL EXCEPTION。实机截图`phone-final-home.png`以及`radar-qa/dark.png`、`light.png`、根页截图、测试、构建、输入摘要和数据读回均保留于忽略目录`output/radar-phone-build30/`。拉取的parity目录含历史截图，本轮只以这次测试写入的五根页深浅色图为新证据，未把其他历史图片列为新验收。

## 边界

本轮确认手机覆盖升级、相关渲染和上述界面操作。雷达采用受控组件状态检查，没有在真实电视上触发搜索/授权/连接，也没有执行电视安装、配置和验收。系统关闭动画的动态切换、厂商时序、其他手机/API与真实电视流程仍待相应授权及验收；没有更改手机系统动画或网络设置、操作其他模拟器、推送远程或公开发布。
