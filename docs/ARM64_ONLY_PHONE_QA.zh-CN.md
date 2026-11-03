# 仅保留ARM64与构建31手机更新

日期：2026-11-03。按用户要求，仅保留`arm64-v8a`，其他CPU架构从当前构建目标与安装包移除。历史产物和验收记录保留。

## 修改范围

基于当前分支`e59050d`（含既有文件目录间距调整），将构建号30递增到31，版本仍为0.1.0，包名仍为`home.quiet.mobile.debug`，最低Android8/API26。

- Gradle `defaultConfig.ndk.abiFilters`仅保留`arm64-v8a`，过滤全部依赖带入的JNI库，包含远程核心、Conscrypt、ADB配对及AndroidX组件；debug和release均适用。
- `scripts/build-remote-core.sh`移除其他架构的循环和编译分支，固定`GOARCH=arm64`及API26的ARM64编译器。
- `buildRemoteCore`的输出限定为`remoteJni/arm64-v8a`。本次未跳过该任务，实际重新构建ARM64核心，保留原Go/Tailscale版本、编译标签和16KiB页对齐参数。已有忽略目录中的其他ABI缓存不会打入新包，无需批量或递归清理。
- 不调整R8、图片、功能、权限或签名；开发指导和当前文档同步限定ARM64。

## 安装包

| 项目 | 结果 |
| --- | --- |
| 文件 | `output/arm64-phone-build31/QuietTV助手_0.1.0-31_安卓8及以上_arm64-v8a_实验版.apk`及同名SHA-256文件 |
| 新包 | 52,242,471字节，约52.2MB |
| 构建30通用包 | 124,468,218字节，约124.5MB |
| 实际减少 | 72,225,747字节，约58.0% |
| SHA-256 | `311a39f39a96c41b1fa6c6565b47632e6d45516273ab3339560991a3a3720212` |
| 签名 | 与手机原构建30相同的独立手机debug证书，SHA-256 `83d7e230f76a6c444b9924ab411f43da0166277c3369a339b2666ff4e40b5886` |

ZIP检查和AAPT均确认只含`arm64-v8a`，共有5个`.so`，其他ABI数量为0。逐个读取ELF头，均为64位AArch64（machine183）；远程核心全部LOAD段至少16384字节对齐，APK验签与16KB zipalign通过。整个构建期间及归档前生产输入摘要保持一致。

## 构建与手机检查

`assembleDebug`、`assembleDebugAndroidTest`、`lintDebug`通过；`sh -n`脚本语法检查通过。Lint为0错误、41警告；相对此前40警告仅新增`ChromeOsAbiSupport: Missing x86_64 ABI support for ChromeOS`，与用户要求的仅ARM64手机支持范围一致，没有添加抑制规则。

唯一更新目标为Motorola XT2201-2，Android14/API34、用户0，现场64位ABI包含`arm64-v8a`。先核对原构建30和安装字节，再以`install -r`保留数据覆盖到31，返回Success；首次启动前及检查结束后，安装包摘要均与归档一致。UID、首次安装时间、数据目录及inode保持；首次启动前5个关键数据文件摘要全部未变。

测试APK安装成功并读回字节后，手机专项`OK (4 tests)`：

1. ARM64远程核心能够加载、准备、读取并关闭；保持OFF，无登录URL/节点，没有启动网络登录。
2. 远程登录URL限制检查通过。
3. 五个根页在深浅色下均可打开和渲染，保留深色外观控件与既有页面。
4. 既有ADB身份可从Keystore保护存储加载并使用，连续读回一致。

检查后，DataStore偏好及受保护ADB身份摘要仍与更新前一致；全部6张数据库表逐行指纹一致，保留123条任务、2个设备档案、11条保存项。手机恢复原深色并停留助手首页，原有结果待核对记录保留，没有自动重连或重放任务。最终App进程日志中没有FATAL EXCEPTION。

构建、APK拆分、输入摘要、手机读回、备份和截图仅保存在本仓库忽略目录`output/arm64-phone-build31/`。本轮只使用这次根页测试写入的深浅色截图，拉取目录中的其他历史图片不作为新证据。

## 支持边界

当前产物仅支持Android8及以上ARM64系统，不再支持32位ARM或Intel安卓系统。手机JNI加载与本机界面检查不代表远程组网、真实电视、授权或安装流程验收；没有start/login、VPN确认、电视操作、模拟器操作、远程推送或公开发布。
