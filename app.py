# -*- coding: utf-8 -*-
"""文档照片扫描处理工具 — PySide6 现代界面。

用法: python app.py
拖拽照片进窗口，调参数实时预览，批量导出到新文件夹。
"""
import os
import sys
import math
import queue
import threading
import tempfile

import numpy as np
import cv2
from PIL import Image, ImageDraw

from PySide6.QtCore import Qt, QTimer, QSize, QPointF, QRect
from PySide6.QtGui import (QFont, QFontMetrics, QIcon, QPixmap, QImage,
                           QPainter, QColor, QPen, QBrush, QPainterPath)
from PySide6.QtWidgets import (
    QApplication, QMainWindow, QWidget, QFrame, QLabel, QPushButton,
    QVBoxLayout, QHBoxLayout, QScrollArea, QListWidget, QListWidgetItem,
    QCheckBox, QSlider, QFileDialog, QMessageBox, QGraphicsDropShadowEffect,
    QButtonGroup, QSizePolicy,
)

import imageproc as ip
import pdfout

APP_TITLE = "文档照片扫描处理工具 v1.3.0"
DEFAULT_OPTS = dict(
    perspective=True, auto_rotate=True, manual_angle=0.0,
    auto_exposure=True, brightness=0, contrast=0, sharpen=0.6,
    color_mode='color', long_side=2000, quality=75, fmt='jpg',
)

# ---- 配色（对照界面设计简图：浅底 + 深蓝主色）----
NAVY = '#1b3a63'
NAVY_2 = '#2c5282'
BG = '#f1f4f9'
CARD = '#ffffff'
BORDER = '#e6ebf3'
TEXT = '#2b3445'
MUTED = '#7a8698'
GREEN = '#2f855a'
FONT = 'Microsoft YaHei UI'

QSS = """
* { font-family: "Microsoft YaHei UI", "Microsoft YaHei", "Segoe UI"; outline: none; }
QMainWindow, QWidget#root, QWidget#content { background: #f1f4f9; }
QWidget { color: #2b3445; }
QLabel { background: transparent; color: #2b3445; font-size: 12px; }
QLabel#muted { color: #7a8698; font-size: 12px; }
QLabel#value { color: #2c5282; font-size: 12px; font-weight: bold; }
QLabel#cardTitle { color: #2c5282; font-size: 13px; font-weight: bold; }
QLabel#appTitle { color: #ffffff; font-size: 16px; font-weight: bold; }
QLabel#appSub { color: #bcd0e8; font-size: 11px; }
QLabel#logo { background: #ffffff; color: #1b3a63; border-radius: 8px;
              font-size: 18px; font-weight: bold; }
QLabel#paneTitle { color: #35435a; font-size: 13px; font-weight: bold; }
QLabel#paneHint { color: #94a0b2; font-size: 13px; }
QLabel#info { color: #7a8698; font-size: 12px; }
QLabel#save { color: #2f855a; font-size: 12px; font-weight: bold; }
QLabel#status { color: #7a8698; font-size: 12px; }
QLabel#tagBefore { background: #f1f3f7; color: #8a97a8; border-radius: 10px;
                   padding: 2px 9px; font-size: 11px; }
QLabel#tagAfter { background: #e3f3ea; color: #2f855a; border-radius: 10px;
                  padding: 2px 9px; font-size: 11px; }

QFrame#header { background: qlineargradient(x1:0, y1:0, x2:1, y2:0,
                stop:0 #1b3a63, stop:1 #2c5282); border: none; }
QFrame#card { background: #ffffff; border: 1px solid #e6ebf3; border-radius: 10px; }
QFrame#paneCanvas { background: #f4f6fa; border: none; border-radius: 8px; }
QFrame#sepBar { background: #2c5282; border: none; border-radius: 2px; }

QPushButton { border: none; background: transparent; }
QPushButton#primary { background: #2c5282; color: #ffffff; border-radius: 7px;
                      padding: 7px 16px; font-size: 13px; font-weight: bold; }
QPushButton#primary:hover { background: #234474; }
QPushButton#primary:pressed { background: #1b3a63; }
QPushButton#primary:disabled { background: #a9b7c9; color: #eef2f8; }
QPushButton#normal { background: #ffffff; color: #35435a; border: 1px solid #d5deea;
                     border-radius: 7px; padding: 7px 14px; font-size: 13px; }
QPushButton#normal:hover { background: #f1f5fa; border-color: #bccbdd; }
QPushButton#normal:pressed { background: #e8eef7; }
QPushButton#ghost { background: transparent; color: #7a8698; border: none;
                    border-radius: 7px; padding: 7px 12px; font-size: 13px; }
QPushButton#ghost:hover { background: #eef2f8; color: #526179; }
QPushButton#export { background: qlineargradient(x1:0, y1:0, x2:1, y2:0,
                     stop:0 #2563a8, stop:1 #2c7fb8); color: #ffffff; border: none;
                     border-radius: 8px; padding: 10px 26px; font-size: 14px;
                     font-weight: bold; }
QPushButton#export:hover { background: qlineargradient(x1:0, y1:0, x2:1, y2:0,
                           stop:0 #1f558f, stop:1 #256ba0); }
QPushButton#export:disabled { background: #a9b7c9; color: #eef2f8; }
QPushButton#segBtn { background: #ffffff; color: #6b7890; border: 1px solid #dde5ef;
                     border-radius: 6px; padding: 4px 0; font-size: 12px; }
QPushButton#segBtn:hover { background: #f5f8fc; }
QPushButton#segBtn:checked { background: #eaf2fb; color: #1e3a5f;
                             border: 1px solid #9dc0e8; font-weight: bold; }

QCheckBox { color: #526179; font-size: 12px; spacing: 7px; background: transparent; }
QCheckBox::indicator { width: 15px; height: 15px; border: 1px solid #b9c6d6;
                       border-radius: 4px; background: #ffffff; }
QCheckBox::indicator:hover { border-color: #7fa6d4; }
QCheckBox::indicator:checked { background: #2c5282; border-color: #2c5282;
                               image: url("@CHECK@"); }

QSlider::groove:horizontal { height: 5px; background: #e6ebf3; border-radius: 2px; }
QSlider::sub-page:horizontal { background: #9dc0e8; border-radius: 2px; }
QSlider::add-page:horizontal { background: #e6ebf3; border-radius: 2px; }
QSlider::handle:horizontal { width: 13px; height: 13px; margin: -5px 0;
                             border-radius: 7px; background: #ffffff;
                             border: 2px solid #2c5282; }
QSlider::handle:horizontal:hover { border-color: #1b3a63; }

QListWidget#fileList { background: #ffffff; border: none; padding: 2px; }
QListWidget#fileList::item { height: 36px; margin: 1px 2px; border-radius: 6px; }
QListWidget#fileList::item:hover { background: #f5f8fc; }
QListWidget#fileList::item:selected { background: #eaf2fb; }

QScrollArea { background: transparent; border: none; }
QScrollBar:vertical { background: transparent; width: 8px; margin: 0px; }
QScrollBar::handle:vertical { background: #cfd8e6; border-radius: 4px; min-height: 30px; }
QScrollBar::handle:vertical:hover { background: #b3c1d6; }
QScrollBar::add-line:vertical, QScrollBar::sub-line:vertical { height: 0px; background: transparent; }
QScrollBar::add-page:vertical, QScrollBar::sub-page:vertical { background: transparent; }
QScrollBar:horizontal { height: 0px; }

#fileRow { background: transparent; }
#fileThumb { background: qlineargradient(x1:0, y1:0, x2:1, y2:1,
            stop:0 #e8eef6, stop:1 #cfd9e6); border-radius: 5px;
            color: #5b6a80; font-size: 13px; font-weight: bold; }
#fileName { color: #475569; font-size: 12px; background: transparent; }
#fileSize { color: #9aa7b6; font-size: 11px; background: transparent; }
"""


