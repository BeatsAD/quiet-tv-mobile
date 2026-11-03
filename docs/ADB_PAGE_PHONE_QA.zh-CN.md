# ADB 指引构建23与 Motorola 手机验收

日期：2026-11-03。范围：打包本轮 ADB 指引、保留数据覆盖安装到已授权实体手机，并检查竖屏显示。没有操作电视或公开发布。

## 安装包与源码

- Android 手机包：`home.quiet.mobile.debug`，versionName=`0.1.0`，versionCode=`23`，最低 API26。
- APK：`output/adb-page-phone-20261103-build23/QuietTV助手_0.1.0-23_安卓8及以上_实验版.apk`。
- 大小：122,944,052 字节。
- SHA-256：`c2d4bf9af9b7504b2abe9a29f086b485a3230dc47a3f551f820a48eba73d972e`。
- 独立手机 debug 证书 SHA-256：`83d7e230f76a6c444b9924ab411f43da0166277c3369a339b2666ff4e40b5886`；APK 验签和 16KB zipalign 通过。
- ADB 页面依据本仓库 `5894b8a`、`0e1795a`、`c9111a6`。打包期间当前开发树已合入 `0d7772f`；此包保留其中已合入内容，本任务唯一新增生产配置修改为 versionCode 22→23，没有修改其余生产逻辑。文件导航等其他功能不计入本轮手机验收。
- 本轮后续提交只登记构建号与交付记录；构建材料、日志、手机转储及截图均留在忽略目录，不进入提交。

## 手机与数据读回

Motorola XT2201-2，Android14/API34，固件 `U1SC34.1-43-3-4`，安卓用户0。屏幕1080×2400，密度400（2.5px/dp），系统字体115%。仅使用明确 USB 序列号操作该手机，没有操作同时在线的模拟器。

安装前现场为构建22。使用 `adb -s <手机> install -r <归档APK>` 返回 Success，未卸载或清数据。安装后读回构建23及版本0.1.0，手机 base.apk SHA-256 与归档完全一致。应用 UID、首次安装时间和数据目录 inode 保持一致；启动前的 DataStore 偏好文件 SHA-256 与安装前一致。相关原始材料在 `phone-before.json`、`phone-after-install.json`、`preferences-*.sha256` 和 `install.txt`。

## 实机显示与交互

| 检查 | 观察结果 |
| --- | --- |
| 首页进入指引 | 从「如何开启电视 ADB」进入真实 Android 指引页，默认通用内容和三个编号步骤完整 |
| 实际间距 | 通用页 UI 层级读数：相邻步骤说明末尾到下一标题为40px，即16dp；标题到说明为15px，即6dp。读数在 `layout-metrics.json` |
| 品牌选中态 | 通用、索尼与海信均实际点击；选中蓝底白字、正文随品牌切换。横向滑动可查看后续品牌，未误切内容 |
| 长步骤与纵向滚动 | 海信四项长步骤按内容换行；纵向滚动后可完整看到提示、连接折叠栏和主按钮，没有正文重叠或主按钮被底栏遮挡 |
| 连接与授权 | 真实展开后四项说明完整，配对说明和手机授权说明可阅读；继续滚动可见主按钮，没有点击主按钮发起电视连接 |
| 移除来源 | 手机指引中没有「参考来源」入口 |
| 深浅色与字体 | 已查看深浅色截图，标题、说明、选中 Tab、提示和按钮完整。手机字体115%使顶部说明自然换为两行，保留系统字号适配；48dp触控下限随字体按内容增高 |
| 结束状态 | 恢复原有深色外观，手机停留在通用 ADB 指引页。读取的当前应用进程日志中 FATAL EXCEPTION 数量为0 |

截图位于本仓库忽略目录 `output/adb-page-phone-20261103-build23/`：`adb-guide-final.png`、`adb-guide-light.png`、`adb-guide-sony.png`、`adb-guide-hisense-top.png`、`adb-guide-hisense-bottom.png`、`adb-guide-expanded.png`。UI XML及应用进程日志在同目录，最后结果见 `phone-qa-result.json`。

## 构建与验证边界

- 独立 `:app:assembleDebug :app:lintDebug` 通过，Lint 0错误、39警告、1提示。
- 首次 Kotlin 编译进程将中文路径解析为无效转义路径；本机以 `-Pkotlin.compiler.execution.strategy=in-process` 重试成功，没有升级依赖、重置仓库或清理目录。初次与重试日志分别保留为 `build.log` 和 `build-retry.log`。
- 首次浅色检查命中开关的装饰性子节点，尚未切换主题；改为核对上层实际可切换节点后重新执行并目视复核，只有最终浅色截图计入通过。
- 本轮是该手机的 ADB 帮助页面显示与交互检查，没有逐品牌执行电视开启步骤，也没有连接电视、改变电视设置、重复完整功能矩阵或进行横屏验收。未推送、发布 APK 或部署服务。
