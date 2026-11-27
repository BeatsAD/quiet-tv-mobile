import { MirrorPreview, type PreviewClip } from "./MirrorPreview";
import { useCallback, useEffect, useLayoutEffect, useRef, useState, type ComponentProps, type ReactNode } from "react";
import {
  ActivityLogIcon, ArchiveIcon, ArrowDownIcon, ArrowLeftIcon, ArrowRightIcon,
  ArrowUpIcon, BackpackIcon, BellIcon, BoxIcon, CheckCircledIcon, CheckIcon,
  CameraIcon, ChevronLeftIcon, ChevronRightIcon, Cross2Icon, DesktopIcon, DownloadIcon,
  ExclamationTriangleIcon, FileIcon, FileTextIcon, GearIcon, GridIcon,
  HamburgerMenuIcon, HomeIcon, ImageIcon, InfoCircledIcon, Link2Icon,
  LockClosedIcon, MagicWandIcon, MixerHorizontalIcon,
  PlayIcon, PlusIcon, ReloadIcon, ResetIcon,
  RocketIcon, Share1Icon, StarIcon, StopIcon, SunIcon, TrashIcon,
  UploadIcon, VideoIcon,
} from "@radix-ui/react-icons";
import { ConfirmationDialog, type Confirmation as Confirm } from "./ConfirmationDialog";
import { BottomSheet, Carousel, KeyboardInput, KeyboardTextarea, MobileScroll, useKeyboard, useKeyboardInsets } from "./mobile";

function FieldInput(props: ComponentProps<typeof KeyboardInput>) {
  const input = <KeyboardInput {...props} className={`qt-text-input ${props.className ?? ""}`} />;
  return props.disabled ? <span className="qt-input-with-lock">{input}<LockClosedIcon aria-hidden="true" /></span> : input;
}

function FieldTextarea(props: ComponentProps<typeof KeyboardTextarea>) {
  const input = <KeyboardTextarea {...props} className={`qt-text-input ${props.className ?? ""}`} />;
  return props.disabled ? <span className="qt-input-with-lock">{input}<LockClosedIcon aria-hidden="true" /></span> : input;
}

function validPort(port: string) {
  return /^\d+$/.test(port) && Number(port) >= 1 && Number(port) <= 65535;
}

type AdbBrandGuide = { id: string; brand: string; scope: string; steps: [string, string][]; note: string; sources: { name: string; url: string }[] };
// Curated GitHub documentation, reviewed 2026-11-03. See docs/ADB_GUIDE_SOURCES.zh-CN.md.
const adbBrandGuides: AdbBrandGuide[] = [
  { id: "generic", brand: "通用", scope: "原生 Android TV / Google TV",
    steps: [
      ["进入关于页面", "打开「设置 → 系统 → 关于」；部分电视为「设置 → 设备偏好设置 → 关于」。"],
      ["解锁开发者选项", "选中「内部版本号 / Android TV OS build」，连续按确认键 7 次，直到提示已成为开发者。不要点击「Android 版本」。"],
      ["开启调试", "返回上一级，进入「开发者选项」，开启电视提供的「ADB 调试」「网络调试」或「USB 调试」。仅有无线调试时，按下方配对说明操作。"],
    ], note: "仅适用于安卓系统。三星 Tizen、LG webOS、Roku 和海外 VIDAA Linux 不能使用这套 ADB 方法。",
    sources: [{"name":"Aerial 分品牌指引","url":"https://github.com/pengchujin/aerial-tv/blob/d8c8ef57a1ef4fe80f536156122d46358b99ef35/docs/devices/adb-by-brand.md"}] },
  { id: "sony", brand: "索尼", scope: "BRAVIA 安卓电视及 Google TV",
    steps: [
      ["找到内部版本号", "打开「设置 → 系统 → 关于」；较早系统为「设备偏好设置 → 关于」。选中「内部版本号 / Android TV OS build」。"],
      ["开启开发者选项", "连续按确认键 7 次，出现开发者提示后，返回「系统」或「设备偏好设置」。"],
      ["选择调试方式", "进入「开发者选项」，开启「ADB 调试」或「网络调试」；有些固件显示「USB 调试」。若只有「无线调试」，打开后使用配对码连接。"],
    ], note: "部分升级至 Android 14 的 BRAVIA 仅提供无线配对。以实际开关为准，不能沿用旧系统的 5555 直连方式。",
    sources: [{"name":"sansheng-tv-adb","url":"https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/sony.json"},{"name":"Aerial 分品牌指引","url":"https://github.com/pengchujin/aerial-tv/blob/d8c8ef57a1ef4fe80f536156122d46358b99ef35/docs/devices/adb-by-brand.md"}] },
  { id: "xiaomi", brand: "小米 / Redmi", scope: "国行 MIUI TV、澎湃 OS 电视与小米盒子",
    steps: [
      ["解锁开发者模式", "打开「设置 → 关于 / 关于电视」，选中「产品型号」或「版本号」，连续按确认键，直到出现开发者模式提示。"],
      ["允许 ADB 调试", "返回「设置 → 账号与安全」，将「ADB 调试」设为允许。"],
      ["找不到开关时", "先确认已解锁开发者模式，再查看「设置 → 更多设置 → 开发者选项」中的「USB 调试」和「网络调试 / ADB 调试」。"],
    ], note: "海外 Android TV / Google TV 机型可查看「通用」Tab。允许安装未知来源应用与开启 ADB 是不同设置，本页只需处理调试。",
    sources: [{"name":"sansheng-tv-adb","url":"https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/xiaomi.json"},{"name":"Aerial 分品牌指引","url":"https://github.com/pengchujin/aerial-tv/blob/d8c8ef57a1ef4fe80f536156122d46358b99ef35/docs/devices/adb-by-brand.md"}] },
  { id: "tcl", brand: "TCL / 雷鸟", scope: "国行 TCL、雷鸟及部分灵控系统",
    steps: [
      ["进入本机信息", "打开「设置 → 系统 → 关于本机 → 本机信息」；部分固件为「设置 → 关于 → 本机信息」。"],
      ["显示隐藏入口", "停留在本机信息页面，快速依次按遥控器「上、下、左、右」，查看页面底部出现的「更多」或调试选项。"],
      ["打开 ADB", "在「更多」或新增选项中打开「ADB」。部分灵控固件需先开启「商场模式」才能看到开关；先记录原状态，用后恢复并核对。"],
    ], note: "海外 Google TV 可按「通用」步骤。Q10M、Q10L、鹤 6 Ultra 等部分固件可能没有配对码入口，不能套用 5555；这类有线前置流程需另按具体型号核对。",
    sources: [{"name":"sansheng-tv-adb","url":"https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/tcl.json"},{"name":"Aerial 分品牌指引","url":"https://github.com/pengchujin/aerial-tv/blob/d8c8ef57a1ef4fe80f536156122d46358b99ef35/docs/devices/adb-by-brand.md"}] },
  { id: "hisense", brand: "海信 / Vidda", scope: "国行安卓 VIDAA 的部分老款机型",
    steps: [
      ["打开声音平衡", "进入「设置 → 声音 → 声音平衡」。若该项因杜比音效而置灰，先记录音效原状态，再临时关闭对应音效。"],
      ["进入工厂菜单", "带数字键的遥控器：焦点停在「声音平衡」，输入 1969。无数字键的部分机型：交替按「确认」与「菜单」数轮，再按菜单键。"],
      ["显示安卓设置", "仅在菜单与机型匹配时，记录「选项 → To Fac」原值，再由 U 改为 M。按该机型要求重启后，到「关于 → 本机信息」连按菜单键 3～5 次，进入安卓设置。"],
      ["开启 USB 调试", "在安卓设置的「关于」中连按「版本号」7 次，返回「开发者选项」开启「USB 调试」。调试完成后核对先前记录的设置。"],
    ], note: "此路径涉及工厂设置，仅供相符机型参考；菜单不同就停止。海外 Android TV / Google TV 使用「通用」步骤；海外 VIDAA Linux 不支持 Android ADB。",
    sources: [{"name":"sansheng-tv-adb","url":"https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/hisense.json"}] },
  { id: "skyworth", brand: "创维 / 酷开", scope: "酷开 5.x、6.x、8.x 的部分安卓机型",
    steps: [
      ["停在本机信息页", "进入「设置 → 关于本机 / 版本信息 → 本机信息」，保持在这一页。"],
      ["进入工程菜单", "依次按遥控器「上、上、下、下、左、右、左、右」。注意后半段是「左右左右」。"],
      ["打开 ADB 开关", "在「通用设置」「常用开关」或「高级设置」中查找「ADB / Adbd Enable」，开启后用返回键退出。"],
    ], note: "不修改工程菜单中的其他项目。酷开 7.x 的独立证据较少，AIOS / Coolita 不能按品牌套用；找不到相同菜单时先核对型号与系统。",
    sources: [{"name":"sansheng-tv-adb","url":"https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/skyworth.json"}] },
  { id: "haier", brand: "海尔 / 模卡", scope: "部分非 YunOS 的安卓电视",
    steps: [
      ["打开信号源菜单", "按电视机身上的「信号源」键，停留在信号源选择界面。"],
      ["进入隐藏菜单", "用遥控器依次按「左、左、上、右」。出现工厂菜单后继续。"],
      ["只开启 ADB", "找到「ADB 调试开关」并开启；部分机型位于第二页「Other Option → adb debug」。随后按返回键退出。"],
    ], note: "只修改 ADB 开关，不选择工厂复位。不同机型可能使用遥控器信源键；阿里 YunOS 版本不套用本流程。",
    sources: [{"name":"Aerial 分品牌指引","url":"https://github.com/pengchujin/aerial-tv/blob/d8c8ef57a1ef4fe80f536156122d46358b99ef35/docs/devices/adb-by-brand.md"},{"name":"sansheng-tv-adb","url":"https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/haier.json"}] },
  { id: "changhong", brand: "长虹 / CHiQ", scope: "部分带 0816 工程入口的安卓机型",
    steps: [
      ["带数字键的遥控器", "切到一个信号源，按「菜单」，在菜单仍显示时输入 0816，查看是否出现工厂菜单。"],
      ["无数字键的部分机型", "若菜单里有「情景模式 → 标准模式」，把焦点停在标准模式上，依次按「上、右、右」，在出现的软键盘中输入 0816。此步骤与上一步二选一。"],
      ["打开调试", "只查找并开启「ADB / USB 调试」，随后退出工厂菜单。若机型已有正常的开发者选项，优先使用「通用」步骤。"],
    ], note: "软键盘路径仅适用于具有相同菜单的 CHiQ 机型。不要改动工程菜单中的面板、校准或复位项目。",
    sources: [{"name":"sansheng-tv-adb","url":"https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/changhong.json"}] },
  { id: "konka", brand: "康佳 / KKTV", scope: "部分易柚 YIUI 安卓电视",
    steps: [
      ["进入模拟电视信源", "将信号源切到「模拟电视 / TV」，按遥控器菜单键。"],
      ["打开工厂菜单", "在普通菜单显示时，用遥控器数字键输入 2008。"],
      ["查找调试开关", "早期易柚在工厂菜单中查找「ADB」；部分 YIUI 7 / 8 机型进入「远程调试」，开启「ADB 调试」和「ADBD 调试」。"],
    ], note: "菜单位置依机型而异。易 AI 等系统没有可靠的统一入口；无数字键且无法输入时，不反复试码，也不额外开启 root 调试。",
    sources: [{"name":"sansheng-tv-adb","url":"https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/konka.json"}] },
  { id: "letv", brand: "乐视", scope: "仅 Q85 / CV560 同代板卡的已记录路径",
    steps: [
      ["保留信号源浮层", "按「信号源」键，停在浮动选择菜单，不切入全屏信号源。"],
      ["输入工程入口", "在浮层仍显示时，用数字键依次输入 2580，进入工厂菜单。"],
      ["开启 ADB", "进入「其他选项」或「常用选项」，将「ADB / ADB 调试」设为开启，然后退出。来源记录的该板卡还需关机断电后重新开机生效。"],
    ], note: "这条记录不代表老款 EUI 或其他乐视电视均可用。型号、板卡或菜单不符时停止，先查找对应固件资料。",
    sources: [{"name":"sansheng-tv-adb","url":"https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/letv.json"}] },
  { id: "oppo", brand: "OPPO", scope: "ColorOS TV 的部分机型，含 S1",
    steps: [
      ["选中设备型号", "打开「设置 → 系统 → 关于本机 → 设备型号」。"],
      ["解锁开发者选项", "依次按遥控器「上、上、右、右」，再按确认，观察页面的剩余步骤提示。"],
      ["开启调试", "返回「设置 → 系统 → 开发者选项」，打开「USB 调试」或该机显示的「ADB 调试」。"],
    ], note: "IP 地址可在「设置 → 网络 → 已连接的网络」底部查看。仅有 USB 调试开关并不保证网络端口已经开放。",
    sources: [{"name":"Aerial 分品牌指引","url":"https://github.com/pengchujin/aerial-tv/blob/d8c8ef57a1ef4fe80f536156122d46358b99ef35/docs/devices/adb-by-brand.md"}] },
  { id: "xgimi", brand: "极米", scope: "仅 H3、Z7X 有所引来源的用户记录",
    steps: [
      ["核对具体型号", "先确认是 H3 或 Z7X；不能用这两款的记录推断其他极米或当贝投影的开启方法。"],
      ["查看对应工具说明", "Aerial 的机型记录使用开源工具 z7x-adb。H3 通过极米手机 App 传入并安装，Z7X 通过 U 盘安装；由用户在投影端打开工具。"],
      ["再核对连接", "工具运行后回到手机尝试连接。若没有可用调试端口，保留失败状态，继续查找该型号资料。"],
    ], note: "系统设置中连按版本号可能无效。第三方工具需自行核对源码与安装来源，本助手不自动下载或安装。",
    sources: [{"name":"Aerial 分品牌指引","url":"https://github.com/pengchujin/aerial-tv/blob/d8c8ef57a1ef4fe80f536156122d46358b99ef35/docs/devices/adb-by-brand.md"},{"name":"z7x-adb 开源工具","url":"https://github.com/code-ant/z7x-adb"}] },
];
const adbConnectionSteps: [string, string][] = [
  [
    "找到电视 IP",
    "手机和电视接入同一可互通网络。在「设置 → 网络 → 已连接网络」查找电视的 IPv4 地址。"
  ],
  [
    "按实际调试方式连接",
    "网络 ADB 常见端口为 5555，以电视实际设置为准。若仅有 USB 调试且无法通过 IP 连接，可能需要机型专用的有线前置步骤。"
  ],
  [
    "需要配对码时",
    "打开「无线调试 → 使用配对码配对设备」，填写配对地址、配对端口和六位码。成功后再用无线调试主页面的连接端口；两个端口分别读取。"
  ],
  [
    "确认本手机授权",
    "回到手机连接；电视若出现调试授权提示，核对后允许本手机。已有电脑授权不能代替本手机授权。"
  ]
];

type Theme = "dark" | "light";
type ConnectionStatus = "disconnected" | "searching" | "discovered" | "connecting" | "pairing" | "verifying" | "authorization" | "connected" | "failed" | "interrupted" | "pending";
const connectionStates: Record<ConnectionStatus, { label: string; tone: string; icon: typeof Link2Icon; hint: string }> = {
  disconnected: { label: "未连接", tone: "neutral", icon: Link2Icon, hint: "连接后即可安装与管理 QuietTV" },
  searching: { label: "搜索中", tone: "progress", icon: ReloadIcon, hint: "正在查找局域网 ADB 服务" },
  discovered: { label: "已发现设备", tone: "progress", icon: ReloadIcon, hint: "选择设备后仍需授权并核对身份" },
  connecting: { label: "连接中", tone: "progress", icon: ReloadIcon, hint: "正在建立管理连接" },
  pairing: { label: "配对中", tone: "progress", icon: ReloadIcon, hint: "配对后仍需连接并核对身份" },
  verifying: { label: "核对中", tone: "progress", icon: ReloadIcon, hint: "正在核对设备与安卓用户" },
  authorization: { label: "等待电视授权", tone: "warning", icon: ExclamationTriangleIcon, hint: "请在电视上允许此手机的调试授权" },
  connected: { label: "已连接", tone: "success", icon: CheckCircledIcon, hint: "设备身份与当前安卓用户已核对" },
  failed: { label: "连接失败", tone: "failure", icon: ExclamationTriangleIcon, hint: "请核对地址和电视授权后重新连接" },
  interrupted: { label: "连接中断", tone: "warning", icon: ExclamationTriangleIcon, hint: "请重新连接并核对电视" },
  pending: { label: "结果待核对", tone: "warning", icon: ExclamationTriangleIcon, hint: "先重新连接并核对上次操作结果" },
};
const connectionInProgress = (status: ConnectionStatus) => ["connecting", "pairing", "verifying", "authorization"].includes(status);
function SearchRadar() {
  return <div className="qt-scan-state" role="status" aria-live="polite">
    <div className="qt-scan-face" aria-hidden="true">
      <span className="qt-scan-grid" />
      <span className="qt-scan-sweep" />
      <DesktopIcon className="qt-scan-center" />
    </div>
    <p>正在搜索附近的电视</p>
  </div>;
}
function ConnectionSummary({ status, method, children, showMethod = true }: { status: ConnectionStatus; method: "lan" | "remote"; children?: ReactNode; showMethod?: boolean }) {
  const value = connectionStates[status]; const Icon = value.icon;
  return <div className="qt-connection-summary" role="status" aria-live="polite" data-connection-status={status}>
    <span className="qt-connection-state" data-tone={value.tone} aria-label="连接状态"><Icon aria-hidden="true" />{value.label}</span>
    {showMethod && <span className="qt-connection-method" aria-label="连接方式">方式  {method === "lan" ? "局域网" : "远程"}</span>}{children}
  </div>;
}
type Tab = "home" | "personal" | "apps" | "tools";
type DesktopDetail = "personal-dock" | "personal-second" | "personal-quick" | "personal-icons" | "personal-moviewall" | "personal-library";
const desktopTitles: Record<DesktopDetail,string> = {"personal-dock":"菜单栏","personal-second":"第二屏","personal-quick":"快捷控制","personal-icons":"图标与反馈","personal-moviewall":"影视墙设置","personal-library":"图标库"};
type Page = DesktopDetail | Tab | "files" | "tv-memos" | "tv-weather" | "tv-inputs" | "tv-backup" | "tv-update" | "appearance" | "personal-child" | "personal-child-quiz" | "personal-child-questions" | "personal-child-editor" | "personal-child-time" | "personal-child-rest" | "personal-wallpaper" | "personal-saver" | "personal-display" | "personal-greeting" | "connect" | "authorize" | "device" | "app-detail" | "file-detail" | "file-transfers" | "recovery" | "restore" | "restored" | "remote" | "remote-login" | "remote-bind" | "remote-tv-auth" | "remote-status" | "remote-check" | "ai" | "ai-settings" | "remote-control" | "screenshot" | "records" | "about" | "updates" | "help" | "adb" | "adb-guide" | "adb-close";
type AdResultId = "PENDING" | "NOT_SEEN" | "SEEN" | "UNOBSERVABLE";
type AdEntry = { result: AdResultId; at: number; revision: number };
const adLabels: Record<AdResultId, string> = { PENDING: "待确认", NOT_SEEN: "未出现", SEEN: "出现过", UNOBSERVABLE: "无法观察" };
const adKinds = ["boot", "menu"] as const;
const adTitles = { boot: "开机广告", menu: "菜单广告" };
type PerfSample = { cpu: number; available: number; pss: number; desktop: string; scene: string; at: number };
type PerfReport = { baseline?: PerfSample; after?: PerfSample; stale?: boolean; interrupted?: boolean };
type AppState = "installed" | "disabled" | "removed";
type AppItem = { id: string; name: string; pkg: string; version: string; source: "用户应用" | "预装应用"; state: AppState; handled?: "disabled" | "removed"; size: string; protected?: boolean; unknown?: boolean; exported?: boolean; icon: typeof BoxIcon; color: string };
type TvFile = { id: string; name: string; kind: "image" | "apk" | "text" | "folder"; size: string; parent: string };
type SavedTelevision = { id: string; name: string; host: string; port: string; model: string; release: string };
const initialTelevisions: SavedTelevision[] = [
  { id: "sony", name: "客厅索尼电视", host: "192.168.124.10", port: "5555", model: "KD-65X9000H", release: "12" },
  { id: "parents", name: "父母家客厅", host: "192.168.31.20", port: "5555", model: "KD-65X9000H", release: "12" },
  { id: "friends", name: "朋友家电视", host: "192.168.50.30", port: "5555", model: "KD-65X9000H", release: "12" },
];
function loadTelevisions(): SavedTelevision[] {
  try { const raw = localStorage.getItem("quiettv-prototype-televisions-v1"); if (raw === null) return initialTelevisions;
    const value: unknown = JSON.parse(raw);
    if (Array.isArray(value) && value.every(item => item && ["id", "name", "host", "port", "model", "release"].every(key => typeof item[key] === "string"))) return value;
  } catch { /* Keep the original scene if local preview storage is unavailable. */ }
  return initialTelevisions;
}
function TelevisionRow({ television, current, connected, disabled, select, rename, remove }: { television: SavedTelevision; current: boolean; connected: boolean; disabled: boolean; select: () => void; rename: () => void; remove: () => void }) {
  const [offset, setOffset] = useState(0);
  const gesture = useRef<{ x: number; y: number; start: number; scale: number; dragging: boolean } | null>(null);
  const dragged = useRef(false);
  return <div className="qt-saved-tv">
    <button className="qt-saved-tv-delete" aria-label={`删除${television.name}`} tabIndex={offset < 0 ? 0 : -1} disabled={disabled || offset === 0} onClick={remove}>删除</button>
    <div className="qt-saved-tv-front" style={{ transform: `translateX(${offset}px)` }}
      onPointerDown={event => { if (disabled) return; dragged.current = false; gesture.current = { x: event.clientX, y: event.clientY, start: offset, scale: event.currentTarget.getBoundingClientRect().width / event.currentTarget.offsetWidth, dragging: false }; }}
      onPointerMove={event => { const g = gesture.current; if (!g) return; const dx = event.clientX - g.x; const dy = event.clientY - g.y;
        if (!g.dragging && Math.abs(dy) > Math.abs(dx) && Math.abs(dy) > 8) { gesture.current = null; return; }
        if (!g.dragging && Math.abs(dx) > 8 && Math.abs(dx) > Math.abs(dy)) { g.dragging = true; dragged.current = true; event.currentTarget.setPointerCapture(event.pointerId); }
        if (g.dragging) { event.preventDefault(); setOffset(Math.max(-88, Math.min(0, g.start + dx / g.scale))); }
      }}
      onPointerUp={event => { const g = gesture.current; if (g?.dragging) { event.preventDefault(); setOffset(g.start + (event.clientX - g.x) / g.scale < -44 ? -88 : 0); } gesture.current = null; }}
      onPointerCancel={() => { gesture.current = null; setOffset(offset < -44 ? -88 : 0); }}
      onClickCapture={event => { if (dragged.current) { event.preventDefault(); event.stopPropagation(); dragged.current = false; } }}>
      <Row icon={DesktopIcon} title={television.name} detail={`${television.model}  Android ${television.release}\n${connected ? "已连接" : current ? "当前电视  未连接" : "已保存"}`} onClick={disabled ? undefined : () => { if (offset) setOffset(0); else select(); }} />
      <button className="qt-saved-tv-rename" aria-label={`备注${television.name}`} disabled={disabled} onClick={rename}>备注</button>
    </div>
  </div>;
}
type RecordItem = { id: number; name: string; detail: string; kind: "app" | "desktop" | "info"; target?: string; restored?: boolean; deviceId?: string; deviceName?: string };
type PersonalMedia = { id: string; name: string; kind: "theme" | "daily" | "image" | "video"; image?: string; video?: string };
type PersonalSettings = {
  wallpaper: string; staticWallpaper: string; staticRotation: number; rotation: number; sound: boolean;
  saverMedia: string; saverWait: number; saverTime: boolean; saverWeather: boolean;
  layout: "classic" | "gallery"; greeting: boolean; greetingText: string; avatar: boolean; avatarImage: string;
  time: boolean; date: boolean; weather: boolean; homeApps: boolean; dock: boolean; appTitles: boolean;
  secondNames: boolean; input: boolean; network: boolean; settings: boolean; keySounds: boolean;
  homeBlur: number; homeBrightness: number; homeFade: number; secondBlur: number; secondBrightness: number; secondFade: number;
};
// UI fixtures mapped to TV main 8178b7b. No settings are sent to a device.
const initialPersonal: PersonalSettings = {
  wallpaper: "coast", staticWallpaper: "coast", staticRotation: 0, rotation: 0, sound: false,
  saverMedia: "coast", saverWait: 5, saverTime: true, saverWeather: true,
  layout: "classic", greeting: true, greetingText: "欢迎回家", avatar: false, avatarImage: "",
  time: true, date: true, weather: true, homeApps: true, dock: true, appTitles: true,
  secondNames: true, input: true, network: true, settings: true, keySounds: false,
  homeBlur: 0, homeBrightness: 100, homeFade: 600, secondBlur: 35, secondBrightness: 80, secondFade: 600,
};
const initialPersonalMedia: PersonalMedia[] = [
  { id: "default", name: "默认颜色主题", kind: "theme" },
  { id: "daily", name: "每日壁纸", kind: "daily", image: "/assets/personalization/mountains.jpg" },
  { id: "coast", name: "大苏尔海岸", kind: "image", image: "/assets/personalization/coast.jpg" },
  { id: "mountains", name: "大苏尔群山", kind: "image", image: "/assets/personalization/mountains.jpg" },
];

