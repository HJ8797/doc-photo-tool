package com.hj.docscan;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/** 在原图上叠加可拖拽的四个裁切角手柄（相对坐标 0..1）。 */
public final class QuadOverlayView extends View {
    public interface Listener {
        void onQuadChange(double[] quadNorm);
        void onQuadCommit(double[] quadNorm);
    }

    private static final float HANDLE_R = 9f;
    private static final float HIT_R = 24f;

    private final Paint mask = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lineWhite = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lineGreen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handle = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleActive = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleEdge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path quadPath = new Path();
    private final RectF imageRect = new RectF();
    private final float[] pts = new float[8];
    private double[] quad;
    private Listener listener;
    private int drag = -1;
    private final float dp;

    public QuadOverlayView(Context c) { this(c, null); }

    public QuadOverlayView(Context c, AttributeSet a) {
        super(c, a);
        dp = getResources().getDisplayMetrics().density;
        mask.setColor(Color.argb(110, 10, 24, 40));
        mask.setStyle(Paint.Style.FILL);
        lineWhite.setColor(Color.WHITE);
        lineWhite.setStrokeWidth(4 * dp);
        lineWhite.setStyle(Paint.Style.STROKE);
        lineWhite.setStrokeJoin(Paint.Join.ROUND);
        lineGreen.setColor(Color.parseColor("#22A06B"));
        lineGreen.setStrokeWidth(2 * dp);
        lineGreen.setStyle(Paint.Style.STROKE);
        lineGreen.setStrokeJoin(Paint.Join.ROUND);
        handle.setColor(Color.parseColor("#22A06B"));
        handle.setStyle(Paint.Style.FILL);
        handleActive.setColor(Color.parseColor("#F59E0B"));
        handleActive.setStyle(Paint.Style.FILL);
        handleEdge.setColor(Color.WHITE);
        handleEdge.setStyle(Paint.Style.STROKE);
        handleEdge.setStrokeWidth(2 * dp);
    }

    public void setListener(Listener l) { listener = l; }
    public void setQuad(double[] q) { quad = q; invalidate(); }
    public double[] getQuad() { return quad; }

    public void setImageRect(RectF r) {
        imageRect.set(r);
        invalidate();
    }

    private void syncPoints() {
        if (quad == null || quad.length != 8) return;
        for (int i = 0; i < 4; i++) {
            pts[2 * i] = imageRect.left + (float) quad[2 * i] * imageRect.width();
            pts[2 * i + 1] = imageRect.top + (float) quad[2 * i + 1] * imageRect.height();
        }
    }

    private static double clamp01(double v) { return v < 0 ? 0 : (v > 1 ? 1 : v); }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (quad == null || quad.length != 8
                || imageRect.width() <= 0 || imageRect.height() <= 0) return;
        syncPoints();
        quadPath.reset();
        quadPath.moveTo(pts[0], pts[1]);
        for (int i = 1; i < 4; i++) quadPath.lineTo(pts[2 * i], pts[2 * i + 1]);
        quadPath.close();
        Path outer = new Path();
        outer.addRect(imageRect, Path.Direction.CW);
        outer.addPath(quadPath);
        outer.setFillType(Path.FillType.EVEN_ODD);
        canvas.drawPath(outer, mask);
        canvas.drawPath(quadPath, lineWhite);
        canvas.drawPath(quadPath, lineGreen);
        for (int i = 0; i < 4; i++) {
            float x = pts[2 * i], y = pts[2 * i + 1];
            canvas.drawCircle(x, y, HANDLE_R * dp,
                    i == drag ? handleActive : handle);
            canvas.drawCircle(x, y, HANDLE_R * dp, handleEdge);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (quad == null || quad.length != 8) return false;
        syncPoints();
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                for (int i = 0; i < 4; i++) {
                    if (Math.hypot(x - pts[2 * i], y - pts[2 * i + 1]) <= HIT_R * dp) {
                        drag = i;
                        invalidate();
                        return true;
                    }
                }
                return false;
            case MotionEvent.ACTION_MOVE:
                if (drag >= 0) {
                    double[] q = quad.clone();
                    q[2 * drag] = clamp01((x - imageRect.left) / imageRect.width());
                    q[2 * drag + 1] = clamp01((y - imageRect.top) / imageRect.height());
                    quad = q;
                    invalidate();
                    if (listener != null) listener.onQuadChange(q);
                    return true;
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (drag >= 0) {
                    drag = -1;
                    invalidate();
                    if (listener != null) listener.onQuadCommit(quad);
                    return true;
                }
                break;
        }
        return super.onTouchEvent(e);
    }
}
