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
    private static final int COL_OFFLINE_PILL = 0xCC1E1C1A;
    private static final int COL_IVORY = 0xFFF2ECE1;
    private static final int COL_GOLD_LINE = 0x88C4A56E;
    private static final int COL_JADE_LINE = 0xAA7DA88B;
    private static final int COL_IVORY_LINE = 0xCCF2ECE1;
    private static final int COL_STONE_LINE = 0x77787168;

    private static final String CHANNEL_ID = "blocco_touch_channel";
    private static final int NOTIF_ID = 1001;

    private static volatile boolean sRunning = false;

    public static boolean isRunning() {
        return sRunning;
    }

    private WindowManager windowManager;
    private WindowManager.LayoutParams layoutParams;
    private LinearLayout pillView;
    private ImageView iconView;
    private TextView labelView;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private boolean connected = false;
    private boolean locked = false;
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
                    applyState(st);
                });
            });
            mainHandler.postDelayed(this, 1200);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        sRunning = true;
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
        if (pillView != null) {
            try {
                windowManager.removeView(pillView);
            } catch (Exception ignored) {}
            pillView = null;
        }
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
        if (!connected) return 0.72f;
        if (locked) return discreet ? 0.56f : 0.88f;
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

        pillView.setOnTouchListener(new View.OnTouchListener() {
            private int initialX, initialY;
            private float initialTouchX, initialTouchY;
            private boolean isDragging = false;
            private boolean longPressFired = false;

            private final Runnable longPressRunnable = () -> {
                if (!isDragging) {
                    longPressFired = true;
                    Intent openApp = new Intent(OverlayService.this, MainActivity.class);
                    openApp.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    startActivity(openApp);
                }
            };

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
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
                        isInteracting = false;
                        mainHandler.removeCallbacks(longPressRunnable);
                        v.animate().scaleX(1.0f).scaleY(1.0f).alpha(restingAlpha()).setDuration(140).start();
                        if (isDragging) {
                            prefs().edit()
                                    .putInt(KEY_POS_X, layoutParams.x)
                                    .putInt(KEY_POS_Y, layoutParams.y)
                                    .apply();
                        } else if (!longPressFired && event.getActionMasked() == MotionEvent.ACTION_UP) {
                            if (!connected) {
                                Intent openApp = new Intent(OverlayService.this, MainActivity.class);
                                openApp.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                                startActivity(openApp);
                            } else {
                                triggerToggle();
                            }
                        }
                        return true;
                }
                return false;
            }
        });
    }

    private void triggerToggle() {
        if (toggleInFlight) return;
        toggleInFlight = true;
        executor.execute(() -> {
            DaemonClient.State st = DaemonClient.toggle();
            mainHandler.post(() -> {
                toggleInFlight = false;
                if (!sRunning) return;
                applyState(st);
                if (!st.connected) {
                    Toast.makeText(OverlayService.this,
                            "Service offline: run start_service.bat from PC",
                            Toast.LENGTH_SHORT).show();
                } else if (st.error != null) {
                    Toast.makeText(OverlayService.this, st.error, Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void triggerUnlock() {
        executor.execute(() -> {
            DaemonClient.State st = DaemonClient.unlock();
            mainHandler.post(() -> {
                if (!sRunning) return;
                applyState(st);
            });
        });
    }

    private void applyState(DaemonClient.State st) {
        boolean changed = (this.connected != st.connected) || (this.locked != st.locked);
        this.connected = st.connected;
        this.locked = st.locked;
        if (changed) {
            applyVisualStyle();
            updateWindowFlags();
            updateNotification();
        }
    }

    private void applyVisualStyle() {
        if (pillView == null) return;
        boolean compact = prefs().getBoolean(KEY_COMPACT_MODE, false);

        GradientDrawable bg = new GradientDrawable();
        if (compact) {
            bg.setShape(GradientDrawable.OVAL);
        } else {
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setCornerRadius(dp(22));
        }

        if (!connected) {
            bg.setColor(COL_OFFLINE_PILL);
            bg.setStroke(dp(1), COL_STONE_LINE);
            iconView.setImageResource(R.drawable.ic_touch_on);
            iconView.setColorFilter(0xFF8C847A);
            labelView.setText("OFFLINE");
            labelView.setTextColor(0xFFA8A095);
        } else if (locked) {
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
        if (pillView == null || layoutParams == null) return;
        boolean keepOn = prefs().getBoolean(KEY_KEEP_SCREEN_ON, true);
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
        if (locked && keepOn) {
            flags |= WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        }
        if (layoutParams.flags != flags) {
            layoutParams.flags = flags;
            try {
                windowManager.updateViewLayout(pillView, layoutParams);
            } catch (Exception ignored) {}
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

        String title;
        String text;
        if (!connected) {
            title = "Touch Lock — Service offline";
            text = "Run start_service.bat from your PC after a tablet reboot";
        } else if (locked) {
            title = "Pen Only — Finger touch locked";
            text = "Tap the floating button with your pen, or press Vol+ & Vol− together";
        } else {
            title = "Touch Lock ready";
            text = "Finger touch active · Tap the corner button to lock";
        }

        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(locked ? R.drawable.ic_pen_only : R.drawable.ic_touch_on)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setContentIntent(openPi)
                .addAction(new Notification.Action.Builder(
                        null, locked ? "Unlock" : "Pen Only", togglePi).build())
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
