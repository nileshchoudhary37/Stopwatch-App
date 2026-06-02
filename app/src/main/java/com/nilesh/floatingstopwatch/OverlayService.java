package com.nilesh.floatingstopwatch;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import java.util.Locale;

public class OverlayService extends Service {

    private static final String CHANNEL_ID = "OverlayServiceChannel";
    private static final int NOTIFICATION_ID = 1;
    private static final String PREFS_NAME = "StopwatchPrefs";

    private WindowManager windowManager;
    private TextView floatingView;
    private WindowManager.LayoutParams params;

    private Handler handler;
    private boolean running = true;
    private long startTime;
    private long pausedElapsed = 0;

    private GestureDetector gestureDetector;
    private int initialX, initialY;
    private float initialTouchX, initialTouchY;

    private TextView deleteView;
    private WindowManager.LayoutParams deleteParams;
    private boolean deleteVisible = false;
    private PowerManager.WakeLock wakeLock;
    private boolean isIntentionalStop = false;

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private final Runnable timerRunnable = new Runnable() {
        @Override
        public void run() {
            if (running && floatingView != null) {
                long elapsed = SystemClock.elapsedRealtime() - startTime;
                long totalSeconds = elapsed / 1000;
                long hours = totalSeconds / 3600;
                long minutes = (totalSeconds % 3600) / 60;
                long seconds = totalSeconds % 60;

                String text = String.format(Locale.getDefault(), "%02d:%02d:%02d", hours, minutes, seconds);
                floatingView.setText(text);
                
                // Save state every 5 seconds for crash recovery
                if (seconds % 5 == 0) saveState();
            }
            if (handler != null) {
                handler.postDelayed(this, 200);
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        loadState();
        
        PowerManager powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        if (powerManager != null) {
            wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FloatingStopwatch:TimerLock");
            if (!wakeLock.isHeld()) wakeLock.acquire();
        }

        createNotificationChannel();
        handler = new Handler(Looper.getMainLooper());
    }

    private void saveState() {
        SharedPreferences.Editor editor = getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit();
        editor.putLong("startTime", startTime);
        editor.putLong("pausedElapsed", pausedElapsed);
        editor.putBoolean("running", running);
        if (params != null) {
            editor.putInt("x", params.x);
            editor.putInt("y", params.y);
        }
        editor.apply();
    }

    private void loadState() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        running = prefs.getBoolean("running", true);
        pausedElapsed = prefs.getLong("pausedElapsed", 0);
        
        long savedStart = prefs.getLong("startTime", SystemClock.elapsedRealtime());
        if (running) {
            startTime = savedStart;
        } else {
            startTime = SystemClock.elapsedRealtime() - pausedElapsed;
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel serviceChannel = new NotificationChannel(
                    CHANNEL_ID, "Stopwatch Active", NotificationManager.IMPORTANCE_LOW);
            serviceChannel.setSound(null, null);
            serviceChannel.setShowBadge(false);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(serviceChannel);
        }
    }

    private Notification getNotification() {
        Intent notificationIntent = new Intent(this, MainActivity.class);
        notificationIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, notificationIntent, 
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("Floating Stopwatch")
                .setContentText("Running in background. Swipe me away, I'll stay.")
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentIntent(pendingIntent)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .build();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, getNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, getNotification());
        }

        if (floatingView == null) {
            createFloatingView();
            handler.post(timerRunnable);
        }
        
