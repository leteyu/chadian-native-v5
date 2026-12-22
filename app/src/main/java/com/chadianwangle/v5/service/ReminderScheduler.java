package com.chadianwangle.v5.service;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import com.chadianwangle.v5.core.AppStore;
import com.chadianwangle.v5.core.DateUtils;
import com.chadianwangle.v5.core.TaskLogic;
import com.chadianwangle.v5.model.AppModels;
import com.chadianwangle.v5.model.AppModels.AppState;
import com.chadianwangle.v5.model.AppModels.TaskItem;
import com.chadianwangle.v5.model.AppModels.TaskStats;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public final class ReminderScheduler {
    private static final int DAILY_REQ_CODE = 5100;
    private static final int DEADLINE_BASE_CODE = 5200;
    private static final int MAX_DEADLINE_ALARMS = 12;

    private ReminderScheduler() {}

    public static void rescheduleFromPrefs(Context context) {
        try {
            SharedPreferences prefs = context.getSharedPreferences(AppStore.PREFS_NAME, Context.MODE_PRIVATE);
            String raw = prefs.getString(AppStore.KEY_STATE, "");
            if (raw == null || raw.isEmpty()) return;
            AppState state = AppState.fromJson(new JSONObject(raw));
            reschedule(context, state);
        } catch (Exception ignored) {}
    }

    public static void reschedule(Context context, AppState state) {
        if (context == null || state == null) return;
        if (!AppModels.PRIVACY_VERSION.equals(state.settings.privacyAcceptedVersion)) return;
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        // Cancel existing alarms
        cancelPending(context, am, DAILY_REQ_CODE, ReminderReceiver.ACTION_DAILY);
        for (int i = 0; i < MAX_DEADLINE_ALARMS; i++) {
            cancelPending(context, am, DEADLINE_BASE_CODE + i, ReminderReceiver.ACTION_DEADLINE);
        }

        long now = System.currentTimeMillis();
        TaskStats stats = TaskLogic.computeStats(state.tasks, now);

        // 1. Daily summary reminder
        if (state.settings.dailyReminderEnabled) {
            String[] parts = (state.settings.dailyReminderTime != null ? state.settings.dailyReminderTime : "20:00").split(":");
            int h = 20, m = 0;
            try { h = Integer.parseInt(parts[0]); m = Integer.parseInt(parts[1]); } catch (Exception ignored) {}
            Calendar next = Calendar.getInstance();
            next.set(Calendar.HOUR_OF_DAY, Math.max(0, Math.min(23, h)));
            next.set(Calendar.MINUTE, Math.max(0, Math.min(59, m)));
            next.set(Calendar.SECOND, 0);
            next.set(Calendar.MILLISECOND, 0);
            if (next.getTimeInMillis() <= now + 30_000L) next.add(Calendar.DAY_OF_YEAR, 1);

            Intent intent = new Intent(context, ReminderReceiver.class);
            intent.setAction(ReminderReceiver.ACTION_DAILY);
            intent.putExtra("todo", stats.todo);
            intent.putExtra("overdue", stats.overdue);
            scheduleAlarm(am, next.getTimeInMillis(),
                    PendingIntent.getBroadcast(context, DAILY_REQ_CODE, intent,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        }

        // 2. Upcoming deadline alarms
        if (state.settings.deadlineReminderEnabled) {
            long leadMs = Math.max(5, state.settings.reminderLeadMinutes) * 60_000L;
            List<TaskItem> upcoming = new ArrayList<>();
            for (TaskItem t : state.tasks) {
                if (TaskLogic.isTaskDone(t)) continue;
                long due = DateUtils.parseDueMs(t.dueAt);
                if (due > now && due - leadMs > now + 15_000L) upcoming.add(t);
            }
            Collections.sort(upcoming, new Comparator<TaskItem>() {
                @Override
                public int compare(TaskItem a, TaskItem b) {
                    return Long.compare(DateUtils.parseDueMs(a.dueAt), DateUtils.parseDueMs(b.dueAt));
                }
            });
            int limit = Math.min(MAX_DEADLINE_ALARMS, upcoming.size());
            for (int i = 0; i < limit; i++) {
                TaskItem t = upcoming.get(i);
                long due = DateUtils.parseDueMs(t.dueAt);
                long fireAt = due - leadMs;
                Intent intent = new Intent(context, ReminderReceiver.class);
                intent.setAction(ReminderReceiver.ACTION_DEADLINE);
                intent.putExtra("title", "[" + TaskLogic.kindLabel(t) + "] " + t.title);
                intent.putExtra("body", "截止时间：" + DateUtils.formatDateTime(due)
                        + (t.course != null && !t.course.isEmpty() ? (" · " + t.course) : ""));
                intent.putExtra("notifId", DEADLINE_BASE_CODE + i);
                scheduleAlarm(am, fireAt,
                        PendingIntent.getBroadcast(context, DEADLINE_BASE_CODE + i, intent,
                                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
            }
        }
    }

    private static void cancelPending(Context context, AlarmManager am, int reqCode, String action) {
        Intent i = new Intent(context, ReminderReceiver.class);
        i.setAction(action);
        PendingIntent pi = PendingIntent.getBroadcast(context, reqCode, i,
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
        if (pi != null) am.cancel(pi);
    }

    private static void scheduleAlarm(AlarmManager am, long triggerMs, PendingIntent pi) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi);
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi);
            }
        } catch (Exception e) {
            am.set(AlarmManager.RTC_WAKEUP, triggerMs, pi);
        }
    }
}
