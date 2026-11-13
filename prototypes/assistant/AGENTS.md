# Mobile Prototype Agent Guide

## QuietTV 视觉与交互约定

- 2026-11-12儿童模式：沿用用户选定的三页设计，自定义出题必须出现在科目中；题目列表可勾选、编辑和逐题删除，编辑只含题干、四个文字单选项及唯一正确答案。内置六科与自定义题可选，知识点保持可选；插画预览使用真实SVG路径，电视使用矢量绘制。保留统一开关、循环日期、实际屏保缩略图和立即答题，手机原型的设备控制结果只作当前会话界面场景，不能视为原生或电视验收。

- 2026-11-09安装专项：安装后进入独立结果浮窗，可打开QuietTV、完成、检查更新及主动进入默认桌面设置，不自动续到配置。首页已安装主动作进入同一结果；保留原完整设置与成果区门槛。原型本地APK只承接文件名和场景，更新没有明确候选时不显示可执行安装确认；不把文件选择或场景进度当作真实包校验或电视安装。

- 2026-11-06广告E阶段：最终成果区在性能表下加入“本次观察”的开机/菜单两行，不加卡片或详情页。点击小浮窗主动选四种状态后保存，默认待确认；取消不保存。仅当前配置两项都人工确认未出现才显示双勾，相关变更后保留为上次观察且去掉双勾。原设置完成条件不变，原型只保存当前会话场景，不发送任何电视指令。

- 2026-11-06性能C、D阶段：最终成果区在应用数量下展示无卡片三列CPU/可用内存/桌面内存前后表，缺少基线不显示增量；改善与变差按实际方向表达。安装确认和应用处理前提供可选基线及跳过，场景显式确认，测量浮窗保留阶段、取消及折叠说明，不恢复“详情”或报告页。新对比保留旧记录，重新测量保持基线，数字只在前台交互采样完成后生成；原型场景值不得迁入原生。广告观察尚未实现。


- 2026-11-06成果区：沿用选定的无卡片首页设计，移除“详情”，蓝色移除/停用数量与小箭头分别进入“已处理”下的对应名单，数量由名单生成；恢复后同步更新，返回保留筛选与首页位置。完成状态收为小型对勾与单行标题，点击继续打开原验证浮窗。A、B阶段只显示应用数量，不展示尚未采集的CPU、内存或广告结果；原型数量也从本会话的实际交互计算，不能复制效果图12/6等值为原生默认数据。
- 成果区只在安装、配置及原使用验证全部完成后的最终结果中显示。初始、未连接、未安装、安装中、配置或验证未完成时均隐藏，已有处理历史也不提前展示；隐藏不清除统计和名单资料，已打开名单断连后仍可查看缓存。

- 2026-11-04配置浮窗修订：正常配置只保留目标、默认桌面开关、保留说明与固定底部保存/稍后操作，去掉更多配置及常驻AI/替代路线/刷新入口。原生按实际问题显示重新检查、可用设置办法或恢复方案；AI仅为问题处理的可选项，进行中的研究保留进度入口。未开放方式不向普通用户列出，安装及变更确认保持原流程。原型成功场景同步精简，异常能力以原生受控检查为依据。

- 最新连接方案：各页面按需入口统一打开连接浮窗，保留发起页面、分类、目录与草稿；成功后首页继续安装，其他页面收起浮窗并继续原任务。个性化、应用、文件、工具以及个性化子页显示轻量当前电视选择行，复用“你的电视”浮窗。此要求替代下方历史“其他页面不显示顶部设备状态行”的约定；不恢复大块重复连接介绍。个性化的ADB连接与设置访问授权分别表达，断连时应用/文件显示连接空态，不把场景列表当成在线现场。

- 首页“开启电视ADB”指引浮窗使用约92%可用屏幕高度，保留状态栏、系统安全区与内部滚动；只作用于指引步骤。品牌Tab全部呈现为圆角按钮，未选中使用主题次级底色和细边框，选中保持蓝底白字，深浅色同步；保持横向滑动、48px/dp触控区和原切换行为。