// Versions and sizes are UI scenario data, not a live TV inventory.
const initialApps: AppItem[] = [
  { id: "player", name: "云视听小电视", pkg: "com.xiaodianshi.tv.yst", version: "1.6.1", source: "用户应用", state: "installed", size: "68.4 MB", icon: VideoIcon, color: "violet" },
  { id: "fntv", name: "飞牛TV", pkg: "com.trim.tv", version: "0.8.0", source: "用户应用", state: "installed", size: "84.6 MB", icon: PlayIcon, color: "blue" },
  { id: "sky", name: "天光云影", pkg: "top.yogiczy.slcs.tv", version: "1.9.5", source: "用户应用", state: "installed", size: "18.9 MB", icon: VideoIcon, color: "orange" },
  { id: "xunlei", name: "迅雷云盘", pkg: "com.xunlei.downloadprovider.hd", version: "3.2.3", source: "用户应用", state: "installed", size: "53.2 MB", icon: DownloadIcon, color: "blue" },
  { id: "market", name: "当贝市场（索尼版）", pkg: "com.sony.dangbeimarket", version: "4.3.7", source: "预装应用", state: "installed", size: "12.6 MB", icon: BackpackIcon, color: "blue" },
  { id: "recommend", name: "打印后台", pkg: "com.android.printspooler", version: "12", source: "预装应用", state: "installed", size: "0.6 MB", icon: BoxIcon, color: "slate" },
  { id: "settings", name: "系统设置", pkg: "com.android.tv.settings", version: "12", source: "预装应用", state: "installed", size: "28.4 MB", protected: true, icon: GearIcon, color: "slate" },
  { id: "desktop", name: "索尼当贝桌面", pkg: "com.dangbei.TVHomeLauncher", version: "4.0.3", source: "预装应用", state: "installed", size: "60.8 MB", protected: true, icon: HomeIcon, color: "green" },
  { id: "service", name: "使用情境服务", pkg: "com.sony.dtv.usercontext", version: "1.0", source: "预装应用", state: "installed", size: "3.8 MB", unknown: true, icon: BoxIcon, color: "slate" },
];
const initialFiles: TvFile[] = [
  { id: "wallpaper", name: "海岸壁纸.jpg", kind: "image", size: "2.4 MB", parent: "/sdcard/Download" },
  { id: "player-apk", name: "云视听小电视.apk", kind: "apk", size: "68.4 MB", parent: "/sdcard/Download" },
  { id: "readme", name: "索尼电视使用说明.txt", kind: "text", size: "8 KB", parent: "/sdcard/Download" },
  ...[
    ["/", "sdcard"], ["/", "storage"], ["/", "system"], ["/", "data"],
    ["/sdcard", "Download"], ["/sdcard", "Pictures"], ["/sdcard", "Movies"], ["/sdcard", "Documents"],
    ["/sdcard/Pictures", "旅行相册"], ["/storage", "9C33-6B12"], ["/storage/9C33-6B12", "家庭视频"],
    ["/system", "app"],
  ].map(([parent, name]) => ({ id: `folder-${parent}-${name}`, parent, name, kind: "folder" as const, size: "文件夹" })),
  { id: "album-photo", name: "海边日落.jpg", kind: "image", size: "4.2 MB", parent: "/sdcard/Pictures/旅行相册" },
  { id: "usb-readme", name: "U盘使用说明.txt", kind: "text", size: "2 KB", parent: "/storage/9C33-6B12" },
];
const tvFilePath = (file: TvFile) => `${file.parent === "/" ? "" : file.parent}/${file.name}`;
const checkNames = ["实体 HOME 键", "重启后桌面", "待机与唤醒", "网络恢复后重连"];
const installSteps = ["核对适配安装包", "传输到客厅索尼电视", "安装并读回版本", "保存安装与恢复记录"];
const installLogs = [
  ["$ adb connect", "> session ready", "$ inspect package", "> ABI: armv7", "> SHA256 matched", "$ prepare push", "> channel ready"],
  ["$ sync: SEND", "> QuietTV.apk", "> stream opened", "> sending data", "> buffer flushed", "> awaiting ack", "> transfer active"],
  ["$ pm install -r", "> QuietTV.apk", "> session created", "> writing package", "> waiting for pm", "$ inspect version", "> reading result"],
  ["$ package inspect", "> home.quiet.tv", "> version matched", "$ save baseline", "> HOME recorded", "> restore saved", "> finishing task"],
];
// Design-scenario versions only; these are not published Android releases.
const assistantVersion = "0.1.0";
const assistantUpdate = { version: "0.1.1", size: "18.6 MB" };
const pageTitles: Partial<Record<Page, string>> = { ...desktopTitles,
  "personal-child": "儿童模式", "personal-child-quiz": "答题设置", "personal-child-questions": "自定义题目", "personal-child-editor": "编辑题目", "personal-child-time": "使用时长", "personal-child-rest": "休息屏保",
  "personal-wallpaper": "壁纸", "personal-saver": "屏保", "personal-display": "桌面显示", "personal-greeting": "首页问候语",
  "remote-login": "登录私有网络", "remote-tv-auth": "电视入网授权", "remote-check": "远程连接检查",
  files: "文件", appearance: "外观", "tv-memos": "备忘录", "tv-weather": "天气", "tv-inputs": "信号源与开机", "tv-backup": "备份与恢复", "tv-update": "电视更新与诊断", about: "关于", updates: "版本更新",
  "file-transfers": "传输记录",
  adb: "ADB 工具", "adb-guide": "电视端调试设置", "adb-close": "关闭网络 ADB",
  connect: "连接电视", authorize: "连接进度", device: "设备信息", "app-detail": "应用详情", "file-detail": "文件详情", recovery: "恢复中心", restore: "恢复原桌面", restored: "恢复结果", remote: "Tailscale 组网", "remote-bind": "扫码绑定电视", "remote-status": "远程访问", ai: "AI 助手", "ai-settings": "AI 设置", "remote-control": "电视遥控器", screenshot: "屏幕截图", records: "操作记录", help: "帮助反馈",
};

function IconBox({ icon: Icon, color }: { icon: typeof BoxIcon; color?: string }) {
  const tone = color ?? (Icon === GearIcon || Icon === MixerHorizontalIcon ? "slate" : Icon === StarIcon || Icon === Share1Icon ? "violet" : Icon === ResetIcon || Icon === HomeIcon || Icon === CheckCircledIcon ? "green" : Icon === ActivityLogIcon || Icon === ArchiveIcon ? "orange" : "blue");
  return <span className={`qt-icon-box ${tone}`}><Icon aria-hidden="true" /></span>;
}
function Row({ icon, title, detail, value, onClick, children, danger = false }: { icon?: typeof BoxIcon; title: string; detail?: string; value?: string; onClick?: () => void; children?: ReactNode; danger?: boolean }) {
  const content = <>{icon && <IconBox icon={icon} color={danger ? "red" : undefined} />}<span className="qt-row-copy"><strong>{title}</strong>{detail && <small>{detail}</small>}</span>{children}{value && <span className="qt-row-value">{value}</span>}{onClick && <ChevronRightIcon className="qt-chevron" aria-hidden="true" />}</>;
  return onClick ? <button type="button" className={`qt-row ${danger ? "qt-danger-text" : ""}`} onClick={onClick}>{content}</button> : <div className="qt-row">{content}</div>;
}
function bytes(label: string) {
  return (Number.parseFloat(label) || 0) * (/GB/i.test(label) ? 1024**3 : /MB/i.test(label) ? 1024**2 : /KB/i.test(label) ? 1024 : 1);
}
function ChoiceMenu({label,value,options,change}:{label:string;value:string;options:string[];change:(s:string)=>void}) {
  return <label className="qt-choice-menu">{label}<select aria-label={label} value={value} onChange={e=>change(e.target.value)}>{options.map(o=><option key={o}>{o}</option>)}</select></label>;
}
function Notice({ children, warning = false }: { children: ReactNode; warning?: boolean }) {
  return <div className={`qt-notice ${warning ? "warning" : ""}`}>{warning ? <ExclamationTriangleIcon aria-hidden="true" /> : <InfoCircledIcon aria-hidden="true" />}<span>{children}</span></div>;
}
function Primary({ children, onClick, disabled = false, secondary = false, danger = false }: { children: ReactNode; onClick: () => void; disabled?: boolean; secondary?: boolean; danger?: boolean }) {
  return <button type="button" className={`qt-button ${secondary ? "secondary" : ""} ${danger ? "danger" : ""}`} disabled={disabled} onClick={onClick}>{children}</button>;
}

