package com.z2846852.notelight;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import java.util.Locale;

/** Ordinary Android controls, separate from the picture and absent in projection. */
final class StageControls extends LinearLayout {
    interface Actions {
        void selectMode(PitchAnalyzer.Mode mode);
        void selectScene(boolean rings);
        void selectDemo(int index);
        void project();
        void retry();
        void update();
    }

    private static final int PAPER = 0xFFF1F6FF, MUTED = 0xFFB6C5E2, INK = 0xFF091022;
    private static final int MINT = 0xFF65F6EC, WHEAT = 0xFFFFD27E;
    private static final String[] PHRASES = {"琶音", "和弦", "旋律"};
    private final Actions actions;
    private final LinearLayout readout, tools, modes;
    private final TextView title, detail, singing, poly, melody, ensemble, choose, rings, falls, stop;
    private PitchAnalyzer.Mode detector;
    private static final String[] MODE_NAMES = {"人声", "原版", "旋律", "复音"};
    private static final String[] MODE_DETAILS = {"人声  ·  单音", "原版  ·  钢琴", "旋律  ·  高音优先", "复音  ·  实验"};
    private String fault = "", retry = "";
    private boolean solo, circular, compact;
    private int demo = -1;
    private long nextReading;
    private boolean heard, unpitched;
    private long soundSince = -1;

