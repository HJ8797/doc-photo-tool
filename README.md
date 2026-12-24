# 文档照片扫描处理工具

把手机/相机拍的文档照片，一键处理成「体积小、文字清晰、摆正、曝光均匀」的版本，方便存档、打印、发送。全程本地离线处理，照片不上传。

当前版本：**v1.3.0**（Windows 桌面版与安卓版统一版本号）。

## 功能

- **导入**：拖放照片/文件夹到窗口、多选文件、整文件夹导入；支持 JPG / PNG / HEIC / HEIF / WEBP / BMP / TIFF
- **纠偏**：自动透视矫正（梯形拉直）、自动检测倾斜并旋正、手动角度微调（±15°），实时预览
- **曝光增强**：自动提亮 + 白平衡、亮度/对比度微调、锐化补偿
- **输出控制**：彩色 / 灰度 / 黑白二值三种模式、长边像素上限、JPEG 质量、JPG / PNG / PDF 三种导出格式
- **实时预览**：原图 | 处理后 并排对比，标注分辨率和体积
- **批量导出**：JPG/PNG 逐张存入「文档照片_处理结果」子文件夹；PDF 把整批按列表顺序合并成 **一个多页 A4 PDF**（每页等比居中留白，不拉伸），不覆盖原图，带进度提示

详细用法见 [使用说明.txt](使用说明.txt)。

## 直接使用（无需 Python）

到 [Releases 页面](https://github.com/HJ8797/doc-photo-tool/releases/latest) 下载最新版（当前 `v1.3.0`）：

- **Windows 版**：`DocPhotoScanTool-Windows-v1.3.0.exe`（单文件，约 74 MB，Windows 桌面版），双击即可运行，支持 Win10/11 64 位。exe 已内置 Python 运行环境和全部依赖。
- **安卓版**：`DocPhotoScanTool-Android-v1.3.0.apk`（约 110 KB，安卓版），需 Android 10 及以上，允许未知来源安装。

## 从源码运行

需要 Python 3.13，安装依赖：

```bash
pip install PySide6-Essentials numpy opencv-python pillow pillow-heif mozjpeg-lossless-optimization
python app.py
```

界面基于 PySide6（Qt6）实现，拖放由 Qt 原生支持，不再需要 tkinterdnd2。

## 自己打包成单文件 exe

```bash
pip install pyinstaller
python -m PyInstaller build_exe.spec --clean --noconfirm
```

产物在 `dist/文档照片扫描处理工具.exe`，图标取自 `app_icon.ico`。`build_exe.spec` 会调用 `bundle_trim.py` 剔除 exe 里用不到的文件（视频编解码、未用的 Qt 模块/翻译/插件、OpenSSL 等），在不影响功能的前提下把体积从约 114 MB 压到约 74 MB。

## 项目结构

| 文件 | 说明 |
|---|---|
| `app.py` | PySide6 桌面界面：圆角卡片、拖放导入、参数面板、实时预览、批量导出 |
| `imageproc.py` | 核心算法：透视矫正、倾斜检测、白平衡、压缩、三种输出模式 |
| `pdfout.py` | 多页 PDF 导出：A4 白底页面渲染 + JPEG 流直嵌（DCTDecode），流式组装，不依赖第三方 PDF 库 |
| `build_exe.spec` | PyInstaller 打包配置 |
| `bundle_trim.py` | 打包裁剪规则（剔除 exe 内无用的二进制与插件） |
| `app_icon.ico` | 应用图标 |
| `create_shortcut.py` | 生成桌面启动快捷方式（可选） |
| `使用说明.txt` | 完整用户手册（Windows v1.3.0） |
| `android/` | 安卓版源码、构建脚本与说明（v1.3.0） |

> 打包好的 exe / APK 体积较大，不纳入源码仓库，统一在 [Releases](https://github.com/HJ8797/doc-photo-tool/releases) 页面下载；本地打包输出在 `dist/`（已被 `.gitignore` 忽略）。

## 备注

- **v1.3.0 手动裁切纠正（Windows 与安卓双端）**：自动透视检测出的文档四角以绿色手柄叠加在原图上，拖动任一角即可在默认范围基础上纠正并重新透视拉直；支持逐张记忆、恢复默认、应用到全部，预览与 JPG/PNG/PDF 导出同链。安卓端在 `android/` 实现同等能力（触屏手柄拖拽），详见 `android/README.md`。
- **v1.3.0 优化编码（Windows）**：JPG 与 PDF 均使用 4:2:0 色度采样 + `optimize` + `progressive` + MozJPEG 无损再优化，默认 JPEG 质量 82→75；4 张真实 OA 文档照片实测 1428.5 KB → 895.7 KB（-37.3%），平均 SSIM 0.9972、文字锐度比 0.983，输出仍是标准 JPEG，兼容性不变。MozJPEG 扩展缺失时自动降级为纯 Pillow 优化编码，不影响运行。
- **v1.3.0 安卓端编码与 PDF**：JPG 使用自研 4:2:0 + 动态最优 Huffman 编码器（optimize），PDF 以 `/DCTDecode` 直嵌优化后的 JPEG 流（零二次编码），并保留「目标体积 + SSIM 下限」双约束保质缩小；详见 `android/README.md`。
- 导出到中文/空格路径已验证可正常写入（用 PIL 保存，规避了 `cv2.imwrite` 在 Windows 下静默失败的问题）。
- PDF 导出不引入任何第三方 PDF 库：每页是 150dpi 的 A4 白底画布，处理后图片等比居中、四周留约 10mm 白边，JPEG 流直接嵌入 PDF（DCTDecode），因此质量滑块对 PDF 生效，体积接近同等画质 JPG。11 页样例约 1.4 MB。
- 源码运行时请在 `app.py` 所在目录执行。
