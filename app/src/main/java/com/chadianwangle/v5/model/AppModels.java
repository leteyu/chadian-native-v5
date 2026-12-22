package com.chadianwangle.v5.model;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class AppModels {
    public static final String APP_VERSION = "5.0.1";
    public static final String PRIVACY_VERSION = "2026-04-01";
    public static final String[] TASK_TYPES = {"作业", "考试", "章节学习", "练习", "讨论", "签到", "通知", "其他"};
    public static final int[] LEAD_OPTIONS = {15, 30, 60, 120, 180, 1440};

    private AppModels() {}

    public static String newTaskId() {
        return "local-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    public static final class TaskItem {
        public String id = "";
        public String title = "";
        public String course = "";
        public String type = "作业";
        public String semester = "";
        public String courseKey = "";
        public String dueAt = "";
        public String startAt = "";
        public String publishedAt = "";
        public int progress = 0;
        public boolean done = false;
        public String note = "";
        public String source = "manual"; // manual | chaoxing
        public String sourceKind = "";   // homework | exam | chapter | quiz | topic | sign | notice | other
        public String sourceId = "";
        public String sourceStatus = "";
        public String sourceUrl = "";
        public String webUrl = "";
        public boolean manualOverride = false;
        public boolean pinned = false;
        public int customSkinId = -1;    // -1 = auto
        public String createdAt = "";
        public String updatedAt = "";

        public TaskItem copy() {
            TaskItem t = new TaskItem();
            t.id = id; t.title = title; t.course = course; t.type = type;
            t.semester = semester; t.courseKey = courseKey; t.dueAt = dueAt;
            t.startAt = startAt; t.publishedAt = publishedAt; t.progress = progress;
            t.done = done; t.note = note; t.source = source; t.sourceKind = sourceKind;
            t.sourceId = sourceId; t.sourceStatus = sourceStatus; t.sourceUrl = sourceUrl;
            t.webUrl = webUrl; t.manualOverride = manualOverride; t.pinned = pinned;
            t.customSkinId = customSkinId; t.createdAt = createdAt; t.updatedAt = updatedAt;
            return t;
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id); o.put("title", title); o.put("course", course);
                o.put("type", type); o.put("semester", semester); o.put("courseKey", courseKey);
                o.put("dueAt", dueAt); o.put("startAt", startAt); o.put("publishedAt", publishedAt);
                o.put("progress", progress); o.put("done", done); o.put("note", note);
                o.put("source", source); o.put("sourceKind", sourceKind); o.put("sourceId", sourceId);
                o.put("sourceStatus", sourceStatus); o.put("sourceUrl", sourceUrl); o.put("webUrl", webUrl);
                o.put("manualOverride", manualOverride); o.put("pinned", pinned);
                o.put("customSkinId", customSkinId); o.put("createdAt", createdAt); o.put("updatedAt", updatedAt);
            } catch (Exception ignored) {}
            return o;
        }

        public static TaskItem fromJson(JSONObject o) {
            TaskItem t = new TaskItem();
            if (o == null) return t;
            t.id = o.optString("id", newTaskId());
            t.title = o.optString("title", "");
            t.course = o.optString("course", "");
            t.type = o.optString("type", "作业");
            t.semester = o.optString("semester", "");
            t.courseKey = o.optString("courseKey", "");
            t.dueAt = o.optString("dueAt", "");
            t.startAt = o.optString("startAt", "");
            t.publishedAt = o.optString("publishedAt", "");
            t.progress = Math.max(0, Math.min(100, o.optInt("progress", 0)));
            t.done = o.optBoolean("done", t.progress >= 100);
            t.note = o.optString("note", "");
            t.source = o.optString("source", "manual");
            t.sourceKind = o.optString("sourceKind", "");
            t.sourceId = o.optString("sourceId", "");
            t.sourceStatus = o.optString("sourceStatus", "");
            t.sourceUrl = o.optString("sourceUrl", "");
            t.webUrl = o.optString("webUrl", "");
            t.manualOverride = o.optBoolean("manualOverride", false);
            t.pinned = o.optBoolean("pinned", false);
            t.customSkinId = o.optInt("customSkinId", -1);
            t.createdAt = o.optString("createdAt", "");
            t.updatedAt = o.optString("updatedAt", "");
            return t;
        }
    }

    public static final class NoticeItem {
        public String id = "";
        public String title = "";
        public String content = "";
        public String sender = "";
        public long atSec = 0;
        public String url = "";
        public boolean unread = false;

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id); o.put("title", title); o.put("content", content);
                o.put("sender", sender); o.put("at", atSec); o.put("url", url);
                o.put("unread", unread);
            } catch (Exception ignored) {}
            return o;
        }

        public static NoticeItem fromJson(JSONObject o) {
            NoticeItem n = new NoticeItem();
            if (o == null) return n;
            n.id = o.optString("id", "");
            n.title = o.optString("title", "");
            n.content = o.optString("content", "");
            n.sender = o.optString("sender", "");
            n.atSec = o.optLong("at", 0);
            n.url = o.optString("url", "");
            n.unread = o.optBoolean("unread", false);
            return n;
        }
    }

    public static final class DailyLog {
        public String date = "";
        public int total = 0;
        public int done = 0;
        public int progress = 0;

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("date", date); o.put("total", total);
                o.put("done", done); o.put("progress", progress);
            } catch (Exception ignored) {}
            return o;
        }

        public static DailyLog fromJson(JSONObject o) {
            DailyLog d = new DailyLog();
            if (o == null) return d;
            d.date = o.optString("date", "");
            d.total = o.optInt("total", 0);
            d.done = o.optInt("done", 0);
            d.progress = o.optInt("progress", 0);
            return d;
        }
    }

    public static final class RestRecord {
        // 兼容 v5.0.0 旧字段
        public long lastAt = 0;
        public int emptyStreak = 0;
        public boolean cold = false;
        public boolean act = false;
        public long latestDueSec = 0;
        // 对齐 v4 引擎的冷课休眠状态机
        public int streak = 0;       // 连续空扫描次数
        public long since = 0;       // 首次空扫描时间（秒）
        public boolean resting = false;
        public long newest = 0;      // 该课最近一次任务时间（秒）
        public long warm = 0;        // 最近一次“温热”时间（秒）

        public RestRecord copy() {
            RestRecord r = new RestRecord();
            r.lastAt = lastAt; r.emptyStreak = emptyStreak; r.cold = cold; r.act = act;
            r.latestDueSec = latestDueSec; r.streak = streak; r.since = since;
            r.resting = resting; r.newest = newest; r.warm = warm;
            return r;
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("lastAt", lastAt); o.put("emptyStreak", emptyStreak);
                o.put("cold", cold); o.put("act", act); o.put("latestDueSec", latestDueSec);
                o.put("streak", streak); o.put("since", since); o.put("resting", resting);
                o.put("newest", newest); o.put("warm", warm);
            } catch (Exception ignored) {}
            return o;
        }

        public static RestRecord fromJson(JSONObject o) {
            RestRecord r = new RestRecord();
            if (o == null) return r;
            r.lastAt = o.optLong("lastAt", 0);
            r.emptyStreak = o.optInt("emptyStreak", 0);
            r.cold = o.optBoolean("cold", false);
            r.act = o.optBoolean("act", false);
            r.latestDueSec = o.optLong("latestDueSec", 0);
            r.streak = o.optInt("streak", 0);
            r.since = o.optLong("since", 0);
            r.resting = o.optBoolean("resting", false);
            r.newest = o.optLong("newest", 0);
            r.warm = o.optLong("warm", 0);
            return r;
        }
    }

    public static final class AppSettings {
        public String themeMode = "system"; // system | light | dark
        public boolean dailyReminderEnabled = true;
        public String dailyReminderTime = "20:00";
        public boolean deadlineReminderEnabled = true;
        public int reminderLeadMinutes = 60;
        public boolean dateRangeEnabled = false;
        public String dateStart = "";
        public String dateEnd = "";
        public boolean showChaoxingHomework = true;
        public boolean showChaoxingExam = true;
        public boolean showChaoxingChapter = true;
        public boolean showChaoxingQuiz = true;
        public boolean showChaoxingTopic = true;
        public boolean showChaoxingSign = true;
        public boolean showChaoxingNotice = true;
        public boolean autoSyncEnabled = true;
        public int syncIntervalMinutes = 60;
        public boolean notifyNewTasksEnabled = true;
        public String lastSyncAt = "";
        public String lastSyncSummary = "";
        public List<String> ignoredTaskIds = new ArrayList<>();
        public List<String> calendarExportedKeys = new ArrayList<>();
        public List<String> seenNoticeKeys = new ArrayList<>();
        public String privacyAcceptedVersion = "";

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("themeMode", themeMode);
                o.put("dailyReminderEnabled", dailyReminderEnabled);
                o.put("dailyReminderTime", dailyReminderTime);
                o.put("deadlineReminderEnabled", deadlineReminderEnabled);
                o.put("reminderLeadMinutes", reminderLeadMinutes);
                o.put("dateRangeEnabled", dateRangeEnabled);
                o.put("dateStart", dateStart);
                o.put("dateEnd", dateEnd);
                o.put("showChaoxingHomework", showChaoxingHomework);
                o.put("showChaoxingExam", showChaoxingExam);
                o.put("showChaoxingChapter", showChaoxingChapter);
                o.put("showChaoxingQuiz", showChaoxingQuiz);
                o.put("showChaoxingTopic", showChaoxingTopic);
                o.put("showChaoxingSign", showChaoxingSign);
                o.put("showChaoxingNotice", showChaoxingNotice);
                o.put("autoSyncEnabled", autoSyncEnabled);
                o.put("syncIntervalMinutes", syncIntervalMinutes);
                o.put("notifyNewTasksEnabled", notifyNewTasksEnabled);
                o.put("lastSyncAt", lastSyncAt);
                o.put("lastSyncSummary", lastSyncSummary);
                o.put("ignoredTaskIds", new JSONArray(ignoredTaskIds));
                o.put("calendarExportedKeys", new JSONArray(calendarExportedKeys));
                o.put("seenNoticeKeys", new JSONArray(seenNoticeKeys));
                o.put("privacyAcceptedVersion", privacyAcceptedVersion);
            } catch (Exception ignored) {}
            return o;
        }

        public static AppSettings fromJson(JSONObject o) {
            AppSettings s = new AppSettings();
            if (o == null) return s;
            s.themeMode = o.optString("themeMode", "system");
            s.dailyReminderEnabled = o.optBoolean("dailyReminderEnabled", true);
            s.dailyReminderTime = o.optString("dailyReminderTime", "20:00");
            s.deadlineReminderEnabled = o.optBoolean("deadlineReminderEnabled", true);
            s.reminderLeadMinutes = o.optInt("reminderLeadMinutes", 60);
            s.dateRangeEnabled = o.optBoolean("dateRangeEnabled", false);
            s.dateStart = o.optString("dateStart", "");
            s.dateEnd = o.optString("dateEnd", "");
            s.showChaoxingHomework = o.optBoolean("showChaoxingHomework", true);
            s.showChaoxingExam = o.optBoolean("showChaoxingExam", true);
            s.showChaoxingChapter = o.optBoolean("showChaoxingChapter", true);
            s.showChaoxingQuiz = o.optBoolean("showChaoxingQuiz", true);
            s.showChaoxingTopic = o.optBoolean("showChaoxingTopic", true);
            s.showChaoxingSign = o.optBoolean("showChaoxingSign", true);
            s.showChaoxingNotice = o.optBoolean("showChaoxingNotice", true);
            s.autoSyncEnabled = o.optBoolean("autoSyncEnabled", true);
            s.syncIntervalMinutes = Math.max(30, Math.min(1440, o.optInt("syncIntervalMinutes", 60)));
            s.notifyNewTasksEnabled = o.optBoolean("notifyNewTasksEnabled", true);
            s.lastSyncAt = o.optString("lastSyncAt", "");
            s.lastSyncSummary = o.optString("lastSyncSummary", "");
            s.ignoredTaskIds = readStringList(o.optJSONArray("ignoredTaskIds"));
            s.calendarExportedKeys = readStringList(o.optJSONArray("calendarExportedKeys"));
            s.seenNoticeKeys = readStringList(o.optJSONArray("seenNoticeKeys"));
            s.privacyAcceptedVersion = o.optString("privacyAcceptedVersion", "");
            return s;
        }

        private static List<String> readStringList(JSONArray arr) {
            List<String> out = new ArrayList<>();
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                String v = arr.optString(i, "");
                if (!v.isEmpty()) out.add(v);
            }
            return out;
        }
    }

    public static final class AppState {
        public int version = 7;
        public List<TaskItem> tasks = new ArrayList<>();
        public List<NoticeItem> notices = new ArrayList<>();
        public Map<String, DailyLog> dailyLogs = new HashMap<>();
        public Map<String, RestRecord> chaoxingRest = new HashMap<>();
        public AppSettings settings = new AppSettings();
        public String updatedAt = "";

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("version", version);
                JSONArray ta = new JSONArray();
                for (TaskItem t : tasks) ta.put(t.toJson());
                o.put("tasks", ta);
                JSONArray na = new JSONArray();
                for (NoticeItem n : notices) na.put(n.toJson());
                o.put("notices", na);
                JSONObject dl = new JSONObject();
                for (Map.Entry<String, DailyLog> e : dailyLogs.entrySet()) {
                    dl.put(e.getKey(), e.getValue().toJson());
                }
                o.put("dailyLogs", dl);
                JSONObject rm = new JSONObject();
                for (Map.Entry<String, RestRecord> e : chaoxingRest.entrySet()) {
                    rm.put(e.getKey(), e.getValue().toJson());
                }
                o.put("chaoxingRest", rm);
                o.put("settings", settings.toJson());
                o.put("updatedAt", updatedAt);
            } catch (Exception ignored) {}
            return o;
        }

        public static AppState fromJson(JSONObject o) {
            AppState s = new AppState();
            if (o == null) return s;
            s.version = o.optInt("version", 7);
            JSONArray ta = o.optJSONArray("tasks");
            if (ta != null) {
                for (int i = 0; i < ta.length(); i++) {
                    JSONObject item = ta.optJSONObject(i);
                    if (item != null) s.tasks.add(TaskItem.fromJson(item));
                }
            }
            JSONArray na = o.optJSONArray("notices");
            if (na != null) {
                for (int i = 0; i < na.length(); i++) {
                    JSONObject item = na.optJSONObject(i);
                    if (item != null) s.notices.add(NoticeItem.fromJson(item));
                }
            }
            JSONObject dl = o.optJSONObject("dailyLogs");
            if (dl != null) {
                Iterator<String> it = dl.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    s.dailyLogs.put(k, DailyLog.fromJson(dl.optJSONObject(k)));
                }
            }
            JSONObject rm = o.optJSONObject("chaoxingRest");
            if (rm != null) {
                Iterator<String> it = rm.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    s.chaoxingRest.put(k, RestRecord.fromJson(rm.optJSONObject(k)));
                }
            }
            s.settings = AppSettings.fromJson(o.optJSONObject("settings"));
            s.updatedAt = o.optString("updatedAt", "");
            return s;
        }
    }

    public static final class TaskStats {
        public int total;
        public int todo;
        public int done;
        public int overdue;
        public int soon;
        public int today;
        public int rate;
        public int progress;
    }

    public static final class DayBar {
        public String key;
        public String label;
        public int progress;
        public boolean isToday;
    }

    public static final class CategoryStat {
        public String key;
        public String label;
        public int total;
        public int done;
    }

    public static final class MeshSkin {
        public final int id;
        public final String name;
        public final int gradStart;
        public final int gradMid;
        public final int gradEnd;
        public final int orbA;
        public final int orbB;
        public final int inkPrimary;
        public final int inkSecondary;

        public MeshSkin(int id, String name, int gs, int gm, int ge, int oa, int ob, int ip, int is) {
            this.id = id; this.name = name;
            this.gradStart = gs; this.gradMid = gm; this.gradEnd = ge;
            this.orbA = oa; this.orbB = ob;
            this.inkPrimary = ip; this.inkSecondary = is;
        }
    }
}
