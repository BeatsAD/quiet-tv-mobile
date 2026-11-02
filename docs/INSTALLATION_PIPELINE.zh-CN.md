# 安装、桌面与验证实施记录

## 手机端实现

- 系统SAF选取完整单APK，复制至手机私有目录；512MB上限、分块传输、持久元信息、SHA-256、完整APK签名核验。检查包名、构建号、minSdk、原生ABI、HOME组件、分包依赖。当前不安装split集合。
- 公开签名清单采用 `keyId/payload/signature` 信封，对原始解码payload执行SHA256withRSA。默认最低revision12，以已接受的最高revision继续防回退；来源失败或验签失败不降低基线。
- 按实际电视API/ABI选包；覆盖升级匹配包名/签名/已知档位及HOME形态，不降级，不以CPU名称猜系统ABI。无法识别现有档位时使用明确本地包，不自动跨形态替换。
- 镜像与官方HTTPS源切换，限制跳转主机、清单大小、文件大小与时限；摘要、长度和实际APK身份均一致后才生成计划。本地包仅称本地签名核验，不冒称官方摘要核验。
- 计划固定设备身份、当前用户、已有包状态/签名、原HOME、可用空间和文件摘要。确认后重新读取；变化或过期需重新确认。
- 发送前持久保存计划；传输到唯一临时文件→完整读回SHA-256→单APK当前用户覆盖安装→包名/构建号/签名/字节摘要读回。没有降级、卸载后重装或自动重放策略。
- Android24以上仅在现场命令能力明确、默认HOME可读且旧桌面有记录时配置默认HOME；旧固件未适配路线保持受限，不停用原桌面。兼容接管和ADB保持还依赖精确适配或经过认证的电视接口。
- 四项使用验证逐项记录用户观察、时间及配置修订。配置/版本变化撤回结果，完成态仅来自安装、配置、当前默认HOME及四项通过。恢复原桌面要求身份/用户/现场结果匹配原记录，保留QuietTV和应用数据。
- Room v2→v3增加版本化领域记录，保留任务和设备表；没有破坏性迁移。用户启动的长传输使用dataSync前台服务，确认启动后执行，可停止，不在进程重启时自动恢复写入。

## 受信公开依据

已读取公开QuietTV仓库提交`c6951f5f5047a4e60b7f3c178f190d855120177a`中的`UpdateManifest.java`、`UpdateRepository.java`和`docs/UPDATES.md`，以及revision12公开清单。手机实现独立，不依赖父工程源码或密钥。

公开SPKI公钥SHA-256为`6b9eeb2d2a9f4255b6b3e3fc3c6a97de55c6252c7939b38509a8b975bcc04699`，仅用于电视公开清单。助手自更新需要自己的受信发布配置，不能复用此信任根。

- [公开源码](https://github.com/BeatsAD/quiet-tv/tree/c6951f5f5047a4e60b7f3c178f190d855120177a)
- [公开签名清单](https://raw.githubusercontent.com/BeatsAD/quiet-tv/main/updates/updates-v2.json)
- [AOSP apksig](https://android.googlesource.com/platform/tools/apksig/)
- [Android前台服务时限](https://developer.android.com/develop/background-work/services/fgs/timeout)

## 当前验证与边界

JVM21项通过（含明确用户解析、默认/显式启用状态、路径与组件参数）；Android14手机16项通过，包括完整签名及篡改拒绝、公开standard/legacy14归档解析、真实发布清单验签/防回退/选包、前台服务启动和停止、Room/Keystore/失败路径、两主题五入口及编辑保存/取消。公开电视APK只作为手机读取的测试文件，未安装至手机或电视。

Lint为0错误、31警告及1提示。有一次测试在测试包安装结束前启动，加载旧测试类失败；待安装完成后重新运行的16项全部通过。原始记录保留在忽略目录`output/install-module/`，不将失败过程删除或计作通过。

**没有连接电视，没有电视安装/HOME/升级数据保留/恢复验收。** 镜像网络可用性、厂商命令与旧系统路径、实际后台限制、所有连接状态的视觉对照仍需各自验证。本记录是手机实现进度，不表示M3的真机退出条件已满足。
