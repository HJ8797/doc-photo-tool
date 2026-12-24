# 文档照片扫描处理工具（安卓版）

桌面版 `F:\WorkBuddy\DocPhotoTool` 的手机/平板移植版。纯 Java + 原生 View，不依赖 Gradle / AndroidX / OpenCV，**APK 约 107 KB**（无原生库、无第三方 UI 框架）。

> 2026-12-15 画质重做：全分辨率解码 + Lanczos3 高质量重采样 + 自研 4:4:4 JPEG 编码器 + 「目标体积 + SSIM 硬约束」保质缩小求解器。
> 2026-12-24 v1.1.0 编码优化：JpegEncoder 升级为 **4:2:0 + 动态最优 Huffman 表（optimize）**，PDF 改为 **DCTDecode JPEG 流直嵌**（零二次编码），与 Windows v2.1 对齐。详见下方「v1.1.0 编码优化与实测」。
> 2026-12-24 v1.2.0 手动裁切纠正：在自动检测的默认四角上叠加可拖拽手柄，支持逐张记忆、恢复默认、应用到全部，与 Windows v2.2 同步。

## 已确认的方案

- 技术路线：纯 Java 自研算法（不使用 OpenCV），核心算法放在 `core` 包、不依赖 Android，可直接在桌面 JVM 上对照 `imageproc.py` 验证。
- 输入：系统相机拍照 + 相册多选（JPG / PNG / WEBP / HEIC；Android 10+ 由 ImageDecoder 原生支持 HEIC，TIFF 无内置解码器故不支持）。
- 输出：JPG（4:2:0 + 动态 Huffman 优化，保质缩小）/ PNG（无损原图档）逐张保存到系统相册 `Pictures/文档照片扫描处理工具`；PDF 按列表顺序把优化后的 JPEG 流直嵌为多页 A4 纵向 PDF，保存到 `Download/文档照片扫描处理工具`；均通过 MediaStore，无需存储权限。
- 保质缩小：目标体积（原图 10%~100%）+ SSIM 下限（0.90~0.99）双约束，优先保留原分辨率，只在编码无法达标时才降长边；达不到目标如实报告，不偷偷降质。
- 裁切纠正：自动透视检测出的文档四角显示在原图上，可拖动任一角手动纠正，重新透视拉直；支持逐张记忆、恢复默认、应用到全部，预览与导出同链。
- 兼容：minSdk 29（Android 10）、targetSdk 34；包名 `com.hj.docscan`，versionName 1.2.0（versionCode 3）。
- 构建：沿用 `F:\WorkBuddy\PhotoCarousel\build.sh` 的命令行链（aapt2 / javac / d8 / zipalign / apksigner），环境在 `F:\WorkBuddy\android-env`。
- 界面：对齐桌面版视觉（深蓝渐变标题栏 `#1B3A63→#2C5282`、浅底 `#F1F4F9`、白色圆角卡片、绿色体积提示），竖屏单列布局。

## 进度

- [x] 第 1 步：工程骨架、主题资源、图标、主界面布局与 `build.sh`。
- [x] 第 2 步：核心算法纯 Java 实现（四边形检测 / 透视 / 倾斜 / 旋转裁边 / 曝光白平衡 / CLAHE / 锐化 / 二值化 / 缩放）。
- [x] 第 3 步：桌面端合成样本量化对照（6 个样本 × 3 种颜色模式）。
- [x] 第 4 步：接入相册多选、系统相机、缩略图列表、防抖预览、参数联动、批量导出（JPG / PNG / 多页 PDF）。
- [x] 第 5 步前半：APK 构建、清单与签名校验、dex 引用检查、文档与真机测试清单。
- [x] 第 6 步：画质重做（4:4:4 编码器、Lanczos3/双三次重采样、全分辨率解码、SSIM 约束求解器、预览/导出同链、界面扩展）与桌面 JVM 量化对照。
- [ ] 第 5 步后半：**真机实测**（本机无模拟器、未连接设备），需装到手机/平板按 `使用说明（安卓版）.txt` 的测试清单核对。

## 代码结构

