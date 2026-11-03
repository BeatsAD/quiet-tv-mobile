# 内置远程手机端实施

日期：2026-11-03  构建12。手机端源码与双端远程验收分开；当前暂停全部电视验证。电视配套接口仍是候选契约，未宣称现有QuietTV具有该入口。

## 已接入

固定Tailscale `v1.104.4`、Go `1.27.3`、NDK `30.0.16248370`，本仓库`android/remote-core/`独立编译JNI C-shared库。当前仅编译`arm64-v8a`，目标API26、链接16KiB页对齐；其他架构已从构建目标及交付包移除。Gradle自己的preBuild生成忽略目录`app/build/remoteJni`，不引用电视工程或预装独立Tailscale客户端。

默认关闭，打开页面不创建/登录节点。用户主动开启后以connectedDevice前台服务运行，提供暂停通知；不申请VpnService，不修改系统路由，不设置开机启动，不在进程终止后自动开启。前台服务按[Android官方类型及权限要求](https://developer.android.com/develop/background-work/services/fgs/service-types)声明；厂商后台保活仍需实测。

登录只打开节点实际返回的`https://login.tailscale.com`受信地址，不把“返回助手”当作已登录；NeedsLogin、审批、Running、暂停分别显示。只读取必要的本节点状态，不将其他节点名单或账号资料写入业务记录。Tailscale开源核心的使用与其托管服务账号/条款独立，用户实际登录仍须自行确认。

组网状态通过自定义StateStore AES-256-GCM封装，密钥由AndroidKeystore保护；文件名摘要化、AAD绑定StateKey，替换文件与目录fsync。注销以加密墓碑表示，不递归清理目录。编译`ts_omit_logtail`并开启NoLogsNoSupport，业务日志不输出AuthURL、令牌或私钥。链接模块许可与Go运行时许可随APK资产提供，精确版本见go.mod/go.sum。

## 绑定与实际传输

第一次在局域网先核对ADB设备/固件/当前用户/QuietTV归档身份，再扫描`audience=remote`二维码。独立P-256手机身份及电视明确批准得到`remote.read/remote.bridge`访问，不能使用personal凭据替代。绑定不替代网络审批或独立ADB密钥授权。

候选`GET /quiettv-mobile/v1/remote/status`返回完整服务身份、bindingId、enabled、nodeId、tailscaleIp、servicePort。只接受Tailscale IPv4/IPv6范围。保存绑定节点与服务端点；远程连接前Go核心WhoIs核对稳定NodeID，再经tsnet.Dial拨号，普通系统Socket不能冒充用户态通道。

JNI与Kotlin之间的单连接回环中继只监听127.0.0.1随机端口，必须先交付32字节随机证明；10秒等待、有限拒绝次数，不开放通用SOCKS、LocalAPI、Funnel、SSH、入站尾网监听或任意用户输入目标代理。中继仅为本产品固定的已绑定服务端点。

服务请求在中继之上继续使用二维码SPKI和证书IP SAN验证的TLS。明确HTTP长度、禁止跳转和压缩、有界响应；凭据与预期应用上下文分别校验。设置与素材的远程连接复用该已绑定端点，且personal与remote授权始终分开。

候选`CONNECT /quiettv-mobile/v1/remote/adb`：带远程凭据、随机requestId和预期上下文；对端先核对当前用户、安装身份、绑定与scope，仅连接**本电视已核对的本机adbd**，再返回101、Upgrade=`quiettv-adb-v1`以及原样上下文/request/binding/tv标识。电视端不得接受任意地址/端口参数。101之后流仍必须完成手机独立RSA或TLS ADB认证。手机再次核对设备key、用户、固件及安装包签名/版本后才开放管理，复用原有串行执行器、保护规则与恢复记录。

暂停关闭节点、中继和远程ADB，保留局域网会话、登录状态、绑定与恢复记录。解除绑定必须得到电视明确撤销回执，电视须同时关闭该绑定所有活动桥接；离线隐藏本地卡片不等于撤销。独立ADB授权、组网账号和电视入网不随应用解绑删除。

异地检查同时检查真实移动网络、绑定服务与实际ADB身份，不以手动勾选、节点在线或截图代替电视亮屏/实体按键验收。网络变化中断现有ADB任务并保留未知结果，不重放系统写入；节点自身网络重连不等于自动重放业务。

## 验证边界

本机Go验证：封装读回、密文无明文、篡改/AAD替换拒绝、墓碑、仅接受尾网地址。当前ARM64编译与JNI加载已在构建31完成手机OFF状态检查，见[ARM64更新记录](ARM64_ONLY_PHONE_QA.zh-CN.md)；后续历史四ABI记录仅对应当时旧包。手机只进行OFF状态准备/读取/关闭，不调用start/login，不真实入网。受控HTTPS对端验证Socket传输、证书及HTTP升级后独立ADB挑战，不代表Tailscale网络、电视节点或电视桥接验收。

真实入网、账号审批、双端绑定/撤销、直连/中继、移动网络、能耗/吞吐、VPN冲突、后台/最低API及旧电视均待相应条件。没有连接或安装电视、没有部署控制服务、没有发布APK。完整M6退出条件尚未满足。

构建12验证：Go 2项通过、JVM 25项通过、手机9项通过（5项设置/HTTPS桥接、2项原生OFF/登录URL、2项原型页面）。四ABI核心LOAD段均16384对齐，APK 16KB zipalign通过，Lint 0错误。通用调试包167,121,063字节，含四ABI；后续正式包需单独评估ABI拆分与包体，当前不是体积优化版。
