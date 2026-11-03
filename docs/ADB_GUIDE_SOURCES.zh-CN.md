# 电视 ADB 品牌指引来源

整理日期：2026-11-03。用途：手机助手「如何开启电视 ADB」页面的文案与品牌 Tab。更新原型与 Android 源码，不代表这些型号已在本项目验收。

## 内容组织

- 12 个 Tab：通用、索尼、小米 / Redmi、TCL / 雷鸟、海信 / Vidda、创维 / 酷开、海尔 / 模卡、长虹 / CHiQ、康佳 / KKTV、乐视、OPPO、极米。默认「通用」，由用户手选品牌，不根据未连接状态猜测设备。
- 每个 Tab 展示适用范围、编号步骤和固件差异。「连接与授权」按需展开，保留去连接入口。按用户后续要求，原型和 Android 页面均已去掉「参考来源」入口，资料依据留在内部记录。
- 仅整理开启调试的方法，不扩展到卸载系统应用、替换桌面、Root、自动下载辅助工具或远程打开 ADB。
- 原型使用现有 Carousel 承接横向手势；Android 使用可横向滚动的品牌标签，至少 48dp 触控。深色外观开关与个性化图标保持原样。

## 核对来源

采用固定提交链接，避免后续仓库更新改变本次资料依据。以下内容均为重新整理的说明，不包含上游清理电视脚本或包规则。