- “你的电视”改为多设备列表，可备注父母、朋友、亲戚等电视并逐台切换。列表项左滑露出红色删除，点击后使用统一确认，取消不变，确认仅移除手机档案，历史记录保留；不要把滑动识别成选择。保留添加电视入口、当前电视/已连接状态及备注按钮，空列表可添加。每台电视的安装、配置、应用/文件与远程场景状态独立；切换断开原会话并重新授权核对。原型只持久保存主题与设备档案，其他操作状态保留在当前浏览器会话；原生使用实际持久设备与独立授权，不植入亲友场景数据。
- 自动搜索采用用户选定的第一张雷达方案（`design/references/search-radar-selected.png`）：约80px可见直径的三圈细环、十字轴和四向短刻度，蓝色柔和扫描扇面约2秒一圈，中心复用电视图标；下方居中显示“正在搜索附近的电视”。仅在搜索且没有设备结果时显示，出现首个设备即换列表，搜索时隐藏重新搜索；IP切换、关闭或结束后卸载动画，减少动态效果时静态显示。深浅色均适用。网格和扇面使用生成的透明PNG素材，不重新绘制；此前去除常驻雷达装饰的要求继续适用于结果、授权和安装等其他步骤。

- 连接浮窗保留“连接电视”标题，正常设备结果态只显示Tab、设备列表和重新搜索；不常驻显示“已发现设备”或连接方式。搜索中的进度提示、授权等待、错误及中断/结果待核对继续按步骤显示。ADB帮助仅在无结果或失败时提供，正常结果态隐藏；首页原有状态与帮助入口保留。
- 首页连接浮窗在“自动搜索 / IP 连接”之间切换时保持同一高度（正常视口480px，受设备可用高度及键盘约束），搜索中与结果态也保持高度；配对展开后在浮窗内滚动，不撑高。重新搜索使用底部蓝色主按钮；IP、连接端口及展开后的配对输入使用可见浅灰/深灰底和细边框，保留键盘、焦点与滚动适配。此要求替代此前连接浮窗随内容收短的约定。
- 连接方式的“自动搜索 / IP 连接”按用户提供的外观分段控件参考呈现：圆角底槽、内缩选中块、半粗文字。深色底槽`#2C2C2E`、选中块`#1C1C1E`；浅色底槽`#E3E3E8`、选中块白色，未选文字使用`#63636B`。只作用于连接方式，不改其他分段控件、间距或切换逻辑。
- 首页发起的连接识别与安装流程留在首页，以同一个流程浮窗切换搜索、IP/配对、授权、安装计划/进度、配置和验证；ADB帮助在浮窗内展开。浮窗去掉大标题、装饰图和重复说明，详情/更多配置默认折叠，单项验证不再叠加第二个浮窗。键盘打开时缩小浮窗并滚动显示当前输入框；关闭连接流程清空配对码，收起安装进度不重置任务。
- 深色浮窗统一使用独立深灰底（`#1C1C1E`）与细边框（`#38383A`），与纯黑页面区分；浅色保持现有底色、遮罩及边界效果。只调整浮层表面，不改变尺寸、圆角、间距、层级或交互，AI小胶囊沿用既有同色背景与边框。

- 深色弹层沿用surface表面与细边框，浅色保持原样。弹层标题与描述间距8px，header不再附加底部padding，content顶部只给一次16px；不修改模板运行时。

- 统一间距以 `../../docs/SPACING_SPEC.zh-CN.md` 为准：4/8/12/16/24 五档；父容器只给一次组件外间距，通用组件只管内部关系。根页去掉无内容顶栏，有内容顶栏48px、正文顶部12px。保留48px触控区和模板真实安全区。该规范替代本文件历史间距值。