def _check_icon_path():
    """QSS 复选框勾号需要图片文件，运行时用 Pillow 画一张白勾到临时目录。"""
    path = os.path.join(tempfile.gettempdir(), 'docphoto_check.png')
    try:
        im = Image.new('RGBA', (28, 28), (0, 0, 0, 0))
        d = ImageDraw.Draw(im)
        d.line([(6, 14), (12, 20), (22, 8)], fill=(255, 255, 255, 235),
               width=3, joint='curve')
        im.save(path)
    except Exception:
        pass
    return path.replace('\\', '/')


def apply_theme(app):
    app.setFont(QFont(FONT, 9))
    app.setStyleSheet(QSS.replace('@CHECK@', _check_icon_path()))


def app_icon():
    pm = QPixmap(64, 64)
    pm.fill(Qt.GlobalColor.transparent)
    p = QPainter(pm)
    p.setRenderHint(QPainter.RenderHint.Antialiasing)
    p.setPen(Qt.PenStyle.NoPen)
    p.setBrush(QColor(NAVY_2))
    p.drawRoundedRect(4, 4, 56, 56, 14, 14)
    p.setPen(QColor('#ffffff'))
    p.setFont(QFont(FONT, 24, QFont.Weight.Bold))
    p.drawText(pm.rect(), Qt.AlignmentFlag.AlignCenter, "▤")
    p.end()
    return QIcon(pm)


def _shadow(widget, blur=28, dy=6, alpha=34):
    eff = QGraphicsDropShadowEffect(widget)
    eff.setBlurRadius(blur)
    eff.setOffset(0, dy)
    eff.setColor(QColor(30, 58, 95, alpha))
    widget.setGraphicsEffect(eff)


class FileRow(QWidget):
    """照片列表的自定义行：图标 + 文件名 + 大小。"""

    def __init__(self, name, size_text):
        super().__init__()
        self.setObjectName('fileRow')
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        lay = QHBoxLayout(self)
        lay.setContentsMargins(6, 3, 8, 3)
        lay.setSpacing(8)
        icon = QLabel("▤")
        icon.setObjectName('fileThumb')
        icon.setFixedSize(26, 26)
        icon.setAlignment(Qt.AlignmentFlag.AlignCenter)
        fm = QFontMetrics(QFont(FONT, 9))
        name_lbl = QLabel(fm.elidedText(name, Qt.TextElideMode.ElideMiddle, 156))
        name_lbl.setObjectName('fileName')
        name_lbl.setToolTip(name)
        size_lbl = QLabel(size_text)
        size_lbl.setObjectName('fileSize')
        size_lbl.setAlignment(Qt.AlignmentFlag.AlignRight | Qt.AlignmentFlag.AlignVCenter)
        lay.addWidget(icon)
        lay.addWidget(name_lbl, 1)
        lay.addWidget(size_lbl)


