# 文档照片扫描处理工具

把手机/相机拍的文档照片，一键处理成「体积小、文字清晰、摆正、曝光均匀」的版本，方便存档、打印、发送。全程本地离线处理，照片不上传。

## 功能

- **导入**：拖放照片/文件夹到窗口、多选文件、整文件夹导入；支持 JPG / PNG / HEIC / HEIF / WEBP / BMP / TIFF
- **纠偏**：自动透视矫正（梯形拉直）、自动检测倾斜并旋正、手动角度微调（±15°），实时预览
- **曝光增强**：自动提亮 + 白平衡、亮度/对比度微调、锐化补偿
- **输出控制**：彩色 / 灰度 / 黑白二值三种模式、长边像素上限、JPEG 质量
- **实时预览**：原图 | 处理后 并排对比，标注分辨率和体积
- **批量导出**：自动建「文档照片_处理结果」子文件夹，不覆盖原图，带进度提示

详细用法见 [使用说明.txt](使用说明.txt)。

## 直接使用（无需 Python）

到 [Releases 页面](https://github.com/HJ8797/doc-photo-tool/releases/latest) 下载 `DocPhotoScanTool.exe`（单文件，约 80MB），双击即可运行，支持 Win10/11 64 位。exe 已内置 Python 运行环境和全部依赖。

## 从源码运行

需要 Python 3.13，安装依赖：

```bash
pip install numpy opencv-python pillow pillow-heif tkinterdnd2
python app.py
```

## 自己打包成单文件 exe

```bash
pip install pyinstaller
python -m PyInstaller build_exe.spec --clean --noconfirm
```

产物在 `dist/文档照片扫描处理工具.exe`。`build_exe.spec` 已配置好 tkinterdnd2 的 tkdnd 平台文件，保证打包后拖放功能可用。

## 项目结构

| 文件 | 说明 |
|---|---|
| `app.py` | Tkinter 桌面界面：拖放导入、参数面板、实时预览、批量导出 |
| `imageproc.py` | 核心算法：透视矫正、倾斜检测、白平衡、压缩、三种输出模式 |
| `build_exe.spec` | PyInstaller 打包配置 |
| `启动软件.bat` | Windows 源码启动脚本 |
| `create_shortcut.py` | 生成桌面启动快捷方式（可选） |
| `使用说明.txt` | 完整用户手册 |
| `文档照片扫描处理工具.exe` | 打包好的单文件成品 |

## 备注

- 导出到中文/空格路径已验证可正常写入（用 PIL 保存，规避了 `cv2.imwrite` 在 Windows 下静默失败的问题）。
- 源码运行时请在 `app.py` 所在目录执行。
