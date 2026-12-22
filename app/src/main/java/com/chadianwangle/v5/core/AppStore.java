package com.chadianwangle.v5.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

import com.chadianwangle.v5.model.AppModels;
import com.chadianwangle.v5.model.AppModels.AppState;
import com.chadianwangle.v5.model.AppModels.DailyLog;
import com.chadianwangle.v5.model.AppModels.NoticeItem;
import com.chadianwangle.v5.model.AppModels.TaskItem;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

public final class AppStore {
    public static final String PREFS_NAME = "chadian_native_v5";
    public static final String KEY_STATE = "app_state_v5";
    public static final String KEY_LAST_BG_SYNC = "last_bg_sync_at";

    public interface Listener {
        void onStateChanged(AppState state);
    }

    public interface ToastListener {
        void onToast(String message, boolean allowUndo);
    }

    private final Context appContext;
    private final SharedPreferences prefs;
    private AppState state;
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private ToastListener toastListener;

    // Single-step undo snapshot
    private List<TaskItem> undoTasks;
    private List<String> undoIgnored;

    public AppStore(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        this.state = loadFromPrefs();
    }

    private AppState loadFromPrefs() {
        String raw = prefs.getString(KEY_STATE, "");
        if (raw != null && !raw.isEmpty()) {
            try {
                AppState parsed = AppState.fromJson(new JSONObject(raw));
                if (parsed.tasks != null) return parsed;
            } catch (Exception ignored) {}
        }
        return new AppState();
    }

    public AppState getState() {
        return state;
    }

    public String getLastBgSyncAt() {
        return prefs.getString(KEY_LAST_BG_SYNC, "");
    }

    public void setLastBgSyncAt(String iso) {
        prefs.edit().putString(KEY_LAST_BG_SYNC, iso != null ? iso : "").apply();
    }

    public boolean isPrivacyAccepted() {
        return AppModels.PRIVACY_VERSION.equals(state.settings.privacyAcceptedVersion);
    }

    public boolean isDarkMode() {
        String mode = state.settings.themeMode != null ? state.settings.themeMode : "system";
        if ("dark".equals(mode)) return true;
        if ("light".equals(mode)) return false;
        int uiMode = appContext.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return uiMode == Configuration.UI_MODE_NIGHT_YES;
    }

    public ThemeTokens.Palette palette() {
        return ThemeTokens.of(isDarkMode());
    }

    public void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    public void setToastListener(ToastListener tl) {
        this.toastListener = tl;
    }

    public void showToast(String msg, boolean allowUndo) {
        if (toastListener != null) toastListener.onToast(msg, allowUndo);
    }

    private void refreshDailyLogs() {
        long now = System.currentTimeMillis();
        String cutoff = DateUtils.todayKey(now - 90L * 86400_000L);
        Map<String, DailyLog> pruned = new HashMap<>();
        for (Map.Entry<String, DailyLog> e : state.dailyLogs.entrySet()) {
            if (e.getKey().compareTo(cutoff) >= 0) pruned.put(e.getKey(), e.getValue());
        }
        List<TaskItem> scoped = new ArrayList<>();
        for (TaskItem t : state.tasks) {
            if (TaskLogic.passesSettingsVisibility(t, state.settings)) scoped.add(t);
        }
        String today = DateUtils.todayKey(now);
        pruned.put(today, TaskLogic.computeDailyLog(scoped, today, now));
        state.dailyLogs = pruned;
    }

    public void commit() {
        refreshDailyLogs();
        state.updatedAt = DateUtils.nowIso();
        prefs.edit().putString(KEY_STATE, state.toJson().toString()).apply();
        notifyListeners();
    }

    public void notifyListeners() {
        for (Listener l : listeners) {
            try { l.onStateChanged(state); } catch (Exception ignored) {}
        }
    }

    public void acceptPrivacyPolicy() {
        state.settings.privacyAcceptedVersion = AppModels.PRIVACY_VERSION;
        commit();
        showToast("已同意隐私政策，欢迎使用差点忘了", false);
    }

    private void pushUndo(String msg) {
        undoTasks = new ArrayList<>();
        for (TaskItem t : state.tasks) undoTasks.add(t.copy());
        undoIgnored = new ArrayList<>(state.settings.ignoredTaskIds);
        showToast(msg, true);
    }

    public boolean performUndo() {
        if (undoTasks == null) return false;
        state.tasks = undoTasks;
        state.settings.ignoredTaskIds = undoIgnored != null ? undoIgnored : new ArrayList<>();
        undoTasks = null;
        undoIgnored = null;
        commit();
        return true;
    }

    public TaskItem findTaskById(String id) {
        if (id == null) return null;
        for (TaskItem t : state.tasks) {
            if (id.equals(t.id)) return t;
        }
        return null;
    }