class QuadCanvas(QLabel):
    """图片显示区 + 可拖拽的四个裁切角点（相对坐标 0..1）。"""

    HANDLE = 7
    HIT = 15

    def __init__(self, placeholder):
        super().__init__(placeholder)
        self.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.quad = None
        self.editable = False
        self.on_change = None
        self._drag = -1
        self._rect = QRect()

    def setPixmap(self, pix):
        if pix is None or pix.isNull():
            self._rect = QRect()
            super().setPixmap(QPixmap())
            return
        w = max(self.width() - 4, 60)
        h = max(self.height() - 4, 60)
        scaled = pix.scaled(w, h, Qt.AspectRatioMode.KeepAspectRatio,
                            Qt.TransformationMode.SmoothTransformation)
        super().setPixmap(scaled)
        ox = (self.width() - scaled.width()) // 2
        oy = (self.height() - scaled.height()) // 2
        self._rect = QRect(ox, oy, scaled.width(), scaled.height())
        self.update()

    def _to_widget(self, u, v):
        r = self._rect
        return QPointF(r.left() + u * r.width(), r.top() + v * r.height())

    def _to_norm(self, pos):
        r = self._rect
        if r.width() <= 0 or r.height() <= 0:
            return None
        return (max(0.0, min(1.0, (pos.x() - r.left()) / r.width())),
                max(0.0, min(1.0, (pos.y() - r.top()) / r.height())))

    def paintEvent(self, event):
        super().paintEvent(event)
        if not self.quad or not self.editable or self._rect.width() <= 0:
            return
        pts = [self._to_widget(u, v) for u, v in self.quad]
        inner = QPainterPath()
        inner.moveTo(pts[0])
        for pt in pts[1:]:
            inner.lineTo(pt)
        inner.closeSubpath()
        outer = QPainterPath()
        outer.addRect(self._rect)
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        p.fillPath(outer.subtracted(inner), QColor(10, 24, 40, 110))
        col = QColor('#22a06b')
        p.setPen(QPen(QColor(255, 255, 255), 4))
        p.drawPath(inner)
        p.setPen(QPen(col, 2))
        p.drawPath(inner)
        for i, pt in enumerate(pts):
            p.setBrush(QBrush(QColor('#f59e0b') if i == self._drag else col))
            p.setPen(QPen(QColor(255, 255, 255), 2))
            p.drawEllipse(pt, self.HANDLE, self.HANDLE)
        p.end()

    def mousePressEvent(self, event):
        if self.editable and self.quad and event.button() == Qt.MouseButton.LeftButton:
            pos = event.position()
            for i, (u, v) in enumerate(self.quad):
                pt = self._to_widget(u, v)
                if math.hypot(pt.x() - pos.x(), pt.y() - pos.y()) <= self.HIT:
                    self._drag = i
                    self.setCursor(Qt.CursorShape.ClosedHandCursor)
                    self.grabMouse()
                    self.update()
                    return
        super().mousePressEvent(event)

    def mouseMoveEvent(self, event):
        pos = event.position()
        if self._drag >= 0 and self.quad:
            n = self._to_norm(pos)
            if n is not None:
                q = list(self.quad)
                q[self._drag] = n
                self.quad = q
                self.update()
                if self.on_change:
                    self.on_change(q)
            return
        if self.editable and self.quad:
            hit = any(math.hypot(self._to_widget(u, v).x() - pos.x(),
                                 self._to_widget(u, v).y() - pos.y()) <= self.HIT
                      for u, v in self.quad)
            self.setCursor(Qt.CursorShape.OpenHandCursor if hit
                           else Qt.CursorShape.ArrowCursor)
        super().mouseMoveEvent(event)

    def mouseReleaseEvent(self, event):
        if self._drag >= 0:
            self._drag = -1
            self.setCursor(Qt.CursorShape.ArrowCursor)
            self.releaseMouse()
            self.update()
            return
        super().mouseReleaseEvent(event)


class PreviewPane(QFrame):
    """原图 / 处理后 的大图预览卡片。"""

    def __init__(self, caption, tag_name, placeholder):
        super().__init__()
        self.setObjectName('card')
        _shadow(self)
        self._pix = None
        self._placeholder = placeholder

        lay = QVBoxLayout(self)
        lay.setContentsMargins(0, 0, 0, 0)
        lay.setSpacing(0)

        cap = QWidget()
        cap.setFixedHeight(38)
        h = QHBoxLayout(cap)
        h.setContentsMargins(14, 0, 10, 0)
        title = QLabel(caption)
        title.setObjectName('paneTitle')
        self.tag = QLabel("—")
        self.tag.setObjectName(tag_name)
        self.tag.setAlignment(Qt.AlignmentFlag.AlignCenter)
        h.addWidget(title)
        h.addStretch()
        h.addWidget(self.tag)
        lay.addWidget(cap)

        wrap = QWidget()
        wl = QVBoxLayout(wrap)
        wl.setContentsMargins(8, 0, 8, 8)
        canvas = QFrame()
        canvas.setObjectName('paneCanvas')
        cl = QVBoxLayout(canvas)
        cl.setContentsMargins(12, 12, 12, 12)
        self.img_label = QuadCanvas(placeholder)
        self.img_label.setObjectName('paneHint')
        cl.addWidget(self.img_label)
        wl.addWidget(canvas)
        lay.addWidget(wrap, 1)

    def set_np(self, img_bgr):
        if img_bgr is None:
            return
        rgb = cv2.cvtColor(img_bgr, cv2.COLOR_BGR2RGB)
        h, w, ch = rgb.shape
        rgb = np.ascontiguousarray(rgb)
        qimg = QImage(rgb.data, w, h, ch * w, QImage.Format.Format_RGB888).copy()
        self._pix = QPixmap.fromImage(qimg)
        self._render()

    def _render(self):
        if self._pix is None:
            return
        self.img_label.setPixmap(self._pix)

    def set_quad(self, quad, editable):
        self.img_label.quad = quad
        self.img_label.editable = editable
        self.img_label.update()

    def resizeEvent(self, event):
        super().resizeEvent(event)
        self._render()

    def clear(self):
        self._pix = None
        self.img_label.setPixmap(QPixmap())
        self.img_label.setText(self._placeholder)
        self.set_quad(None, False)
        self.tag.setText("—")


