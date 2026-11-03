# 手机助手独立更新客户端

此模块仅更新手机助手，与电视公开更新清单分离。当前没有手机助手发布仓库、持久交付签名和受信发布公钥；生产资源`mobile_update_trust.json`明确为`configured:false`，界面不发起无来源的检查，也不声称“已是最新版”。新增客户端不授权公开源码、添加remote或发布APK。

## 客户端行为

- 对静态信封的原始payload字节执行SHA256withRSA，固定keyId及手机自己的公钥。拒绝电视更新公钥、跨产品包名、旧revision和不匹配的当前助手签名。
- 在本助手包名/调试或正式变体、当前签名、实际手机API与ABI内选择更高versionCode；URL限定独立发布目录及允许的HTTPS跳转主机。
- 手动下载，限制长度/时间/手机空间，校对SHA-256、完整APK签名、包名、构建号、minSdk及实际原生ABI，不接受缺少split集合的安装。
- 系统未知来源授权按需打开；返回后再次主动点击安装，不自动承接安装。通过只暴露`files/mobile_updates/`的FileProvider临时授予所选APK读取权；ADB/模型/组网凭据目录不在授权范围。
- 发送前保存当前手机UID/版本及待安装目标记录，交给安卓安装器后保持待系统确认。Activity返回及新进程打开时读取实际包、签名和构建号，仅匹配才完成；取消、未知和读取失败保留记录，不卸载或自动重放。
- 手机本地任务使用应用所在用户的Context及系统安装器，未通过隐藏API猜安卓用户编号；任务保存实际phoneUid，TV操作仍必须使用明确读到的电视安卓用户。

## 待配置的发布材料

由项目所有者确定手机助手自己的发布地址、持续交付APK签名与独立清单签名公钥后，填写资源。资源schemaVersion为1：`configured:true`、`keyId`（以`quiettv-mobile-update-`开头）、`publicKeySpkiBase64`、`minimumRevision`、`channel`（test/stable）、`manifestUrls`、`downloadPrefixes`（完整HTTPS目录并以`/`结束）、`redirectHosts`。这些是公开信任材料，不包含私钥；当前没有填入虚构源。

信封字段：`keyId`、`payload`（Base64）、`signature`（Base64）。签名覆盖Base64解码后的原始UTF-8 payload，不重新序列化后验签。

payload字段：`schemaVersion:1`、单调递增`revision`、`releases`数组。单个发布包含`packageName`、`versionName`、全局递增`versionCode`、`channel`、`minSdk`、`abis`、`signerSha256`、`bytes`、`sha256`、`url`及`notes`。一份清单只服务一个明确的包名/变体；同一清单中构建号唯一。空abis表示无架构限制，不表示漏读架构。

首次正式发布、托管地址可用性、签名轮换/撤销策略与系统安装升级闭环仍需明确材料及独立验收，不通过借用电视渠道补齐。

## 验证

构建及JVM25项通过；Android14手机12项通过。新增检查使用临时测试发布密钥和实际助手APK字节，验证独立清单签名、防回退、跨产品/签名拒绝、相同构建拒绝更新、实际APK核验，以及FileProvider目录隔离。UI验证未配置发布源时不生成下载/安装任务或最新版本结论。没有实际打开未知来源授权或安装器，没有声称完成真实在线自更新。

Lint为0错误、34警告及1提示。证据保留在忽略目录`output/mobile-update-*`。电视连接及验收继续暂停。