| 文件 | 说明 |
|---|---|
| `core/Img.java` | 纯 Java 图像容器、INTER_AREA 面积缩放、Lanczos3 可分离重采样、双线性/双三次采样 |
| `core/Filters.java` | 高斯模糊、积分图、自适应阈值、Otsu |
| `core/DocQuad.java` | 连通域 → 凸包 → 四点简化 → 文档四边形检测 |
| `core/Transforms.java` | 旋转（画布扩充 + 双三次）、裁边、透视变换（8×8 解方程 + 逆采样） |
| `core/Skew.java` | 投影剖面方差法倾斜检测 |
| `core/Enhance.java` | 高光纸面白平衡、LAB-L 的 CLAHE（clip 可调）、USM 锐化、灰度/黑白二值 |
| `core/Processor.java` | 主流程，带四边形置信度判定、默认四角与手动四角覆盖、温和增强；缩放交由求解器 |
| `core/JpegEncoder.java` | 纯 Java Baseline JPEG 编码器：4:2:0 + 动态最优 Huffman（optimize），保留 `encode444` 对照接口 |
| `core/PdfWriter.java` | 流式 PDF 组装：A4 白底居中留白 + DCTDecode JPEG 流直嵌，零二次编码 |
| `core/Quality.java` | SSIM（8×8 窗口）与 PSNR 评估 |
| `core/QualityFit.java` | 保质缩小求解器：目标体积 + SSIM 硬约束，搜索 (长边, 编码质量) |
| `ImageIo.java` | Android 侧全分辨率解码（ImageDecoder，EXIF/HEIC）、JPEG 解码回调、4:2:0/PNG 压缩出口 |
| `QuadOverlayView.java` | 原图四角叠加层：遮罩、四边形、手柄绘制与触摸拖拽 |
| `MainActivity.java` | 界面、导入、裁切纠正、防抖预览、保质缩小批量导出与多页 PDF |
| `src/main/res/` | 主题配色、圆角/渐变 drawable、布局、自适应图标 mipmap |
| `tools/` | 桌面 JVM 测试工具与合成样本对照脚本（不进 APK） |

## 桌面端算法对照结论

`tools/对照结果.txt` 与 `tools/对照图.png` 记录 6 个样本（正拍、±7°/±9° 倾斜、梯形透视、偏黄+阴影、低对比噪点）的量化对比：

- 倾斜检测符号与桌面版一致，误差 ≤ 0.2°（-6.90/-6.96、+9.00/+8.99、+3.30/+3.14、-4.00/-3.97、+3.00/+2.93）。
- 两边处理后残余倾斜均为 0°；Java 版因能准确找到文档四边形，会裁掉拍摄背景并拉正，输出更接近「扫描件」，体积普遍更小（例如正拍样本 139.7 KB vs 桌面 263.6 KB）。
- 亮度、锐度处于同一量级；亮度略高（纸面更白），锐度多数更高。
- 面板低对比噪点样本曾出现 CLAHE 网格块效应，已对纸面高光区做混合抑制。
- 三种颜色模式（彩色 / 灰度 / 黑白二值）均验证输出正常，黑白模式只有 2 个灰度级。

## 画质重做与验证结论

用户反馈「转换后图片质量太差、且没有在保证质量的前提下缩小」，根因如下（已逐项修复）：

| 旧问题 | 重做后 |
|---|---|
| 导出解码用 `setTargetSize` 直接压到 2600/长边上限，几何矫正后再二次重采样 | 全分辨率解码，仅内存硬上限内做受控中间缩放 |
| 整数块面积平均 + 双线性，缩小时无抗锯齿 | 小数加权 INTER_AREA、Lanczos3（缩小时展宽滤波核）、双三次采样 |
| `Bitmap.compress(JPEG)` 默认 4:2:0，彩色文字/红章糊边 | 自研 `JpegEncoder` 显式 4:4:4 |
| 长边 + JPEG 质量两个滑块即"缩小"，无任何质量约束 | 目标体积 + SSIM 硬下限双约束，编码→解码→算 SSIM 后否决不达标组合 |
| 预览解码 1400 且不缩放、导出另走一套，所见非所得 | 预览与导出共用 `Processor.process`，预览仅额外降采样显示 |
| 体积减少 % 的分母是"重压后的 src"，不是真实原文件 | 用 `OpenableColumns.SIZE` 的真实原始字节数 |
| 默认强 CLAHE + USM 在低分辨率图上放大噪点 | 温和白平衡(242)/CLAHE(clip 0.7)、锐化限幅 0.35、透视四边形置信度判定 |

桌面 JVM 量化验证（`tools/`）：

- `JpegCheck`：4:4:4 编码器 18/18 编解码校验通过，SOF0 三个分量采样因子均为 `0x11`；高质档 SSIM 0.962~0.990；低对比噪点样本在 q=82/70 掉到 0.85~0.87，印证质量下限的必要性。
- `QualityFit`：6 个合成样本在目标 25%、SSIM≥0.95 下 6/6 达标，且优先保留原分辨率（试验次数多为 1）。
- `QualityCompare`（模拟 2600×3500 级手机文档大图，含文字细线、彩色印章、低对比噪点）：
  - 目标 **50%**：3/3 达标，分辨率保留 **85%**（旧做法固定 2000px，约 57%~67%），还原 SSIM **0.9111~0.9330**（旧做法 0.8440~0.9006），编码 SSIM ≥0.96。
  - 目标 **25%**：激进目标下 A/B 如实标记「达标=false」并保持画质（q=95、SSIM 0.998），C 达标；**绝不偷偷降质**。
  - 对照图 `tools/画质重做对照图.png` 可直观看文字清晰度差异；完整数据见 `tools/画质重做对照结果.txt`。

