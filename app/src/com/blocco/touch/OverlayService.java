package com.blocco.touch;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class OverlayService extends Service {
    public static final String ACTION_SHOW = "com.blocco.touch.SHOW";
    public static final String ACTION_TOGGLE = "com.blocco.touch.TOGGLE";
    public static final String ACTION_UNLOCK = "com.blocco.touch.UNLOCK";
    public static final String ACTION_STOP = "com.blocco.touch.STOP";
    public static final String ACTION_REFRESH = "com.blocco.touch.REFRESH";

    public static final String PREFS_NAME = "blocco_touch_prefs";
    public static final String KEY_KEEP_SCREEN_ON = "keep_screen_on";
    public static final String KEY_COMPACT_MODE = "compact_mode";
    public static final String KEY_DISCREET_OPACITY = "discreet_opacity";
    public static final String KEY_POS_X = "pos_x";
    public static final String KEY_POS_Y = "pos_y";

    // Sumi & Vermilion minimal palette
    private static final int COL_SUMI_PILL = 0xCC141210;
    private static final int COL_VERMILION_SEAL = 0xE6B83223;
    private static final int COL_IVORY = 0xFFF2ECE1;
    private static final int COL_GOLD_LINE = 0x88C4A56E;
    private static final int COL_JADE_LINE = 0xAA7DA88B;
    private static final int COL_IVORY_LINE = 0xCCF2ECE1;

    private static final String CHANNEL_ID = "blocco_touch_channel";
    private static final int NOTIF_ID = 1001;

    private static volatile boolean sRunning = false;
    private static volatile boolean sDaemonConnected = false;
    private static volatile boolean sDaemonLocked = false;
    private static volatile boolean sStandaloneLocked = false;
    private static volatile String sDeviceName = "";

    public static boolean isRunning() {
        return sRunning;
    }

    public static boolean isHardwareMode() {
        return sDaemonConnected;
    }

    public static boolean isLocked() {
        return sDaemonLocked || sStandaloneLocked;
    }

    public static String getDeviceName() {
        return sDeviceName;
    }

    private WindowManager windowManager;
    private WindowManager.LayoutParams layoutParams;
    private LinearLayout pillView;
    private ImageView iconView;
    private TextView labelView;

    private View shieldView;
    private WindowManager.LayoutParams shieldParams;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private boolean toggleInFlight = false;
    private boolean isInteracting = false;

    private final Runnable pollTask = new Runnable() {
        @Override
        public void run() {
            if (!sRunning) return;
            executor.execute(() -> {
                DaemonClient.State st = DaemonClient.status();
                mainHandler.post(() -> {
                    if (!sRunning) return;
                    applyDaemonState(st);
                });
            });
            mainHandler.postDelayed(this, 1500);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        sRunning = true;
        sStandaloneLocked = false;
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        createNotificationChannel();
        startForegroundCompat(buildNotification());

        if (Settings.canDrawOverlays(this)) {
            createOverlayView();
            mainHandler.post(pollTask);
        } else {
            Toast.makeText(this, "Enable overlay permission for Touch Lock", Toast.LENGTH_LONG).show();
            stopSelf();
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getAction() != null) {
            String action = intent.getAction();
            if (ACTION_STOP.equals(action)) {
                disableStandaloneShield();
                executor.execute(DaemonClient::unlock);
                stopSelf();
                return START_NOT_STICKY;
            } else if (ACTION_TOGGLE.equals(action)) {
                triggerToggle();
            } else if (ACTION_UNLOCK.equals(action)) {
                triggerUnlock();
            } else if (ACTION_REFRESH.equals(action)) {
                applyVisualStyle();
                updateWindowFlags();
            }
        }
        return START_STICKY;
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (pillView != null && layoutParams != null) {
            clampPosition();
            try {
                windowManager.updateViewLayout(pillView, layoutParams);
            } catch (Exception ignored) {}
        }
    }

    @Override
    public void onDestroy() {
        sRunning = false;
        mainHandler.removeCallbacks(pollTask);
        disableStandaloneShield();
        if (pillView != null) {
            try {
                windowManager.removeView(pillView);
            } catch (Exception ignored) {}
            pillView = null;
        }
        sDaemonLocked = false;
        executor.execute(DaemonClient::unlock);
        executor.shutdown();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
    }

    private float restingAlpha() {
        boolean discreet = prefs().getBoolean(KEY_DISCREET_OPACITY, true);
        if (isLocked()) return discreet ? 0.56f : 0.88f;
        return discreet ? 0.70f : 0.86f;
    }

    private void createOverlayView() {
        pillView = new LinearLayout(this);
        pillView.setOrientation(LinearLayout.HORIZONTAL);
        pillView.setGravity(Gravity.CENTER);
        pillView.setElevation(dp(4));

        iconView = new ImageView(this);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(18), dp(18));
        iconView.setLayoutParams(iconLp);
        pillView.addView(iconView);

        labelView = new TextView(this);
        labelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        labelView.setTypeface(Typeface.SERIF, Typeface.NORMAL);
        labelView.setLetterSpacing(0.14f);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        textLp.leftMargin = dp(7);
        labelView.setLayoutParams(textLp);
        pillView.addView(labelView);

        DisplayMetrics dm = getResources().getDisplayMetrics();
        int defaultX = Math.max(dp(14), dm.widthPixels - dp(128));
        int defaultY = dp(44);

        int savedX = prefs().getInt(KEY_POS_X, defaultX);
        int savedY = prefs().getInt(KEY_POS_Y, defaultY);

        int baseFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;

        layoutParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                baseFlags,
                PixelFormat.TRANSLUCENT);
        layoutParams.gravity = Gravity.TOP | Gravity.START;
        layoutParams.x = savedX;
        layoutParams.y = savedY;
        clampPosition();

        applyVisualStyle();
        setupTouchAndDrag();

        windowManager.addView(pillView, layoutParams);
    }

    private void enableStandaloneShield() {
        if (shieldView != null || pillView == null) {
            sStandaloneLocked = true;
            return;
        }
        boolean keepOn = prefs().getBoolean(KEY_KEEP_SCREEN_ON, true);
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        if (keepOn) {
            flags |= WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        }

        shieldParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                flags,
                PixelFormat.TRANSLUCENT);
        shieldParams.gravity = Gravity.TOP | Gravity.START;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            shieldParams.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }

        shieldView = new View(this);
        // 1/255 alpha: invisible to the eye, guarantees an active touch-absorbing surface on Android 12-16
        shieldView.setBackgroundColor(0x01000000);
        shieldView.setOnTouchListener((v, event) -> true);

        // Add shield below pillView by re-attaching pillView immediately on top
        try {
            windowManager.removeView(pillView);
        } catch (Exception ignored) {}
        try {
            windowManager.addView(shieldView, shieldParams);
        } catch (Exception e) {
            shieldView = null;
        }
        try {
            windowManager.addView(pillView, layoutParams);
        } catch (Exception ignored) {}

        sStandaloneLocked = (shieldView != null);
    }

    private void disableStandaloneShield() {
        sStandaloneLocked = false;
        if (shieldView != null) {
            try {
                windowManager.removeView(shieldView);
            } catch (Exception ignored) {}
            shieldView = null;
            shieldParams = null;
        }
    }

    private void clampPosition() {
        if (layoutParams == null) return;
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int maxX = Math.max(0, dm.widthPixels - dp(44));
        int maxY = Math.max(0, dm.heightPixels - dp(44));
        layoutParams.x = Math.max(0, Math.min(layoutParams.x, maxX));
        layoutParams.y = Math.max(dp(20), Math.min(layoutParams.y, maxY));
    }

    private void setupTouchAndDrag() {
        final int dragThresholdPx = dp(14);
        final long longPressMs = 550;
        final long fingerHintMs = 800;
        final long fingerEmergencyUnlockMs = 3000;

        pillView.setOnTouchListener(new View.OnTouchListener() {
            private int initialX, initialY;
            private float initialTouchX, initialTouchY;
            private boolean isDragging = false;
            private boolean longPressFired = false;
            private boolean ignoringFinger = false;

            private final Runnable longPressRunnable = () -> {
                if (!isDragging) {
                    longPressFired = true;
                    Intent openApp = new Intent(OverlayService.this, MainActivity.class);
                    openApp.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    startActivity(openApp);
                }
            };

            private final Runnable fingerHintRunnable = () -> {
                if (ignoringFinger && sStandaloneLocked) {
                    Toast.makeText(OverlayService.this,
                            "Tap with Wacom pen to unlock (or hold 3s)",
                            Toast.LENGTH_SHORT).show();
                }
            };

            private final Runnable fingerEmergencyUnlockRunnable = () -> {
                if (ignoringFinger && sStandaloneLocked) {
                    ignoringFinger = false;
                    triggerUnlock();
                    Toast.makeText(OverlayService.this,
                            "Touch unlocked (3s emergency hold)",
                            Toast.LENGTH_SHORT).show();
                }
            };

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                int idx = event.getActionIndex();
                int toolType = event.getToolType(idx);
                boolean isStylus = (toolType == MotionEvent.TOOL_TYPE_STYLUS
                        || toolType == MotionEvent.TOOL_TYPE_ERASER);

                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        // In Standalone Lightbox Lock, fingers/palms/paper on the button are ignored!
                        // Only Wacom Pen unlocks on tap (with a 3s continuous hold emergency fallback).
                        if (sStandaloneLocked && !isStylus) {
                            ignoringFinger = true;
                            mainHandler.postDelayed(fingerHintRunnable, fingerHintMs);
                            mainHandler.postDelayed(fingerEmergencyUnlockRunnable, fingerEmergencyUnlockMs);
                            return true;
                        }
                        ignoringFinger = false;
                        isInteracting = true;
                        initialX = layoutParams.x;
                        initialY = layoutParams.y;
                        initialTouchX = event.getRawX();
                        initialTouchY = event.getRawY();
                        isDragging = false;
                        longPressFired = false;
                        mainHandler.postDelayed(longPressRunnable, longPressMs);
                        v.animate().scaleX(0.93f).scaleY(0.93f).alpha(0.98f).setDuration(90).start();
                        return true;

                    case MotionEvent.ACTION_MOVE:
                        if (ignoringFinger) {
                            return true;
                        }
                        float dx = event.getRawX() - initialTouchX;
                        float dy = event.getRawY() - initialTouchY;
                        if (!isDragging && (Math.abs(dx) > dragThresholdPx || Math.abs(dy) > dragThresholdPx)) {
                            isDragging = true;
                            mainHandler.removeCallbacks(longPressRunnable);
                        }
                        if (isDragging) {
                            layoutParams.x = initialX + Math.round(dx);
                            layoutParams.y = initialY + Math.round(dy);
                            clampPosition();
                            try {
                                windowManager.updateViewLayout(pillView, layoutParams);
                            } catch (Exception ignored) {}
                        }
                        return true;

                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (ignoringFinger) {
                            ignoringFinger = false;
                            mainHandler.removeCallbacks(fingerHintRunnable);
                            mainHandler.removeCallbacks(fingerEmergencyUnlockRunnable);
                            return true;
                        }
                        isInteracting = false;
                        mainHandler.removeCallbacks(longPressRunnable);
                        v.animate().scaleX(1.0f).scaleY(1.0f).alpha(restingAlpha()).setDuration(140).start();
                        if (isDragging) {
                            prefs().edit()
                                    .putInt(KEY_POS_X, layoutParams.x)
                                    .putInt(KEY_POS_Y, layoutParams.y)
                                    .apply();
                        } else if (!longPressFired && event.getActionMasked() == MotionEvent.ACTION_UP) {
                            triggerToggle();
                        }
                        return true;
                }
                return false;
            }
        });
    }

    private void triggerToggle() {
        if (toggleInFlight) return;

        // If standalone shield is currently active, unlock immediately without waiting on network
        if (sStandaloneLocked) {
            disableStandaloneShield();
            applyVisualStyle();
            updateWindowFlags();
            updateNotification();
            return;
        }

        // Try hardware daemon first; if offline, seamlessly engage Standalone Lightbox Shield!
        toggleInFlight = true;
        executor.execute(() -> {
            DaemonClient.State st = DaemonClient.toggle();
            mainHandler.post(() -> {
                toggleInFlight = false;
                if (!sRunning) return;
                if (st.connected) {
                    sDaemonConnected = true;
                    sDaemonLocked = st.locked;
                    if (st.deviceName != null && !st.deviceName.isEmpty()) {
                        sDeviceName = st.deviceName;
                    }
                    if (st.error != null) {
                        Toast.makeText(OverlayService.this, st.error, Toast.LENGTH_SHORT).show();
                    }
                } else {
                    sDaemonConnected = false;
                    sDaemonLocked = false;
                    enableStandaloneShield();
                }
                applyVisualStyle();
                updateWindowFlags();
                updateNotification();
            });
        });
    }

    private void triggerUnlock() {
        disableStandaloneShield();
        executor.execute(() -> {
            DaemonClient.State st = DaemonClient.unlock();
            mainHandler.post(() -> {
                if (!sRunning) return;
                sDaemonConnected = st.connected;
                sDaemonLocked = st.connected && st.locked;
                applyVisualStyle();
                updateWindowFlags();
                updateNotification();
            });
        });
    }

    private void applyDaemonState(DaemonClient.State st) {
        boolean prevConnected = sDaemonConnected;
        boolean prevLocked = isLocked();

        sDaemonConnected = st.connected;
        if (st.connected) {
            sDaemonLocked = st.locked;
            if (st.deviceName != null && !st.deviceName.isEmpty()) {
                sDeviceName = st.deviceName;
            }
            if (st.locked && sStandaloneLocked) {
                disableStandaloneShield();
            }
        } else {
            sDaemonLocked = false;
        }

        if (prevConnected != sDaemonConnected || prevLocked != isLocked()) {
            applyVisualStyle();
            updateWindowFlags();
            updateNotification();
        }
    }

    private void applyVisualStyle() {
        if (pillView == null) return;
        boolean compact = prefs().getBoolean(KEY_COMPACT_MODE, false);
        boolean lockedNow = isLocked();

        GradientDrawable bg = new GradientDrawable();
        if (compact) {
            bg.setShape(GradientDrawable.OVAL);
        } else {
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setCornerRadius(dp(22));
        }

        if (lockedNow) {
            bg.setColor(COL_VERMILION_SEAL);
            bg.setStroke(dp(1), COL_IVORY_LINE);
            iconView.setImageResource(R.drawable.ic_pen_only);
            iconView.clearColorFilter();
            labelView.setText("PEN ONLY");
            labelView.setTextColor(COL_IVORY);
        } else {
            bg.setColor(COL_SUMI_PILL);
            bg.setStroke(dp(1), compact ? COL_JADE_LINE : COL_GOLD_LINE);
            iconView.setImageResource(R.drawable.ic_touch_on);
            iconView.clearColorFilter();
            labelView.setText("TOUCH");
            labelView.setTextColor(COL_IVORY);
        }

        pillView.setBackground(bg);

        if (compact) {
            labelView.setVisibility(View.GONE);
            int size = dp(42);
            pillView.setMinimumWidth(size);
            pillView.setMinimumHeight(size);
            pillView.setPadding(dp(11), dp(11), dp(11), dp(11));
        } else {
            labelView.setVisibility(View.VISIBLE);
            pillView.setMinimumWidth(0);
            pillView.setMinimumHeight(dp(36));
            pillView.setPadding(dp(12), dp(8), dp(14), dp(8));
        }

        if (!isInteracting) {
            pillView.setAlpha(restingAlpha());
        }
    }

    private void updateWindowFlags() {
        boolean keepOn = prefs().getBoolean(KEY_KEEP_SCREEN_ON, true);
        boolean lockedNow = isLocked();

        if (pillView != null && layoutParams != null) {
            int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
            if (lockedNow && keepOn) {
                flags |= WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
            }
            if (layoutParams.flags != flags) {
                layoutParams.flags = flags;
                try {
                    windowManager.updateViewLayout(pillView, layoutParams);
                } catch (Exception ignored) {}
            }
        }

        if (shieldView != null && shieldParams != null) {
            int sFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
            if (keepOn) {
                sFlags |= WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
            }
            if (shieldParams.flags != sFlags) {
                shieldParams.flags = sFlags;
                try {
                    windowManager.updateViewLayout(shieldView, shieldParams);
                } catch (Exception ignored) {}
            }
        }
    }

    private void createNotificationChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID,
                "Touch Lock Floating Button",
                NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("Quick toggle for finger touch lock (Wacom pen stays active)");
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    private Notification buildNotification() {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(
                this, 0, openIntent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Intent toggleIntent = new Intent(this, OverlayService.class).setAction(ACTION_TOGGLE);
        PendingIntent togglePi = PendingIntent.getService(
                this, 1, toggleIntent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Intent stopIntent = new Intent(this, OverlayService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(
                this, 2, stopIntent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        boolean lockedNow = isLocked();
        String title;
        String text;
        if (lockedNow && sDaemonLocked) {
            title = "Pen Only · Hardware Lock";
            text = "Tap the floating button with Wacom pen, or press Vol+ & Vol−";
        } else if (lockedNow) {
            title = "Pen Only · Standalone Lightbox";
            text = "Fingers blocked · tap the floating button with Wacom pen to unlock";
        } else if (sDaemonConnected) {
            title = "Touch Lock ready · Hardware Mode";
            text = "Tap the corner button to block fingers (pen works in all apps)";
        } else {
            title = "Touch Lock ready · Standalone Lightbox";
            text = "No PC needed · tap the corner button to lock screen for tracing";
        }

        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(lockedNow ? R.drawable.ic_pen_only : R.drawable.ic_touch_on)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setContentIntent(openPi)
                .addAction(new Notification.Action.Builder(
                        null, lockedNow ? "Unlock" : "Pen Only", togglePi).build())
                .addAction(new Notification.Action.Builder(
                        null, "Hide", stopPi).build())
                .build();
    }

    private void updateNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        nm.notify(NOTIF_ID, buildNotification());
    }

    private void startForegroundCompat(Notification notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, notification);
        }
    }
}
