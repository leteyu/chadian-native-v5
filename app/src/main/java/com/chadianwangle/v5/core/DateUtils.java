package com.chadianwangle.v5.core;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Local-timezone date/time parsing & formatting utilities.
 * Zero UTC offset drift bugs: every displayed timestamp uses the device's local timezone.
 */
public final class DateUtils {
    private static final Pattern ISO_FULL = Pattern.compile(
            "^(\\d{4})-(\\d{1,2})-(\\d{1,2})(?:[T\\s](\\d{1,2}):(\\d{2})(?::(\\d{2}))?(?:\\.\\d+)?(Z|[+-]\\d{2}:?\\d{2})?)?"
    );

    private DateUtils() {}

    public static String pad2(int n) {
        return n < 10 ? ("0" + n) : String.valueOf(n);
    }

    public static String nowIso() {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        return sdf.format(new Date());
    }

    public static String toLocalIso(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return c.get(Calendar.YEAR) + "-" + pad2(c.get(Calendar.MONTH) + 1) + "-"
                + pad2(c.get(Calendar.DAY_OF_MONTH)) + "T"
                + pad2(c.get(Calendar.HOUR_OF_DAY)) + ":" + pad2(c.get(Calendar.MINUTE)) + ":00";
    }

    public static String todayKey(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return c.get(Calendar.YEAR) + "-" + pad2(c.get(Calendar.MONTH) + 1) + "-" + pad2(c.get(Calendar.DAY_OF_MONTH));
    }

    /** Parse ISO-8601 (with or without Z / offset) or yyyy-MM-dd HH:mm into epoch millis, or -1 if invalid */
    public static long parseDueMs(String raw) {
        if (raw == null) return -1L;
        String s = raw.trim();
        if (s.isEmpty()) return -1L;
        Matcher m = ISO_FULL.matcher(s);
        if (!m.find()) return -1L;
        try {
            int y = Integer.parseInt(m.group(1));
            int mo = Integer.parseInt(m.group(2));
            int d = Integer.parseInt(m.group(3));
            int h = m.group(4) != null ? Integer.parseInt(m.group(4)) : 23;
            int mi = m.group(5) != null ? Integer.parseInt(m.group(5)) : 59;
            int sec = m.group(6) != null ? Integer.parseInt(m.group(6)) : 0;
            String tz = m.group(7);
            Calendar cal;
            if (tz != null && !tz.isEmpty()) {
                if ("Z".equalsIgnoreCase(tz)) {
                    cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
                } else {
                    String norm = tz.contains(":") ? ("GMT" + tz) : ("GMT" + tz.substring(0, 3) + ":" + tz.substring(3));
                    cal = Calendar.getInstance(TimeZone.getTimeZone(norm));
                }
            } else {
                cal = Calendar.getInstance();
            }
            cal.set(Calendar.YEAR, y);
            cal.set(Calendar.MONTH, mo - 1);
            cal.set(Calendar.DAY_OF_MONTH, d);
            cal.set(Calendar.HOUR_OF_DAY, h);
            cal.set(Calendar.MINUTE, mi);
            cal.set(Calendar.SECOND, sec);
            cal.set(Calendar.MILLISECOND, 0);
            return cal.getTimeInMillis();
        } catch (Exception ignored) {
            return -1L;
        }
    }

    public static String formatDateTime(long ms) {
        if (ms <= 0) return "";
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return pad2(c.get(Calendar.MONTH) + 1) + "-" + pad2(c.get(Calendar.DAY_OF_MONTH))
                + " " + pad2(c.get(Calendar.HOUR_OF_DAY)) + ":" + pad2(c.get(Calendar.MINUTE));
    }

    public static String formatFullDateTime(long ms) {
        if (ms <= 0) return "";
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return c.get(Calendar.YEAR) + "-" + pad2(c.get(Calendar.MONTH) + 1) + "-"
                + pad2(c.get(Calendar.DAY_OF_MONTH)) + " "
                + pad2(c.get(Calendar.HOUR_OF_DAY)) + ":" + pad2(c.get(Calendar.MINUTE));
    }

    public static String formatLocalHHMM(String raw) {
        long ms = parseDueMs(raw);
        if (ms <= 0) return "";
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return pad2(c.get(Calendar.HOUR_OF_DAY)) + ":" + pad2(c.get(Calendar.MINUTE));
    }

    public static String formatCountdown(long dueMs, long nowMs) {
        if (dueMs <= 0) return "";
        long diffMin = Math.round((dueMs - nowMs) / 60000.0);
        if (diffMin < 0) {
            long over = -diffMin;
            if (over < 60) return "已逾期 " + Math.max(1, over) + " 分钟";
            if (over < 1440) return "已逾期 " + (over / 60) + " 小时";
            return "已逾期 " + (over / 1440) + " 天";
        }
        if (diffMin < 60) return "剩 " + Math.max(1, diffMin) + " 分钟";
        if (diffMin < 1440) {
            long h = diffMin / 60;
            long m = diffMin % 60;
            return m > 0 ? ("剩 " + h + " 小时 " + m + " 分") : ("剩 " + h + " 小时");
        }
        long d = diffMin / 1440;
        long h = (diffMin % 1440) / 60;
        return h > 0 && d < 7 ? ("剩 " + d + " 天 " + h + " 时") : ("剩 " + d + " 天");
    }

    public static String buildPresetDueIso(int addDays, int hour, int minute) {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_YEAR, addDays);
        c.set(Calendar.HOUR_OF_DAY, hour);
        c.set(Calendar.MINUTE, minute);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return toLocalIso(c.getTimeInMillis());
    }

    public static String weekdayShort(Calendar c) {
        switch (c.get(Calendar.DAY_OF_WEEK)) {
            case Calendar.MONDAY: return "一";
            case Calendar.TUESDAY: return "二";
            case Calendar.WEDNESDAY: return "三";
            case Calendar.THURSDAY: return "四";
            case Calendar.FRIDAY: return "五";
            case Calendar.SATURDAY: return "六";
            default: return "日";
        }
    }
}
