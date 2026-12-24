# -*- mode: python ; coding: utf-8 -*-
"""PyInstaller 打包配置：把文档照片扫描处理工具打成单个 exe（PySide6 版，瘦身）。

用法: python -m PyInstaller build_exe.spec --clean --noconfirm
裁剪规则见 bundle_trim.py（剔除视频编解码、未用 Qt 模块/翻译/插件、
HEIC 编码器、OpenSSL 等，功能不受影响）。
"""
import os
import sys
import importlib.util

APP = 'F:\\WorkBuddy\\DocPhotoTool'
if APP not in sys.path:
    sys.path.insert(0, APP)
from bundle_trim import trim

# MozJPEG 无损优化扩展（cffi 编译的 .pyd 需显式带入打包产物）
_mlo_spec = importlib.util.find_spec('mozjpeg_lossless_optimization')
MOZJPEG_BIN = []
if _mlo_spec and _mlo_spec.submodule_search_locations:
    _pyd = os.path.join(next(iter(_mlo_spec.submodule_search_locations)), '_mozjpeg_opti.pyd')
    if os.path.exists(_pyd):
        MOZJPEG_BIN = [(_pyd, 'mozjpeg_lossless_optimization')]

a = Analysis(
    [os.path.join(APP, 'app.py')],
    pathex=[APP],
    binaries=MOZJPEG_BIN,
    datas=[],
    hiddenimports=[
        'imageproc', 'pdfout', 'pillow_heif',
        'mozjpeg_lossless_optimization', 'cffi', 'pycparser',
    ],
    hookspath=[],
    hooksconfig={},
    runtime_hooks=[],
    excludes=[
        'tkinter', '_tkinter', 'tkinterdnd2',
        'PySide6.QtNetwork', 'PySide6.QtSvg',
        'ssl', '_ssl',
        'PIL.AvifImagePlugin', 'PIL.ImageTk',
    ],
    noarchive=False,
    optimize=2,
)

# 剔除 exe 内用不到的二进制/数据文件
a.binaries = trim(a.binaries)
a.datas = trim(a.datas)

pyz = PYZ(a.pure)

exe = EXE(
    pyz,
    a.scripts,
    a.binaries,
    a.datas,
    [],
    name='文档照片扫描处理工具',
    debug=False,
    bootloader_ignore_signals=False,
    strip=False,
    upx=False,
    upx_exclude=[],
    runtime_tmpdir=None,
    console=False,          # 无黑色控制台窗口
    disable_windowed_traceback=False,
    argv_emulation=False,
    target_arch=None,
    codesign_identity=None,
    entitlements_file=None,
    icon=os.path.join(APP, 'app_icon.ico'),
)
