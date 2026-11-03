# 缺省插画压缩与手机更新

2026-11-03，按用户提供的 `tinified.zip` 分析并优化9张透明插画，在原生手机助手中以50%不透明度显示，保留数据覆盖安装到Motorola。图片原稿和用户ZIP保留原样。

后续已按用户要求合入main，并保留其他分支的首页浮窗与雷达更新，见[main整合记录](MAIN_EMPTY_STATE_MERGE.zh-CN.md)。下文保留本专项构建29的来源与手机验收边界，不将后续组合源码视作该APK内容。

## 压缩结论

Tinify后的PNG仍约1500×1049，9张共1,959,758字节。界面使用200×140dp，采用600×420像素足够覆盖3倍密度；本次手机400dpi实际绘制500×350像素。

| 600px候选 | 9张总字节 | 结论 |
| --- | ---: | --- |
| 优化PNG | 1,202,640 | 仍较大 |
| 无损WebP | 822,658 | 可继续节省 |
| WebP质量88 | 235,736 | 本次采用 |
| WebP质量82 | 209,450 | 仅再少26,286字节 |

最终每张22,508～30,438字节，总量减少87.97%。WebP的Alpha与同尺寸PNG参考逐像素一致，未压成实色背景。在深浅色背景、50%不透明度下，对比参考图的单张平均RGB绝对误差最大约0.264/255；实看透明边缘、磨砂层次及轮廓正常。继续降质量收益较小，本轮保留质量88。资源来源、输入/输出摘要与各张体积见[资源说明](../android/artwork/empty-states/README.md)和[资产清单](../android/artwork/empty-states/manifest.json)。

透明PNG的文件压缩不会降低解码像素数。缩到600×420后，每张ARGB解码实测1,008,000字节；原尺寸按4字节像素估算约6.29MB。该手机专项中单张解码2.65～3.43毫秒，这是一次资源解码采样，不代表冷启动或端到端性能基准。

技术依据：[Android图片尺寸优化](https://developer.android.com/develop/ui/views/graphics/reduce-image-sizes)、[WebP透明通道](https://developers.google.com/speed/webp/docs/compression)、[Compose资源加载](https://developer.android.com/develop/ui/compose/resources)。

## 原生使用

- 9张WebP置于`drawable-nodpi`，随APK内置，页面没有图片下载或MasterGo链接依赖。
- `EmptyStateArtwork`在IO调度器解码当前场景，固定200×140dp容器并保持比例；切换场景重置图片，避免显示上一张。
- 图片层使用`alpha(0.5f)`，资源保留完整透明通道，文字、按钮和其他控件不跟随变淡。
- 缺省标题15sp常规字重、22sp行高，说明13sp、20sp行高，遵守Android字体缩放。
- 接入连接/授权、应用分类、文件目录/详情、截图、操作/传输记录、个性化设置/视频、远程检查及未配置更新渠道等现有入口。恢复页区分“未连接，尚未核对”与“已连接，暂无可恢复应用”。未连接应用/文件/截图页可进入既有连接流程。
- 原生深色外观开关、底栏AutoAwesome和其他工具图标保留。本轮不改浏览器原型或MasterGo设计区。

## 构建与来源

在独立分支`codex/mobile-empty-illustrations`及隔离工作区实施，基于已提交的手机构建28源码`e547538`，保留统一间距、关于页修复和深色弹层修订。原工作区的首页向导等未提交修改没有混入。

| 项目 | 结果 |
| --- | --- |
| 包名 | `home.quiet.mobile.debug` |
| 版本 | `0.1.0`，构建29 |
| APK | `QuietTV助手_0.1.0-29_安卓8及以上_实验版.apk` |
| 大小 | 123,775,256字节 |
| SHA-256 | `dbca312ca5c3259c501304088f3c0d7f09f8ceeeb651f5e0cbe6ce16825b19bf` |
| 手机独立debug证书SHA-256 | `83d7e230f76a6c444b9924ab411f43da0166277c3369a339b2666ff4e40b5886` |
| 签名、16KB zipalign | 通过 |
| 打包9张WebP | 与源资源逐字节相同 |

执行本工程的`assembleDebug`、`assembleDebugAndroidTest`、`lintDebug`，均通过。Lint为0错误、40警告、1提示，与构建28基线一致，没有新增抑制规则。远程Go核心未变更，跳过`buildRemoteCore`，复用构建28归档的四ABI库；已核对本次APK对应原生库字节完全一致，不声称重新构建或验证远程核心。

## 手机检查

唯一目标Motorola XT2201-2，Android14/API34，用户0，1080×2400、400dpi、字体115%。原包构建28经`install -r`覆盖为29，安装后及检查结束均读回版本和已安装base.apk摘要，与归档一致。未卸载、清数据、连接电视或操作模拟器。

专项`EmptyIllustrationTest`共4项通过：

1. 9张打包图片均600×420、有Alpha，实际解码内存均1,008,000字节。
2. 9张×深浅色共18个渲染场景，截图像素与50%混合参考误差在允许的5级以内；18张截图已保存。
3. 受控恢复页区分未连接与已知空数据，连接回调路径正确。
4. 受控应用空分类可返回全部，离线连接回调正确。

受控检查仅渲染本机组件和回调，不建立电视连接。第一次仪器启动因测试APK安装尚未结束，读到旧测试包而报ClassNotFound；在安装返回Success、核对测试APK摘要后重新执行，最终`OK (4 tests)`，没有把第一次失败计作通过。

实际App页面已检查：文件/应用未连接、截图未连接、恢复中心未连接、动态壁纸无视频素材，以及文件页深浅色。截图已目视复核，插画真实可见，透明边缘正常，标题与说明没有裁切，按钮维持原对比度。通过原生开关切换主题后恢复原深色，最终停留文件页。未点击会启动局域网搜索的连接按钮。

覆盖安装及检查结束后，UID、首次安装时间、数据目录保留；安装前82个内部文件中81个摘要不变，包括偏好与受保护ADB身份。唯一变化为AndroidX生成的`files/profileInstalled`运行时标记，归属[ProfileVerifier](https://android.googlesource.com/platform/frameworks/support/+/b7d993590d1dce9dea5be0fa65f0d55024633d92/profileinstaller/profileinstaller/src/main/java/androidx/profileinstaller/ProfileVerifier.java)。6张数据库表逐行一致，任务122条、设备2条、保存项11条均保留。检查时段无该App新FATAL。

## 证据与限制

本工作区忽略目录`output/empty-illustrations/`保存压缩候选、图像对比、构建/Lint记录、APK和摘要、生产输入摘要、手机前后核对、解码日志、仪器结果及页面截图；原始数据和私有材料不提交。

本次确认本机资源和上述手机页面，不代表所有16种设计场景的真实设备验收。连接授权、真实空目录、真实应用恢复与远程状态没有在电视上触发；其他手机、超高密度设备、冷启动和低内存专项未测。电视验证继续暂停，未远程推送、公开发布或合并到main。
