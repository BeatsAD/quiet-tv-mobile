# QuietTV 手机助手交互原型

依据本仓库的[完整功能设计](../../docs/FUNCTIONAL_DESIGN.zh-CN.md)制作。首页聚焦 QuietTV 安装，展示设备状态、电视预览、单个主动作和可选 AI 配置，不放搜索框或工具列表。其他页面保持 iPhone“设置”页的列表和按钮风格，支持深浅色。它是浏览器中的手机交互原型，不是 Android APK。

## 本地运行

在本目录执行：

```sh
npm ci --prefer-offline --no-audit --no-fund
npm run dev -- --host 127.0.0.1 --port 5188 --strictPort
```

打开 http://127.0.0.1:5188/ 。右上角保留 iPhone / Pixel 10 预览机型切换；选择 Pixel 10 可查看安卓机框、输入键盘和底部系统导航。

## 如何体验

- 默认进入“客厅电视已连接、QuietTV 未安装”的演示首页。顶部太阳/月亮按钮与“工具 → 界面外观”共用深浅色状态。仅主题偏好写入浏览器本地存储。
- 连接：顶部电视名称 → 添加或重新连接；也可从帮助进入。支持 IP/端口、配对端口、六位配对码、授权允许/拒绝及设备身份核对。
- 首页安装：开始安装 → 当前页确认计划 → 电视内屏显示分步进度 → 首页配置弹层 → 四项验收弹层 → 电视内屏显示完成状态。整个安装流程保持在首页；可模拟中途断连，核对结果后继续。
- 首页深色与其他页面使用同一配色。页面和弹层不显示滚动条，仍支持滑动浏览；工具页保留远程、恢复和记录等完整入口。
- 应用：分类、名称/包名搜索、详情；“影视推荐”可演示停用及恢复，也可模拟当前用户移除与系统保留包恢复；关键组件和未知系统包受保护。
- 用户应用：先导出 APK，再卸载“视频播放器”，然后从 APK 副本重新安装。界面明确说明 APK 不包含私有数据，重装不恢复已删除数据。
- 文件：发送预设示例文件、保存到手机、查看 APK 安装确认、单文件删除和传输记录；同名发送生成新名称，不覆盖原示例。
- 工具：遥控器、文字发送、示例截图、设备详情、分层连接诊断、操作记录与恢复中心。
- 原桌面：先保存一轮 QuietTV 配置，再到“工具 → 恢复中心 → 恢复原桌面”；确认恢复后，原桌面与兼容接管分别显示，实体 HOME 仍需独立记录。
- 远程访问：Tailscale / Headscale、电视直连 / 家庭网关、首次绑定步骤，以及管理可用、仅节点在线、授权过期、不支持唤醒场景。唤醒请求与模拟亮屏分别确认。
- AI：首页上下文入口、固定演示建议、模型配置界面、应用内小浮窗和统一任务记录。原型不收集真实密钥，也不调用模型或外部手机工具。

除主题外，设备状态与操作记录仅在当前页面会话中保留，刷新会重置。多页独立运行时，操作状态各自独立。

## 验证

```sh
npm run check:runtime
npm run build
git diff --check
```

构建产物在本目录的 `dist/`，不调用父级 Gradle 或电视脚本。页面在 Codex 应用内浏览器验证，具体范围与视觉对照见 [design-qa.md](design-qa.md)。模板附带的运行时和 Sites 测试保留原样，未以其代替应用交互验证；本任务没有公开部署。

## 实现与素材

- 应用界面与模拟状态：[src/Prototype.tsx](src/Prototype.tsx)。
- 深浅色、间距与布局：[src/prototype.css](src/prototype.css)。
- 当前风格参考：[苹果官方设置页](design/references/iphone-settings-apple.png)，来源为 [Apple iPhone 使用手册](https://support.apple.com/guide/iphone/find-settings-iph079e1fe9d/18.0/ios/18.0)。仅作本地视觉比较，不进入应用界面。此前的[深色](design/references/home-dark.png)、[浅色](design/references/home-light.png)效果图保留为历史。
- 首页保留可点击的电视预览，深色夕景与浅色晴日分别使用此前生成的透明 PNG；列表和按钮采用设置页样式。文件预览和示例截图仍使用原素材，没有用整张截图覆盖可交互界面。
- UI 使用模板自带的 [Radix Icons](https://www.radix-ui.com/icons)，Tailscale 标识来自 [Simple Icons 源文件](https://github.com/simple-icons/simple-icons/blob/develop/icons/tailscale.svg)。标识仅表示功能入口，不代表与第三方建立官方合作。
- `src/mobile/`、设备图片、键盘与系统状态栏属于保留的模板运行时。应用 CSS 仅阻止手机遮罩被聚焦操作滚动，保留内部 `MobileScroll` 的独立滚动与键盘行为。

所有电视、文件、安装、系统修改、AI、组网和唤醒结果均为演示。真实 ADB、VPN、手机系统浮窗权限、后台 Agent、服务部署与厂商真机验收尚未实现。