    StageControls(Context context, Actions actions) {
        super(context);
        this.actions = actions;
        setGravity(Gravity.CENTER_VERTICAL);
        setBaselineAligned(false);
        setPadding(dp(10),dp(3),dp(6),dp(3));
        GradientDrawable shade = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF090F22,0xEC090F22,0xAA090F22});
        setBackground(shade);
        readout = new LinearLayout(context);
        readout.setOrientation(VERTICAL);
        readout.setGravity(Gravity.CENTER_VERTICAL);
        readout.setPadding(dp(5),0,dp(5),0);
        title = label("", PAPER, 17);
        detail = label("", MUTED, 11);
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        detail.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        readout.addView(title,new LayoutParams(-1,dp(24)));
        readout.addView(detail,new LayoutParams(-1,dp(17)));
        readout.setOnClickListener(v -> actions.retry());
        readout.setClickable(false);
        addView(readout, new LayoutParams(0,dp(50),1));
        tools = new LinearLayout(context);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        tools.setBaselineAligned(false);
        modes = group();
        singing = button(modes, "人声", 48, v -> actions.selectMode(PitchAnalyzer.Mode.SOLO));
        poly = button(modes, "原版", 48, v -> actions.selectMode(PitchAnalyzer.Mode.POLY));
        melody = button(modes, "旋律", 48, v -> actions.selectMode(PitchAnalyzer.Mode.MELODY));
        ensemble = button(modes, "复音", 48, v -> actions.selectMode(PitchAnalyzer.Mode.ENSEMBLE));
        choose = button(modes, "模式", 70, this::modeMenu);
        singing.setContentDescription("人声 · 单音");
        poly.setContentDescription("原版 · 钢琴识别");
        melody.setContentDescription("旋律 · 高音优先");
        ensemble.setContentDescription("复音 · 八音实验");
        stop = button(tools, "结束演示", 96, v -> actions.selectDemo(-1));
        ((LayoutParams) stop.getLayoutParams()).setMarginEnd(dp(8));
        stop.setBackground(tile(WHEAT));
        stop.setTextColor(INK);
        LinearLayout scenes = group();
        rings = button(scenes,"星环",48,v -> actions.selectScene(!compact));
        falls = button(scenes,"极光",48,v -> actions.selectScene(compact));
        TextView project = button(tools, "投影", 52, v -> actions.project());
        project.setBackground(tile(PAPER));
        project.setTextColor(INK);
        TextView more = button(tools, "•••", 48, this::menu);
        more.setContentDescription("演示乐句和检查更新");
        addView(tools,new LayoutParams(-2,dp(50)));
        setMode(PitchAnalyzer.Mode.POLY);
        setScene(false);
        setDemo(-1);
    }

    @Override protected void onMeasure(int width, int height) {
        int available = MeasureSpec.getSize(width) - getPaddingLeft() - getPaddingRight();
        boolean next = available < dp(560);
        if (compact != next) {
            compact = next;
            ((LayoutParams) stop.getLayoutParams()).width = dp(compact ? 48 : 96);
            stop.setText(compact ? "结束" : "结束演示");
        }
        singing.setVisibility(compact ? GONE : VISIBLE);
        poly.setVisibility(compact ? GONE : VISIBLE);
        melody.setVisibility(compact ? GONE : VISIBLE);
        ensemble.setVisibility(compact ? GONE : VISIBLE);
        choose.setVisibility(compact ? VISIBLE : GONE);
        rings.setVisibility(compact && !circular ? GONE : VISIBLE);
        falls.setVisibility(compact && circular ? GONE : VISIBLE);
        super.onMeasure(width, height);
    }

    private LinearLayout group() {
        LinearLayout group = new LinearLayout(getContext());
        group.setBackground(tile(0xFF15213D));
        group.setPadding(0,0,0,0);
        group.setBaselineAligned(false);
        LayoutParams lp = new LayoutParams(-2,dp(48));
        lp.setMarginEnd(dp(8));
        tools.addView(group, lp);
        return group;
    }

    private TextView button(LinearLayout row, String text, int width, View.OnClickListener click) {
        TextView v = label(text,PAPER,14);
        v.setPadding(dp(3),0,dp(3),0);
        v.setFocusable(true);
        v.setOnClickListener(click);
        v.setForeground(new RippleDrawable(ColorStateList.valueOf(0x557EBDF0), null, tile(PAPER)));
        row.addView(v, new LayoutParams(dp(width),dp(48)));
        return v;
    }

    private TextView label(String text, int color, int size) {
        TextView v = new TextView(getContext());
        v.setTextColor(color);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setHorizontallyScrolling(false);
        v.setIncludeFontPadding(false);
        v.setAutoSizeTextTypeUniformWithConfiguration(10, size, 1, TypedValue.COMPLEX_UNIT_SP);
        v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        v.setGravity(Gravity.CENTER);
        v.setText(text);
        return v;
    }

    private InsetDrawable tile(int color) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(9));
        return new InsetDrawable(background,0,dp(5),0,dp(5));
    }

    private int dp(int n) { return Math.round(getResources().getDisplayMetrics().density * n); }

    private void option(TextView choice, boolean selected, int accent) {
        choice.setSelected(selected);
        choice.setBackground(selected ? tile(accent) : null);
        choice.setTextColor(selected ? INK : MUTED);
    }

    void setMode(PitchAnalyzer.Mode value) {
        detector = value;
        solo = value == PitchAnalyzer.Mode.SOLO;
        choose.setText(MODE_NAMES[value.ordinal()] + " ▾");
        choose.setContentDescription("切换识别模式，当前" + MODE_DETAILS[value.ordinal()]);
        requestLayout();
        option(singing, solo, MINT);
        option(poly, value == PitchAnalyzer.Mode.POLY, MINT);
        option(melody, value == PitchAnalyzer.Mode.MELODY, MINT);
        option(ensemble, value == PitchAnalyzer.Mode.ENSEMBLE, MINT);
        option(choose, true, MINT);
        idle();
    }

    void setScene(boolean circular) {
        this.circular = circular;
        requestLayout();
        option(rings, circular, WHEAT);
        option(falls, !circular, WHEAT);
    }

    void setDemo(int pattern) {
        demo = pattern;
        modes.setVisibility(demo < 0 ? VISIBLE : GONE);
        stop.setVisibility(demo < 0 ? GONE : VISIBLE);
        fault("", "");
    }

    private void modeMenu(View anchor) {
        PopupMenu list = new PopupMenu(getContext(), anchor);
        for (PitchAnalyzer.Mode value : PitchAnalyzer.Mode.values())
            list.getMenu().add(0, value.ordinal()+1, value.ordinal(), MODE_DETAILS[value.ordinal()]);
        list.setOnMenuItemClickListener(item -> {
            actions.selectMode(PitchAnalyzer.Mode.values()[item.getItemId()-1]);
            return true;
        });
        list.show();
    }

    private void menu(View anchor) {
        PopupMenu menu = new PopupMenu(getContext(), anchor);
        for (int i = 0; i < PHRASES.length; i++)
            menu.getMenu().add(0, i + 1, i, "演示 · " + PHRASES[i]);
        menu.getMenu().add(0, 4, 3, "检查更新");
        menu.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 4) actions.update();
            else actions.selectDemo(item.getItemId() - 1);
            return true;
        });
        menu.show();
    }

    void fault(String message, String prompt) {
        fault = message;
        retry = prompt;
        readout.setClickable(!message.isEmpty());
        readout.setFocusable(!message.isEmpty());
        idle();
    }

    void idle() {
        heard = unpitched = false;
        soundSince = -1;
        nextReading = 0;
        title.setTextColor(fault.isEmpty() ? PAPER : WHEAT);
        title.setText(!fault.isEmpty() ? fault : demo >= 0 ? "演示" : solo ? "等待人声" : "等待琴声");
        detail.setText(!fault.isEmpty() ? retry : demo >= 0 ? PHRASES[demo] : MODE_DETAILS[detector.ordinal()]);
    }

    void live(PitchAnalyzer.Result result, long now) {
        if (result.notes.length == 0) {
            if (heard) idle();
            if (result.rms < .004) {
                if (unpitched) idle();
                soundSince = -1;
            } else if (soundSince < 0) {
                soundSince = now;
            } else if (!unpitched && now - soundSince > 240) {
                detail.setText("有声音，未定音");
                unpitched = true;
            }
            return;
        }
        if (now < nextReading) return;
        nextReading = now + 65;
        heard = true;
        String name = names(result.notes, result.notes.length);
        int cents = Math.round(100 * (result.pitches[0] - result.notes[0]));
        title.setText(solo ? String.format(Locale.US, "%s  %+d 音分", name, cents) : name);
        detail.setText(String.format(Locale.US, solo ? "%.1f Hz" : detector == PitchAnalyzer.Mode.MELODY ? "旋律  %.1f Hz" : "主频  %.1f Hz", result.frequency));
    }

    void preview(int[] keys, int count, boolean phrase) {
        title.setTextColor(PAPER);
        title.setText(names(keys,count));
        detail.setText(phrase ? "演示 · " + PHRASES[demo] : "手动试键");
    }

    private String names(int[] keys, int count) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < count; i++) {
            if (compact && i == 2 && count > 3) return text + "  +" + (count - i);
            if (i > 0) text.append("  ");
            text.append(PitchAnalyzer.noteName(keys[i]));
        }
        return text.toString();
    }
}
