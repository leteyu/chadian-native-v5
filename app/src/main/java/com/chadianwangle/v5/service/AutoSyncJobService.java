package com.chadianwangle.v5.service;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

import com.chadianwangle.v5.core.AppStore;
import com.chadianwangle.v5.core.DateUtils;
import com.chadianwangle.v5.core.TaskLogic;
import com.chadianwangle.v5.model.AppModels.AppState;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class AutoSyncJobService extends JobService {
    private static final int JOB_ID = 5055;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    public static void configure(Context context, boolean enabled, int intervalMinutes) {
        JobScheduler js = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        if (!enabled) {
            js.cancel(JOB_ID);
            return;
        }
        long periodMs = Math.max(30L, Math.min(1440L, intervalMinutes)) * 60_000L;
        JobInfo info = new JobInfo.Builder(JOB_ID, new ComponentName(context, AutoSyncJobService.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(periodMs)
                .setPersisted(true)
                .build();
        try { js.schedule(info); } catch (Exception ignored) {}
    }

    @Override
    public boolean onStartJob(final JobParameters params) {
        executor.execute(() -> {
            try {
                AppStore store = new AppStore(getApplicationContext());
                if (!store.isPrivacyAccepted() || !ChaoxingHttpClient.hasAuthCookies()) {
                    jobFinished(params, false);
                    return;
                }
                ChaoxingSyncService cx = new ChaoxingSyncService();
                AppState st = store.getState();
                ChaoxingSyncService.SyncResult res = cx.syncTasks(st.chaoxingRest, false, null);
                store.setLastBgSyncAt(DateUtils.nowIso());
                if (!res.authExpired && (!res.tasks.isEmpty() || !res.notices.isEmpty())) {
                    TaskLogic.MergeResult m = TaskLogic.mergeChaoxingTasks(
                            st.tasks, res.tasks, st.settings.ignoredTaskIds, res.complete, res.scannedCourseKeys);
                    st.tasks = m.tasks;
                    if (!res.notices.isEmpty()) st.notices = res.notices;
                    st.chaoxingRest = res.rest;
                    st.settings.lastSyncAt = DateUtils.nowIso();
                    st.settings.lastSyncSummary = res.blocked
                            ? ("后台巡检：" + m.tasks.size() + " 项（需安全验证）")
                            : ("后台巡检完成 · 新增 " + m.newlyAddedCount + " 项");
                    store.commit();
                    ReminderScheduler.reschedule(getApplicationContext(), st);
                    if (m.newlyAddedCount > 0 && st.settings.notifyNewTasksEnabled) {
                        ReminderReceiver.postNotification(getApplicationContext(),
                                "学习通发现新任务", "后台巡检新增 " + m.newlyAddedCount + " 项学习任务，点击查看。", 3001);
                    }
                }
            } catch (Exception ignored) {
            } finally {
                jobFinished(params, false);
            }
        });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;
    }
}
