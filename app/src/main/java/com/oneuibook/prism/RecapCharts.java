package com.oneuibook.prism;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Map;

/** Small hand-drawn charts for the Recap: bars, a calendar heatmap, a share bar and trend lines. */
final class RecapCharts {
    private RecapCharts() {}

    /** Categorical series colours (accent first), readable on both light and dark cards. */
    static int series(int i) {
        int[] c = {Ui.ACCENT, 0xFF3D8BFF, 0xFF2FB67C, 0xFFF2A93B, 0xFFA66BFF, 0xFF8E8E93};
        return c[Math.min(i, c.length - 1)];
    }

    /** Vertical bars with a label under some of them; the highest bar is drawn in the accent colour. */
    static final class Bars extends View {
        private final long[] v;
        private final String[] labels;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Bars(Context c, long[] values, String[] labels) {
            super(c);
            this.v = values;
            this.labels = labels;
            tp.setTextSize(Ui.sp(10.5f));
            tp.setTypeface(Ui.medium);
            tp.setTextAlign(Paint.Align.CENTER);
        }

        @Override protected void onMeasure(int w, int h) {
            setMeasuredDimension(MeasureSpec.getSize(w), Ui.dp(118));
        }

        @Override protected void onDraw(Canvas cv) {
            int n = v.length;
            if (n == 0) return;
            long max = 1;
            int top = 0;
            for (int i = 0; i < n; i++) if (v[i] > max) { max = v[i]; top = i; }
            float w = getWidth(), labelH = Ui.dpf(18), h = getHeight() - labelH;
            float slot = w / n, bw = Math.max(Ui.dpf(3), slot * 0.62f), rad = Math.min(bw / 2f, Ui.dpf(4));
            tp.setColor(Ui.text2());
            for (int i = 0; i < n; i++) {
                float bh = Math.max(Ui.dpf(3), (h - Ui.dpf(4)) * v[i] / (float) max);
                float cx = slot * i + slot / 2f;
                r.set(cx - bw / 2f, h - bh, cx + bw / 2f, h);
                p.setColor(i == top && v[i] > 0 ? Ui.ACCENT : Ui.alpha(Ui.text(), v[i] > 0 ? 0.22f : 0.08f));
                cv.drawRoundRect(r, rad, rad, p);
                if (labels != null && i < labels.length && labels[i] != null && !labels[i].isEmpty())
                    cv.drawText(labels[i], cx, getHeight() - Ui.dpf(4), tp);
            }
        }
    }

    /**
     * Calendar heatmap: one square per day of the period, weeks as columns (Monday on top), darker = more time.
     * Long periods scroll sideways inside their parent.
     */
    static final class Heatmap extends View {
        private final Map<Long, Long> days;
        private final long start, end;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final int weeks;
        private final long firstMonday;
        private final float cell = Ui.dpf(14), gap = Ui.dpf(3);

        Heatmap(Context c, Map<Long, Long> dayMs, long start, long end) {
            super(c);
            this.days = dayMs;
            this.start = RecapStats.dayOf(start);
            this.end = end;
            Calendar k = RecapStats.cal(this.start);
            int back = (k.get(Calendar.DAY_OF_WEEK) + 5) % 7;   // days since Monday
            k.add(Calendar.DAY_OF_MONTH, -back);
            firstMonday = RecapStats.dayOf(k.getTimeInMillis());
            weeks = (int) Math.max(1, Math.ceil((end - firstMonday) / (7 * 86_400_000.0)));
            tp.setTextSize(Ui.sp(10));
            tp.setTypeface(Ui.medium);
        }

        @Override protected void onMeasure(int w, int h) {
            setMeasuredDimension((int) (weeks * (cell + gap) + Ui.dpf(4)), (int) (7 * (cell + gap) + Ui.dpf(16)));
        }

        @Override protected void onDraw(Canvas cv) {
            long max = 1;
            for (long x : days.values()) max = Math.max(max, x);
            Calendar k = RecapStats.cal(firstMonday);
            int lastMonth = -1;
            tp.setColor(Ui.text2());
            for (int wk = 0; wk < weeks; wk++) {
                for (int d = 0; d < 7; d++) {
                    long day = RecapStats.dayOf(k.getTimeInMillis());
                    if (day >= start && day < end) {
                        Long ms = days.get(day);
                        float f = ms == null ? 0 : (float) Math.sqrt(ms / (double) max);
                        p.setColor(ms == null || ms == 0 ? Ui.alpha(Ui.text(), 0.07f) : Ui.alpha(Ui.ACCENT, 0.25f + 0.75f * f));
                        float x = wk * (cell + gap), y = Ui.dpf(14) + d * (cell + gap);
                        r.set(x, y, x + cell, y + cell);
                        cv.drawRoundRect(r, Ui.dpf(3), Ui.dpf(3), p);
                        if (d == 0 && k.get(Calendar.MONTH) != lastMonth) {
                            lastMonth = k.get(Calendar.MONTH);
                            cv.drawText((lastMonth + 1) + "", x, Ui.dpf(10), tp);
                        }
                    }
                    k.add(Calendar.DAY_OF_MONTH, 1);
                }
            }
        }
    }

    /** One rounded bar split by share, e.g. time per artist; the rest is grey. */
    static final class Stack extends View {
        private final List<float[]> cols;
        private final String[] labels;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), tp = new Paint(Paint.ANTI_ALIAS_FLAG);