class MainWindow(QMainWindow):
    def __init__(self):
        super().__init__()
        self.setWindowTitle(APP_TITLE)
        self.setWindowIcon(app_icon())
        self.resize(1280, 820)
        self.setMinimumSize(1080, 700)
        self.setAcceptDrops(True)

        self.opts = dict(DEFAULT_OPTS)
        self.files = []
        self.current = None
        self.orig_img = None
        self.proc_img = None
        self.preview_task = 0
        self.quad_overrides = {}      # 文件路径 -> 相对四角 [(u,v)*4]
        self.auto_quad = None         # 当前图的自动默认四角
        self._quad_calc_task = 0
        self.uiq = queue.Queue()
        self.exporting = False

        root = QWidget()
        root.setObjectName('root')
        self.setCentralWidget(root)
        main = QVBoxLayout(root)
        main.setContentsMargins(0, 0, 0, 0)
        main.setSpacing(0)

        main.addWidget(self._build_header())

        content = QWidget()
        content.setObjectName('content')
        cl = QVBoxLayout(content)
        cl.setContentsMargins(14, 12, 14, 12)
        cl.setSpacing(10)
        cl.addWidget(self._build_toolbar())

        body = QHBoxLayout()
        body.setSpacing(14)
        body.addWidget(self._build_left(), 0)
        body.addLayout(self._build_right(), 1)
        cl.addLayout(body, 1)

        cl.addWidget(self._build_footer())
        main.addWidget(content, 1)
        self._update_fmt_ui()

        self._preview_timer = QTimer(self)
        self._preview_timer.setSingleShot(True)
        self._preview_timer.timeout.connect(self._refresh_preview)
        self._timer = QTimer(self)
        self._timer.timeout.connect(self._poll_queue)
        self._timer.start(50)

    # ---------------- UI 构建 ----------------
    def _build_header(self):
        h = QFrame()
        h.setObjectName('header')
        h.setFixedHeight(54)
        lay = QHBoxLayout(h)
        lay.setContentsMargins(18, 0, 18, 0)
        lay.setSpacing(10)
        logo = QLabel("▤")
        logo.setObjectName('logo')
        logo.setFixedSize(30, 30)
        logo.setAlignment(Qt.AlignmentFlag.AlignCenter)
        lay.addWidget(logo)
        texts = QVBoxLayout()
        texts.setContentsMargins(0, 0, 0, 0)
        texts.setSpacing(0)
        title = QLabel(APP_TITLE)
        title.setObjectName('appTitle')
        sub = QLabel("缩小体积 · 纠偏 · 提亮 · 批量")
        sub.setObjectName('appSub')
        texts.addWidget(title)
        texts.addWidget(sub)
        lay.addLayout(texts)
        lay.addStretch()
        return h

    def _build_toolbar(self):
        card = QFrame()
        card.setObjectName('card')
        _shadow(card, blur=18, dy=4, alpha=22)
        lay = QHBoxLayout(card)
        lay.setContentsMargins(12, 10, 16, 10)
        lay.setSpacing(10)

        btn_add = QPushButton("＋ 添加照片")
        btn_add.setObjectName('primary')
        btn_add.setFixedHeight(34)
        btn_add.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_add.clicked.connect(self.add_files)

        btn_folder = QPushButton("▣ 添加文件夹")
        btn_folder.setObjectName('normal')
        btn_folder.setFixedHeight(34)
        btn_folder.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_folder.clicked.connect(self.add_folder)

        btn_clear = QPushButton("✕ 清空列表")
        btn_clear.setObjectName('ghost')
        btn_clear.setFixedHeight(34)
        btn_clear.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_clear.clicked.connect(self.clear_files)

        hint = QLabel("⇩ 也可把照片 / 文件夹拖到窗口任意位置")
        hint.setObjectName('muted')

        lay.addWidget(btn_add)
        lay.addWidget(btn_folder)
        lay.addWidget(btn_clear)
        lay.addStretch()
        lay.addWidget(hint)
        return card

    def _section(self, parent_layout, title):
        card = QFrame()
        card.setObjectName('card')
        _shadow(card, blur=20, dy=4, alpha=22)
        v = QVBoxLayout(card)
        v.setContentsMargins(12, 7, 12, 8)
        v.setSpacing(3)
        head = QHBoxLayout()
        head.setSpacing(6)
        head.setContentsMargins(0, 0, 0, 2)
        bar = QFrame()
        bar.setObjectName('sepBar')
        bar.setFixedSize(3, 12)
        lbl = QLabel(title)
        lbl.setObjectName('cardTitle')
        head.addWidget(bar)
        head.addWidget(lbl)
        head.addStretch()
        v.addLayout(head)
        parent_layout.addWidget(card)
        return v

    def _make_slider(self, layout, text, vmin, vmax, value, fmt, val_width=54):
        row = QHBoxLayout()
        row.setContentsMargins(0, 0, 0, 0)
        row.setSpacing(8)
        lbl = QLabel(text)
        lbl.setObjectName('muted')
        lbl.setFixedWidth(58)
        slider = QSlider(Qt.Orientation.Horizontal)
        slider.setRange(vmin, vmax)
        slider.setValue(value)
        slider.setFixedHeight(20)
        val = QLabel(fmt(value))
        val.setObjectName('value')
        val.setFixedWidth(val_width)
        val.setAlignment(Qt.AlignmentFlag.AlignRight | Qt.AlignmentFlag.AlignVCenter)
        row.addWidget(lbl)
        row.addWidget(slider, 1)
        row.addWidget(val)
        layout.addLayout(row)

        def changed(v):
            val.setText(fmt(v))
            self.on_param()

        slider.valueChanged.connect(changed)
        return slider

    def _checkbox(self, layout, text, checked):
        cb = QCheckBox(text)
        cb.setChecked(checked)
        cb.setCursor(Qt.CursorShape.PointingHandCursor)
        cb.stateChanged.connect(lambda _s: self.on_param())
        layout.addWidget(cb)
        return cb

    def _build_left(self):
        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setFrameShape(QFrame.Shape.NoFrame)
        scroll.setFixedWidth(332)
        scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        scroll.setStyleSheet(
            "QScrollArea{background:transparent;border:none;}"
            "QScrollArea > QWidget > QWidget{background:transparent;}")

        inner = QWidget()
        inner.setObjectName('scrollInner')
        inner.setStyleSheet("#scrollInner{background:transparent;}")
        v = QVBoxLayout(inner)
        v.setContentsMargins(2, 2, 10, 4)
        v.setSpacing(7)

        # 1. 照片列表
        card = self._section(v, "照片列表")
        self.file_list = QListWidget()
        self.file_list.setObjectName('fileList')
        self.file_list.setFixedHeight(96)
        self.file_list.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        self.file_list.setVerticalScrollMode(QListWidget.ScrollMode.ScrollPerPixel)
        self.file_list.currentRowChanged.connect(self.on_select)
        card.addWidget(self.file_list)
        tip = QLabel("点击文件名预览 · 支持批量导出")
        tip.setObjectName('muted')
        card.addWidget(tip)

        # 2. 纠偏
        card = self._section(v, "纠偏")
        self.cb_persp = self._checkbox(card, "自动透视矫正（梯形拉直）",
                                       self.opts['perspective'])
        self.cb_rot = self._checkbox(card, "自动检测倾斜并旋正",
                                     self.opts['auto_rotate'])
        self.s_angle = self._make_slider(
            card, "手动角度", -150, 150, 0,
            lambda x: "%+.1f°" % (x / 10.0), val_width=48)

        qtip = QLabel("在原图拖动绿色四角，可手动纠正裁切范围")
        qtip.setObjectName('muted')
        qtip.setWordWrap(True)
        card.addWidget(qtip)
        qrow = QHBoxLayout()
        qrow.setSpacing(6)
        qrow.setContentsMargins(0, 0, 0, 3)
        self.btn_quad_reset = QPushButton("恢复默认裁切")
        self.btn_quad_all = QPushButton("应用到全部")
        for b in (self.btn_quad_reset, self.btn_quad_all):
            b.setObjectName('segBtn')
            b.setFixedHeight(26)
            b.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)
            b.setCursor(Qt.CursorShape.PointingHandCursor)
            qrow.addWidget(b)
        self.btn_quad_reset.clicked.connect(self.reset_quad)
        self.btn_quad_all.clicked.connect(self.apply_quad_all)
        card.addLayout(qrow)

        # 3. 曝光与画质
        card = self._section(v, "曝光与画质")
        self.cb_expo = self._checkbox(card, "自动提亮 + 白平衡（推荐）",
                                      self.opts['auto_exposure'])
        self.s_bright = self._make_slider(
            card, "亮度", -80, 80, self.opts['brightness'],
            lambda x: "%+d" % x, val_width=40)
        self.s_contrast = self._make_slider(
            card, "对比度", -80, 80, self.opts['contrast'],
            lambda x: "%+d" % x, val_width=40)
        self.s_sharp = self._make_slider(
            card, "锐化", 0, 200, int(round(self.opts['sharpen'] * 100)),
            lambda x: "%.1f" % (x / 100.0), val_width=40)

        # 4. 输出
        card = self._section(v, "输出")
        mode_lbl = QLabel("色彩模式")
        mode_lbl.setObjectName('muted')
        card.addWidget(mode_lbl)
        seg = QHBoxLayout()
        seg.setSpacing(6)
        seg.setContentsMargins(0, 0, 0, 3)
        self.mode_group = QButtonGroup(self)
        self.mode_group.setExclusive(True)
        self.mode_btns = {}
        for val, txt in [('color', '彩色'), ('gray', '灰度'), ('bw', '黑白二值')]:
            b = QPushButton(txt)
            b.setObjectName('segBtn')
            b.setCheckable(True)
            b.setFixedHeight(26)
            b.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)
            b.setCursor(Qt.CursorShape.PointingHandCursor)
            self.mode_group.addButton(b)
            self.mode_btns[val] = b
            seg.addWidget(b)
            b.clicked.connect(lambda _c=False: self.on_param())
        self.mode_btns['color'].setChecked(True)
        card.addLayout(seg)
        self.s_long = self._make_slider(
            card, "长边上限", 0, 4000, self.opts['long_side'],
            lambda x: "不缩放" if x == 0 else "%d px" % x, val_width=58)
        self.s_qual = self._make_slider(
            card, "JPEG质量", 40, 98, self.opts['quality'],
            lambda x: str(x), val_width=34)

        fmt_lbl = QLabel("导出格式")
        fmt_lbl.setObjectName('muted')
        card.addWidget(fmt_lbl)
        fseg = QHBoxLayout()
        fseg.setSpacing(6)
        fseg.setContentsMargins(0, 0, 0, 3)
        self.fmt_group = QButtonGroup(self)
        self.fmt_group.setExclusive(True)
        self.fmt_btns = {}
        for val, txt in [('jpg', 'JPG'), ('png', 'PNG'), ('pdf', 'PDF')]:
            b = QPushButton(txt)
            b.setObjectName('segBtn')
            b.setCheckable(True)
            b.setFixedHeight(26)
            b.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)
            b.setCursor(Qt.CursorShape.PointingHandCursor)
            self.fmt_group.addButton(b)
            self.fmt_btns[val] = b
            fseg.addWidget(b)
            b.clicked.connect(lambda _c=False: self._on_fmt_changed())
        self.fmt_btns['jpg'].setChecked(True)
        card.addLayout(fseg)
        self.fmt_tip = QLabel("")
        self.fmt_tip.setObjectName('muted')
        self.fmt_tip.setWordWrap(True)
        card.addWidget(self.fmt_tip)

        v.addStretch()
        scroll.setWidget(inner)
        return scroll

    def _build_right(self):
        right = QVBoxLayout()
        right.setContentsMargins(0, 0, 2, 0)
        right.setSpacing(8)

        panes = QHBoxLayout()
        panes.setSpacing(14)
        self.orig_pane = PreviewPane("原图（可拖四角纠正）", "tagBefore", "拖放照片到这里")
        self.proc_pane = PreviewPane("处理后（实时预览）", "tagAfter", "—")
        self.orig_pane.img_label.on_change = self.on_quad_changed
        panes.addWidget(self.orig_pane, 1)
        panes.addWidget(self.proc_pane, 1)
        right.addLayout(panes, 1)

        info = QHBoxLayout()
        info.setContentsMargins(2, 0, 2, 0)
        self.info_lbl = QLabel("")
        self.info_lbl.setObjectName('info')
        self.save_lbl = QLabel("")
        self.save_lbl.setObjectName('save')
        info.addWidget(self.info_lbl)
        info.addStretch()
        info.addWidget(self.save_lbl)
        right.addLayout(info)
        return right

    def _build_footer(self):
        card = QFrame()
        card.setObjectName('card')
        _shadow(card, blur=18, dy=4, alpha=22)
        lay = QHBoxLayout(card)
        lay.setContentsMargins(16, 9, 12, 9)
        lay.setSpacing(12)
        self.status_lbl = QLabel("就绪")
        self.status_lbl.setObjectName('status')
        self.export_btn = QPushButton("批量导出到新文件夹")
        self.export_btn.setObjectName('export')
        self.export_btn.setFixedHeight(40)
        self.export_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.export_btn.clicked.connect(self.export_all)
        lay.addWidget(self.status_lbl)
        lay.addStretch()
        lay.addWidget(self.export_btn)
        return card

    def set_status(self, text):
        self.status_lbl.setText(text)

    # ---------------- 文件导入 ----------------
    def add_files(self):
        paths, _ = QFileDialog.getOpenFileNames(
            self, "选择照片", "",
            "图片 (*.jpg *.jpeg *.png *.heic *.heif *.bmp *.webp *.tif *.tiff);;所有文件 (*.*)")
        if paths:
            self.add_paths(paths)

    def add_folder(self):
        d = QFileDialog.getExistingDirectory(self, "选择照片文件夹")
        if d:
            self.add_paths([d])

    def add_paths(self, paths):
        added = 0
        for p in paths:
            p = p.strip().strip('"')
            if os.path.isdir(p):
                try:
                    names = sorted(os.listdir(p))
                except Exception:
                    names = []
                for name in names:
                    fp = os.path.join(p, name)
                    if os.path.isfile(fp) and ip.is_image(fp):
                        if fp not in self.files:
                            self.files.append(fp)
                            added += 1
            elif os.path.isfile(p) and ip.is_image(p):
                if p not in self.files:
                    self.files.append(p)
                    added += 1
        self._refresh_list()
        self.set_status(f"已导入 {added} 张，共 {len(self.files)} 张")
        if self.files and self.current is None:
            self.file_list.setCurrentRow(0)

    def clear_files(self):
        if self.exporting:
            return
        self.files.clear()
        self.current = None
        self.orig_img = None
        self.proc_img = None
        self.quad_overrides.clear()
        self.auto_quad = None
        self._quad_calc_task += 1
        self.preview_task += 1
        self._refresh_list()
        self.orig_pane.clear()
        self.proc_pane.clear()
        self.info_lbl.setText("")
        self.save_lbl.setText("")
        self.set_status("列表已清空")

    def _refresh_list(self):
        self.file_list.blockSignals(True)
        self.file_list.clear()
        for f in self.files:
            item = QListWidgetItem(self.file_list)
            item.setSizeHint(QSize(0, 36))
            try:
                size = os.path.getsize(f)
            except Exception:
                size = 0
            self.file_list.setItemWidget(item, FileRow(os.path.basename(f),
                                                       self._fmt_size(size)))
        self.file_list.blockSignals(False)

    @staticmethod
    def _fmt_size(n):
        if n >= 1024 * 1024:
            return "%.1fM" % (n / 1024.0 / 1024.0)
        if n >= 1024:
            return "%.0fK" % (n / 1024.0)
        return "%dB" % n

    def on_select(self, row):
        if row < 0 or row >= len(self.files) or self.exporting:
            return
        path = self.files[row]
        self.current = path
        self.auto_quad = None
        self._apply_quad_overlay()
        self.set_status(f"载入: {os.path.basename(path)}")

        def work():
            try:
                img = ip.load_image(path)
                self.uiq.put(('loaded', path, img))
            except Exception as e:
                self.uiq.put(('error', str(e)))

        threading.Thread(target=work, daemon=True).start()

    # ---------------- 拖放 ----------------
    def _drop_paths(self, event):
        md = event.mimeData()
        if not md.hasUrls():
            return []
        return [u.toLocalFile() for u in md.urls() if u.isLocalFile()]

    def dragEnterEvent(self, event):
        if event.mimeData().hasUrls():
            event.acceptProposedAction()

    def dragMoveEvent(self, event):
        if event.mimeData().hasUrls():
            event.acceptProposedAction()

    def dropEvent(self, event):
        paths = self._drop_paths(event)
        if paths:
            self.add_paths(paths)
            event.acceptProposedAction()

    # ---------------- 参数 ----------------
    def _current_fmt(self):
        for val, b in self.fmt_btns.items():
            if b.isChecked():
                return val
        return 'jpg'

    def _update_fmt_ui(self):
        fmt = self._current_fmt()
        self.export_btn.setText(
            "导出为多页 PDF" if fmt == 'pdf' else "批量导出到新文件夹")
        self.fmt_tip.setText({
            'jpg': "逐张导出 JPG 到「文档照片_处理结果」子文件夹",
            'png': "逐张导出 PNG（无损，JPEG质量不生效）",
            'pdf': "整批按列表顺序合并为 1 个多页 A4 PDF",
        }[fmt])

    def _on_fmt_changed(self):
        self._update_fmt_ui()
        self._sync_opts()

    def _sync_opts(self):
        self.opts['perspective'] = self.cb_persp.isChecked()
        self.opts['auto_rotate'] = self.cb_rot.isChecked()
        self.opts['manual_angle'] = self.s_angle.value() / 10.0
        self.opts['auto_exposure'] = self.cb_expo.isChecked()
        self.opts['brightness'] = self.s_bright.value()
        self.opts['contrast'] = self.s_contrast.value()
        self.opts['sharpen'] = self.s_sharp.value() / 100.0
        for val, b in self.mode_btns.items():
            if b.isChecked():
                self.opts['color_mode'] = val
                break
        self.opts['long_side'] = self.s_long.value()
        self.opts['quality'] = self.s_qual.value()
        self.opts['fmt'] = self._current_fmt()
        self._apply_quad_overlay()

    # ---------------- 手动裁切四角 ----------------
    def on_quad_changed(self, quad):
        if self.current is None:
            return
        self.quad_overrides[self.current] = [tuple(p) for p in quad]
        self.on_param()

    def reset_quad(self):
        if self.current is None:
            return
        self.quad_overrides.pop(self.current, None)
        self._apply_quad_overlay()
        self.on_param()
        self.set_status("已恢复自动裁切范围")

    def apply_quad_all(self):
        quad = self.quad_overrides.get(self.current) or self.auto_quad
        if quad is None or not self.files:
            return
        for f in self.files:
            self.quad_overrides[f] = [tuple(p) for p in quad]
        self._apply_quad_overlay()
        self.on_param()
        self.set_status(f"已将当前裁切范围应用到全部 {len(self.files)} 张")

    def _quad_for(self, path, img):
        """返回该图的像素四角；无手动覆盖时返回 None（沿用自动检测）。"""
        q = self.quad_overrides.get(path)
        return ip.quad_to_pixels(q, img.shape[1], img.shape[0]) if q else None

    def _apply_quad_overlay(self):
        q = self.quad_overrides.get(self.current) or self.auto_quad
        self.orig_pane.set_quad(q, bool(q) and self.opts.get('perspective', True))

    def _calc_default_quad(self, path, img):
        self._quad_calc_task += 1
        task = self._quad_calc_task

        def work():
            try:
                q = ip.default_quad(img)
            except Exception:
                q = None
            self.uiq.put(('auto_quad', task, path, q))

        threading.Thread(target=work, daemon=True).start()

    def on_param(self, *_args):
        self._sync_opts()
        if self.orig_img is not None and not self.exporting:
            self._preview_timer.start(120)

    # ---------------- 预览 ----------------
    def _refresh_preview(self):
        if self.orig_img is None:
            return
        self.preview_task += 1
        task = self.preview_task
        opts = dict(self.opts)
        img = self.orig_img
        if self.current and opts.get('perspective', True):
            q = self._quad_for(self.current, img)
            if q is not None:
                opts['quad'] = q

        def work():
            try:
                out = ip.process_image(img, opts)
                self.uiq.put(('preview', task, out, opts))
            except Exception as e:
                self.uiq.put(('error', str(e)))

        threading.Thread(target=work, daemon=True).start()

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
                    self.orig_pane.set_np(img)
                    kb = ip.estimate_size_kb(img, 95)
                    self.orig_pane.tag.setText(self._fmt_tag(kb))
                    self.info_lbl.setText(
                        f"原图 {img.shape[1]}×{img.shape[0]} · 约 {kb:.0f} KB")
                    self.save_lbl.setText("")
                    self.auto_quad = None
                    self._apply_quad_overlay()
                    self._calc_default_quad(path, img)
                    self._refresh_preview()
                elif kind == 'auto_quad':
                    _, task, path, q = item
                    if task != self._quad_calc_task or path != self.current:
                        continue
                    self.auto_quad = q
                    self._apply_quad_overlay()
                elif kind == 'preview':
                    _, task, out, opts = item
                    if task != self.preview_task:
                        continue
                    self.proc_img = out
                    self.proc_pane.set_np(out)
                    kb = ip.estimate_size_kb(out, opts['quality'])
                    orig_kb = ip.estimate_size_kb(self.orig_img, 95)
                    mode = {'color': '彩色', 'gray': '灰度',
                            'bw': '黑白二值'}[opts['color_mode']]
                    self.proc_pane.tag.setText(self._fmt_tag(kb))
                    self.info_lbl.setText(
                        f"原图 {self.orig_img.shape[1]}×{self.orig_img.shape[0]} · 约 {orig_kb:.0f} KB"
                        f"   →   处理后 {out.shape[1]}×{out.shape[0]} · 约 {kb:.0f} KB [{mode}]")
                    if orig_kb > 0:
                        cut = (1 - kb / orig_kb) * 100
                        if cut >= 1:
                            self.save_lbl.setStyleSheet("color:#2f855a;")
                            self.save_lbl.setText(f"体积减少 {cut:.0f}%")
                        elif cut <= -1:
                            self.save_lbl.setStyleSheet("color:#c05621;")
                            self.save_lbl.setText(f"体积增加 {abs(cut):.0f}%")
                        else:
                            self.save_lbl.setText("体积基本不变")
                elif kind == 'error':
                    QMessageBox.critical(self, "错误", str(item[1]))
                elif kind == 'progress':
                    self.set_status(f"导出中… {item[1]}/{item[2]}")
                elif kind == 'done':
                    self.exporting = False
                    self.export_btn.setEnabled(True)
                    ok, fail, target, fmt, err = item[1:]
                    if err:
                        self.set_status("导出失败")
                        QMessageBox.critical(self, "错误", err)
                    elif fmt == 'pdf':
                        self.set_status(f"已生成 {ok} 页 PDF"
                                        + (f"，失败 {fail} 张" if fail else ""))
                        QMessageBox.information(
                            self, "完成",
                            f"已生成 {ok} 页多页 PDF（A4，按列表顺序）:\n{target}"
                            + (f"\n失败 {fail} 张" if fail else ""))
                    else:
                        self.set_status(f"导出完成: 成功 {ok} 张, 失败 {fail} 张")
                        QMessageBox.information(
                            self, "完成",
                            f"成功导出 {ok} 张到:\n{target}"
                            + (f"\n失败 {fail} 张" if fail else ""))
        except queue.Empty:
            pass

    @staticmethod
    def _fmt_tag(kb):
        if kb >= 1024:
            return "约 %.1f MB" % (kb / 1024.0)
        return "约 %.0f KB" % kb

    # ---------------- 导出 ----------------
    def export_all(self):
        if not self.files:
            QMessageBox.warning(self, "提示", "请先导入照片")
            return
        if self.exporting:
            return
        self._sync_opts()
        opts = dict(self.opts)
        files = list(self.files)
        fmt = opts.get('fmt', 'jpg')
        save_dir = None
        if fmt == 'pdf':
            target, _ = QFileDialog.getSaveFileName(
                self, "保存多页 PDF（整批合并）", "文档照片扫描结果.pdf",
                "PDF 文件 (*.pdf)")
            if not target:
                return
            if not target.lower().endswith('.pdf'):
                target += '.pdf'
        else:
            out_dir = QFileDialog.getExistingDirectory(
                self, "选择导出文件夹（将新建子文件夹保存结果）")
            if not out_dir:
                return
            save_dir = os.path.join(out_dir, "文档照片_处理结果")
            os.makedirs(save_dir, exist_ok=True)
            target = save_dir

        self.exporting = True
        self.export_btn.setEnabled(False)
        self.set_status(
            f"开始生成 {len(files)} 页 PDF…" if fmt == 'pdf'
            else f"开始导出 {len(files)} 张…")

        def work():
            ok = 0
            fail = 0
            err = None
            try:
                if fmt == 'pdf':
                    # 流式写：每处理完一张就编码成一页 JPEG 写入，不在内存堆大图
                    writer = pdfout.PdfWriter(target)
                    try:
                        for i, f in enumerate(files):
                            try:
                                img = ip.load_image(f)
                                o = dict(opts)
                                q = self._quad_for(f, img)
                                if q is not None and o.get('perspective', True):
                                    o['quad'] = q
                                out = ip.process_image(img, o)
                                writer.add_page(pdfout.render_page(
                                    out, quality=opts['quality']))
                                ok += 1
                            except Exception:
                                fail += 1
                            self.uiq.put(('progress', i + 1, len(files)))
                        writer.close()
                    except Exception as e:
                        writer._discard()
                        err = str(e)
                else:
                    for i, f in enumerate(files):
                        try:
                            img = ip.load_image(f)
                            o = dict(opts)
                            q = self._quad_for(f, img)
                            if q is not None and o.get('perspective', True):
                                o['quad'] = q
                            out = ip.process_image(img, o)
                            base = os.path.splitext(os.path.basename(f))[0]
                            path = os.path.join(save_dir, base + '.' + fmt)
                            n = 1
                            while os.path.exists(path):
                                path = os.path.join(save_dir, f"{base}_{n}.{fmt}")
                                n += 1
                            ip.save_image(out, path, quality=opts['quality'], fmt=fmt)
                            ok += 1
                            self.uiq.put(('progress', i + 1, len(files)))
                        except Exception:
                            fail += 1
            except Exception as e:
                err = str(e)
            self.uiq.put(('done', ok, fail, target, fmt, err))

        threading.Thread(target=work, daemon=True).start()

    def closeEvent(self, event):
        self._timer.stop()
        self._preview_timer.stop()
        event.accept()


def main():
    app = QApplication(sys.argv)
    apply_theme(app)
    win = MainWindow()
    win.show()
    sys.exit(app.exec())


if __name__ == '__main__':
    main()