export default function Prototype() {
  const keyboard = useKeyboard();
  const { bottomInset } = useKeyboardInsets();
  const [appearance, setAppearance] = useState<Theme | "system">(() => {
    const saved = localStorage.getItem("quiettv-prototype-theme");
    return saved === "dark" || saved === "light" ? saved : "system";
  });
  const [systemDark, setSystemDark] = useState(() => matchMedia("(prefers-color-scheme: dark)").matches);
  useEffect(() => {
    const media = matchMedia("(prefers-color-scheme: dark)");
    const changed = () => setSystemDark(media.matches);
    media.addEventListener("change", changed);
    return () => media.removeEventListener("change", changed);
  }, []);
  const theme: Theme = appearance === "system" ? (systemDark ? "dark" : "light") : appearance;
  const [page, setPage] = useState<Page>("home");
  const scrollRegion = useRef<HTMLDivElement>(null);
  const [compactTitle,setCompactTitle] = useState(false);
  const pendingControl = useRef<"remote-control" | "screenshot" | "input" | "power" | "mirror" | "recordings" | null>(null);
  const pageScroll = useRef<Partial<Record<Page, number>>>({});
  useLayoutEffect(() => {
    const node = scrollRegion.current?.querySelector<HTMLElement>(".mobile-scroll");
    if (node) node.scrollTop = pageScroll.current[page] ?? 0;
    setCompactTitle((node?.scrollTop ?? 0) > 80);
  }, [page]);
  const [tab, setTab] = useState<Tab>("home");
  const [history, setHistory] = useState<Page[]>([]);
  const [televisions, setTelevisions] = useState<SavedTelevision[]>(loadTelevisions);
  const [pendingTelevision, setPendingTelevision] = useState<SavedTelevision | null>(null);
  const [activeTelevision, setActiveTelevision] = useState<string | null>(() => { const saved = localStorage.getItem("quiettv-prototype-selected-tv-v1"); return saved === null ? loadTelevisions()[0]?.id ?? null : loadTelevisions().find(item => item.id === saved)?.id ?? null; });
  const [renameTelevision, setRenameTelevision] = useState<string | null>(null);
  const [televisionNameDraft, setTelevisionNameDraft] = useState("");
  const [allDeviceRecords, setAllDeviceRecords] = useState(false);
  const television = televisions.find(item => item.id === activeTelevision) ?? pendingTelevision;
  const deviceName = television?.name ?? "新电视";
  const childDefaults={enabled:true,linked:false,verified:false,hidden:false,locked:false,automatic:false,mode:0,minutes:30,days:127,interval:15,grade:"二年级",subjects:["数学"],theme:"auto",rest:0,selected:["red-planet","road"],questions:[{id:"red-planet",prompt:"哪颗行星被称为红色星球？",choices:["金星","火星","地球","木星"],answer:1},{id:"road",prompt:"过马路时应该看什么灯？",choices:["红灯","绿灯","黄灯","不看灯"],answer:1}],quizStatus:"尚未开始"};
  const [childData,setChildData]=useState(childDefaults);
  const [childDraft,setChildDraft]=useState({interval:15,grade:"二年级",subjects:["数学"],theme:"auto",topic:"全部知识点"});
  const [childSelected,setChildSelected]=useState<string[]>([]);
  const [childEditor,setChildEditor]=useState({id:"",prompt:"",choices:["","","",""],answer:0});
  const [childTime,setChildTime]=useState({mode:0,minutes:"30",days:127});
  const [childPin,setChildPin]=useState("");
  const childSubjects=["语文","数学","英语","科学","文化常识","益智问答","自定义出题"];
  const childSlugs=["zh","math","en","science","culture","logic","custom"];
  function childToggle(label:string,on:boolean,change:()=>void){return <button className="qt-switch" role="switch" aria-label={label} aria-checked={on} disabled={!childData.verified} onClick={change}><span/></button>}

  useEffect(() => { try { localStorage.setItem("quiettv-prototype-televisions-v1", JSON.stringify(televisions)); localStorage.setItem("quiettv-prototype-selected-tv-v1", televisions.some(item => item.id === activeTelevision) ? activeTelevision ?? "" : ""); } catch { /* Session editing remains available. */ } }, [televisions, activeTelevision]);
  const [connected, setConnected] = useState(false);
  const [personalAuthorized, setPersonalAuthorized] = useState(false);
  const [connection, setConnection] = useState<"lan" | "remote">("lan");
  const [connectionStatus, setConnectionStatus] = useState<ConnectionStatus>("disconnected");
  const [connectionFailure, setConnectionFailure] = useState("");
  const [ip, setIp] = useState("192.168.124.10");
  const [port, setPort] = useState("5555");
  const [connectionSubmitted, setConnectionSubmitted] = useState(false);
  const [pairPort, setPairPort] = useState("37123");
  const [pairCode, setPairCode] = useState("");
  const [connectionMode, setConnectionMode] = useState("自动搜索");
  const [pairingRequired, setPairingRequired] = useState(false);
  const [discovering, setDiscovering] = useState(true);
  const [searchAttempt, setSearchAttempt] = useState(0);
  const [connectViaRemote, setConnectViaRemote] = useState(false);
  const [error, setError] = useState("");
  const [installed, setInstalled] = useState(false);
  const [quietLaunchVerified, setQuietLaunchVerified] = useState(false);
  const [configured, setConfigured] = useState(false);
  const [desktop, setDesktop] = useState(false);
  const [desktopChoice, setDesktopChoice] = useState(true);
  const [guard, setGuard] = useState(true);
  const [keepAdb, setKeepAdb] = useState(true);
  const [adbCapability] = useState<"unknown" | "supported" | "unsupported">("supported");
  const [adbCloseResult, setAdbCloseResult] = useState<"idle" | "pending" | "confirmed">("idle");
  const [diagnosticsOpen, setDiagnosticsOpen] = useState(false);
  const [adbGuideMode, setAdbGuideMode] = useState<"enable" | "disable">("enable");
  const [adbGuideBrand, setAdbGuideBrand] = useState(0);
  const adbGuide = adbBrandGuides[adbGuideBrand];
  const [installStage, setInstallStage] = useState(0);
  const [homeInstalling, setHomeInstalling] = useState(false);
  const [homeInterrupted, setHomeInterrupted] = useState(false);
  const [checks, setChecks] = useState<string[]>(checkNames.map(() => "待验证"));
  const [checking, setChecking] = useState<number | null>(null);
  const [apps, setApps] = useState(initialApps);
  const [performance, setPerformance] = useState<PerfReport>({});
  const [performanceHistory, setPerformanceHistory] = useState<PerfReport[]>([]);
  const [measuring, setMeasuring] = useState<"baseline" | "after" | null>(null);
  const [measurementSeconds, setMeasurementSeconds] = useState(0);
  const [measurementScene, setMeasurementScene] = useState("经典桌面  静态壁纸");
  const [measurementConfirmed, setMeasurementConfirmed] = useState(false);
  const [measurementReturn, setMeasurementReturn] = useState<"home-plan" | "package" | null>(null);
  const [baselineSkipped, setBaselineSkipped] = useState(false);
  const [adObservations, setAdObservations] = useState<Partial<Record<"boot" | "menu", AdEntry>>>({});
  const [adRevision, setAdRevision] = useState(0);
  const [adKind, setAdKind] = useState<"boot" | "menu">("boot");
  const [adDraft, setAdDraft] = useState<AdResultId | null>(null);
  const [adTarget, setAdTarget] = useState<{ id: string; revision: number } | null>(null);
  const [selectedApp, setSelectedApp] = useState("recommend");
  const [filter, setFilter] = useState("全部");
  const [outcomeFilter, setOutcomeFilter] = useState<"removed" | "disabled" | null>(null);
  const [outcomesFromHome, setOutcomesFromHome] = useState(false);
  const [files, setFiles] = useState(initialFiles);
  const [fileDirectory, setFileDirectory] = useState("/sdcard/Download");
  const [fileBrowseError, setFileBrowseError] = useState("");
  const [selectedFile, setSelectedFile] = useState("wallpaper");
  const [transfers, setTransfers] = useState<string[]>([]);
  const [records, setRecords] = useState<RecordItem[]>([]);
  const [sheet, setSheet] = useState<"mirror" | "recordings" | "infrared" | "widget" | "app-menu" | "power" | "input" | "memo" | "sleep" | "ad-observation" | "performance" | "devices" | "device-name" | "personal-connect" | "send" | "package" | "home-connect" | "home-authorize" | "home-guide" | "home-progress" | "home-result" | "home-plan" | "home-configure" | "home-verify" | "assistant-install" | "feedback" | null>(null);
  const [confirm, setConfirm] = useState<Confirm | null>(null);
  const [toast, setToast] = useState("");
  const [remoteSignedIn, setRemoteSignedIn] = useState(false);
  const [remoteEnabled, setRemoteEnabled] = useState(false);
  const [remoteBound, setRemoteBound] = useState(false);
  const [remoteScanned, setRemoteScanned] = useState(false);
  const [remoteTvAuthorized, setRemoteTvAuthorized] = useState(false);
  const [remoteAdbAuthorized, setRemoteAdbAuthorized] = useState(false);
  const [remoteCheck, setRemoteCheck] = useState<"idle" | "checking" | "done">("idle");
  const [aiQuestion, setAiQuestion] = useState("");
  const [aiPlan, setAiPlan] = useState(false);
  const [aiTools, setAiTools] = useState(false);
  const [searchKey, setSearchKey] = useState("");
  const [searchConfigured, setSearchConfigured] = useState(false);
  const [skillTask, setSkillTask] = useState<{ title: string; target: string; phase: "paused" | "waiting" } | null>(null);
  const [textDraft, setTextDraft] = useState("");
  const [notes, setNotes] = useState<Record<string, string[]>>({});
  const [powerStates, setPowerStates] = useState<Record<string, boolean>>({});
  const [timerStates, setTimerStates] = useState<Record<string, number>>({});
  const deviceId = activeTelevision ?? "";
  const [viewing, setViewing] = useState(false);
  const [clips, setClips] = useState<Record<string, PreviewClip[]>>({});
  const [irBrands, setIrBrands] = useState<Record<string,string>>({});
  const endViewing = useCallback(() => setViewing(false), []);
  useEffect(() => { setViewing(false); }, [deviceId, connected, sheet]);
  const clipUrls = useRef<string[]>([]);
  useEffect(() => () => { clipUrls.current.forEach(url => URL.revokeObjectURL(url)); }, []);

  const awake = powerStates[deviceId] ?? true;
  useEffect(() => { setTextDraft(""); }, [deviceId]);
  const [aiConfigured, setAiConfigured] = useState(false);
  const [model, setModel] = useState("");
  const [apiUrl, setApiUrl] = useState("");
  const [appOrder,setAppOrder] = useState("名称");
  const [appQuery,setAppQuery] = useState("");
  const [fileOrder,setFileOrder] = useState("名称");
  const [dailyTimers,setDailyTimers] = useState<Record<string,string>>({});
  const [showNumbers,setShowNumbers] = useState(false);
  const [desktopExtras,setDesktopExtras] = useState<Record<string,boolean>>({});
  const [remoteKey, setRemoteKey] = useState("尚未发送按键");
  const [autoCheckUpdates, setAutoCheckUpdates] = useState(true);
  const [updateState, setUpdateState] = useState<"idle" | "checking" | "available" | "downloading" | "verifying" | "ready" | "pending">("idle");
  const [updateProgress, setUpdateProgress] = useState(0);
  const [helpTopic, setHelpTopic] = useState<string | null>(null);
  const [feedback, setFeedback] = useState("");
  const [includeDevice, setIncludeDevice] = useState(false);
  const [personal, setPersonal] = useState<PersonalSettings>(initialPersonal);
  const [personalConfirmed, setPersonalConfirmed] = useState<PersonalSettings>(initialPersonal);
  const [personalMedia, setPersonalMedia] = useState(initialPersonalMedia);
  const [personalCandidate, setPersonalCandidate] = useState("coast");
  const [personalCategory, setPersonalCategory] = useState<"image" | "video">("image");
  const [personalSecond, setPersonalSecond] = useState(false);
  const [personalLive, setPersonalLive] = useState(true);
  const [personalRequest, setPersonalRequest] = useState<{ settings: PersonalSettings; label: string } | null>(null);
  const [personalSync, setPersonalSync] = useState<"preview" | "sending" | "synced" | "interrupted">("preview");
  const [personalFadeKey, setPersonalFadeKey] = useState(0);
  const [greetingDraft, setGreetingDraft] = useState(initialPersonal);
  const apkFile = useRef<HTMLInputElement>(null);
  const [apkLocalName, setApkLocalName] = useState("");
  const personalFile = useRef<HTMLInputElement>(null);
  const avatarFile = useRef<HTMLInputElement>(null);
  const personalObjectUrls = useRef<string[]>([]);
  const recordId = useRef(1);
  const busy = homeInstalling || measuring !== null;
  useEffect(() => {
    if (!measuring || !connected) return;
    const timer = window.setInterval(() => setMeasurementSeconds(value => value + 1), 1000);
    return () => window.clearInterval(timer);
  }, [measuring, connected, activeTelevision]);
  useEffect(() => {
    if (!measuring || measurementSeconds < 30) return;
    // Design-only values. Native code never imports this file.
    const sample: PerfSample = { cpu: desktop ? 9.8 : 38.6, available: desktop ? 684 : 516, pss: desktop ? 31 : 143, desktop: desktop ? "home.quiet.tv" : "com.sony.dtv.tvx", scene: measurementScene, at: Date.now() };
    setPerformance(previous => measuring === "baseline" ? { ...previous, baseline: sample, interrupted: false } : { ...previous, after: sample, stale: false, interrupted: false }); setMeasuring(null);
  }, [measurementSeconds, measuring, desktop, measurementScene]);
  const setupComplete = installed && configured && desktop && checks.every(value => value === "已通过");
  const isRoot = ["home", "personal", "apps", "tools"].includes(page);
  const currentApp = apps.find(item => item.id === selectedApp)!;
  const currentFile = files.find(item => item.id === selectedFile);
  const visibleFiles = files.filter(item => item.parent === fileDirectory).sort((a, b) => Number(b.kind === "folder") - Number(a.kind === "folder") || (fileOrder === "大小" ? bytes(b.size) - bytes(a.size) : fileOrder === "时间" ? files.indexOf(b) - files.indexOf(a) : 0) || a.name.localeCompare(b.name, "zh-CN"));
  const directoryParts = fileDirectory.split("/").filter(Boolean);
  const parentDirectory = fileDirectory === "/" ? null : fileDirectory.slice(0, fileDirectory.lastIndexOf("/")) || "/";
  const status = connected ? "connected" : connectionStatus;
  const connectionView = connectionStates[status];
  const remoteReady = remoteSignedIn && remoteEnabled && remoteBound;
  const remoteConnected = remoteReady && connected && connection === "remote";
  const remoteLabel = remoteBound ? remoteEnabled ? "已开启" : "已暂停" : remoteSignedIn ? "待绑定" : "未开启";
  const personalReady = connected && installed && personalAuthorized && !busy;
  const personalDirty = JSON.stringify(personal) !== JSON.stringify(personalConfirmed);
  const [savedAi, setSavedAi] = useState({ apiUrl: "", model: "" });
  const connectionRevision = useRef(0);
  const remoteReturn = useRef<{ page: Page; tab: Tab; history: Page[] } | null>(null);
  const pendingConfirmation = useRef<Confirm | null>(null);
  pendingConfirmation.current = confirm;
  const live = useRef({ homeInstalling, personal, personalConfirmed, page, greetingDraft, apiUrl, model, activeTelevision, selectedApp });
  live.current = { homeInstalling, personal, personalConfirmed, page, greetingDraft, apiUrl, model, activeTelevision, selectedApp };
  useEffect(() => { if (confirm?.valid && !confirm.valid()) setConfirm(null); });
  const feedbackReport = `QuietTV 助手反馈\n助手版本：${assistantVersion}\n\n问题描述：\n${feedback.trim()}${includeDevice ? "\n\n电视信息（上次读取）：\nSony KD-65X9000H\nBRAVIA VH1  Android 12 / API 31" : ""}`;

  useEffect(() => { localStorage.setItem("quiettv-prototype-theme", appearance); }, [appearance]);
  useEffect(() => {
    if (!keyboard.visible || !sheet?.startsWith("home-")) return;
    const frame = requestAnimationFrame(() => keyboard.focusedElement?.scrollIntoView({ block: "nearest" }));
    return () => cancelAnimationFrame(frame);
  }, [keyboard.visible, keyboard.focusedElement, sheet]);
  useEffect(() => () => { personalObjectUrls.current.forEach(url => URL.revokeObjectURL(url)); }, []);
  useEffect(() => {
    if (!personalReady) {
      if (personalRequest) setPersonalRequest(null);
      if (personalSync === "sending" || personalSync === "synced") setPersonalSync("interrupted");
      return;
    }
    if (!personalRequest) return;
    const timer = window.setTimeout(() => {
      setPersonalConfirmed(personalRequest.settings); setPersonalRequest(null); setPersonalSync("synced");
      addRecord("调整电视个性化", personalRequest.label + "  设置已读回", "info");
    }, 550);
    return () => window.clearTimeout(timer);
  }, [personalRequest, personalReady, personalSync]);
  useEffect(() => {
    if (!remoteConnected) { setRemoteCheck("idle"); return; }
    if (remoteCheck !== "checking") return;
    const timer = window.setTimeout(() => {
      setRemoteCheck("done");
      addRecord("远程连接检查", "用户确认使用移动网络  节点与 ADB 连接核对完成", "info");
    }, 1200);
    return () => window.clearTimeout(timer);
  }, [remoteCheck, remoteConnected]);
  useEffect(() => {
    if (page === "updates" && autoCheckUpdates && updateState === "idle") setUpdateState("checking");
  }, [page, autoCheckUpdates, updateState]);
  useEffect(() => {
    if (!["checking", "downloading", "verifying"].includes(updateState)) return;
    const timer = window.setTimeout(() => {
      if (updateState === "checking") setUpdateState("available");
      else if (updateState === "verifying") setUpdateState("ready");
      else if (updateProgress < 100) setUpdateProgress(previous => previous + 25);
      else setUpdateState("verifying");
    }, updateState === "downloading" ? 450 : 900);
    return () => window.clearTimeout(timer);
  }, [updateState, updateProgress]);
  useEffect(() => {
    if ((page !== "connect" && sheet !== "home-connect") || connectViaRemote || connectionMode !== "自动搜索") return;
    setDiscovering(true);
    if (!connected) { setConnection("lan"); setConnectionStatus("searching"); }
    const timer = window.setTimeout(() => { setDiscovering(false); setConnectionStatus(previous => previous === "searching" ? "discovered" : previous); }, 1400);
    return () => window.clearTimeout(timer);
  }, [page, sheet, connectViaRemote, connectionMode, searchAttempt, connected]);
  useEffect(() => {
    if (!["pairing", "connecting", "verifying"].includes(connectionStatus)) return;
    const timer = window.setTimeout(() => {
      if (connectionStatus === "pairing") setConnectionStatus("connecting");
      else if (connectionStatus === "connecting") setConnectionStatus(connectViaRemote && remoteAdbAuthorized ? "verifying" : "authorization");
      else finishConnection();
    }, 600);
    return () => window.clearTimeout(timer);
  }, [connectionStatus, connectViaRemote, remoteAdbAuthorized, page, sheet]);
  useEffect(() => {
    if (installed) setApps(previous => previous.some(item => item.id === "quiettv") ? previous : [...previous, { id: "quiettv", name: "QuietTV", pkg: "home.quiet.tv", version: "1.3.3", source: "用户应用", state: "installed", size: "7.8 MB", protected: true, icon: DesktopIcon, color: "blue" }]);
  }, [installed]);
  useEffect(() => {
    if (!toast) return;
    const timer = window.setTimeout(() => setToast(""), 2800);
    return () => window.clearTimeout(timer);
  }, [toast]);
  useEffect(() => {
    if (!homeInstalling) return;
    const timer = window.setTimeout(() => {
      if (installStage < 3) setInstallStage(installStage + 1);
      else {
        setInstalled(true);
        addRecord("安装 QuietTV", "安装与包信息读回完成", "info");
        setHomeInstalling(false);
        setSheet(previous => previous === "home-progress" ? "home-result" : previous);
      }
    }, 4000);
    return () => window.clearTimeout(timer);
  }, [installStage, homeInstalling]);

  function captureTelevisionState() { return { childData, adObservations, adRevision, performance, performanceHistory, installed, configured, desktop, desktopChoice, guard, keepAdb, installStage, homeInterrupted, checks, apps, files, fileDirectory, transfers, personal, personalConfirmed, personalLive, remoteBound, remoteEnabled, remoteScanned, remoteAdbAuthorized }; }
  const televisionStates = useRef<Record<string, ReturnType<typeof captureTelevisionState>>>({});
  function switchTelevision(target: SavedTelevision | null, connect = true) {
    keyboard.hide(); remoteReturn.current = null;
    if (activeTelevision) televisionStates.current[activeTelevision] = captureTelevisionState();
    const saved = target ? televisionStates.current[target.id] : undefined;
    disconnectConnection(); setPendingTelevision(target && !televisions.some(item => item.id === target.id) ? target : null); setActiveTelevision(target?.id ?? null); setIp(target?.host ?? ""); setPort(target?.port ?? "5555");
    setConnectionMode(target ? "IP 连接" : "自动搜索"); setConnection("lan"); setConnectViaRemote(false); setPairingRequired(false); setPairCode(""); setError(""); setPersonalRequest(null); setPersonalSync("preview");
    setChildData({...saved?.childData ?? childDefaults,linked:false,verified:false});
    setInstalled(saved?.installed ?? false); setConfigured(saved?.configured ?? false); setDesktop(saved?.desktop ?? false); setDesktopChoice(saved?.desktopChoice ?? true);
    setGuard(saved?.guard ?? true); setKeepAdb(saved?.keepAdb ?? true); setInstallStage(saved?.installStage ?? 0); setHomeInterrupted(saved?.homeInterrupted ?? false);
    setChecks(saved?.checks ?? checkNames.map(() => "待验证")); setApps(saved?.apps ?? initialApps); setFiles(saved?.files ?? initialFiles);
    setFilter("全部"); setOutcomeFilter(null); setOutcomesFromHome(false);
    setPerformance(saved?.performance ?? {}); setPerformanceHistory(saved?.performanceHistory ?? []); setMeasuring(null); setMeasurementConfirmed(false); setBaselineSkipped(false);
    setAdObservations(saved?.adObservations ?? {}); setAdRevision(saved?.adRevision ?? 0); setAdDraft(null); setAdTarget(null);
    setApkLocalName(""); setQuietLaunchVerified(false); setFileDirectory(saved?.fileDirectory ?? "/sdcard/Download"); setTransfers(saved?.transfers ?? []); setSelectedApp("recommend"); setSelectedFile("wallpaper");
    setGreetingDraft(saved?.personal ?? initialPersonal); setPersonal(saved?.personal ?? initialPersonal); setPersonalConfirmed(saved?.personalConfirmed ?? initialPersonal); setPersonalLive(saved?.personalLive ?? true);
    setRemoteBound(saved?.remoteBound ?? false); setRemoteEnabled(saved?.remoteEnabled ?? false); setRemoteScanned(saved?.remoteScanned ?? false); setRemoteAdbAuthorized(saved?.remoteAdbAuthorized ?? false); setRemoteCheck("idle");
    setSheet(connect ? "home-connect" : "devices");
  }
  function chooseTelevision(target: SavedTelevision | null) {
    if (busy) return;
    if (connected && target?.id === activeTelevision) { setSheet(null); return; }
    const action = () => switchTelevision(target);
    if (connected) ask({ title: "切换电视？", detail: "结束当前手机连接，保留各台电视的配置和记录。", label: "切换电视", cancel: "保持当前", icon: DesktopIcon,
      facts: [["当前电视", deviceName], ["切换到", target?.name ?? "添加电视"]], action }); else action();
  }
  function forgetTelevision(target: SavedTelevision) {
    ask({ title: "删除这台电视？", detail: "仅移除手机设备档案，历史记录保留。电视上的应用、设置和授权不变。", label: "删除设备", cancel: "保留设备", danger: true,
      facts: [["设备", target.name]], action: () => {
        if (activeTelevision === target.id) switchTelevision(null, false);
        setTelevisions(items => items.filter(item => item.id !== target.id)); delete televisionStates.current[target.id];
      } });
  }
  function addRecord(name: string, detail: string, kind: RecordItem["kind"], target?: string, device?: SavedTelevision) {
    if (kind === "app" || kind === "desktop" || /安装|恢复|壁纸|个性化/.test(name)) setAdRevision(previous => previous + 1);
    if (kind === "app" || kind === "desktop" || /安装|恢复|壁纸/.test(name)) setPerformance(previous => previous.after ? { ...previous, stale: true } : previous);
    setRecords(previous => [{ id: recordId.current++, name, detail, kind, target, deviceId: device?.id ?? activeTelevision ?? undefined, deviceName: device?.name ?? deviceName }, ...previous]);
  }
  function navigate(next: Page, viaRemote = false) {
    if (!viaRemote && (["connect", "authorize"].includes(next) || next === "adb-guide" && (page === "home" || ["home-connect", "home-authorize"].includes(sheet ?? "")))) {
      keyboard.hide(); setError("");
      if (next === "connect") { remoteReturn.current = null; setConnectViaRemote(false); if (!["home-connect", "home-authorize", "home-guide"].includes(sheet ?? "")) { setConnectionMode(television ? "IP 连接" : "自动搜索"); setPairingRequired(false); } if (television) { setIp(television.host); setPort(television.port); } }
      setSheet(next === "connect" ? "home-connect" : next === "authorize" ? "home-authorize" : "home-guide");
      return;
    }
    keyboard.hide(); setError(""); setSheet(null);
    setConnectionStatus(previous => previous === "searching" ? "disconnected" : previous);
    if (next === "connect" && viaRemote) { remoteReturn.current = { page, tab, history }; next = remoteBound ? "remote-status" : "remote"; }
    if (next === "connect") setConnectViaRemote(false);
    setHistory(previous => [...previous, page]); setPage(next);
  }
  function leaveEditor(action: () => void) {
    const dirtyGreeting = page === "personal-greeting" && ["greeting", "greetingText", "avatar", "avatarImage"].some(key => greetingDraft[key as keyof PersonalSettings] !== personal[key as keyof PersonalSettings]);
    const dirtyAi = page === "ai-settings" && (apiUrl !== savedAi.apiUrl || model !== savedAi.model);
    if (!dirtyGreeting && !dirtyAi) { action(); return; }
    const source = page;
    ask({ title: "放弃本次编辑？", detail: "未保存的修改将丢失。", label: "放弃修改", cancel: "继续编辑", danger: true, icon: ResetIcon,
      facts: [["编辑内容", dirtyGreeting ? "首页问候语与头像" : "模型配置"]], valid: () => live.current.page === source,
      action: () => { if (dirtyGreeting) setGreetingDraft(personal); if (dirtyAi) { setApiUrl(savedAi.apiUrl); setModel(savedAi.model); } action(); } });
  }
  function go(next: Page, viaRemote = false) {
    if (next !== page) {
      if (["connect", "authorize"].includes(next) || next === "adb-guide" && ["home-connect", "home-authorize"].includes(sheet ?? "")) navigate(next, viaRemote);
      else leaveEditor(() => navigate(next, viaRemote));
    }
  }
  function root(next: Tab) {
    if (!busy && next === "apps" && next === page && outcomeFilter) { setOutcomeFilter(null); setFilter("全部"); setOutcomesFromHome(false); setHistory([]); return; }
    if (next === page) return;
    remoteReturn.current = null;
    leaveEditor(() => rootWithoutConfirmation(next));
  }
  function rootWithoutConfirmation(next: Tab) {
    keyboard.hide(); setSheet(null); setError(""); setHistory([]); setTab(next); setPage(next);
    setConnectionStatus(previous => previous === "searching" ? "disconnected" : previous);
    setOutcomesFromHome(false); if (next === "apps") { setOutcomeFilter(null); setFilter("全部"); }
  }
  function back() { leaveEditor(popPage); }
  function popPage() {
    if (remoteReturn.current?.page === history.at(-1)) remoteReturn.current = null;
    keyboard.hide(); setError("");
    setConnectionStatus(previous => previous === "searching" ? "disconnected" : previous);
    const next = history.at(-1) ?? tab;
    setPage(next); if (["home", "personal", "apps", "tools"].includes(next)) setTab(next as Tab);
    setHistory(previous => previous.slice(0, -1));
  }
  function requireConnection(action: () => void) {
    if (!connected) { setToast("请先重新连接并核对这台电视"); go("connect", connection === "remote"); return; }
    action();
  }
  function ask(value: Confirm) {
    keyboard.hide();
    const revision = connectionRevision.current;
    const object: [string, string][] = page === "app-detail" ? [["目标应用", `${currentApp.name}  ${currentApp.pkg}`]] : page === "file-detail" && currentFile ? [["文件位置", `${currentFile.parent}/${currentFile.name}`]] : [];
    const request = { ...value, icon: value.icon ?? (page === "app-detail" && !value.danger ? GridIcon : undefined), facts: value.facts ?? [["目标电视", `${deviceName}  用户 0`], ...object] as [string, string][], valid: value.valid ?? (() => connectionRevision.current === revision) };
    pendingConfirmation.current = request; setConfirm(request);
  }
  function acceptConfirmation() {
    const current = pendingConfirmation.current; pendingConfirmation.current = null; setConfirm(null);
    if (current && current.valid?.() !== false) current.action();
  }
  function requestStopTask() {
    if (!homeInstalling) return;
    ask({ title: "停止任务并断开连接？", detail: "已发出的操作可能继续生效，重连后需核对。", label: "停止并断开", cancel: "继续任务", warning: true,
      facts: [["目标电视", `${deviceName}  用户 0`], ["当前任务", "安装 QuietTV"]], valid: () => live.current.homeInstalling,
      action: () => { setHomeInstalling(false); setHomeInterrupted(true); disconnectConnection("pending"); } });
  }
  function requestDisconnect(action: () => void = () => { disconnectConnection(); setSheet(null); }) {
    if (homeInstalling) { requestStopTask(); return; }
    if (!connected && !connectionInProgress(status)) { action(); return; }
    ask({ title: connected ? "断开当前电视连接？" : "停止当前连接？", detail: connected ? "仅结束手机会话，电视 ADB 与授权保留。" : "已发出的配对请求需重新核对。", label: "断开连接", cancel: "保持连接", warning: !connected, icon: Link2Icon, action });
  }
  function requestReconnect(method: string, action: () => void) {
    if (!connected) { action(); return; }
    ask({ title: "切换当前连接？", detail: "结束当前会话，重新核对电视身份。", label: "切换连接", cancel: "保持连接", warning: true, icon: Link2Icon,
      facts: [["目标电视", `${deviceName}  用户 0`], ["连接方式", method]], action });
  }
  function discardPersonal() {
    const snapshot = personal;
    ask({ title: "放弃未应用的调整？", detail: "还原手机预览，已同步的电视设置不变。", label: "放弃调整", cancel: "继续调整", danger: true, icon: ResetIcon,
      facts: [["调整范围", "壁纸、屏保与桌面显示"]], valid: () => live.current.personal === snapshot && JSON.stringify(live.current.personal) !== JSON.stringify(live.current.personalConfirmed),
      action: () => { setPersonal(personalConfirmed); setPersonalCandidate(personalConfirmed.wallpaper); setPersonalSync("preview"); } });
  }
  function saveHomeConfiguration() {
    const choice = desktopChoice;
    const run = () => { if (desktop !== choice) setChecks(checkNames.map(() => "待验证")); setDesktop(choice); setConfigured(true); addRecord("保存 QuietTV 配置", `默认桌面${choice ? "已设置" : "未设置"}  原桌面基线已保存`, "desktop"); setSheet("home-verify"); };
    if (desktop === choice) { run(); return; }
    ask({ title: choice ? "设为默认桌面？" : "恢复原默认桌面？", detail: choice ? "可按记录恢复原桌面。" : "QuietTV 与其他应用保留。", label: choice ? "设置桌面" : "恢复桌面", cancel: "暂不更改", icon: HomeIcon,
      facts: [["目标电视", `${deviceName}  用户 0`], ["当前桌面", desktop ? "QuietTV" : "原系统桌面"], ["变更后", choice ? "QuietTV" : "原系统桌面"]], action: run });
  }
  function browseDirectory(path: string) {
    keyboard.hide();
    if (path === "/data") { setFileBrowseError("无权限读取此目录，请选择其他目录"); return; }
    setFileBrowseError(""); setFileDirectory(path);
  }
  function changePersonal(patch: Partial<PersonalSettings>, label: string) {
    const next = { ...personal, ...patch }; setPersonal(next);
    if (personalReady && personalLive) { setPersonalRequest({ settings: { ...(personalRequest?.settings ?? personalConfirmed), ...patch }, label }); setPersonalSync("sending"); }
    else { setPersonalRequest(null); setPersonalSync("preview"); }
  }
  function applyPersonal() {
    if (!personalReady) { setToast("连接并核对 QuietTV 后，再应用当前预览"); return; }
    setPersonalRequest({ settings: personal, label: "应用当前个性化预览" }); setPersonalSync("sending");
  }
  function openPersonal(next: "personal-wallpaper" | "personal-saver" | "personal-display" | "personal-greeting") {
    setPersonalCandidate(next === "personal-saver" ? personal.saverMedia : personal.wallpaper);
    const media = personalMedia.find(item => item.id === (next === "personal-saver" ? personal.saverMedia : personal.wallpaper));
    setPersonalCategory(media?.kind === "video" ? "video" : "image"); setGreetingDraft(personal); go(next);
  }
  function importPersonalMedia(file: File | undefined) {
    if (!file) return;
    const video = file.type.startsWith("video/");
    if (!video && !file.type.startsWith("image/")) { setToast("请选择图片或视频文件"); return; }
    const url = URL.createObjectURL(file); personalObjectUrls.current.push(url);
    const item: PersonalMedia = { id: `phone-${Date.now()}`, name: file.name, kind: video ? "video" : "image", ...(video ? { video: url } : { image: url }) };
    setPersonalMedia(previous => [...previous, item]); setPersonalCandidate(item.id); setPersonalCategory(video ? "video" : "image");
    setToast("文件已载入预览，应用前会核对电视支持的格式");
  }
  function selectPersonalMedia(item: PersonalMedia, saver = false) {
    if (saver) { changePersonal({ saverMedia: item.id }, "设置屏保素材"); return; }
    const wasVideo = personalMedia.find(media => media.id === personal.wallpaper)?.kind === "video";
    changePersonal(item.kind === "video" ? { wallpaper: item.id, rotation: 0, ...(!wasVideo ? { staticWallpaper: personal.wallpaper, staticRotation: personal.rotation } : {}) } : { wallpaper: item.id, staticWallpaper: item.id, staticRotation: 0, rotation: 0 }, "应用壁纸");
  }
  function removePersonalMedia(item: PersonalMedia) {
    const remaining = personalMedia.filter(media => media.id !== item.id);
    const images = remaining.filter(media => media.kind === "image"), videos = remaining.filter(media => media.kind === "video");
    const patch: Partial<PersonalSettings> = {};
    const active = personalMedia.find(media => media.id === personal.wallpaper);
    if (personal.wallpaper === item.id) {
      patch.wallpaper = item.kind === "video" ? personal.staticWallpaper : personal.rotation && images.length ? images[0].id : "default";
      patch.rotation = item.kind === "video" ? images.length >= 2 ? personal.staticRotation : 0 : images.length >= 2 ? personal.rotation : 0;
    } else if ((active?.kind === "video" ? videos : images).length < 2) patch.rotation = 0;
    if (personal.staticWallpaper === item.id) { patch.staticWallpaper = "default"; patch.staticRotation = 0; }
    if (personal.saverMedia === item.id) patch.saverMedia = "default";
    setPersonalMedia(remaining); changePersonal(patch, "移除单项壁纸"); setPersonalCandidate("default");
  }
  function startRemoteConnection() {
    if (!remoteReady) { go(remoteBound ? "remote-status" : "remote"); return; }
    requestReconnect("远程", () => { connectionRevision.current++; setConnectViaRemote(true); setPairingRequired(false); setRemoteCheck("idle"); setConnection("remote"); setConnected(false); setConnectionFailure(""); setConnectionStatus("connecting"); go("authorize"); });
  }
  function completeConnection() {
    if (connectionStatus === "authorization") setConnectionStatus("verifying");
  }
  function finishConnection() {
    connectionRevision.current++;
    const verified = television ?? { id: `tv-${Date.now()}`, name: "我的电视", host: ip, port, model: "Android TV", release: "12" };
    setTelevisions(items => items.some(item => item.id === verified.id) ? items.map(item => item.id === verified.id ? { ...item, host: ip, port } : item) : [...items, { ...verified, host: ip, port }]);
    setActiveTelevision(verified.id); setPendingTelevision(null);
    setConnected(true); setConnectionStatus("connected"); setConnectionFailure(""); setAdbCloseResult("idle"); setConnection(connectViaRemote ? "remote" : "lan");
    if (homeInterrupted) { setInstalled(installStage >= 2); setHomeInterrupted(false); addRecord("核对首页中断任务", "已重新连接并核对安装状态", "info"); }
    addRecord(`连接${verified.name}`, connectViaRemote ? "内置远程通道  手机 ADB 授权与设备身份已核对" : "已授权并核对设备身份", "info", undefined, verified);
    if (sheet === "home-authorize") {
      const source = remoteReturn.current; remoteReturn.current = null;
      if (source) { setPage(source.page); setTab(source.tab); setHistory(source.history); }
      if (connectViaRemote) { setRemoteAdbAuthorized(true); setRemoteCheck("idle"); setConnectViaRemote(false); setInstalled(true); }
      const control = pendingControl.current;
      pendingControl.current = null;
      if (control) {
        if (control === "power" || control === "input" || control === "mirror" || control === "recordings") setSheet(control);
        else { setSheet(null); go(control); }
        return;
      }
      setSheet((source?.page ?? page) === "home" && !installed ? "home-plan" : null);
      return;
    }
    if (page !== "authorize" && page !== "connect") return;
    if (connectViaRemote) {
      setRemoteAdbAuthorized(true); setRemoteCheck("idle"); setConnectViaRemote(false); setInstalled(true);
      setHistory(["tools"]); setPage("remote-status");
    } else if (history[0] === "home") root("home");
    else go("device");
  }
  function pauseRemote() {
    ask({ title: "暂停远程访问？", detail: "结束远程会话，绑定与登录保留。", label: "暂停访问", cancel: "保持开启", warning: true, icon: Link2Icon, action: () => {
      setRemoteEnabled(false); setRemoteCheck("idle");
      if (connection === "remote") disconnectConnection();
      addRecord("暂停远程访问", "内置通道已暂停  电视绑定与调试授权保留", "info");
    } });
  }
  function unbindRemote() {
    ask({ title: "解除这台电视的绑定？", detail: "再次远程访问需重新绑定，组网账号与 ADB 授权保留。", label: "解除绑定", cancel: "保留绑定", danger: true, icon: LockClosedIcon, action: () => {
      setRemoteBound(false); setRemoteScanned(false); setRemoteCheck("idle");
      if (connection === "remote") disconnectConnection();
      addRecord("解除电视远程绑定", "应用层远程访问已撤销  电视入网与 ADB 授权保留", "info");
      setHistory(["tools"]); setPage("remote");
    } });
  }
  function openAdbGuide(mode: "enable" | "disable") { if (page !== "connect" && page !== "authorize") setConnectViaRemote(false); setAdbGuideMode(mode); go("adb-guide"); }
  function requestAdbClose() {
    if (!connected || adbCapability !== "supported") return;
    ask({ title: "关闭电视网络 ADB？", detail: "关闭后将失去管理通道，需在电视上重新开启。", label: "发送关闭请求", danger: true, action: () => {
      disconnectConnection("pending"); setKeepAdb(false); setAdbCloseResult("pending");
      addRecord("请求关闭网络 ADB", "请求已发送  通道已断开  关闭结果待电视确认", "info");
    }});
  }
  function updateApp(state: AppState, name: string) {
    setApps(previous => previous.map(item => item.id === selectedApp ? { ...item, state, handled: state === "installed" ? undefined : state } : item));
    addRecord(name, `${currentApp.name}  仅当前安卓用户`, "app", selectedApp);
    setToast(`${name}完成`);
  }
  function restoreApp(id: string) {
    setApps(previous => previous.map(item => item.id === id ? { ...item, state: "installed", handled: undefined } : item));
    setRecords(previous => previous.map(item => item.deviceId === activeTelevision && item.target === id && item.kind === "app" ? { ...item, restored: true } : item));
    addRecord("恢复应用状态", `${apps.find(item => item.id === id)?.name}  已回到原启用状态`, "info");
    setToast("原启用状态已恢复");
  }
  function openHomeTask() {
    if (busy) return;
    root("home");
    if (connected && !homeInterrupted) {
      if (configured && !desktop) setDesktopChoice(true);
      setSheet(setupComplete ? "home-verify" : installed ? "home-result" : "home-plan");
    }
  }
  function openConnectionDiagnostics() {
    setDiagnosticsOpen(true); go("adb");
  }
  const octets = ip.trim().split(".");
  const validIp = octets.length === 4 && octets.every(part => /^\d{1,3}$/.test(part) && Number(part) <= 255);
  const validPairCode = /^\d{6}$/.test(pairCode);
  function submitConnection() {
    keyboard.hide();
    if (!validIp || !validPort(port) || (pairingRequired && (!validPairCode || !validPort(pairPort)))) {
      setConnectionSubmitted(true);
      return;
    }
    setConnectionSubmitted(false);
    requestReconnect("局域网", () => { connectionRevision.current++; setConnection("lan"); setConnected(false); setConnectionFailure(""); setConnectionStatus(pairingRequired ? "pairing" : "connecting"); go("authorize"); });
  }
  function connectDiscoveredTv(target: SavedTelevision) {
    keyboard.hide(); switchTelevision(target); setError(""); setIp(target.host); setPort(target.port); setPairingRequired(false);
    requestReconnect("局域网", () => { connectionRevision.current++; setConnection("lan"); setConnected(false); setConnectionFailure(""); setConnectionStatus("connecting"); go("authorize"); });
  }
  function disconnectConnection(next: ConnectionStatus = "disconnected") { if (measuring) { setMeasuring(null); setPerformance(previous => ({ ...previous, interrupted: true })); } setPersonalAuthorized(false); connectionRevision.current++; setConnected(false); setConnectionStatus(next); setConnectionFailure(""); }
  function openApp(id: string) { setSelectedApp(id); go("app-detail"); }
  function previewFeedback() {
    keyboard.hide();
    if (feedback.trim().length < 5) { setError("请至少填写 5 个字，描述问题和发生步骤。"); return; }
    setError(""); setSheet("feedback");
  }
  function saveFeedback() {
    const url = URL.createObjectURL(new Blob([feedbackReport], { type: "text/plain;charset=utf-8" }));
    const link = document.createElement("a");
    link.href = url; link.download = "QuietTV助手_问题反馈.txt"; link.click();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
    setSheet(null); setToast("已生成反馈文件，请保存在手机后自行分享");
  }
  function finishCheck(state: string) {
    if (checking === null) return;
    setChecks(previous => previous.map((value, index) => index === checking ? state : value));
    addRecord(`记录${checkNames[checking]}验证`, state, "info");
    closeHomeCheck();
  }

  const removedApps = apps.filter(item => item.source === "预装应用" && item.state === "removed" && item.handled === "removed");
  const disabledApps = apps.filter(item => item.state === "disabled" && item.handled === "disabled");
  const filteredApps = outcomeFilter === "removed" ? removedApps : outcomeFilter === "disabled" ? disabledApps : apps.filter(item => filter === "全部" || filter === item.source || filter === "已停用" && item.state === "disabled" || filter === "已处理" && item.state !== "installed");
  const visibleApps = filteredApps.filter(a=>(a.name + a.pkg).toLowerCase().includes(appQuery.trim().toLowerCase())).sort((a,b)=> appOrder==="大小" ? bytes(b.size)-bytes(a.size) : appOrder==="包名" ? a.pkg.localeCompare(b.pkg) : a.name.localeCompare(b.name,"zh-CN"));
  function openOutcomes(kind: "removed" | "disabled") {
    if (busy) return;
    keyboard.hide(); setFilter("已处理"); setOutcomeFilter(kind); setOutcomesFromHome(true); setTab("apps"); go("apps");
  }

  function homeAction() {
    if (homeInstalling) { setSheet("home-progress"); return; }
    if (connectionInProgress(status)) { go("authorize"); return; }
    if (!connected) { go("connect", connection === "remote"); return; }
    if (configured && !desktop) setDesktopChoice(true);
    setSheet(setupComplete ? "home-verify" : installed ? "home-result" : "home-plan");
  }

  function closeHomeCheck() {
    setChecking(null);
    setSheet("home-verify");
  }

  function closeHomeConnection() {
    pendingControl.current = null;
    const source = remoteReturn.current; remoteReturn.current = null;
    if (source) { setPage(source.page); setTab(source.tab); setHistory(source.history); }
    keyboard.hide(); setPairCode(""); setError(""); setConnectionSubmitted(false);
    if (!connectionInProgress(status)) setConnectionStatus(previous => previous === "searching" ? "disconnected" : previous);
    setSheet(null);
  }

  function connectionContent() {
    const hostError = connectionSubmitted && !validIp;
    const portError = (!!port || connectionSubmitted) && !validPort(port);
    const pairPortError = (!!pairPort || connectionSubmitted) && !validPort(pairPort);
    const pairCodeError = connectionSubmitted && !validPairCode;
    return <div className="qt-connection-compact">
      <p className="qt-target-caption">目标电视  {television?.name ?? "新电视"}</p>
      {(status === "interrupted" || status === "pending") && <Notice warning>{connectionView.hint}</Notice>}
      <div className="qt-segment" aria-label="查找设备方式">{["自动搜索", "IP 连接"].map(value => <button key={value} aria-pressed={connectionMode === value} onClick={() => { keyboard.hide(); setConnectionMode(value); setPairingRequired(false); setError(""); setConnectionSubmitted(false); if (!connected) setConnectionStatus("disconnected"); }}>{value}</button>)}</div>
      {connectionMode === "自动搜索" ? <>
        {discovering ? <SearchRadar /> : <>
          <div className="qt-group">{initialTelevisions.map(target => <Row key={target.id} icon={DesktopIcon} title={target.name} detail={`${target.host}:${target.port}`} onClick={() => connectDiscoveredTv(target)} />)}</div>
          <Primary onClick={() => { setDiscovering(true); setSearchAttempt(value => value + 1); }}>重新搜索</Primary>
        </>}
      </> : <>
        <label className="qt-field">电视 IP 地址
          <FieldInput aria-label="电视 IP 地址" aria-invalid={hostError || undefined} aria-describedby={hostError ? "tv-ip-error" : undefined}
            placeholder="输入电视显示的 IP" inputMode="decimal" value={ip} onChange={event => setIp(event.target.value)} onBlur={() => keyboard.hide()} />
          {hostError && <span className="qt-field-hint" id="tv-ip-error" role="alert">请输入电视显示的 IPv4 地址</span>}
        </label>
        <label className="qt-field">连接端口
          <FieldInput aria-label="连接端口" aria-invalid={portError || undefined} aria-describedby={portError ? "tv-port-error" : undefined}
            inputMode="numeric" value={port} onChange={event => setPort(event.target.value.replace(/\D/g, "").slice(0, 5))} onBlur={() => keyboard.hide()} />
          {portError && <span className="qt-field-hint" id="tv-port-error" role="alert">请输入 1～65535 的端口</span>}
        </label>
        <button className="qt-text-button" aria-expanded={pairingRequired} onClick={() => { keyboard.hide(); setPairingRequired(!pairingRequired); setError(""); }}>{pairingRequired ? "收起无线调试配对" : "电视要求输入配对码？"}</button>
        {pairingRequired && <>
          <label className="qt-field">配对端口
            <FieldInput aria-label="配对端口" aria-invalid={pairPortError || undefined} aria-describedby={pairPortError ? "tv-pair-port-error" : undefined}
              inputMode="numeric" value={pairPort} onChange={event => setPairPort(event.target.value.replace(/\D/g, "").slice(0, 5))} onBlur={() => keyboard.hide()} />
            {pairPortError && <span className="qt-field-hint" id="tv-pair-port-error" role="alert">请输入 1～65535 的端口</span>}
          </label>
          <label className="qt-field">六位配对码
            <FieldInput aria-label="六位配对码" aria-invalid={pairCodeError || undefined} aria-describedby={pairCodeError ? "tv-pair-code-error" : undefined}
              placeholder="输入电视上显示的配对码" inputMode="numeric" maxLength={6} value={pairCode} onChange={event => setPairCode(event.target.value.replace(/\D/g, ""))} onBlur={() => keyboard.hide()} />
            {pairCodeError && <span className="qt-field-hint" id="tv-pair-code-error" role="alert">请输入电视显示的六位配对码</span>}
          </label>
          <p className="qt-caption">配对端口与连接端口分别填写，以电视显示为准。</p>
        </>}
        <Primary onClick={submitConnection}>{pairingRequired ? "配对并连接" : "连接电视"}</Primary>
      </>}
      {error && <p className="qt-error" role="alert">{error}</p>}
      {(status === "failed" || !!error) && <button className="qt-text-button" onClick={() => openAdbGuide("enable")}>如何开启电视 ADB</button>}
    </div>;
  }

  function authorizationContent() {
    return <div className="qt-connection-compact"><ConnectionSummary status={status} method={connection} showMethod={false} />
      <p className="qt-caption">{connectionView.hint}</p>
      <Row title="目标电视" value={deviceName} />
      <Row title={connectViaRemote ? "目标电视" : "目标地址"} value={connectViaRemote ? deviceName : `${ip}:${port}`} />
      {error && <p className="qt-error" role="alert">{error}</p>}
      {(status === "failed" || !!error) && <button className="qt-text-button" onClick={() => openAdbGuide("enable")}>如何开启电视 ADB</button>}
      {status === "authorization" && <Primary onClick={completeConnection}>已在电视允许，继续连接</Primary>}
      <button className="qt-text-button" onClick={() => { disconnectConnection(pairingRequired && connectionInProgress(status) ? "pending" : "disconnected"); setPairCode(""); if (sheet === "home-authorize") closeHomeConnection(); else popPage(); setConnectViaRemote(false); }}>取消连接</button>
    </div>;
  }

  function personalPreview() {
    const saver = page === "personal-saver", greeting = page === "personal-greeting";
    const options = greeting ? greetingDraft : personal;
    const id = page === "personal-wallpaper" || saver ? personalCandidate : personal.wallpaper;
    const media = personalMedia.find(item => item.id === id) ?? initialPersonalMedia[0];
    const second = page === "personal-display" && personalSecond;
    const blur = saver ? 0 : second ? personal.secondBlur : personal.homeBlur;
    const brightness = saver ? 100 : second ? personal.secondBrightness : personal.homeBrightness;
    const fade = saver ? 600 : second ? personal.secondFade : personal.homeFade;
    const time = new Date().toLocaleTimeString("zh-CN", { hour: "2-digit", minute: "2-digit", hour12: false });
    return <section className="qt-personal-preview" aria-label="电视桌面预览">
      <div className="qt-personal-preview-label"><span>{saver ? "屏保预览" : second ? "第二屏预览" : "首页预览"}</span><span role="status" aria-live="polite">{!personalReady ? "仅预览" : personalSync === "sending" ? "正在同步" : personalSync === "synced" ? personalDirty ? "部分预览未应用" : "设置已读回" : personalSync === "interrupted" ? "待重新核对" : personalLive ? "调整后同步" : "待手动应用"}</span></div>
      <div className={`qt-personal-tv ${options.layout} ${saver ? "saver" : ""}`} key={`${personalFadeKey}-${saver}-${second}`} style={{ animationDuration: `${fade}ms` }}>
        <div className="qt-personal-backdrop" style={{ filter: `blur(${blur / 8}px) brightness(${brightness / 100})` }}>{media.video ? <video src={media.video} autoPlay loop muted={!personal.sound || saver} playsInline aria-label={media.name} /> : media.image ? <img src={media.image} alt="" /> : null}</div>
        <div className="qt-personal-shade" />
        {saver ? <div className="qt-saver-info">{personal.saverTime && <strong>{time}</strong>}{personal.saverWeather && <span>晴  23°</span>}</div> : second ? <div className="qt-personal-app-grid">{initialApps.slice(0, 8).map(item => <span key={item.id}><IconBox icon={item.icon} color={item.color} />{options.secondNames && <small>{item.name}</small>}</span>)}</div> : <>
          <div className="qt-personal-home-info">{options.greeting && <div className="qt-personal-greeting">{options.avatar && options.avatarImage && <img src={options.avatarImage} alt="首页头像" />}<span>{options.greetingText}</span></div>}{options.time && <strong>{time}</strong>}{options.date && <small>11月2日  星期一</small>}{options.weather && <small>晴  23°</small>}</div>
          <div className="qt-personal-shortcuts">{options.input && <DesktopIcon />}{options.network && <Link2Icon />}{options.settings && <GearIcon />}</div>
          {options.homeApps && <div className={`qt-personal-dock ${options.dock ? "with-bg" : ""}`}>{initialApps.slice(0, 4).map(item => <span key={item.id}><IconBox icon={item.icon} color={item.color} />{options.appTitles && <small>{item.name}</small>}</span>)}</div>}
        </>}
      </div>
    </section>;
  }
  function personalToggle(key: keyof PersonalSettings, title: string, detail?: string) {
    return <Row key={key} title={title} detail={detail}><button className="qt-switch" role="switch" aria-label={title} aria-checked={Boolean(personal[key])} onClick={() => changePersonal({ [key]: !personal[key] }, title)}><span /></button></Row>;
  }
  function personalRange(key: "homeBlur" | "homeBrightness" | "homeFade" | "secondBlur" | "secondBrightness" | "secondFade", title: string, min: number, max: number, step: number) {
    const value = personal[key], fade = key.endsWith("Fade");
    return <label className="qt-personal-range" key={key}><span>{title}<output>{fade ? `${(value / 1000).toFixed(1)} 秒` : `${value}%`}</output></span><input data-scroll-drag="ignore" type="range" aria-label={`${key.startsWith("home") ? "首页" : "第二屏"}${title}`} min={min} max={max} step={step} value={value} onChange={event => { changePersonal({ [key]: Number(event.target.value) }, title); if (fade) setPersonalFadeKey(previous => previous + 1); }} /></label>;
  }
  function personalApplyBar() {
    return <>
      {!personalReady && <Notice>{!connected ? "连接电视后可同步调整。当前仅在手机中预览。" : !installed ? "电视需安装支持个性化设置的 QuietTV。" : "连接已建立，在电视上确认设置访问后可同步。"}</Notice>}
      {personalSync === "interrupted" && <Notice warning>连接已中断。请重新核对电视设置，再决定是否应用当前预览。</Notice>}
      {personalDirty && <Primary disabled={!personalReady || personalSync === "sending"} onClick={applyPersonal}>{personalSync === "sending" ? "正在同步调整" : "应用当前预览"}</Primary>}
      {personalDirty && personalSync !== "sending" && <button className="qt-text-button" onClick={discardPersonal}>放弃未应用调整</button>}
    </>;
  }
  function personalLibrary(saver: boolean) {
    const candidate = personalMedia.find(item => item.id === personalCandidate) ?? initialPersonalMedia[0];
    const selected = saver ? personal.saverMedia : personal.wallpaper;
    const pool = personalMedia.filter(item => personalCategory === "video" ? item.kind === "video" : item.kind !== "video");
    return <>
      <div className="qt-segment" aria-label="壁纸类型">{(["image", "video"] as const).map(kind => <button key={kind} aria-pressed={personalCategory === kind} onClick={() => { setPersonalCategory(kind); const current = personalMedia.find(item => item.id === selected); const first = personalMedia.find(item => kind === "video" ? item.kind === "video" : item.kind !== "video"); setPersonalCandidate(current && (kind === "video" ? current.kind === "video" : current.kind !== "video") ? current.id : first?.id ?? "default"); }}>{kind === "image" ? "静态壁纸" : "动态壁纸"}</button>)}</div>
      {pool.length ? <Carousel className="qt-personal-media-rail" contentClassName="qt-personal-media-track" ariaLabel="电视壁纸资料库">{pool.map(item => <button className="qt-personal-media" key={item.id} aria-pressed={personalCandidate === item.id} onClick={() => setPersonalCandidate(item.id)}><span className="qt-personal-thumbnail">{item.image ? <img src={item.image} alt="" /> : item.video ? <video src={item.video} muted playsInline preload="metadata" /> : <MagicWandIcon />}{selected === item.id && <CheckCircledIcon className="qt-personal-media-check" />}</span><strong>{item.name}</strong><small>{item.id === selected ? saver ? "当前屏保" : "当前壁纸" : item.kind === "daily" ? "必应中国" : item.kind === "video" ? "视频" : ""}</small></button>)}</Carousel> : <div className="qt-empty compact"><VideoIcon /><h2>添加一段喜欢的视频</h2><p>从手机选择，核对电视格式后使用。</p></div>}
      <input ref={personalFile} className="qt-file-input" type="file" aria-label="选择手机壁纸文件" accept={personalCategory === "video" ? "video/*" : "image/*"} onChange={event => { importPersonalMedia(event.target.files?.[0]); event.target.value = ""; }} />
      <Primary secondary onClick={() => personalFile.current?.click()}><UploadIcon />从手机添加{personalCategory === "video" ? "视频" : "图片"}</Primary>
      <Primary disabled={!pool.length || selected === candidate.id} onClick={() => {
        selectPersonalMedia(candidate, saver);
      }}>{selected === candidate.id ? saver ? "当前屏保" : "当前壁纸" : saver ? "设为屏保" : "应用壁纸"}</Primary>
      {!saver && <><h2 className="qt-section-title">播放设置</h2><div className="qt-group"><Row title="轮播间隔" detail={personalCategory === "video" ? "至少两个视频" : "至少两张图片"} value={personal.rotation ? `${personal.rotation} 分钟` : "关闭"} /></div><Carousel className="qt-personal-choices" contentClassName="qt-personal-choice-track" ariaLabel="壁纸轮播间隔">{[0, 1, 5, 15, 30, 60].map(minutes => <button key={minutes} aria-pressed={personal.rotation === minutes} disabled={minutes !== 0 && personalMedia.filter(item => item.kind === personalCategory).length < 2} onClick={() => { const first = candidate.kind === personalCategory ? candidate : personalMedia.find(item => item.kind === personalCategory); changePersonal({ rotation: minutes, ...(personalCategory === "image" ? { staticRotation: minutes } : {}), ...(minutes && first ? { wallpaper: first.id, ...(personalCategory === "image" ? { staticWallpaper: first.id, staticRotation: minutes } : {}) } : {}) }, "壁纸轮播间隔"); }}>{minutes === 0 ? "关闭" : minutes === 60 ? "1 小时" : `${minutes} 分钟`}</button>)}</Carousel>{personalCategory === "video" && <div className="qt-group"><Row title="启用动态壁纸"><button className="qt-switch" role="switch" aria-label="启用动态壁纸" aria-checked={personalMedia.find(item => item.id === personal.wallpaper)?.kind === "video"} disabled={!pool.length} onClick={() => { if (personalMedia.find(item => item.id === personal.wallpaper)?.kind === "video") changePersonal({ wallpaper: personal.staticWallpaper, rotation: personal.staticRotation }, "关闭动态壁纸"); else selectPersonalMedia(candidate.kind === "video" ? candidate : pool[0]); }}><span /></button></Row>{personalToggle("sound", "壁纸声音")}</div>}</>}
      {candidate.kind !== "theme" && candidate.kind !== "daily" && <button className="qt-text-button danger-text" disabled={!personalReady} onClick={() => ask({ title: `移除「${candidate.name}」？`, detail: "仅移除此项电视壁纸资料，手机原文件保留。正在使用的视频回到之前的静态壁纸；图片按剩余轮播资料处理，屏保引用回到默认主题。", label: "移除这项壁纸", danger: true, action: () => {
        removePersonalMedia(candidate);
      } })}>移除所选壁纸</button>}
    </>;
  }

  function openControl(control:"remote-control"|"screenshot"|"input"|"power"|"mirror"|"recordings") {
    if (!connected) { pendingControl.current=control;go("connect");return; }
    if (control==="input"||control==="power"||control==="mirror"||control==="recordings") setSheet(control);else go(control);
  }
  function homeScreen() {
    const completed = connected && setupComplete && !homeInstalling && !homeInterrupted;
    return <div className="qt-home qt-install-home">
      <button className="qt-home-device" disabled={busy} onClick={() => setSheet("devices")}><h1>{television?.name ?? "你的电视"}</h1><ChevronRightIcon /></button>
      <div className="qt-home-meta"><ConnectionSummary status={status} method={connection}>{connected && <><span>{awake ? "亮屏" : "待机"}</span></>}</ConnectionSummary></div>
      {!connected && status === "failed" && connectionFailure && <p className="qt-error" role="alert">{connectionFailure}</p>}
      <div className="qt-control-grid">
        <button onClick={()=>connected ? setPowerStates(p=>({...p,[deviceId]:!awake})) : setSheet("power")}
          onContextMenu={e=>{e.preventDefault();setSheet("power");}}><StopIcon/>电源</button>
        <button onClick={()=>openControl("remote-control")}><MixerHorizontalIcon/>遥控器</button>
        <button onClick={()=>openControl("screenshot")}><CameraIcon/>截图</button>
        <button onClick={()=>openControl("input")}><FileTextIcon/>输入文字</button>
        <button onClick={()=>setSheet("mirror")}><DesktopIcon/>实时画面</button>
        <button onClick={()=>setSheet("recordings")}><CameraIcon/>录屏</button>
      </div>
      <button className="qt-text-button" onClick={()=>setSheet("power")}>电源选项</button>
      {!connected ? <Primary onClick={homeAction}>连接电视</Primary>
        : !installed ? <Primary onClick={homeAction}>安装 QuietTV</Primary>
        : <button className="qt-text-button" onClick={homeAction}>{completed?"查看验证结果":"安装结果与桌面配置"}</button>}
      {activeTelevision && completed && <section className="qt-outcomes" aria-label="优化成果">
        <div className="qt-title-line"><h2>优化成果</h2>{connected && <button className="qt-round-action" aria-label="核对优化成果" disabled={busy} onClick={() => setToast("当前用户的处理结果已核对")}><ReloadIcon /></button>}</div>
        <div className="qt-outcome-totals">
          <button disabled={busy} onClick={() => openOutcomes("removed")} aria-label={`预装已移除 ${removedApps.length} 个 查看对应名单`}><span className="qt-outcome-number"><strong>{removedApps.length}</strong><span>个</span><ChevronRightIcon /></span><span className="qt-outcome-caption">预装已移除</span></button>
          <button disabled={busy} onClick={() => openOutcomes("disabled")} aria-label={`已停用 ${disabledApps.length} 个 查看对应名单`}><span className="qt-outcome-number"><strong>{disabledApps.length}</strong><span>个</span><ChevronRightIcon /></span><span className="qt-outcome-caption">已停用</span></button>
        </div>
        {performanceTable()}<button className="qt-text-button" disabled={busy} onClick={openPerformance}>{performance.after ? "重新测量" : performance.baseline ? "测量处理后数据" : "采集处理前数据"}</button>{performance.after && <p className="qt-outcome-note">{performance.stale ? "上次测量后配置有变化，请重新测量" : "上次测量  " + new Date(performance.after.at).toLocaleTimeString("zh-CN", { hour: "2-digit", minute: "2-digit" })}</p>}
        {adObservationRows()}
      </section>}
    </div>;
  }

  function openAd(kind: "boot" | "menu") {
    if (!connected || busy || !activeTelevision || !setupComplete) return;
    keyboard.hide(); setAdKind(kind); setAdDraft(null); setAdTarget({ id: activeTelevision, revision: adRevision }); setSheet("ad-observation");
  }
  function adObservationRows() {
    const clear = adKinds.every(kind => adObservations[kind]?.result === "NOT_SEEN" && adObservations[kind]?.revision === adRevision);
    return <section className="qt-ad-observations" aria-label="本次观察"><h3>本次观察</h3>{adKinds.map(kind => {
      const o = adObservations[kind]; const old = o && o.at > 0 && o.revision !== adRevision;
      const label = adLabels[o?.result ?? "PENDING"];
      return <button key={kind} disabled={busy} onClick={() => openAd(kind)} aria-label={`${adTitles[kind]}  ${label}${old ? "  上次观察，需重新确认" : ""}`}>
        {clear && <CheckCircledIcon className="qt-ad-clear" aria-label={`${adTitles[kind]}  本次观察未出现`} />}
        <span><strong>{adTitles[kind]}</strong>{o && o.at > 0 && <small>{old ? "上次观察" : "本次观察"}  {new Date(o.at).toLocaleString("zh-CN", { month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit" })}</small>}</span>
        <span className={`qt-ad-result ${old ? "" : clear ? "clear" : o?.result === "SEEN" ? "seen" : ""}`}>{label}</span><ChevronRightIcon />
      </button>;
    })}</section>;
  }
  function openPerformance() {
    keyboard.hide(); setMeasurementReturn(sheet === "home-plan" || sheet === "package" ? sheet : null);
    setMeasurementConfirmed(false); setSheet("performance");
  }
  function closePerformance() {
    if (measuring) { setMeasuring(null); setPerformance(previous => ({ ...previous, interrupted: true })); }
    setSheet(measurementReturn); setMeasurementReturn(null);
  }
  function baselinePrompt() {
    return !performance.baseline && !performance.after && !baselineSkipped && <><p className="qt-outcome-note">处理前可先采集性能，跳过后无法补采过去的数据。当前配置将作为新基线。</p><button className="qt-text-button" disabled={busy || !connected} onClick={openPerformance}>采集处理前数据</button><button className="qt-text-button" disabled={busy} onClick={() => setBaselineSkipped(true)}>跳过测量</button></>;
  }
  function performanceTable() {
    const a = performance.baseline, b = performance.after;
    const comparable = a && b && a.scene === b.scene;
    return <div className="qt-performance"><h3>性能前后对比</h3><div className="qt-performance-row qt-outcome-note"><span /><span>处理前</span><span>处理后</span></div>{([ ["CPU 占用率", "cpu"], ["可用内存", "available"], ["桌面内存", "pss"] ] as const).map(([label,key]) => {
      const format = (sample?: PerfSample) => sample ? `${sample[key].toFixed(key === "cpu" ? 1 : 0)}${key === "cpu" ? "%" : " MB"}` : "未采集";
      const delta = a && b ? b[key] - a[key] : 0;
      return <div key={key}><div className="qt-performance-row"><span>{label}</span><span>{format(a)}</span><span>{format(b)}</span></div>{comparable && <p className={`qt-performance-delta ${delta === 0 ? "" : (key === "available" ? delta > 0 : delta < 0) ? "improved" : "worse"}`}>{delta === 0 ? "无变化" : `${delta > 0 ? "增加" : "减少"} ${Math.abs(delta).toFixed(1)} ${key === "cpu" ? "个百分点" : "MB"}`}</p>}</div>;
    })}<p className="qt-outcome-note">{!a ? "未采集处理前数据，不计算变化" : !b ? "处理前基线已保存，完成调整后再测量" : !comparable ? "条件不同，无法直接比较" : "变化表示本次测量差异，不代表单项操作的效果"}</p></div>;
  }

  function skillPanel(title: string) {
    const taskTarget = `${activeTelevision}:${title === "应用评估" ? currentApp.pkg : "home"}`;
    const task = skillTask?.target === taskTarget ? skillTask : null;
    const begin = (resume = false) => ask({ title: resume ? "继续本次研究" : `AI ${title}`, label: resume ? "核对现场并继续" : "开始本次研究",
      facts: [["目标电视", `${deviceName}  用户 0`], ["模型", model], ["联网检索", searchConfigured ? "已配置" : "未配置"]],
      detail: "最多十二轮模型请求，可能产生服务费用。写入仍通过当前步骤确认；可随时暂停。",
      valid: () => !live.current.homeInstalling && live.current.activeTelevision === activeTelevision && (title !== "应用评估" || live.current.selectedApp === selectedApp),
      action: () => setSkillTask({ title, target: taskTarget, phase: "waiting" }) });
    return <div className="qt-skill-task">
      {!aiConfigured ? <Notice>AI 为可选能力，可在我的页面配置模型。当前安装与管理流程无需 AI。</Notice> : <button className="qt-text-button" disabled={!connected || busy} onClick={() => begin()}>AI {title}</button>}
      {task && <><p className="qt-caption">{task.phase === "paused" ? "研究已暂停，进度与资料保留。" : "方案等待核对，实际安装与使用效果以操作记录为准。"}</p>
        <button className="qt-text-button" onClick={() => setSkillTask({ ...task, phase: "paused" })}>暂停 AI 研究</button>
        <button className="qt-text-button" disabled={!connected || busy} onClick={() => begin(true)}>核对并继续本次研究</button></>}
    </div>;
  }
  function content(view: Page = page): ReactNode {
    switch (view) {
      case "home": return homeScreen();
      case "personal": return <div className="qt-page-body qt-personal-page">
        <div className="qt-heading"><h1>桌面</h1></div>
        <div className="qt-group">{([["桌面显示","personal-display"],["壁纸","personal-wallpaper"],["菜单栏","personal-dock"],["第二屏","personal-second"],["屏保","personal-saver"],["快捷控制","personal-quick"],["图标与反馈","personal-icons"],["问候语与头像","personal-greeting"],["影视墙设置","personal-moviewall"],["图标库","personal-library"],["儿童模式","personal-child"]] as const).map(([title,id])=><Row title={title} key={id} onClick={()=>go(id)}/>)}</div>
        <div className="qt-group">{([["天气","tv-weather"],["信号源与开机","tv-inputs"],["备忘录","tv-memos"]] as const).map(([title,id])=><Row key={id} title={title} onClick={()=>go(id)}/>)}</div>
        {personalReady && personalPreview()}
        {!personalReady && <Primary onClick={() => !connected ? go("connect") : !installed ? root("home") : setSheet("personal-connect")}>{!connected ? "连接电视" : !installed ? "前往安装 QuietTV" : "授权同步设置"}</Primary>}
        {personalApplyBar()}
      </div>;
      case "personal-dock": case "personal-second": case "personal-quick": case "personal-icons": case "personal-library": case "personal-moviewall": {
        if(!connected) return <Primary onClick={()=>go("connect")}>连接电视</Primary>;
        if(page==="personal-second") return <div className="qt-page-body">{personalToggle("secondNames","显示应用名称")}{personalRange("secondBlur","背景模糊",0,100,5)}{personalApplyBar()}</div>;
        if(page==="personal-icons") return <div className="qt-page-body">{personalToggle("keySounds","按键音效")}<Row title="图标库" onClick={()=>go("personal-library")}/>{personalApplyBar()}</div>;
        const entries=page==="personal-quick"?["首页按钮","信号源","网络设置","音量","亮度"]:page==="personal-moviewall"?["显示影视墙"]:apps.filter(a=>a.state==="installed").map(a=>a.name);
        return <div className="qt-group">{entries.map(label=>{const id=[deviceId,page,label].join("/");return <Row key={id} title={label}><button className="qt-switch" aria-label={label} role="switch" aria-checked={!!desktopExtras[id]} onClick={()=>setDesktopExtras(v=>({...v,[id]:!v[id]}))}><span/></button></Row>;})}</div>;
      }
      case "personal-child": return <div className="qt-page-body qt-child-page">
        <Primary secondary={childData.linked} onClick={()=>requireConnection(()=>{setChildData({...childData,linked:true});setToast("儿童模式连接已核对");})}>{childData.linked?"重新核对儿童模式连接":"连接儿童模式"}</Primary>
        {childData.linked&&<><div className="qt-group"><Row title="儿童模式" detail="统一控制以下规则">{childToggle("儿童模式",childData.enabled,()=>setChildData({...childData,enabled:!childData.enabled}))}</Row></div>
        {!childData.verified&&<><FieldInput type="password" inputMode="numeric" value={childPin} maxLength={6} placeholder="家长密码（6 位数字）" aria-label="家长密码" onChange={e=>setChildPin(e.target.value)}/><Primary disabled={!/^\d{6}$/.test(childPin)} onClick={()=>{setChildData({...childData,verified:true});setChildPin("");}}>家长验证</Primary></>}
        <div className="qt-group"><Row title="正在观看" value="哔哩哔哩 TV"/><Row title="答题状态" value={childData.quizStatus}/></div><Primary disabled={!childData.enabled||!childData.verified} onClick={()=>setChildData({...childData,quizStatus:"电视正在答题"})}>立即答题</Primary>
        <h2 className="qt-section-title">应用使用规则</h2><div className="qt-group"><Row title="哔哩哔哩 TV"/><Row title="隐藏应用">{childToggle("隐藏应用",childData.hidden,()=>setChildData({...childData,hidden:!childData.hidden}))}</Row><Row title="锁定应用">{childToggle("锁定应用",childData.locked,()=>setChildData({...childData,locked:!childData.locked}))}</Row><Row title="使用时长" value={["不限制","单次限时","循环限时"][childData.mode]} onClick={()=>{setChildTime({mode:childData.mode,minutes:String(childData.minutes),days:childData.days});go("personal-child-time");}}/><Row title="定时答题">{childToggle("定时答题",childData.automatic,()=>setChildData({...childData,automatic:!childData.automatic}))}</Row></div>
        <h2 className="qt-section-title">统一设置</h2><div className="qt-group"><Row title="答题设置" value={`每 ${childData.interval} 分钟`} onClick={()=>{setChildDraft({interval:childData.interval,grade:childData.grade,subjects:childData.subjects,theme:childData.theme,topic:"全部知识点"});go("personal-child-quiz");}}/><Row title="休息屏保" value={["森林","云朵","星空"][childData.rest]} onClick={()=>go("personal-child-rest")}/><Row title="家长密码" value="已设置" onClick={()=>setChildData({...childData,verified:false})}/><Row title="计时服务" value="运行中"/></div></>}
      </div>;
      case "personal-child-quiz": return <div className="qt-page-body qt-child-page">
        <div className="qt-group qt-child-form"><h2>答题间隔</h2><div className="qt-child-grid">{[10,15,20].map(n=><button key={n} className={childDraft.interval===n?"active":""} onClick={()=>setChildDraft({...childDraft,interval:n})}>{n} 分钟</button>)}</div></div>
        <div className="qt-group qt-child-form"><h2>科目</h2><div className="qt-child-grid">{childSubjects.map(subject=><button key={subject} className={childDraft.subjects.includes(subject)?"active":""} onClick={()=>{const next=childDraft.subjects.includes(subject)?childDraft.subjects.filter(s=>s!==subject):[...childDraft.subjects,subject];if(next.length)setChildDraft({...childDraft,subjects:next});}}>{subject}</button>)}</div></div>
        {childDraft.subjects.some(s=>s!=="自定义出题")&&<div className="qt-group qt-child-form"><h2>年级</h2><div className="qt-child-grid">{["一年级","二年级","三年级","四年级","五年级","六年级"].map(grade=><button key={grade} className={childDraft.grade===grade?"active":""} onClick={()=>setChildDraft({...childDraft,grade})}>{grade}</button>)}</div><Row title="知识点（可选）" value="全部知识点"/></div>}
        {childDraft.subjects.includes("自定义出题")&&<div className="qt-group"><Row title="自定义题目" value={`已选 ${childData.selected.length} 题`} onClick={()=>{setChildSelected(childData.selected);go("personal-child-questions");}}/></div>}
        <div className="qt-group qt-child-form"><h2>电视插画</h2><Carousel className="qt-child-themes">{["auto",...childSubjects].map(theme=><button key={theme} className={childDraft.theme===theme?"active":""} onClick={()=>setChildDraft({...childDraft,theme})}>{theme==="auto"?"跟随科目":theme}</button>)}</Carousel><img className="qt-child-art" src={`/assets/child/${childSlugs[childSubjects.indexOf(childDraft.theme==="auto"?childDraft.subjects[0]:childDraft.theme)]}.svg`} alt="电视答题矢量插画"/></div>
        <Primary disabled={!childData.verified||(childDraft.subjects.length===1&&childDraft.subjects[0]==="自定义出题"&&!childData.selected.length)} onClick={()=>{setChildData({...childData,...childDraft});setToast("答题设置已保存");back();}}>保存</Primary>
      </div>;
      case "personal-child-questions": return <div className="qt-page-body qt-child-page">
        <button className="qt-text-button" onClick={()=>{setChildEditor({id:"",prompt:"",choices:["","","",""],answer:0});go("personal-child-editor");}}>新增题目</button>
        <div className="qt-group">{childData.questions.map(q=><div className="qt-child-question" key={q.id}><label><input type="checkbox" aria-label={`选择 ${q.prompt}`} checked={childSelected.includes(q.id)} onChange={()=>setChildSelected(childSelected.includes(q.id)?childSelected.filter(id=>id!==q.id):[...childSelected,q.id])}/><strong>{q.prompt}</strong></label><div><button onClick={()=>{setChildEditor({...q,choices:[...q.choices]});go("personal-child-editor");}}>编辑</button><button className="danger" onClick={()=>ask({title:"删除这道题目？",detail:q.prompt,label:"删除题目",danger:true,action:()=>{setChildData({...childData,questions:childData.questions.filter(v=>v.id!==q.id),selected:childData.selected.filter(id=>id!==q.id)});setChildSelected(childSelected.filter(id=>id!==q.id));}})}>删除</button></div></div>)}</div>
        {!childData.questions.length&&<Notice>添加题目后，勾选需要使用的题目。</Notice>}<Primary disabled={!childSelected.length} onClick={()=>{setChildData({...childData,selected:childSelected});back();}}>使用所选题目</Primary>
      </div>;
      case "personal-child-editor": return <div className="qt-page-body qt-child-page">
        <div className="qt-group qt-child-form"><h2>题目</h2><FieldTextarea aria-label="题目" value={childEditor.prompt} maxLength={160} placeholder="输入题目" onChange={e=>setChildEditor({...childEditor,prompt:e.target.value})}/></div>
        <div className="qt-group qt-child-form"><h2>单选项</h2><p>选中一项作为正确答案。</p>{childEditor.choices.map((option,i)=><label className="qt-child-option" key={i}><input type="radio" name="child-answer" aria-label={`${"ABCD"[i]} 为正确答案`} checked={childEditor.answer===i} onChange={()=>setChildEditor({...childEditor,answer:i})}/><span>{"ABCD"[i]}</span><FieldInput aria-label={`选项${"ABCD"[i]}`} maxLength={64} value={option} onChange={e=>setChildEditor({...childEditor,choices:childEditor.choices.map((v,n)=>n===i?e.target.value:v)})}/></label>)}</div>
        <Primary disabled={!childEditor.prompt.trim()||childEditor.choices.some(v=>!v.trim())||new Set(childEditor.choices.map(v=>v.trim())).size!==4} onClick={()=>{const q={...childEditor,id:childEditor.id||`custom-${Date.now()}`};setChildData({...childData,questions:childEditor.id?childData.questions.map(v=>v.id===q.id?q:v):[...childData.questions,q]});setToast("题目已保存");back();}}>保存题目</Primary>
      </div>;
      case "personal-child-time": return <div className="qt-page-body qt-child-page"><div className="qt-group qt-child-form"><h2>限时方式</h2><div className="qt-child-grid">{["不限制","单次限时","循环限时"].map((title,mode)=><button className={childTime.mode===mode?"active":""} key={title} onClick={()=>setChildTime({...childTime,mode})}>{title}</button>)}</div><label>使用分钟<FieldInput inputMode="numeric" aria-label="使用分钟" value={childTime.minutes} onChange={e=>setChildTime({...childTime,minutes:e.target.value.replace(/\D/g,"").slice(0,4)})}/></label></div>{childTime.mode===2&&<div className="qt-group qt-child-form"><h2>循环日期</h2><div className="qt-child-grid">{[["每天",127],["工作日",31],["周末",96]].map(([label,days])=><button key={label} className={childTime.days===days?"active":""} onClick={()=>setChildTime({...childTime,days:Number(days)})}>{label}</button>)}</div><div className="qt-child-grid">{["周一","周二","周三","周四","周五","周六","周日"].map((label,i)=><button key={label} className={childTime.days&(1<<i)?"active":""} onClick={()=>setChildTime({...childTime,days:childTime.days^(1<<i)})}>{label}</button>)}</div><p>所选日期每天重新计算可用时长。</p></div>}<Primary disabled={!childData.verified||!childTime.days||Number(childTime.minutes)<1||Number(childTime.minutes)>1440} onClick={()=>{setChildData({...childData,...childTime,minutes:Number(childTime.minutes)});back();}}>保存</Primary></div>;
      case "personal-child-rest": return <div className="qt-page-body qt-child-page">{["forest","cloud","space"].map((slug,i)=><button className={`qt-child-rest ${childData.rest===i?"active":""}`} key={slug} disabled={!childData.verified} onClick={()=>{setChildData({...childData,rest:i});back();}}><img src={`/assets/child/${slug}.webp`} alt={["森林","云朵","星空"][i]}/><strong>{["森林","云朵","星空"][i]}{childData.rest===i?"  ✓":""}</strong></button>)}</div>;
      case "personal-wallpaper": return <div className="qt-page-body qt-personal-page">
        {personalPreview()}{personalLibrary(false)}{personalApplyBar()}
      </div>;
      case "personal-saver": return <div className="qt-page-body qt-personal-page">
        {personalPreview()}
        <h2 className="qt-section-title first">自动进入屏保</h2><Carousel className="qt-personal-choices" contentClassName="qt-personal-choice-track" ariaLabel="自动进入屏保时间">{[0, 1, 5, 10, 15].map(minutes => <button key={minutes} aria-pressed={personal.saverWait === minutes} onClick={() => changePersonal({ saverWait: minutes }, "屏保等待时间")}>{minutes === 0 ? "关闭" : `${minutes} 分钟`}</button>)}</Carousel>
        <div className="qt-group">{personalToggle("saverTime", "屏保显示时间")}{personalToggle("saverWeather", "屏保显示天气")}</div>
        <h2 className="qt-section-title">屏保素材</h2>{personalLibrary(true)}{personalApplyBar()}
      </div>;
      case "personal-display": return <div className="qt-page-body qt-personal-page">
        {personalPreview()}
        <h2 className="qt-section-title first">布局方式</h2><div className="qt-segment" aria-label="桌面布局">{(["classic", "gallery"] as const).map(layout => <button key={layout} aria-pressed={personal.layout === layout} onClick={() => changePersonal({ layout }, "桌面布局")}>{layout === "classic" ? "经典布局" : "艺术画廊"}</button>)}</div>
        <h2 className="qt-section-title">首页信息</h2><div className="qt-group">{personalToggle("greeting", "显示问候语")}{personalToggle("time", "显示时间")}{personalToggle("date", "显示日期")}{personalToggle("weather", "显示天气")}<Row title="首页问候语" value={personal.greetingText || "未设置"} onClick={() => openPersonal("personal-greeting")} /></div>
        <h2 className="qt-section-title">应用显示</h2><div className="qt-group">{personalToggle("homeApps", "首屏应用")}{personalToggle("dock", "Dock 背景")}{personalToggle("appTitles", "首页应用标题")}{personalToggle("secondNames", "第二屏应用名称")}</div>
        <h2 className="qt-section-title">壁纸效果</h2><div className="qt-segment" aria-label="调整哪一屏">{[false, true].map(second => <button key={String(second)} aria-pressed={personalSecond === second} onClick={() => setPersonalSecond(second)}>{second ? "第二屏" : "首页"}</button>)}</div>
        <div className="qt-group qt-personal-ranges">{personalSecond ? <>{personalRange("secondBlur", "模糊度", 0, 100, 5)}{personalRange("secondBrightness", "亮度", 20, 100, 5)}{personalRange("secondFade", "淡入时间", 0, 1200, 100)}</> : <>{personalRange("homeBlur", "模糊度", 0, 100, 5)}{personalRange("homeBrightness", "亮度", 20, 100, 5)}{personalRange("homeFade", "淡入时间", 0, 1200, 100)}</>}</div>
        <h2 className="qt-section-title">右侧快捷按钮</h2><div className="qt-group">{personalToggle("input", "显示信号源")}{personalToggle("network", "显示网络")}{personalToggle("settings", "显示设置")}</div>
        <h2 className="qt-section-title">操作反馈</h2><div className="qt-group">{personalToggle("keySounds", "按键音")}</div>{personalApplyBar()}
      </div>;
      case "personal-greeting": return <div className="qt-page-body qt-personal-page">
        {personalPreview()}<div className="qt-group"><Row title="显示问候语"><button className="qt-switch" role="switch" aria-label="显示问候语" aria-checked={greetingDraft.greeting} onClick={() => setGreetingDraft(previous => ({ ...previous, greeting: !previous.greeting }))}><span /></button></Row></div>
        <label className="qt-field">首页显示的文字<FieldInput aria-label="首页问候语内容" aria-describedby="greeting-hint" value={greetingDraft.greetingText} placeholder="输入自定义问候语" onChange={event => setGreetingDraft(previous => ({ ...previous, greetingText: event.target.value }))} onBlur={() => keyboard.hide()} /><span className="qt-field-hint" id="greeting-hint">留空时按时段自动问候</span></label>
        <div className="qt-group"><Row title="显示头像"><button className="qt-switch" role="switch" aria-label="显示头像" aria-checked={greetingDraft.avatar} disabled={!greetingDraft.avatarImage} onClick={() => setGreetingDraft(previous => ({ ...previous, avatar: !previous.avatar }))}><span /></button></Row></div>
        <input ref={avatarFile} className="qt-file-input" type="file" accept="image/*" aria-label="选择首页头像" onChange={event => { const file = event.target.files?.[0]; if (!file) return; const url = URL.createObjectURL(file); personalObjectUrls.current.push(url); setGreetingDraft(previous => ({ ...previous, avatarImage: url, avatar: true })); event.target.value = ""; }} />
        <Primary secondary onClick={() => avatarFile.current?.click()}><ImageIcon />{greetingDraft.avatarImage ? "更换头像" : "添加头像"}</Primary>
        <Primary onClick={() => { keyboard.hide(); changePersonal({ greeting: greetingDraft.greeting, greetingText: greetingDraft.greetingText.replace(/[\r\n\t]/g, " ").trim(), avatar: greetingDraft.avatar, avatarImage: greetingDraft.avatarImage }, "首页问候语与头像"); popPage(); }}>保存问候语</Primary><button className="qt-text-button" onClick={back}>取消编辑</button>
      </div>;
      case "adb": return <div className="qt-page-body">
        <div className="qt-heading"><p>管理手机连接与电视调试通道。</p></div>
        <ConnectionSummary status={status} method={connection} /><div className="qt-info-table"><Row title={connected ? "连接地址" : "上次连接地址"} value={`${ip}:${port}`} /><Row title="网络 ADB 状态" value={connected ? "当前通道可用" : adbCloseResult === "pending" ? "关闭结果待确认" : adbCloseResult === "confirmed" ? "现场确认" : "未核实"} /></div>
        {!connected && adbCloseResult === "pending" && <Notice warning>通道已中断，不能据此确认 ADB 已关闭。请在电视端核对。</Notice>}
        <div className="qt-group">
          <Row icon={PlayIcon} title="开启电视 ADB" detail="首次开启需在电视端操作" onClick={() => openAdbGuide("enable")} />
          <Row icon={Link2Icon} title={connected ? "重新连接或配对" : "连接电视"} onClick={() => go("connect", connection === "remote")} />
        </div>
        <details className="qt-disclosure" open={diagnosticsOpen} onToggle={event => setDiagnosticsOpen(event.currentTarget.open)}><summary>连接诊断</summary>
          <div className="qt-info-table"><Row title="网络通道" value={connected ? "可达" : "未连接"} /><Row title="设备身份" detail="BRAVIA VH1  Android 12  用户 0" value={connected ? "已核对" : "上次读取"} /><Row title="ADB 授权" value={connected ? "可用" : "待确认"} /></div>
          <Primary secondary onClick={() => { addRecord("检查 ADB 连接", connected ? "握手与授权可用" : "通道不可达  电视开关状态仍需核对", "info"); setToast(connected ? "当前通道可用" : "连接不可用，请核对地址与电视授权"); }}>检查连接</Primary>
          {!connected && <Notice>连接失败不能单独判断电视已关机或 ADB 已关闭。</Notice>}
          <Row icon={StarIcon} title="让 AI 分析" onClick={() => { setAiQuestion("分析连接失败"); setAiPlan(true); go("ai"); }} />
        </details>
        <details className="qt-disclosure"><summary>桌面维护检查</summary>
          <button className="qt-text-button" disabled={!connected} onClick={() => setToast("此版本电视未提供桌面维护接口")}>核对电视维护接口</button>
          <Row icon={Link2Icon} title="ADB 保持" detail="需要电视端已认证的配置接口" value="未开放" />
        </details>
        <h2 className="qt-section-title">通道管理</h2><div className="qt-group">
          {connected && <Row icon={StopIcon} title="断开手机连接" detail="只结束会话，不关闭电视 ADB" onClick={() => requestDisconnect(() => { disconnectConnection(); setAdbCloseResult("idle"); addRecord("断开手机 ADB 会话", "仅断开本手机连接  未修改电视 ADB 开关", "info"); })} />}
          <Row icon={LockClosedIcon} title="关闭电视网络 ADB" detail="按机型能力选择远程或电视端关闭" onClick={() => go("adb-close")} />
        </div>
      </div>;
      case "adb-close": return <div className="qt-page-body">
        <div className="qt-heading"><p>关闭后，手机将失去这条管理通道。</p></div>
        <div className="qt-info-table"><Row title="当前连接" value={connected ? "已授权" : "未连接"} /><Row title="远程关闭能力" value={adbCapability === "supported" ? "已适配" : adbCapability === "unsupported" ? "此场景不支持" : "尚未核实"} />{!connected && adbCloseResult !== "idle" && <Row title="关闭结果" value={adbCloseResult === "pending" ? "待电视端确认" : "现场确认"} />}</div>
        <Notice warning>{adbCapability === "supported" ? "仅对已适配固件开放。再次开启通常需到电视上操作；Tailscale 在线也不能替代 ADB。" : "当前没有可用的远程关闭适配，请使用电视端的网络调试或无线调试开关。"}</Notice>
        <Primary danger disabled={!connected || adbCapability !== "supported"} onClick={requestAdbClose}>请求关闭网络 ADB</Primary>
        <Primary secondary onClick={() => openAdbGuide("disable")}>{!connected && adbCloseResult === "pending" ? "在电视上核对关闭结果" : "在电视上手动关闭"}</Primary>
        {!connected && adbCloseResult === "pending" && <Notice>请求已发送，连接已中断。结果保持待确认，不自动重试或显示成功。</Notice>}
      </div>;
      case "adb-guide": return <div className={`qt-page-body${adbGuideMode === "enable" ? " qt-adb-guide" : ""}`}>
        <div className="qt-heading"><h1>{adbGuideMode === "enable" ? "在电视上开启 ADB" : "在电视上关闭与核对"}</h1><p>{adbGuideMode === "enable" ? "选择电视品牌，使用实体遥控器操作。入口以型号和固件为准。" : "使用实体遥控器操作，入口以型号和固件为准。"}</p></div>
        {adbGuideMode === "enable" ? <>
          <Carousel className="qt-adb-brand-carousel" ariaLabel="电视品牌">
            <div className="qt-adb-brand-tabs" role="tablist" aria-label="电视品牌">
              {adbBrandGuides.map((guide, index) => <button key={guide.id} id={`adb-tab-${guide.id}`} role="tab" className="qt-filter" aria-selected={adbGuideBrand === index} aria-controls="adb-brand-panel" tabIndex={adbGuideBrand === index ? 0 : -1} onClick={() => setAdbGuideBrand(index)} onKeyDown={event => {
                if (!["ArrowLeft", "ArrowRight", "Home", "End"].includes(event.key)) return;
                event.preventDefault();
                const next = event.key === "Home" ? 0 : event.key === "End" ? adbBrandGuides.length - 1 : (index + (event.key === "ArrowRight" ? 1 : -1) + adbBrandGuides.length) % adbBrandGuides.length;
                setAdbGuideBrand(next);
                const target = event.currentTarget.parentElement?.querySelectorAll<HTMLButtonElement>('[role="tab"]')[next];
                target?.focus(); target?.scrollIntoView({ block: "nearest", inline: "nearest" });
              }}>{guide.brand}</button>)}
            </div>
          </Carousel>
          <section id="adb-brand-panel" role="tabpanel" aria-labelledby={`adb-tab-${adbGuide.id}`}>
            <h2 className="qt-adb-scope">{adbGuide.scope}</h2>
            <div className="qt-step-list">{adbGuide.steps.map(([title, detail], index) => <div key={title}><span className="qt-step-number">{index + 1}</span><div><strong>{title}</strong><small>{detail}</small></div></div>)}</div>
            <Notice>{adbGuide.note}</Notice>
          </section>
          <details className="qt-adb-disclosure"><summary>连接与授权</summary><div className="qt-step-list">{adbConnectionSteps.map(([title, detail], index) => <div key={title}><span className="qt-step-number">{index + 1}</span><div><strong>{title}</strong><small>{detail}</small></div></div>)}</div><Notice>首次开启需在电视端操作，手机不能仅凭 IP 远程打开 ADB。</Notice></details>
        </> : <div className="qt-step-list">{[
          ["进入电视调试设置", "请使用实体遥控器，已关闭的 ADB 无法用于再次开启自身。"],
          ["关闭网络调试通道", "按实际固件关闭网络调试或无线调试；如需停用 USB 调试，须另行关闭。"],
          ["核对电视显示的开关", "连接超时或手机断连不能单独作为已关闭的证据；撤销调试授权是另一项操作。"],
        ].map(([title, detail], index) => <div key={title}><span className="qt-step-number">{index + 1}</span><div><strong>{title}</strong><small>{detail}</small></div></div>)}</div>}
        {adbGuideMode === "disable" && <Notice>请在电视上核对调试开关，再记录现场确认结果。</Notice>}
        {adbGuideMode === "enable" ? <Primary onClick={() => go("connect", connectViaRemote)}>已在电视开启，去连接</Primary> : <Primary onClick={() => { disconnectConnection(); setKeepAdb(false); setAdbCloseResult("confirmed"); addRecord("现场确认网络 ADB 关闭", "用户在电视端确认  非手机自动读回", "info"); go("adb"); }}>记录电视已关闭</Primary>}
      </div>;
      case "connect": return <div className="qt-page-body">{connectionContent()}</div>;
      case "authorize": return <div className="qt-page-body">{authorizationContent()}</div>;
      case "device": return <div className="qt-page-body">
        <div className="qt-device-summary"><IconBox icon={DesktopIcon} /><h1>客厅索尼电视</h1></div><ConnectionSummary status={status} method={connection} />
        <div className="qt-info-table"><Row title="型号" value="KD-65X9000H" /><Row title="系统" value="Android 12  API 31" /><Row title="局域网地址" value={`${ip}:${port}`} /><Row title="可用空间" value="3.2 GB / 4.4 GB" /><Row title="当前桌面" value={desktop ? "QuietTV" : "索尼当贝桌面"} /></div>
        <details className="qt-disclosure"><summary>详细信息</summary><div className="qt-info-table"><Row title="设备标识" value="BRAVIA VH1" /><Row title="固件" value="STT2.230505.001.S137" /><Row title="安卓用户" value="当前用户 0" /><Row title="系统架构" value="armeabi-v7a" /><Row title="网络接入" value="有线以太网" /><Row title="物理面板" value="3840 × 2160" /><Row title="应用界面" value="1920 × 1080" /></div></details>
        <Primary onClick={openHomeTask}>{homeInterrupted ? "核对安装任务" : configured && !desktop ? "设为默认桌面" : setupComplete ? "查看设置结果" : configured ? "查看使用验证" : installed ? "查看安装结果" : "安装 QuietTV"}</Primary>
      </div>;
      case "apps": return <div className="qt-page-body">
        {outcomesFromHome && <button className="qt-text-button qt-outcome-back" onClick={back}>返回电视</button>}
        <div className="qt-title-line qt-app-list-heading"><div><h1>电视应用</h1><p>{outcomeFilter ? "当前用户 0  已核实处理名单" : connected ? `${apps.filter(item => item.state !== "removed").length} 个应用  当前用户 0` : "连接后读取当前用户的应用"}</p></div><div className="qt-app-list-actions">
          <button className="qt-round-action" aria-label={outcomeFilter ? "核对处理名单" : "读取应用列表"} disabled={!connected || busy} onClick={() => setToast(outcomeFilter ? "当前用户的处理结果已核对" : "应用列表已更新")}><ReloadIcon /></button>
          <button className="qt-round-action" aria-label="安装应用" onClick={() => requireConnection(() => setSheet("package"))}><PlusIcon /></button>
        </div></div>
        {!outcomeFilter && <FieldInput aria-label="搜索应用" disabled={!connected} value={appQuery}
          placeholder={connected ? "搜索应用或包名" : "连接电视后可搜索"} onChange={e=>setAppQuery(e.target.value)} onBlur={()=>keyboard.hide()}/>}
        <ChoiceMenu label="筛选" value={filter} options={["全部","用户应用","预装应用","已停用","已处理"]} change={v=>{setFilter(v);setOutcomeFilter(null);}}/>
        <ChoiceMenu label="排序" value={appOrder} options={["名称","大小","包名"]} change={setAppOrder}/>
        {outcomeFilter && <div className="qt-outcome-filter"><p>{outcomeFilter === "removed" ? "已移除预装" : "已停用"}  {visibleApps.length} 个{!connected && "  上次核对"}</p><button className="qt-text-button" onClick={() => setOutcomeFilter(null)}>查看全部已处理</button></div>}
        {!connected && !outcomeFilter ? <><Primary onClick={() => go("connect")}>连接电视</Primary></> : <>
          {!connected && <><Notice>当前显示缓存名单，连接后核对应用状态。</Notice><button className="qt-text-button" onClick={() => go("connect")}>连接电视</button></>}
          <div className="qt-app-list">{visibleApps.map(item => <div className="qt-app-action-row" key={item.id}><Row icon={item.icon} title={item.name} detail={outcomeFilter ? `${item.source}  版本 ${item.version}` : `版本  ${item.version}  ${item.size}`} value={item.state === "disabled" ? "已停用" : item.state === "removed" ? "已移除" : item.protected ? "受保护" : item.unknown ? "只读" : ""} onClick={() => openApp(item.id)} />{connected && <button aria-label={item.name+"的更多操作"} onClick={()=>{setSelectedApp(item.id);setSheet("app-menu");}}>更多</button>}</div>)}
          {visibleApps.length === 0 && <div className="qt-empty"><ArchiveIcon /><h2>{outcomeFilter ? `暂无${outcomeFilter === "removed" ? "已移除预装" : "已停用"}应用` : "此分类下暂无应用"}</h2><p>{outcomeFilter ? "仅统计本助手处理且仍生效的结果。" : "切换分类，查看其他应用。"}</p>{!outcomeFilter && <button className="qt-text-button" onClick={() => setFilter("全部")}>查看全部应用</button>}</div>}</div>
          {!outcomeFilter && <Notice>预装来源与可处理资格分别判断，未知系统包保持只读。</Notice>}
        </>}
      </div>;

      case "app-detail": return <div className="qt-page-body"><div className="qt-device-summary"><IconBox icon={currentApp.icon} color={currentApp.color} /><h1>{currentApp.name}</h1><p className="qt-package-name">{currentApp.pkg}</p></div><div className="qt-info-table"><Row title="应用来源" value={currentApp.source} /><Row title="当前用户状态" value={currentApp.state === "installed" ? "已安装并启用" : currentApp.state === "disabled" ? "已停用" : "当前用户已移除"} /></div>
        {currentApp.protected || currentApp.unknown ? <><Notice warning>{currentApp.id === "desktop" ? "原桌面通过专用恢复流程处理，不在应用列表直接停用或卸载。" : currentApp.id === "quiettv" ? "QuietTV 的桌面接管与恢复通过专用流程管理。" : "该组件的依赖或用途尚未确认，保持只读。"}</Notice>{currentApp.id === "desktop" && <Primary secondary onClick={() => go("restore")}>进入桌面恢复流程</Primary>}{currentApp.id === "quiettv" && <Primary secondary onClick={openHomeTask}>{configured && !desktop ? "设为默认桌面" : setupComplete ? "查看设置结果" : configured ? "查看使用验证" : "查看安装结果"}</Primary>}</> : <div className="qt-action-stack">
          {currentApp.state === "installed" && <><Primary secondary onClick={() => requireConnection(() => setToast("已打开应用，请在电视上观察"))}>在电视上打开</Primary><Primary secondary onClick={() => requireConnection(() => ask({ title: `停用${currentApp.name}？`, detail: "保留应用数据，可按记录恢复启用状态。", label: "确认停用", action: () => updateApp("disabled", "停用应用") }))}>停用应用</Primary><Primary secondary onClick={() => requireConnection(() => ask({ title: `移除${currentApp.name}？`, detail: currentApp.source === "用户应用" ? "移除当前用户的应用及数据。APK 副本不能恢复账号与进度。" : "仅移除当前用户安装，系统安装包保留。", label: currentApp.source === "用户应用" ? "确认卸载" : "仅当前用户移除", danger: true, action: () => updateApp("removed", currentApp.source === "用户应用" ? "卸载用户应用" : "移除预装应用") }))} danger>{currentApp.source === "用户应用" ? "卸载应用" : "从当前用户移除"}</Primary></>}
          {currentApp.state === "disabled" && <Primary onClick={() => requireConnection(() => restoreApp(currentApp.id))}>恢复原启用状态</Primary>}
          {currentApp.state === "removed" && (currentApp.source === "预装应用" ? <><Notice>可从系统保留包恢复安装。已删除的数据不在恢复范围内。</Notice><Primary onClick={() => requireConnection(() => restoreApp(currentApp.id))}>恢复当前用户安装</Primary></> : <><Notice warning>重新安装不会找回卸载前的数据。</Notice><Primary disabled={!currentApp.exported} onClick={() => requireConnection(() => { restoreApp(currentApp.id); setToast("已从 APK 副本重新安装，原应用数据未恢复"); })}>{currentApp.exported ? "从 APK 副本重新安装" : "没有已保存的 APK 副本"}</Primary><Primary secondary onClick={() => setSheet("package")}>选择安装包重新安装</Primary></>)}
          {baselinePrompt()}{currentApp.state !== "removed" && <Row icon={DownloadIcon} title="导出 APK 副本" detail={currentApp.exported ? "手机安装包中已有副本" : "仅安装包，不含账号、进度或私有数据"} onClick={() => requireConnection(() => { setApps(previous => previous.map(item => item.id === selectedApp ? { ...item, exported: true } : item)); setTransfers(previous => [`${currentApp.name}.apk  已导出到手机`, ...previous]); addRecord("导出 APK", `${currentApp.name}  不包含应用数据`, "info"); setToast("已保存 APK 副本，不包含应用数据"); })} />}
        </div>}
        {skillPanel("应用评估")}<Row icon={StarIcon} title="询问这个应用" detail="AI 解释用途、影响与恢复条件" onClick={() => { setAiQuestion(`${currentApp.name}可以停用吗？`); setAiPlan(true); go("ai"); }} /></div>;
      case "files": return <div className="qt-page-body">
        <div className="qt-title-line"><ChoiceMenu label="排序" value={fileOrder} options={["名称","大小","时间"]} change={setFileOrder}/><button type="button" className="qt-title-action" onClick={() => go("file-transfers")}>传输记录</button></div>
        <nav className="qt-path qt-breadcrumbs" aria-label="当前电视目录路径">
          {[{ name: "电视根目录", path: "/" }, ...directoryParts.map((name, i) => ({ name, path: `/${directoryParts.slice(0, i + 1).join("/")}` }))].map((crumb, i) => <span key={crumb.path}>{i > 0 && <span aria-hidden="true">/</span>}<button type="button" aria-current={crumb.path === fileDirectory ? "location" : undefined} disabled={!connected} onClick={() => browseDirectory(crumb.path)}>{crumb.name}</button></span>)}
        </nav>
        {connected && parentDirectory && <Row icon={ArrowUpIcon} title="返回上一级" detail={parentDirectory} onClick={() => browseDirectory(parentDirectory)} />}
        {fileBrowseError && <Notice warning>{fileBrowseError}</Notice>}
        {!connected ? <div className="qt-empty"><img className="qt-empty-connection" src="/assets/qt-empty-connection.webp" alt="" /><h2>电视未连接</h2><p>连接后查看电视文件。</p></div> : <><div className="qt-file-list">{visibleFiles.map(item => <Row key={item.id} icon={item.kind === "folder" ? ArchiveIcon : item.kind === "image" ? ImageIcon : item.kind === "apk" ? BoxIcon : FileTextIcon} title={item.name} detail={item.size} onClick={() => { if (item.kind === "folder") browseDirectory(tvFilePath(item)); else { setSelectedFile(item.id); go("file-detail"); } }} />)}</div>
        {!visibleFiles.length && <p className="qt-caption">此目录下暂无文件</p>}</>}
        {!connected ? <Primary onClick={() => go("connect")}>连接电视</Primary> : <Primary onClick={() => requireConnection(() => setSheet("send"))}><UploadIcon />发到电视</Primary>}
        {fileDirectory !== "/sdcard/Download" && <p className="qt-caption">文件发送至 /sdcard/Download</p>}
        <Notice>文件传输完成与 APK 安装完成分别显示。</Notice>
      </div>;
      case "file-transfers": return <div className="qt-page-body"><div className="qt-heading"><h1>传输记录</h1></div>{transfers.length ? transfers.map((value, index) => <Row key={index} icon={CheckCircledIcon} title={value} detail="已完成传输，可在目标设备查看" />) : <p className="qt-caption">还没有传输任务</p>}</div>;
      case "file-detail": return currentFile ? <div className="qt-page-body">{currentFile.kind === "image" ? <img className="qt-file-preview" src="/assets/quiettv/tv-coast.png" alt="海岸壁纸预览" /> : <div className="qt-big-icon"><FileIcon /></div>}<div className="qt-heading"><h1 className="qt-file-name">{currentFile.name}</h1><p>{currentFile.size}</p></div><Row title="位置" detail={tvFilePath(currentFile)} />{currentFile.parent !== "/sdcard/Download" ? <Notice>此位置仅支持浏览和查看文件信息。</Notice> : <><Primary onClick={() => requireConnection(() => { setTransfers(previous => [`${currentFile.name}  已保存到手机`, ...previous]); setToast("已保存到手机"); })}><DownloadIcon />保存到手机</Primary>{currentFile.kind === "apk" && <Primary secondary onClick={() => requireConnection(() => setSheet("package"))}>查看安装计划</Primary>}<Primary secondary danger onClick={() => requireConnection(() => ask({ title: "删除这个文件？", detail: "删除后无法恢复。", label: "删除文件", cancel: "保留文件", danger: true, action: () => { setFiles(previous => previous.filter(item => item.id !== currentFile.id)); addRecord("单文件删除", currentFile.name, "info"); back(); setToast("文件已移除"); } }))}><TrashIcon />删除此文件</Primary></>}</div> : <div className="qt-page-body"><Notice>此文件已移除。</Notice><Primary onClick={() => back()}>返回文件列表</Primary></div>;
      case "tools": return <div className="qt-page-body"><div className="qt-heading"><h1>我的</h1></div><div className="qt-group">
        {([["文件","files",ArchiveIcon],["设备信息","device",DesktopIcon],["备份与恢复","tv-backup",FileTextIcon],["恢复中心","recovery",ResetIcon],["ADB 与桌面守护","adb",GearIcon],["Tailscale 组网","remote",Link2Icon],["电视更新与诊断","tv-update",ReloadIcon],["操作记录","records",ActivityLogIcon]] as const)
          .map(([label,id,icon])=><Row key={id} icon={icon} title={label} onClick={()=>go(id)} value={id==="records"?records.length+" 条":undefined}/>)}</div>
        <div className="qt-group qt-preferences"><Row title="桌面小组件" icon={GridIcon} onClick={()=>setSheet("widget")}/>{([["外观","appearance",SunIcon],["AI 助手","ai",StarIcon],["助手版本更新","updates",ReloadIcon],["关于","about",InfoCircledIcon],["帮助反馈","help",FileTextIcon]] as const)
          .map(([label,id,icon])=><Row key={id} title={label} icon={icon} onClick={()=>go(id)}/>)}</div></div>;
      case "appearance": return <div className="qt-page-body qt-group">{(["system","light","dark"] as const).map((mode,i)=><Row key={mode} title={["跟随系统","浅色","深色"][i]} value={appearance===mode?"已选":undefined} onClick={()=>setAppearance(mode)}/>)}</div>;
      case "tv-memos": return <div className="qt-page-body"><Primary onClick={()=>requireConnection(()=>{setTextDraft("");setSheet("memo");})}>新建备忘录</Primary><h2 className="qt-section-title">备忘录列表</h2>{(notes[deviceId]||[]).length?(notes[deviceId]||[]).map((text,i)=><Row key={i} title={text}/>):<p>暂无备忘录</p>}</div>;
      case "tv-weather": case "tv-inputs": case "tv-backup": case "tv-update": return <div className="qt-page-body">{!connected?<Primary onClick={()=>go("connect")}>连接电视</Primary>:<div className="qt-group">
        {page==="tv-weather"?<><Row title="当前位置" value="自动定位"/><Row title="天气来源" value="自动"/></>:page==="tv-inputs"?<><Row title="默认信号源" value="电视"/><Row title="开机去向" value="QuietTV 首页"/></>:page==="tv-backup"?<Primary onClick={()=>{addRecord("创建桌面备份","当前桌面配置已保存","desktop");setToast("备份已保存");}}>创建备份</Primary>:<Primary onClick={()=>setToast("已检查电视更新")}>检查更新</Primary>}
      </div>}</div>;
      case "recovery": return <div className="qt-page-body"><div className="qt-heading"><h1>每次改变，都有来路</h1><p>只恢复有记录、且与当前设备匹配的状态。</p></div><Row icon={HomeIcon} title="恢复原桌面" detail={configured ? "已保存：索尼当贝桌面与守护状态" : "尚无已应用的桌面配置"} onClick={() => go("restore")} /><h2 className="qt-section-title">应用恢复</h2>{apps.filter(item => item.state !== "installed").map(item => <Row key={item.id} icon={item.icon} title={item.name} detail={item.state === "disabled" ? "可恢复原启用状态" : item.source === "预装应用" ? "系统保留包可恢复安装" : "需重新安装，数据不可恢复"} value="查看" onClick={() => openApp(item.id)} />)}{apps.every(item => item.state === "installed") && <div className="qt-empty compact"><ArchiveIcon /><h2>暂时没有待恢复应用</h2><p>停用或移除后的记录会出现在这里。</p></div>}<Row icon={FileTextIcon} title="查看完整操作记录" value={`${records.length} 条`} onClick={() => go("records")} /><Notice>APK 副本、配置记录与应用私有数据备份各不相同。</Notice></div>;
      case "restore": return <div className="qt-page-body"><div className="qt-heading"><h1>回到熟悉的桌面</h1><p>客厅索尼电视  当前用户 0</p></div><div className="qt-info-table"><Row title="恢复目标" value="索尼当贝桌面" /><Row title="原状态记录" value={configured ? "本次配置基线" : "尚无可恢复记录"} /><Row title="QuietTV 安装" value="保留" /></div><div className="qt-check-list">{["核对原桌面组件仍然可用", "暂停 QuietTV 兼容接管", "恢复桌面选择并读回", "请用户确认实体 HOME 结果"].map(value => <div key={value}><CheckCircledIcon /><span>{value}</span></div>)}</div><Notice warning>不会卸载 QuietTV、清空应用数据或恢复出厂。无记录时不猜测原值。</Notice><Primary disabled={!configured} onClick={() => requireConnection(() => ask({ title: "恢复原默认桌面？", facts: [["目标电视", `${deviceName}  用户 0`], ["恢复目标", "索尼当贝桌面"]], detail: "恢复原桌面并暂停兼容接管，QuietTV 与其他应用保留。", label: "恢复桌面", cancel: "暂不更改", icon: HomeIcon, action: () => { setDesktop(false); setGuard(false); setConfigured(false); setChecks(checkNames.map(() => "待验证")); setRecords(previous => previous.map(item => item.kind === "desktop" ? { ...item, restored: true } : item)); addRecord("恢复原桌面", "索尼当贝桌面已恢复  实体 HOME 仍待确认", "info"); go("restored"); } }))}>恢复原桌面</Primary></div>;
      case "restored": return <div className="qt-page-body"><div className="qt-big-icon green"><CheckCircledIcon /></div><div className="qt-heading"><h1>原桌面已恢复</h1><p>QuietTV 仍保留在电视中，兼容接管已暂停。</p></div><Row title="默认桌面" value="索尼当贝桌面" /><Row title="兼容接管" value="已暂停" /><Row title="实体 HOME" value="待确认" /><Notice>真实使用时，还需按实体 HOME 并观察电视画面。</Notice><Primary onClick={() => { addRecord("确认原桌面 HOME", "用户已在电视上确认实体 HOME 正常", "info"); setToast("原桌面 HOME 结果已记录"); root("home"); }}>记录 HOME 正常</Primary><Primary secondary onClick={() => go("records")}>查看恢复记录</Primary></div>;
      case "remote": return <div className="qt-page-body qt-network-page">
        <div className="qt-heading"><h1>Tailscale 组网</h1><p>手机与电视内置连接，在外也能管理家里的电视。</p></div>
        <section className="qt-network-intro"><img src="/assets/quiettv/tailscale.svg" alt="" /><div><strong>两端内置，无需另装</strong><p>在助手与电视 QuietTV 中开启，扫码完成绑定。</p></div></section>
        <h2 className="qt-section-title">设置远程访问</h2>
        <div className="qt-group">
          <Row icon={LockClosedIcon} title="开启远程访问" detail="登录你的 Tailscale 私有网络" value={remoteSignedIn ? "已登录" : "待开启"} onClick={() => remoteSignedIn ? setToast("已登录我的私有网络") : go("remote-login")} />
          <Row icon={CameraIcon} title="扫码绑定电视" detail="在电视 QuietTV 中打开远程访问" value={remoteBound ? "已绑定" : "待绑定"} onClick={remoteSignedIn ? () => { setRemoteEnabled(true); go("remote-bind"); } : undefined} />
          <Row icon={DesktopIcon} title="完成管理授权" detail="在电视上允许此手机进行 ADB 调试" value={remoteAdbAuthorized ? "已保存授权" : "待授权"} onClick={remoteReady ? startRemoteConnection : undefined} />
          <Row icon={CheckCircledIcon} title="检查远程连接" detail="切换移动网络后核对连接" value={remoteCheck === "done" ? "已检查" : "待检查"} onClick={remoteReady ? () => go("remote-check") : undefined} />
        </div>
        <Primary onClick={() => { if (!remoteSignedIn) go("remote-login"); else if (!remoteBound) { setRemoteEnabled(true); go("remote-bind"); } else go("remote-status"); }}>{!remoteSignedIn ? "开启远程访问" : !remoteBound ? "扫码绑定电视" : "查看远程状态"}</Primary>
        <Notice>首次设置请在电视旁完成。电视需要先安装支持远程访问的 QuietTV。</Notice>
        {remoteSignedIn && <button className="qt-text-button" onClick={() => go("connect")}>使用局域网连接电视</button>}
      </div>;
      case "remote-login": return <div className="qt-page-body">
        <div className="qt-big-icon"><LockClosedIcon /></div>
        <div className="qt-heading"><h1>登录私有网络</h1><p>使用你的 Tailscale 账号，为手机助手开启加密连接。</p></div>
        <div className="qt-group"><Row title="登录对象" value="QuietTV 手机助手" /><Row title="授权方式" value="浏览器登录" /><Row title="连接范围" value="本助手的远程管理" /></div>
        <Notice>在浏览器完成登录后返回助手。电视入网与 ADB 管理授权会分别确认。</Notice>
        <Primary onClick={() => { setRemoteSignedIn(true); setRemoteEnabled(true); addRecord("开启内置远程访问", "手机节点已登录  电视尚待绑定", "info"); go("remote-bind"); }}>已完成登录，继续</Primary>
        <Primary secondary onClick={back}>稍后设置</Primary>
      </div>;
      case "remote-bind": return <div className="qt-page-body qt-network-page">
        <div className="qt-heading"><h1>扫码绑定电视</h1><p>在电视 QuietTV 中打开“设置 → 远程访问”，显示二维码。</p></div>
        {!remoteScanned ? <>
          <div className="qt-scan-window"><div className="qt-scan-target"><CameraIcon /><span>将电视二维码放入框内</span></div><p>仅识别 QuietTV 的远程绑定信息</p></div>
          <Primary disabled={!remoteSignedIn || !remoteEnabled} onClick={() => setRemoteScanned(true)}><CameraIcon />读取电视二维码</Primary>
          <Notice>电视尚未安装 QuietTV？先在局域网完成安装，再设置远程访问。</Notice>
        </> : <>
          <section className="qt-network-device"><IconBox icon={DesktopIcon} /><h2>客厅索尼电视</h2><p>Sony KD-65X9000H</p><span className="qt-binding-code">482 619</span><small>请与电视显示的核对码一致</small></section>
          <div className="qt-group"><Row title="私有网络" value="我的私有网络" /><Row title="电视入网" value={remoteTvAuthorized ? "已授权" : "待授权"} /><Row title="助手绑定" value={remoteBound ? "已绑定" : "待确认"} /></div>
          <Primary onClick={() => { if (!remoteTvAuthorized) { go("remote-tv-auth"); return; } setRemoteBound(true); addRecord("绑定客厅索尼电视", "电视节点与设备已核对  管理连接待确认", "info"); go("remote-status"); }}>{remoteTvAuthorized ? "确认设备并绑定" : "授权电视加入网络"}</Primary>
          <button className="qt-text-button" onClick={() => { setRemoteScanned(false); setError(""); }}>不是这台电视？重新扫描</button>
          <Notice>入网授权与手机绑定分别确认，绑定后仍需完成管理授权。</Notice>
        </>}
      </div>;
      case "remote-tv-auth": return <div className="qt-page-body">
        <div className="qt-big-icon"><Link2Icon /></div><div className="qt-heading"><h1>授权电视入网</h1><p>在浏览器确认这台电视加入你的私有网络，再返回核对绑定。</p></div>
        <div className="qt-group"><Row title="设备" value="客厅索尼电视" /><Row title="电视节点" value="quiettv-living-room" /><Row title="加入网络" value="我的私有网络" /></div>
        <Notice>如网络要求设备审批，请先完成审批。这一步不会授予 ADB 管理权限。</Notice>
        <Primary onClick={() => { setRemoteTvAuthorized(true); addRecord("确认电视入网授权", "电视节点已加入网络  应用绑定待确认", "info"); back(); }}>已完成入网授权</Primary>
        <Primary secondary onClick={back}>取消授权</Primary>
      </div>;
      case "remote-status": return <div className="qt-page-body qt-network-page">
        <div className="qt-heading"><h1>远程访问</h1><p>{remoteBound ? deviceName : "绑定电视后开始远程管理"}</p></div>
        <div className="qt-group"><Row icon={Link2Icon} title="远程访问" detail={remoteEnabled ? "使用内置加密通道" : "已暂停，绑定与授权保留"}><button className="qt-switch" role="switch" aria-label="远程访问" aria-checked={remoteEnabled} onClick={() => remoteEnabled ? pauseRemote() : setRemoteEnabled(true)}><span /></button></Row></div>
        <h2 className="qt-section-title">连接状态</h2><ConnectionSummary status={status} method={connection} />
        <div className="qt-group"><Row title="手机登录" value={remoteSignedIn ? "已登录" : "未登录"} /><Row title="电视绑定" value={remoteBound ? "已绑定" : "未绑定"} /><Row title="组网通道" value={!remoteEnabled ? "已暂停" : remoteReady ? "可连接" : "待绑定"} /><Row title="管理授权" value={remoteAdbAuthorized ? "已保存授权" : "连接后核对"} /><Row title="异地检查" value={remoteCheck === "done" ? "本次检查完成" : "待移动网络验证"} /></div>
        {error && <p className="qt-error" role="alert">{error}</p>}
        {!remoteEnabled ? <Primary onClick={() => setRemoteEnabled(true)}>重新开启远程访问</Primary> : !remoteBound ? <Primary onClick={() => go("remote-bind")}>扫码绑定电视</Primary> : <Primary onClick={() => remoteConnected ? root("home") : startRemoteConnection()}>{remoteConnected ? "返回电视管理" : remoteAdbAuthorized ? "连接并核对电视" : "完成管理授权"}</Primary>}
        <Primary secondary disabled={!remoteReady} onClick={() => go("remote-check")}><ReloadIcon />检查远程连接</Primary>
        <Notice>组网通道可用、ADB 已授权和电视已亮屏是不同状态。</Notice>
        <button className="qt-text-button" onClick={() => go("connect")}>使用局域网连接电视</button>
        {remoteBound && <button className="qt-text-button danger-text" onClick={unbindRemote}>解除电视绑定</button>}
      </div>;
      case "remote-check": return <div className="qt-page-body qt-network-page">
        <div className="qt-heading"><h1>检查远程连接</h1><p>先切换手机到移动网络，再检查这台电视。</p></div>
        <ConnectionSummary status={status} method={connection} />
        <div className="qt-group"><Row title="手机节点" value={remoteSignedIn && remoteEnabled ? "已就绪" : "未就绪"} /><Row title="电视绑定" value={remoteBound ? "已核对" : "未绑定"} /><Row title="手机网络" value={remoteCheck === "idle" ? "待你确认移动网络" : "用户确认使用移动网络"} /></div>
        <section className="qt-network-check" role="status" aria-live="polite"><IconBox icon={remoteCheck === "done" ? CheckCircledIcon : remoteCheck === "checking" ? ReloadIcon : InfoCircledIcon} /><h2>{remoteCheck === "done" ? "本次连接检查完成" : remoteCheck === "checking" ? "正在核对远程连接" : "等待开始检查"}</h2><p>{remoteCheck === "done" ? "节点绑定与 ADB 通道已核对，电视实际画面仍需现场确认。" : remoteCheck === "checking" ? "核对设备身份、加密通道与 ADB 握手。" : remoteConnected ? "确认手机已离开家庭局域网，再开始检查。" : "请先完成管理授权并连接电视。"}</p></section>
        {remoteConnected ? <Primary disabled={remoteCheck === "checking"} onClick={() => { if (remoteCheck === "done") { go("remote-status"); return; } setRemoteCheck("checking"); }}>{remoteCheck === "done" ? "返回远程状态" : remoteCheck === "checking" ? "正在检查" : "已切换移动网络，开始检查"}</Primary> : <Primary disabled={!remoteReady} onClick={startRemoteConnection}>先连接电视</Primary>}
        <Primary secondary onClick={() => { setRemoteCheck("idle"); back(); }}>{remoteCheck === "checking" ? "取消检查" : "稍后检查"}</Primary>
      </div>;
      case "ai": return <div className="qt-page-body"><div className="qt-ai-heading"><IconBox icon={StarIcon} /><div><h1>一起把电视设置好</h1><p>客厅索尼电视  {aiConfigured ? model : "AI 助手"}</p></div></div><Notice>可协助核对并准备安装。安装、桌面变更和恢复仍需你确认。</Notice><div className="qt-ai-answer"><StarIcon /><div><strong>{aiPlan ? "这是我的建议" : "你想先做什么？"}</strong><p>{aiPlan ? aiQuestion.includes("停用") ? "先查看应用来源与适配资格。已保护或未知的系统组件保持只读；允许停用时保存原启用状态。" : aiQuestion.includes("失败") ? "先检查目标地址与网络互通，再确认电视是否允许调试授权，最后核对设备身份。若内置通道已就绪但 ADB 不可达，继续核对设备绑定、本机接口和手机授权。" : homeInterrupted ? "安装任务已中断。先重新核对结果，再继续未完成的步骤。" : !connected ? "先连接电视并核对身份，再查看这台电视的安装与配置进度。" : configured && !desktop ? "QuietTV 已安装，接下来设为默认桌面，再逐项验证使用效果。" : setupComplete ? "QuietTV 设置已完成，已设为默认桌面，四项使用验证均已通过。可以查看已记录的结果。" : configured ? "配置已经保存，无需重复安装。接下来逐项确认 HOME、重启、待机和重连。" : installed ? "QuietTV 已安装，可直接打开；默认桌面设置可稍后进行。" : "先核对电视身份与安装包，再安装和配置，最后逐项验证使用效果。" : "我可以解释安装方案、应用处理的影响，或帮助区分网络与授权问题。"}</p></div></div><div className="qt-ai-prompts">{[configured && !desktop ? "设为默认桌面" : setupComplete ? "查看设置结果" : configured ? "继续验证 QuietTV" : installed ? "查看安装结果" : "帮我安装 QuietTV", "这个应用可以停用吗？", "分析连接失败"].map(value => <button key={value} onClick={() => { setAiQuestion(value); setAiPlan(true); }}>{value}<ArrowRightIcon /></button>)}</div><label className="qt-field">你的问题<FieldInput aria-label="向 AI 提问" value={aiQuestion} placeholder="例如：帮我配置电视桌面" onChange={event => setAiQuestion(event.target.value)} onBlur={() => keyboard.hide()} /></label><Row title="协助安装配置" detail="允许读取安装状态并准备官方包"><button type="button" className="qt-switch" role="switch" aria-checked={aiTools} aria-label="协助安装配置" onClick={() => setAiTools(!aiTools)}><span /></button></Row><Primary disabled={!aiQuestion.trim()} onClick={() => { keyboard.hide(); setAiPlan(true); }}>{aiTools ? "生成并准备方案" : "生成建议"}</Primary>{aiPlan && <Primary secondary onClick={() => aiQuestion.includes("停用") ? root("apps") : aiQuestion.includes("失败") ? openConnectionDiagnostics() : openHomeTask()}>{aiQuestion.includes("停用") ? "查看应用" : aiQuestion.includes("失败") ? "打开连接诊断" : homeInterrupted ? "核对安装任务" : !connected ? "返回首页连接电视" : configured && !desktop ? "设为默认桌面" : setupComplete ? "查看设置结果" : configured ? "继续验证" : installed ? "查看安装结果" : "查看安装计划"}</Primary>}{skillPanel("安装配置")}<Row icon={GearIcon} title="模型设置" onClick={() => go("ai-settings")} /></div>;
      case "ai-settings": return <div className="qt-page-body"><div className="qt-heading"><h1>你的模型，你来选择</h1><p>基础功能无需 AI，可按需添加模型服务。</p></div><label className="qt-field">服务地址<FieldInput aria-label="模型 API 服务地址" value={apiUrl} placeholder="请输入 HTTPS 服务地址" onChange={event => setApiUrl(event.target.value)} onBlur={() => keyboard.hide()} /></label><label className="qt-field">模型名称<FieldInput aria-label="模型名称" placeholder="请输入模型名称" value={model} onChange={event => setModel(event.target.value)} onBlur={() => keyboard.hide()} /></label><Row title="API Key" detail="用于连接模型服务的访问凭据" value="未设置" /><Notice>填写服务地址和模型名称。调用模型前还需完成密钥配置。</Notice>{error && <p className="qt-error" role="alert">{error}</p>}<Primary onClick={() => { keyboard.hide(); if (!/^https:\/\/.+/.test(apiUrl) || !model.trim()) { setError("请填写 HTTPS 服务地址和模型名称"); return; } setError(""); setAiConfigured(true); setSavedAi({apiUrl,model}); setToast("模型设置已保存"); }}>保存配置</Primary><label className="qt-field">Brave Search API Key（选填）<FieldInput type="password" aria-label="Brave Search API Key" value={searchKey} placeholder={searchConfigured ? "已保存，填写可更换" : "联网检索需单独配置"} onChange={event => setSearchKey(event.target.value)} onBlur={() => keyboard.hide()} /></label><Notice>搜索凭据仅发送给 Brave Search，模型与搜索均不影响基础安装。</Notice><Primary secondary disabled={!searchKey.trim()} onClick={() => { setSearchConfigured(true); setSearchKey(""); setToast("联网检索凭据已保存"); }}>保存搜索凭据</Primary>{searchConfigured && <button className="qt-text-button" onClick={() => { setSearchConfigured(false); setToast("此手机的联网检索凭据已移除"); }}>移除此手机的搜索凭据</button>}</div>;
      case "remote-control": return <div className="qt-page-body"><p className="qt-remote-feedback" role="status">{remoteKey}</p><div className="qt-dpad">{[{ name: "上", icon: ArrowUpIcon, pos: "up" }, { name: "左", icon: ArrowLeftIcon, pos: "left" }, { name: "确定", icon: CheckIcon, pos: "center" }, { name: "右", icon: ArrowRightIcon, pos: "right" }, { name: "下", icon: ArrowDownIcon, pos: "down" }].map(({ name, icon: Icon, pos }) => <button className={pos} aria-label={name} key={name} onClick={() => setRemoteKey(`已发送：${name}`)}><Icon /></button>)}</div><div className="qt-remote-buttons">{[{ name: "返回", icon: ArrowLeftIcon }, { name: "HOME", icon: HomeIcon }, { name: "菜单", icon: HamburgerMenuIcon }].map(({ name, icon: Icon }) => <button key={name} onClick={() => setRemoteKey(`已发送：${name}`)}><Icon /><span>{name}</span></button>)}</div><button className="qt-touchpad" aria-label="遥控触控板" onPointerDown={e=>{e.currentTarget.setPointerCapture(e.pointerId);e.currentTarget.dataset.start=[e.clientX,e.clientY].join(",");}} onPointerUp={e=>{const [x,y]=(e.currentTarget.dataset.start||"0,0").split(",").map(Number);const dx=e.clientX-x,dy=e.clientY-y;setRemoteKey("已发送  "+(Math.hypot(dx,dy)<10?"确定":Math.abs(dx)>Math.abs(dy)?dx<0?"左":"右":dy<0?"上":"下"));}}>触控板</button>
        {["音量 −","音量 +","上一频道","下一频道","电视设置"].map(k=><Row key={k} title={k} onClick={()=>setRemoteKey("已发送  "+k)}/>)}<Row title="电源" onClick={()=>setSheet("power")}/><Row title="输入文字" onClick={()=>setSheet("input")}/><Row title="数字键盘" onClick={()=>setShowNumbers(!showNumbers)}/>{showNumbers && <div className="qt-remote-buttons">{[1,2,3,4,5,6,7,8,9,0].map(n=><button key={n} onClick={()=>setRemoteKey("已发送  "+n)}>{n}</button>)}</div>}</div>;
      case "screenshot": return <div className="qt-page-body"><div className="qt-heading"><h1>电视画面预览</h1><p>索尼电视  1920 × 1080</p></div><img className="qt-file-preview" src="/assets/quiettv/sony-home.png" alt="索尼电视桌面截图" /><Primary onClick={() => setToast("电视画面已刷新")}><ReloadIcon />刷新画面</Primary><Primary secondary onClick={() => { setTransfers(previous => ["电视截图.png  保存到手机", ...previous]); setToast("电视截图已保存到手机"); }}><DownloadIcon />保存到手机</Primary></div>;
      case "records": {
        const shown = records.filter(item => allDeviceRecords || item.deviceId === activeTelevision);
        return <div className="qt-page-body"><div className="qt-heading"><h1>每一步，都能回看</h1><p>{allDeviceRecords ? "全部设备" : deviceName}  {shown.length} 条记录</p></div>
          <ChoiceMenu label="范围" value={allDeviceRecords?"全部设备":"当前电视"} options={["当前电视","全部设备"]} change={v=>setAllDeviceRecords(v==="全部设备")}/>
          {shown.map(item => <Row key={item.id} icon={item.restored ? ResetIcon : CheckCircledIcon} title={item.name} detail={`${item.deviceName ?? "其他电视"}  ${item.detail}`} value={item.restored ? "已恢复" : "已完成"} />)}
          {!shown.length && <div className="qt-empty"><FileTextIcon /><h2>还没有操作记录</h2><p>可切换到全部设备查看保留记录。</p></div>}
          <Notice>记录不包含密钥或配对码。</Notice><Primary secondary onClick={() => setToast("当前列表即报告内容，可查看每项操作结果")}>预览诊断报告</Primary></div>;
      }

      case "about": return <div className="qt-page-body">
        <div className="qt-device-summary qt-assistant-summary"><IconBox icon={DesktopIcon} /><h1>QuietTV 助手</h1><p>连接、安装与维护，一部手机完成。</p></div>
        <div className="qt-info-table"><Row title="当前版本" value={assistantVersion} /><Row title="发布渠道" value="GitHub Releases" /><Row title="运行平台" value="Android 手机" /></div>
      </div>;
      case "updates": return <div className="qt-page-body">
        <div className="qt-heading"><p>更新这部手机上的 QuietTV 助手。</p></div>
        <div className="qt-group"><Row title="当前版本" value={assistantVersion} /><Row icon={BellIcon} title="自动检查更新" detail="发现新版后提醒，由你确认安装"><button className="qt-switch" role="switch" aria-label="自动检查更新" aria-checked={autoCheckUpdates} onClick={() => setAutoCheckUpdates(!autoCheckUpdates)}><span /></button></Row></div>
        <section className="qt-update-status" aria-live="polite" role="status">
          <IconBox icon={updateState === "ready" ? CheckCircledIcon : updateState === "pending" ? InfoCircledIcon : ReloadIcon} />
          <h2>{({ idle: "随时获取最新版本", checking: "正在检查更新", available: "发现新版本", downloading: "正在下载安装包", verifying: "正在校验安装包", ready: "安装包已准备好", pending: "安装结果待核对" })[updateState]}</h2>
          <p>{updateState === "idle" ? "从官方发布渠道检查助手版本。" : updateState === "checking" ? "正在获取版本信息，请稍候。" : updateState === "downloading" ? `已下载 ${updateProgress}%  保持网络连接` : updateState === "verifying" ? "核对文件完整性与应用签名。" : updateState === "ready" ? "校验已完成，接下来由安卓系统确认安装。" : updateState === "pending" ? "在系统中完成安装后，重新打开助手核对版本。取消安装将保留当前版本。" : "查看更新内容后下载安装包。"}</p>
        </section>
        {updateState === "downloading" && <div className="qt-progress" role="progressbar" aria-label="助手更新下载进度" aria-valuenow={updateProgress} aria-valuemin={0} aria-valuemax={100}><span style={{ width: `${updateProgress}%` }} /></div>}
        {!["idle", "checking"].includes(updateState) && <><h2 className="qt-section-title">本次更新</h2><div className="qt-group"><Row title="助手版本" value={assistantUpdate.version} /><Row title="安装包大小" value={assistantUpdate.size} /><Row title="更新内容" detail="优化电视连接引导，完善安装进度与帮助反馈。" /></div></>}
        {["idle", "checking"].includes(updateState) && <Primary disabled={updateState === "checking"} onClick={() => setUpdateState("checking")}>{updateState === "checking" ? "正在检查" : "检查更新"}</Primary>}
        {updateState === "available" && <><Primary onClick={() => { setUpdateProgress(0); setUpdateState("downloading"); }}><DownloadIcon />下载新版本</Primary><button className="qt-text-button" onClick={() => setUpdateState("checking")}>重新检查</button></>}
        {["downloading", "verifying"].includes(updateState) && <Primary secondary onClick={() => { setUpdateState("available"); setUpdateProgress(0); }}>取消下载</Primary>}
        {["ready", "pending"].includes(updateState) && <Primary onClick={() => { keyboard.hide(); setSheet("assistant-install"); }}>{updateState === "pending" ? "查看安装指引" : "安装新版"}</Primary>}
        <Notice>安装需按手机系统提示确认。电视上的 QuietTV 在电视页单独更新。</Notice>
      </div>;
      case "help": return <div className="qt-page-body">
        <div className="qt-heading"><p>先看看常见问题，也可以整理问题反馈。</p></div>
        <h2 className="qt-section-title first">常见问题</h2><div className="qt-group qt-help-topics">{[
          ["连接与授权", "手机与电视接入可互通网络，在电视上开启 ADB。连接后允许手机调试；无线配对的配对端口和连接端口需分别填写。"],
          ["如何安装与更新", "电视上的 QuietTV 从电视页安装或升级；本手机助手从版本更新页获取新版。安卓可能要求先允许本助手安装未知应用，再确认安装。"],
          ["恢复能找回哪些内容", "恢复中心只处理有记录且现场匹配的配置或应用状态。APK 副本不含账号与私有数据，重新安装不能找回已删除的数据。"],
        ].map(([title, answer], index) => <div key={title}><button className="qt-row" aria-expanded={helpTopic === title} aria-controls={`qt-help-answer-${index}`} onClick={() => setHelpTopic(helpTopic === title ? null : title)}><span className="qt-row-copy"><strong>{title}</strong></span><ChevronRightIcon className="qt-chevron" /></button>{helpTopic === title && <p className="qt-help-answer" id={`qt-help-answer-${index}`}>{answer}</p>}</div>)}</div>
        <button className="qt-text-button" onClick={() => openAdbGuide("enable")}>查看电视 ADB 开启指引</button>
        <h2 className="qt-section-title">问题反馈</h2>
        <label className="qt-field">问题描述<FieldTextarea aria-label="问题描述" aria-invalid={!!error || undefined} aria-describedby={error ? "feedback-field-error" : undefined} value={feedback} maxLength={1200} placeholder="你做了什么、遇到什么问题、希望有什么结果？" onChange={event => { setFeedback(event.target.value); setError(""); }} onBlur={() => keyboard.hide()} />
          {error && <span className="qt-field-hint" id="feedback-field-error" role="alert">{error}</span>}
        </label>
        <div className="qt-group"><Row title="附上电视型号与系统" detail="仅附上次读取的信息，不含地址与授权凭据"><button className="qt-switch" role="switch" aria-label="附上电视型号与系统" aria-checked={includeDevice} onClick={() => setIncludeDevice(!includeDevice)}><span /></button></Row></div>
        <Primary onClick={previewFeedback}>预览反馈内容</Primary>
        <Notice>先预览并保存反馈文本，再自行分享。请勿填写密码、配对码或其他私人信息。</Notice>
      </div>;
    }
  }

  return <div className="qt-app" data-theme={theme} data-page={page}>
    {isRoot && compactTitle && <header className="qt-header qt-compact-title">{page==="home" ? deviceName : page==="tools" ? "我的" : page==="personal" ? "桌面" : "应用"}</header>}
    {!isRoot && <header className="qt-header">
      <div className="qt-header-main">
        {isRoot ? (page === "home" && <span className="qt-wordmark">Quiet<span>TV</span></span>) : <><button className="qt-icon-button" aria-label="返回上一页" onClick={back}><ChevronLeftIcon /><span>返回</span></button><h1 className="qt-page-title">{pageTitles[page]}</h1></>}
      </div>
    </header>}
    <div className={`qt-scroll-region ${keyboard.visible ? "keyboard-open" : ""}`} key={page} ref={scrollRegion} onScrollCapture={event => {
      if (event.target instanceof HTMLElement && event.target.classList.contains("mobile-scroll")) { pageScroll.current[page] = event.target.scrollTop; setCompactTitle(event.target.scrollTop > 80); }
    }}>
      <MobileScroll className="qt-scroll"><main className="qt-screen-content">{(page.startsWith("personal") || ["apps", "files", "tools"].includes(page)) && <div className="qt-target-context"><button type="button" className="qt-current-television" disabled={busy} aria-label={`当前电视，${television?.name ?? "尚未连接电视"}，${connectionView.label}，选择电视`} onClick={() => { keyboard.hide(); leaveEditor(() => setSheet("devices")); }}><DesktopIcon aria-hidden="true" /><span>{television?.name ?? "选择电视"}</span><small data-tone={connectionView.tone}>{connectionView.label}</small><ChevronRightIcon aria-hidden="true" /></button></div>}{content()}</main></MobileScroll>
    </div>
    {!keyboard.visible && <nav className="qt-nav" aria-label="主导航" style={{ bottom: bottomInset }}>{([{ key: "home", label: "电视", icon: DesktopIcon }, { key: "personal", label: "桌面", icon: MagicWandIcon }, { key: "apps", label: "应用", icon: GridIcon }, { key: "tools", label: "我的", icon: MixerHorizontalIcon }] as const).map(({ key, label, icon: Icon }) => <button disabled={busy} key={key} aria-current={tab === key ? "page" : undefined} onClick={() => root(key)}><Icon /><span>{label}</span></button>)}</nav>}
    {homeInstalling && !sheet && !keyboard.visible && <button className="qt-task-pill" onClick={()=>setSheet("home-progress")}>查看安装进度</button>}
    <BottomSheet open={sheet==="recordings"||sheet==="mirror"} title={sheet==="recordings"?"录屏":"实时画面"} description={television?.name} snap={0.92} onOpenChange={open=>{if(!open)setSheet(null);}}>
      {viewing && connected && (sheet==="mirror"||sheet==="recordings") ? <MirrorPreview key={deviceId} onEnd={endViewing}
        onSave={clip=>{clipUrls.current.push(clip.url);setClips(old=>({...old,[deviceId]:[clip,...(old[deviceId]||[])]}));}}/>
        : connected ? <Primary onClick={()=>setViewing(true)}>开始查看</Primary>
        : <Primary onClick={()=>openControl(sheet==="recordings"?"recordings":"mirror")}>连接电视</Primary>}
      <Notice>查看时可点按或滑动电视画面。录屏仅保存画面，每段最长 3 分钟。离开画面或将助手切到后台会结束查看并保存已录内容。</Notice>
      {sheet==="recordings" && !(clips[deviceId]?.length) && <p className="qt-caption">这台电视还没有已保存的录屏。</p>}
      {(clips[deviceId]||[]).map(clip=><a className="qt-text-button" key={clip.url} href={clip.url} download={`QuietTV-${clip.time}.${clip.extension}`}>{new Date(clip.time).toLocaleTimeString()}  导出 {clip.extension.toUpperCase()}</a>)}
    </BottomSheet>
    <BottomSheet open={sheet==="infrared"} title="红外开机" description={television?.name} onOpenChange={open=>{if(!open)setSheet(null);}}>
      <Notice>这台手机没有可用的红外发射器。</Notice>
      {["索尼","三星","LG"].map(brand=><Row key={brand} title={brand} value={irBrands[deviceId]===brand?"已选择":undefined}
        onClick={deviceId?()=>setIrBrands(v=>({...v,[deviceId]:brand})):undefined}/>)}
      <Primary disabled onClick={()=>{}}>发射开机信号</Primary>
    </BottomSheet>
    <BottomSheet open={sheet==="widget"} title="桌面小组件" onOpenChange={open=>{if(!open)setSheet(null);}}>
      <Notice>长按手机桌面，打开小组件并选择「QuietTV 电视控制」。</Notice>
      <Row title="电源" onClick={()=>setSheet("power")}/><Row title="遥控器" onClick={()=>{setSheet(null);openControl("remote-control");}}/>
    </BottomSheet>
    <BottomSheet open={sheet==="power"} onOpenChange={open=>{if(!open)setSheet(null);}} title="电源" snap={0.6}>
      {connected?<><Row title={awake?"待机":"唤醒"} onClick={()=>{setPowerStates(p=>({...p,[deviceId]:!awake}));setSheet(null);}}/>
      {(["重启","关机"] as const).map(label=><Row key={label} title={label} onClick={()=>ask({title:label+"电视？",label,detail:label==="关机"?"关机后无法远程开机。":"重启后需要重新连接电视。",action:()=>{setSheet(null);disconnectConnection();}})}/>)}
      <Row title="睡眠定时" value={timerStates[deviceId]?timerStates[deviceId]+" 分钟后":"关闭"} onClick={()=>setSheet("sleep")}/></>:<Primary onClick={()=>openControl("power")}>连接电视</Primary>}
      <Row title="红外开机" onClick={()=>setSheet("infrared")}/>
    </BottomSheet>
    <BottomSheet open={sheet==="app-menu"} title={currentApp.name} snap={0.5} onOpenChange={open=>{if(!open)setSheet(null);}}>
      <Row title="打开应用" onClick={()=>{setSheet(null);setToast("已发送打开请求");}}/>
      {currentApp.state==="installed"&&!currentApp.protected&&!currentApp.unknown&&(["停用应用","卸载应用"] as const).map(label=><Row key={label} title={label} onClick={()=>{setSheet(null);ask({title:label+"？",label,detail:label==="卸载应用"?"将移除当前用户的应用及数据。":"应用数据将保留。",action:()=>updateApp(label==="卸载应用"?"removed":"disabled",label)});}}/>)}
      <Row title="导出 APK 副本" onClick={()=>{setSheet(null);setApps(prev=>prev.map(a=>a.id===selectedApp?{...a,exported:true}:a));setToast("已保存 APK 副本");}}/>
    </BottomSheet>
    <BottomSheet open={sheet==="sleep"} title="睡眠定时" snap={0.5} onOpenChange={open=>{if(!open)setSheet(null);}}>
      <label className="qt-choice-menu">每日待机（电视时间）<input type="time" aria-label="每日待机" value={dailyTimers[deviceId]||""} onChange={e=>setDailyTimers(v=>({...v,[deviceId]:e.target.value}))}/></label>
      {dailyTimers[deviceId]&&<Row title="取消每日定时" onClick={()=>setDailyTimers(v=>({...v,[deviceId]:""}))}/>}
      {[0,15,30,60].map(n=><Row key={n} title={n?n+" 分钟后":"取消定时"} onClick={()=>{setTimerStates(p=>({...p,[deviceId]:n}));setSheet(null);}}/>)}
    </BottomSheet>
    <BottomSheet open={sheet==="input"||sheet==="memo"} title={sheet==="memo"?"新建备忘录":"输入文字"} snap={0.5} onOpenChange={open=>{
      if(open)return;keyboard.hide();if(!textDraft)setSheet(null);else ask({title:"放弃编辑？",label:"放弃修改",detail:"尚未保存的内容将丢失。",action:()=>{setTextDraft("");setSheet(null);}});
    }}>
      <FieldInput aria-label="内容" value={textDraft} maxLength={200} onChange={e=>setTextDraft(e.target.value)} onBlur={()=>keyboard.hide()}/>
      <Primary disabled={!textDraft.trim()} onClick={()=>{keyboard.hide();if(sheet==="memo")setNotes(p=>({...p,[deviceId]:[...(p[deviceId]||[]),textDraft]}));setToast(sheet==="memo"?"已保存":"已发送");setTextDraft("");setSheet(null);}}>{sheet==="memo"?"保存":"发送"}</Primary>
    </BottomSheet>
    {toast && <div className="qt-toast" role="status" style={{ bottom: bottomInset + (keyboard.visible ? 16 : 90) }}>{toast}</div>}

    <BottomSheet open={sheet === "personal-connect"} onOpenChange={open => { if (!open) setSheet(null); }} title="连接电视设置" description="在电视上确认设置访问，连接后保留手机草稿，不自动应用。" snap={0.6}>
      <Row title="目标电视" value={deviceName} />
      <Primary onClick={() => { if (!connected || !installed) return; setPersonalAuthorized(true); setPersonalSync("preview"); setSheet(null); }}>已在电视允许，核对设置</Primary>
      <button className="qt-text-button" onClick={() => setSheet(null)}>取消</button>
    </BottomSheet>
    <BottomSheet open={sheet === "assistant-install"} onOpenChange={open => { if (!open) setSheet(null); }} title="安装 QuietTV 助手" description="更新此手机上的助手，电视安装与配置不在此操作。" snap={0.6}>
      <Row icon={BoxIcon} title="QuietTV 助手" value={assistantUpdate.version} />
      <div className="qt-step-list"><div><span className="qt-step-number">1</span><div><strong>允许本助手安装应用</strong><small>安卓提示时，前往设置允许此来源安装未知应用，然后返回。</small></div></div><div><span className="qt-step-number">2</span><div><strong>在系统安装页确认</strong><small>安装后重新打开助手核对版本；取消不会升级当前版本。</small></div></div></div>
      <Primary onClick={() => { setSheet(null); setUpdateState("pending"); }}>继续安装</Primary>
      <Primary secondary onClick={() => setSheet(null)}>稍后安装</Primary>
    </BottomSheet>
    <BottomSheet open={sheet === "feedback"} onOpenChange={open => { if (!open) setSheet(null); }} title="反馈内容预览" description="内容仅保存到本机，不会自动发送。" snap={0.7}>
      <pre className="qt-feedback-preview">{feedbackReport}</pre>
      <Primary onClick={saveFeedback}><DownloadIcon />保存反馈文本</Primary>
      <Primary secondary onClick={() => setSheet(null)}>返回编辑</Primary>
    </BottomSheet>

    <BottomSheet open={sheet?.startsWith("home-") ?? false} onOpenChange={open => { if (!open) { if (["home-connect", "home-authorize", "home-guide"].includes(sheet ?? "")) closeHomeConnection(); else { setSheet(null); setChecking(null); } } }}
      title={sheet === "home-guide" ? "开启电视 ADB" : sheet === "home-result" ? "QuietTV 已安装" : sheet === "home-plan" || sheet === "home-progress" ? "安装 QuietTV" : sheet === "home-configure" ? "配置 QuietTV" : sheet === "home-verify" ? checking !== null ? checkNames[checking] : setupComplete ? "设置已完成" : "验证使用效果" : "连接电视"}
      snap={keyboard.visible ? 0.58 : sheet === "home-connect" && !pairingRequired || sheet === "home-authorize" ? 0.65 : 0.92}>
      <div className="qt-home-flow" data-step={sheet}>
        {sheet === "home-connect" && connectionContent()}
        {sheet === "home-authorize" && authorizationContent()}
        {sheet === "home-guide" && content("adb-guide")}
        {sheet === "home-plan" && <>
          <Row icon={DesktopIcon} title={deviceName} detail="Android 12  当前用户 0" />
          <Row icon={BoxIcon} title={apkLocalName || "QuietTV 适配安装包"} detail={apkLocalName ? "手机本地文件  安装前核对身份" : "官方适配包  按系统能力选包"} />
          <input ref={apkFile} className="qt-file-input" type="file" accept=".apk,application/vnd.android.package-archive" aria-label="选择本地 QuietTV APK" onChange={event => { const file=event.target.files?.[0]; if(file) setApkLocalName(file.name); event.target.value=""; }} />
          <Primary secondary onClick={() => apkFile.current?.click()}>选择本地 APK</Primary>
          <details className="qt-disclosure"><summary>安装详情</summary><p className="qt-caption">签名与版本匹配，安装前保存原桌面状态。</p></details>
          {installed && !apkLocalName ? <Notice>当前版本保留，可选择本地 APK 更新或重新安装。</Notice> : <>{baselinePrompt()}<Primary onClick={() => requireConnection(() => { setQuietLaunchVerified(false); setInstallStage(0); setHomeInterrupted(false); setHomeInstalling(true); setSheet("home-progress"); })}>确认安装</Primary></>}
          {skillPanel("安装配置")}<button className="qt-text-button" onClick={() => setSheet(null)}>取消</button>
        </>}
        {sheet === "home-progress" && <>
          <p className="qt-flow-phase" role="status">{homeInterrupted ? "结果待核对" : homeInstalling ? installSteps[installStage] : "安装已完成"}</p>
          {homeInstalling && <progress className="qt-flow-progress" aria-label="安装进度" value={(installStage + 1) * 25} max={100} />}
          <p className="qt-caption">{deviceName}  当前用户 0</p>
          {homeInterrupted ? <Primary onClick={homeAction}>重新连接并核对</Primary> : !homeInstalling && <Primary onClick={() => setSheet("home-result")}>查看安装结果</Primary>}
          <button className="qt-text-button" onClick={() => setSheet(null)}>收起</button>
          {homeInstalling && <button className="qt-text-button" onClick={requestStopTask}>停止后续步骤</button>}
        </>}
        {sheet === "home-result" && <>
          <Row icon={DesktopIcon} title={deviceName} detail="当前用户 0" />
          <Row icon={BoxIcon} title="QuietTV" detail={apps.find(item => item.id === "quiettv")?.version ?? "版本已核对"} />
          <Notice>安装结果已读回并保存。</Notice>
          {quietLaunchVerified && <Notice>已核对 QuietTV 位于前台</Notice>}
          <Primary disabled={!connected || busy} onClick={() => requireConnection(() => { setQuietLaunchVerified(true); addRecord("打开 QuietTV", "当前用户前台已核对", "info"); })}>打开 QuietTV</Primary>
          <Primary secondary onClick={() => setSheet(null)}>完成</Primary>
          <button className="qt-text-button" disabled={busy} onClick={() => { setApkLocalName(""); setSheet("home-plan"); }}>检查 QuietTV 更新</button>
          <button className="qt-text-button" disabled={busy} onClick={() => { keyboard.hide(); setSheet("home-configure"); }}>设置默认桌面</button>
          {configured && <button className="qt-text-button" onClick={() => setSheet("home-verify")}>查看使用验证</button>}
        </>}
        {sheet === "home-configure" && <>
          <div className="qt-config-scroll" data-testid="desktop-config-scroll">
          <p className="qt-caption">{deviceName}  当前用户 0</p>
          <div className="qt-group"><Row icon={HomeIcon} title="设为默认桌面"><button className="qt-switch" role="switch" aria-label="设为默认桌面" aria-checked={desktopChoice} onClick={() => setDesktopChoice(!desktopChoice)}><span /></button></Row></div>
          <p className="qt-caption">保留原桌面和应用数据。</p>
          </div>
          <div className="qt-config-footer" data-testid="desktop-config-footer">
            <Primary onClick={() => requireConnection(saveHomeConfiguration)}>保存并继续</Primary>
            <button className="qt-text-button" onClick={() => setSheet(null)}>稍后配置</button>
          </div>
        </>}
        {sheet === "home-verify" && (checking !== null ? <>
          <p className="qt-caption">{checking === 0 ? "用实体遥控器按 HOME，观察是否进入预期桌面。" : checking === 1 ? "实际重启并重连后，核对前台桌面与配置。" : checking === 2 ? "实际进入待机，再唤醒并观察桌面与网络。" : "断开并恢复网络后，重新核对同一设备。"}</p>
          <Primary onClick={() => finishCheck("已通过")}>记录通过</Primary><Primary secondary onClick={() => finishCheck("未通过")}>记录未通过</Primary><button className="qt-text-button" onClick={() => finishCheck("待验证")}>稍后验证</button>
        </> : <>
          <p className="qt-caption">{setupComplete ? "QuietTV 已设为默认桌面，四项验证均已通过。" : "按实际观察逐项记录，可稍后继续。"}</p>
          <div className="qt-group">{checkNames.map((value,index) => <Row key={value} icon={checks[index] === "已通过" ? CheckCircledIcon : DesktopIcon} title={value} value={checks[index]} onClick={() => setChecking(index)} />)}</div>
          {skillPanel("异常研究")}<button className="qt-text-button" onClick={() => setSheet(null)}>{setupComplete ? "完成" : "稍后验证"}</button>
        </>)}
      </div>
    </BottomSheet>
    <BottomSheet open={sheet === "devices"} onOpenChange={open => { if (!open) setSheet(null); }} title="你的电视" description="选择电视进行管理，左滑移除设备。" snap={0.74}>
      <div className="qt-saved-televisions">
        {televisions.length === 0 && <p className="qt-caption">还没有保存的电视，连接并核对后会加入列表。</p>}
        {televisions.map(target => <TelevisionRow key={target.id} television={target} current={activeTelevision === target.id} connected={connected && activeTelevision === target.id} disabled={busy}
          select={() => chooseTelevision(target)} rename={() => { setRenameTelevision(target.id); setTelevisionNameDraft(target.name); setSheet("device-name"); }} remove={() => forgetTelevision(target)} />)}
      </div>
      <Primary disabled={busy} onClick={() => chooseTelevision(null)}><PlusIcon />添加电视</Primary>
      {connected && <button className="qt-text-button" onClick={() => requestDisconnect()}>断开手机连接</button>}
      <button className="qt-text-button" onClick={() => setSheet(null)}>关闭</button>
    </BottomSheet>
    <BottomSheet open={sheet === "device-name"} onOpenChange={open => { if (!open) { keyboard.hide(); setSheet("devices"); } }} title="备注名称" snap={0.5}>
      <label className="qt-field qt-television-name">电视备注<FieldInput aria-label="电视备注" maxLength={40} value={televisionNameDraft} onChange={event => setTelevisionNameDraft(event.target.value)} onBlur={() => keyboard.hide()} /></label>
      <button className="qt-button" disabled={!televisionNameDraft.trim()} onPointerDown={event => event.preventDefault()} onClick={() => { keyboard.hide(); setTelevisions(items => items.map(item => item.id === renameTelevision ? { ...item, name: televisionNameDraft.trim() } : item)); setSheet("devices"); }}>保存备注</button>
      <button className="qt-text-button" onClick={() => { keyboard.hide(); setSheet("devices"); }}>取消</button>
    </BottomSheet>
    <BottomSheet open={sheet === "send"} onOpenChange={open => { if (!open) setSheet(null); }} title="选择要发送的文件" description="选择一个文件，发送到电视 Download 目录。" snap={0.52}>{[{ name: "旅行壁纸.jpg", kind: "image", size: "3.1 MB" }, { name: "云视听小电视_1.6.6.apk", kind: "apk", size: "68.4 MB" }] .map((item, index) => <Row key={item.name} icon={item.kind === "image" ? ImageIcon : BoxIcon} title={item.name} detail={item.size} onClick={() => { const name = files.some(file => file.name === item.name) ? item.name.replace(/(\.[^.]+)$/, `_${files.length}$1`) : item.name; setFiles(previous => [...previous, { ...item, name, parent: "/sdcard/Download", id: `sent-${Date.now()}-${index}`, kind: item.kind as TvFile["kind"] }]); setFileDirectory("/sdcard/Download"); setFileBrowseError(""); setTransfers(previous => [`${name}  已发到电视`, ...previous]); addRecord("发送文件", `${name}  仅传输，未安装或应用`, "info"); setSheet(null); setToast("传输完成，同名文件不会覆盖"); }} />)}<Notice>传到 Download 目录。APK 需另行确认安装。</Notice><button className="qt-text-button" onClick={() => setSheet(null)}>取消</button></BottomSheet>
    <BottomSheet open={sheet === "package"} onOpenChange={open => { if (!open) setSheet(null); }} title="安装包确认" description="确认应用、版本与签名后安装。" snap={0.55}><Row icon={BoxIcon} title={page === "app-detail" ? currentApp.name : "云视听小电视"} detail="APK 安装包" /><Row title="校验结果" value="签名与版本匹配" /><Notice>覆盖升级需核对包名与签名。重新安装不恢复已删除的数据。</Notice><Primary onClick={() => requireConnection(() => { const id = page === "app-detail" ? selectedApp : "player"; setApps(previous => previous.map(item => item.id === id ? { ...item, state: "installed", handled: undefined } : item)); addRecord("安装应用", `${apps.find(item => item.id === id)?.name}  安装包读回完成`, "info"); setSheet(null); setToast("应用已安装，未恢复旧数据"); })}>确认安装</Primary><button className="qt-text-button" onClick={() => setSheet(null)}>取消</button></BottomSheet>
    <BottomSheet open={sheet === "performance"} onOpenChange={open => { if (!open) closePerformance(); }} title="性能采集与对比" snap={0.78}>
      <Row icon={DesktopIcon} title={deviceName} detail="当前用户 0" />
      {measuring ? <><p role="status" className="qt-flow-phase">{measurementSeconds < 15 ? "静置等待 15 秒，请勿操作电视" : measurementSeconds < 25 ? `采集 CPU  ${measurementSeconds - 15} / 10 秒` : "采集内存  3 组"}</p><p className="qt-caption">请保持电视停在桌面，不操作、不播放视频。预计30～45秒，最多60秒。</p><Primary onClick={() => { setMeasuring(null); setPerformance(previous => ({ ...previous, interrupted: true })); }}>取消测量</Primary></> : <>
        {performanceTable()}{performance.stale && <Notice>上次测量后配置有变化，请重新测量</Notice>}{!performance.baseline && !performance.after && <p className="qt-outcome-note">新基线采集于当前配置，不能还原此前的状态。</p>}{performance.interrupted && <Notice warning>上次测量已中断，原数据保留，请重新发起</Notice>}
        <details className="qt-disclosure"><summary>测量说明</summary>{performance.baseline && <p className="qt-caption">处理前  {performance.baseline.desktop}  {performance.baseline.scene}</p>}{performance.after && <p className="qt-caption">处理后  {performance.after.desktop}  {performance.after.scene}</p>}<p className="qt-caption">静置15秒后采集10个CPU区间，内存采集3次取中位数。MB按1,000,000字节；桌面内存为完整进程PSS，不含全部系统服务。</p></details>
        <div className="qt-segment" aria-label="测量桌面模式">{["经典桌面", "艺术画廊", "其他桌面"].map(mode => <button key={mode} aria-pressed={measurementScene.startsWith(mode)} onClick={() => { setMeasurementScene(`${mode}  ${measurementScene.split("  ")[1]}`); setMeasurementConfirmed(false); }}>{mode}</button>)}</div>
        <div className="qt-segment" aria-label="测量壁纸类型">{["静态壁纸", "动态壁纸", "无壁纸"].map(wallpaper => <button key={wallpaper} aria-pressed={measurementScene.endsWith(wallpaper)} onClick={() => { setMeasurementScene(`${measurementScene.split("  ")[0]}  ${wallpaper}`); setMeasurementConfirmed(false); }}>{wallpaper}</button>)}</div>
        <Row title="已确认场景，电视停在桌面且未播放视频"><button className="qt-switch" role="switch" aria-label="确认测量场景" aria-checked={measurementConfirmed} onClick={() => setMeasurementConfirmed(!measurementConfirmed)}><span /></button></Row>
        <Primary disabled={!measurementConfirmed || !connected} onClick={() => { setMeasurementSeconds(0); setMeasuring(performance.baseline || performance.after ? "after" : "baseline"); setMeasurementConfirmed(false); }}>{performance.after ? "重新测量处理后数据" : performance.baseline ? "测量处理后数据" : "采集处理前数据"}</Primary>
        {!performance.baseline && !performance.after && <button className="qt-text-button" disabled={!measurementConfirmed || !connected} onClick={() => { setMeasurementSeconds(0); setMeasuring("after"); setMeasurementConfirmed(false); }}>仅测量当前数据</button>}
        {(performance.baseline || performance.after) && <button className="qt-text-button" disabled={busy} onClick={() => ask({ title: "开始新的对比？", detail: "将以当前配置建立新基线，旧报告保留。电视上的配置不会改变。", label: "建立新对比", action: () => { setPerformanceHistory(previous => [...previous, performance]); setPerformance({}); setMeasurementConfirmed(false); } })}>开始新的对比</button>}
      </>}<button className="qt-text-button" onClick={closePerformance}>返回</button>
    </BottomSheet>
    <BottomSheet open={sheet === "ad-observation"} onOpenChange={open => { if (!open) { setSheet(null); setAdDraft(null); } }} title={adTitles[adKind]} snap={0.65}>
      <Row icon={DesktopIcon} title={deviceName} detail="当前用户 0" />
      <p className="qt-ad-guidance">{adKind === "boot" ? "请根据自己实际看到的开机过程记录。手机不会发送重启或电源指令。" : "请根据自己实际进入电视菜单后的观察记录。连接、截图或卸载应用不能代替观察。"}</p>
      {!!adObservations[adKind]?.at && <p className="qt-ad-guidance">{adObservations[adKind]?.revision === adRevision ? "已记录" : "上次观察"}  {adLabels[adObservations[adKind]!.result]}  {new Date(adObservations[adKind]!.at).toLocaleString("zh-CN", { month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit" })}</p>}
      <div className="qt-group">{(Object.keys(adLabels) as AdResultId[]).map(result => <Row key={result} title={adLabels[result]} value={adDraft === result ? "已选择" : undefined} onClick={() => setAdDraft(result)} />)}</div>
      {(!connected || adTarget?.id !== activeTelevision || adTarget?.revision !== adRevision) && <Notice warning>连接或配置已有变化。请关闭浮窗，核对当前电视后重新记录。原观察保留。</Notice>}
      <Primary disabled={!adDraft || !connected || adTarget?.id !== activeTelevision || adTarget?.revision !== adRevision || busy} onClick={() => {
        if (!adDraft || !connected || adTarget?.id !== activeTelevision || adTarget?.revision !== adRevision || busy) return;
        setAdObservations(previous => ({ ...previous, [adKind]: { result: adDraft, at: adDraft === "PENDING" ? 0 : Date.now(), revision: adRevision } })); setAdDraft(null); setSheet(null); setToast("本次广告观察已保存到手机");
      }}>保存本次观察</Primary>
      <button className="qt-text-button" onClick={() => { setSheet(null); setAdDraft(null); }}>取消</button>
    </BottomSheet>
    <ConfirmationDialog value={confirm} dismiss={() => { pendingConfirmation.current = null; setConfirm(null); }} accept={acceptConfirmation} />

  </div>;
}
