# 无线配对、TLS与身份核对

手机原生连接补充，不包含本轮电视验证。

## 实现

- 搜索传统ADB、TLS连接及配对三类真实广播；解析串行化，停止或重新搜索后的旧回调不沿用；不扫描网段。
- 配对端口、连接端口分别填写。六位码只在当前页面内存保留，提交、取消、离开及Activity重建后不恢复，不进任务、日志或报告。
- 配对采用SPAKE2与TLS导出密钥绑定；手机沿用独立Keystore保护的RSA身份。成功配对不等于连接成功，仍需在连接端口完成TLS与设备/用户核对。要求TLS的请求拒绝降级为传统AUTH。
- 传统通道保留本仓库串行协议；收到STLS时在原Socket升级TLS1.3。TLS的自签名证书处理只用于ADB，不修改全局HTTPS信任或系统设置。
- 超时或取消关闭本次配对中继及Socket；不自动重新配对。可能已经影响授权的中断任务保留结果待核对。
- 同IP/端口读到不同设备/固件/用户身份时，需要显式确认，并再次读取，确认只覆盖刚看到的旧/新身份及原地址。第三个身份仍拒绝沿用。旧记录保留；缺稳定标识只能临时只读连接。
- 当前用户优先读取系统命令，旧固件仅接受唯一、明确的前台Activity用户；不能读取时不猜用户0。诊断支持主动重新读回身份/用户。
- 写入前保存目标、原值、预期与用户；准备阶段被取消后不进入发送。记录详情可查看这些信息。受限Shell通过随机结束标识核对退出码，使用旧shell可用的echo，不依赖printf。

## 依赖与来源

固定LibADB Android3.1.1、SPAKE2 Android2.2.1、Conscrypt2.7.0、Bouncy Castle1.86。Gradle依赖SHA-256清单位于`android/gradle/verification-metadata.xml`，记录当前接受的公开依赖字节，后续构建校验，不将首次记录哈希等同额外安全审计。

仅适配一份配对上下文：移除GUID日志、按AOSP校验服务端类型1、处理早期取消及清除派生密码缓冲。源码固定提交、Apache选项、BSD/LGPL/GPL及其他组件许可随APK资产交付，见`android/licenses/PAIRING_NOTICES.md`。未复用父级电视工程源码、配置或密钥作为编译输入。

参考：[AOSP配对协议](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/pairing_connection/pairing_connection.cpp)、[PeerInfo类型](https://android.googlesource.com/platform/system/core/+/d179cbc/adb/pairing_connection/include/adb/pairing/pairing_connection.h)、[LibADB固定源码](https://github.com/MuntashirAkon/libadb-android/tree/c849886ebc6d48e7b46d967e78a6bb65c90c3b74)。

## 取得的证据

JVM18项通过，覆盖帧/认证/退出码/Sync、禁止TLS降级、旧用户识别、身份确认范围及发送前取消。手机本地服务完成TLS1.3同Socket升级和手机证书校验、SPAKE2成功、错误配对码拒绝及取消中断四项；随后与基础UI/存储检查合计11项通过。补充原型滑块和预览后，手机13项通过；修正控件可见尺寸与透明触控范围后，另2项界面复核通过。最后的会话归属与发送后未知状态修正再通过9项基础/界面回归。

四ABI的16个SO均检查到LOAD段16KB对齐，APK也通过16KB zipalign。运行证据仅来自当前摩托罗拉Android14手机，未完成最低API26、其他ABI、16KB页运行环境或电视固件验证。当前没有后台常驻/自动重连保证；已有写入不会因页面或进程重开而自动重发。

原始记录在忽略目录`output/prototype-parity/`。后续按开发计划继续安装配置与通用管理，不把本机服务端当作已授权电视验收。

过程归档构建6：output/prototype-parity/QuietTV助手_0.1.0-6_安卓8及以上_实验版.apk，37164013字节，SHA-256 `c9d599e4f20b76c609fbd9eb91ee7d3ab3fc1ea61ec386de15dc9b9628294d52`；与手机已安装base.apk逐字节哈希一致。独立调试签名沿用原指纹，未发布。

许可文本空白规范化后递增为构建7；功能代码保持上述验证范围，构建7另3项界面/密钥检查通过，已安装及归档字节一致；最终字节与安装情况另存忽略目录receipt-7.json。构建6原文件保留，不覆盖。