- 连接状态与连接方式独立显示，原型与原生使用同一文案、图标及深浅色语义：未连接灰色；搜索中、已发现设备、连接中、配对中、核对中蓝色；等待电视授权、连接中断、结果待核对橙色；已连接绿色；连接失败红色。方式单独写“方式  局域网”或“方式  远程”，不再使用“局域网已连接/远程已连接”作为连接状态。发现、入网和绑定不代表管理已连接，身份核对后才显示绿色；主动断开回到未连接，已发送写入结果未知保留待核对。安装完成标识属于任务结果，与连接状态分开。
- 文件页保持浏览电视目录，在“文件”标题下明确显示“当前电视目录”；目录说明到路径导航按同组标签与控件关系使用8px（原生8dp），由页面只给一次间距，保留路径按钮48px/dp触控高度。支持进入其他可读目录、多级文件夹、返回上一级和路径层级导航，不限定Download。根目录没有向上入口；无权限或未挂载不显示为空目录，读取失败保留原列表。其他目录只读浏览/文件信息，发送与已有文件操作仍沿用Download边界。“传输记录”收至标题右侧，点击进入独立页面，返回保留当前目录。保留手机系统文件选择器及“发到电视”流程，不改为手机目录首页。
- 「如何开启电视 ADB」按品牌 Tab 整理 GitHub 开源项目中的开启方法；每个品牌保留适用机型、具体路径、按键顺序与固件差异。按用户最新要求，页面不显示「参考来源」入口及来源说明，资料依据只保留在内部记录。通用连接、无线配对与手机授权按需展开，不能将 USB 调试或 5555 概括为所有品牌可直连。
- ADB 开启页的步骤、提示、「连接与授权」及主按钮之间统一采用紧凑的 16px 间距，步骤标题与说明为 8px，不用固定行高撑出大块空白。品牌 Tab 选中使用蓝底白字圆角填充，不使用沿底部弯折的描边；保持至少 48px 触控高度，Android 对应 16dp / 8dp / 48dp。

