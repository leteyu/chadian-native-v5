package com.chadianwangle.v5.service;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import com.chadianwangle.v5.core.DateUtils;
import com.chadianwangle.v5.model.AppModels.NoticeItem;
import com.chadianwangle.v5.model.AppModels.RestRecord;
import com.chadianwangle.v5.model.AppModels.TaskItem;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure Native Chaoxing Sync & 4-Way Auth Engine (WebView / QR / AES Password / SMS).
 * Strictly read-only sync against official *.chaoxing.com / *.xuexitong.com HTTPS endpoints.
 */
public final class ChaoxingSyncService {
    private static final String[] PASSPORT_ORIGINS = {
        "https://passport2.xuexitong.com", "https://passport2.chaoxing.com"
    };
    private static final String[] PORTAL_BASES = {
        "https://i.xuexitong.com/", "https://i.chaoxing.com/"
    };
    private static final String COURSE_PAGE_URL = "https://mooc1.chaoxing.com/visit/stucoursemiddle";
    private static final String COURSE_REF_URL = "https://mooc2-ans.chaoxing.com/mooc2-ans/visit/interaction";
    private static final String WORK_LIST_URL = "https://mooc1.chaoxing.com/mooc-ans/mooc2/work/list";
    private static final String EXAM_COURSE_LIST_URL = "https://mooc1.chaoxing.com/mooc-ans/mooc2/exam/examlist";
    private static final String ACTIVE_LIST_URL = "https://mobilelearn.chaoxing.com/v2/apis/active/student/activelist";
    private static final String CHAPTER_URL = "https://mooc1.chaoxing.com/mooc-ans/mycourse/studentcourse";
    private static final String NOTICE_LIST_URL = "https://notice.chaoxing.com/pc/notice/getNoticeList";
    private static final String NOTICE_REF_URL = "https://notice.chaoxing.com/pc/notice/myNotice";
    private static final long COOLDOWN_MS = 15L * 60_000L;
    private static final long COURSE_GAP_MS = 1400L;

    public interface ProgressCallback {
        void onProgress(String message);
    }

    public static final class QrChallenge {
        public Bitmap bitmap;
        public String uuid;
        public String enc;
        public String origin;
        public String pageUrl;
    }

    public static final class QrPollResult {
        public String state; // waiting | scanned | confirmed | expired | cancelled
        public String message;
        public QrPollResult(String s, String m) { this.state = s; this.message = m; }
    }

    public static final class CourseInfo {
        public String name, courseid, clazzid, cpi, schoolId, courseKey, semester;
    }

    public static final class SyncResult {
        public List<TaskItem> tasks = new ArrayList<>();
        public List<NoticeItem> notices = new ArrayList<>();
        public Map<String, RestRecord> rest = new HashMap<>();
        public List<String> scannedCourseKeys = new ArrayList<>();
        public List<String> errors = new ArrayList<>();
        public int courseCount = 0;
        public int readCourses = 0;
        public boolean blocked = false;
        public boolean authExpired = false;
        public boolean complete = false;
    }

    private final ChaoxingHttpClient http = new ChaoxingHttpClient();
    private volatile boolean connected;
    private volatile boolean busy = false;
    private volatile String lastBlockedUrl = "";
    private volatile long busyUntil = 0L;
    private String portalBase = PORTAL_BASES[1];
    private QrChallenge activeQr;

    public ChaoxingSyncService() {
        this.connected = ChaoxingHttpClient.hasAuthCookies();
    }

    public boolean isConnected() {
        return connected && ChaoxingHttpClient.hasAuthCookies();
    }

    public boolean isBusy() {
        return busy;
    }

    public boolean hasSecurityBlock() {
        return !lastBlockedUrl.isEmpty() || isCoolingDown();
    }

    public boolean isCoolingDown() {
        return busyUntil > System.currentTimeMillis();
    }

    public void clearSecurityBlock() {
        lastBlockedUrl = "";
        busyUntil = 0L;
    }

    public void disconnect() {
        ChaoxingHttpClient.clearCookies();
        connected = false;
        activeQr = null;
        clearSecurityBlock();
    }

    public void abandonQr() {
        activeQr = null;
    }

    /**
     * Resolve an interactive HTML Chaoxing URL for the in-app WebView security verification screen.
     * Prevents loading raw POST/JSON API endpoints into a GET WebView.
     */
    public String getVerifyTargetUrl() {
        String raw = lastBlockedUrl != null ? lastBlockedUrl.trim() : "";
        boolean apiLike = raw.matches("(?i).*/(getNoticeList|courselistdata|getauthstatus|phonecode|fanyalogin|ajax|api/|activelist).*")
                || raw.toLowerCase().endsWith(".json");
        if (raw.startsWith("https://") && ChaoxingHttpClient.isTrustedHost(ChaoxingHttpClient.hostOf(raw)) && !apiLike) {
            return raw;
        }
        String h = ChaoxingHttpClient.hostOf(raw);
        if (h.startsWith("notice.")) {
            return h.endsWith(".xuexitong.com")
                    ? "https://notice.xuexitong.com/pc/notice/myNotice"
                    : "https://notice.chaoxing.com/pc/notice/myNotice";
        }
        if (h.contains("xuexitong.com") || portalBase.contains("xuexitong.com")) {
            return "https://mooc1.xuexitong.com/visit/courses";
        }
        if (h.startsWith("mooc2-ans.")) {
            return COURSE_REF_URL;
        }
        return "https://mooc1.chaoxing.com/visit/courses";
    }

    public boolean adoptWebViewSession() {
        clearSecurityBlock();
        if (!ChaoxingHttpClient.hasAuthCookies()) {
            connected = false;
            return false;
        }
        try {
            String form = "type=0&notice_type=0&lastValue=&sort=0&folderUUID=&kw=&startTime=&endTime=&gKw=&gName=&year=&tag=&fidsCode=&filterSenderPuids=&filterTags=";
            ChaoxingHttpClient.HttpResult r = http.request(NOTICE_LIST_URL, "POST", form,
                    NOTICE_REF_URL, "application/json, text/plain, */*", false, true);
            String host = ChaoxingHttpClient.hostOf(r.finalUrl);
            if (!host.startsWith("passport") && r.body.trim().startsWith("{")) {
                JSONObject obj = new JSONObject(r.body.trim());
                if (!isJsonLoggedOut(obj)) {
                    connected = true;
                    return true;
                }
            }
        } catch (ChaoxingHttpClient.SecurityBlockException sb) {
            connected = true;
            return true;
        } catch (Exception ignored) {}

        try {
            ChaoxingHttpClient.HttpResult r = http.getText(PORTAL_BASES[1], PORTAL_BASES[1]);
            if (!looksLikeLogin(r.body)) {
                portalBase = PORTAL_BASES[1];
                connected = true;
                return true;
            }
        } catch (ChaoxingHttpClient.SecurityBlockException sb) {
            connected = true;
            return true;
        } catch (Exception ignored) {}
        return ChaoxingHttpClient.hasAuthCookies() && (connected = true);
    }

