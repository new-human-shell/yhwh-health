package com.thedynamiclinker.yhwh.health;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewConfiguration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.List;

/** Pans in data coordinates, so a pinch holds the time under the fingers fixed. */
final class HistoryChart extends View {
    static final int WALK = 0xff89e3c2, SLEEP = 0xffc9aaff, ESTIMATE = 0xffedc180;
    private static final int GRID = 0xff42374e, INK = 0xfff7f1fb, MUTED = 0xffc0b3ca;
    record Bar(String label, long value) {}
    interface Listener {
        void inspect(int row, int first, int last);
        void page(int direction);
        void scaleChanged(int bin);
    }

    private final Listener listener;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ScaleGestureDetector pinch;
    private final float density = getResources().getDisplayMetrics().density;
    private final int slop;
    private final DateTimeFormatter clock = DateTimeFormatter.ofPattern("HH:mm");
    private List<Bar> bars = Collections.emptyList();
    private List<ActivityLog.Detail> days = Collections.emptyList();
    private boolean overlay, sleep, moved, scaling;
    private int goal, size, selected = -1, row;
    private float left, extent, downX, downY, initial, startX, endX, top, bottom;
    private float dp(float value) { return value * density; }

    HistoryChart(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        setClickable(true);
        setFocusable(true);
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector detector) {
                zoomAt(detector.getScaleFactor(), fraction(detector.getFocusX()));
                return true;
            }
        });
        pinch.setQuickScaleEnabled(false);
    }

    void bind(List<Bar> bars, List<ActivityLog.Detail> days, boolean sleep, boolean overlay, int goal,
              boolean reset) {
        this.bars = bars;
        this.days = days;
        this.sleep = sleep;
        this.overlay = overlay;
        this.goal = goal;
        int length = days.isEmpty() ? bars.size() : days.size() == 1 ? days.get(0).minutes : 1440;
        if (reset || size != length) {
            size = length;
            left = 0;
            extent = size;
            selected = -1;
            row = 0;
        }
        listener.scaleChanged(bin());
        invalidate();
    }

    float left() { return left; }
    float extent() { return extent; }
    int selection() { return selected; }
    int selectedRow() { return row; }
    void restore(float left, float extent, int row, int selected) {
        if (extent <= 0) return;
        this.extent = Math.min(size, extent);
        this.left = bound(left);
        if (selected >= 0 && selected < size && row < Math.max(1, days.size())) select(row, selected);
        listener.scaleChanged(bin());
        invalidate();
    }

    void zoom(float factor) {
        float focus = selected >= left && selected < left + extent ? (selected - left + bin() / 2f) / extent : .5f;
        zoomAt(factor, Math.min(1, focus));
    }

    void focus(int row, int first, int last) {
        if (size == 0) return;
        extent = Math.min(size, Math.max(12, last - first));
        left = bound((first + last - extent) / 2);
        listener.scaleChanged(bin());
        select(row, first);
    }

    private void zoomAt(float factor, float fraction) {
        if (size == 0) return;
        float anchor = left + extent * fraction;
        extent = Math.min(size, Math.max(days.isEmpty() ? 3 : 10, extent / factor));
        left = bound(anchor - extent * fraction);
        listener.scaleChanged(bin());
        if (selected >= 0) select(row, selected);
        invalidate();
    }

    private float bound(float x) { return Math.min(Math.max(0, size - extent), Math.max(0, x)); }
    private float fraction(float x) { return Math.max(0, Math.min(.99999f, (x - startX) / Math.max(1, endX - startX))); }
    private float x(float index) { return startX + (index - left) / extent * (endX - startX); }
    private int bin() {
        if (days.isEmpty() || extent <= 60) return 1;
        if (extent <= 240) return 5;
        if (extent <= 600) return 15;
        return extent <= 960 ? 30 : 60;
    }

    private void select(int row, int index) {
        if (size == 0) return;
        this.row = row;
        selected = Math.min(size - 1, Math.max(0, index));
        int lo = selected / bin() * bin();
        listener.inspect(row, lo, Math.min(size, lo + bin()));
        invalidate();
    }

    @Override public boolean performClick() {
        super.performClick();
        select(row, selected < 0 ? (int) (left + extent / 2) : selected);
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (size == 0) return false;
        pinch.onTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                downX = e.getX();
                downY = e.getY();
                initial = left;
                scaling = moved = false;
                getParent().requestDisallowInterceptTouchEvent(true);
            }
            case MotionEvent.ACTION_POINTER_DOWN -> scaling = true;
            case MotionEvent.ACTION_MOVE -> {
                if (!scaling) {
                    float dx = e.getX() - downX, dy = e.getY() - downY;
                    if (!moved && Math.abs(dy) > slop && Math.abs(dy) > Math.abs(dx)) {
                        getParent().requestDisallowInterceptTouchEvent(false);
                        moved = true;
                    } else if (moved || Math.abs(dx) > slop) {
                        moved = true;
                        left = bound(initial - dx / Math.max(1, endX - startX) * extent);
                        invalidate();
                    }
                }
            }
            case MotionEvent.ACTION_CANCEL -> getParent().requestDisallowInterceptTouchEvent(false);
            case MotionEvent.ACTION_UP -> {
                getParent().requestDisallowInterceptTouchEvent(false);
                if (scaling) return true;
                if (moved) {
                    float dx = e.getX() - downX;
                    if (Math.abs(dx) > dp(64) && Math.abs(e.getY() - downY) < Math.abs(dx)
                            && Math.abs(left - initial) < .01f) listener.page(dx > 0 ? -1 : 1);
                } else {
                    row = overlay ? Math.max(0, Math.min(days.size() - 1,
                        (int) ((e.getY() - top) / Math.max(1, bottom - top) * days.size()))) : 0;
                    selected = Math.min(size - 1, (int) (left + extent * fraction(e.getX())));
                    performClick();
                }
            }
        }
        return true;
    }

    @Override protected void onDraw(Canvas c) {
        if (size == 0 || extent <= 0) return;
        startX = dp(overlay && days.size() > 1 ? 39 : 6);
        endX = getWidth() - dp(6);
        top = dp(26);
        bottom = getHeight() - dp(27);
        if (endX <= startX || bottom <= top) return;
        paint.setTextSize(dp(11));
        if (overlay) drawOverlay(c); else drawBars(c);
        int stride = bin();
        while (stride < size && x(stride) - x(0) < dp(48)) stride += bin();
        int first = (int) Math.ceil(left / stride) * stride;
        float previous = -1;
        for (int i = first; i < left + extent && i < size; i += stride) {
            String label;
            if (days.isEmpty()) label = bars.get(i).label();
            else if (days.size() == 1) label = clock.format(
                Instant.ofEpochMilli(days.get(0).time(i)).atZone(ZoneId.systemDefault()));
            else label = String.format(java.util.Locale.ROOT, "%02d:%02d", i / 60, i % 60);
            float w = paint.measureText(label);
            float l = Math.max(0, Math.min(getWidth() - w, x(i + (days.isEmpty() ? .5f : 0)) - w / 2));
            if (l >= previous) {
                paint.setColor(MUTED);
                c.drawText(label, l, bottom + dp(18), paint);
                previous = l + w + dp(5);
            }
        }
        if (extent < size) {
            paint.setColor(GRID);
            c.drawRect(startX, getHeight() - dp(2), endX, getHeight(), paint);
            paint.setColor(MUTED);
            c.drawRect(startX + (endX - startX) * left / size, getHeight() - dp(2),
                startX + (endX - startX) * (left + extent) / size, getHeight(), paint);
        }
    }

    private long value(int index, int step) {
        if (days.isEmpty()) return bars.get(index).value();
        int end = Math.min(size, index + step);
        return sleep ? days.get(0).sleep(index, end) : days.get(0).steps(index, end);
    }

    private void drawBars(Canvas c) {
        int step = bin(), first = (int) left / step * step;
        long peak = goal;
        for (int i = first; i < left + extent && i < size; i += step) peak = Math.max(peak, value(i, step));
        float h = bottom - top;
        paint.setColor(MUTED);
        c.drawText(peak == 0 ? "No timed data" : sleep ? HistoryActivity.duration(peak) : HistoryActivity.number(peak) + " steps",
            startX, top - dp(8), paint);
        paint.setColor(GRID);
        for (int i = 0; i <= 2; i++) c.drawLine(startX, top + h * i / 2, endX, top + h * i / 2, paint);
        c.save();
        c.clipRect(startX, top - dp(2), endX, bottom);
        for (int i = first; i < left + extent && i < size; i += step) {
            float center = (x(i) + x(Math.min(i + step, size))) / 2;
            float half = Math.min(dp(17), (x(Math.min(i + step, size)) - x(i)) * .38f);
            boolean chosen = selected >= i && selected < i + step;
            if (chosen) {
                paint.setColor(0x24ffffff);
                c.drawRect(x(i), top, x(i + step), bottom, paint);
            }
            long value = value(i, step);
            paint.setColor(value > 0 ? chosen ? INK : sleep ? SLEEP : WALK : GRID);
            if (!days.isEmpty() && !sleep && !chosen && days.get(0).estimated(i, Math.min(size, i + step)) > 0)
                paint.setColor(ESTIMATE);
            float barHeight = value == 0 ? dp(2) : Math.max(dp(3), h * value / peak);
            c.drawRoundRect(center - half, bottom - barHeight, center + half, bottom, dp(3), dp(3), paint);
        }
        if (goal > 0) {
            paint.setColor(0xffe9cd8e);
            float y = bottom - h * goal / peak;
            for (float l = startX; l < endX; l += dp(7)) c.drawLine(l, y, l + dp(4), y, paint);
        }
        c.restore();
    }

    private void drawOverlay(Canvas c) {
        float height = (bottom - top) / days.size();
        for (int i = 0; i < days.size(); i++) {
            ActivityLog.Detail day = days.get(i);
            float y = top + i * height;
            if (days.size() > 1) {
                paint.setColor(i == row && selected >= 0 ? INK : MUTED);
                c.drawText(day.date.getDayOfWeek().getDisplayName(java.time.format.TextStyle.SHORT,
                        java.util.Locale.getDefault()), 0, y + height / 2 + dp(4), paint);
            }
            c.save();
            c.clipRect(startX, y, endX, y + height);
            paint.setColor(0xff382e43);
            c.drawRoundRect(startX, y + dp(3), endX, y + height - dp(3), dp(6), dp(6), paint);
            float mid = y + height / 2;
            boolean week = days.size() > 1;
            for (ActivityLog.Span span : day.sleep) {
                paint.setColor(SLEEP);
                paint.setAlpha(span.incomplete() ? 150 : 255);
                int first = (int) ((span.from() - day.start) / ActivityLog.MINUTE);
                int last = (int) ((span.until() - 1 - day.start) / ActivityLog.MINUTE);
                // Split at clock changes instead of stretching the entire day.
                for (int m = first; m <= last; ) {
                    int k = m + 1;
                    while (k <= last && (!week || day.wallMinute(k) == day.wallMinute(k - 1) + 1)) k++;
                    float a = x(week ? day.wallMinute(m) : m);
                    float b = x(week ? day.wallMinute(k - 1) + 1 : k);
                    c.drawRect(a, y + dp(3), Math.max(a + 1, b), mid - dp(1), paint);
                    m = k;
                }
            }
            paint.setColor(WALK);
            for (int m = 0; m < day.minutes; m++) {
                if (day.steps(m, m + 1) == 0) continue;
                paint.setColor(day.measured(m, m + 1) > 0 ? WALK : ESTIMATE);
                int position = week ? day.wallMinute(m) : m;
                float l = x(position);
                c.drawRect(l, mid + dp(1), Math.max(l + dp(1), x(position + 1)), y + height - dp(3), paint);
            }
            if (i == row && selected >= 0) {
                paint.setColor(INK);
                c.drawRect(x(selected), y, x(selected) + dp(1.5f), y + height, paint);
            }
            c.restore();
        }
    }
}
