package com.canonmonitor.livetest;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/** Does no work itself. While it runs, Android keeps the app and its camera connection alive in the background. */
public final class StayConnected extends Service {
    @Override public int onStartCommand(Intent intent, int flags, int id) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(
                new NotificationChannel("camera", "Camera connection", NotificationManager.IMPORTANCE_LOW));
        Notification notification = new Notification.Builder(this, "camera")
                .setSmallIcon(android.R.drawable.presence_video_online)
                .setContentTitle("Connected to the camera")
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            } else {
                startForeground(1, notification);
            }
        } catch (RuntimeException refused) {
            // Android refuses this if the app was left in the same instant. The test still works on screen.
            MainActivity.backgroundProblem = refused.getClass().getSimpleName();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