- 最新用户要求：首页以安装 QuietTV 为主，去掉搜索框以及重复的远程、恢复、记录列表。保留设备名称/连接状态、电视预览、“下一步”安装主动作与可选 AI 配置入口，参考 `design/references/install-home-request.png`；主动作根据连接、安装、配置和验证状态变化。深色夕景与浅色晴日分别显示。
- 首页深色配色必须与其他页面一致。首页安装、配置与验证使用当前页内的确认/配置/验收弹层，不切换页面；电视内屏显示安装阶段、百分比及后续状态。安装中限制切换设备或进入其他写入流程。隐藏页面和弹层的可见滚动条，保留滑动浏览。
- 默认进入局域网未连接首页：没有选中档案时顶部显示“尚未连接电视”；有选中档案时显示其备注并保持未连接状态。保留电视硬件预览，内屏显示等待连接，不展示当前Android版本或QuietTV安装结论。主动作是连接电视，次入口为ADB开启指引。从首页连接授权后返回首页继续安装；已连接时可通过电视名称菜单断开并回到未连接状态，保留安装和恢复资料。
- 局域网连接页默认“自动搜索”，与“IP 连接”并列；搜索展示设备列表，点击设备后仍需授权，移除一级“配对码”标签。手动地址中按电视实际需要展开无线调试配对。Tailscale 远程使用内置节点与扫码绑定，不复用局域网搜索或手输组网地址流程。原型搜索为索尼场景数据，不代表固件已广播服务。
- 安装场景使用前景手机与后景电视：手机竖直固定，不倾斜、不浮动，屏幕显示与当前阶段对应的滚动执行日志和进度；手机与电视间以双向数据流表示交换，完成或中断后停止动画并保留记录。保留当前页安装、配置和验证；支持减少动态效果偏好，装饰性终端不代替实际任务状态。
- 安装配置成功后隐藏前景手机、执行日志与数据流，仅保留居中的电视；内屏展示电视桌面画面，不覆盖任务进度或完成文案。点击电视进入已有截图大图页。原型使用 `sony-home.png` 既有电视历史截图，深浅色均保留同一画面；真实应用须读取当前目标电视的新截图，读取失败或断连不能把旧图当作当前画面。
- 其他页面的列表与按钮沿用 iPhone“设置”页风格，包括分组圆角列表、缩进细分隔线、彩色小图标、右侧箭头和开关。苹果官方样式参考为 `design/references/iphone-settings-apple.png`。按最新标注移除应用页搜索框及搜索筛选逻辑，保留“全部、用户应用、预装应用、已处理”分类和列表；分类空状态可返回全部应用。
- 底部顺序为“电视、个性化、应用、文件、工具”，“个性化”位于“应用”左侧。AI 不增加独立底部入口。既有模拟流程和深浅色切换继续保留；不得把样式调整扩展成真实设备接入。
- 个性化与电视当前字段保持一致：壁纸/屏保共享素材且独立选用，桌面显示包含经典/艺术画廊、首页信息、应用显隐、两屏分别的模糊度/亮度/淡入时间、快捷按钮与按键音。调整联动结构化预览；未连接时仅本机预览，已连接且QuietTV能力可用时才发送，回执与预览分开。壁纸候选与问候语编辑保留显式应用/保存，断连后不自动重发草稿。真实同步需配套电视设置协议，不直接改电视私有文件，不把预览当成实际电视画面。
- 首页“AI 帮我安装配置”文字与箭头整体居中，不显示“可选”；首页顶部只保留标志，不显示帮助、主题按钮或数据标签。
- 所有页面移除顶部“演示数据”标签；工具页不显示底部“交互原型／所有操作均为演示数据”说明。设备名称和连接状态仅保留在首页，其他页面不显示顶部设备状态行，也不预留该行高度。页面自身的设备详情、表单与必要操作提示保留。
- 所有页面统一移除顶部太阳/月亮与帮助按钮，保留必要的返回、标题和首页标志。深浅色统一通过“工具 → 界面外观”切换，主题偏好与设备档案按本文件多电视规则持久保存。
- 工具页提供独立 ADB 入口，区分首次电视端开启、连接检查、断开手机会话与有条件关闭网络 ADB。真实实现关闭能力默认未核实；当前索尼样例提供关闭请求交互，不作为真实固件适配结论。请求后断连显示待确认，现场确认单独记录。关闭后重新开启需要电视端或独立预授权通道，不以组网或安装配置中的“ADB 保持”冒充调试总开关。
- 远程访问按两端内置方案呈现：开启远程访问、扫码绑定电视、完成管理授权、检查远程连接。手机登录、电视入网、应用绑定与手机 ADB 授权分别确认；默认不展示安装独立客户端、系统 VPN 确认、手输组网地址、服务商、自建地址、拓扑选择或电源控件。暂停保留绑定与授权；解除绑定撤销本手机的应用层远程访问，保留电视入网、已有 ADB 授权、局域网连接与恢复记录。移动网络检查由用户明确确认条件，不能把入网或绑定直接当作 ADB 可用或电视亮屏。此流程仅为浏览器场景交互，不调用真实登录、相机、网络或设备。
- 最新用户澄清：需要接近真实产品的样例内容，允许合理编制数据，以其 Sony KD-65X9000H 为基线，无需本轮接入真机。界面、弹层、按钮、记录、文件名和浏览器标题不出现“演示／模拟／示例／原型”字样，移除调试场景选择器。
- 设备事实采用 BRAVIA VH1、Android 12/API 31、armeabi-v7a、4K 面板及 1080p 应用界面；应用名称与包名参考既有清单，容量、初始安装状态、文件和交互结果为设计场景数据。截图素材使用本项目内的 sony-home.png 历史截图。
- 不请求真实电视、ADB、模型或组网服务；内部文档明确原型状态与数据出处，不以样例界面或点击结果声称真机可用。恢复与验证分别记录。
- 保留模板运行时，只在应用文件与应用素材中实现界面；不得修改父级电视工程。
- 工具页最底部放“关于、版本更新、帮助反馈”三个独立页面入口，位于界面外观之后。助手计划通过 GitHub 分发，不依赖应用商店；助手自身更新与电视 QuietTV 更新分开。原型的版本、下载和安装进度为场景交互，不发真实发布请求、不启动系统安装器；反馈先预览、保存文本，不冒称已提交。
- 关于页只保留助手标志、名称、简介、版本、发布渠道与运行平台；移除页内重复的更新/帮助反馈分组及其反馈说明。更新与帮助反馈统一从工具页底部独立进入。
- 完成区采用无外框的纵向居中布局：独立实心绿色对勾、单一“设置已完成”标题、“QuietTV 已设为默认桌面”说明及紧凑的验证结果按钮，全部沿同一中轴对齐。验证按钮使用低强调底色与小箭头，不再叠加“QuietTV 已准备就绪”大标题、横向描边状态卡或安装配置 AI 主入口。配置默认选中“设为默认桌面”，保存后才应用；未设默认桌面或四项验证未全通过时，保留下一步而不显示全部完成。完成后的验证弹层明确显示“设置已完成”，不再提示有未完成项目。
- 安装与配置统一使用首页当前任务及弹层，设备和 AI 入口返回同一阶段，不再维护独立安装/配置/验证页面。AI 按连接、安装、配置和中断状态提供下一步；四项验证逐项记录，最后“完成”关闭，保留待验证结果。
- ADB 工具集中连接与通道管理，连接诊断按需展开，不另设重复的工具入口；未连接时不显示断开手机连接。设备信息默认显示基础字段，高级信息折叠；文件页只保留“发到电视”一个发送入口。工具页直接进入 AI 助手，模型配置为其内部入口，操作记录统一从工具页访问。