    // ==================== 1. Official QR Login ====================
    public QrChallenge beginQrLogin() throws Exception {
        if (busy) throw new Exception("已有学习通请求正在执行，请稍候。");
        busy = true;
        disconnect();
        try {
            for (String origin : PASSPORT_ORIGINS) {
                String refer = origin.contains("xuexitong.com") ? PORTAL_BASES[0] : PORTAL_BASES[1];
                for (String path : new String[]{"/login", "/mlogin"}) {
                    String url = origin + path + "?fid=-1&newversion=true&refer=" + enc(refer);
                    try {
                        String page = http.getText(url, refer).body;
                        String uuid = hiddenValue(page, "uuid");
                        String encVal = hiddenValue(page, "enc");
                        if (!uuid.isEmpty() && !encVal.isEmpty()) {
                            String qrUrl = origin + "/createqr?uuid=" + enc(uuid) + "&fid=-1";
                            ChaoxingHttpClient.HttpResult imgRes = http.request(qrUrl, "GET", "",
                                    origin + path, "image/*,*/*;q=0.8", true, false);
                            Bitmap bmp = BitmapFactory.decodeByteArray(imgRes.bytes, 0, imgRes.bytes.length);
                            if (bmp == null) throw new Exception("二维码图片解码失败");
                            QrChallenge ch = new QrChallenge();
                            ch.bitmap = bmp;
                            ch.uuid = uuid;
                            ch.enc = encVal;
                            ch.origin = origin;
                            ch.pageUrl = origin + path;
                            activeQr = ch;
                            return ch;
                        }
                    } catch (ChaoxingHttpClient.SecurityBlockException sb) {
                        recordBlock(sb);
                        throw sb;
                    } catch (Exception ignored) {}
                }
            }
            throw new Exception("未获取到学习通扫码参数，请改用「官方网页登录」。");
        } finally {
            busy = false;
        }
    }

    public QrPollResult pollQrLogin() throws Exception {
        QrChallenge ch = activeQr;
        if (ch == null) throw new Exception("二维码已失效，请重新生成。");
        if (busy) return new QrPollResult("waiting", "正在等待响应…");
        busy = true;
        try {
            String form = "enc=" + enc(ch.enc) + "&uuid=" + enc(ch.uuid);
            ChaoxingHttpClient.HttpResult out = http.request(ch.origin + "/getauthstatus", "POST", form,
                    ch.pageUrl, "application/json, text/javascript, */*; q=0.01", false, true);
            JSONObject payload = parseJsonp(out.body);
            JSONObject data = payload.optJSONObject("data") != null ? payload.optJSONObject("data") : payload;
            boolean ok = data.optBoolean("status", false) || "true".equalsIgnoreCase(data.optString("status"))
                    || payload.optBoolean("status", false) || "1".equals(data.optString("status"));
            String type = data.has("type") ? data.optString("type", "") : payload.optString("type", "");
            if (ok) {
                String ret = data.optString("url", payload.optString("url", ""));
                try { ret = java.net.URLDecoder.decode(ret, "UTF-8"); } catch (Exception ignored) {}
                String target = ret.startsWith("https://") ? ret : (ch.origin + "/" + ret.replaceFirst("^/", ""));
                if (!ChaoxingHttpClient.isTrustedHost(ChaoxingHttpClient.hostOf(target))) {
                    throw new Exception("登录回跳地址不受信任");
                }
                http.getText(target, ch.pageUrl);
                portalBase = ChaoxingHttpClient.hostOf(target).endsWith(".xuexitong.com") ? PORTAL_BASES[0] : PORTAL_BASES[1];
                connected = true;
                activeQr = null;
                return new QrPollResult("confirmed", "学习通账号已连接！");
            }
            if ("4".equals(type)) return new QrPollResult("scanned", "已扫码，请在学习通 App 中点确认登录。");
            if ("6".equals(type)) { activeQr = null; return new QrPollResult("cancelled", "扫码已取消。"); }
            if ("2".equals(type)) { activeQr = null; return new QrPollResult("expired", "二维码已过期，请刷新。"); }
            return new QrPollResult("waiting", "请使用学习通 App 扫一扫…");
        } finally {
            busy = false;
        }
    }

    // ==================== 2. AES Password Login ====================
    public String loginByPassword(String account, String password) throws Exception {
        String u = account != null ? account.trim() : "";
        if (u.isEmpty()) throw new Exception("请输入手机号或学习通账号");
        if (password == null || password.isEmpty()) throw new Exception("请输入密码");
        if (busy) throw new Exception("已有学习通请求正在执行，请稍候。");
        busy = true;
        disconnect();
        try {
            String lastErr = "";
            for (String origin : PASSPORT_ORIGINS) {
                String refer = origin.contains("xuexitong.com") ? PORTAL_BASES[0] : PORTAL_BASES[1];
                String loginUrl = origin + "/mlogin?fid=-1&newversion=true&refer=" + enc(refer);
                try {
                    String page = http.getText(loginUrl, refer).body;
                    String transfer = hiddenValue(page, "t");
                    if (transfer.isEmpty()) transfer = "true";
                    String hiddenRef = hiddenValue(page, "refer");
                    if (hiddenRef.isEmpty()) hiddenRef = enc(refer);
                    String fu = "true".equals(transfer) ? ChaoxingHttpClient.encryptField(u) : u;
                    String fp = "true".equals(transfer) ? ChaoxingHttpClient.encryptField(password) : password;
                    String form = "fid=-1&uname=" + enc(fu) + "&password=" + enc(fp)
                            + "&refer=" + enc(hiddenRef) + "&t=" + enc(transfer)
                            + "&doubleFactorLogin=0&forbidotherlogin=0&independentId=0&independentNameId=0";
                    ChaoxingHttpClient.HttpResult out = http.request(origin + "/fanyalogin", "POST", form,
                            loginUrl, "application/json, text/javascript, */*; q=0.01", false, true);
                    JSONObject payload = parseJsonp(out.body);
                    if (payload.optBoolean("status", false) || "true".equalsIgnoreCase(payload.optString("status"))) {
                        if (payload.optBoolean("containTwoFactorLogin", false)) {
                            throw new Exception("该账号已开启二次验证，请改用「官方网页登录」。");
                        }
                        String ret = payload.optString("url", "");
                        try { ret = java.net.URLDecoder.decode(ret, "UTF-8"); } catch (Exception ignored) {}
                        String target = ret.startsWith("https://") ? ret : (origin + "/" + ret.replaceFirst("^/", ""));
                        http.getText(target, loginUrl);
                        portalBase = ChaoxingHttpClient.hostOf(target).endsWith(".xuexitong.com") ? PORTAL_BASES[0] : PORTAL_BASES[1];
                        connected = true;
                        return "学习通账号已连接！";
                    }
                    String msg = payload.optString("msg2", payload.optString("msg", "")).trim();
                    if (msg.matches(".*(验证码|验证|滑块|人机).*")) {
                        throw new Exception("学习通要求滑块验证，请改用「官方网页登录」。");
                    }
                    lastErr = msg.isEmpty() ? "手机号或密码错误" : msg;
                    if (lastErr.matches(".*(账号|密码|用户名|冻结|锁定|频繁).*")) throw new Exception(lastErr);
                } catch (ChaoxingHttpClient.SecurityBlockException sb) {
                    recordBlock(sb);
                    throw sb;
                }
            }
            throw new Exception(lastErr.isEmpty() ? "登录失败，请改用官方网页登录。" : lastErr);
        } finally {
            busy = false;
        }
    }

