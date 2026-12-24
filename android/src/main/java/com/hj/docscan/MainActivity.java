package com.hj.docscan;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.hj.docscan.core.Img;
import com.hj.docscan.core.JpegEncoder;
import com.hj.docscan.core.PdfWriter;
import com.hj.docscan.core.Processor;
import com.hj.docscan.core.QualityFit;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 主界面：导入 → 预览 → 调参 → 保质缩小批量导出（JPG / PNG / 多页 PDF）。 */
public class MainActivity extends Activity {

    private static final int REQ_ALBUM = 1, REQ_CAPTURE = 2;
    private static final String ALBUM_DIR = "Pictures/文档照片扫描处理工具";
    private static final String DOWNLOAD_DIR = "Download/文档照片扫描处理工具";
    private static final int MIN_LONG_SIDE = 1000;
    private static final int MAX_FIT_TRIALS = 18;

    /** 分段单选控件，对应桌面版的选中浅蓝底 + 加粗。 */
    private static class Seg implements View.OnClickListener {
        interface OnPick { void onPick(int index); }
        final TextView[] views;
        final OnPick listener;
        int index;

        Seg(OnPick listener, TextView... views) {
            this.views = views;
            this.listener = listener;
            for (int i = 0; i < views.length; i++) {
                views[i].setTag(i);
                views[i].setOnClickListener(this);
            }
            select(0);
        }

        void select(int i) {
            index = i;
            for (int k = 0; k < views.length; k++) {
                boolean on = (k == i);
                views[k].setSelected(on);
                views[k].setTypeface(null, on ? Typeface.BOLD : Typeface.NORMAL);
            }
        }

        @Override public void onClick(View v) {
            Object tag = v.getTag();
            if (!(tag instanceof Integer)) return;
            int i = (Integer) tag;
            if (i != index) {
                select(i);
                if (listener != null) listener.onPick(i);
            }
        }
    }

    private final List<Uri> uris = new ArrayList<>();
    private final List<String> names = new ArrayList<>();
    private int current = -1;
    private Uri pendingCapture;

    private Img currentSrc, currentProc;
    private double beforeKb;                 // 原图真实体积（KB）
    private boolean showingAfter = true, exporting = false;
    private final Map<String, double[]> quadOverrides = new HashMap<>();
    private double[] currentAutoQuad;
    private QuadOverlayView quadOverlay;
    private boolean editingQuad = false;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService previewExec = Executors.newSingleThreadExecutor();
    private final ExecutorService exportExec = Executors.newSingleThreadExecutor();
    private volatile int previewSeq = 0;
    private Runnable pendingPreview;