## Prototype Instructions

In ChatGPT Work Mode, run `sites-preview start "$PWD"`, open `http://terminal.local:4173/` in the cloud browser, and verify the rendered app and its primary interactions. Keep that preview open and tell the user to inspect it in the cloud browser; do not present the local URL as a user-facing chat link. In Codex Desktop, run the local server yourself, open the preview in the in-app browser, and provide the clickable local URL. Do not deploy to Sites unless the user explicitly asks to share, publish, or deploy. Do not give the user server-start instructions when you can run it.

Before planning or implementing any mobile-app change, read this `AGENTS.md` in full. It is the source of truth for the template's runtime and component guidance.

Before making substantial visual changes, use the Product Design plugin's `get-context` skill when the visual source is unclear or no longer matches the current goal. When the user gives durable prototype-specific design feedback, preferences, or decisions, record them in `AGENTS.md`.

When implementing from a selected generated mock, treat that image as the source of truth for layout, component anatomy, density, spacing, color, typography, visible content, and hierarchy.

## Editing Boundary

- Build app-specific UI in `src/Prototype.tsx` and `src/prototype.css`.
- Treat `src/App.tsx`, `src/main.tsx`, `src/styles.css`, `src/mobile/`, `public/assets/iphone/`, `public/assets/android/`, `public/assets/status/`, `vite.config.ts`, `worker/index.js`, and `scripts/prepare-sites-build.mjs` as protected runtime files. Do not edit, replace, remove, or recreate them unless the user explicitly asks to change the mobile runtime itself. For an explicit runtime change, update the affected lock hashes only after verifying the new runtime behavior.
- Run `npm run check:runtime` before preview or handoff. If it fails, restore the protected runtime instead of weakening or bypassing the check.
- `npm run build` preserves the mobile runtime and prepares the static Cloudflare Worker output required by Sites. Before a Sites handoff, confirm `dist/client/index.html`, `dist/server/index.js`, `dist/.openai/hosting.json`, and source `.openai/hosting.json` exist, then run `npm run test:sites`. Do not replace this project with a Vinext starter.

