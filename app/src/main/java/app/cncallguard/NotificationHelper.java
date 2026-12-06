package app.cncallguard;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

final class NotificationHelper {
    private static final String RESULT_CHANNEL_ID = "call_results_v2";
    private static final int INCOMING_NOTIFICATION_ID = 2001;
    private static final int INCOMING_RESULT_NOTIFICATION_ID = 2002;

    private NotificationHelper() {
    }

    static void ensureChannel(Context context) {
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        ensureResultChannel(manager);
    }

    private static void ensureResultChannel(NotificationManager manager) {
        if (manager.getNotificationChannel(RESULT_CHANNEL_ID) != null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                RESULT_CHANNEL_ID,
                "来电识别结果",
                NotificationManager.IMPORTANCE_HIGH
        );
        channel.setDescription("显示 CN Call Guard 的离线来电识别结果和测试通知");
        manager.createNotificationChannel(channel);
    }

    static void showCallResult(Context context, DecisionResult result) {
        showCallResult(context, result, (int) (System.currentTimeMillis() % Integer.MAX_VALUE));
    }

    static void showIncomingResult(Context context, DecisionResult result) {
        showCallResult(context, result, INCOMING_RESULT_NOTIFICATION_ID);
    }

    private static void showCallResult(Context context, DecisionResult result, int notificationId) {
        if (Build.VERSION.SDK_INT >= 33
                && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            DiagnosticsLog.warn("Notification skipped because POST_NOTIFICATIONS is not granted");
            return;
        }

        ensureChannel(context);

        Intent intent = new Intent(context, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                context,
                1001,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Notification.Builder builder = new Notification.Builder(context, RESULT_CHANNEL_ID);

        Notification notification = builder
                .setSmallIcon(R.drawable.ic_stat_phone)
                .setContentTitle(result.label)
                .setContentText(result.maskedNumber() + " - " + result.reason)
                .setContentIntent(pendingIntent)
                .setCategory(Notification.CATEGORY_STATUS)
                .setPriority(Notification.PRIORITY_HIGH)
                .setShowWhen(true)
                .setWhen(System.currentTimeMillis())
                .setAutoCancel(true)
                .build();

        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            DiagnosticsLog.warn("Notification skipped because NotificationManager is unavailable");
            return;
        }
        try {
            manager.notify(notificationId, notification);
            DiagnosticsLog.info("Notification posted: " + result.maskedNumber());
        } catch (SecurityException ignored) {
            DiagnosticsLog.warn("Notification skipped because permission was revoked while running");
        }
    }

    static void cancelIncomingCall(Context context) {
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.cancel(INCOMING_NOTIFICATION_ID);
            manager.cancel(INCOMING_RESULT_NOTIFICATION_ID);
        }
    }
}