        /** One column per month, its parts from the top (null: no column); the last part is "other". */
        Stack(Context c, List<float[]> cols, String[] labels) {
            super(c);
            this.cols = cols; this.labels = labels;
            tp.setTextSize(Ui.sp(10.5f));
            tp.setTypeface(Ui.medium);
            tp.setTextAlign(Paint.Align.CENTER);
            tp.setColor(Ui.text2());
        }

        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), Ui.dp(132) + Math.round(Ui.sp(18f))); }

        @Override protected void onDraw(Canvas cv) {
            float h = getHeight() - Ui.sp(18f), step = getWidth() / (float) Math.max(1, cols.size()), w = Math.min(step * 0.74f, Ui.dpf(26));
            for (int i = 0; i < cols.size(); i++) {
                float[] f = cols.get(i);
                float x = step * (i + 0.5f), y = 0;
                if (f != null) for (int k = 0; k < f.length; k++) {
                    p.setColor(k == f.length - 1 ? Ui.alpha(Ui.text(), 0.18f) : series(k));
                    cv.drawRect(x - w / 2, y, x + w / 2, y + f[k] * h, p);
                    y += f[k] * h;
                }
                cv.drawText(labels[i], x, getHeight() - Ui.sp(4f), tp);
            }
        }
    }

    static final class ShareBar extends View {
        private final float[] parts;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Path clip = new Path();

        ShareBar(Context c, float[] parts) { super(c); this.parts = parts; }

        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), Ui.dp(14)); }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight(), x = 0, rad = h / 2f;
            clip.reset();
            r.set(0, 0, w, h);
            clip.addRoundRect(r, rad, rad, Path.Direction.CW);
            cv.save();
            cv.clipPath(clip);
            p.setColor(Ui.alpha(Ui.text(), 0.12f));
            cv.drawRect(r, p);
            for (int i = 0; i < parts.length; i++) {
                float pw = w * parts[i];
                p.setColor(series(i));
                cv.drawRect(x, 0, x + pw, h, p);
                x += pw + (pw > 0 ? Ui.dpf(1.5f) : 0);
            }
            cv.restore();
        }
    }

    /** Lines over months, one per series (e.g. the top artists' minutes each month). */
    static final class Lines extends View {
        private final List<long[]> rows;
        private final String[] xLabels;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Lines(Context c, List<long[]> rows, String[] xLabels) {
            super(c);
            this.rows = rows;
            this.xLabels = xLabels;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(2.2f));
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            tp.setTextSize(Ui.sp(10));
            tp.setTypeface(Ui.medium);
            tp.setTextAlign(Paint.Align.CENTER);
        }

        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), Ui.dp(130)); }

        @Override protected void onDraw(Canvas cv) {
            int n = xLabels.length;
            if (n == 0) return;
            long max = 1;
            for (long[] r : rows) for (long x : r) max = Math.max(max, x);
            float padX = Ui.dpf(12), w = getWidth() - 2 * padX, h = getHeight() - Ui.dpf(22), top = Ui.dpf(6);
            float step = n == 1 ? 0 : w / (n - 1);
            tp.setColor(Ui.text2());
            int every = Math.max(1, n / 6);
            for (int i = 0; i < n; i += every) cv.drawText(xLabels[i], padX + step * i, getHeight() - Ui.dpf(4), tp);
            for (int s = rows.size() - 1; s >= 0; s--) {
                long[] r = rows.get(s);
                path.reset();
                for (int i = 0; i < n; i++) {
                    float x = n == 1 ? getWidth() / 2f : padX + step * i;
                    float y = top + (h - top) * (1 - r[i] / (float) max);
                    if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
                }
                p.setColor(series(s));
                p.setAlpha(s == 0 ? 255 : 200);
                cv.drawPath(path, p);
                if (n == 1) { p.setStyle(Paint.Style.FILL); cv.drawCircle(getWidth() / 2f, top + (h - top) * (1 - r[0] / (float) max), Ui.dpf(4), p); p.setStyle(Paint.Style.STROKE); }
            }
        }
    }

    /** A 24-hour dial: one wedge per hour, longer = more listening (used in the story). */
    static final class Clock extends View {
        private final long[] hours;
        private final int color;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Clock(Context c, long[] hours, int color) {
            super(c);
            this.hours = hours;
            this.color = color;
            p.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override protected void onDraw(Canvas cv) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, R = Math.min(cx, cy) * 0.92f, r0 = R * 0.34f;
            long max = 1;
            for (long h : hours) max = Math.max(max, h);
            p.setStrokeWidth(Math.max(Ui.dpf(5), (float) (2 * Math.PI * r0 / 24 * 0.8)));
            // faint full-length spokes, so quiet hours still read as part of the dial
            for (int i = 0; i < 24; i++) {
                double a = Math.toRadians(i * 15 - 90);
                p.setColor(Ui.alpha(color, 0.12f));
                cv.drawLine(cx + (float) Math.cos(a) * r0, cy + (float) Math.sin(a) * r0, cx + (float) Math.cos(a) * R, cy + (float) Math.sin(a) * R, p);
            }
            for (int i = 0; i < 24; i++) {
                if (hours[i] <= 0) continue;
                double a = Math.toRadians(i * 15 - 90);
                float len = r0 + (R - r0) * (float) Math.sqrt(hours[i] / (double) max);
                p.setColor(hours[i] == max ? color : Ui.alpha(color, 0.35f + 0.4f * hours[i] / (float) max));
                cv.drawLine(cx + (float) Math.cos(a) * r0, cy + (float) Math.sin(a) * r0,
                        cx + (float) Math.cos(a) * Math.max(r0 + 1, len), cy + (float) Math.sin(a) * Math.max(r0 + 1, len), p);
            }
        }
    }

    static List<long[]> emptyRows() { return new ArrayList<>(); }
}