## Runtime Contract

- Preserve the mobile device runtime unless the user's task explicitly asks otherwise. Do not replace it with a standalone page. Visual fidelity applies to app-owned content inside the device screen, not to template-owned device chrome.
- Keep `App` composed around `PhoneFrame` -> `KeyboardProvider`, with `StatusBar`, app content, `HomeIndicator`, and `KeyboardDock` mounted inside the phone frame. `StatusBar` and the iOS home indicator are overlaid device chrome. When the Android keyboard is closed, the app viewport reserves the protected navigation-bar region instead of painting behind it. When the Android keyboard is open, preserve the current full-screen keyboard layout: its asset includes the IME navigation strip and the separate black navigation bar is hidden. iOS screens continue to paint behind the home-indicator area and own their safe-area content padding.
- Preserve the `iPhone` / `Pixel 10` device picker and both calibrated device presets. The Pixel screen is `427 x 952`; its `32 x 32` camera circle and `public/assets/android/navigation-bar.svg` bottom navigation bar are protected device chrome, not app content.
- Preserve the device picker's intentionally lightweight Codex styling in the top-right corner: its trigger wrapper is borderless and transparent, its trigger sizes to content, and its right-aligned menu uses the compact 3px inset plus the specified hairline and elevation shadow layers. Keep the prototype root and default app screen white.
- Preserve `StatusBar` as live device chrome, including its platform-specific typography, source status-icon assets, and spacing. Pixel 10 uses Roboto, Android indicators, and 32px top, left, and right padding. iPhone uses its iOS indicators, system typography, and calibrated spacing. Do not hardcode screenshot times like `9:41` into the status bar, replace its real-time clock, or move status bar content into app markup unless the user explicitly asks for a fixed/mock device time.
- `PhoneFrame` owns the calibrated device frame, screen portal, device picker, camera cutout, and custom cursor. Keep device assets in `public/assets/iphone/` and `public/assets/android/`; if an asset fails to load, repair the asset path or restore the asset instead of removing the frame, keyboard, or image render.
- Use `MobileScroll` directly for simple single-screen prototypes. Use `FlowStack` for conventional multi-screen flows whose routes can own their fixed header and footer; when using it, define each route as a `FlowScreen`: `{ id, header?, headerHeight?, footer?, footerHeight?, render }`, and use `flow.push(screen)`, `flow.pop()`, and `flow.replace(screen)` from `FlowStack` render callbacks or `useFlow()` instead of introducing another router.
- Use `Carousel` for a carousel, horizontal rail, swipeable cards, image or media strip, horizontally scrollable cards, chip rail, or other horizontal collection.
- For a layered app shell—such as a persistent composer, independently presented sheet, pushed/peek sidebar, or app-wide transition—compose directly in `Prototype.tsx` rather than forcing it through `FlowStack`. Keep app-owned fixed chrome as sibling layers outside `MobileScroll`.
- When using `FlowScreen`, put route-owned fixed headers or footers in `FlowScreen.header` or `FlowScreen.footer`. Set `headerHeight` to the visible app-toolbar height; `FlowStack` adds the device's top safe-area/status-bar inset automatically. Do not include `StatusBar` or its height in the header. Set `footerHeight` to the full app-footer height. `FlowScreen.footer` is an overlay, not reserved layout space; screens using it must add their own bottom content padding such as `padding-bottom: calc(var(--flow-footer-height) + var(--mobile-safe-area-height) + 24px)` so final content can scroll above the footer while still painting behind it.
- Render only scrollable content inside `MobileScroll`; it is for content that should move with scroll and rubber-band overscroll. Keep app-owned headers, nav bars, tabs, composers, and overlays outside it. This keeps scroll physics, safe areas, keyboard insets, scrollbars, and drag click suppression active without letting content paint under fixed chrome.
- Buttons, links, cards, and images inside `MobileScroll` should still allow drag scrolling when the pointer moves beyond tap slop. Use `data-scroll-drag="ignore"` only for rare controls that must own the drag gesture themselves.
- Do not add `var(--keyboard-height)` to ordinary screen/content padding inside `MobileScroll`; the scroll viewport already shrinks above the simulated keyboard. For custom fixed composers, search bars, or toast chrome, use `useKeyboardInsets().bottomInset`. It is relative to the app viewport: Android returns `0` while the closed-keyboard viewport already reserves navigation, then returns the keyboard height while open; iOS continues to clear the home indicator while closed and ride directly above the keyboard while open. Do not pin custom bottom chrome to `bottom: 0` or only `keyboardHeight`.
- Use `KeyboardInput`, `KeyboardTextarea`, or `MobileTextField` for every text-entry control. A raw `input` or `textarea` disconnects focus, keyboard animation, safe-area insets, and attached surfaces.
- Use `BottomSheet` for phone-scoped sheets. Its props are `open`, `onOpenChange`, `title`, optional `description`, optional `snap`, and `children`; it renders through the phone screen portal and dismisses the keyboard before opening.

