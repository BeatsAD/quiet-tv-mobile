# QuietTV 图标质感版 v2

日期：2026-11-02

根据用户提供的 Mac 图标参考，调整为浅蓝缎面材质、柔和倒角、轻微浮雕、左上高光和细腻接触阴影。保留原有电视外框、Q 形收笔、独立底座及深蓝色系。

由内置 image_gen 基于上一版图标和本轮参考图编辑生成，最终提示词见 [generation-prompt.txt](generation-prompt.txt)。生成原稿保存在 `source/imagegen-material-master.png`，其他 PNG 为同一原稿的尺寸导出或遮罩预览，保留生成的材质细节。

| 文件 | 用途 |
| --- | --- |
| `quiettv-icon-material-1024.png` | 1024 × 1024 高清方形图标 |
| `quiettv-icon-material-512.png` | 512 × 512 sRGB、32 位 PNG |
| `preview/rounded-square.png` | 圆角桌面预览 |
| `preview/circle.png` | 圆形桌面预览 |
| `source/imagegen-material-master.png` | 未缩放的生成原稿 |

本轮交付用于审阅图标质感。完整方形 PNG 使用满幅背景；圆角和圆形文件仅为遮罩预览。原平面版及其 Android 自适应分层资源保留原样，本轮未将材质图重新拆成独立前景、背景和单色层，不能将旧的 `android/res/` 视为已更新到 v2。

已检查 PNG 尺寸、sRGB 色彩空间、透明通道和缩略图可读性，并核对压缩包。未接入应用、生成 APK 或进行手机桌面真机验收。
