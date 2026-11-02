# QuietTV 安卓应用启动图标

日期：2026-11-02

Mac 图标质感修订见 [material-v2](material-v2/README.md)，提供高光、倒角和浅浮雕版本的 PNG。本目录原有文件为平面版；v2 尚未同步到下方 Android 自适应分层资源。

保留用户提供的 QuietTV 标志中的浅蓝电视外框、右下角 Q 形收笔和独立底座，移除横排文字，采用深海蓝底色 `#09121F`。这是一套应用桌面图标资源，尚未接入 Android 工程或生成 APK。

## 使用文件

| 文件 | 用途 |
| --- | --- |
| `quiettv-icon-1024.png` | 1024 × 1024 高清方形图标 |
| `quiettv-icon-512.png` | 512 × 512 sRGB、32 位 PNG，无外部圆角或阴影，可作为 Google Play 图标素材 |
| `quiettv-foreground-432.png` | 108dp @4x 的透明前景，已包含自适应图标留白 |
| `quiettv-monochrome-432.png` | 同一位置的透明白色单色层 |
| `source/quiettv-icon.svg` | 可编辑的完整图标源文件 |
| `source/quiettv-foreground.svg` | 可编辑的透明前景源文件 |
| `source/quiettv-monochrome.svg` | 可编辑的单色源文件 |
| `source/imagegen-master.png` | 内置 image_gen 生成的原始设计稿，1254 × 1254 |
| `android/res/` | Android 原生自适应图标、单色层及兼容位图 |
| `preview/` | 圆形和圆角方形的裁切预览，不用于商店上传 |

原始设计稿由内置 image_gen 生成，采用用户附图作为品牌参考；使用的最终提示词保存在 [generation-prompt.txt](generation-prompt.txt)。随后将形状整理为可编辑路径和 Android VectorDrawable，统一导出各尺寸；最终交付的 PNG、SVG 和原生资源采用同一套规范化形状。未使用图像 API CLI。

## Android 接入

在将来创建的手机 Android 工程中，将 `android/res/` 下的内容复制到对应模块的 `src/main/res/`，在现有 Manifest 的 `application` 元素添加：

```xml
android:icon="@mipmap/ic_launcher"
android:roundIcon="@mipmap/ic_launcher_round"
```

`android/manifest-attributes.xml` 只提供这两个属性的参考，不是完整应用 Manifest。若目标工程已经使用这些资源名，应先核对并合并，不能直接覆盖其他应用资源。

Android 8.0 及以上通过 `mipmap-anydpi-v26` 使用独立前景和背景。Android 13 及以上通过 `mipmap-anydpi-v33` 增加 `monochrome`，由支持主题图标的桌面着色。Android 7.1 及以下可使用兼容 PNG，提供 mdpi 48px、hdpi 72px、xhdpi 96px、xxhdpi 144px、xxxhdpi 192px。实际应用最低版本尚未确定，这些资源不改变项目的系统支持范围。

前景和单色层使用 108 × 108dp 画布，图形居中，主体宽度 52dp，完整轮廓位于中心半径 33dp 的圆形安全区内。自适应资源本身没有预裁切圆角或外部阴影；桌面负责最终遮罩。透明前景 PNG 已经包含 108dp 留白，导入 Image Asset Studio 时应关闭 Trim，不再叠加安全区缩放。

规范依据：[Android 自适应图标](https://developer.android.com/develop/ui/compose/system/icon_design_adaptive)、[Android Studio 图标资源](https://developer.android.com/studio/write/create-app-icons)、[Google Play 图标要求](https://developer.android.com/distribute/google-play/resources/icon-design-specifications)。

## 验证范围

已检查所有导出 PNG 的尺寸、颜色通道、透明通道、商店素材大小、XML 语法、资源引用和前景安全区，并查看 512px 及 48px 裁切效果。没有创建 Android/Gradle 工程，没有执行 APK 构建、模拟器或厂商手机桌面验收；不同桌面和动态主题的最终表现仍需应用集成后验证。

本次在手机独立仓库的 `codex/android-launcher-icon` 分支保存。从本地 `main` 建立隔离 worktree：`/Users/changwenbin/.codex/worktrees/quiet-tv-mobile-android-icon`。该目录包含已提交设计资料，保留用于后续本地合入；工作结束后可由用户按需手动退役，不自动清理。未修改当前原型分支的文件。