## 构建

```bash
cd /f/WorkBuddy/DocPhotoScanAndroid
bash build.sh
```

产物：`DocPhotoScanAndroid.apk`（用项目内 `debug.keystore` 签名，仅测试用）。

## 已知限制

- 未做任何真机/模拟器运行验证，需安装后按测试清单核对布局、相机回调、MediaStore 写入与 PDF 打开效果。
- PDF 已改为 DCTDecode JPEG 流直嵌（v1.1.0），不再经系统 `PdfDocument` 二次编码；页面为 A4 纵向、图片按比例居中留 10mm 白边。
- TIFF 不支持；HEIC 依赖系统解码（Android 10+）。
- 超大照片（超过按 `maxMemory` 计算的内存硬上限）会先做一次受控中间缩放再 Lanczos3 重采样；处理可能需数秒。
- 目标体积设得过低时优先保画质并如实报告「未达标」；无法在 SSIM 底线内缩小的照片会跳过并继续批量任务。

## v1.1.0 编码优化与实测（2026-12-24）

对照 Windows 桌面版 v2.1，安卓前期版本（v1.0.0）的 4:4:4 Baseline 固定表编码在同等画质下体积偏大。v1.1.0 做了两项改动：

1. `JpegEncoder`：4:2:0 色度抽样（2×2 平均下采样）+ 两遍编码按符号频数构造动态最优 Huffman 表（限制 ≤16 bit 并留出码空间以避开 JPEG 保留的全 1 码字 0xFFFF）；保留 `encode444` 供画质对照。
2. `PdfWriter`：替代 `PdfDocument.drawBitmap`，将优化后的 JPEG 字节以 `/Filter /DCTDecode` 直接嵌入 A4 页面，零二次编码，PDF 体积≈各页 JPEG 之和 + 约 2 KB 容器开销。

同样 4 张真实 OA 文档照片（统一走 Windows v2.1 `imageproc.process_image` 长边 2000 的输出作共同编码输入，脚本见 `tools/win21_compare/`）：

| 方案 | 合计体积 | 相对安卓改前 q82 | 平均 SSIM | 平均文字锐度比 |
|---|---|---|---|---|
| 安卓改前 4:4:4 q82 | 1416.1 KB | — | 0.9978 | 0.942 |
| 安卓改前 4:4:4 q75 | 1162.5 KB | -17.9% | 0.9970 | 0.928 |
| **安卓改后 4:2:0+opt q82** | **1191.3 KB** | **-15.9%** | **0.9978** | **0.942** |
| **安卓改后 4:2:0+opt q75** | **953.2 KB** | **-32.7%** | **0.9970** | **0.928** |
| Windows v2.1 q82 | 1121.9 KB | -20.8% | 0.9978 | 0.947 |
| Windows v2.1 q75 | 895.7 KB | -36.8% | 0.9970 | 0.932 |

画质指标（SSIM、Laplacian 文字锐度比）在同质量档下与改前完全一致；与 Windows v2.1 的 6.4% 差距来自 progressive 与 MozJPEG Trellis 量化（需 NDK 编 `.so`，暂列二期）。安卓原有的 `QualityFit` 目标体积 + SSIM 硬约束、Lanczos3 与全分辨率解码管线全部保留。

## v1.2.0 手动裁切纠正（2026-12-24，与 Windows v2.2 同步）

- `Processor.Options.quadNorm`：相对坐标四角（8 个 double，左上/右上/右下/左下），`null` 表示沿用自动检测；`Processor.defaultQuadNorm()` 计算默认四角（自动检测失败或置信度不足时退回整图四角）。
- `QuadOverlayView`：在原图预览上绘制四边形、外部半透明遮罩与 4 个可拖动手柄，拖拽时按相对坐标实时回调，松手后自动切回处理后预览。
- 界面「纠偏」卡片新增「裁切纠正 / 恢复默认 / 应用到全部」；逐张按 Uri 记忆四角，JPG / PNG / 多页 PDF 导出各自读取该图四角，与预览完全同链。
- 桌面 JVM 验证脚本：`tools/win21_compare/QuadTest.java`（默认四角、相对/像素换算、手动覆盖重新透视、Options 拷贝、null 保持旧行为全通过）。
