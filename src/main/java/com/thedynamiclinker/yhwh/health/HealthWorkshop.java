package com.thedynamiclinker.yhwh.health;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.time.LocalDate;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Display preferences live separately from health records, permission decisions and tracking. */
public final class HealthWorkshop {
    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("health.presentation", Context.MODE_PRIVATE);
    }
    public static String read(Context c) { return prefs(c).getString("styles", "{}"); }
    public static void connection(Context c, boolean connected) {
        prefs(c).edit().putBoolean("connected", connected).apply();
    }
    public static boolean destination(String screen) {
        return one(screen,"WALK","DIET","SLEEP","settings","history");
    }
    private static boolean one(Object value, String... choices) {
        for (String s:choices) if (s.equals(value)) return true;
        return false;
    }
    private static boolean color(Object v) { return v instanceof String s && s.matches("#[0-9a-fA-F]{6}"); }
    private static boolean range(Object v, int low, int high) {
        return v instanceof Number n && n.intValue()==n.doubleValue() && n.intValue()>=low && n.intValue()<=high;
    }
    private static boolean text(Object v,int max) {
        return v instanceof String s && !s.trim().isEmpty() && s.length()<=max &&
            !s.matches("(?s).*[\\p{Cntrl}\\u202a-\\u202e\\u2066-\\u2069].*");
    }
    private static boolean validControl(JSONObject rule) throws JSONException {
        if (!one(rule.opt("target"), "agent","tools","walk","diet","sleep","title","settings","history")) return false;
        boolean changed=false;
        for (Iterator<String> keys=rule.keys();keys.hasNext();) {
            String k=keys.next(); Object value=rule.get(k);
            if (k.equals("target")) continue;
            if (!k.equals("when")) changed=true;
            boolean valid=switch(k) {
                case "when" -> one(value,"always","connected","disconnected");
                case "title","subtitle" -> text(value,48);
                case "color","subtitleColor","background" -> color(value);
                case "font" -> one(value,"monospace","sans-serif","serif");
                case "size" -> range(value,11,28);
                case "subtitleSize" -> range(value,10,20);
                case "radius" -> range(value,0,32);
                default -> false;
            };
            if (!valid) return false;
        }
        return changed;
    }
    public static boolean apply(Context c,String json) {
        try {
            JSONObject o=new JSONObject(json);
            for (Iterator<String> keys=o.keys();keys.hasNext();) {
                String k=keys.next(); Object value=o.get(k);
                boolean valid=switch(k) {
                    case "ui" -> {
                        JSONArray rules=o.getJSONArray(k);
                        if (rules.length()>128) yield false;
                        for (int i=0;i<rules.length();i++) if (!validControl(rules.getJSONObject(i))) yield false;
                        yield true;
                    }
                    case "showPhoto","showQuote","showDistance","historyFirst" -> value instanceof Boolean;
                    case "accent","background","stepsColor" -> color(value);
                    case "stepsSize" -> range(value,28,76);
                    case "startTab" -> one(value,"WALK","DIET","SLEEP");
                    case "tabs" -> one(value,"WDS","WSD","DWS","DSW","SWD","SDW");
                    default -> false;
                };
                if (!valid) return false;
            }
            return read(c).equals(json) || (prefs(c).edit().putString("styles",json).commit() && read(c).equals(json));
        } catch (JSONException | RuntimeException bad) { return false; }
    }

    /** Local scalar inputs for a card. Never includes notes, dates or Health Connect content. */
    public static String metrics(Context c) {
        try {
            WalkStore log=new WalkStore(c);
            List<WalkStore.Day> days=log.recentDays(LocalDate.now(),7);
            long total=0; int count=0,met=0;
            for (WalkStore.Day d:days) if (d.recorded()) {
                count++; total+=d.steps();
                if (d.steps()>=log.goal()) met++;
            }
            long minutes=0;
            for (SleepLog.Session session:new SleepLog(c.getSharedPreferences("sleep_sessions",Context.MODE_PRIVATE)).latest()) {
                if (session.valid() && !session.incomplete()) {
                    minutes=(session.endMillis()-session.startMillis())/60000;
                    break;
                }
            }
            int steps=log.stepsToday();
            return new JSONObject().put("steps",steps).put("goal",log.goal()).put("steps7",total)
                    .put("days7",count).put("met7",met).put("distanceKm",steps*(double)log.strideCm()/100000)
                    .put("sleepMinutes",minutes).toString();
        } catch (JSONException | RuntimeException bad) { return "{}"; }
    }

    private final MainActivity a;
    private JSONObject config=new JSONObject();
    private boolean connected;
    private int accent;
    HealthWorkshop(MainActivity activity) { a=activity;refresh(); }
    String initialTab() { return config.optString("startTab","WALK"); }
    private int tint(JSONObject obj,String key,int fallback) {
        return obj.has(key)?Color.parseColor(obj.optString(key)):fallback;
    }
    private int dp(int units) { return Math.round(a.getResources().getDisplayMetrics().density*units); }
    private JSONObject rule(String target) {
        JSONObject r=new JSONObject();
        JSONArray ui=config.optJSONArray("ui");
        if (ui==null) return r;
        for (int i=0;i<ui.length();i++) {
            JSONObject part=ui.optJSONObject(i);
            if (part==null || !target.equals(part.optString("target")) ||
                    !one(part.optString("when","always"),"always",connected?"connected":"disconnected")) continue;
            try {
                for(Iterator<String> keys=part.keys();keys.hasNext();) {
                    String key=keys.next(); r.put(key,part.get(key));
                }
            } catch (JSONException ignored) {}
        }
        return r;
    }
    void refresh() {
        try { config=new JSONObject(read(a)); }
        catch (JSONException bad) { config=new JSONObject(); }
        connected=prefs(a).getBoolean("connected",false);
        accent=tint(config,"accent",a.getColor(R.color.accent));
        a.findViewById(R.id.health_root).setBackgroundColor(tint(config,"background",a.getColor(R.color.background)));
        a.findViewById(R.id.viewport).setBackgroundColor(tint(config,"background",a.getColor(R.color.background)));
        a.findViewById(R.id.health_photo).setVisibility(config.optBoolean("showPhoto",true)?View.VISIBLE:View.INVISIBLE);
        a.findViewById(R.id.health_quote).setVisibility(config.optBoolean("showQuote",true)?View.VISIBLE:View.GONE);
        a.findViewById(R.id.distance).setVisibility(config.optBoolean("showDistance",true)?View.VISIBLE:View.GONE);
        TextView steps=a.findViewById(R.id.steps);
        steps.setTextColor(tint(config,"stepsColor",a.getColor(R.color.text)));
        steps.setAutoSizeTextTypeUniformWithConfiguration(24,config.optInt("stepsSize",56),2,TypedValue.COMPLEX_UNIT_SP);
        ((ProgressBar)a.findViewById(R.id.walk_goal_meter)).setProgressTintList(ColorStateList.valueOf(accent));
        ((TextView)a.findViewById(R.id.walk_today_title)).setTextColor(accent);
        ((TextView)a.findViewById(R.id.edit_walk_goal)).setTextColor(accent);
        LinearLayout page=a.findViewById(R.id.page);
        place(page,a.findViewById(R.id.step_history),config.optBoolean("historyFirst")?2:3);
        LinearLayout nav=a.findViewById(R.id.health_navigation);
        String order=config.optString("tabs","WDS");
        for(int i=0;i<3;i++) place(nav,a.findViewById(switch(order.charAt(i)) {
            case 'D' -> R.id.diet_tab; case 'S' -> R.id.sleep_tab; default -> R.id.walk_tab;
        }),i);
        style(R.id.health_agent,"agent",connected?"Talk to agent":a.getString(R.string.health_agent),15,true);
        style(R.id.health_tools,"tools",a.getString(R.string.health_tools),14,false);
        style(R.id.health_title,"title",a.getString(R.string.app_name),22,false);
        style(R.id.open_walk_settings,"settings",a.getString(R.string.walk_settings),14,false);
        style(R.id.open_step_history,"history",a.getString(R.string.view_step_history),14,false);
        style(R.id.walk_tab,"walk",a.getString(R.string.walk_tab),14,false);
        style(R.id.diet_tab,"diet",a.getString(R.string.diet_tab),14,false);
        style(R.id.sleep_tab,"sleep",a.getString(R.string.sleep_tab_label),14,false);
    }
    private void place(LinearLayout parent,View child,int index) {
        if(parent.indexOfChild(child)!=index){ parent.removeView(child);parent.addView(child,index); }
    }
    void tintTab(Button button, boolean selected) {
        JSONObject r=rule(button.getId()==R.id.walk_tab?"walk":button.getId()==R.id.sleep_tab?"sleep":"diet");
        int fg=selected?a.getColor(R.color.background):tint(r,"color",a.getColor(R.color.muted));
        paint(button,r,fg,selected,false);
    }
    private void paint(TextView v,JSONObject r,int fg,boolean filled,boolean isTitle) {
        v.setTextColor(fg);
        if (filled||r.has("background")||r.has("radius")) {
            GradientDrawable background=new GradientDrawable();
            background.setColor(filled?accent:tint(r,"background",a.getColor(R.color.card)));
            background.setCornerRadius(dp(r.optInt("radius",14)));
            v.setBackground(background);
        } else if(isTitle) v.setBackground(null);
        else v.setBackgroundResource(android.R.drawable.list_selector_background);
    }
    private void style(int id,String target,String fallback,int defaultSize,boolean primary) {
        TextView v=a.findViewById(id);
        JSONObject r=rule(target);
        String top=r.optString("title",fallback), bottom=r.optString("subtitle",primary&&connected?"ChatGPT connected":"");
        boolean title=target.equals("title");
        int fg=tint(r,"color",primary?a.getColor(R.color.background):title?a.getColor(R.color.text):accent);
        paint(v,r,fg,primary&&!r.has("background"),title);
        v.setTextSize(r.optInt("size",defaultSize));
        v.setTypeface(Typeface.create(r.optString("font","sans-serif-medium"),Typeface.NORMAL));
        v.setMaxLines(4);
        if(bottom.isEmpty()){v.setText(top);return;}
        SpannableString text=new SpannableString(top+"\n"+bottom);
        int px=Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,r.optInt("subtitleSize",11),a.getResources().getDisplayMetrics()));
        text.setSpan(new AbsoluteSizeSpan(px),top.length()+1,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if(r.has("subtitleColor"))text.setSpan(new ForegroundColorSpan(tint(r,"subtitleColor",fg)),top.length()+1,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        v.setText(text);
    }
}
