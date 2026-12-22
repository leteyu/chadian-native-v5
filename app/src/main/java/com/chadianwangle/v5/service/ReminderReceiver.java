package com.chadianwangle.v5.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import com.chadianwangle.v5.MainActivity;
import com.chadianwangle.v5.R;

public class ReminderReceiver extends BroadcastReceiver {
    public static final String CHANNEL_ID = "chadian_v5_reminders";
    public static final String ACTION_DAILY = "com.chadianwangle.v5.ACTION_DAILY_REMINDER";
    public static final String ACTION_DEADLINE = "com.chadianwangle.v5.ACTION_DEADLINE_REMINDER";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            ReminderScheduler.rescheduleFromPrefs(context);
            return;
        }
        if (ACTION_DAILY.equals(action)) {
            int todo = intent.getIntExtra("todo", 0);
            int overdue = intent.getIntExtra("overdue", 0);
            String title = overdue > 0 ? ("差点忘了 · " + overdue + " 项已逾期") : "差点忘了 · 今日学习提醒";
            String body = todo > 0
                    ? ("当前还有 " + todo + " 项待办任务" + (overdue > 0 ? ("，其中 " + overdue + " 项已逾期") : "") + "，点击查看。")
                    : "今天的所有学习任务已全部完成，保持好节奏！";
            postNotification(context, title, body, 1001);
            ReminderScheduler.rescheduleFromPrefs(context);
        } else if (ACTION_DEADLINE.equals(action)) {
            String title = intent.getStringExtra("title");
            String body = intent.getStringExtra("body");
            int id = intent.getIntExtra("notifId", 2001);
            postNotification(context,
                    (title != null && !title.isEmpty()) ? title : "任务即将截止",
                    (body != null && !body.isEmpty()) ? body : "请及时处理即将到期的学习任务。",
                    id);
        }
    }

    public static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "任务与截止提醒", NotificationManager.IMPORTANCE_DEFAULT);
            ch.setDescription("差点忘了每日学习汇总与任务截止提醒");
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    public static void postNotification(Context context, String title, String body, int id) {
        try {
            ensureChannel(context);
            Intent open = new Intent(context, MainActivity.class);
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getActivity(context, id, open, flags);
            Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? new Notification.Builder(context, CHANNEL_ID)
                    : new Notification.Builder(context);
            Notification n = b.setSmallIcon(R.drawable.ic_bell)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setStyle(new Notification.BigTextStyle().bigText(body))
                    .setAutoCancel(true)
                    .setContentIntent(pi)
                    .build();
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (nm != null) nm.notify(id, n);
        } catch (Exception ignored) {}
    }
}