| Tab | 依据 | 收录范围与边界 |
| --- | --- | --- |
| 通用 | [Aerial 分品牌指引](https://github.com/pengchujin/aerial-tv/blob/d8c8ef57a1ef4fe80f536156122d46358b99ef35/docs/devices/adb-by-brand.md) | 原生 Android TV / Google TV；仅适用于安卓系统。三星 Tizen、LG webOS、Roku 和海外 VIDAA Linux 不能使用这套 ADB 方法。 |
| 索尼 | [sansheng-tv-adb](https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/sony.json)、[Aerial 分品牌指引](https://github.com/pengchujin/aerial-tv/blob/d8c8ef57a1ef4fe80f536156122d46358b99ef35/docs/devices/adb-by-brand.md) | BRAVIA 安卓电视及 Google TV；部分升级至 Android 14 的 BRAVIA 仅提供无线配对。以实际开关为准，不能沿用旧系统的 5555 直连方式。 |
| 小米 / Redmi | [sansheng-tv-adb](https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/xiaomi.json)、[Aerial 分品牌指引](https://github.com/pengchujin/aerial-tv/blob/d8c8ef57a1ef4fe80f536156122d46358b99ef35/docs/devices/adb-by-brand.md) | 国行 MIUI TV、澎湃 OS 电视与小米盒子；海外 Android TV / Google TV 机型可查看「通用」Tab。允许安装未知来源应用与开启 ADB 是不同设置，本页只需处理调试。 |
| TCL / 雷鸟 | [sansheng-tv-adb](https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/tcl.json)、[Aerial 分品牌指引](https://github.com/pengchujin/aerial-tv/blob/d8c8ef57a1ef4fe80f536156122d46358b99ef35/docs/devices/adb-by-brand.md) | 国行 TCL、雷鸟及部分灵控系统；海外 Google TV 可按「通用」步骤。Q10M、Q10L、鹤 6 Ultra 等部分固件可能没有配对码入口，不能套用 5555；这类有线前置流程需另按具体型号核对。 |
| 海信 / Vidda | [sansheng-tv-adb](https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/hisense.json) | 国行安卓 VIDAA 的部分老款机型；此路径涉及工厂设置，仅供相符机型参考；菜单不同就停止。海外 Android TV / Google TV 使用「通用」步骤；海外 VIDAA Linux 不支持 Android ADB。 |
| 创维 / 酷开 | [sansheng-tv-adb](https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/skyworth.json) | 酷开 5.x、6.x、8.x 的部分安卓机型；不修改工程菜单中的其他项目。酷开 7.x 的独立证据较少，AIOS / Coolita 不能按品牌套用；找不到相同菜单时先核对型号与系统。 |
| 海尔 / 模卡 | [Aerial 分品牌指引](https://github.com/pengchujin/aerial-tv/blob/d8c8ef57a1ef4fe80f536156122d46358b99ef35/docs/devices/adb-by-brand.md)、[sansheng-tv-adb](https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/haier.json) | 部分非 YunOS 的安卓电视；只修改 ADB 开关，不选择工厂复位。不同机型可能使用遥控器信源键；阿里 YunOS 版本不套用本流程。 |
| 长虹 / CHiQ | [sansheng-tv-adb](https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/changhong.json) | 部分带 0816 工程入口的安卓机型；软键盘路径仅适用于具有相同菜单的 CHiQ 机型。不要改动工程菜单中的面板、校准或复位项目。 |
| 康佳 / KKTV | [sansheng-tv-adb](https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/konka.json) | 部分易柚 YIUI 安卓电视；菜单位置依机型而异。易 AI 等系统没有可靠的统一入口；无数字键且无法输入时，不反复试码，也不额外开启 root 调试。 |
| 乐视 | [sansheng-tv-adb](https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/letv.json) | 仅 Q85 / CV560 同代板卡的已记录路径；这条记录不代表老款 EUI 或其他乐视电视均可用。型号、板卡或菜单不符时停止，先查找对应固件资料。 |
| OPPO | [Aerial 分品牌指引](https://github.com/pengchujin/aerial-tv/blob/d8c8ef57a1ef4fe80f536156122d46358b99ef35/docs/devices/adb-by-brand.md) | ColorOS TV 的部分机型，含 S1；IP 地址可在「设置 → 网络 → 已连接的网络」底部查看。仅有 USB 调试开关并不保证网络端口已经开放。 |
| 极米 | [Aerial 分品牌指引](https://github.com/pengchujin/aerial-tv/blob/d8c8ef57a1ef4fe80f536156122d46358b99ef35/docs/devices/adb-by-brand.md)、[z7x-adb 开源工具](https://github.com/code-ant/z7x-adb) | 仅 H3、Z7X 有所引来源的用户记录；系统设置中连按版本号可能无效。第三方工具需自行核对源码与安装来源，本助手不自动下载或安装。 |

## 冲突与不确定性

- Aerial 对老乐视、老康佳的概括与另一资料库中特定机型的记录有差别。因此分别限定为 Q85 / CV560 板卡与部分 YIUI，不能概括为品牌全系支持或全系不支持。
- 海信按国行安卓 VIDAA 与海外 Linux VIDAA 分开。To Fac 路径会修改工厂设置，页面说明记录原值、仅在现场匹配时继续；不将标准 Android TV 路径套到全部海信。
- 海尔资料存在「机身信源键」与「遥控器信源键」差异，主步骤采用 Aerial，补充说明指出型号差异；未混用其他组合键。
- 部分创维资料将「应用调试 / 快速演示模式」与安装 U 盘 APK 混在一起，本次不把它当作已开启网络 ADB 的证据。
- 极米仅收录 Aerial 的 H3 / Z7X 用户记录，附开源工具仓库，不推广到其他型号，不自动下载安装。
- 网络 ADB 常见 5555，实际以固件为准；仅有 USB 调试不代表网络监听可用。无线调试按配对页和主页面分别读取两个端口。未将来源中的 adb tcpip 5555 转成默认操作。
- 以上 GitHub 资料含社区反馈；本次只核对文档，没有连接电视、修改电视设置或验证这些按键序列。

## 页面内容维护

Android 文案：`android/app/src/main/java/home/quiet/mobile/ui/AdbGuideScreen.kt`。

原型文案：`prototypes/assistant/src/Prototype.tsx` 中 `adbBrandGuides` 与 `adbConnectionSteps`。本次两端内容一致；后续修改应同时核对。原型关闭与现场确认流程保留原行为。

## 本次验证

- 原型 `npm run check:runtime` 和 `npm run build` 通过；28 个受保护运行时文件保持完整。既有主 JS 体积提示保留。
- Android `:app:compileDebugKotlin` 通过；这只证明源码编译，不是 APK 打包、手机安装或电视验收。
- 浏览器逐一点击 12 个 Tab，确认单一选中状态及对应内容；End / Home 键正确切到末项 / 首项。
- 展开「连接与授权」「参考来源」，确认配对说明、来源链接以及「已在电视开启，去连接」返回现有连接页。
- 查看 iPhone 深浅色与 Pixel 10 浅色 / 深色页面；Pixel 内容宽度与滚动宽度均为 395px，无正文横向溢出，12 个标签最小高度均为 48px。
- 真实横向拖动使 Carousel 的 scrollLeft 从 0 变为约 334px，未误选标签；在标签上纵向拖动使父级 mobile-scroll 的 scrollTop 变为约 62px。
- 一次性本机核对两端文案字符串，12 个品牌及通用连接内容一致。Git 工作区及暂存空白检查通过。
- 截图位于忽略目录 `output/adb-brand-guide/pixel-light.png` 与 `pixel-dark.png`；未连接电视、安装手机包或公开发布。

交互记录同时见[原型检查记录](../prototypes/assistant/design-qa.md)；已安装手机包基线见[实施状态](IMPLEMENTATION_STATUS.zh-CN.md)。本次不改变已安装手机包的版本或验收结论。