    public void toggleTaskDone(String id) {
        TaskItem t = findTaskById(id);
        if (t == null) return;
        boolean willDone = !TaskLogic.isTaskDone(t);
        pushUndo(willDone ? ("已完成「" + t.title + "」") : ("已恢复「" + t.title + "」"));
        t.done = willDone;
        t.progress = willDone ? 100 : 0;
        t.manualOverride = true;
        t.updatedAt = DateUtils.nowIso();
        commit();
    }

    public void toggleTaskPin(String id) {
        TaskItem t = findTaskById(id);
        if (t == null) return;
        t.pinned = !t.pinned;
        t.updatedAt = DateUtils.nowIso();
        commit();
        showToast(t.pinned ? "已置顶该卡片" : "已取消置顶", false);
    }

    public void setTaskSkin(String id, int skinId) {
        TaskItem t = findTaskById(id);
        if (t == null) return;
        t.customSkinId = skinId;
        t.updatedAt = DateUtils.nowIso();
        commit();
    }

    public void updateTaskProgress(String id, int progress) {
        TaskItem t = findTaskById(id);
        if (t == null) return;
        int p = Math.max(0, Math.min(100, progress));
        t.progress = p;
        t.done = p >= 100;
        t.manualOverride = true;
        t.updatedAt = DateUtils.nowIso();
        commit();
    }

    public void deferTaskOneDay(String id) {
        TaskItem t = findTaskById(id);
        if (t == null) return;
        pushUndo("已将「" + t.title + "」延后 1 天");
        long base = DateUtils.parseDueMs(t.dueAt);
        long nextMs = base > 0 ? (base + 86400_000L) : (System.currentTimeMillis() + 86400_000L);
        t.dueAt = DateUtils.toLocalIso(nextMs);
        t.manualOverride = true;
        t.updatedAt = DateUtils.nowIso();
        commit();
    }

    private void recordIgnored(TaskItem t) {
        if (t != null && "chaoxing".equals(t.source)) {
            for (String k : TaskLogic.ignoredKeysForTask(t)) {
                if (!state.settings.ignoredTaskIds.contains(k)) {
                    state.settings.ignoredTaskIds.add(k);
                }
            }
        }
    }

    public void deleteTask(String id) {
        TaskItem target = findTaskById(id);
        if (target == null) return;
        pushUndo("已删除「" + target.title + "」");
        recordIgnored(target);
        List<TaskItem> next = new ArrayList<>();
        for (TaskItem t : state.tasks) {
            if (!id.equals(t.id)) next.add(t);
        }
        state.tasks = next;
        commit();
    }

    public void deleteTasksBatch(Set<String> ids) {
        if (ids == null || ids.isEmpty()) return;
        pushUndo("已删除 " + ids.size() + " 项任务");
        List<TaskItem> next = new ArrayList<>();
        for (TaskItem t : state.tasks) {
            if (ids.contains(t.id)) recordIgnored(t);
            else next.add(t);
        }
        state.tasks = next;
        commit();
    }

    public void clearCompleted() {
        List<TaskItem> next = new ArrayList<>();
        int count = 0;
        for (TaskItem t : state.tasks) {
            if (TaskLogic.isTaskDone(t)) {
                count++;
                recordIgnored(t);
            } else {
                next.add(t);
            }
        }
        if (count == 0) return;
        pushUndo("已清空 " + count + " 项已完成票卡");
        state.tasks = next;
        commit();
    }

    public void upsertTask(TaskItem item) {
        if (item == null) return;
        boolean found = false;
        for (int i = 0; i < state.tasks.size(); i++) {
            if (state.tasks.get(i).id.equals(item.id)) {
                state.tasks.set(i, item);
                found = true;
                break;
            }
        }
        if (!found) state.tasks.add(0, item);
        commit();
    }

    public int unreadNoticeCount() {
        int c = 0;
        for (NoticeItem n : state.notices) {
            String key = (n.id != null && !n.id.isEmpty()) ? n.id : n.title;
            if (n.unread && !state.settings.seenNoticeKeys.contains(key)) c++;
        }
        return c;
    }

    public void markNoticesSeen() {
        for (NoticeItem n : state.notices) {
            String key = (n.id != null && !n.id.isEmpty()) ? n.id : n.title;
            if (key != null && !key.isEmpty() && !state.settings.seenNoticeKeys.contains(key)) {
                state.settings.seenNoticeKeys.add(key);
            }
        }
        if (state.settings.seenNoticeKeys.size() > 300) {
            state.settings.seenNoticeKeys = new ArrayList<>(
                    state.settings.seenNoticeKeys.subList(state.settings.seenNoticeKeys.size() - 300, state.settings.seenNoticeKeys.size())
            );
        }
        commit();
    }

    public void replaceStateFromBackup(AppState imported) {
        if (imported == null) return;
        imported.settings.privacyAcceptedVersion = AppModels.PRIVACY_VERSION;
        this.state = imported;
        commit();
    }

    public void factoryReset() {
        AppState fresh = new AppState();
        fresh.settings.privacyAcceptedVersion = AppModels.PRIVACY_VERSION;
        this.state = fresh;
        undoTasks = null;
        undoIgnored = null;
        commit();
    }
}
