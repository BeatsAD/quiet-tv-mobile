# 个性化设置客户端与候选服务协议

日期：2026-11-03  手机构建11。此协议为手机端实现及本机HTTPS对端测试的候选契约，尚不是已发布QuietTV的能力。电视端源码开发范围待确认，电视验证按用户要求暂停。

## 手机行为

原型的实时/手动调整、两屏设置、素材和问候语保留。未连接设置服务时只保存手机预览；连接成功也不会发送旧草稿。用户明确载入电视配置后，按电视支持字段调整。实时调整在前台合并220毫秒窗口，执行串行；返回后台停止尚未发送的实时调整。已发出任务保留前台传输及结果核对。

每个绑定独立保存凭据、素材映射和加密草稿。载入期间有新手机编辑时保留编辑；旧回执不能覆盖后续编辑。QuietTV更新或ADB重连后必须重新核对设置服务。电视视频仅取得缩略图时显示静态帧，不伪装为播放原视频。

## 认证和身份

电视二维码为`quiettv-service-binding`、protocol=1、audience=`personal`，有效期不超过5分钟，包含一次性secret、明确HTTPS origin、SPKI SHA-256、会话/电视ID及实际包名/UID/版本/固件摘要/签名。手机先经现有ADB读取当前用户安装包、UID及归档签名，地址与二维码逐项匹配；二维码不是独立可信设备证明。

绑定使用手机独立AndroidKeystore P-256身份签署挑战，电视明确批准才返回32字节访问凭据。设置授权仅含`settings.read/settings.write/media.read/media.write`，不授予ADB或远程桥接权限。等待批准限60秒；二维码secret用后清零。凭据以Keystore AES-GCM封装，文件名摘要化、AAD绑定包名和具体凭据名称，不进入普通偏好、日志或任务详情。

每个HTTPS实例仅信任该二维码SPKI，仍验证证书有效期与主机SAN，不修改全局TLS信任；拒绝跳转。所有请求带随机`X-QuietTV-Request`及Base64 JSON `X-QuietTV-Context`（包名、UID、版本、固件、签名）。**对端必须先检查上下文与当前用户及安装状态，再执行任何动作**；仅在响应中回显身份不构成写前检查。

## `/quiettv-mobile/v1`候选路径

| 方法/路径 | 语义 |
| --- | --- |
| POST `/bindings`、`/bindings/status` | 一次性二维码授权；返回BOUND或有限PENDING票据；批准用途和scope必须与请求完全相同 |
| GET `/capabilities` | 支持字段、素材类型/字节上限、可引用素材ID |
| GET `/settings` | 保存值、revision、saved及完整身份 |
| POST `/settings` | requestId、baseRevision、明确patch；200需applied/saved及新revision和实际值；409且applied=false表示未应用冲突 |
| GET `/requests/{requestId}` | 原请求的不可变回执；查询不是重发，不把原回执当当前配置 |
| POST `/media/uploads` | 分配独立uploadId，手机先持久记录，再发送字节 |
| PUT `/media/uploads/{id}` | 有界完整字节、SHA-256读回 |
| POST `/media/uploads/{id}/commit` | 核验类型/大小/哈希后返回usable、assetId；之后才能引用 |
| GET `/media/uploads/{id}` | 中断后的原传输结果；UNKNOWN停止新传输，不自动续写 |
| GET `/media/{id}/thumbnail` | 有界图片及哈希、名称和媒体种类；每日壁纸允许daily标识 |
| DELETE `/bindings/{id}` | 对端明确撤销后，封存该项本机凭据 |

每次回执核对protocol、requestId、tvId、包名、UID、版本、固件、签名、bindingId。JSON请求64KiB、响应256KiB；素材最高512MiB且服从对端更小上限。字段、枚举、范围及素材身份在手机验证，对端必须再次验证。`content://` URI与私有路径不会作为电视素材ID发送。

提交前持久保存任务基线、字段名和加密请求计划；任务普通详情不保存问候语/素材内容。冲突保留手机草稿并停止自动发送；已确认素材提交后设置被拒绝记录为部分完成。发送后断连记待核对，只允许查询原请求结果。没有服务端去重/原回执保证时不能宣称恰好一次。

## 验证与限制

构建11手机6项通过：4项设置专项（真实本机HTTPS、SPKI错误/用户不符拒绝、P-256证明、修订冲突与原请求查询、完整PNG传输/提交、撤销、Keystore篡改/AAD隔离、实际QR图片解码）和2项原型深浅色/编辑页面回归。初次QR测试暴露FileProvider重名，改为三个独立提供器后复测通过。一次仪器运行误填不存在的UI测试类，未计为通过；最终使用实际`PrototypeParityTest`。

没有连接电视、运行电视配套接口、相机现场扫码、真实同步视觉刷新或远程网络测试。最低API26、Android17局域网权限、其他手机/ABI和后台限制仍需相应环境验收。手机源码完成不代表M5双端退出条件已满足。