    private Seg segPreview, segColor, segFormat;
    private TextView photoCount, btnClear, stripEmpty, previewPlaceholder, previewTag;
    private TextView previewInfo, saveTag, footerInfo, btnExport, fitInfo;
    private ImageView previewImage;
    private LinearLayout photoStrip;
    private CheckBox cbPersp, cbRotate, cbExpo;
    private SeekBar seekAngle, seekBright, seekContrast, seekSharpen, seekTarget, seekSsim;
    private TextView valAngle, valBright, valContrast, valSharpen, valTarget, valSsim;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        bindViews();
        bindGroups();
        bindSliders();
        bindButtons();
        updateCounts();
        updatePreviewView();
    }

    private <T extends View> T v(int id) { return findViewById(id); }

    private void bindViews() {
        photoCount = v(R.id.photo_count);
        btnClear = v(R.id.btn_clear);
        stripEmpty = v(R.id.strip_empty);
        photoStrip = v(R.id.photo_strip);
        previewPlaceholder = v(R.id.preview_placeholder);
        previewImage = v(R.id.preview_image);
        quadOverlay = v(R.id.quad_overlay);
        previewTag = v(R.id.preview_tag);
        previewInfo = v(R.id.preview_info);
        saveTag = v(R.id.save_tag);
        footerInfo = v(R.id.footer_info);
        btnExport = v(R.id.btn_export);
        fitInfo = v(R.id.fit_info);
        cbPersp = v(R.id.cb_persp); cbRotate = v(R.id.cb_rotate); cbExpo = v(R.id.cb_expo);
        seekAngle = v(R.id.seek_angle); seekBright = v(R.id.seek_bright);
        seekContrast = v(R.id.seek_contrast); seekSharpen = v(R.id.seek_sharpen);
        seekTarget = v(R.id.seek_target); seekSsim = v(R.id.seek_ssim);
        valAngle = v(R.id.val_angle); valBright = v(R.id.val_bright);
        valContrast = v(R.id.val_contrast); valSharpen = v(R.id.val_sharpen);
        valTarget = v(R.id.val_target); valSsim = v(R.id.val_ssim);
    }

    private void bindGroups() {
        segPreview = new Seg(idx -> {
            showingAfter = (idx == 1);
            updatePreviewView();
        }, v(R.id.seg_before), v(R.id.seg_after));
        segPreview.select(1);

        segColor = new Seg(idx -> schedulePreview(),
                v(R.id.seg_color), v(R.id.seg_gray), v(R.id.seg_bw));

        segFormat = new Seg(idx -> {
            updateFormatHints();
            schedulePreview();
        }, v(R.id.seg_jpg), v(R.id.seg_png), v(R.id.seg_pdf));
    }

    private interface Formatter { String format(int progress); }

    private void bindSliders() {
        bindSlider(seekAngle, valAngle, p -> String.format(Locale.US, "%+.1f°", (double) (p - 15)));
        bindSlider(seekBright, valBright, p -> String.valueOf(p - 80));
        bindSlider(seekContrast, valContrast, p -> String.valueOf(p - 80));
        bindSlider(seekSharpen, valSharpen, p -> String.format(Locale.US, "%.1f", p / 10f));
        bindSlider(seekTarget, valTarget, p -> (10 + p) + "%");
        bindSlider(seekSsim, valSsim, p -> String.format(Locale.US, "0.%02d", 90 + p));
        CheckBox[] checks = {cbPersp, cbRotate, cbExpo};
        for (CheckBox cb : checks) cb.setOnCheckedChangeListener((b, checked) -> schedulePreview());
    }

    private void bindSlider(SeekBar bar, TextView label, Formatter fmt) {
        label.setText(fmt.format(bar.getProgress()));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                label.setText(fmt.format(p));
                schedulePreview();
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) { }
        });
    }

    private void bindButtons() {
        v(R.id.btn_album).setOnClickListener(x -> openAlbum());
        v(R.id.btn_capture).setOnClickListener(x -> openCamera());
        btnClear.setOnClickListener(x -> clearAll());
        btnExport.setOnClickListener(x -> startExport());
        v(R.id.btn_quad_edit).setOnClickListener(x -> startQuadEdit());
        v(R.id.btn_quad_reset).setOnClickListener(x -> resetQuad());
        v(R.id.btn_quad_all).setOnClickListener(x -> applyQuadAll());
        quadOverlay.setListener(new QuadOverlayView.Listener() {
            @Override public void onQuadChange(double[] q) {
                if (current >= 0 && current < uris.size())
                    quadOverrides.put(keyOf(uris.get(current)), q);
            }
            @Override public void onQuadCommit(double[] q) {
                if (current >= 0 && current < uris.size())
                    quadOverrides.put(keyOf(uris.get(current)), q);
                editingQuad = false;
                showingAfter = true;
                segPreview.select(1);
                schedulePreview();
                toast("裁切范围已更新，导出将使用新四角");
            }
        });
    }

    // ---------------- 手动裁切四角 ----------------

    private static String keyOf(Uri u) { return u.toString(); }

    private void startQuadEdit() {
        if (current < 0 || current >= uris.size() || exporting) return;
        if (!cbPersp.isChecked()) {
            toast("请先开启「自动透视矫正」");
            return;
        }
        editingQuad = true;
        showingAfter = false;
        segPreview.select(0);
        updatePreviewView();
        toast("拖动原图上的绿色四角，松手后自动预览结果");
    }

    private void resetQuad() {
        if (current < 0 || current >= uris.size()) return;
        quadOverrides.remove(keyOf(uris.get(current)));
        editingQuad = false;
        quadOverlay.setVisibility(View.GONE);
        schedulePreview();
        toast("已恢复自动裁切范围");
    }

    private void applyQuadAll() {
        if (current < 0 || current >= uris.size()) return;
        double[] q = quadOverrides.get(keyOf(uris.get(current)));
        if (q == null) q = currentAutoQuad;
        if (q == null) return;
        for (Uri u : uris) quadOverrides.put(keyOf(u), q.clone());
        editingQuad = false;
        quadOverlay.setVisibility(View.GONE);
        schedulePreview();
        toast("已将当前裁切范围应用到全部 " + uris.size() + " 张");
    }

    private void applyQuadOverlay() {
        if (editingQuad && current >= 0 && current < uris.size()
                && cbPersp.isChecked() && previewImage.getVisibility() == View.VISIBLE) {
            double[] q = quadOverrides.get(keyOf(uris.get(current)));
            if (q == null) q = currentAutoQuad;
            if (q != null) {
                quadOverlay.setQuad(q);
                syncOverlayRect();
                quadOverlay.setVisibility(View.VISIBLE);
                return;
            }
        }
        quadOverlay.setVisibility(View.GONE);
    }

    private void syncOverlayRect() {
        Drawable d = previewImage.getDrawable();
        int vw = previewImage.getWidth(), vh = previewImage.getHeight();
        if (d == null || vw <= 0 || vh <= 0) return;
        float pad = 8 * getResources().getDisplayMetrics().density;
        float iw = d.getIntrinsicWidth(), ih = d.getIntrinsicHeight();
        if (iw <= 0 || ih <= 0) return;
        float availW = vw - 2 * pad, availH = vh - 2 * pad;
        float k = Math.min(availW / iw, availH / ih);
        float w = iw * k, h = ih * k;
        float left = pad + (availW - w) / 2f;
        float top = pad + (availH - h) / 2f;
        quadOverlay.setImageRect(new RectF(left, top, left + w, top + h));
    }

    private void updateFormatHints() {
        boolean png = segFormat.index == 1;
        seekTarget.setEnabled(!png);
        seekSsim.setEnabled(!png);
        fitInfo.setText(png
                ? "PNG 无损原图档：不缩放、无压缩损失，体积可能大于原图"
                : getString(R.string.fit_hint));
    }

    // ---------------- 参数 ----------------

    private Processor.Options readOptions() {
        Processor.Options o = new Processor.Options();
        o.perspective = cbPersp.isChecked();
        o.autoRotate = cbRotate.isChecked();
        o.autoExposure = cbExpo.isChecked();
        o.gentle = true;
        o.manualAngle = seekAngle.getProgress() - 15;
        o.brightness = seekBright.getProgress() - 80;
        o.contrast = seekContrast.getProgress() - 80;
        o.sharpen = seekSharpen.getProgress() / 10.0;
        o.colorMode = segColor.index;
        o.longSide = 0;                 // 缩放统一由 QualityFit 用 Lanczos3 决定
        return o;
    }

    /** 目标体积占原图的比例（10%..100%）。 */
    private double targetRatio() { return (10 + seekTarget.getProgress()) / 100.0; }
    /** SSIM 硬下限（0.90..0.99）。 */
    private double minSsim() { return (90 + seekSsim.getProgress()) / 100.0; }
    private int format() { return segFormat.index; }

    /** 原始体积取不到时，用 4:2:0 高质编码体积作基准。 */
    private long targetBytes(long original, double ratio, Img src) {
        long base = original > 0 ? original : ImageIo.compress(src, 0, 95).length;
        return Math.max(20 * 1024L, (long) (base * ratio));
    }

    // ---------------- 导入 ----------------

    private void openAlbum() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try { startActivityForResult(i, REQ_ALBUM); }
        catch (Exception e) { toast("无法打开相册"); }
    }

    private void openCamera() {
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Images.Media.DISPLAY_NAME, "原图_" + stamp() + ".jpg");
        cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        cv.put(MediaStore.Images.Media.RELATIVE_PATH, ALBUM_DIR + "/原图");
        cv.put(MediaStore.Images.Media.IS_PENDING, 1);
        try {
            pendingCapture = getContentResolver().insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(MediaStore.EXTRA_OUTPUT, pendingCapture);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            startActivityForResult(i, REQ_CAPTURE);
        } catch (Exception e) { toast("无法调用相机"); }
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (result != RESULT_OK) {
            if (req == REQ_CAPTURE && pendingCapture != null) {
                try { getContentResolver().delete(pendingCapture, null, null); } catch (Exception ignored) { }
                pendingCapture = null;
            }
            return;
        }
        if (req == REQ_ALBUM) {
            List<Uri> picked = new ArrayList<>();
            if (data != null) {
                if (data.getClipData() != null) {
                    for (int i = 0; i < data.getClipData().getItemCount(); i++)
                        picked.add(data.getClipData().getItemAt(i).getUri());
                } else if (data.getData() != null) {
                    picked.add(data.getData());
                }
            }
            addUris(picked);
        } else if (req == REQ_CAPTURE && pendingCapture != null) {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Images.Media.IS_PENDING, 0);
            try { getContentResolver().update(pendingCapture, cv, null, null); } catch (Exception ignored) { }
            List<Uri> one = new ArrayList<>();
            one.add(pendingCapture);
            pendingCapture = null;
            addUris(one);
        }
    }

    private void addUris(List<Uri> picked) {
        int first = -1;
        for (Uri u : picked) {
            if (uris.contains(u)) continue;
            try {
                getContentResolver().takePersistableUriPermission(u,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) { }
            String[] m = ImageIo.meta(this, u);
            if (first < 0) first = uris.size();
            uris.add(u);
            names.add(m[0]);
        }
        rebuildStrip();
        updateCounts();
        if (first >= 0) {
            current = first;
            rebuildStrip();
            schedulePreview();
        } else {
            toast("没有新增照片");
        }
    }

    private void clearAll() {
        uris.clear(); names.clear(); current = -1;
        currentSrc = null; currentProc = null; beforeKb = 0;
        quadOverrides.clear(); currentAutoQuad = null; editingQuad = false;
        quadOverlay.setVisibility(View.GONE);
        previewSeq++;
        rebuildStrip();
        updateCounts();
        updatePreviewView();
        updateFormatHints();
    }

    private void selectItem(int i) {
        if (i < 0 || i >= uris.size() || i == current) return;
        current = i;
        editingQuad = false;
        quadOverlay.setVisibility(View.GONE);
        rebuildStrip();
        schedulePreview();
    }

    private void rebuildStrip() {
        photoStrip.removeAllViews();
        if (uris.isEmpty()) {
            photoStrip.addView(stripEmpty);
            return;
        }
        float dp = getResources().getDisplayMetrics().density;
        for (int i = 0; i < uris.size(); i++) {
            TextView t = new TextView(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    (int) (96 * dp), (int) (58 * dp));
            if (i > 0) lp.setMarginStart((int) (6 * dp));
            t.setLayoutParams(lp);
            t.setBackgroundResource(R.drawable.bg_thumb_item);
            t.setGravity(Gravity.CENTER);
            t.setTextSize(10);
            t.setMaxLines(2);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.setPadding((int) (4 * dp), (int) (4 * dp), (int) (4 * dp), (int) (4 * dp));
            t.setTextColor(getResources().getColor(R.color.text2));
            String[] m = ImageIo.meta(this, uris.get(i));
            String shortName = m[0].length() > 14 ? m[0].substring(0, 12) + "…" : m[0];
            t.setText(shortName + "\n" + ImageIo.fmtSize(Long.parseLong(m[1])));
            t.setSelected(i == current);
            int idx = i;
            t.setOnClickListener(x -> selectItem(idx));
            photoStrip.addView(t);
        }
    }

    private void updateCounts() {
        photoCount.setText(uris.size() + " 张");
        btnClear.setVisibility(uris.isEmpty() ? View.GONE : View.VISIBLE);
        btnExport.setEnabled(!exporting && !uris.isEmpty());
        btnExport.setText(exporting ? "导出中…" : "导出 (" + uris.size() + ")");
        if (!exporting) footerInfo.setText("已添加 " + uris.size() + " 张 · 本地离线处理");
    }

    // ---------------- 预览（与导出共用处理链） ----------------

    private void schedulePreview() {
        if (pendingPreview != null) ui.removeCallbacks(pendingPreview);
        pendingPreview = () -> {
            if (current < 0 || current >= uris.size()) return;
            final int seq = ++previewSeq;
            final Uri u = uris.get(current);
            final Processor.Options o = readOptions();
            previewExec.submit(() -> previewJob(seq, u, o));
        };
        ui.postDelayed(pendingPreview, 220);  // 防抖，避免拖滑块时反复计算
    }

    private void previewJob(int seq, Uri u, Processor.Options o) {
        try {
            if (seq != previewSeq) return;
            // 仅显示用降采样；算法链与导出完全一致（Processor.process，无二次缩放）
            Img src = ImageIo.decode(this, u, 1400);
            if (seq != previewSeq) return;
            double[] auto = Processor.defaultQuadNorm(src);
            double[] manual = quadOverrides.get(keyOf(u));
            if (o.perspective && manual != null) o.quadNorm = manual;
            Img proc = Processor.process(src, o);
            long orig = 0;
            try { orig = Long.parseLong(ImageIo.meta(this, u)[1]); } catch (Exception ignored) { }
            final long origBytes = orig;
            ui.post(() -> {
                if (seq != previewSeq) return;
                currentAutoQuad = auto;
                currentSrc = src; currentProc = proc;
                beforeKb = origBytes / 1024.0;
                updatePreviewView();
            });
        } catch (OutOfMemoryError e) {
            ui.post(() -> toast("照片过大，内存不足"));
        } catch (Throwable t) {
            ui.post(() -> toast("无法预览这张照片（可能格式不支持）"));
        }
    }

    private void updatePreviewView() {
        if (currentSrc == null || currentProc == null) {
            previewImage.setVisibility(View.GONE);
            quadOverlay.setVisibility(View.GONE);
            previewPlaceholder.setVisibility(View.VISIBLE);
            previewTag.setText("—");
            previewTag.setBackgroundResource(R.drawable.bg_tag_gray);
            previewTag.setTextColor(getResources().getColor(R.color.tag_gray_fg));
            previewInfo.setText(getString(R.string.preview_info));
            saveTag.setText(R.string.save_tag_placeholder);
            return;
        }
        Img im = showingAfter ? currentProc : currentSrc;
        previewImage.setImageBitmap(ImageIo.toBitmap(im));
        previewImage.setVisibility(View.VISIBLE);
        previewPlaceholder.setVisibility(View.GONE);
        if (showingAfter) {
            previewTag.setText(format() == 1 ? "PNG 无损" : "4:2:0 优化");
            previewTag.setBackgroundResource(R.drawable.bg_tag_green);
            previewTag.setTextColor(getResources().getColor(R.color.green));
        } else {
            previewTag.setText(beforeKb > 0 ? ImageIo.fmtSize((long) (beforeKb * 1024)) : "—");
            previewTag.setBackgroundResource(R.drawable.bg_tag_gray);
            previewTag.setTextColor(getResources().getColor(R.color.tag_gray_fg));
        }
        previewInfo.setText((editingQuad ? "裁切纠正（拖动四角） · " : "")
                + (showingAfter ? "处理后 " : "原图 ")
                + im.w + "×" + im.h + " · 长边 " + Math.max(im.w, im.h));
        saveTag.setText(format() == 1
                ? "无损原图"
                : String.format(Locale.US, "目标 %d%% · SSIM≥%.2f",
                        Math.round(targetRatio() * 100), minSsim()));
        previewImage.post(this::applyQuadOverlay);
    }

    // ---------------- 导出 ----------------

    private void startExport() {
        if (uris.isEmpty() || exporting) return;
        final List<Uri> list = new ArrayList<>(uris);
        final List<String> nm = new ArrayList<>(names);
        final List<Long> sizes = new ArrayList<>();
        for (Uri u : list) {
            long s = 0;
            try { s = Long.parseLong(ImageIo.meta(this, u)[1]); } catch (Exception ignored) { }
            sizes.add(s);
        }
        final Processor.Options o = readOptions();
        final double ratio = targetRatio(), minS = minSsim();
        final int fmt = format();
        exporting = true;
        updateCounts();
        exportExec.submit(() -> exportJob(list, nm, sizes, o, ratio, minS, fmt));
    }

    private void exportJob(List<Uri> list, List<String> names, List<Long> sizes,
                           Processor.Options o, double ratio, double minS, int fmt) {
        if (fmt == 2) exportPdf(list, sizes, o, ratio, minS);
        else exportImages(list, names, sizes, o, ratio, minS, fmt);
        ui.post(() -> { exporting = false; updateCounts(); });
    }

    private void exportImages(List<Uri> list, List<String> names, List<Long> sizes,
                              Processor.Options o, double ratio, double minS, int fmt) {
        int ok = 0, met = 0, unmet = 0, rejected = 0;
        double ssimSum = 0;
        long origSum = 0, outSum = 0;
        String ext = fmt == 1 ? "png" : "jpg";
        String mime = fmt == 1 ? "image/png" : "image/jpeg";
        for (int i = 0; i < list.size(); i++) {
            final int idx = i;
            ui.post(() -> footerInfo.setText("保质导出 " + (idx + 1) + "/" + list.size()));
            try {
                Img src = ImageIo.decode(this, list.get(i), 0);   // 全分辨率
                Processor.Options oi = o.copy();
                if (oi.perspective) oi.quadNorm = quadOverrides.get(keyOf(list.get(i)));
                Img full = Processor.process(src, oi);            // 与预览同一条处理链
                byte[] data;
                if (fmt == 1) {
                    data = ImageIo.compress(full, 1, 100);         // PNG 无损原图档
                } else {
                    long target = targetBytes(sizes.get(i), ratio, src);
                    QualityFit.Result r = QualityFit.solve(full, target, minS,
                            MIN_LONG_SIDE, ImageIo.FIT_DECODER, MAX_FIT_TRIALS);
                    if (r == null) {
                        rejected++;
                        ui.post(() -> toast("第 " + (idx + 1) + " 张无法在质量底线内缩小，已跳过"));
                        continue;
                    }
                    data = r.data;
                    ssimSum += r.ssim;
                    if (r.targetMet) met++; else unmet++;
                }
                String base = stripExt(names.get(i));
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Images.Media.DISPLAY_NAME, base + "_处理结果." + ext);
                cv.put(MediaStore.Images.Media.MIME_TYPE, mime);
                cv.put(MediaStore.Images.Media.RELATIVE_PATH, ALBUM_DIR);
                cv.put(MediaStore.Images.Media.IS_PENDING, 1);
                Uri dst = getContentResolver().insert(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
                if (dst == null) continue;
                try (OutputStream os = getContentResolver().openOutputStream(dst)) {
                    if (os != null) os.write(data);
                }
                ContentValues done = new ContentValues();
                done.put(MediaStore.Images.Media.IS_PENDING, 0);
                getContentResolver().update(dst, done, null, null);
                ok++;
                if (sizes.get(i) > 0) origSum += sizes.get(i);
                outSum += data.length;
            } catch (OutOfMemoryError e) {
                ui.post(() -> toast("第 " + (idx + 1) + " 张过大，已跳过"));
            } catch (Throwable t) {
                ui.post(() -> toast("第 " + (idx + 1) + " 张导出失败，已跳过"));
            }
        }
        final int n = ok, m = met, u = unmet, rj = rejected;
        final double avgSsim = met + u > 0 ? ssimSum / (met + u) : 0;
        final double cut = origSum > 0 ? (1 - outSum / (double) origSum) * 100 : 0;
        ui.post(() -> {
            if (fmt == 1) {
                fitInfo.setText("PNG 无损原图档：已导出 " + n + " 张，未缩放、无压缩损失");
            } else if (n > 0) {
                fitInfo.setText(String.format(Locale.US,
                        "实测：平均 SSIM %.3f · 体积减少 %.0f%% · %d/%d 达标%s%s",
                        avgSsim, Math.max(0, cut), m, n,
                        u > 0 ? "（" + u + " 张未达目标但保持画质）" : "",
                        rj > 0 ? " · " + rj + " 张跳过" : ""));
            } else {
                fitInfo.setText(getString(R.string.fit_hint));
            }
            toast("已导出 " + n + "/" + list.size() + " 张到相册：" + ALBUM_DIR);
        });
    }

    private void exportPdf(List<Uri> list, List<Long> sizes,
                           Processor.Options o, double ratio, double minS) {
        int met = 0;
        double ssimSum = 0;
        try {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            PdfWriter writer = new PdfWriter(buf);
            for (int i = 0; i < list.size(); i++) {
                final int idx = i;
                ui.post(() -> footerInfo.setText("生成 PDF " + (idx + 1) + "/" + list.size()));
                try {
                    Img src = ImageIo.decode(this, list.get(i), 0);
                    Processor.Options oi = o.copy();
                    if (oi.perspective) oi.quadNorm = quadOverrides.get(keyOf(list.get(i)));
                    Img full = Processor.process(src, oi);
                    long target = targetBytes(sizes.get(i), ratio, src);
                    QualityFit.Result r = QualityFit.solve(full, target, minS,
                            MIN_LONG_SIDE, ImageIo.FIT_DECODER, MAX_FIT_TRIALS);
                    byte[] jpeg;
                    Img pageImg;
                    if (r != null) {
                        jpeg = r.data;
                        pageImg = r.pixels;
                        ssimSum += r.ssim; met++;
                    } else {
                        pageImg = full;
                        jpeg = JpegEncoder.encode(full, 82);
                    }
                    writer.addPage(jpeg, pageImg.w, pageImg.h);
                } catch (Throwable t) {
                    ui.post(() -> toast("第 " + (idx + 1) + " 张加入 PDF 失败，已跳过"));
                }
            }
            if (writer.pageCount() == 0) { ui.post(() -> toast("没有可用于 PDF 的照片")); return; }
            writer.close();
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Downloads.DISPLAY_NAME, "文档照片_" + stamp() + ".pdf");
            cv.put(MediaStore.Downloads.MIME_TYPE, "application/pdf");
            cv.put(MediaStore.Downloads.RELATIVE_PATH, DOWNLOAD_DIR);
            cv.put(MediaStore.Downloads.IS_PENDING, 1);
            Uri dst = getContentResolver().insert(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (dst == null) { ui.post(() -> toast("无法创建 PDF 文件")); return; }
            try (OutputStream os = getContentResolver().openOutputStream(dst)) {
                buf.writeTo(os);
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.Downloads.IS_PENDING, 0);
            getContentResolver().update(dst, done, null, null);
            final int n = writer.pageCount();
            final double avg = met > 0 ? ssimSum / met : 0;
            ui.post(() -> {
                fitInfo.setText(String.format(Locale.US,
                        "PDF 实测：%d 页 · 平均 SSIM %.3f · 4:2:0 优化编码 · JPEG直嵌", n, avg));
                toast("已生成 " + n + " 页 PDF，保存到 下载/文档照片扫描处理工具");
            });
        } catch (Throwable t) {
            ui.post(() -> toast("PDF 生成失败"));
        }
    }

    private static String stripExt(String name) {
        int p = name.lastIndexOf('.');
        String b = p > 0 ? name.substring(0, p) : name;
        return b.length() > 60 ? b.substring(0, 60) : b;
    }

    private static String stamp() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
    }

    private void toast(String msg) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        } else {
            ui.post(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (pendingPreview != null) ui.removeCallbacks(pendingPreview);
        previewExec.shutdownNow();
        exportExec.shutdownNow();
    }
}
