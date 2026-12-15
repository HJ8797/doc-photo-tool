# -*- mode: python ; coding: utf-8 -*-
"""PyInstaller 打包配置：把文档照片扫描处理工具打成单个 exe。

用法: python -m PyInstaller build_exe.spec --clean --noconfirm
"""
import os

APP = 'F:\\WorkBuddy\\DocPhotoTool'
SITE = 'F:\\Python313\\Lib\\site-packages'

# tkdnd 的平台文件必须作为数据打进去，否则打包后拖放失效
tkdnd_dir = os.path.join(SITE, 'tkinterdnd2', 'tkdnd')
datas = []
for platform_dir in ['win-x64', 'win-x64-tcl9']:
    src = os.path.join(tkdnd_dir, platform_dir)
    if os.path.isdir(src):
        datas.append((src, os.path.join('tkinterdnd2', 'tkdnd', platform_dir)))

a = Analysis(
    [os.path.join(APP, 'app.py')],
    pathex=[APP],
    binaries=[],
    datas=datas,
    hiddenimports=[
        'imageproc', 'tkinterdnd2', 'pillow_heif',
    ],
    hookspath=[],
    hooksconfig={},
    runtime_hooks=[],
    excludes=[],
    noarchive=False,
)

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
)
