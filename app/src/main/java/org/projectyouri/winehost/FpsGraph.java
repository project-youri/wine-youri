package org.projectyouri.winehost;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** The frame-rate line: the last twelve seconds, one point every 100 ms, so stutter shows as dips. */
final class FpsGraph extends View {
    private static final int N = 120;
    private final float[] v = new float[N];
    private int count;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), grid = new Paint(), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    FpsGraph(Context c) {
        super(c);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(Ui.dp(c, 1.5f));
        line.setColor(0xFF00FF66);
        line.setStrokeJoin(Paint.Join.ROUND);
        grid.setColor(0x44FFFFFF);
        grid.setStrokeWidth(1);
        text.setColor(0xCCFFFFFF);
        text.setTextSize(Ui.dp(c, 9));
    }

    void push(float fps) {
        if (count == N) { System.arraycopy(v, 1, v, 0, N - 1); count--; }
        v[count++] = fps;
        invalidate();
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(Ui.dp(getContext(), 150), Ui.dp(getContext(), 46));
    }

    @Override protected void onDraw(Canvas c) {
        float max = 30;
        for (int i = 0; i < count; i++) max = Math.max(max, v[i]);
        max = (float) Math.ceil(max / 10) * 10;
        int w = getWidth(), h = getHeight();
        float top = Ui.dp(getContext(), 10), bottom = h - 2;
        c.drawLine(0, bottom, w, bottom, grid);
        c.drawLine(0, top, w, top, grid);
        c.drawText((int) max + "", 2, top - 2, text);
        if (count < 2) return;
        path.rewind();
        float step = (float) w / (N - 1);
        for (int i = 0; i < count; i++) {
            float x = i * step, y = bottom - (bottom - top) * Math.min(1f, v[i] / max);
            if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        c.drawPath(path, line);
    }
}