    // ==================== 3. SMS Login ====================
    public String requestSmsCode(String phone) throws Exception {
        String u = phone != null ? phone.trim() : "";
        if (!u.matches("^\\d{11}$")) throw new Exception("请输入 11 位手机号");
        if (busy) throw new Exception("已有学习通请求正在执行，请稍候。");
        busy = true;
        disconnect();
        try {
            String origin = PASSPORT_ORIGINS[1];
            String loginUrl = origin + "/mlogin?fid=-1&newversion=true&refer=" + enc(PORTAL_BASES[1]) + "&loginType=2";
            http.getText(loginUrl, PORTAL_BASES[1]);
            String lim = http.request(origin + "/num/booleanCode?key=" + enc(u) + "&type=1", "POST", "", loginUrl, "*/*", false, true).body.trim();
            if ("alert".equals(lim)) throw new Exception("超出今日短信上限，请改用官方网页登录。");
            String sendUrl = origin + "/num/phonecode?phone=" + enc(u) + "&code=&type=1&needcode=true&countrycode=86&validate=&fid=-1";
            JSONObject payload = parseJsonp(http.request(sendUrl, "GET", "", loginUrl, "application/json, text/javascript, */*; q=0.01", false, true).body);
            if (payload.optBoolean("result", false) || "true".equalsIgnoreCase(payload.optString("result"))) {
                return "验证码已发送，请注意查收短信。";
            }
            String msg = payload.optString("msg", "");
            if (msg.matches(".*(验证串|验证|滑块).*")) {
                throw new Exception("学习通要求滑块安全验证，请改用「官方网页登录」。");
            }
            throw new Exception(msg.isEmpty() ? "短信发送失败，请重试。" : msg);
        } finally {
            busy = false;
        }
    }

    public String loginBySmsCode(String phone, String code) throws Exception {
        String u = phone != null ? phone.trim() : "";
        String c = code != null ? code.trim() : "";
        if (!u.matches("^\\d{11}$")) throw new Exception("请输入 11 位手机号");
        if (!c.matches("^\\d{6}$")) throw new Exception("请输入 6 位短信验证码");
        if (busy) throw new Exception("已有学习通请求正在执行，请稍候。");
        busy = true;
        disconnect();
        try {
            String origin = PASSPORT_ORIGINS[1];
            String loginUrl = origin + "/mlogin?fid=-1&newversion=true&refer=" + enc(PORTAL_BASES[1]) + "&loginType=2";
            String page = http.getText(loginUrl, PORTAL_BASES[1]).body;
            String hiddenRef = hiddenValue(page, "refer");
            if (hiddenRef.isEmpty()) hiddenRef = enc(PORTAL_BASES[1]);
            String encCode = ChaoxingHttpClient.encryptField(c);
            String form = "fid=-1&uname=" + enc(u) + "&verCode=" + enc(enc(encCode))
                    + "&refer=" + enc(hiddenRef) + "&doubleFactorLogin=0&independentNameId=0&countrycode=86";
            JSONObject payload = parseJsonp(http.request(origin + "/fanyaloginbycode", "POST", form,
                    loginUrl, "application/json, text/javascript, */*; q=0.01", false, true).body);
            if (!(payload.optBoolean("status", false) || "true".equalsIgnoreCase(payload.optString("status")))) {
                throw new Exception(payload.optString("msg2", payload.optString("msg", "短信验证码错误或已过期")));
            }
            String ret = payload.optString("url", "");
            try { ret = java.net.URLDecoder.decode(ret, "UTF-8"); } catch (Exception ignored) {}
            String target = ret.startsWith("https://") ? ret : (origin + "/" + ret.replaceFirst("^/", ""));
            http.getText(target, loginUrl);
            portalBase = ChaoxingHttpClient.hostOf(target).endsWith(".xuexitong.com") ? PORTAL_BASES[0] : PORTAL_BASES[1];
            connected = true;
            return "学习通账号已连接！";
        } finally {
            busy = false;
        }
    }