        return START_STICKY;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        if (!isIntentionalStop) {
            saveState();
            // Force a restart of the service if it's killed by swiping from recents
            Intent restartServiceIntent = new Intent(getApplicationContext(), Restarter.class);
            restartServiceIntent.setPackage(getPackageName());
            PendingIntent restartServicePendingIntent = PendingIntent.getBroadcast(
                    getApplicationContext(), 1, restartServiceIntent, 
                    PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_IMMUTABLE);
            
            AlarmManager alarmService = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
            if (alarmService != null) {
                alarmService.set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + 500, restartServicePendingIntent);
            }
        }
        super.onTaskRemoved(rootIntent);
    }

    private void createFloatingView() {
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);

        floatingView = new TextView(this);
        floatingView.setText("00:00:00");
        floatingView.setTextColor(Color.RED);
        floatingView.setTextSize(32);
        floatingView.setPadding(15, 15, 15, 15);
        floatingView.setBackgroundColor(Color.parseColor("#80000000")); // Semi-transparent black

        params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
        );

        params.gravity = Gravity.TOP | Gravity.START;
        params.x = prefs.getInt("x", 200);
        params.y = prefs.getInt("y", 300);

        try {
            windowManager.addView(floatingView, params);
            setupGestures();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void setupGestures() {
        gestureDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (running) {
                    pausedElapsed = SystemClock.elapsedRealtime() - startTime;
                    running = false;
                } else {
                    startTime = SystemClock.elapsedRealtime() - pausedElapsed;
                    running = true;
                }
                saveState();
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                pausedElapsed = 0;
                startTime = SystemClock.elapsedRealtime();
                running = true;
                saveState();
                return true;
            }

            @Override
            public void onLongPress(MotionEvent e) {
                showDeleteZone();
            }
        });

        floatingView.setOnTouchListener((v, event) -> {
            gestureDetector.onTouchEvent(event);
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    initialX = params.x; initialY = params.y;
                    initialTouchX = event.getRawX(); initialTouchY = event.getRawY();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    params.x = initialX + (int) (event.getRawX() - initialTouchX);
                    params.y = initialY + (int) (event.getRawY() - initialTouchY);
                    try { windowManager.updateViewLayout(floatingView, params); } catch (Exception ignored) {}
                    if (deleteVisible) {
                        if (isOverDeleteZone()) deleteView.setText("🔥");
                        else deleteView.setText("X");
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    saveState();
                    if (deleteVisible) {
                        if (isOverDeleteZone()) {
                            isIntentionalStop = true;
                            getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().clear().apply();
                            stopSelf();
                        } else {
                            hideDeleteZone();
                        }
                    }
                    return true;
            }
            return false;
        });
    }

    private void showDeleteZone() {
        if (deleteVisible) return;
        deleteVisible = true;
        deleteView = new TextView(this);
        deleteView.setText("X");
        deleteView.setTextSize(60);
        deleteView.setTextColor(Color.WHITE);
        deleteView.setBackgroundColor(Color.RED);
        deleteView.setGravity(Gravity.CENTER);

        deleteParams = new WindowManager.LayoutParams(
                200, 200,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, 
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
        );
        deleteParams.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        deleteParams.y = 100;
        try {
            windowManager.addView(deleteView, deleteParams);
        } catch (Exception e) {
            deleteVisible = false;
        }
    }

    private void hideDeleteZone() {
        if (!deleteVisible) return;
        try { if (deleteView != null) windowManager.removeView(deleteView); } catch (Exception ignored) {}
        deleteView = null; deleteVisible = false;
    }

    private boolean isOverDeleteZone() {
        if (floatingView == null || deleteView == null) return false;
        int[] loc = new int[2];
        deleteView.getLocationOnScreen(loc);
        int deleteCenterX = loc[0] + (deleteView.getWidth() / 2);
        int deleteCenterY = loc[1] + (deleteView.getHeight() / 2);
        
        int watchCenterX = params.x + (floatingView.getWidth() / 2);
        int watchCenterY = params.y + (floatingView.getHeight() / 2);
        
        return Math.abs(watchCenterX - deleteCenterX) < 200 && Math.abs(watchCenterY - deleteCenterY) < 200;
    }

    @Override
    public void onDestroy() {
        if (!isIntentionalStop) {
            saveState();
        }
        
        if (handler != null) {
            handler.removeCallbacks(timerRunnable);
            handler = null;
        }
        
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        
        hideDeleteZone();
        
        if (floatingView != null) {
            try { windowManager.removeView(floatingView); } catch (Exception ignored) {}
            floatingView = null;
        }
        
        super.onDestroy();
    }
}
