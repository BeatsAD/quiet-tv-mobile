# 手机助手缺省插画资源

2026-11-03。输入为用户提供的 tinified.zip 中9张透明PNG；原文件未覆盖。最终App资源位于 res/drawable-nodpi/qt_empty_*.webp。

| 场景 | 压缩PNG字节 | App WebP字节 |
| --- | ---: | ---: |
| connection | 215743 | 30438 |
| folder | 198246 | 24968 |
| media | 230774 | 28538 |
| settings | 215235 | 22508 |
| pending | 257413 | 26688 |
| search | 227868 | 25186 |
| apps | 212588 | 26692 |
| records | 220765 | 26990 |
| authorization | 181126 | 23728 |

总计：1,959,758 → 235,736字节，减少87.97%。PNG原尺寸约1500×1049；App资源600×420，WebP质量88/method6，透明通道与同尺寸参考逐像素一致。只压缩颜色，保留透明边缘；没有把图片压成不透明背景。

选择依据：600px PNG为1,202,640字节；无损WebP为822,658字节；WebP质量82为209,450字节，仅比88再少26,286字节。常规显示200×140dp，600px覆盖3倍像素密度；当前Motorola400dpi对应500×350实际显示像素。进一步降低尺寸或质量收益较小，保留88的细节。

运行时：EmptyStateArtwork在Dispatchers.IO解码当前插画，使用固定200×140dp容器和0.5绘制不透明度，仅影响插画；文字和按钮不变淡。源资源仍保留完整Alpha，避免重复乘半。资源随APK内置，不从MasterGo或网络加载。当前Motorola实测每张解码1,008,000字节、2.65～3.43毫秒；原图按4字节像素估算约6.29MB。此采样不代表冷启动基准，详见[手机记录](../../../docs/EMPTY_STATE_ILLUSTRATIONS.zh-CN.md)。

技术依据：[Android图片尺寸优化](https://developer.android.com/develop/ui/views/graphics/reduce-image-sizes)、[WebP透明通道压缩](https://developers.google.com/speed/webp/docs/compression)、[Compose资源加载](https://developer.android.com/develop/ui/compose/resources)。

压缩候选、ZIP摘要、质量对比与设备记录保留于本工作区忽略目录 output/empty-illustrations/。没有修改原始ZIP、原始设计素材或电视端工程。
