package com.thedynamiclinker.yhwh.health;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.text.NumberFormat;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class HistoryActivity extends Activity implements HistoryChart.Listener {
    private enum Mode { STEPS, SLEEP, OVERLAY }
    private enum Scale { DAY, WEEK, MONTH, WEEKS, YEAR, ALL }
    private record Bucket(LocalDate start, LocalDate end, ActivityLog.Total total) {}
    private static final int INK = 0xfff7f1fb, MUTED = 0xffc0b3ca, ACCENT = 0xffdfc7f8;
    private static final int MATCH = -1, WRAP = -2;
    private WalkStore store;
    private SleepTracking tracker;
    private ConnectedSteps connected;
    private Mode mode;
    private Scale scale;
    private LocalDate anchor, start, end;
    private ActivityLog log;
    private final List<Bucket> buckets = new ArrayList<>();
    private final List<ActivityLog.Detail> details = new ArrayList<>();
    private ScrollView scroll;
    private LinearLayout page, modes, ranges, rows;
    private HorizontalScrollView scrollRanges;
    private HistoryChart chart;
    private Button date, prev, next, source, drill;
    private TextView headline, sub, note, legend, resolution, selected, listTitle;
    private DateTimeFormatter clock;
    private boolean visible, queued;
    private final Runnable changed = () -> {
        queued = false;
        if (visible) render(false);
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (prefs, key) -> {
        if (mode == Mode.SLEEP || external()) return;
        if (key == null) { schedule(); return; }
        if (!key.startsWith("steps.on.")) return;
        try {
            long day = Long.parseLong(key.substring("steps.on.".length()));
            if (scale == Scale.ALL || day >= start.toEpochDay() && day < end.toEpochDay()) schedule();
        } catch (NumberFormatException ignored) {}
    };
    private final Runnable reload = this::schedule;

    static void open(Context context, LocalDate date, boolean sleep) {
        launch(context, date, sleep ? Mode.SLEEP : Mode.STEPS, Scale.DAY);
    }
    static void week(Context context) { launch(context, LocalDate.now(), Mode.STEPS, Scale.WEEK); }
    static void overlay(Context context) { launch(context, LocalDate.now(), Mode.OVERLAY, Scale.WEEK); }
    static void sleepWeek(Context context) { launch(context, LocalDate.now(), Mode.SLEEP, Scale.WEEK); }

    private static void launch(Context context, LocalDate date, Mode mode, Scale scale) {
        context.startActivity(new Intent(context, HistoryActivity.class)
            .putExtra("date", date.toEpochDay()).putExtra("mode", mode.name()).putExtra("scale", scale.name()));
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        store = new WalkStore(this);
        tracker = SleepTracking.get(this);
        if (Build.VERSION.SDK_INT >= 34) connected = new ConnectedSteps(this, this::schedule);
        if (connected != null && state != null) connected.restore(state);
        Bundle options = state == null ? getIntent().getExtras() : state;
        if (options == null) options = new Bundle();
        mode = Mode.valueOf(options.getString("mode", "STEPS"));
        scale = Scale.valueOf(options.getString("scale", "DAY"));
        anchor = LocalDate.ofEpochDay(options.getLong("date", LocalDate.now().toEpochDay()));
        clock = DateTimeFormatter.ofPattern(DateFormat.is24HourFormat(this) ? "HH:mm" : "h:mm a");
        build();
        render(true);
        if (state != null) {
            chart.restore(state.getFloat("left"), state.getFloat("extent"), state.getInt("row"), state.getInt("selected"));
            scroll.post(() -> scroll.scrollTo(0, state.getInt("scroll")));
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (connected != null) connected.save(state);
        state.putString("mode", mode.name());
        state.putString("scale", scale.name());
        state.putLong("date", anchor.toEpochDay());
        state.putFloat("left", chart.left());
        state.putFloat("extent", chart.extent());
        state.putInt("row", chart.selectedRow());
        state.putInt("selected", chart.selection());
        state.putInt("scroll", scroll.getScrollY());
    }

    @Override protected void onStart() {
        super.onStart();
        visible = true;
        store.preferences.registerOnSharedPreferenceChangeListener(listener);
        tracker.observe(reload);
        if (connected != null) connected.start();
        render(false);
    }

    @Override protected void onStop() {
        visible = false;
        store.preferences.unregisterOnSharedPreferenceChangeListener(listener);
        tracker.removeObserver(reload);
        if (connected != null) connected.stop();
        scroll.removeCallbacks(changed);
        queued = false;
        super.onStop();
    }

    private void schedule() {
        if (visible && !queued) {
            queued = true;
            scroll.postDelayed(changed, external() ? 180 : 1800);
        }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] result) {
        super.onRequestPermissionsResult(request, permissions, result);
        if (connected != null) connected.onRequestPermissionsResult(request);
    }

    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private LinearLayout group(LinearLayout parent, boolean vertical) {
        LinearLayout group = new LinearLayout(this);
        group.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        group.setGravity(Gravity.CENTER_VERTICAL);
        if (parent != null) parent.addView(group, MATCH, WRAP);
        return group;
    }

    private TextView text(LinearLayout parent, String value, int sp, int color) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setPadding(0, dp(4), 0, dp(4));
        parent.addView(v, MATCH, WRAP);
        return v;
    }

    private Button button(LinearLayout parent, String value, float weight, Runnable action) {
        Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
        b.setText(value);
        b.setTextSize(14);
        b.setTextColor(ACCENT);
        b.setAllCaps(false);
        b.setMinimumWidth(dp(48));
        b.setMinWidth(dp(48));
        b.setMinHeight(dp(48));
        b.setPadding(dp(8), dp(3), dp(8), dp(3));
        b.setOnClickListener(v -> action.run());
        parent.addView(b, new LinearLayout.LayoutParams(weight == 0 ? WRAP : 0, WRAP, weight));
        return b;
    }

    private void build() {
        LinearLayout root = group(null, true);
        root.setFitsSystemWindows(true);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout header = group(root, false);
        header.setPadding(dp(6), 0, dp(6), 0);
        button(header, "‹", 0, this::finish).setContentDescription("Back");
        TextView title = text(header, "History", 21, INK);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, WRAP, 1));
        button(header, "Today", 0, () -> {
            anchor = LocalDate.now();
            scale = Scale.DAY;
            render(true);
        });
        button(header, "Share", 0, this::share);
        scroll = new ScrollView(this);
        root.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1));
        page = group(null, true);
        page.setPadding(dp(16), dp(4), dp(16), dp(24));
        scroll.addView(page, new ScrollView.LayoutParams(MATCH, WRAP, Gravity.CENTER_HORIZONTAL));
        scroll.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int width = Math.min(dp(720), r - l);
            if (width > 0 && page.getLayoutParams().width != width) {
                page.getLayoutParams().width = width;
                page.requestLayout();
            }
        });

        modes = group(page, false);
        modes.setBackgroundResource(R.drawable.message_panel);
        modes.setPadding(dp(4), dp(4), dp(4), dp(4));
        String[] labels = {"Steps", "Sleep", "Overlay"};
        for (Mode m : Mode.values()) button(modes, labels[m.ordinal()], 1, () -> {
            mode = m;
            if (m == Mode.OVERLAY && scale != Scale.DAY) scale = Scale.WEEK;
            render(true);
        });
        scrollRanges = new HorizontalScrollView(this);
        scrollRanges.setHorizontalScrollBarEnabled(false);
        page.addView(scrollRanges, MATCH, WRAP);
        ranges = group(null, false);
        scrollRanges.addView(ranges);
        String[] periods = {"Day", "Week", "Month", "13 weeks", "Year", "All"};
        for (Scale s : Scale.values()) button(ranges, periods[s.ordinal()], 0, () -> {
            scale = s;
            render(true);
        });
        LinearLayout nav = group(page, false);
        prev = button(nav, "‹", 0, () -> page(-1));
        prev.setContentDescription("Previous period");
        prev.setTextSize(25);
        date = button(nav, "", 1, this::pickDate);
        date.setTextSize(16);
        next = button(nav, "›", 0, () -> page(1));
        next.setContentDescription("Next period");
        next.setTextSize(25);

        LinearLayout card = group(page, true);
        card.setBackgroundResource(R.drawable.message_panel);
        card.setPadding(dp(14), dp(10), dp(14), dp(10));
        headline = text(card, "", 28, INK);
        headline.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        sub = text(card, "", 14, MUTED);
        legend = text(card, "", 13, ACCENT);
        chart = new HistoryChart(this, this);
        card.addView(chart, MATCH, dp(200));
        LinearLayout zoom = group(card, false);
        button(zoom, "−", 0, () -> chart.zoom(.5f)).setContentDescription("Zoom out");
        resolution = text(zoom, "", 13, MUTED);
        resolution.setGravity(Gravity.CENTER);
        resolution.setLayoutParams(new LinearLayout.LayoutParams(0, WRAP, 1));
        button(zoom, "+", 0, () -> chart.zoom(2)).setContentDescription("Zoom in");
        selected = text(card, "", 15, INK);
        selected.setGravity(Gravity.CENTER);
        selected.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        drill = button(card, "", 0, () -> {});
        drill.setLayoutParams(new LinearLayout.LayoutParams(MATCH, WRAP));
        source = button(page, "", 0, () -> { if (connected != null) connected.choose(); });
        source.setLayoutParams(new LinearLayout.LayoutParams(MATCH, WRAP));
        note = text(page, "", 13, MUTED);
        listTitle = text(page, "", 17, INK);
        listTitle.setPadding(0, dp(14), 0, dp(8));
        rows = group(page, true);
        setContentView(root);
    }

    private void highlight(LinearLayout buttons, int current) {
        for (int i = 0; i < buttons.getChildCount(); i++) {
            Button button = (Button) buttons.getChildAt(i);
            boolean on = i == current;
            button.setSelected(on);
            button.setBackgroundResource(on ? R.drawable.start_button : android.R.drawable.list_selector_background);
            button.setTextColor(on ? getColor(R.color.background) : MUTED);
            button.setVisibility(buttons == ranges && mode == Mode.OVERLAY && i > 1 ? View.GONE : View.VISIBLE);
        }
    }

    private void pickDate() {
        DatePickerDialog picker = new DatePickerDialog(this, (v, y, m, d) -> {
            anchor = LocalDate.of(y, m + 1, d);
            scale = Scale.DAY;
            render(true);
        }, anchor.getYear(), anchor.getMonthValue() - 1, anchor.getDayOfMonth());
        picker.getDatePicker().setMaxDate(System.currentTimeMillis());
        picker.show();
    }

    @Override public void page(int direction) {
        if (scale == Scale.ALL || direction > 0 && !next.isEnabled()) return;
        anchor = switch (scale) {
            case DAY -> anchor.plusDays(direction);
            case WEEK -> anchor.plusWeeks(direction);
            case MONTH -> anchor.plusMonths(direction);
            case WEEKS -> anchor.plusWeeks(13L * direction);
            case YEAR -> anchor.plusYears(direction);
            case ALL -> anchor;
        };
        if (anchor.isAfter(LocalDate.now())) anchor = LocalDate.now();
        render(true);
    }

    private void setRange() {
        LocalDate monday = anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        start = switch (scale) {
            case DAY -> anchor;
            case WEEK -> monday;
            case MONTH -> anchor.withDayOfMonth(1);
            case WEEKS -> monday.minusWeeks(12);
            case YEAR -> anchor.withDayOfYear(1);
            case ALL -> log.earliest(LocalDate.now()).withDayOfMonth(1);
        };
        end = switch (scale) {
            case DAY -> start.plusDays(1);
            case WEEK -> start.plusWeeks(1);
            case MONTH -> start.plusMonths(1);
            case WEEKS -> start.plusWeeks(13);
            case YEAR -> start.plusYears(1);
            case ALL -> LocalDate.now().withDayOfMonth(1).plusMonths(1);
        };
        prev.setEnabled(scale != Scale.ALL);
        next.setEnabled(scale != Scale.ALL && !end.isAfter(LocalDate.now()));
        prev.setAlpha(prev.isEnabled() ? 1 : .25f);
        next.setAlpha(next.isEnabled() ? 1 : .25f);
        date.setText(switch (scale) {
            case DAY -> fmt(start, "EEE, MMM d, yyyy");
            case MONTH -> fmt(start, "MMMM yyyy");
            case YEAR -> fmt(start, "yyyy");
            case ALL -> fmt(start, "MMM yyyy") + " – " + fmt(end.minusDays(1), "MMM yyyy");
            default -> fmt(start, start.getYear() == end.minusDays(1).getYear() ? "MMM d" : "MMM d, yy")
                + " – " + fmt(end.minusDays(1), "MMM d, yyyy");
        });
    }

    private boolean external() { return connected != null && connected.active(); }

    private void render(boolean reset) {
        log = new ActivityLog(external() ? connected.days() : store.stepHistory(),
            tracker.sessions(), ZoneId.systemDefault(), store.goal());
        setRange();
        highlight(modes, mode.ordinal());
        highlight(ranges, scale.ordinal());
        if (reset) {
            scroll.scrollTo(0, 0);
            scrollRanges.post(() -> {
                View item = ranges.getChildAt(scale.ordinal());
                scrollRanges.scrollTo(item.getLeft() - (scrollRanges.getWidth() - item.getWidth()) / 2, 0);
            });
        }
        List<HistoryChart.Bar> bars = new ArrayList<>();
        buckets.clear();
        details.clear();
        if (scale == Scale.DAY || mode == Mode.OVERLAY) {
            for (LocalDate d = start; d.isBefore(end); d = d.plusDays(1)) {
                List<WalkStore.Minute> minutes = mode == Mode.SLEEP ? Collections.emptyList()
                    : external() ? connected.minutes(d) : store.minutes(d);
                details.add(log.detail(d, minutes));
            }
        }
        if (scale != Scale.DAY) {
            for (LocalDate d = start; d.isBefore(end); ) {
                LocalDate until = switch (scale) {
                    case WEEKS -> d.plusWeeks(1);
                    case YEAR, ALL -> d.plusMonths(1);
                    default -> d.plusDays(1);
                };
                ActivityLog.Total total = log.total(d, until);
                buckets.add(new Bucket(d, until, total));
                String label = fmt(d, switch (scale) {
                    case WEEK -> "EEE";
                    case WEEKS -> "M/d";
                    case YEAR -> "MMM";
                    case ALL -> "MMM yy";
                    default -> "d";
                });
                bars.add(new HistoryChart.Bar(label, mode == Mode.SLEEP ? total.sleep() : total.steps()));
                d = until;
            }
        }
        ActivityLog.Total total = log.total(start, end);
        summary(total);
        boolean daily = scale == Scale.WEEK || scale == Scale.MONTH;
        int goal = daily && mode == Mode.STEPS ? store.goal() : 0;
        legend.setText(mode == Mode.OVERLAY ? "Sleep above  ·  Walking below  ·  Gray = other / unknown"
            : goal > 0 ? "Dashed line  ·  " + number(goal) + " step goal" : "");
        long estimated = 0;
        for (ActivityLog.Detail d : details) estimated += d.estimated(0, d.minutes);
        if (estimated > 0) {
            legend.append((legend.length() > 0 ? "\n" : "") + "Amber  ·  " + number(estimated) + " steps with estimated times");
        }
        legend.setVisibility(legend.length() == 0 ? View.GONE : View.VISIBLE);
        chart.getLayoutParams().height = dp(mode == Mode.OVERLAY ? scale == Scale.WEEK ? 290 : 135 : 194);
        chart.requestLayout();
        chart.setContentDescription(date.getText() + ", " + headline.getText() + ". Values listed below.");
        chart.bind(bars, details, mode == Mode.SLEEP, mode == Mode.OVERLAY, goal, reset);
        drill.setVisibility(View.GONE);
        if (chart.selection() < 0) selected.setText("Tap a bar or time. Pinch to zoom, drag to scroll.");
        else chart.restore(chart.left(), chart.extent(), chart.selectedRow(), chart.selection());
        source.setVisibility(connected == null || mode == Mode.SLEEP ? View.GONE : View.VISIBLE);
        if (connected != null) source.setText("Source  ·  " + connected.label() + "  ›");
        StringBuilder info = new StringBuilder();
        if (connected != null && mode != Mode.SLEEP && !connected.status().isEmpty())
            info.append(connected.status()).append("\n");
        if (mode != Mode.SLEEP && !details.isEmpty()) {
            long unknown = 0;
            for (ActivityLog.Detail day : details) unknown += day.untimed;
            boolean mismatch = false;
            for (ActivityLog.Detail day : details) {
                if (day.steps(0, day.minutes) > log.total(day.date, day.date.plusDays(1)).steps()) mismatch = true;
            }
            if (mismatch) info.append("Minute estimates exceed daily totals. Time zones or rounding may differ. ");
            if (unknown > 0) info.append(number(unknown)).append(" steps have no timing in this view. ");
            if (estimated > 0) info.append("Imported step times are approximate. They do not count as detected walks. ");
            else info.append(external() ? "Health Connect may group steps into intervals. "
                : "Steps are grouped by the minute the sensor reports for each batch. ");
        }
        if (mode != Mode.STEPS) {
            if (total.sleepDays() == 0) info.append("No sleep estimates for this period. ");
            if (total.incomplete()) info.append("Some sleep estimates have gaps. ");
            info.append("Sleep is split at local midnight. ");
        }
        if (mode == Mode.OVERLAY) {
            info.append("Green marks minutes with measured steps. Empty time is unclassified.");
            if (details.size() > 1) for (ActivityLog.Detail day : details)
                if (day.minutes != 1440) { info.append(" A clock change affects this week. Tap a day for local times."); break; }
        }
        note.setText(info.toString().trim());
        note.setVisibility(note.length() == 0 ? View.GONE : View.VISIBLE);
        showRows();
    }

    static String number(long n) { return NumberFormat.getIntegerInstance().format(n); }

    static String duration(long ms) {
        if (ms > 0 && ms < 60_000) return "<1 min";
        long m = ms / 60_000;
        return m < 60 ? m + " min" : number(m / 60) + " h " + m % 60 + " min";
    }

    private static String fmt(LocalDate d, String format) {
        return d.format(DateTimeFormatter.ofPattern(format));
    }

    private String time(long ms) {
        var t = Instant.ofEpochMilli(ms).atZone(log.zone);
        return t.format(clock) + (log.zone.getRules().getValidOffsets(t.toLocalDateTime()).size() > 1
            ? " " + t.getOffset() : "");
    }

    private String distance(long steps) {
        int rate = store.kcalPerThousand();
        return String.format(Locale.getDefault(), "%.2f %s", store.estimate(steps), store.miles() ? "mi" : "km")
            + (rate == 0 ? "" : "  ·  ~" + number(Math.round(steps * (rate / 1000.0))) + " kcal");
    }

    private void summary(ActivityLog.Total t) {
        if (mode == Mode.SLEEP) {
            headline.setText(t.sleepDays() == 0 ? "No sleep recorded" : duration(t.sleep()));
            headline.setTextColor(HistoryChart.SLEEP);
            sub.setText(t.sleepDays() < 2 ? "Estimated sleep" :
                duration(t.sleep() / t.sleepDays()) + " average across " + t.sleepDays() + " recorded days");
        } else {
            headline.setText(number(t.steps()) + " steps");
            headline.setTextColor(HistoryChart.WALK);
            String summary = distance(t.steps());
            if (mode == Mode.OVERLAY) summary += "  ·  " + (t.sleepDays() > 0 ? duration(t.sleep()) + " asleep" : "No sleep data");
            else if (scale == Scale.DAY) summary += "  ·  " + number(store.goal()) + " step goal";
            else if (t.stepDays() > 0) summary += "\n" + number(Math.round((double) t.steps() / t.stepDays()))
                + " daily average  ·  " + t.goals() + "/" + t.stepDays() + " recorded days at goal";
            else summary += "  ·  No steps recorded";
            sub.setText(summary);
        }
    }

    @Override public void scaleChanged(int bin) {
        resolution.setText(!details.isEmpty() ? bin == 60 ? "Hourly" : bin + " min"
            : switch (scale) { case WEEKS -> "Weekly"; case YEAR, ALL -> "Monthly"; default -> "Daily"; });
    }

    private String reading(long steps, long sleep) {
        return switch (mode) {
            case STEPS -> number(steps) + " steps";
            case SLEEP -> duration(sleep) + " asleep";
            case OVERLAY -> number(steps) + " steps  ·  " + duration(sleep) + " asleep";
        };
    }

    private String range(Bucket b) {
        return switch (scale) {
            case WEEKS -> fmt(b.start(), "MMM d") + " – " + fmt(b.end().minusDays(1), "MMM d");
            case YEAR, ALL -> fmt(b.start(), "MMMM yyyy");
            default -> fmt(b.start(), "EEE, MMM d");
        };
    }

    private void drillInto(Bucket b) {
        if (b.start().isAfter(LocalDate.now())) return;
        anchor = b.start();
        scale = switch (scale) {
            case WEEKS -> Scale.WEEK;
            case YEAR, ALL -> Scale.MONTH;
            default -> Scale.DAY;
        };
        render(true);
    }

    @Override public void inspect(int row, int first, int last) {
        if (details.isEmpty()) {
            Bucket b = buckets.get(first);
            selected.setText(range(b) + "\n" + reading(b.total().steps(), b.total().sleep())
                + (mode == Mode.STEPS ? "  ·  " + distance(b.total().steps()) : ""));
            drill.setVisibility(b.start().isAfter(LocalDate.now()) ? View.GONE : View.VISIBLE);
            drill.setText(switch (scale) {
                case YEAR, ALL -> "View month  ›";
                case WEEKS -> "View week  ›";
                default -> "View hours  ›";
            });
            drill.setOnClickListener(v -> drillInto(b));
            return;
        }
        ActivityLog.Detail d = details.get(row);
        var window = details.size() == 1
            ? new ActivityLog.Detail.Window(first, last, d.steps(first, last), d.sleep(first, last))
            : d.clockWindow(first, last);
        int a = window.first(), b = window.last();
        if (a < 0) {
            selected.setText("Clocks skipped this interval.");
            drill.setVisibility(View.GONE);
            return;
        }
        String title = (scale == Scale.WEEK ? fmt(d.date, "EEE  ") : "")
            + time(d.time(a)) + " – " + time(d.time(b));
        selected.setText(title + "\n" + reading(window.steps(), window.sleep())
            + (d.estimated(a, b) > 0 ? "  ·  estimated time" : ""));
        drill.setVisibility(d.date.isAfter(LocalDate.now()) || scale == Scale.DAY && b - a <= 1 ? View.GONE : View.VISIBLE);
        drill.setText(scale == Scale.WEEK ? "Open day  ›" : "See minutes  ›");
        drill.setOnClickListener(v -> {
            if (scale == Scale.WEEK) {
                anchor = d.date;
                scale = Scale.DAY;
                render(true);
            }
            chart.focus(0, a, b);
        });
    }

    private void row(String label, String value, int color, Runnable action) {
        LinearLayout line = group(rows, false);
        line.setMinimumHeight(dp(50));
        TextView l = text(line, label, 14, MUTED);
        l.setLayoutParams(new LinearLayout.LayoutParams(0, WRAP, 1));
        TextView r = text(line, value, 14, color);
        r.setLayoutParams(new LinearLayout.LayoutParams(0, WRAP, mode == Mode.OVERLAY ? 1.4f : 1));
        r.setGravity(Gravity.END);
        line.setBackgroundResource(android.R.drawable.list_selector_background);
        line.setFocusable(true);
        line.setOnClickListener(v -> action.run());
        line.setContentDescription(label + ", " + value);
        View border = new View(this);
        border.setBackgroundColor(getColor(R.color.border));
        rows.addView(border, MATCH, dp(1));
    }

    private void focusTime(int a, int b) {
        chart.focus(0, a, b);
        scroll.smoothScrollTo(0, Math.max(0, ((View) chart.getParent()).getTop() - dp(6)));
    }

    private void showRows() {
        rows.removeAllViews();
        if (scale != Scale.DAY) {
            listTitle.setText(switch (scale) {
                case YEAR, ALL -> "Months"; case WEEKS -> "Weeks"; default -> "Days";
            });
            for (int i = buckets.size() - 1; i >= 0; i--) {
                Bucket b = buckets.get(i);
                if (b.start().isAfter(LocalDate.now())) continue;
                ActivityLog.Total t = b.total();
                String value = switch (mode) {
                    case SLEEP -> t.sleepDays() > 0 ? duration(t.sleep()) + (t.incomplete() ? " *" : "") : "—";
                    case STEPS -> t.stepDays() > 0 ? number(t.steps()) + " steps" : "—";
                    case OVERLAY -> (t.stepDays() > 0 ? number(t.steps()) + " steps" : "—") + "   /   "
                        + (t.sleepDays() > 0 ? duration(t.sleep()) : "—");
                };
                row(range(b), value + "  ›", mode == Mode.SLEEP ? HistoryChart.SLEEP :
                    t.goals() > 0 && scale != Scale.ALL && scale != Scale.YEAR && scale != Scale.WEEKS
                        ? HistoryChart.WALK : INK, () -> drillInto(b));
            }
            return;
        }

        ActivityLog.Detail day = details.get(0);
        listTitle.setText(mode == Mode.STEPS ? "Steps by hour" : "Detected intervals");
        if (mode == Mode.STEPS) {
            for (int i = 0; i < day.minutes; i += 60) {
                int a = i, b = Math.min(i + 60, day.minutes);
                if (day.time(a) > System.currentTimeMillis()) break;
                long count = day.steps(a, b);
                boolean approximate = day.estimated(a, b) > 0;
                row(time(day.time(a)), number(count) + " steps" + (approximate ? " (est.)" : "") + "  ›",
                    approximate ? HistoryChart.ESTIMATE : count > 0 ? INK : MUTED, () -> focusTime(a, b));
            }
        } else {
            List<ActivityLog.Span> spans = new ArrayList<>(day.sleep);
            if (mode == Mode.OVERLAY) spans.addAll(day.walks());
            spans.sort(java.util.Comparator.comparingLong(ActivityLog.Span::from));
            for (ActivityLog.Span span : spans) {
                boolean asleep = day.sleep.stream().anyMatch(s -> s == span);
                int a = (int) ((span.from() - day.start) / ActivityLog.MINUTE);
                int b = (int) Math.ceil((double) (span.until() - day.start) / ActivityLog.MINUTE);
                row(time(span.from()) + " – " + time(span.until()), asleep
                    ? "Sleep  ·  " + duration(span.until() - span.from()) + (span.incomplete() ? " *" : "")
                    : "Walk  ·  " + number(day.measured(a, b)) + " steps", asleep ? HistoryChart.SLEEP : HistoryChart.WALK,
                    () -> focusTime(a, b));
            }
            if (spans.isEmpty()) text(rows, "No timed records for this day.", 14, MUTED);
        }
    }

    private void share() {
        String value = "YHWH Health  ·  " + date.getText()
            + (external() && mode != Mode.SLEEP ? "\nSource · " + connected.label() : "") + "\n" + headline.getText() + "\n" + sub.getText()
            + (chart.selection() >= 0 ? "\n" + selected.getText() : "");
        startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, value), "Share summary"));
    }
}
