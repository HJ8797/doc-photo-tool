# -*- coding: utf-8 -*-
"""文档照片扫描处理工具 — Windows 桌面界面。

用法: python app.py
拖拽照片进窗口，调参数实时预览，批量导出到新文件夹。
"""
import os
import sys
import threading
import queue
import tempfile

import numpy as np
import cv2
from PIL import Image, ImageTk

try:
    from tkinterdnd2 import TkinterDnD, DND_FILES, COPY
    HAS_DND = True
    DND_ERR = ""
except Exception as e:
    HAS_DND = False
    DND_ERR = str(e)

import tkinter as tk
from tkinter import ttk, filedialog, messagebox

import imageproc as ip

APP_TITLE = "文档照片扫描处理工具  ·  缩小体积 / 纠偏 / 提亮 / 批量"
DEFAULT_OPTS = dict(
    perspective=True, auto_rotate=True, manual_angle=0.0,
    auto_exposure=True, brightness=0, contrast=0, sharpen=0.6,
    color_mode='color', long_side=2000, quality=82, fmt='jpg',
)


class App:
    def __init__(self, root):
        self.root = root
        root.title(APP_TITLE)
        root.geometry("1280x820")
        root.minsize(1000, 700)

        self.opts = dict(DEFAULT_OPTS)
        self.files = []
        self.current = None           # 当前预览文件路径
        self.orig_img = None          # 当前原图 BGR
        self.proc_img = None          # 当前处理后 BGR
        self.preview_task = 0         # 预览任务序号，防竞态
        self.uiq = queue.Queue()      # 后台线程 -> UI 线程
        self._img_refs = []           # 持有 PhotoImage 引用防止被回收

        self._build_ui()
        self._poll_queue()
        if HAS_DND:
            # 递归给所有控件注册拖放目标：tkdnd 的 drop 事件不向父控件冒泡，
            # 只注册根窗口时，落到 Label/Frame 等子控件上的拖放会被吞掉。
            self._register_drop_targets(root)

    # ---------------- UI ----------------
    def _build_ui(self):
        style = ttk.Style()
        try:
            style.theme_use('vista')
        except Exception:
            pass

        # 顶部工具条
        top = ttk.Frame(self.root, padding=(12, 10))
        top.pack(fill='x')
        ttk.Button(top, text="添加照片", command=self.add_files).pack(side='left', padx=(0, 8))
        ttk.Button(top, text="添加文件夹", command=self.add_folder).pack(side='left', padx=(0, 8))
        ttk.Button(top, text="清空列表", command=self.clear_files).pack(side='left')
        hint = "拖放照片或文件夹到窗口即可导入" if HAS_DND else "用上方按钮导入照片"
        ttk.Label(top, text=hint, foreground='#666').pack(side='right')

        # 主体：左参数 / 右预览
        body = ttk.Frame(self.root, padding=(12, 0, 12, 8))
        body.pack(fill='both', expand=True)

        left = ttk.Frame(body, width=330)
        left.pack(side='left', fill='y', padx=(0, 12))
        left.pack_propagate(False)
        self._build_controls(left)

        right = ttk.Frame(body)
        right.pack(side='left', fill='both', expand=True)
        self._build_preview(right)

        # 底部状态栏
        self.status = tk.StringVar(value="就绪")
        bar = ttk.Frame(self.root, padding=(12, 8))
        bar.pack(fill='x')
        ttk.Label(bar, textvariable=self.status, foreground='#444').pack(side='left')
        self.export_btn = ttk.Button(bar, text="批量导出到新文件夹", command=self.export_all)
        self.export_btn.pack(side='right')

    def _build_controls(self, parent):
        # 文件列表
        ttk.Label(parent, text="照片列表（点击预览）", font=('', 10, 'bold')).pack(anchor='w', pady=(0, 6))
        lf = ttk.Frame(parent)
        lf.pack(fill='both', expand=False)
        self.listbox = tk.Listbox(lf, height=8, activestyle='none')
        sb = ttk.Scrollbar(lf, orient='vertical', command=self.listbox.yview)
        self.listbox.config(yscrollcommand=sb.set)
        self.listbox.pack(side='left', fill='both', expand=True)
        sb.pack(side='right', fill='y')
        self.listbox.bind('<<ListboxSelect>>', self.on_select)

        sep = ttk.Separator(parent, orient='horizontal')
        sep.pack(fill='x', pady=12)

        ttk.Label(parent, text="处理参数", font=('', 10, 'bold')).pack(anchor='w', pady=(0, 8))

        # 纠偏
        self.v_persp = tk.BooleanVar(value=self.opts['perspective'])
        self.v_rot = tk.BooleanVar(value=self.opts['auto_rotate'])
        ttk.Checkbutton(parent, text="自动透视矫正（梯形拉直）", variable=self.v_persp,
                        command=self.on_param).pack(anchor='w', pady=2)
        ttk.Checkbutton(parent, text="自动检测倾斜并旋正", variable=self.v_rot,
                        command=self.on_param).pack(anchor='w', pady=2)

        ttk.Label(parent, text="手动旋转角度（逆时针为正）").pack(anchor='w', pady=(8, 2))
        self.v_angle = tk.DoubleVar(value=self.opts['manual_angle'])
        ttk.Scale(parent, from_=-15, to=15, orient='horizontal',
                  variable=self.v_angle, command=self.on_angle).pack(fill='x')
        self.ang_lbl = ttk.Label(parent, text="0.0°")
        self.ang_lbl.pack(anchor='e')

        # 曝光
        self.v_expo = tk.BooleanVar(value=self.opts['auto_exposure'])
        ttk.Checkbutton(parent, text="自动提亮 + 白平衡（推荐）", variable=self.v_expo,
                        command=self.on_param).pack(anchor='w', pady=(10, 4))
        ttk.Label(parent, text="亮度").pack(anchor='w')
        self.v_bright = tk.IntVar(value=self.opts['brightness'])
        ttk.Scale(parent, from_=-80, to=80, orient='horizontal',
                  variable=self.v_bright, command=self.on_param).pack(fill='x')
        ttk.Label(parent, text="对比度").pack(anchor='w')
        self.v_contrast = tk.IntVar(value=self.opts['contrast'])
        ttk.Scale(parent, from_=-80, to=80, orient='horizontal',
                  variable=self.v_contrast, command=self.on_param).pack(fill='x')
        ttk.Label(parent, text="锐化（文字清晰度）").pack(anchor='w')
        self.v_sharp = tk.DoubleVar(value=self.opts['sharpen'])
        ttk.Scale(parent, from_=0, to=2, orient='horizontal',
                  variable=self.v_sharp, command=self.on_param).pack(fill='x')

        # 输出模式
        ttk.Label(parent, text="输出色彩模式", font=('', 10, 'bold')).pack(anchor='w', pady=(12, 4))
        self.v_mode = tk.StringVar(value=self.opts['color_mode'])
        f_mode = ttk.Frame(parent)
        f_mode.pack(fill='x')
        for val, txt in [('color', '彩色'), ('gray', '灰度'), ('bw', '黑白二值')]:
            ttk.Radiobutton(f_mode, text=txt, value=val, variable=self.v_mode,
                            command=self.on_param).pack(side='left', padx=(0, 10))

        # 体积控制
        ttk.Label(parent, text="文件大小控制", font=('', 10, 'bold')).pack(anchor='w', pady=(12, 4))
        ttk.Label(parent, text="长边像素上限（0=不缩放）").pack(anchor='w')
        self.v_long = tk.IntVar(value=self.opts['long_side'])
        ttk.Scale(parent, from_=0, to=4000, orient='horizontal',
                  variable=self.v_long, command=self.on_long).pack(fill='x')
        self.long_lbl = ttk.Label(parent, text="2000 px")
        self.long_lbl.pack(anchor='e')
        ttk.Label(parent, text="JPEG 质量（越低体积越小）").pack(anchor='w')
        self.v_qual = tk.IntVar(value=self.opts['quality'])
        ttk.Scale(parent, from_=40, to=98, orient='horizontal',
                  variable=self.v_qual, command=self.on_qual).pack(fill='x')
        self.qual_lbl = ttk.Label(parent, text="82")
        self.qual_lbl.pack(anchor='e')

    def _build_preview(self, parent):
        paned = ttk.PanedWindow(parent, orient='horizontal')
        paned.pack(fill='both', expand=True)
        self.orig_frame = ttk.LabelFrame(paned, text=" 原图 ", padding=6)
        self.proc_frame = ttk.LabelFrame(paned, text=" 处理后（实时预览） ", padding=6)
        paned.add(self.orig_frame, weight=1)
        paned.add(self.proc_frame, weight=1)
        self.orig_lbl = tk.Label(self.orig_frame, text="未选择照片", anchor='center',
                                 background='#2b2b2b', foreground='#aaa')
        self.proc_lbl = tk.Label(self.proc_frame, text="—", anchor='center',
                                 background='#2b2b2b', foreground='#aaa')
        self.orig_lbl.pack(fill='both', expand=True)
        self.proc_lbl.pack(fill='both', expand=True)
        self.info_lbl = ttk.Label(parent, text="", foreground='#666')
        self.info_lbl.pack(anchor='w', pady=(6, 0))

    # ---------------- 文件导入 ----------------
    def add_files(self):
        paths = filedialog.askopenfilename(multiple=True, title="选择照片", filetypes=[
            ("图片", "*.jpg *.jpeg *.png *.heic *.heif *.bmp *.webp *.tif *.tiff"),
            ("所有文件", "*.*")])
        if paths:
            self.add_paths(paths)

    def add_folder(self):
        d = filedialog.askdirectory(title="选择照片文件夹")
        if d:
            self.add_paths([d])

    def _register_drop_targets(self, widget):
        """把 widget 及其所有后代注册为文件拖放目标。

        tkdnd 的 <<Drop>> 事件不会从子控件冒泡到父控件，所以必须逐个注册；
        否则拖到预览 Label、Frame 等子控件上时不会触发回调。
        """
        try:
            widget.drop_target_register(DND_FILES)
            widget.dnd_bind('<<Drop>>', self.on_drop)
        except Exception:
            pass
        for child in widget.winfo_children():
            self._register_drop_targets(child)

    def on_drop(self, event):
        try:
            paths = self._parse_drop(event.data)
            if paths:
                self.add_paths(paths)
        except Exception as e:
            self.status.set(f"拖放导入失败: {e}")
        # tkdnd 要求 <<Drop>> 回调返回动作，否则部分平台视为拒绝
        return COPY

    def _parse_drop(self, raw):
        # tkdnd 在 Windows 上给的数据：含空格路径用 {} 包裹，多个路径空格分隔。
        # 不能用 tk.splitlist——它会把未包裹的 C:\Users\... 里的反斜杠当转义拆坏。
        if not raw:
            return []
        import re
        paths = []
        for m in re.finditer(r'\{([^}]*)\}|"([^"]*)"|(\S+)', raw):
            val = m.group(1) if m.group(1) is not None else (
                  m.group(2) if m.group(2) is not None else m.group(3))
            if val:
                paths.append(val)
        return paths

    def add_paths(self, paths):
        added = 0
        for p in paths:
            p = p.strip().strip('"')
            if os.path.isdir(p):
                for name in sorted(os.listdir(p)):
                    fp = os.path.join(p, name)
                    if os.path.isfile(fp) and ip.is_image(fp):
                        if fp not in self.files:
                            self.files.append(fp); added += 1
            elif os.path.isfile(p) and ip.is_image(p):
                if p not in self.files:
                    self.files.append(p); added += 1
        self._refresh_list()
        self.status.set(f"已导入 {added} 张，共 {len(self.files)} 张")
        if self.files and self.current is None:
            self.listbox.selection_set(0)
            self.on_select(None)

    def clear_files(self):
        self.files.clear()
        self.current = None
        self.orig_img = None
        self.proc_img = None
        self._refresh_list()
        self.orig_lbl.config(text="未选择照片", image='')
        self.proc_lbl.config(text="—", image='')
        self.info_lbl.config(text="")
        self.status.set("列表已清空")

    def _refresh_list(self):
        self.listbox.delete(0, 'end')
        for f in self.files:
            self.listbox.insert('end', os.path.basename(f))

    def on_select(self, event):
        sel = self.listbox.curselection()
        if not sel:
            return
        idx = sel[0]
        if idx >= len(self.files):
            return
        path = self.files[idx]
        self.current = path
        self.status.set(f"载入: {os.path.basename(path)}")
        # 后台解码，避免界面卡住
        def work():
            try:
                img = ip.load_image(path)
                self.uiq.put(('loaded', path, img))
            except Exception as e:
                self.uiq.put(('error', str(e)))
        threading.Thread(target=work, daemon=True).start()

    # ---------------- 参数回调 ----------------
    def _sync_opts(self):
        self.opts['perspective'] = self.v_persp.get()
        self.opts['auto_rotate'] = self.v_rot.get()
        self.opts['manual_angle'] = self.v_angle.get()
        self.opts['auto_exposure'] = self.v_expo.get()
        self.opts['brightness'] = int(self.v_bright.get())
        self.opts['contrast'] = int(self.v_contrast.get())
        self.opts['sharpen'] = self.v_sharp.get()
        self.opts['color_mode'] = self.v_mode.get()
        self.opts['long_side'] = int(self.v_long.get())
        self.opts['quality'] = int(self.v_qual.get())

    def on_param(self):
        self._sync_opts()
        self._refresh_preview()

    def on_angle(self, v):
        self.ang_lbl.config(text=f"{float(v):+.1f}°")
        self.on_param()

    def on_long(self, v):
        self.long_lbl.config(text=("不缩放" if int(v) == 0 else f"{int(v)} px"))
        self.on_param()

    def on_qual(self, v):
        self.qual_lbl.config(text=str(int(v)))
        self.on_param()

    # ---------------- 预览 ----------------
    def _refresh_preview(self):
        if self.orig_img is None:
            return
        self.preview_task += 1
        task = self.preview_task
        opts = dict(self.opts)
        img = self.orig_img
        def work():
            try:
                out = ip.process_image(img, opts)
                self.uiq.put(('preview', task, out, opts))
            except Exception as e:
                self.uiq.put(('error', str(e)))
        threading.Thread(target=work, daemon=True).start()

    def _show_image(self, label, img_bgr):
        if img_bgr is None:
            return
        # 按 label 当前可用空间缩放显示
        w = max(label.winfo_width(), 320)
        h = max(label.winfo_height(), 320)
        rgb = cv2.cvtColor(img_bgr, cv2.COLOR_BGR2RGB)
        pil = Image.fromarray(rgb)
        pil.thumbnail((w - 12, h - 12), Image.LANCZOS)
        tkimg = ImageTk.PhotoImage(pil)
        self._img_refs.append(tkimg)
        if len(self._img_refs) > 8:
            self._img_refs = self._img_refs[-8:]
        label.config(image=tkimg, text="")

    def _poll_queue(self):
        try:
            while True:
                item = self.uiq.get_nowait()
                kind = item[0]
                if kind == 'loaded':
                    _, path, img = item
                    if path != self.current:
                        continue
                    self.orig_img = img
                    self._show_image(self.orig_lbl, img)
                    kb = ip.estimate_size_kb(img, 95)
                    self.info_lbl.config(
                        text=f"原图: {img.shape[1]}×{img.shape[0]}  ·  约 {kb:.0f} KB")
                    self._refresh_preview()
                elif kind == 'preview':
                    _, task, out, opts = item
                    if task != self.preview_task:
                        continue
                    self.proc_img = out
                    self._show_image(self.proc_lbl, out)
                    kb = ip.estimate_size_kb(out, opts['quality'])
                    mode = {'color': '彩色', 'gray': '灰度', 'bw': '黑白二值'}[opts['color_mode']]
                    self.info_lbl.config(
                        text=f"原图: {self.orig_img.shape[1]}×{self.orig_img.shape[0]}  ·  约 "
                             f"{ip.estimate_size_kb(self.orig_img,95):.0f} KB"
                             f"    →    处理后: {out.shape[1]}×{out.shape[0]}  ·  约 {kb:.0f} KB"
                             f"  [{mode}]")
                elif kind == 'error':
                    messagebox.showerror("错误", item[1])
                elif kind == 'progress':
                    self.status.set(f"导出中… {item[1]}/{item[2]}")
                elif kind == 'done':
                    self.export_btn.config(state='normal')
                    ok, fail, save_dir = item[1], item[2], item[3]
                    self.status.set(f"导出完成: 成功 {ok} 张, 失败 {fail} 张")
                    messagebox.showinfo("完成", f"成功导出 {ok} 张到:\n{save_dir}"
                                        + (f"\n失败 {fail} 张" if fail else ""))
        except queue.Empty:
            pass
        self.root.after(80, self._poll_queue)

    # ---------------- 导出 ----------------
    def export_all(self):
        if not self.files:
            messagebox.showwarning("提示", "请先导入照片")
            return
        self._sync_opts()
        out_dir = filedialog.askdirectory(title="选择导出文件夹（将新建子文件夹保存结果）")
        if not out_dir:
            return
        save_dir = os.path.join(out_dir, "文档照片_处理结果")
        os.makedirs(save_dir, exist_ok=True)
        opts = dict(self.opts)
        files = list(self.files)
        fmt = opts.get('fmt', 'jpg')
        self.export_btn.config(state='disabled')
        self.status.set(f"开始导出 {len(files)} 张…")

        def work():
            ok = 0
            fail = 0
            for i, f in enumerate(files):
                try:
                    img = ip.load_image(f)
                    out = ip.process_image(img, opts)
                    name = os.path.splitext(os.path.basename(f))[0] + '.' + fmt
                    path = os.path.join(save_dir, name)
                    # 重名加序号
                    n = 1
                    while os.path.exists(path):
                        path = os.path.join(save_dir, f"{os.path.splitext(os.path.basename(f))[0]}_{n}.{fmt}")
                        n += 1
                    ip.save_image(out, path, quality=opts['quality'], fmt=fmt)
                    ok += 1
                    self.uiq.put(('progress', i + 1, len(files)))
                except Exception:
                    fail += 1
            self.uiq.put(('done', ok, fail, save_dir))

        threading.Thread(target=work, daemon=True).start()

def main():
    if HAS_DND:
        root = TkinterDnD.Tk()
    else:
        root = tk.Tk()
    App(root)
    root.mainloop()


if __name__ == '__main__':
    main()
