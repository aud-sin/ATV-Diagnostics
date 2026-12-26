package com.atvdiagnostics;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

import java.util.Collections;
import java.util.List;

/** Draw only observed RX intervals on a fixed 30-second monotonic time axis. */
final class DownloadGraph extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path line = new Path();
    private final Path area = new Path();
    private final float stroke;
    private List<ReceiveRate.Point> points = Collections.emptyList();

    DownloadGraph(Context context, float stroke) {
        super(context);
        this.stroke = stroke;
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(stroke);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    boolean update(List<ReceiveRate.Point> history) {
        if (!points.equals(history)) {
            points = history;
            invalidate();
        }
        for (ReceiveRate.Point point : points) if (point.mbps != null) return true;
        return false;
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (points.isEmpty()) return;
        long end = points.get(points.size() - 1).elapsedMs;
        double ceiling = ReceiveRate.axisMax(points);
        float inset = stroke;
        float bottom = getHeight() - inset;
        float width = Math.max(0, getWidth() - 2 * inset);
        float height = Math.max(0, bottom - inset);
        int count = 0;
        float x = 0, y = 0;
        for (ReceiveRate.Point point : points) {
            if (point.mbps == null) {
                drawSegment(canvas, count, x, y, bottom);
                count = 0;
                continue;
            }
            x = inset + width * (1f - (end - point.elapsedMs) / (float) ReceiveRate.HISTORY_MS);
            y = bottom - height * (float) (point.mbps / ceiling);
            if (count == 0) {
                line.moveTo(x, y);
                area.moveTo(x, bottom);
            } else {
                line.lineTo(x, y);
            }
            area.lineTo(x, y);
            count++;
        }
        drawSegment(canvas, count, x, y, bottom);
    }

    private void drawSegment(Canvas canvas, int count, float x, float y, float bottom) {
        if (count > 1) {
            area.lineTo(x, bottom);
            area.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x20D8ECFF);
            canvas.drawPath(area, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(0xFFD8ECFF);
            canvas.drawPath(line, paint);
        } else if (count == 1) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFD8ECFF);
            canvas.drawCircle(x, y, stroke / 2, paint);
        }
        line.reset();
        area.reset();
    }
}
