package com.blocco.touch;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int REQ_OVERLAY = 2001;
    private static final int REQ_OVERLAY_AND_TOGGLE = 2002;

    // Refined Eastern Minimal Palette (Sumi charcoal, Washi ivory, Vermilion, Celadon, Gold hairline)
    private static final int COL_BG = 0xFF0E0D0C;
    private static final int COL_SURFACE = 0xFF161412;
    private static final int COL_HAIRLINE = 0xFF292521;
    private static final int COL_IVORY = 0xFFEFEAE1;
    private static final int COL_ASH = 0xFF91897E;
    private static final int COL_MUTED = 0xFF635D55;
    private static final int COL_VERMILION = 0xFFC43C2B;
    private static final int COL_VERMILION_SOFT = 0x33C43C2B;
    private static final int COL_JADE = 0xFF7DA88B;
    private static final int COL_GOLD = 0xFFC4A56E;

    private FrameLayout sealOuterRing;
    private LinearLayout sealCircleBtn;
    private ImageView sealIconView;
    private TextView sealLabelView;
    private TextView statusHeadlineView;
    private TextView statusSubView;
    private TextView modeDotView;
    private TextView modeTextView;
    private TextView overlayBtnView;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private boolean visible = false;

    private final Runnable refreshTask = new Runnable() {
        @Override
        public void run() {
            if (!visible) return;
            refreshStatusAsync();
            mainHandler.postDelayed(this, 800);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        handleAutoShow(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleAutoShow(intent);
    }

    private void handleAutoShow(Intent intent) {
        if (intent != null && intent.getBooleanExtra("auto_show", false)) {
            if (Settings.canDrawOverlays(this) && !OverlayService.isRunning()) {
                startOverlayService(OverlayService.ACTION_SHOW);
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        visible = true;
        updateUi(OverlayService.isHardwareMode(), OverlayService.isLocked(), OverlayService.getDeviceName());
        mainHandler.post(refreshTask);
    }

    @Override
    protected void onPause() {
        visible = false;
        mainHandler.removeCallbacks(refreshTask);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        executor.shutdown();
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OVERLAY || requestCode == REQ_OVERLAY_AND_TOGGLE) {
            if (Settings.canDrawOverlays(this)) {
                String action = (requestCode == REQ_OVERLAY_AND_TOGGLE)
                        ? OverlayService.ACTION_TOGGLE
                        : OverlayService.ACTION_SHOW;
                startOverlayService(action);
            } else {
                Toast.makeText(this, "Overlay permission was not granted", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(OverlayService.PREFS_NAME, MODE_PRIVATE);
    }

    private GradientDrawable rectBg(int fillColor, int strokeColor, int strokeDp, int radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(fillColor);
        gd.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0 && strokeDp > 0) {
            gd.setStroke(dp(strokeDp), strokeColor);
        }
        return gd;
    }

    private GradientDrawable ovalBg(int fillColor, int strokeColor, int strokeDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(fillColor);
        if (strokeColor != 0 && strokeDp > 0) {
            gd.setStroke(dp(strokeDp), strokeColor);
        }
        return gd;
    }

    private View hairline(int marginTopDp, int marginBottomDp) {
        View v = new View(this);
        v.setBackgroundColor(COL_HAIRLINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        lp.topMargin = dp(marginTopDp);
        lp.bottomMargin = dp(marginBottomDp);
        v.setLayoutParams(lp);
        return v;
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(COL_BG);
        scroll.setFillViewport(true);

        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setGravity(Gravity.CENTER_HORIZONTAL);
        outer.setPadding(dp(26), dp(36), dp(26), dp(34));
        scroll.addView(outer);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int maxWidth = Math.min(getResources().getDisplayMetrics().widthPixels - dp(52), dp(470));
        container.setLayoutParams(new LinearLayout.LayoutParams(
                maxWidth, LinearLayout.LayoutParams.WRAP_CONTENT));
        outer.addView(container);

        // === CLEAN MINIMAL HEADER ===
        TextView eyebrow = new TextView(this);
        eyebrow.setText("MOVINKPAD 11 · LIGHTBOX");
        eyebrow.setTextColor(COL_GOLD);
        eyebrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        eyebrow.setLetterSpacing(0.22f);
        container.addView(eyebrow);

        TextView title = new TextView(this);
        title.setText("Touch Lock");
        title.setTextColor(COL_IVORY);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        title.setTypeface(Typeface.SERIF, Typeface.NORMAL);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = dp(3);
        title.setLayoutParams(titleLp);
        container.addView(title);

        container.addView(hairline(18, 22));

        // === INTERACTIVE CENTER MEDALLION CARD ===
        LinearLayout heroCard = new LinearLayout(this);
        heroCard.setOrientation(LinearLayout.VERTICAL);
        heroCard.setGravity(Gravity.CENTER_HORIZONTAL);
        heroCard.setBackground(rectBg(COL_SURFACE, COL_HAIRLINE, 1, 18));
        heroCard.setPadding(dp(22), dp(26), dp(22), dp(22));
        LinearLayout.LayoutParams heroLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        heroLp.bottomMargin = dp(16);
        heroCard.setLayoutParams(heroLp);
        container.addView(heroCard);

        // Concentric outer ring
        sealOuterRing = new FrameLayout(this);
        int outerSize = dp(126);
        sealOuterRing.setLayoutParams(new LinearLayout.LayoutParams(outerSize, outerSize));
        sealOuterRing.setBackground(ovalBg(Color.TRANSPARENT, COL_HAIRLINE, 1));
        heroCard.addView(sealOuterRing);

        // Inner tappable circle
        sealCircleBtn = new LinearLayout(this);
        sealCircleBtn.setOrientation(LinearLayout.VERTICAL);
        sealCircleBtn.setGravity(Gravity.CENTER);
        int innerSize = dp(104);
        FrameLayout.LayoutParams innerLp = new FrameLayout.LayoutParams(innerSize, innerSize);
        innerLp.gravity = Gravity.CENTER;
        sealCircleBtn.setLayoutParams(innerLp);
        sealCircleBtn.setClickable(true);
        sealCircleBtn.setOnClickListener(v -> {
            v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(80).withEndAction(() ->
                    v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()).start();
            onToggleTouchClicked();
        });
        sealOuterRing.addView(sealCircleBtn);

        sealIconView = new ImageView(this);
        LinearLayout.LayoutParams sIconLp = new LinearLayout.LayoutParams(dp(28), dp(28));
        sealIconView.setLayoutParams(sIconLp);
        sealCircleBtn.addView(sealIconView);

        sealLabelView = new TextView(this);
        sealLabelView.setText("TOUCH");
        sealLabelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        sealLabelView.setTypeface(Typeface.SERIF, Typeface.NORMAL);
        sealLabelView.setLetterSpacing(0.18f);
        LinearLayout.LayoutParams skLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        skLp.topMargin = dp(6);
        sealLabelView.setLayoutParams(skLp);
        sealCircleBtn.addView(sealLabelView);

        statusHeadlineView = new TextView(this);
        statusHeadlineView.setText("Finger Touch Active");
        statusHeadlineView.setTextColor(COL_IVORY);
        statusHeadlineView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        statusHeadlineView.setTypeface(Typeface.SERIF, Typeface.NORMAL);
        statusHeadlineView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        shLp.topMargin = dp(18);
        statusHeadlineView.setLayoutParams(shLp);
        heroCard.addView(statusHeadlineView);

        statusSubView = new TextView(this);
        statusSubView.setText("Tap the center button to lock fingers for lightbox tracing");
        statusSubView.setTextColor(COL_ASH);
        statusSubView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        statusSubView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ssLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ssLp.topMargin = dp(4);
        statusSubView.setLayoutParams(ssLp);
        heroCard.addView(statusSubView);

        // Mode indicator strip
        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        modeRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams drLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        drLp.topMargin = dp(14);
        modeRow.setLayoutParams(drLp);
        heroCard.addView(modeRow);

        modeDotView = new TextView(this);
        modeDotView.setText("●");
        modeDotView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8);
        modeDotView.setTextColor(COL_JADE);
        modeRow.addView(modeDotView);

        modeTextView = new TextView(this);
        modeTextView.setText("Standalone Lightbox · no PC required");
        modeTextView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        modeTextView.setTextColor(COL_ASH);
        modeTextView.setLetterSpacing(0.04f);
        LinearLayout.LayoutParams dtLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dtLp.leftMargin = dp(6);
        modeTextView.setLayoutParams(dtLp);
        modeRow.addView(modeTextView);

        // === FLOATING OVERLAY BUTTON ===
        overlayBtnView = new TextView(this);
        overlayBtnView.setText("SHOW FLOATING BUTTON");
        overlayBtnView.setGravity(Gravity.CENTER);
        overlayBtnView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        overlayBtnView.setTypeface(Typeface.SERIF, Typeface.NORMAL);
        overlayBtnView.setLetterSpacing(0.14f);
        overlayBtnView.setPadding(dp(18), dp(15), dp(18), dp(15));
        LinearLayout.LayoutParams obLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        obLp.bottomMargin = dp(22);
        overlayBtnView.setLayoutParams(obLp);
        overlayBtnView.setClickable(true);
        overlayBtnView.setOnClickListener(v -> onOverlayButtonClicked());
        container.addView(overlayBtnView);

        // === MINIMAL SETTINGS SECTION ===
        TextView optHeader = new TextView(this);
        optHeader.setText("SETTINGS");
        optHeader.setTextColor(COL_GOLD);
        optHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        optHeader.setLetterSpacing(0.22f);
        container.addView(optHeader);

        container.addView(hairline(8, 2));

        container.addView(makePreferenceRow(
                "Lightbox Mode",
                "Keep screen awake while finger touch is locked",
                prefs().getBoolean(OverlayService.KEY_KEEP_SCREEN_ON, true),
                isChecked -> {
                    prefs().edit().putBoolean(OverlayService.KEY_KEEP_SCREEN_ON, isChecked).apply();
                    notifyOverlayRefresh();
                }));

        container.addView(hairline(2, 2));

        container.addView(makePreferenceRow(
                "Compact Button",
                "Show only the minimal circular button in the corner",
                prefs().getBoolean(OverlayService.KEY_COMPACT_MODE, false),
                isChecked -> {
                    prefs().edit().putBoolean(OverlayService.KEY_COMPACT_MODE, isChecked).apply();
                    notifyOverlayRefresh();
                }));

        container.addView(hairline(2, 2));

        container.addView(makePreferenceRow(
                "Discreet Opacity",
                "Dim the floating button while tracing on paper",
                prefs().getBoolean(OverlayService.KEY_DISCREET_OPACITY, true),
                isChecked -> {
                    prefs().edit().putBoolean(OverlayService.KEY_DISCREET_OPACITY, isChecked).apply();
                    notifyOverlayRefresh();
                }));

        container.addView(hairline(2, 22));

        // === SAFETY & EMERGENCY RECOVERY FOOTER ===
        LinearLayout footerRow = new LinearLayout(this);
        footerRow.setOrientation(LinearLayout.HORIZONTAL);
        container.addView(footerRow);

        View accentBar = new View(this);
        accentBar.setBackgroundColor(COL_VERMILION);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                dp(2), LinearLayout.LayoutParams.MATCH_PARENT);
        barLp.rightMargin = dp(14);
        accentBar.setLayoutParams(barLp);
        footerRow.addView(accentBar);

        TextView footerText = new TextView(this);
        footerText.setText(
                "Works unplugged · Standalone Lightbox needs no PC or USB\n"
                        + "Wacom Pen · tap the corner button to unlock instantly\n"
                        + "No pen nearby · hold the corner button 3s (or use notification)\n"
                        + "Drag / Long-press · move the button or reopen settings\n"
                        + "Hardware Mode (optional PC) · also lets pen draw in apps + Vol+/Vol− unlock");
        footerText.setTextColor(COL_ASH);
        footerText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        footerText.setLineSpacing(dp(4), 1.0f);
        footerRow.addView(footerText);

        setContentView(scroll);
    }

    private interface ToggleCallback {
        void onChanged(boolean checked);
    }

    private LinearLayout makePreferenceRow(String title, String desc, boolean initial, ToggleCallback cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(12));

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(textCol);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(COL_IVORY);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setTypeface(Typeface.SERIF, Typeface.NORMAL);
        textCol.addView(t);

        TextView d = new TextView(this);
        d.setText(desc);
        d.setTextColor(COL_ASH);
        d.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dLp.topMargin = dp(2);
        d.setLayoutParams(dLp);
        textCol.addView(d);

        Switch sw = new Switch(this);
        sw.setChecked(initial);
        sw.setThumbTintList(new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{COL_IVORY, 0xFF8C847A}));
        sw.setTrackTintList(new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{COL_VERMILION, COL_HAIRLINE}));
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> cb.onChanged(isChecked));
        row.addView(sw);

        row.setOnClickListener(v -> sw.toggle());
        return row;
    }

    private void onOverlayButtonClicked() {
        if (OverlayService.isRunning()) {
            Intent stop = new Intent(this, OverlayService.class).setAction(OverlayService.ACTION_STOP);
            startService(stop);
            mainHandler.postDelayed(() -> updateUi(
                    OverlayService.isHardwareMode(),
                    OverlayService.isLocked(),
                    OverlayService.getDeviceName()), 200);
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            requestOverlayPermission(REQ_OVERLAY);
            return;
        }
        startOverlayService(OverlayService.ACTION_SHOW);
    }

    private void onToggleTouchClicked() {
        if (!Settings.canDrawOverlays(this)) {
            requestOverlayPermission(REQ_OVERLAY_AND_TOGGLE);
            return;
        }
        startOverlayService(OverlayService.ACTION_TOGGLE);
        mainHandler.postDelayed(() -> updateUi(
                OverlayService.isHardwareMode(),
                OverlayService.isLocked(),
                OverlayService.getDeviceName()), 250);
    }

    private void requestOverlayPermission(int reqCode) {
        Intent intent = new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()));
        startActivityForResult(intent, reqCode);
    }

    private void startOverlayService(String action) {
        Intent intent = new Intent(this, OverlayService.class).setAction(action);
        startForegroundService(intent);
        mainHandler.postDelayed(this::updateOverlayButtonLabel, 220);
    }

    private void notifyOverlayRefresh() {
        if (OverlayService.isRunning()) {
            Intent refresh = new Intent(this, OverlayService.class).setAction(OverlayService.ACTION_REFRESH);
            startService(refresh);
        }
    }

    private void refreshStatusAsync() {
        if (OverlayService.isRunning()) {
            updateUi(OverlayService.isHardwareMode(), OverlayService.isLocked(), OverlayService.getDeviceName());
            return;
        }
        executor.execute(() -> {
            DaemonClient.State st = DaemonClient.status();
            mainHandler.post(() -> {
                if (!visible) return;
                updateUi(st.connected, st.connected && st.locked, st.deviceName);
            });
        });
    }

    private void updateUi(boolean hardwareMode, boolean locked, String deviceName) {
        if (locked) {
            sealOuterRing.setBackground(ovalBg(COL_VERMILION_SOFT, 0x66C43C2B, 1));
            sealCircleBtn.setBackground(ovalBg(COL_VERMILION, 0xCCEFEAE1, 1));
            sealIconView.setImageResource(R.drawable.ic_pen_only);
            sealIconView.clearColorFilter();
            sealLabelView.setText("PEN ONLY");
            sealLabelView.setTextColor(COL_IVORY);
            statusHeadlineView.setText("Pen Only Mode");
            statusHeadlineView.setTextColor(COL_IVORY);
            statusSubView.setText("Fingers locked · tap the corner button with Wacom pen to unlock");
            modeDotView.setTextColor(COL_VERMILION);
            if (hardwareMode) {
                modeTextView.setText("Hardware Mode · " + (deviceName != null && !deviceName.isEmpty() ? deviceName : "touchscreen") + " locked");
            } else {
                modeTextView.setText("Standalone Lightbox · fingers & paper blocked");
            }
            modeTextView.setTextColor(COL_ASH);
        } else {
            sealOuterRing.setBackground(ovalBg(Color.TRANSPARENT, 0x447DA88B, 1));
            sealCircleBtn.setBackground(ovalBg(0xFF1A1816, COL_JADE, 1));
            sealIconView.setImageResource(R.drawable.ic_touch_on);
            sealIconView.clearColorFilter();
            sealLabelView.setText("TOUCH");
            sealLabelView.setTextColor(COL_IVORY);
            statusHeadlineView.setText("Finger Touch Active");
            statusHeadlineView.setTextColor(COL_IVORY);
            statusSubView.setText("Tap to lock fingers for lightbox tracing");
            modeDotView.setTextColor(hardwareMode ? COL_JADE : COL_GOLD);
            if (hardwareMode) {
                modeTextView.setText("Hardware Mode · Wacom pen active in all apps");
            } else {
                modeTextView.setText("Standalone Lightbox · no PC required");
            }
            modeTextView.setTextColor(COL_ASH);
        }
        updateOverlayButtonLabel();
    }

    private void updateOverlayButtonLabel() {
        if (OverlayService.isRunning()) {
            overlayBtnView.setText("HIDE FLOATING BUTTON");
            overlayBtnView.setTextColor(COL_ASH);
            overlayBtnView.setBackground(rectBg(COL_SURFACE, COL_HAIRLINE, 1, 12));
        } else {
            overlayBtnView.setText("SHOW FLOATING BUTTON");
            overlayBtnView.setTextColor(COL_BG);
            overlayBtnView.setBackground(rectBg(COL_IVORY, 0, 0, 12));
        }
    }
}