    // ==================== 4. Full Read-Only Sync ====================
    public SyncResult syncTasks(Map<String, RestRecord> prevRest, boolean forceDeep, ProgressCallback cb) throws Exception {
        if (!isConnected()) throw new Exception("请先连接学习通账号。");
        if (busy) throw new Exception("学习通正在同步中，请稍候。");

        SyncResult res = new SyncResult();
        if (prevRest != null) res.rest.putAll(prevRest);

        if (isCoolingDown()) {
            long rem = Math.max(1, (busyUntil - System.currentTimeMillis() + 59999L) / 60000L);
            res.blocked = true;
            res.errors.add("学习通处于限流冷静期，约 " + rem + " 分钟后再试或直接去完成安全验证。");
            return res;
        }

        busy = true;
        Set<String> seenIds = new HashSet<>();
        Set<String> seenExamTitles = new HashSet<>();
        try {
            notify(cb, "正在读取课程列表…");
            List<CourseInfo> courses;
            try {
                courses = fetchCourses();
            } catch (ChaoxingHttpClient.SecurityBlockException sb) {
                recordBlock(sb);
                res.blocked = true;
                res.errors.add(sb.getMessage());
                return res;
            } catch (ChaoxingHttpClient.AuthExpiredException ae) {
                connected = false;
                res.authExpired = true;
                res.errors.add(ae.getMessage());
                return res;
            }

            res.courseCount = courses.size();

            notify(cb, "正在读取收件箱通知…");
            try {
                res.notices = fetchNotices();
            } catch (ChaoxingHttpClient.SecurityBlockException sb) {
                recordBlock(sb);
                res.blocked = true;
                res.errors.add(sb.getMessage());
            } catch (Exception e) {
                res.errors.add("收件箱：" + e.getMessage());
            }

            long nowSec = System.currentTimeMillis() / 1000L;
            for (int i = 0; i < courses.size(); i++) {
                if (res.blocked || res.authExpired) break;
                CourseInfo c = courses.get(i);
                RestRecord prev = res.rest.containsKey(c.courseKey) ? res.rest.get(c.courseKey) : new RestRecord();
                if (!forceDeep && prev.cold && (nowSec - prev.lastAt) < 12L * 3600L) {
                    continue;
                }
                notify(cb, "正在同步 (" + (i + 1) + "/" + courses.size() + ") " + c.name);
                try {
                    CourseMeta meta = fetchCourseMeta(c);
                    int found = 0;
                    List<TaskItem> hw = fetchHomework(c, meta);
                    for (TaskItem t : hw) if (addUnique(res.tasks, seenIds, seenExamTitles, t)) found++;

                    if (!res.blocked) {
                        List<TaskItem> ex = fetchCourseExams(c, meta);
                        for (TaskItem t : ex) if (addUnique(res.tasks, seenIds, seenExamTitles, t)) found++;
                    }
                    if (!res.blocked) {
                        List<TaskItem> acts = fetchCourseActivities(c);
                        for (TaskItem t : acts) if (addUnique(res.tasks, seenIds, seenExamTitles, t)) found++;
                    }
                    if (!res.blocked) {
                        TaskItem chap = fetchChapter(c, meta.page);
                        if (chap != null && addUnique(res.tasks, seenIds, seenExamTitles, chap)) found++;
                    }

                    res.readCourses++;
                    res.scannedCourseKeys.add(c.courseKey);
                    RestRecord next = new RestRecord();
                    next.lastAt = nowSec;
                    next.emptyStreak = found == 0 ? (prev.emptyStreak + 1) : 0;
                    next.cold = next.emptyStreak >= 2;
                    res.rest.put(c.courseKey, next);

                    if (i < courses.size() - 1) {
                        try { Thread.sleep(COURSE_GAP_MS); } catch (InterruptedException ignored) {}
                    }
                } catch (ChaoxingHttpClient.SecurityBlockException sb) {
                    recordBlock(sb);
                    res.blocked = true;
                    res.errors.add(sb.getMessage());
                    break;
                } catch (ChaoxingHttpClient.AuthExpiredException ae) {
                    connected = false;
                    res.authExpired = true;
                    res.errors.add(ae.getMessage());
                    break;
                } catch (Exception e) {
                    res.errors.add(c.name + "：" + e.getMessage());
                }
            }

            if (!res.blocked && !res.authExpired) {
                notify(cb, "正在汇总全账号考试…");
                try {
                    for (TaskItem ex : fetchAccountExams()) {
                        String key = ex.title.trim().toLowerCase();
                        if (!seenExamTitles.contains(key)) {
                            addUnique(res.tasks, seenIds, seenExamTitles, ex);
                        }
                    }
                } catch (ChaoxingHttpClient.SecurityBlockException sb) {
                    recordBlock(sb);
                    res.blocked = true;
                    res.errors.add(sb.getMessage());
                } catch (Exception ignored) {}
            }

            harvestNoticeTasks(res.notices, res.tasks, seenIds, seenExamTitles);

            if (!res.blocked && !res.authExpired && res.errors.isEmpty()) {
                clearSecurityBlock();
            }
            res.complete = !res.blocked && !res.authExpired && res.errors.isEmpty() && !courses.isEmpty();
            return res;
        } finally {
            busy = false;
        }
    }

    private void recordBlock(ChaoxingHttpClient.SecurityBlockException sb) {
        if (sb.blockedUrl != null && !sb.blockedUrl.isEmpty()) lastBlockedUrl = sb.blockedUrl;
        else if (lastBlockedUrl.isEmpty()) lastBlockedUrl = "https://mooc1.chaoxing.com/visit/courses";
        if (sb.cooldown202) busyUntil = System.currentTimeMillis() + COOLDOWN_MS;
    }

    private boolean addUnique(List<TaskItem> list, Set<String> seenIds, Set<String> seenExamTitles, TaskItem t) {
        if (t == null || seenIds.contains(t.id)) return false;
        seenIds.add(t.id);
        if ("exam".equals(t.sourceKind) && t.title != null) {
            seenExamTitles.add(t.title.trim().toLowerCase());
        }
        list.add(t);
        return true;
    }

    // ==================== Parsers ====================
    private List<CourseInfo> fetchCourses() throws Exception {
        boolean sawAuth = false;
        for (String host : mirrorHosts("mooc1-api.chaoxing.com")) {
            String url = "https://" + host + "/mycourse/backclazzdata?view=json&rss=1";
            try {
                ChaoxingHttpClient.HttpResult out = http.request(url, "GET", "", COURSE_REF_URL,
                        "application/json, text/plain, */*", false, false);
                String raw = out.body.trim();
                if (raw.isEmpty()) continue;
                if (ChaoxingHttpClient.hostOf(out.finalUrl).startsWith("passport") || looksLikeLogin(raw)) {
                    sawAuth = true; continue;
                }
                if (raw.startsWith("{")) {
                    JSONObject obj = new JSONObject(raw);
                    if (isJsonLoggedOut(obj)) { sawAuth = true; continue; }
                    List<CourseInfo> cs = extractCoursesJson(obj);
                    if (!cs.isEmpty()) return cs;
                }
            } catch (ChaoxingHttpClient.SecurityBlockException sb) {
                throw sb;
            } catch (Exception ignored) {}
        }
        for (String host : mirrorHosts("mooc2-ans.chaoxing.com")) {
            String url = "https://" + host + "/mooc2-ans/visit/courselistdata?courseType=1&courseTeacherid=0&courseOrderBy=0";
            try {
                String page = http.getText(url, portalBase).body;
                if (looksLikeLogin(page)) { sawAuth = true; continue; }
                List<CourseInfo> cs = extractCoursesHtml(page);
                if (!cs.isEmpty()) return cs;
            } catch (ChaoxingHttpClient.SecurityBlockException sb) {
                throw sb;
            } catch (Exception ignored) {}
        }
        if (sawAuth) throw new ChaoxingHttpClient.AuthExpiredException("学习通登录态已失效，请重新登录。");
        throw new Exception("未读取到课程列表，请检查网络或重新登录。");
    }