## Horizontal Carousels

- Use `Carousel` for horizontally draggable cards, images, media, chips, or other horizontal collections. Do not recreate these with `overflow-x`, custom pointer handlers, or a generic div.
- `Carousel` can be nested directly inside `MobileScroll`. It owns horizontal gestures and automatically yields vertical gestures to the parent.
- Never put `data-scroll-drag="ignore"` on or around a `Carousel`; doing so prevents vertical parent scrolling when a gesture begins inside it.
- Do not add CSS scroll snapping to `Carousel`; its runtime owns momentum and release motion.
- Use `data-scroll-drag="ignore"` only when a control must prevent parent scrolling in every drag direction.

See `src/mobile/COMPONENTS.md` for the full component and gesture contract.

## Keyboard Rule

The simulated keyboard is a separate top-layer component. Before presenting anything that behaves like iOS navigation or modal UI, dismiss it first.

Call `keyboard.hide()` before:

- pushing, popping, or replacing FlowStack routes
- opening bottom sheets, action sheets, dialogs, menus, or navigation sheets
- starting transitions where the destination should not inherit text-input focus

`FlowStack` already hides the keyboard for `push`, `pop`, and `replace`. `BottomSheet` already hides it before opening. If you add new modal/sheet/navigation primitives, follow the same rule.

When a composer, search surface, or other keyboard-attached component closes, call `keyboard.hide()` in the same event before changing that component's open state. Position attached surfaces from `useKeyboardInsets()` rather than a separate timer or visibility flag so both dismiss together.

When any text-entry control loses focus, dismiss the simulated keyboard. If the control is custom or does not use the runtime's keyboard-aware fields, handle its blur event and call `keyboard.hide()` explicitly. Keep the keyboard open only when focus is moving directly to another text-entry control that should share the same keyboard session.

## Interaction Rules

- Do not trigger buttons or inputs after a pointer has become a drag. Preserve the drag suppression behavior in `MobileScroll`.
- Do not allow native browser image/file dragging inside the phone frame. Preserve the phone-level `dragstart` suppression and non-draggable image styles so scroll drags that begin on images still scroll the prototype.
- Use `KeyboardInput`, `KeyboardTextarea`, or `MobileTextField` for text entry so the simulated keyboard and safe-area insets stay connected.
- Fixed phone chrome should not animate with pushed screens. Screen content can animate; the status bar, camera cutout, and preview chrome should stay put.
- Keep the keyboard below the home indicator/safe area layer in z-index, and above ordinary app UI while visible.
- Keep the home indicator as the topmost safe-area layer in the z-index above everything else in the prototype.
