# 搜索雷达素材记录

日期：2026-11-03。用户选择本轮按显示顺序的第一张方案，参考副本为[search-radar-selected.png](references/search-radar-selected.png)。原始生成文件为`exec-da161c60-8727-4bf2-a9c0-1c2e15eec5d0.png`，来源目录`/Users/changwenbin/.codex/generated_images/01a1a078-5a64-75f1-8b3e-3d8f77740636/`。参考仅供开发对照，不进入APK或可交互界面。

## 运行素材

| 素材 | 原始生成 | 大小 | SHA-256 |
| --- | --- | --- | --- |
| `public/assets/quiettv/radar-grid.png` | `01a1a0bc-8bae-7823-a5d0-647fa956692d/exec-5cef320d-8e5b-4551-aa78-4f43886b12b3.png` | 1254×1254 RGBA，341037字节 | `0ca7c1df060aee23d37a70982c2ae7f9b05cc5dba20c897b246a73585abdfbd1` |
| `public/assets/quiettv/radar-sweep.png` | `01a1a0bc-be20-7cc2-9a47-4d66e6100b67/exec-b5fb1bc8-e949-422e-955a-9245b3e51761.png` | 1254×1254 RGBA，317786字节 | `ebd155bb6cac749fe7740afd297f86b98c94b3e831194157a0df49649025ce3a` |

原始生成相对路径均位于`/Users/changwenbin/.codex/generated_images/`。素材使用内置ImageGen生成，原字节复制到原型及Android `drawable-nodpi/qt_radar_grid.png`、`qt_radar_sweep.png`；未用脚本绘制、重采样或改写素材。显示时只读取alpha并按主题着色。

网格提示要点：透明正方形、三个同心细圆、轻微十字轴、四向短刻度，无文字、背景、设备图标或扫描层。首轮缩小后环线太淡，最终重新生成更清晰的高alpha线条。网格外环实际圆心约(624.87,630.74)，半径473.80px；108px显示画布对应约81.6px外环直径。

扫描提示要点：透明正方形、蓝色柔和约70°扇面，中心旋转顶点与向12点方向的亮前沿，无环线、刻度、文字或设备。实际中心约(627,627)，外缘半径约515px；97px显示画布对应约79.7px可见直径。初始显示旋转45°，随后2秒线性旋转一圈。

中心电视复用既有图标库与原生资源，图案不承载设备在线/连接成功含义。行为与检查见[design-qa.md](../design-qa.md)。
