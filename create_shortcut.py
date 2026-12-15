# -*- coding: utf-8 -*-
"""创建直接指向 python 的启动快捷方式，绕过对 .bat 双击的拦截。"""
import os
import pythoncom
import win32com.client

pythoncom.CoInitialize()
shell = win32com.client.Dispatch('WScript.Shell')

# 用 pythonw.exe 启动，没有黑色控制台窗口；不存在则退回 python.exe
py = r'F:\Python313\pythonw.exe'
if not os.path.exists(py):
    py = r'F:\Python313\python.exe'
app = r'F:\WorkBuddy\DocPhotoTool\app.py'
work = r'F:\WorkBuddy\DocPhotoTool'

targets = [
    r'C:\Users\hj\Desktop\文档照片扫描处理工具.lnk',
    r'F:\WorkBuddy\DocPhotoTool\双击这里启动.lnk',
]
for lnk in targets:
    sc = shell.CreateShortCut(lnk)
    sc.TargetPath = py
    sc.Arguments = '"' + app + '"'
    sc.WorkingDirectory = work
    sc.IconLocation = r'F:\Python313\python.exe,0'
    sc.Description = '文档照片扫描处理工具 - 纠偏/提亮/压缩/批量'
    sc.Save()
    print('已创建:', lnk)
    print('  目标:', py, '参数:', sc.Arguments)
pythoncom.CoUninitialize()
