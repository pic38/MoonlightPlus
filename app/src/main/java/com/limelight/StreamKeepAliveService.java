package com.limelight;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * MoonlightPlus: keeps the process alive while the stream is in the background, and shows the
 * notification used to come back to the stream or to disconnect. The connection itself stays
 * in {@link Game}. Only used from the main thread.
 */
public class StreamKeepAliveService extends Service {
    private static final String ACTION_DISCONNECT = "com.limelight.DISCONNECT_STREAM";
    private static final String EXTRA_PC_NAME = "PcName";
    private static final String EXTRA_END_TIME = "EndTime";
    private static final String EXTRA_AUDIO = "Audio";
    private static final String CHANNEL_ID = "background_stream";
    private static final int NOTIFICATION_ID = 1;

    private static Runnable disconnectCallback;   // null: no stream in the background
    private static StreamKeepAliveService instance; // set once in the foreground state

    /** Throws a RuntimeException if Android refuses to start the service. */
    public static void start(Context context, String pcName, long endTimeMillis, boolean audio, Runnable onDisconnect) {
        Intent intent = new Intent(context, StreamKeepAliveService.class);
        intent.putExtra(EXTRA_PC_NAME, pcName);
        intent.putExtra(EXTRA_END_TIME, endTimeMillis);
        intent.putExtra(EXTRA_AUDIO, audio);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent);
        }
        else {
            context.startService(intent);
        }
        disconnectCallback = onDisconnect;
    }

    public static void stop() {
        disconnectCallback = null;
        // Stopping a service before its startForeground() call crashes the app: if it isn't there
        // yet, onStartCommand() will see that there is no callback any more and stop by itself.
        if (instance != null) {
            instance.stopSelf();
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_DISCONNECT.equals(intent.getAction())) {
            if (disconnectCallback != null) {
                disconnectCallback.run(); // calls stop()
            }
            else {
                stopSelf();
            }
            return START_NOT_STICKY;
        }

        try {
            enterForeground(intent);
            instance = this;
        } catch (RuntimeException e) {
            LimeLog.warning("Can't keep the stream in the background: " + e);
            if (disconnectCallback != null) {
                disconnectCallback.run();
            }
        }
        if (disconnectCallback == null) {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void enterForeground(Intent intent) {
        String pcName = intent != null ? intent.getStringExtra(EXTRA_PC_NAME) : null;
        long endTime = intent != null ? intent.getLongExtra(EXTRA_END_TIME, 0) : 0;
        boolean audio = intent != null && intent.getBooleanExtra(EXTRA_AUDIO, false);

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                    getString(R.string.background_channel_name), NotificationManager.IMPORTANCE_LOW);
            channel.setShowBadge(false);
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
            builder = new Notification.Builder(this, CHANNEL_ID);
        }
        else {
            builder = new Notification.Builder(this);
        }

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        // Game is singleTask: this brings the existing instance back
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, Game.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags);
        PendingIntent disconnect = PendingIntent.getService(this, 1,
                new Intent(this, StreamKeepAliveService.class).setAction(ACTION_DISCONNECT), flags);

        builder.setSmallIcon(R.drawable.ic_computer)
                .setContentTitle(pcName != null ? getString(R.string.background_title_pc, pcName) :
                        getString(R.string.background_title))
                .setContentText(getString(R.string.background_text))
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(0, getString(R.string.background_disconnect), disconnect).build());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            // Time left before the automatic disconnection
            builder.setWhen(endTime).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;
            if (audio) {
                type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK;
            }
            startForeground(NOTIFICATION_ID, builder.build(), type);
        }
        else {
            startForeground(NOTIFICATION_ID, builder.build());
        }
    }

    @Override
    public void onDestroy() {
        if (instance == this) {
            instance = null;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
