package com.thedynamiclinker.yhwh.health;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class StepHistoryView extends LinearLayout {
    private static final int DAYS = 7;
    private final List<DayBar> bars = new ArrayList<>(DAYS);
    private List<WalkStore.Day> lastWeek = Collections.emptyList();
    private WalkStore store;

    public StepHistoryView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override protected void onFinishInflate() {
        super.onFinishInflate();
        LinearLayout week = findViewById(R.id.week_bars);
        for (int i = 0; i < DAYS; i++) {
            DayBar bar = new DayBar(getContext());
            bars.add(bar);
            week.addView(bar, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        }
        findViewById(R.id.open_step_history).setOnClickListener(view -> HistoryActivity.week(getContext()));
        findViewById(R.id.open_walk_overlay).setOnClickListener(view -> HistoryActivity.overlay(getContext()));
    }

    void bind(WalkStore walkStore) {
        store = walkStore;
    }

    void update() {
        List<WalkStore.Day> days = store.recentDays(LocalDate.now(), DAYS);
        if (days.equals(lastWeek)) return;
        lastWeek = days;
        int max = 1;
        for (WalkStore.Day day : days) max = Math.max(max, day.steps());
        Locale locale = locale();
        for (int i = 0; i < DAYS; i++) {
            WalkStore.Day day = days.get(i);
            bars.get(i).update(day, max, i == DAYS - 1, locale);
        }
    }

    private Locale locale() { return getResources().getConfiguration().getLocales().get(0); }

    private String dateLabel(LocalDate date, Locale locale) {
        return date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale));
    }

    private String countLabel(int steps, Locale locale) {
        String count = NumberFormat.getIntegerInstance(locale).format(steps);
        return getResources().getQuantityString(R.plurals.steps, steps, count);
    }

    private int dp(float size) { return Math.round(size * getResources().getDisplayMetrics().density); }

    private final class DayBar extends LinearLayout {
        private final Bar bar;
        private final TextView label;
        private LocalDate date;

        DayBar(Context context) {
            super(context);
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER_HORIZONTAL);
            setFocusable(true);
            TypedValue ripple = new TypedValue();
            context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true);
            setBackgroundResource(ripple.resourceId);
            setOnClickListener(view -> HistoryActivity.open(getContext(), date, false));
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            bar = new Bar(context);
            bar.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(bar, new LayoutParams(LayoutParams.MATCH_PARENT, dp(72)));
            label = new TextView(context);
            label.setGravity(Gravity.CENTER);
            label.setTextSize(12);
            label.setPadding(0, dp(6), 0, 0);
            label.setSingleLine(true);
            label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(label, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        }

        void update(WalkStore.Day value, int max, boolean today, Locale locale) {
            date = value.date();
            bar.fraction = value.steps() > 0 ? (float) value.steps() / max : 0;
            bar.fill = getContext().getColor(today ? R.color.accent : R.color.muted);
            bar.invalidate();
            label.setText(value.date().getDayOfWeek().getDisplayName(TextStyle.SHORT, locale));
            label.setTextColor(bar.fill);
            String day = dateLabel(date, locale);
            String description = value.recorded()
                ? getResources().getString(R.string.daily_steps, day, countLabel(value.steps(), locale))
                : getResources().getString(R.string.unrecorded_day, day);
            setContentDescription(description);
            setTooltipText(description);
        }
    }

    private final class Bar extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int track = getContext().getColor(R.color.border);
        private float fraction;
        private int fill;

        Bar(Context context) { super(context); }

        @Override protected void onDraw(Canvas canvas) {
            float half = Math.min(dp(11), getWidth() / 2f - dp(3));
            if (half <= 0) return;
            float center = getWidth() / 2f;
            float bottom = getHeight();
            float radius = dp(4);
            paint.setColor(track);
            canvas.drawRoundRect(center - half, 0, center + half, bottom, radius, radius, paint);
            if (fraction <= 0) return;
            paint.setColor(fill);
            float top = bottom - Math.max(dp(3), bottom * fraction);
            canvas.drawRoundRect(center - half, top, center + half, bottom, radius, radius, paint);
        }
    }
}