    private List<CourseInfo> extractCoursesJson(JSONObject payload) {
        List<CourseInfo> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        JSONObject data = payload.optJSONObject("data");
        JSONArray arr = payload.optJSONArray("channelList");
        if (arr == null) arr = payload.optJSONArray("channels");
        if (arr == null && data != null) arr = data.optJSONArray("channelList");
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject ch = arr.optJSONObject(i);
            if (ch == null) continue;
            JSONObject src = ch.optJSONObject("content") != null ? ch.optJSONObject("content") : ch;
            JSONObject cw = src.optJSONObject("course");
            JSONObject course = cw;
            if (cw != null && cw.optJSONArray("data") != null && cw.optJSONArray("data").length() > 0) {
                course = cw.optJSONArray("data").optJSONObject(0);
            }
            if (course == null) course = new JSONObject();
            String cid = firstNonEmpty(course.optString("id"), src.optString("courseId"), src.optString("courseid"));
            String clz = firstNonEmpty(src.optString("id"), src.optString("classId"), src.optString("clazzid"), ch.optString("id"));
            String cpi = firstNonEmpty(src.optString("cpi"), ch.optString("cpi"), course.optString("cpi"));
            if (cid.isEmpty() || clz.isEmpty() || cpi.isEmpty()) continue;
            String key = cid + ":" + clz;
            if (!seen.add(key)) continue;
            CourseInfo ci = new CourseInfo();
            ci.courseid = cid; ci.clazzid = clz; ci.cpi = cpi; ci.courseKey = key;
            ci.name = htmlDecode(firstNonEmpty(course.optString("name"), src.optString("name"), src.optString("courseName"), "课程 " + cid));
            ci.schoolId = firstNonEmpty(course.optString("belongSchoolId"), src.optString("belongSchoolId"), src.optString("fid"));
            ci.semester = detectSemester(ci.name + " " + src.optString("termName") + " " + src.optString("schoolYear"));
            out.add(ci);
        }
        return out;
    }

    private List<CourseInfo> extractCoursesHtml(String page) {
        List<CourseInfo> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        String fid = hiddenValue(page, "fid");
        Matcher m = Pattern.compile("(?:href|data-href|data-url|onclick)\\s*=\\s*([\"'])([\\s\\S]*?)\\1", Pattern.CASE_INSENSITIVE).matcher(page);
        while (m.find()) {
            String link = htmlDecode(m.group(2)).replace("\\/", "/");
            String cid = queryVal(link, "courseid", "courseId");
            String clz = queryVal(link, "clazzid", "classId", "classid");
            String cpi = queryVal(link, "cpi", "courseCpi");
            if (!cid.matches("\\d{1,16}") || !clz.matches("\\d{1,16}") || cpi.isEmpty()) continue;
            String key = cid + ":" + clz;
            if (!seen.add(key)) continue;
            int idx = m.start();
            String snip = page.substring(Math.max(0, idx - 600), Math.min(page.length(), idx + 1500));
            Matcher nm = Pattern.compile("class=[\"'][^\"']*(?:course-name|courseName|course-title)[^\"']*[\"'][^>]*>([\\s\\S]*?)</", Pattern.CASE_INSENSITIVE).matcher(snip);
            CourseInfo ci = new CourseInfo();
            ci.courseid = cid; ci.clazzid = clz; ci.cpi = cpi; ci.courseKey = key;
            ci.name = nm.find() ? ChaoxingHttpClient.stripHtml(nm.group(1)) : ("课程 " + cid);
            ci.schoolId = firstNonEmpty(queryVal(snip, "fid", "belongSchoolId"), fid);
            ci.semester = detectSemester(ChaoxingHttpClient.stripHtml(snip));
            out.add(ci);
        }
        return out;
    }

    private static final class CourseMeta {
        String page, stuenc, workEnc, openc, referer;
    }

    private CourseMeta fetchCourseMeta(CourseInfo c) throws Exception {
        String url = COURSE_PAGE_URL + "?courseid=" + enc(c.courseid) + "&clazzid=" + enc(c.clazzid)
                + "&cpi=" + enc(c.cpi) + "&ismooc2=1&v=2";
        ChaoxingHttpClient.HttpResult out = http.getText(url, COURSE_REF_URL);
        if (ChaoxingHttpClient.hostOf(out.finalUrl).startsWith("passport") || looksLikeLogin(out.body)) {
            throw new ChaoxingHttpClient.AuthExpiredException("登录态已失效");
        }
        CourseMeta m = new CourseMeta();
        m.page = out.body;
        m.referer = out.finalUrl.isEmpty() ? url : out.finalUrl;
        Matcher sm = Pattern.compile("[?&]enc=([0-9a-fA-F]{32})").matcher(out.finalUrl);
        m.stuenc = sm.find() ? sm.group(1) : hiddenValue(out.body, "enc");
        m.workEnc = hiddenValue(out.body, "workEnc");
        if (m.workEnc.isEmpty()) {
            Matcher wm = Pattern.compile("id=[\"']workEnc[\"'][^>]*value=[\"']([0-9a-fA-F]{32})[\"']", Pattern.CASE_INSENSITIVE).matcher(out.body);
            if (wm.find()) m.workEnc = wm.group(1);
        }
        m.openc = hiddenValue(out.body, "openc");
        return m;
    }

    private List<TaskItem> fetchHomework(CourseInfo c, CourseMeta meta) throws Exception {
        List<TaskItem> items = new ArrayList<>();
        if (meta.workEnc.isEmpty() || meta.stuenc.isEmpty()) return items;
        String url = WORK_LIST_URL + "?courseId=" + enc(c.courseid) + "&classId=" + enc(c.clazzid)
                + "&cpi=" + enc(c.cpi) + "&ut=s&t=" + System.currentTimeMillis()
                + "&stuenc=" + enc(meta.stuenc) + "&enc=" + enc(meta.workEnc)
                + (meta.openc.isEmpty() ? "" : ("&openc=" + enc(meta.openc)));
        ChaoxingHttpClient.HttpResult out = http.getText(url, meta.referer);
        if (looksLikeLogin(out.body)) return items;
        Matcher liM = Pattern.compile("(?is)<li\\b[^>]*>.*?</li>").matcher(out.body);
        while (liM.find()) {
            String li = liM.group();
            if (!li.contains("goTask(this)") && !li.contains("aria-label=") && !li.contains("right-content")) continue;
            String[] ts = parseTitleStatusFromLi(li);
            if (ts[0].isEmpty()) continue;
            String detailUrl = extractAttr(li, "data");
            if (!detailUrl.isEmpty() && !detailUrl.startsWith("http")) {
                detailUrl = detailUrl.startsWith("/") ? ("https://mooc1.chaoxing.com" + detailUrl) : "";
            }
            String timeRaw = extractClassContent(li, "time");
            if (timeRaw.isEmpty()) timeRaw = ChaoxingHttpClient.stripHtml(li);
            String dueAt = parseChaoxingDue(timeRaw);
            boolean done = isWorkDone(ts[1]);
            items.add(makeTask(c, "homework", ts[0], ts[1], dueAt, "",
                    detailUrl.isEmpty() ? url : detailUrl, done, done ? 100 : 0,
                    "学习通状态：" + (ts[1].isEmpty() ? (done ? "已完成" : "未完成") : ts[1]),
                    detailUrl.isEmpty() ? ts[0] : detailUrl));
        }
        return items;
    }

    private List<TaskItem> fetchCourseExams(CourseInfo c, CourseMeta meta) throws Exception {
        List<TaskItem> items = new ArrayList<>();
        if (meta.stuenc.isEmpty()) return items;
        String url = EXAM_COURSE_LIST_URL + "?courseid=" + enc(c.courseid) + "&clazzid=" + enc(c.clazzid)
                + "&cpi=" + enc(c.cpi) + "&ut=s&t=" + System.currentTimeMillis() + "&stuenc=" + enc(meta.stuenc);
        ChaoxingHttpClient.HttpResult out = http.getText(url, meta.referer);
        if (looksLikeLogin(out.body)) return items;
        Matcher liM = Pattern.compile("(?is)<li\\b[^>]*>.*?</li>").matcher(out.body);
        while (liM.find()) {
            String li = liM.group();
            if (!li.contains("aria-label=") && !li.contains("overHidden2")) continue;
            String[] ts = parseTitleStatusFromLi(li);
            if (ts[0].isEmpty()) continue;
            String detailUrl = extractAttr(li, "data");
            if (!detailUrl.isEmpty() && !detailUrl.startsWith("http")) {
                detailUrl = detailUrl.startsWith("/") ? ("https://mooc1.chaoxing.com" + detailUrl) : "";
            }
            String timeRaw = extractClassContent(li, "time");
            if (timeRaw.isEmpty()) timeRaw = ChaoxingHttpClient.stripHtml(li);
            String dueAt = parseChaoxingDue(timeRaw);
            boolean done = isExamDone(ts[1]);
            items.add(makeTask(c, "exam", ts[0], ts[1], dueAt, "",
                    detailUrl.isEmpty() ? url : detailUrl, done, done ? 100 : 0,
                    "课程考试｜" + ts[1], detailUrl.isEmpty() ? ts[0] : detailUrl));
        }
        return items;
    }

    private List<TaskItem> fetchCourseActivities(CourseInfo c) throws Exception {
        List<TaskItem> items = new ArrayList<>();
        if (c.schoolId == null || c.schoolId.isEmpty()) return items;
        String url = ACTIVE_LIST_URL + "?fid=" + enc(c.schoolId) + "&courseId=" + enc(c.courseid)
                + "&classId=" + enc(c.clazzid) + "&showNotStartedActive=0&_=" + System.currentTimeMillis();
        ChaoxingHttpClient.HttpResult out = http.request(url, "GET", "", COURSE_PAGE_URL,
                "application/json, text/plain, */*", false, true);
        String raw = out.body.trim();
        if (!raw.startsWith("{")) return items;
        JSONObject obj = new JSONObject(raw);
        if (isJsonLoggedOut(obj) || obj.optInt("result", 0) != 1) return items;
        JSONObject data = obj.optJSONObject("data");
        JSONArray list = data != null ? data.optJSONArray("activeList") : null;
        if (list == null) return items;
        for (int i = 0; i < list.length(); i++) {
            JSONObject act = list.optJSONObject(i);
            if (act == null) continue;
            String title = firstNonEmpty(act.optString("nameOne"), act.optString("name"));
            if (title.isEmpty()) continue;
            String at = act.optString("activeType", "").replaceFirst("\\.0$", "");
            String kind = mapActiveType(at);
            if ("other".equals(kind)) continue;
            String statusText = act.optString("nameTwo", "").trim();
            String statusCode = act.optString("status", "");
            boolean ended = "2".equals(statusCode);
            boolean done = ended || ("quiz".equals(kind) && isWorkDone(statusText))
                    || ("sign".equals(kind) && (statusText.contains("已签") || statusText.contains("已参与")));
            if ("topic".equals(kind) && !ended) done = false;
            long endMs = normalizeEpochMs(act.optLong("endTime", 0));
            long startMs = normalizeEpochMs(act.optLong("startTime", 0));
            String dueAt = ("notice".equals(kind) || endMs <= 0) ? "" : DateUtils.toLocalIso(endMs);
            String startAt = startMs > 0 ? DateUtils.toLocalIso(startMs) : "";
            String showStatus = statusText.isEmpty() ? (ended ? "已结束" : "进行中") : statusText;
            items.add(makeTask(c, kind, htmlDecode(title), showStatus, dueAt, startAt,
                    "", done, done ? 100 : 0,
                    "sign".equals(kind) ? ("学习通签到（只读，不代签）｜" + showStatus) : ("学习通活动｜" + showStatus),
                    "active-" + firstNonEmpty(act.optString("id"), title)));
        }
        return items;
    }

    private TaskItem fetchChapter(CourseInfo c, String metaPage) throws Exception {
        String url = CHAPTER_URL + "?courseid=" + enc(c.courseid) + "&clazzid=" + enc(c.clazzid)
                + "&cpi=" + enc(c.cpi) + "&enc=" + enc(hiddenValue(metaPage, "enc"))
                + "&openc=" + enc(hiddenValue(metaPage, "openc")) + "&fromMiddle=1&ut=s&t=" + System.currentTimeMillis();
        String html = http.getText(url, COURSE_PAGE_URL).body;
        Matcher m = Pattern.compile("已完成任务点:\\s*<span[^>]*>\\s*(\\d+)\\s*</span>\\s*/\\s*(\\d+)", Pattern.CASE_INSENSITIVE).matcher(html);
        if (!m.find()) return null;
        int doneCnt = Integer.parseInt(m.group(1));
        int totalCnt = Integer.parseInt(m.group(2));
        int prog = totalCnt > 0 ? Math.round((doneCnt * 100f) / totalCnt) : 100;
        return makeTask(c, "chapter", "章节任务点（" + doneCnt + "/" + totalCnt + "）",
                "已完成 " + doneCnt + "/" + totalCnt + " 个任务点", "", "", url,
                prog >= 100, prog, "学习通章节任务进度汇总", "course-overview");
    }

    private List<TaskItem> fetchAccountExams() throws Exception {
        List<TaskItem> out = new ArrayList<>();
        String page = "", listUrl = "";
        for (String h : mirrorHosts("mooc1-api.chaoxing.com")) {
            String u = "https://" + h + "/exam-ans/exam/test/examcode/examlist";
            try {
                String cand = http.getText(u, portalBase).body;
                if (!looksLikeLogin(cand)) { page = cand; listUrl = u; break; }
            } catch (ChaoxingHttpClient.SecurityBlockException sb) {
                throw sb;
            } catch (Exception ignored) {}
        }
        if (page.isEmpty()) return out;
        CourseInfo examCourse = new CourseInfo();
        examCourse.name = "学习通考试"; examCourse.courseKey = "exam"; examCourse.semester = "";
        Matcher rm = Pattern.compile("(?is)<tr[^>]*class=[\"'][^\"']*dataTr[^\"']*[\"'][^>]*>(.*?)</tr>").matcher(page);
        while (rm.find()) {
            List<String> cells = new ArrayList<>();
            Matcher cm = Pattern.compile("(?is)<td[^>]*>(.*?)</td>").matcher(rm.group(1));
            while (cm.find()) cells.add(ChaoxingHttpClient.stripHtml(cm.group(1)));
            if (cells.size() >= 6 && !cells.get(1).isEmpty()) {
                String name = cells.get(1);
                String period = cells.get(2);
                String status = cells.size() > 5 && !cells.get(5).isEmpty() ? cells.get(5) : cells.get(4);
                boolean done = isExamDone(status);
                String dueAt = parseChaoxingDue(period);
                out.add(makeTask(examCourse, "exam", name, status, dueAt, "", listUrl, done, done ? 100 : 0,
                        "考试时间：" + period + "；状态：" + status, name + "|" + period));
            }
        }
        return out;
    }

    private List<NoticeItem> fetchNotices() throws Exception {
        List<NoticeItem> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        String lastValue = "";
        for (int p = 0; p < 2; p++) {
            String form = "type=0&notice_type=0&lastValue=" + enc(lastValue)
                    + "&sort=0&folderUUID=&kw=&startTime=&endTime=&gKw=&gName=&year=&tag=&fidsCode=&filterSenderPuids=&filterTags=";
            ChaoxingHttpClient.HttpResult res = http.request(NOTICE_LIST_URL, "POST", form,
                    NOTICE_REF_URL, "application/json, text/plain, */*", false, true);
            if (!res.body.trim().startsWith("{")) break;
            JSONObject obj = new JSONObject(res.body.trim());
            if (isJsonLoggedOut(obj)) break;
            JSONObject no = obj.optJSONObject("notices");
            JSONArray list = no != null ? no.optJSONArray("list") : obj.optJSONArray("list");
            if (list == null || list.length() == 0) break;
            for (int i = 0; i < list.length(); i++) {
                JSONObject it = list.optJSONObject(i);
                if (it == null) continue;
                NoticeItem n = new NoticeItem();
                n.id = firstNonEmpty(it.optString("id"), it.optString("noticeId"), it.optString("nid"));
                n.title = ChaoxingHttpClient.stripHtml(firstNonEmpty(it.optString("title"), it.optString("subject"), "学习通通知"));
                n.content = ChaoxingHttpClient.stripHtml(firstNonEmpty(it.optString("content"), it.optString("body")));
                if (n.content.length() > 360) n.content = n.content.substring(0, 360);
                n.sender = ChaoxingHttpClient.stripHtml(firstNonEmpty(it.optString("createrName"), it.optString("senderName"), "学习通"));
                long atMs = normalizeEpochMs(it.optLong("completeTime", it.optLong("createTime", it.optLong("sendTime", 0))));
                n.atSec = atMs > 0 ? (atMs / 1000L) : 0;
                n.url = extractNoticeUrl(it);
                n.unread = "0".equals(it.optString("isread", "1"));
                String k = !n.id.isEmpty() ? n.id : (n.title + "|" + n.atSec);
                if (seen.add(k)) out.add(n);
                if (out.size() >= 20) return out;
            }
            lastValue = no != null ? no.optString("lastGetId", "") : obj.optString("lastGetId", "");
            if (lastValue.isEmpty() || (no != null && no.optBoolean("lastPage", false))) break;
        }
        return out;
    }

    private void harvestNoticeTasks(List<NoticeItem> notices, List<TaskItem> tasks, Set<String> seenIds, Set<String> seenExamTitles) {
        Set<String> seenUrls = new HashSet<>();
        for (TaskItem t : tasks) {
            if (t.webUrl != null && !t.webUrl.isEmpty()) seenUrls.add(t.webUrl);
            if (t.sourceUrl != null && !t.sourceUrl.isEmpty()) seenUrls.add(t.sourceUrl);
        }
        CourseInfo mailCourse = new CourseInfo();
        mailCourse.name = "学习通消息"; mailCourse.courseKey = "mail"; mailCourse.semester = "";
        int added = 0;
        for (NoticeItem n : notices) {
            if (n.url == null || n.url.isEmpty() || seenUrls.contains(n.url)) continue;
            String low = n.url.toLowerCase();
            String kind = low.contains("exam") ? "exam" : (low.contains("work") ? "homework" : "");
            if (kind.isEmpty()) continue;
            seenUrls.add(n.url);
            String due = parseChaoxingDue(n.title + " " + n.content);
            TaskItem t = makeTask(mailCourse, kind, n.title, "待核对", due, "", n.url, false, 0,
                    n.content.isEmpty() ? "来自学习通收件箱" : n.content, n.url);
            if (addUnique(tasks, seenIds, seenExamTitles, t) && ++added >= 20) break;
        }
    }

    // ==================== Helpers ====================
    private TaskItem makeTask(CourseInfo c, String kind, String title, String status, String dueAt,
                              String startAt, String url, boolean done, int prog, String note, String seed) {
        TaskItem t = new TaskItem();
        t.id = stableId(kind, c.courseKey, seed);
        t.title = title;
        t.course = c.name;
        t.type = typeOfKind(kind);
        t.semester = c.semester != null ? c.semester : "";
        t.courseKey = c.courseKey != null ? c.courseKey : "";
        t.dueAt = dueAt != null ? dueAt : "";
        t.startAt = startAt != null ? startAt : "";
        t.progress = done ? 100 : prog;
        t.done = done;
        t.note = note != null ? note : "";
        t.source = "chaoxing";
        t.sourceKind = kind;
        t.sourceId = t.id;
        t.sourceStatus = status != null ? status : "";
        t.sourceUrl = url != null ? url : "";
        t.webUrl = t.sourceUrl;
        String now = DateUtils.nowIso();
        t.createdAt = now;
        t.updatedAt = now;
        return t;
    }

    private static String stableId(String kind, String courseKey, String seed) {
        String src = kind + "|" + courseKey + "|" + seed;
        int hash = 0x811c9dc5;
        for (int i = 0; i < src.length(); i++) {
            hash ^= src.charAt(i);
            hash *= 16777619;
        }
        return "cx-" + Long.toString(hash & 0xffffffffL, 36);
    }

    private static String typeOfKind(String k) {
        switch (k) {
            case "homework": return "作业";
            case "exam": return "考试";
            case "chapter": return "章节学习";
            case "quiz": return "练习";
            case "topic": return "讨论";
            case "sign": return "签到";
            case "notice": return "通知";
            default: return "其他";
        }
    }

    private static String mapActiveType(String at) {
        switch (at) {
            case "2": return "sign";
            case "4": case "14": case "42": return "quiz";
            case "5": return "topic";
            case "11": case "17": return "notice";
            default: return "other";
        }
    }

    private static boolean isWorkDone(String st) {
        if (st == null) return false;
        return st.contains("已完成") || st.contains("已提交") || st.contains("待批阅") || st.contains("已批阅") || st.matches(".*\\d+分.*");
    }

    private static boolean isExamDone(String st) {
        if (st == null) return false;
        return st.contains("已完成") || st.contains("已交卷") || st.contains("已批阅") || st.contains("待批阅") || st.contains("已结束");
    }

    private static String parseChaoxingDue(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String text = raw;
        for (String kw : new String[]{"结束时间", "截止时间", "结束", "截止", "至"}) {
            int at = text.indexOf(kw);
            if (at >= 0) { text = text.substring(at); break; }
        }
        Matcher full = Pattern.compile("(\\d{4})-(\\d{1,2})-(\\d{1,2})[\\sT]+(\\d{1,2}):(\\d{2})").matcher(text);
        if (full.find()) {
            return full.group(1) + "-" + DateUtils.pad2(Integer.parseInt(full.group(2))) + "-"
                    + DateUtils.pad2(Integer.parseInt(full.group(3))) + "T"
                    + DateUtils.pad2(Integer.parseInt(full.group(4))) + ":" + full.group(5) + ":00";
        }
        Matcher mmdd = Pattern.compile("(\\d{1,2})-(\\d{1,2})\\s+(\\d{1,2}):(\\d{2})").matcher(text);
        if (mmdd.find()) {
            int y = Calendar.getInstance().get(Calendar.YEAR);
            return y + "-" + DateUtils.pad2(Integer.parseInt(mmdd.group(1))) + "-"
                    + DateUtils.pad2(Integer.parseInt(mmdd.group(2))) + "T"
                    + DateUtils.pad2(Integer.parseInt(mmdd.group(3))) + ":" + mmdd.group(4) + ":00";
        }
        if (raw.contains("剩余")) {
            long min = 0;
            Matcher dm = Pattern.compile("(\\d+)\\s*天").matcher(raw);
            if (dm.find()) min += Long.parseLong(dm.group(1)) * 1440L;
            Matcher hm = Pattern.compile("(\\d+)\\s*小时").matcher(raw);
            if (hm.find()) min += Long.parseLong(hm.group(1)) * 60L;
            Matcher mm = Pattern.compile("(\\d+)\\s*分").matcher(raw);
            if (mm.find()) min += Long.parseLong(mm.group(1));
            if (min > 0) return DateUtils.toLocalIso(System.currentTimeMillis() + min * 60_000L);
        }
        return "";
    }

    private static String[] parseTitleStatusFromLi(String li) {
        String title = "", status = "";
        String aria = extractAttr(li, "aria-label");
        if (!aria.isEmpty()) {
            String dec = htmlDecode(aria).trim();
            int cut = dec.lastIndexOf(';');
            title = (cut >= 0 ? dec.substring(0, cut) : dec).trim();
            status = cut >= 0 ? dec.substring(cut + 1).trim() : "";
        }
        if (title.isEmpty()) title = extractClassContent(li, "overHidden2");
        if (status.isEmpty()) status = extractClassContent(li, "status");
        return new String[]{title, status};
    }

    private static String extractAttr(String html, String name) {
        Matcher m = Pattern.compile("\\b" + name + "\\s*=\\s*([\"'])(.*?)\\1", Pattern.CASE_INSENSITIVE).matcher(html);
        return m.find() ? m.group(2) : "";
    }

    private static String extractClassContent(String html, String cls) {
        Matcher m = Pattern.compile("(?is)<(?:div|p|span)\\s+class=[\"'][^\"']*" + cls + "[^\"']*[\"'][^>]*>(.*?)</(?:div|p|span)>").matcher(html);
        return m.find() ? ChaoxingHttpClient.stripHtml(m.group(1)) : "";
    }

    private static String extractNoticeUrl(JSONObject it) {
        String[] keys = {"url", "linkUrl", "link", "jumpUrl", "targetUrl", "href"};
        for (String k : keys) {
            String u = it.optString(k, "").trim();
            if (u.startsWith("https://") && ChaoxingHttpClient.isTrustedHost(ChaoxingHttpClient.hostOf(u))) return u;
            if (u.startsWith("http://") && ChaoxingHttpClient.isTrustedHost(ChaoxingHttpClient.hostOf(u))) return "https://" + u.substring(7);
        }
        String c = it.optString("content", "");
        Matcher hm = Pattern.compile("href\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(c);
        if (hm.find()) {
            String u = hm.group(1).trim();
            if (u.startsWith("http://")) u = "https://" + u.substring(7);
            if (u.startsWith("https://") && ChaoxingHttpClient.isTrustedHost(ChaoxingHttpClient.hostOf(u))) return u;
        }
        return "";
    }

    private static String hiddenValue(String html, String name) {
        if (html == null) return "";
        Matcher m1 = Pattern.compile("<input[^>]+(?:name|id)=[\"']" + name + "[\"'][^>]*value=[\"']([^\"']*)[\"']", Pattern.CASE_INSENSITIVE).matcher(html);
        if (m1.find()) return m1.group(1);
        Matcher m2 = Pattern.compile("<input[^>]+value=[\"']([^\"']*)[\"'][^>]*(?:name|id)=[\"']" + name + "[\"']", Pattern.CASE_INSENSITIVE).matcher(html);
        return m2.find() ? m2.group(1) : "";
    }

    private static String queryVal(String url, String... keys) {
        for (String k : keys) {
            Matcher m = Pattern.compile("[?&]" + k + "=([^&#\"'\\s]+)").matcher(url);
            if (m.find()) return m.group(1);
        }
        return "";
    }

    private static String detectSemester(String text) {
        if (text == null) return "";
        Matcher m = Pattern.compile("(20\\d{2})\\s*[-~至]\\s*(20\\d{2})\\s*学年\\s*(春|秋|第?一|第?二)?").matcher(text);
        if (m.find()) return m.group().replaceAll("\\s+", "");
        Matcher t = Pattern.compile("(20\\d{2})\\s*年?\\s*(春|秋)季?").matcher(text);
        return t.find() ? t.group().replaceAll("\\s+", "") : "";
    }

    private static boolean looksLikeLogin(String text) {
        if (text == null) return false;
        String t = text.trim();
        if (t.isEmpty() || t.startsWith("{") || t.startsWith("[")) return false;
        return ChaoxingHttpClient.LOGIN_PAGE_TEXT.matcher(ChaoxingHttpClient.stripHtml(t)).find();
    }

    private static boolean isJsonLoggedOut(JSONObject o) {
        if (o == null) return false;
        boolean bad = (o.has("status") && !o.optBoolean("status", true)) || o.optInt("result", 1) == 0;
        if (!bad) return false;
        String msg = firstNonEmpty(o.optString("msg"), o.optString("errorMsg"), o.optString("message"));
        return msg.contains("登录") || msg.toLowerCase().contains("login");
    }

    private static JSONObject parseJsonp(String raw) throws Exception {
        String s = raw != null ? raw.trim() : "";
        Matcher m = Pattern.compile("^[^(]+\\(([\\s\\S]*)\\);?$").matcher(s);
        if (m.matches()) s = m.group(1).trim();
        return new JSONObject(s);
    }

    private List<String> mirrorHosts(String host) {
        List<String> out = new ArrayList<>();
        out.add(host);
        if (host.endsWith(".chaoxing.com")) out.add(host.replace("chaoxing.com", "xuexitong.com"));
        if (portalBase.contains("xuexitong.com") && out.size() == 2) {
            String tmp = out.get(0); out.set(0, out.get(1)); out.set(1, tmp);
        }
        return out;
    }

    private static long normalizeEpochMs(long raw) {
        if (raw <= 0) return 0;
        return raw < 10_000_000_000L ? raw * 1000L : raw;
    }

    private static String htmlDecode(String s) {
        if (s == null) return "";
        return s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ").trim();
    }

    private static String firstNonEmpty(String... arr) {
        for (String s : arr) {
            if (s != null && !s.trim().isEmpty()) return s.trim();
        }
        return "";
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s != null ? s : "", StandardCharsets.UTF_8.name()); }
        catch (Exception e) { return s != null ? s : ""; }
    }

    private static void notify(ProgressCallback cb, String msg) {
        if (cb != null) cb.onProgress(msg);
    }
}
