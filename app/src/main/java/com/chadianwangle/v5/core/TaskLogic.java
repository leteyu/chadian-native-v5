package com.chadianwangle.v5.core;

import com.chadianwangle.v5.model.AppModels;
import com.chadianwangle.v5.model.AppModels.AppSettings;
import com.chadianwangle.v5.model.AppModels.CategoryStat;
import com.chadianwangle.v5.model.AppModels.DailyLog;
import com.chadianwangle.v5.model.AppModels.DayBar;
import com.chadianwangle.v5.model.AppModels.MeshSkin;
import com.chadianwangle.v5.model.AppModels.TaskItem;
import com.chadianwangle.v5.model.AppModels.TaskStats;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TaskLogic {
    private static final Pattern SCORE_RE = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*分");

    private TaskLogic() {}

    public static boolean isTaskDone(TaskItem t) {
        return t != null && (t.done || t.progress >= 100);
    }

    public static boolean isTaskPinned(TaskItem t) {
        return t != null && t.pinned;
    }

    public static String taskKindKey(TaskItem t) {
        if (t == null) return "other";
        String sk = t.sourceKind != null ? t.sourceKind.toLowerCase() : "";
        if ("homework".equals(sk) || "exam".equals(sk) || "chapter".equals(sk)
                || "quiz".equals(sk) || "topic".equals(sk) || "sign".equals(sk) || "notice".equals(sk)) {
            return sk;
        }
        String ty = t.type != null ? t.type : "";
        if (ty.contains("考试")) return "exam";
        if (ty.contains("作业")) return "homework";
        if (ty.contains("章节")) return "chapter";
        if (ty.contains("练习") || ty.contains("测验")) return "quiz";
        if (ty.contains("讨论")) return "topic";
        if (ty.contains("签到")) return "sign";
        if (ty.contains("通知")) return "notice";
        return "other";
    }

    public static String kindLabel(TaskItem t) {
        switch (taskKindKey(t)) {
            case "homework": return "作业";
            case "exam": return "考试";
            case "chapter": return "章节";
            case "quiz": return "练习";
            case "topic": return "讨论";
            case "sign": return "签到";
            case "notice": return "通知";
            default: return (t != null && t.type != null && !t.type.isEmpty()) ? t.type : "其他";
        }
    }

    public static String courseDisplay(TaskItem t) {
        if (t == null) return "";
        if (t.course != null && !t.course.isEmpty() && !"消息".equals(t.course)) return t.course;
        return "chaoxing".equals(t.source) ? "学习通同步" : "本机任务";
    }

    /** 0 = normal, 1 = soon (<= 48h), 2 = overdue */
    public static int dueTone(TaskItem t, long nowMs) {
        if (t == null || isTaskDone(t)) return 0;
        long due = DateUtils.parseDueMs(t.dueAt);
        if (due <= 0) return 0;
        long diff = due - nowMs;
        if (diff < 0) return 2;
        if (diff <= 48L * 3600_000L) return 1;
        return 0;
    }

    public static String countdownText(TaskItem t, long nowMs) {
        if (t == null || isTaskDone(t)) return "";
        long due = DateUtils.parseDueMs(t.dueAt);
        return due > 0 ? DateUtils.formatCountdown(due, nowMs) : "";
    }

    public static String bigMetric(TaskItem t, long nowMs) {
        if (t == null) return "";
        if (isTaskDone(t)) return "已完成";
        String cd = countdownText(t, nowMs);
        if (!cd.isEmpty()) return cd;
        long due = DateUtils.parseDueMs(t.dueAt);
        if (due > 0) return DateUtils.formatDateTime(due);
        return "进度 " + t.progress + "%";
    }

    public static String scoreText(TaskItem t) {
        if (t == null) return "";
        String src = (t.sourceStatus != null ? t.sourceStatus : "") + " " + (t.note != null ? t.note : "");
        Matcher m = SCORE_RE.matcher(src);
        return m.find() ? (m.group(1) + " 分") : "";
    }

    public static String calendarKey(TaskItem t) {
        if (t == null) return "";
        return (t.id != null ? t.id : "") + "|" + (t.dueAt != null ? t.dueAt : "");
    }

    public static boolean canExportCalendar(TaskItem t) {
        if (t == null) return false;
        return DateUtils.parseDueMs(t.dueAt) > 0 || DateUtils.parseDueMs(t.startAt) > 0;
    }

    public static MeshSkin skinForTask(TaskItem t, int fallbackIdx, long nowMs) {
        if (t != null && t.customSkinId >= 0 && t.customSkinId < ThemeTokens.MESH_SKINS.length) {
            return ThemeTokens.MESH_SKINS[t.customSkinId];
        }
        int tone = dueTone(t, nowMs);
        if (tone == 2) return ThemeTokens.MESH_SKINS[1]; // Coral alert
        if (tone == 1) return ThemeTokens.MESH_SKINS[3]; // Amber soon
        String k = taskKindKey(t);
        if ("exam".equals(k)) return ThemeTokens.MESH_SKINS[4]; // Lavender
        if ("chapter".equals(k)) return ThemeTokens.MESH_SKINS[2]; // Mint
        int idx = Math.abs(fallbackIdx) % ThemeTokens.MESH_SKINS.length;
        return ThemeTokens.MESH_SKINS[idx];
    }

    public static boolean passesSettingsVisibility(TaskItem t, AppSettings s) {
        if (t == null || s == null) return true;
        if ("chaoxing".equals(t.source)) {
            switch (taskKindKey(t)) {
                case "homework": if (!s.showChaoxingHomework) return false; break;
                case "exam": if (!s.showChaoxingExam) return false; break;
                case "chapter": if (!s.showChaoxingChapter) return false; break;
                case "quiz": if (!s.showChaoxingQuiz) return false; break;
                case "topic": if (!s.showChaoxingTopic) return false; break;
                case "sign": if (!s.showChaoxingSign) return false; break;
                case "notice": if (!s.showChaoxingNotice) return false; break;
                default: break;
            }
        }
        if (s.dateRangeEnabled) {
            long due = DateUtils.parseDueMs(t.dueAt);
            if (due > 0) {
                if (s.dateStart != null && !s.dateStart.isEmpty()) {
                    long startMs = DateUtils.parseDueMs(s.dateStart + "T00:00:00");
                    if (startMs > 0 && due < startMs) return false;
                }
                if (s.dateEnd != null && !s.dateEnd.isEmpty()) {
                    long endMs = DateUtils.parseDueMs(s.dateEnd + "T23:59:59");
                    if (endMs > 0 && due > endMs) return false;
                }
            }
        }
        return true;
    }

    public static List<TaskItem> getDeckTasks(List<TaskItem> all, AppSettings s, long nowMs) {
        List<TaskItem> out = new ArrayList<>();
        if (all == null) return out;
        for (TaskItem t : all) {
            if (!isTaskDone(t) && passesSettingsVisibility(t, s)) {
                out.add(t);
            }
        }
        sortTaskList(out, "due", nowMs);
        return out;
    }

    public static List<TaskItem> filterAndSort(
            List<TaskItem> all, AppSettings s, String search, String quickFilter,
            String kindFilter, String semester, String sortMode, long nowMs) {
        List<TaskItem> out = new ArrayList<>();
        if (all == null) return out;
        String q = search != null ? search.trim().toLowerCase() : "";
        String todayStr = DateUtils.todayKey(nowMs);

        for (TaskItem t : all) {
            if (!passesSettingsVisibility(t, s)) continue;
            if (!q.isEmpty()) {
                String hay = ((t.title != null ? t.title : "") + " " + (t.course != null ? t.course : "") + " "
                        + (t.note != null ? t.note : "") + " " + (t.type != null ? t.type : "")).toLowerCase();
                if (!hay.contains(q)) continue;
            }
            if (semester != null && !"all".equals(semester) && !semester.equals(t.semester)) continue;
            if (kindFilter != null && !"all".equals(kindFilter) && !kindFilter.equals(taskKindKey(t))) continue;

            if (quickFilter != null && !"all".equals(quickFilter)) {
                long due = DateUtils.parseDueMs(t.dueAt);
                if ("today".equals(quickFilter)) {
                    if (isTaskDone(t) || due <= 0 || !todayStr.equals(DateUtils.todayKey(due))) continue;
                } else if ("soon".equals(quickFilter)) {
                    if (isTaskDone(t) || due <= 0 || due < nowMs || due - nowMs > 48L * 3600_000L) continue;
                } else if ("exam".equals(quickFilter)) {
                    if (!"exam".equals(taskKindKey(t))) continue;
                } else if ("overdue".equals(quickFilter)) {
                    if (isTaskDone(t) || due <= 0 || due >= nowMs) continue;
                } else if ("pinned".equals(quickFilter)) {
                    if (!isTaskPinned(t)) continue;
                }
            }
            out.add(t);
        }
        sortTaskList(out, sortMode, nowMs);
        return out;
    }

    public static void sortTaskList(List<TaskItem> list, final String sortMode, final long nowMs) {
        Collections.sort(list, new Comparator<TaskItem>() {
            @Override
            public int compare(TaskItem a, TaskItem b) {
                boolean da = isTaskDone(a), db = isTaskDone(b);
                if (da != db) return da ? 1 : -1;
                if (!da && a.pinned != b.pinned) return a.pinned ? -1 : 1;
                if ("created".equals(sortMode)) {
                    long ca = DateUtils.parseDueMs(a.createdAt);
                    long cb = DateUtils.parseDueMs(b.createdAt);
                    return Long.compare(cb, ca);
                }
                if ("progress".equals(sortMode)) {
                    int cmp = Integer.compare(b.progress, a.progress);
                    if (cmp != 0) return cmp;
                }
                long ma = DateUtils.parseDueMs(a.dueAt);
                long mb = DateUtils.parseDueMs(b.dueAt);
                long ka = ma > 0 ? ma : Long.MAX_VALUE;
                long kb = mb > 0 ? mb : Long.MAX_VALUE;
                int c = Long.compare(ka, kb);
                if (c != 0) return c;
                return (a.title != null ? a.title : "").compareTo(b.title != null ? b.title : "");
            }
        });
    }

    public static TaskStats computeStats(List<TaskItem> tasks, long nowMs) {
        TaskStats st = new TaskStats();
        if (tasks == null || tasks.isEmpty()) return st;
        String todayKey = DateUtils.todayKey(nowMs);
        int sumProg = 0;
        for (TaskItem t : tasks) {
            st.total++;
            boolean done = isTaskDone(t);
            sumProg += done ? 100 : Math.max(0, Math.min(100, t.progress));
            if (done) {
                st.done++;
            } else {
                st.todo++;
                long due = DateUtils.parseDueMs(t.dueAt);
                if (due > 0) {
                    if (due < nowMs) st.overdue++;
                    else if (due - nowMs <= 48L * 3600_000L) st.soon++;
                    if (todayKey.equals(DateUtils.todayKey(due))) st.today++;
                }
            }
        }
        st.rate = st.total > 0 ? Math.round((st.done * 100f) / st.total) : 0;
        st.progress = st.total > 0 ? Math.round(sumProg / (float) st.total) : 0;
        return st;
    }

    public static DailyLog computeDailyLog(List<TaskItem> tasks, String dateKey, long nowMs) {
        TaskStats st = computeStats(tasks, nowMs);
        DailyLog d = new DailyLog();
        d.date = dateKey;
        d.total = st.total;
        d.done = st.done;
        d.progress = st.progress;
        return d;
    }

    public static List<DayBar> buildWeekBars(Map<String, DailyLog> logs, long nowMs) {
        List<DayBar> out = new ArrayList<>();
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(nowMs);
        String todayStr = DateUtils.todayKey(nowMs);
        for (int i = 6; i >= 0; i--) {
            Calendar d = (Calendar) c.clone();
            d.add(Calendar.DAY_OF_YEAR, -i);
            String k = DateUtils.todayKey(d.getTimeInMillis());
            DailyLog log = logs != null ? logs.get(k) : null;
            DayBar b = new DayBar();
            b.key = k;
            b.label = DateUtils.weekdayShort(d);
            b.progress = log != null ? log.progress : 0;
            b.isToday = todayStr.equals(k);
            out.add(b);
        }
        return out;
    }

    public static int computeStreakDays(Map<String, DailyLog> logs, long nowMs) {
        if (logs == null || logs.isEmpty()) return 0;
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(nowMs);
        int streak = 0;
        for (int i = 0; i < 90; i++) {
            Calendar d = (Calendar) c.clone();
            d.add(Calendar.DAY_OF_YEAR, -i);
            DailyLog log = logs.get(DateUtils.todayKey(d.getTimeInMillis()));
            if (log != null && (log.done > 0 || log.progress > 0)) {
                streak++;
            } else if (i > 0) {
                break;
            }
        }
        return streak;
    }

    public static List<CategoryStat> buildCategoryBreakdown(List<TaskItem> tasks) {
        Map<String, CategoryStat> map = new HashMap<>();
        String[][] defs = {
            {"homework", "作业"}, {"exam", "考试"}, {"chapter", "章节"},
            {"quiz", "练习"}, {"topic", "讨论"}, {"sign", "签到"}, {"notice", "通知"}, {"other", "其他"}
        };
        if (tasks != null) {
            for (TaskItem t : tasks) {
                String k = taskKindKey(t);
                CategoryStat cs = map.get(k);
                if (cs == null) {
                    cs = new CategoryStat();
                    cs.key = k;
                    cs.label = kindLabel(t);
                    map.put(k, cs);
                }
                cs.total++;
                if (isTaskDone(t)) cs.done++;
            }
        }
        List<CategoryStat> out = new ArrayList<>();
        for (String[] def : defs) {
            CategoryStat cs = map.get(def[0]);
            if (cs != null && cs.total > 0) out.add(cs);
        }
        return out;
    }

    public static List<String> ignoredKeysForTask(TaskItem t) {
        List<String> keys = new ArrayList<>();
        if (t == null) return keys;
        if (t.id != null && !t.id.isEmpty()) keys.add(t.id);
        if (t.sourceId != null && !t.sourceId.isEmpty() && !keys.contains(t.sourceId)) keys.add(t.sourceId);
        if (t.sourceUrl != null && !t.sourceUrl.isEmpty()) keys.add("url:" + t.sourceUrl.trim());
        String kind = t.sourceKind != null ? t.sourceKind : "";
        String ck = t.courseKey != null ? t.courseKey : "";
        String title = t.title != null ? t.title.trim().toLowerCase() : "";
        keys.add("record:" + kind + ":" + ck + ":" + title + ":"
                + (t.startAt != null ? t.startAt : "") + ":" + (t.dueAt != null ? t.dueAt : ""));
        return keys;
    }

    /** 学习通平台侧完成判定：章节 / 签到 / 讨论 / 通知不由平台状态直接置完成。 */
    public static boolean isPlatformDone(String kind, String status) {
        if (kind == null) return false;
        if ("chapter".equals(kind) || "sign".equals(kind) || "topic".equals(kind) || "notice".equals(kind)) return false;
        String s = status != null ? status.trim() : "";
        if (s.isEmpty()) return false;
        if ("exam".equals(kind)) return isExamDoneStatus(s);
        return isWorkDoneStatus(s);
    }

    public static boolean isWorkDoneStatus(String status) {
        String s = status != null ? status.trim() : "";
        if (s.isEmpty()) return false;
        if (s.contains("未交") || s.contains("未完成") || s.contains("未提交")
                || s.contains("待提交") || s.contains("待完成")) return false;
        for (String w : new String[]{"已完成", "待批阅", "已批阅", "已互评", "已提交", "已交", "未批阅",
                "已通过", "已作答", "已参加", "已批改", "已打分", "已得分", "成绩已出", "查看成绩"}) {
            if (s.contains(w)) return true;
        }
        return looksLikeScoreStatus(s);
    }

    public static boolean isExamDoneStatus(String status) {
        String s = status != null ? status.trim() : "";
        if (s.isEmpty()) return false;
        for (String w : new String[]{"已完成", "已结束", "已交卷", "已参加", "待批阅", "已批阅", "已过期",
                "已提交", "已批改", "已作答", "成绩已出", "查看成绩"}) {
            if (s.contains(w)) return true;
        }
        return looksLikeScoreStatus(s);
    }

    public static boolean looksLikeScoreStatus(String status) {
        String s = status != null ? status.trim() : "";
        if (s.isEmpty()) return false;
        if (s.matches("^\\d+(?:\\.\\d+)?$")) return true;
        if (s.matches(".*\\d+(?:\\.\\d+)?\\s*分.*") && !s.contains("满分") && !s.contains("赋分") && !s.contains("分钟")) return true;
        return s.matches(".*(?:得分|成绩|分数)\\s*[:：]?\\s*\\d+(?:\\.\\d+)?.*");
    }

    public static final class MergeResult {
        public final List<TaskItem> tasks;
        public final int newlyAddedCount;
        public MergeResult(List<TaskItem> tasks, int newlyAddedCount) {
            this.tasks = tasks;
            this.newlyAddedCount = newlyAddedCount;
        }
    }

    /** Smart Chaoxing merge: preserves manual edits, pins, custom skins, and ignored deletions */
    public static MergeResult mergeChaoxingTasks(
            List<TaskItem> existing, List<TaskItem> incoming,
            List<String> ignoredIds, boolean completeScan, List<String> scannedCourseKeys) {
        Set<String> ignored = new HashSet<>(ignoredIds != null ? ignoredIds : Collections.emptyList());
        Set<String> scanned = new HashSet<>(scannedCourseKeys != null ? scannedCourseKeys : Collections.emptyList());

        Map<String, TaskItem> oldById = new HashMap<>();
        Map<String, TaskItem> oldByUrl = new HashMap<>();
        Map<String, TaskItem> oldByKeyTitle = new HashMap<>();
        List<TaskItem> manuals = new ArrayList<>();
        List<TaskItem> oldCx = new ArrayList<>();
        for (TaskItem t : existing) {
            oldById.put(t.id, t);
            String u = !t.webUrl.isEmpty() ? t.webUrl : t.sourceUrl;
            if (u != null && !u.isEmpty() && !u.matches("(?i).*(examlist|exam-list|/work/list).*")) {
                oldByUrl.put(u, t);
            }
            if ("chaoxing".equals(t.source)) {
                oldByKeyTitle.put(t.sourceKind + "|" + t.courseKey + "|" + (t.title != null ? t.title.trim() : ""), t);
                oldCx.add(t);
            } else {
                manuals.add(t.copy());
            }
        }

        List<TaskItem> merged = new ArrayList<>(manuals);
        Set<String> matchedOldIds = new HashSet<>();
        int added = 0;

        for (TaskItem inc : incoming) {
            if (inc == null) continue;
            boolean skip = false;
            for (String k : ignoredKeysForTask(inc)) {
                if (ignored.contains(k)) { skip = true; break; }
            }
            if (skip) continue;

            String incUrl = !inc.webUrl.isEmpty() ? inc.webUrl : inc.sourceUrl;
            TaskItem prev = oldById.get(inc.id);
            if (prev == null && incUrl != null && !incUrl.isEmpty()) prev = oldByUrl.get(incUrl);
            if (prev == null) prev = oldByKeyTitle.get(inc.sourceKind + "|" + inc.courseKey + "|" + (inc.title != null ? inc.title.trim() : ""));

            if (prev == null) {
                merged.add(inc.copy());
                added++;
            } else {
                matchedOldIds.add(prev.id);
                if (prev.manualOverride) {
                    TaskItem keep = prev.copy();
                    String oldUrl = !keep.webUrl.isEmpty() ? keep.webUrl : keep.sourceUrl;
                    if ((oldUrl == null || oldUrl.isEmpty()) && incUrl != null && !incUrl.isEmpty()) {
                        keep.sourceUrl = incUrl;
                        keep.webUrl = incUrl;
                        keep.updatedAt = inc.updatedAt;
                    }
                    merged.add(keep);
                } else {
                    TaskItem next = inc.copy();
                    next.id = prev.id;
                    next.pinned = prev.pinned;
                    next.customSkinId = prev.customSkinId;
                    next.createdAt = (prev.createdAt != null && !prev.createdAt.isEmpty()) ? prev.createdAt : inc.createdAt;
                    boolean platformDone = isPlatformDone(inc.sourceKind, inc.sourceStatus);
                    next.done = inc.done || platformDone;
                    next.progress = "chapter".equals(inc.sourceKind) ? inc.progress : (next.done ? 100 : 0);
                    merged.add(next);
                }
            }
        }

        // 保留本轮未重新扫描到的旧学习通任务（冷课休眠 / 部分失败时不误删）
        for (TaskItem old : oldCx) {
            if (matchedOldIds.contains(old.id)) continue;
            boolean isExam = "exam".equals(old.sourceKind) || "考试".equals(old.type);
            if (completeScan && !isExam && old.courseKey != null && !old.courseKey.isEmpty()
                    && !scanned.contains(old.courseKey) && !old.manualOverride) {
                continue;
            }
            merged.add(old.copy());
        }

        return new MergeResult(merged, added);
    }
}
