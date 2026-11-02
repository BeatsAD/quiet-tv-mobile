# QuietTV 手机助手原型验收

日期：2026-11-02。范围：浏览器交互原型，不包含 APK、ADB、VPN、模型服务或电视真机验收。

## 比较目标与证据

- Source visual truth：`design/references/home-dark.png`、`design/references/home-light.png`，均为 852 × 1846 px。
- 实现：`http://127.0.0.1:5188/`，Codex 应用内浏览器。
- 同状态首页：客厅电视、已连接、QuietTV 未安装、远程未设置；分别检查深色和浅色。
- 1:1 检查时浏览器 viewport 为 1400 × 1200 CSS px，deviceScaleFactor 为 1；已读取并确认 iPhone screen 为 393 × 852 CSS px，截图为 393 × 852 px。原图按宽度等比归一化到 393 × 852，不拉伸界面。
- 模板系统状态栏、相机开口、底部系统区域按约定保留，因此它们造成的安全区差异不算应用偏差。截图限定 `data-testid="device-screen"`，未将整个桌面机框作为内容比例依据。
- 最终实现截图：`evidence/home-dark-final.jpg`、`evidence/home-light-final.jpg`。
- 同一比较输入中的完整对照：`evidence/comparison-dark-final.png`、`evidence/comparison-light-final.png`。
- 同一比较输入中的局部对照：`evidence/focused-dark.png`、`evidence/focused-light.png`，检查标题、主按钮、AI 入口、远程入口与底栏。
- 安卓补充：Pixel 10 的 screen 为 427 × 952 CSS px；搜索输入时键盘可见，手机遮罩 scrollTop 为 0，无横向溢出。证据 `evidence/android-search-keyboard.jpg`。
- 其他流程证据：`evidence/verification-mixed-results.jpg`、`evidence/app-disabled.jpg`、`evidence/user-app-removed.jpg`、`evidence/remote-node-only.jpg`、`evidence/remote-awake.jpg`、`evidence/desktop-restored-light.jpg`。

截图及过程资料保留于本地忽略目录 `evidence/`，不作为应用运行输入。

## Findings

无待修复的 P0/P1/P2 项。两种主题均保持设备、电视图、单个主动作、上下文 AI、远程入口和四个底部导航的层级。

### 逐项视觉检查

| 表面 | 检查结果 |
| --- | --- |
| Fonts and typography | 中文使用系统 PingFang SC/Noto Sans SC 回退，标题 26–31 px、正文 14–16 px，标题与按钮无非预期折行；辅助元信息较小。字重和主要层级符合参考，未引入额外装饰字体。 |
| Spacing and layout rhythm | 默认 20 px 页边距，主按钮约 49 px 高。首页远程入口完整显示在固定底栏之上；长页在 MobileScroll 内滚动，不带动状态栏或手机遮罩。 |
| Colors and tokens | 深色使用 #0d1829 底色、#45a9f9 强调，浅色使用 #ffffff 底色、#0071e3 强调；前景、提示、分隔线、选中与禁用均随主题切换。截图编码下蓝色观感与源图有差异，不宣称像素级颜色校准。 |
| Image quality and asset fidelity | 深色夕景、浅色晴日均为独立透明 PNG，保留完整电视与支脚，等比放置，无占位图、CSS 电视或整页截图覆盖。图片主题和光照分别匹配；海岸细节为重新生成，并非像素复制。 |
| Copy and content | 深色安装任务与浅色居中标题分别保留；未连接、已安装待配置、已配置、待验证、恢复结果分别有对应文案，所有设备能力为演示状态。 |
| Icons and interaction | 使用现有 Radix 图标库及 Simple Icons Tailscale 标识；部分工具/文件图标形状与视觉稿不同，功能含义明确。主题按钮有可访问名称，四个标签均可操作。 |

### 比较历史与修复

1. **初轮 blocked / P2：远程入口贴近底栏。** 初始深色对照 `evidence/comparison-dark-initial.png` 中远程副标题接近遮挡。缩小电视区和相邻间距，保留主要内容；最终 DOM 读回远程行底部不超过底栏顶部，最终完整/局部对照均可见该行。
2. **第二轮 blocked / P1：聚焦后手机遮罩被程序滚动。** 长页自动聚焦时，原遮罩 `overflow:hidden` 接受了滚动，观测到 screen.scrollTop=267.5，导致固定头部移出、关闭的键盘进入画面。仅在应用 CSS 为含 QuietTV 的遮罩使用 `overflow:clip`，保留内部 MobileScroll；未编辑任何受保护运行时文件。修复后重复连接表单、长页确认、安卓搜索与键盘开关，screen.scrollTop=0。
3. **第三轮 blocked / P2：浅色仍复用夕景。** 根据浅色参考补充 `tv-coast-light.png`，与深色夕景分开选择。新一轮浅色完整和局部比较显示晴日海岸，保持白底与居中标题。
4. **最终 passed。** 在相同默认设备状态、相同 393 × 852 视口重新捕获深浅色。固定控件无覆盖，图片、字体和文案检查完成，未继续修改布局后沿用旧截图。

## 交互验证

在应用内浏览器实际点击并核对：

- 深浅色切换，主题按钮与工具页外观选项共用状态。
- 错误 IP 提示、IP/配对模式、独立端口与配对码、模拟授权、设备身份页。
- 安装计划、顺序进度、安装读回后的配置、独立场景验证、通过/未通过混合结果。
- 预装停用与原状态恢复；用户应用 APK 导出、卸载与重装说明。
- 示例文件发送与传输记录；文件传输与安装区分。
- 原桌面恢复确认、结果中“系统桌面”“兼容接管已暂停”“实体 HOME 待确认”分别呈现。
- Tailscale 首次绑定、节点在线但 ADB 不可用、授权过期、不支持唤醒时管理仍可用、请求与亮屏结果分开。
- 安卓搜索、键盘、受保护应用只读；AI 上下文解释、模型演示配置、应用内小浮窗。

浏览器 error/warn 日志查询为空。`npm run check:runtime` 通过，28 个受保护文件完整；`npm run build` 通过 TypeScript 与 Vite 构建。构建仅提示主 JS 超过 500 kB，未因此扩展为依赖升级或运行时重构。

未执行模板完整运行时测试或 Sites 部署测试；未穷举所有中断时点、Headscale/网关的每种界面组合或真实网络。未进行手机安装、电视操作、系统权限或厂商兼容验证。

## Open Questions

没有阻止本次原型交付的待定问题。真实应用的 ADB、VPN、后台与模型接入仍属于后续开发。

## Implementation Checklist

- [x] 两套选定视觉可切换。
- [x] 核心管理与恢复流程可点击。
- [x] 关键模拟状态明确，不冒充设备结果。
- [x] 同视口完整与局部对照完成。
- [x] 安卓键盘和长页滚动复核。
- [x] 构建、运行时完整性与差异检查。

## Follow-up Polish

- P3：正式设计交付时可进一步校准元信息字号、图标轮廓与光学间距；截图的蓝色色彩观感未作跨显示器校准。
- P3：深色主按钮沿用视觉稿的浅蓝配白字，正式应用可在视觉定稿时一并提高对比度。
- P3：正式实现阶段再按路由拆包；当前原型保留完整移动运行时。

final result: passed
