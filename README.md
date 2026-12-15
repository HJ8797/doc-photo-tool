# 文档照片扫描处理工具（Windows 桌面版 + 安卓版）

把手机/相机拍的文档照片，一键处理成「体积小、文字清晰、摆正、曝光均匀」的版本，方便存档、打印、发送。**全程本地离线处理，照片不上传**，两个版本算法对齐、界面风格一致。

## 下载成品

到 [Releases 页面](https://github.com/HJ8797/doc-photo-tool/releases/latest) 下载：

| 成品 | 文件 | 说明 |
|---|---|---|
| Windows 桌面版 | `DocPhotoScanTool-Windows-v1.1.0.exe` | 单文件约 76 MB，Win10/11 64 位，双击即用，内置 Python 与全部依赖 |
| 安卓版 | `DocPhotoScanTool-Android-v1.1.0.apk` | 约 99 KB，Android 10 (API 29) 及以上，安装后无需任何权限 |

仓库内 `android/DocPhotoScanAndroid.apk` 另存有一份 APK，便于直接下载。

## 功能

- **导入**：桌面版支持拖放照片/文件夹、多选、整文件夹导入；安卓版支持系统相机拍照、相册一次多选
- **纠偏**：自动透视矫正（梯形拉直）、自动检测倾斜并旋正、手动角度微调（±15°）
- **画质**：自动提亮 + 纸面白平衡、亮度/对比度、锐化补偿；安卓版采用 Lanczos3/双三次高质量重采样与自研 4:4:4 JPEG 编码
- **模式**：彩色 / 灰度 / 黑白二值
- **保质缩小**：安卓版提供「目标体积 + SSIM 质量下限」双约束，自动搜索参数，达不到目标如实标记未达标，绝不偷偷降质
- **导出**：JPG / PNG / PDF 三种格式；PDF 按列表顺序合并为一个多页 A4 PDF（每页等比居中留白）
- **批量与预览**：实时原图/处理后对比、批量导出进度、单张失败自动跳过

详细用法见 [使用说明.txt](使用说明.txt) 与 [安卓版使用说明](android/使用说明（安卓版）.txt)。

## 桌面版源码运行与打包

需要 Python 3.13：

```bash
pip install PySide6-Essentials numpy opencv-python pillow pillow-heif
python app.py
```

打包成单文件 exe：

```bash
pip install pyinstaller
python -m PyInstaller build_exe.spec --clean --noconfirm
```

`build_exe.spec` 调用 `bundle_trim.py` 剔除无用二进制与插件，在保证功能的前提下把体积从约 114 MB 压到约 76 MB。`pdfout.py` 自组装 PDF（A4 白底 + JPEG DCTDecode 直嵌），不依赖第三方 PDF 库。

## 安卓版构建

见 [android/README.md](android/README.md)。纯 Java + 原生 Android View，不依赖 Gradle / AndroidX / OpenCV：

```bash
bash android/build.sh
```

产物 `android/DocPhotoScanAndroid.apk`。测试签名仅用于开发分发，正式发布请更换签名密钥。

## 目录结构

| 路径 | 说明 |
|---|---|
| `app.py` / `imageproc.py` / `pdfout.py` | 桌面版界面、核心算法、多页 PDF 导出 |
| `build_exe.spec` / `bundle_trim.py` | 打包与瘦身配置 |
| `使用说明.txt` | 桌面版用户手册 |
| `android/` | 安卓版完整源码、资源、构建脚本、APK 与说明 |
| `android/tools/` | 桌面 JVM 算法验证工具与画质对照结果 |

## 验证情况

- 桌面版：137/137 全格式回归通过；正式 PDF 版 exe 启动正常，PyMuPDF 校验 11 页 A4 PDF 页序逐字节一致
- 安卓版：4:4:4 编码器 18/18 编解码校验通过；保质缩小求解器 6/6 达标；新旧画质对照（目标 50%）还原 SSIM 0.911~0.933、分辨率保留 85%，详见 `android/tools/画质重做对照结果.txt`
- 安卓版真机/模拟器实测仍待补充

## 备注

- 安卓版不支持 TIFF / AVIF；HEIC 由系统 Android 10+ 解码
- exe 与 APK 均为测试签名，杀毒软件可能误报
- 仓库只含源码、说明与成品，不含任何账号凭据
