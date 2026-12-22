package com.chadianwangle.v5.service;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import com.chadianwangle.v5.core.DateUtils;
import com.chadianwangle.v5.core.TaskLogic;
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
 *
 * v5.1 逆向校正（2026-12-22，按官网实测与 v4 引擎对齐）：
 *  - 作业列表 / 考试列表 / 章节接口路径修正为官网真实路由
 *  - 课堂活动类型映射补全（74/50/19/34/45/68/43/4/11/17/48）
 *  - 活动跳转链接（content.stuUrl / activePagePath / 讨论 uuid）
 *  - 收件箱通知正文事实提取（课程/作业名/起止时间/成绩）与邮件任务核对
 *  - 作业/考试详情页状态与成绩补读（enrichLinkedTasks）
 *  - 冷课休眠状态机（resting / cold / warm）与 3 次连续鉴权失败在线探针
 *  - 安全验证：9010/滑块精确识别、被拦截 URL 直达官方验证页、POST-only 接口白名单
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
    private static final String WORK_LIST_URL = "https://mooc1.chaoxing.com/mooc2/work/list";
    private static final String EXAM_COURSE_LIST_URL = "https://mooc1.chaoxing.com/exam-ans/mooc2/exam/exam-list";
    private static final String ACTIVE_LIST_URL = "https://mobilelearn.chaoxing.com/v2/apis/active/student/activelist";
    private static final String CHAPTER_URL = "https://mooc2-ans.chaoxing.com/mooc2-ans/mycourse/studentcourse";
    private static final String NOTICE_LIST_URL = "https://notice.chaoxing.com/pc/notice/getNoticeList";
    private static final String NOTICE_REF_URL = "https://notice.chaoxing.com/pc/notice/index";
    private static final String DISCUSS_INFO_URL = "https://mobilelearn.chaoxing.com/v2/apis/discuss/getTopicDiscussInfo";
    private static final String EXAM_LIST_FALLBACK_URL = "https://mooc1-api.chaoxing.com/exam-ans/exam/test/examcode/examlist";

    private static final long COOLDOWN_MS = 15L * 60_000L;
    private static final long COURSE_GAP_MS = 1800L;
    private static final long COURSE_JITTER_MS = 600L;
    private static final long REACH_CACHE_MS = 20_000L;
    private static final int AUTH_STREAK_LIMIT = 3;
    private static final int MAX_DETAIL_LOOKUPS_PER_COURSE = 6;
    private static final int DISCUSS_LOOKUP_LIMIT = 8;
    private static final int NOTICE_PAGE_LIMIT = 20;

    private static final int REST_STREAK = 3;
    private static final long REST_SPAN_SEC = 7L * 86400L;
    private static final long COLD_DAY_SEC = 90L * 86400L;
    private static final long COLD_NO_WHITE_SEC = 150L * 86400L;
    private static final long ACT_PROBE_GAP_SEC = 7L * 86400L;
    private static final long WARM_ACT_SEC = 30L * 86400L;
    private static final long MAIL_LIVE_SEC = 45L * 86400L;

    private static final Pattern POST_ONLY_RE = Pattern.compile(
            "(?i)/(getNoticeList|getauthstatus|fanyalogin|fanyaloginbycode|booleanCode|isPhoneExist)(?:$|[?&])");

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
        public int skippedCourses = 0;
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
    private long reachCachedAt = 0L;
    private Boolean reachCachedVal = null;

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
        reachCachedAt = 0L;
        reachCachedVal = null;
        clearSecurityBlock();
    }

    public void abandonQr() {
        activeQr = null;
    }

    /**
     * Resolve an interactive HTML Chaoxing URL for the in-app WebView security verification screen.
     * Loads the EXACT blocked URL so the official 【9010】 captcha page renders; only substitutes
     * pure POST-only endpoints that cannot respond to GET.
     */
    public String getVerifyTargetUrl() {
        String raw = lastBlockedUrl != null ? lastBlockedUrl.trim() : "";
        boolean postOnly = POST_ONLY_RE.matcher(raw).find();
        if (raw.startsWith("https://") && ChaoxingHttpClient.isTrustedHost(ChaoxingHttpClient.hostOf(raw)) && !postOnly) {
            return raw;
        }
        String h = ChaoxingHttpClient.hostOf(raw);
        if (h.startsWith("notice.")) {
            return h.endsWith(".xuexitong.com")
                    ? "https://notice.xuexitong.com/pc/notice/index"
                    : "https://notice.chaoxing.com/pc/notice/index";
        }
        if (h.contains("xuexitong.com") || portalBase.contains("xuexitong.com")) {
            return "https://mooc1.xuexitong.com/visit/courses";
        }
        return "https://mooc1.chaoxing.com/visit/courses";
    }

    // ==================== 0. Three-state Online Probe ====================
    /** true = 已登录；false = 未登录；null = 无法判定（网络/风控）。 */
    private Boolean probeOnline(boolean bypassCache) {
        if (!bypassCache && reachCachedAt > 0 && System.currentTimeMillis() - reachCachedAt < REACH_CACHE_MS) {
            return reachCachedVal;
        }
        Boolean result;
        try {
            String form = "type=0&notice_type=0&lastValue=&sort=0&folderUUID=&kw=&startTime=&endTime=&gKw=&gName=&year=&tag=&fidsCode=&filterSenderPuids=&filterTags=";
            ChaoxingHttpClient.HttpResult r = http.request(NOTICE_LIST_URL, "POST", form,
                    NOTICE_REF_URL, "application/json, text/plain, */*", false, true);
            String host = ChaoxingHttpClient.hostOf(r.finalUrl);
            String trimmed = r.body.trim();
            if (host.startsWith("passport") || trimmed.isEmpty() || looksLikeLogin(trimmed)) {
                result = Boolean.FALSE;
            } else if (trimmed.startsWith("{")) {
                JSONObject obj = new JSONObject(trimmed);
                result = isJsonLoggedOut(obj) ? Boolean.FALSE : Boolean.TRUE;
            } else {
                result = null;
            }
        } catch (ChaoxingHttpClient.SecurityBlockException sb) {
            result = null;
        } catch (ChaoxingHttpClient.AuthExpiredException ae) {
            result = Boolean.FALSE;
        } catch (Exception e) {
            result = null;
        }
        reachCachedAt = System.currentTimeMillis();
        reachCachedVal = result;
        return result;
    }

    public boolean adoptWebViewSession() {
        clearSecurityBlock();
        reachCachedAt = 0L;
        reachCachedVal = null;
        if (!ChaoxingHttpClient.hasAuthCookies()) {
            connected = false;
            return false;
        }
        Boolean online = probeOnline(true);
        if (Boolean.TRUE.equals(online)) {
            connected = true;
            return true;
        }
        if (online == null) {
            // 无法判定（风控/网络）：保留 Cookie 并乐观标记，交由后续同步复核
            connected = true;
            return true;
        }
        connected = false;
        return false;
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
                        if (uuid.isEmpty() || encVal.isEmpty()) continue;
                        String qrUrl = origin + "/createqr?uuid=" + enc(uuid) + "&fid=-1";
                        ChaoxingHttpClient.HttpResult imgRes = http.request(qrUrl, "GET", "",
                                origin + path, "image/avif,image/webp,image/png,image/*,*/*;q=0.8", true, false);
                        if (imgRes.bytes == null || imgRes.bytes.length < 100
                                || !(imgRes.contentType.toLowerCase().contains("image/"))) {
                            throw new Exception("学习通二维码接口返回的不是图片，可能要求安全验证，请稍后重试或改用「官方网页登录」。");
                        }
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
                    if (looksLikeSecurityBlock(page)) {
                        throw new Exception("学习通要求安全验证或限制访问，已停止自动请求。请改用「官方网页登录」完成验证。");
                    }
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
                        if (!ChaoxingHttpClient.isTrustedHost(ChaoxingHttpClient.hostOf(target))) {
                            throw new Exception("登录回跳地址不属于学习通域名，已阻止登录。");
                        }
                        http.getText(target, loginUrl);
                        portalBase = ChaoxingHttpClient.hostOf(target).endsWith(".xuexitong.com") ? PORTAL_BASES[0] : PORTAL_BASES[1];
                        String portalPage = http.getText(portalBase, target).body;
                        if (looksLikeLogin(portalPage)) {
                            throw new Exception("学习通已接受登录请求，但门户没有建立有效登录态，请改用官方登录页。");
                        }
                        connected = true;
                        return "学习通账号已连接！";
                    }
                    String msg = payload.optString("msg2", payload.optString("msg", "")).trim();
                    if ("密码错误".equals(msg) || "用户名或密码错误".equals(msg)) msg = "手机号或密码错误";
                    if (msg.matches(".*(验证码|验证|滑块|人机).*")) {
                        throw new Exception("学习通要求滑块验证，请改用「官方网页登录」。");
                    }
                    lastErr = msg.isEmpty() ? "手机号或密码错误" : msg;
                    if (lastErr.matches(".*(账号|密码|用户名|冻结|锁定|禁用|频繁).*")) throw new Exception(lastErr);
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
            String loginPage = http.getText(loginUrl, PORTAL_BASES[1]).body;
            if (looksLikeSecurityBlock(loginPage)) {
                throw new Exception("学习通要求安全验证或限制访问，请改用「官方网页登录」完成验证。");
            }
            String lim = http.request(origin + "/num/booleanCode?key=" + enc(u) + "&type=1", "POST", "", loginUrl, "*/*", false, true).body.trim();
            if ("alert".equals(lim)) throw new Exception("超出今日短信上限，请改用官方网页登录。");
            if (looksLikeSecurityBlock(lim)) throw new Exception("学习通要求安全验证或限制访问，请改用「官方网页登录」。");
            try {
                String exist = http.request(origin + "/isPhoneExist?phone=" + enc(u), "POST", "", loginUrl, "*/*", false, true).body.trim();
                if ("false".equalsIgnoreCase(exist)) {
                    throw new Exception("该手机号尚未注册学习通，请先注册或改用其他登录方式。");
                }
            } catch (Exception e) {
                if (e.getMessage() != null && e.getMessage().contains("尚未注册")) throw e;
            }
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
            if (looksLikeSecurityBlock(page)) {
                throw new Exception("学习通要求安全验证或限制访问，请改用「官方网页登录」完成验证。");
            }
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
            if (payload.optBoolean("containTwoFactorLogin", false)) {
                throw new Exception("该账号已开启二次验证，请改用「官方网页登录」。");
            }
            String ret = payload.optString("url", "");
            try { ret = java.net.URLDecoder.decode(ret, "UTF-8"); } catch (Exception ignored) {}
            String target = ret.startsWith("https://") ? ret : (origin + "/" + ret.replaceFirst("^/", ""));
            if (!ChaoxingHttpClient.isTrustedHost(ChaoxingHttpClient.hostOf(target))) {
                throw new Exception("登录回跳地址不属于学习通域名，已阻止登录。");
            }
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
        if (prevRest != null) {
            for (Map.Entry<String, RestRecord> e : prevRest.entrySet()) {
                res.rest.put(e.getKey(), e.getValue().copy());
            }
        }

        if (isCoolingDown()) {
            long rem = Math.max(1, (busyUntil - System.currentTimeMillis() + 59999L) / 60000L);
            res.blocked = true;
            res.errors.add("学习通处于限流冷静期，约 " + rem + " 分钟后再试或直接去完成安全验证。");
            return res;
        }

        busy = true;
        Set<String> seenIds = new HashSet<>();
        Set<String> seenExamTitles = new HashSet<>();
        int[] discussBudget = {0};
        int consecutiveAuthFails = 0;
        String blockedMsg = "";
        long nowSec = System.currentTimeMillis() / 1000L;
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
                blockedMsg = sb.getMessage();
                res.errors.add(sb.getMessage());
            } catch (Exception e) {
                res.errors.add("收件箱：" + e.getMessage());
            }

            for (int i = 0; i < courses.size(); i++) {
                if (res.blocked || res.authExpired) break;
                CourseInfo c = courses.get(i);
                RestRecord prev = res.rest.containsKey(c.courseKey) ? res.rest.get(c.courseKey) : new RestRecord();
                boolean mailOk = mailAlive(res.notices, c.courseid, c.name, nowSec);
                boolean tierAct = !forceDeep && prev.cold && !mailOk;
                if (tierAct && prev.act && nowSec - prev.lastAt < ACT_PROBE_GAP_SEC) {
                    res.skippedCourses++;
                    continue;
                }
                notify(cb, "正在同步 (" + (i + 1) + "/" + courses.size() + ") " + c.name);

                if (tierAct) {
                    boolean actOk = true;
                    int actCount = 0;
                    long newestSec = 0;
                    try {
                        List<TaskItem> acts = fetchCourseActivities(c, discussBudget);
                        consecutiveAuthFails = 0;
                        actCount = acts.size();
                        for (TaskItem a : acts) {
                            if (addUnique(res.tasks, seenIds, seenExamTitles, a)) {
                                long t = taskTimeSec(a);
                                if (t > newestSec) newestSec = t;
                            }
                        }
                    } catch (ChaoxingHttpClient.SecurityBlockException sb) {
                        recordBlock(sb);
                        res.blocked = true;
                        blockedMsg = sb.getMessage();
                        res.errors.add(sb.getMessage());
                        break;
                    } catch (ChaoxingHttpClient.AuthExpiredException ae) {
                        consecutiveAuthFails++;
                        res.errors.add(c.name + " 活动：" + ae.getMessage());
                        if (consecutiveAuthFails >= AUTH_STREAK_LIMIT) {
                            Boolean alive = probeOnline(true);
                            if (Boolean.FALSE.equals(alive)) {
                                connected = false;
                                res.authExpired = true;
                                res.errors.add(0, "经在线核验，学习通登录态已失效，请重新连接。");
                                break;
                            }
                            consecutiveAuthFails = 0;
                        }
                        continue;
                    } catch (Exception e) {
                        actOk = false;
                        res.errors.add(c.name + " 活动：" + shortMsg(e));
                    }
                    RestRecord nr = restNext(prev, actOk, actOk && actCount == 0, nowSec, newestSec);
                    nr.act = true;
                    nr.cold = prev.cold;
                    res.rest.put(c.courseKey, nr);
                    gap(i, courses.size());
                    continue;
                }

                CourseMeta meta;
                try {
                    meta = fetchCourseMeta(c);
                    consecutiveAuthFails = 0;
                } catch (ChaoxingHttpClient.SecurityBlockException sb) {
                    recordBlock(sb);
                    res.blocked = true;
                    blockedMsg = sb.getMessage();
                    res.errors.add(sb.getMessage());
                    break;
                } catch (ChaoxingHttpClient.AuthExpiredException ae) {
                    consecutiveAuthFails++;
                    res.errors.add(c.name + "：" + ae.getMessage());
                    if (consecutiveAuthFails >= AUTH_STREAK_LIMIT) {
                        Boolean alive = probeOnline(true);
                        if (Boolean.FALSE.equals(alive)) {
                            connected = false;
                            res.authExpired = true;
                            res.errors.add(0, "经在线核验，学习通登录态已失效，请重新连接。");
                            break;
                        }
                        consecutiveAuthFails = 0;
                    }
                    continue;
                } catch (Exception e) {
                    res.errors.add(c.name + "：" + shortMsg(e));
                    continue;
                }

                boolean hwOk = true, exOk = true, actOk = true, chOk = true;
                int hwCnt = 0, exCnt = 0, actCnt = 0;
                long newestSec = 0;
                try {
                    List<TaskItem> hws = fetchHomework(c, meta);
                    hwCnt = hws.size();
                    for (TaskItem t : hws) {
                        if (addUnique(res.tasks, seenIds, seenExamTitles, t)) {
                            long ts = taskTimeSec(t);
                            if (ts > newestSec) newestSec = ts;
                        }
                    }
                } catch (ChaoxingHttpClient.SecurityBlockException sb) {
                    recordBlock(sb);
                    res.blocked = true;
                    blockedMsg = sb.getMessage();
                    res.errors.add(sb.getMessage());
                    break;
                } catch (Exception e) {
                    hwOk = false;
                    res.errors.add(c.name + "作业：" + shortMsg(e));
                }

                if (!res.blocked) {
                    try {
                        List<TaskItem> exs = fetchCourseExams(c, meta);
                        exCnt = exs.size();
                        for (TaskItem t : exs) {
                            if (addUnique(res.tasks, seenIds, seenExamTitles, t)) {
                                long ts = taskTimeSec(t);
                                if (ts > newestSec) newestSec = ts;
                            }
                        }
                    } catch (ChaoxingHttpClient.SecurityBlockException sb) {
                        recordBlock(sb);
                        res.blocked = true;
                        blockedMsg = sb.getMessage();
                        res.errors.add(sb.getMessage());
                        break;
                    } catch (Exception e) {
                        exOk = false;
                        res.errors.add(c.name + "考试：" + shortMsg(e));
                    }
                }
                if (!res.blocked) {
                    try {
                        List<TaskItem> acts = fetchCourseActivities(c, discussBudget);
                        actCnt = acts.size();
                        for (TaskItem t : acts) {
                            if (addUnique(res.tasks, seenIds, seenExamTitles, t)) {
                                long ts = taskTimeSec(t);
                                if (ts > newestSec) newestSec = ts;
                            }
                        }
                    } catch (ChaoxingHttpClient.SecurityBlockException sb) {
                        recordBlock(sb);
                        res.blocked = true;
                        blockedMsg = sb.getMessage();
                        res.errors.add(sb.getMessage());
                        break;
                    } catch (Exception e) {
                        actOk = false;
                        res.errors.add(c.name + "活动：" + shortMsg(e));
                    }
                }
                if (!res.blocked) {
                    try {
                        TaskItem chap = fetchChapter(c, meta.page);
                        if (chap != null) addUnique(res.tasks, seenIds, seenExamTitles, chap);
                    } catch (ChaoxingHttpClient.SecurityBlockException sb) {
                        recordBlock(sb);
                        res.blocked = true;
                        blockedMsg = sb.getMessage();
                        res.errors.add(sb.getMessage());
                        break;
                    } catch (Exception e) {
                        chOk = false;
                        res.errors.add(c.name + "章节：" + shortMsg(e));
                    }
                }

                boolean okAll = hwOk && exOk && actOk && chOk;
                if (okAll) {
                    res.readCourses++;
                    res.scannedCourseKeys.add(c.courseKey);
                }
                res.rest.put(c.courseKey, restNext(prev, okAll,
                        okAll && hwCnt == 0 && exCnt == 0 && actCnt == 0, nowSec, newestSec));

                gap(i, courses.size());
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
                    blockedMsg = sb.getMessage();
                    res.errors.add(sb.getMessage());
                } catch (Exception e) {
                    res.errors.add("考试汇总：" + shortMsg(e));
                }
            }

            List<TaskItem> harvested = harvestNoticeTasks(res.notices, res.tasks);
            for (TaskItem t : harvested) addUnique(res.tasks, seenIds, seenExamTitles, t);

            if (!res.blocked && !res.authExpired) {
                notify(cb, "正在核对任务状态与成绩…");
                try {
                    enrichLinkedTasks(res.tasks);
                } catch (ChaoxingHttpClient.SecurityBlockException sb) {
                    recordBlock(sb);
                    res.blocked = true;
                    blockedMsg = sb.getMessage();
                    res.errors.add(sb.getMessage());
                } catch (Exception ignored) {}
            }

            if (res.blocked) {
                res.errors.add(0, (blockedMsg.isEmpty() ? "学习通要求安全验证" : blockedMsg)
                        + "（已保留已读取的 " + res.tasks.size() + " 条任务）");
            } else if (!res.authExpired && res.errors.isEmpty()) {
                clearSecurityBlock();
            }
            res.complete = !res.blocked && !res.authExpired && res.errors.isEmpty() && !courses.isEmpty();
            return res;
        } finally {
            busy = false;
        }
    }

    private void gap(int index, int total) {
        if (index < total - 1) {
            try { Thread.sleep(COURSE_GAP_MS + (long) (Math.random() * COURSE_JITTER_MS)); }
            catch (InterruptedException ignored) {}
        }
    }

    private static long taskTimeSec(TaskItem t) {
        long ms = DateUtils.parseDueMs(t.dueAt);
        if (ms <= 0) ms = DateUtils.parseDueMs(t.startAt);
        return ms > 0 ? ms / 1000L : 0;
    }

    private static String shortMsg(Exception e) {
        String m = e.getMessage();
        if (m == null) m = "读取失败";
        return m.length() > 80 ? m.substring(0, 80) : m;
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

    // ==================== 冷课休眠状态机 ====================
    private static RestRecord restNext(RestRecord prev, boolean okAll, boolean isEmpty, long nowSec, long newestSec) {
        RestRecord st = prev != null ? prev.copy() : new RestRecord();
        if (!okAll) return st;
        if (isEmpty) {
            int streak = st.streak + 1;
            long since = st.since > 0 ? st.since : nowSec;
            st.streak = streak;
            st.since = since;
            st.lastAt = nowSec;
            st.newest = 0;
            st.cold = false;
            st.resting = streak >= REST_STREAK && nowSec - since >= REST_SPAN_SEC;
            return st;
        }
        if (newestSec > 0 && nowSec - newestSec >= COLD_DAY_SEC) {
            st.streak = st.streak + 1;
            st.since = st.since > 0 ? st.since : nowSec;
            st.lastAt = nowSec;
            st.newest = newestSec;
            st.cold = (nowSec - newestSec) >= COLD_NO_WHITE_SEC;
            st.resting = true;
            return st;
        }
        st.streak = 0;
        st.since = nowSec;
        st.lastAt = nowSec;
        st.newest = newestSec;
        st.cold = false;
        if (newestSec > 0 && nowSec - newestSec < WARM_ACT_SEC) st.warm = nowSec;
        st.act = false;
        st.resting = false;
        return st;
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
                    sawAuth = true;
                    continue;
                }
                if (raw.length() <= 2000 && !raw.startsWith("{") && !raw.startsWith("[")) {
                    String followed = followScriptRedirect(url, raw);
                    if (!followed.isEmpty()) raw = followed.trim();
                }
                if (raw.startsWith("{")) {
                    JSONObject obj = new JSONObject(raw);
                    if (isJsonLoggedOut(obj)) { sawAuth = true; continue; }
                    List<CourseInfo> cs = extractCoursesJson(obj);
                    if (!cs.isEmpty()) return cs;
                } else {
                    List<CourseInfo> cs = extractCoursesHtml(raw);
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
                if (page.length() <= 2000 && !page.contains("courseid") && !page.contains("courseId")) {
                    String followed = followScriptRedirect(url, page);
                    if (!followed.isEmpty()) page = followed;
                }
                if (looksLikeLogin(page)) { sawAuth = true; continue; }
                List<CourseInfo> cs = extractCoursesHtml(page);
                if (!cs.isEmpty()) return cs;
            } catch (ChaoxingHttpClient.SecurityBlockException sb) {
                throw sb;
            } catch (Exception ignored) {}
        }
        if (sawAuth) {
            Boolean alive = probeOnline(true);
            if (Boolean.FALSE.equals(alive)) {
                throw new ChaoxingHttpClient.AuthExpiredException("学习通登录态已失效，请重新登录。");
            }
        }
        throw new Exception("未读取到课程列表，请检查网络或重新登录。");
    }

    private String followScriptRedirect(String baseUrl, String raw) {
        if (raw == null || raw.isEmpty() || raw.length() > 2000) return "";
        String target = "";
        Matcher m = Pattern.compile("location(?:\\.href)?\\s*=\\s*[\"']([^\"']+)[\"']|location\\.replace\\(\\s*[\"']([^\"']+)[\"']\\s*\\)", Pattern.CASE_INSENSITIVE).matcher(raw);
        if (m.find()) target = m.group(1) != null ? m.group(1) : m.group(2);
        if (target.isEmpty()) {
            Matcher rm = Pattern.compile("http-equiv\\s*=\\s*[\"']refresh[\"'][^>]*content\\s*=\\s*[\"'][^\"']*url=([^\"'\\s>]+)", Pattern.CASE_INSENSITIVE).matcher(raw);
            if (rm.find()) target = rm.group(1);
        }
        target = htmlDecode(target);
        if (target.isEmpty()) return "";
        try {
            if (target.startsWith("//")) target = "https:" + target;
            else if (target.startsWith("/")) target = "https://" + ChaoxingHttpClient.hostOf(baseUrl) + target;
            else if (!target.startsWith("http")) target = new java.net.URL(new java.net.URL(baseUrl), target).toString();
            if (target.startsWith("http://")) target = "https://" + target.substring(7);
            if (!ChaoxingHttpClient.isTrustedHost(ChaoxingHttpClient.hostOf(target))) return "";
            return http.getText(target, baseUrl).body;
        } catch (ChaoxingHttpClient.SecurityBlockException sb) {
            recordBlock(sb);
            return "";
        } catch (Exception e) {
            return "";
        }
    }

    private List<CourseInfo> extractCoursesJson(JSONObject payload) {
        List<CourseInfo> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        JSONObject data = payload.optJSONObject("data");
        JSONArray arr = payload.optJSONArray("channelList");
        if (arr == null) arr = payload.optJSONArray("channels");
        if (arr == null && data != null) arr = data.optJSONArray("channelList");
        if (arr == null && data != null) arr = data.optJSONArray("channels");
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject ch = arr.optJSONObject(i);
            if (ch == null) continue;
            JSONObject src = ch.optJSONObject("content") != null && ch.optJSONObject("content").length() > 0
                    ? ch.optJSONObject("content") : ch;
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
        Matcher m = Pattern.compile("(?:href|data-href|data-url|data-course-url|onclick)\\s*=\\s*([\"'])([\\s\\S]*?)\\1", Pattern.CASE_INSENSITIVE).matcher(page);
        while (m.find()) {
            String link = htmlDecode(m.group(2)).replace("\\/", "/");
            try { link = java.net.URLDecoder.decode(link, "UTF-8"); } catch (Exception ignored) {}
            String cid = queryVal(link, "courseid", "courseId", "course_id");
            String clz = queryVal(link, "clazzid", "classId", "classid", "clazzId", "class_id");
            String cpi = queryVal(link, "cpi", "courseCpi", "course_cpi");
            if (!cid.matches("\\d{1,16}") || !clz.matches("\\d{1,16}") || cpi.isEmpty()) continue;
            String key = cid + ":" + clz;
            if (!seen.add(key)) continue;
            int idx = m.start();
            String snip = page.substring(Math.max(0, idx - 900), Math.min(page.length(), idx + 2600));
            CourseInfo ci = new CourseInfo();
            ci.courseid = cid; ci.clazzid = clz; ci.cpi = cpi; ci.courseKey = key;
            ci.name = courseNameFromHtml(page, idx);
            ci.schoolId = firstNonEmpty(queryVal(snip, "fid", "belongSchoolId", "schoolId"), fid);
            ci.semester = detectSemester(ChaoxingHttpClient.stripHtml(snip));
            out.add(ci);
        }
        // 兜底：页面内嵌 JSON / script 数据
        Matcher objM = Pattern.compile("\\{[^{}]{0,1500}?\\}").matcher(page);
        while (objM.find()) {
            String chunk = objM.group();
            if (!chunk.toLowerCase().contains("courseid") || !chunk.toLowerCase().contains("clazzid")) continue;
            String cid = fieldOf(chunk, "courseid", "courseId", "course_id");
            String clz = fieldOf(chunk, "clazzid", "classId", "classid", "class_id");
            String cpi = fieldOf(chunk, "cpi", "courseCpi", "course_cpi");
            if (!cid.matches("\\d{1,16}") || !clz.matches("\\d{1,16}") || cpi.isEmpty()) continue;
            String key = cid + ":" + clz;
            if (!seen.add(key)) continue;
            CourseInfo ci = new CourseInfo();
            ci.courseid = cid; ci.clazzid = clz; ci.cpi = cpi; ci.courseKey = key;
            String name = fieldOf(chunk, "name", "courseName", "course_name", "title");
            ci.name = name.isEmpty() ? ("课程 " + cid) : htmlDecode(name);
            ci.schoolId = firstNonEmpty(fieldOf(chunk, "belongSchoolId", "schoolId", "fid"), fid);
            ci.semester = detectSemester(chunk);
            out.add(ci);
        }
        return out;
    }

    private static String courseNameFromHtml(String page, int anchorIndex) {
        Matcher nm = Pattern.compile("<(p|span|div|h1|h2|h3|h4|a)\\b[^>]*class\\s*=\\s*[\"'][^\"']*(?:course-name|courseName|course_name|course-title|courseTitle)[^\"']*[\"'][^>]*>([\\s\\S]*?)</\\1>", Pattern.CASE_INSENSITIVE).matcher(page);
        String best = "";
        int bestDist = Integer.MAX_VALUE;
        while (nm.find()) {
            String name = ChaoxingHttpClient.stripHtml(nm.group(2));
            if (name.isEmpty()) continue;
            int d = Math.abs(nm.start() - anchorIndex);
            if (d < bestDist) { bestDist = d; best = name.length() > 160 ? name.substring(0, 160) : name; }
        }
        return best.isEmpty() ? "未命名课程" : best;
    }

    private static String fieldOf(String chunk, String... aliases) {
        for (String a : aliases) {
            Matcher m = Pattern.compile("[\"']?" + Pattern.quote(a) + "[\"']?\\s*[:=]\\s*(?:\"([^\"]*)\"|'([^']*)'|(\\d+))", Pattern.CASE_INSENSITIVE).matcher(chunk);
            if (m.find()) {
                String v = firstNonEmpty(m.group(1), m.group(2), m.group(3));
                if (!v.isEmpty()) return v;
            }
        }
        return "";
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
        if (meta.workEnc.isEmpty() || meta.stuenc.isEmpty()) {
            throw new Exception("缺少 stuenc/workEnc，作业入口未读到");
        }
        String url = WORK_LIST_URL + "?courseId=" + enc(c.courseid) + "&classId=" + enc(c.clazzid)
                + "&cpi=" + enc(c.cpi) + "&ut=s&t=" + System.currentTimeMillis()
                + "&stuenc=" + enc(meta.stuenc) + "&enc=" + enc(meta.workEnc)
                + (meta.openc.isEmpty() ? "" : ("&openc=" + enc(meta.openc)));
        ChaoxingHttpClient.HttpResult out = http.getText(url, meta.referer);
        if (ChaoxingHttpClient.hostOf(out.finalUrl).startsWith("passport") || looksLikeLogin(out.body)) {
            throw new ChaoxingHttpClient.AuthExpiredException("作业页跳到登录页");
        }
        if (out.body.contains("没有此页面访问权限") || out.body.contains("无权限的操作") || out.body.contains("无效的用户")) {
            throw new Exception("作业页校验失败");
        }
        int detailLookups = 0;
        Matcher liM = Pattern.compile("(?is)<li\\b[^>]*>.*?</li>").matcher(out.body);
        while (liM.find()) {
            String li = liM.group();
            if (!li.contains("goTask(this)") && !li.contains("aria-label=") && !li.contains("right-content")) continue;
            String[] ts = parseTitleStatusFromLi(li);
            String title = ts[0], status = ts[1];
            if (title.isEmpty()) continue;
            String detailUrl = extractAttr(li, "data");
            if (!detailUrl.isEmpty() && !detailUrl.startsWith("http")) {
                detailUrl = detailUrl.startsWith("/") ? ("https://mooc1.chaoxing.com" + detailUrl) : "";
            }
            String timeRaw = extractClassContent(li, "time");
            if (timeRaw.isEmpty()) timeRaw = ChaoxingHttpClient.stripHtml(li);
            String dueAt = parseChaoxingDue(timeRaw);
            boolean done = TaskLogic.isWorkDoneStatus(status);

            if (!detailUrl.isEmpty() && detailLookups < MAX_DETAIL_LOOKUPS_PER_COURSE && (dueAt.isEmpty() || status.isEmpty())) {
                detailLookups++;
                try {
                    String dHtml = http.getText(detailUrl, url).body;
                    if (dueAt.isEmpty()) dueAt = parseChaoxingDue(ChaoxingHttpClient.stripHtml(dHtml));
                    LinkedFacts facts = parseLinkedTaskPage(dHtml, "homework");
                    if (facts.known) {
                        if (!facts.status.isEmpty()) status = facts.status;
                        done = facts.done || TaskLogic.isWorkDoneStatus(status);
                    }
                } catch (ChaoxingHttpClient.SecurityBlockException sb) {
                    throw sb;
                } catch (Exception ignored) {}
            }
            items.add(makeTask(c, "homework", title, status, dueAt, "",
                    detailUrl.isEmpty() ? url : detailUrl, done, done ? 100 : 0,
                    "学习通状态：" + (status.isEmpty() ? (done ? "已完成" : "未完成") : status),
                    detailUrl.isEmpty() ? title : detailUrl));
        }
        return items;
    }

    private List<TaskItem> fetchCourseExams(CourseInfo c, CourseMeta meta) throws Exception {
        List<TaskItem> items = new ArrayList<>();
        if (meta.stuenc.isEmpty()) throw new Exception("缺少 stuenc，考试入口未读到");
        String url = EXAM_COURSE_LIST_URL + "?courseid=" + enc(c.courseid) + "&clazzid=" + enc(c.clazzid)
                + "&cpi=" + enc(c.cpi) + "&ut=s&t=" + System.currentTimeMillis() + "&stuenc=" + enc(meta.stuenc);
        ChaoxingHttpClient.HttpResult out = http.getText(url, meta.referer);
        if (ChaoxingHttpClient.hostOf(out.finalUrl).startsWith("passport") || looksLikeLogin(out.body)) {
            throw new ChaoxingHttpClient.AuthExpiredException("考试页跳到登录页");
        }
        if (out.body.contains("无权限的操作") || out.body.contains("无效的用户")) {
            throw new Exception("考试列表被拒");
        }
        if (out.body.contains("这次操作没成功，重试一次")) {
            throw new Exception("考试列表这次没成功，已保留旧记录");
        }
        Matcher liM = Pattern.compile("(?is)<li\\b[^>]*>.*?</li>").matcher(out.body);
        while (liM.find()) {
            String li = liM.group();
            if (!li.contains("aria-label=") && !li.contains("right-content") && !li.contains("overHidden2")) continue;
            String[] ts = parseTitleStatusFromLi(li);
            if (ts[0].isEmpty()) continue;
            String title = ts[0], status = ts[1];
            String detailUrl = extractAttr(li, "data");
            if (!detailUrl.isEmpty() && !detailUrl.startsWith("http")) {
                detailUrl = detailUrl.startsWith("/") ? ("https://mooc1.chaoxing.com" + detailUrl) : "";
            }
            String timeRaw = extractClassContent(li, "time");
            if (timeRaw.isEmpty()) timeRaw = ChaoxingHttpClient.stripHtml(li);
            String dueAt = parseChaoxingDue(timeRaw);
            String startAt = parseExamStart(timeRaw);
            boolean done = TaskLogic.isExamDoneStatus(status);
            items.add(makeTask(c, "exam", title, status, dueAt, startAt,
                    detailUrl.isEmpty() ? url : detailUrl, done, done ? 100 : 0,
                    "课程考试｜状态：" + status + (timeRaw.isEmpty() ? "" : "｜" + clip(timeRaw, 60)),
                    detailUrl.isEmpty() ? title : detailUrl));
        }
        return items;
    }

    private List<TaskItem> fetchCourseActivities(CourseInfo c, int[] discussBudget) throws Exception {
        List<TaskItem> items = new ArrayList<>();
        if (c.schoolId == null || c.schoolId.isEmpty()) {
            throw new Exception("缺少学校编号，活动列表未读到");
        }
        String url = ACTIVE_LIST_URL + "?fid=" + enc(c.schoolId) + "&courseId=" + enc(c.courseid)
                + "&classId=" + enc(c.clazzid) + "&showNotStartedActive=0&_=" + System.currentTimeMillis();
        String referer = COURSE_PAGE_URL + "?courseid=" + enc(c.courseid) + "&clazzid=" + enc(c.clazzid) + "&cpi=" + enc(c.cpi);
        ChaoxingHttpClient.HttpResult out = http.request(url, "GET", "", referer,
                "application/json, text/plain, */*", false, true);
        String raw = out.body.trim();
        if (raw.isEmpty()) throw new Exception("活动列表响应为空");
        if (!raw.startsWith("{")) {
            if (ChaoxingHttpClient.hostOf(out.finalUrl).startsWith("passport") || looksLikeLogin(raw)) {
                throw new ChaoxingHttpClient.AuthExpiredException("活动列表跳到登录页");
            }
            throw new Exception("活动列表返回了无法识别的内容");
        }
        JSONObject obj = new JSONObject(raw);
        if (isJsonLoggedOut(obj)) throw new ChaoxingHttpClient.AuthExpiredException("活动列表返回未登录状态");
        int result = obj.optInt("result", 0);
        if (result != 1) throw new Exception(firstNonEmpty(obj.optString("errorMsg"), obj.optString("msg"), "活动列表返回失败"));
        JSONObject data = obj.optJSONObject("data");
        JSONArray list = data != null ? data.optJSONArray("activeList") : null;
        if (list == null) return items;

        for (int i = 0; i < list.length(); i++) {
            JSONObject act = list.optJSONObject(i);
            if (act == null) continue;
            String title = firstNonEmpty(act.optString("nameOne"), act.optString("name"));
            if (title.isEmpty()) continue;
            String at = act.optString("activeType", "").replaceFirst("\\.0$", "");
            String kind = kindOfActiveType(at);
            if ("other".equals(kind)) continue;
            String statusCode = act.optString("status", "").trim();
            String statusText = act.optString("nameTwo", "").trim();
            String state = "1".equals(statusCode) ? "live" : ("2".equals(statusCode) ? "ended" : "pending");
            if ("quiz".equals(kind) && TaskLogic.isWorkDoneStatus(statusText)) state = "done";

            String aid = act.optString("id", "").trim();
            String pageUrl = activityUrl(act, at, kind, aid, c);
            if ("topic".equals(kind) && "5".equals(at) && pageUrl.isEmpty()
                    && discussBudget[0] < DISCUSS_LOOKUP_LIMIT && !aid.isEmpty()) {
                discussBudget[0]++;
                try {
                    ChaoxingHttpClient.HttpResult dOut = http.request(DISCUSS_INFO_URL + "?activeId=" + enc(aid),
                            "GET", "", "https://mooc1.chaoxing.com/", "application/json, text/plain, */*", false, true);
                    String dTrim = dOut.body.trim();
                    if (dTrim.startsWith("{")) {
                        JSONObject dJson = new JSONObject(dTrim);
                        if (dJson.optInt("result", 0) == 1) {
                            JSONObject dd = dJson.optJSONObject("data");
                            if (dd != null && !dd.optString("uuid", "").isEmpty()) {
                                String dom = firstNonEmpty(dd.optString("groupwebDomain"), "https://groupweb.chaoxing.com").replaceAll("/+$", "");
                                if (dom.startsWith("http://")) dom = "https://" + dom.substring(7);
                                if (!dom.startsWith("https://")) dom = "https://" + dom;
                                pageUrl = dom + "/course/topicDiscuss/info?uuid=" + enc(dd.optString("uuid", ""))
                                        + "&activeId=" + enc(firstNonEmpty(dd.optString("activeId"), aid))
                                        + "&startTime=" + enc(dd.optString("startTime", ""))
                                        + "&timeLong=" + enc(dd.optString("timeLong", ""))
                                        + "&activeStatus=" + enc(dd.optString("activeStatus", ""))
                                        + "&courseId=" + enc(c.courseid);
                            }
                        }
                    }
                } catch (ChaoxingHttpClient.SecurityBlockException sb) {
                    throw sb;
                } catch (Exception ignored) {}
            }

            boolean done = "done".equals(state) || "ended".equals(state);
            if ("sign".equals(kind)) {
                int signed = signState(statusText);
                done = signed == 1;
            }
            if ("topic".equals(kind) && !"ended".equals(state)) done = false;
            String showStatus = !statusText.isEmpty() ? statusText
                    : ("live".equals(state) ? "进行中" : ("ended".equals(state) ? "已结束" : "未开始"));
            long endMs = normalizeEpochMs(act.optLong("endTime", 0));
            long startMs = normalizeEpochMs(act.optLong("startTime", 0));
            String dueAt = ("notice".equals(kind) || endMs <= 0) ? "" : DateUtils.toLocalIso(endMs);
            String startAt = startMs > 0 ? DateUtils.toLocalIso(startMs) : "";
            String kName = kindNameOfActiveType(at);
            String note = "sign".equals(kind)
                    ? ("学习通" + kName + "（只读，不代签）｜" + showStatus)
                    : ("学习通" + kName + "｜" + showStatus);
            items.add(makeTask(c, sourceKindOfActive(kind), htmlDecode(title), showStatus, dueAt, startAt,
                    pageUrl, done, done ? 100 : 0, note, "active-" + (aid.isEmpty() ? title : aid)));
        }
        return items;
    }

    private static String activityUrl(JSONObject act, String activeType, String kind, String aid, CourseInfo c) {
        String content = act.optString("content", "");
        if (!content.isEmpty()) {
            try {
                JSONObject co = new JSONObject(content);
                String stu = co.optString("stuUrl", "");
                if (stu.startsWith("http://")) stu = "https://" + stu.substring(7);
                if (stu.startsWith("https://") && ChaoxingHttpClient.isTrustedHost(ChaoxingHttpClient.hostOf(stu))) return stu;
            } catch (Exception ignored) {}
        }
        String path = activePagePath(activeType);
        if (path.isEmpty() || aid.isEmpty()) return "";
        String u = "https://mobilelearn.chaoxing.com" + path + "?courseId=" + enc(c.courseid)
                + "&classId=" + enc(c.clazzid) + "&activeId=" + enc(aid) + "&fid=" + enc(c.schoolId);
        if (path.contains("stu_reply_discuss")) {
            if (c.cpi != null && !c.cpi.isEmpty()) u += "&cpi=" + enc(c.cpi);
            u += "&showOnScreenShare=true";
        }
        return u;
    }

    private TaskItem fetchChapter(CourseInfo c, String metaPage) throws Exception {
        String url = CHAPTER_URL + "?courseid=" + enc(c.courseid) + "&clazzid=" + enc(c.clazzid)
                + "&cpi=" + enc(c.cpi) + "&enc=" + enc(hiddenValue(metaPage, "enc"))
                + "&openc=" + enc(hiddenValue(metaPage, "openc")) + "&fromMiddle=1&ut=s&t=" + System.currentTimeMillis();
        String html = http.getText(url, COURSE_PAGE_URL).body;
        if (html.contains("没有此页面访问权限")) {
            throw new Exception("章节页面无读取权限");
        }
        Matcher m = Pattern.compile("已完成任务点:\\s*<span[^>]*>\\s*(\\d+)\\s*</span>\\s*/\\s*(\\d+)", Pattern.CASE_INSENSITIVE).matcher(html);
        if (!m.find()) {
            String plain = ChaoxingHttpClient.stripHtml(html);
            if (plain.contains("暂无章节任务点") || plain.contains("暂无任务点") || plain.contains("没有任务点")
                    || plain.contains("未开放章节") || plain.contains("暂无章节")) return null;
            throw new Exception("章节进度格式无法识别，已保留旧记录");
        }
        int doneCnt = Integer.parseInt(m.group(1));
        int totalCnt = Integer.parseInt(m.group(2));
        int prog = totalCnt > 0 ? Math.round((doneCnt * 100f) / totalCnt) : 100;
        return makeTask(c, "chapter", "章节任务点（" + doneCnt + "/" + totalCnt + "）",
                "已完成 " + doneCnt + "/" + totalCnt + " 个任务点", "", "", url,
                prog >= 100, prog, "学习通章节任务进度汇总；此项是课程总进度，不是单个作业。", "course-overview");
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
                boolean done = TaskLogic.isExamDoneStatus(status);
                String startAt = parseExamStart(period);
                String dueAt = parseChaoxingDue(period);
                out.add(makeTask(examCourse, "exam", name, status, dueAt, startAt, listUrl, done, done ? 100 : 0,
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
            if (ChaoxingHttpClient.hostOf(res.finalUrl).startsWith("passport") || looksLikeLogin(res.body)) {
                throw new ChaoxingHttpClient.AuthExpiredException("学习通收件箱跳到登录页");
            }
            String trimmed = res.body.trim();
            if (trimmed.isEmpty() || (!trimmed.startsWith("{") && !trimmed.startsWith("["))) {
                throw new Exception("学习通收件箱返回了无法识别的内容");
            }
            JSONObject obj = new JSONObject(trimmed);
            if (isJsonLoggedOut(obj)) throw new ChaoxingHttpClient.AuthExpiredException("学习通收件箱返回未登录状态");
            JSONObject no = obj.optJSONObject("notices");
            JSONArray list = no != null ? no.optJSONArray("list") : obj.optJSONArray("list");
            if (list == null || list.length() == 0) break;
            for (int i = 0; i < list.length(); i++) {
                JSONObject it = list.optJSONObject(i);
                if (it == null) continue;
                NoticeItem n = new NoticeItem();
                n.id = firstNonEmpty(it.optString("id"), it.optString("noticeId"), it.optString("nid"), it.optString("idCode"));
                n.title = clip(ChaoxingHttpClient.stripHtml(firstNonEmpty(it.optString("title"), it.optString("subject"), "学习通通知")), 80);
                n.content = clip(ChaoxingHttpClient.stripHtml(firstNonEmpty(it.optString("content"), it.optString("body"))), 400);
                n.sender = clip(ChaoxingHttpClient.stripHtml(firstNonEmpty(it.optString("createrName"), it.optString("senderName"), it.optString("createName"), it.optString("sender"), "学习通")), 30);
                n.atSec = noticeTimeSec(firstNonEmpty(it.optString("completeTime"), it.optString("createTime"), it.optString("sendTime"), it.optString("time")));
                n.url = extractNoticeUrl(it);
                n.unread = "0".equals(it.optString("isread", "1"));
                String k = !n.id.isEmpty() ? n.id : (n.title + "|" + n.atSec);
                if (seen.add(k)) out.add(n);
                if (out.size() >= NOTICE_PAGE_LIMIT) return out;
            }
            lastValue = no != null ? no.optString("lastGetId", "") : obj.optString("lastGetId", "");
            boolean lastPage = (no != null && no.optBoolean("lastPage", false)) || obj.optBoolean("lastPage", false);
            if (lastValue.isEmpty() || lastPage) break;
        }
        return out;
    }

    private List<TaskItem> harvestNoticeTasks(List<NoticeItem> notices, List<TaskItem> existing) {
        List<TaskItem> harvested = new ArrayList<>();
        Set<String> seenUrls = new HashSet<>();
        Set<String> seenRefs = new HashSet<>();
        for (TaskItem t : existing) {
            for (String u : new String[]{t.sourceUrl, t.webUrl}) {
                if (u != null && !u.isEmpty()) {
                    seenUrls.add(u);
                    String r = taskRefIdOfUrl(u);
                    if (!r.isEmpty()) seenRefs.add(r);
                }
            }
        }
        for (NoticeItem n : notices) {
            if (n.url == null || n.url.isEmpty()) continue;
            String kind = mailKindOfUrl(n.url);
            String ref = taskRefIdOfUrl(n.url);
            if (kind.isEmpty() || seenUrls.contains(n.url) || (!ref.isEmpty() && seenRefs.contains(ref))) continue;
            seenUrls.add(n.url);
            if (!ref.isEmpty()) seenRefs.add(ref);

            NoticeFacts facts = parseNoticeFacts(n.title, n.content);
            String cid = queryVal(n.url, "courseId", "courseid");
            String clz = queryVal(n.url, "classId", "clazzid", "clazzId");
            String startRaw = firstNonEmpty(facts.examStartText, facts.startText);
            String endRaw = firstNonEmpty(facts.examEndText, facts.endText);
            String hint = facts.hintStatus.isEmpty() ? "待核对" : facts.hintStatus;
            boolean done = "exam".equals(kind) ? TaskLogic.isExamDoneStatus(hint) : TaskLogic.isWorkDoneStatus(hint);
            CourseInfo mail = new CourseInfo();
            mail.name = facts.course.isEmpty() ? "消息" : facts.course;
            mail.courseKey = (!cid.isEmpty() && !clz.isEmpty()) ? (cid + ":" + clz) : "";
            mail.semester = "";
            TaskItem t = makeTask(mail, kind, facts.workName.isEmpty() ? n.title : facts.workName,
                    hint, endRaw.isEmpty() ? "" : parseChaoxingDue(endRaw),
                    startRaw.isEmpty() ? "" : parseChaoxingDue(startRaw),
                    n.url, done, done ? 100 : 0,
                    n.content.isEmpty() ? "来自学习通收件箱" : n.content, n.url);
            t.publishedAt = n.atSec > 0 ? DateUtils.toLocalIso(n.atSec * 1000L) : "";
            harvested.add(t);
            if (harvested.size() >= 40) break;
        }
        return harvested;
    }

    /** 作业 / 考试详情页补读状态与成绩（最多 18 次）。 */
    private void enrichLinkedTasks(List<TaskItem> tasks) throws ChaoxingHttpClient.SecurityBlockException {
        int lookups = 0;
        for (TaskItem t : tasks) {
            String url = firstNonEmpty(t.webUrl, t.sourceUrl);
            if (url.isEmpty() || !("homework".equals(t.sourceKind) || "exam".equals(t.sourceKind) || "quiz".equals(t.sourceKind))) continue;
            boolean fromMail = t.courseKey == null || t.courseKey.isEmpty() || "待核对".equals(t.sourceStatus)
                    || (t.note != null && (t.note.contains("课程名称") || t.note.contains("试卷名称")));
            if (!fromMail && (t.done || (t.sourceStatus != null && !t.sourceStatus.isEmpty() && !"待核对".equals(t.sourceStatus)))) continue;
            if (lookups >= 18) break;
            lookups++;
            try {
                String html = http.getText(url, "https://notice.chaoxing.com/").body;
                LinkedFacts facts = parseLinkedTaskPage(html, t.sourceKind);
                if (facts.known) {
                    t.sourceStatus = facts.status;
                    t.done = facts.done;
                    t.progress = facts.done ? 100 : 0;
                    if (!facts.score.isEmpty() && (t.note == null || !t.note.contains(facts.score))) {
                        t.note = "成绩：" + facts.score + "\n" + (t.note != null ? t.note : "");
                    }
                    t.updatedAt = DateUtils.nowIso();
                }
            } catch (ChaoxingHttpClient.SecurityBlockException sb) {
                throw sb;
            } catch (Exception ignored) {}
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

    private static String sourceKindOfActive(String kind) {
        if ("work".equals(kind)) return "homework";
        if ("sign".equals(kind) || "topic".equals(kind) || "quiz".equals(kind) || "notice".equals(kind)) return kind;
        return "other";
    }

    private static String kindOfActiveType(String activeType) {
        String raw = activeType == null ? "" : activeType.trim().replaceFirst("\\.0$", "");
        if ("2".equals(raw) || "74".equals(raw)) return "sign";
        if ("5".equals(raw) || "50".equals(raw)) return "topic";
        if ("19".equals(raw)) return "work";
        if ("34".equals(raw) || "45".equals(raw)) return "notice";
        if ("42".equals(raw) || "68".equals(raw) || "14".equals(raw) || "43".equals(raw)) return "quiz";
        return "other";
    }

    private static String kindNameOfActiveType(String activeType) {
        String raw = activeType == null ? "" : activeType.trim().replaceFirst("\\.0$", "");
        switch (raw) {
            case "2": return "签到";
            case "74": return "签退";
            case "5": case "50": return "主题讨论";
            case "19": return "作业";
            case "34": case "45": return "通知";
            case "42": return "随堂练习";
            case "68": return "互动练习";
            case "14": return "问卷";
            case "43": return "投票";
            case "4": return "抢答";
            case "11": return "选人";
            case "17": return "直播";
            case "48": return "课程章节";
            default: return "活动";
        }
    }

    private static String activePagePath(String activeType) {
        String raw = activeType == null ? "" : activeType.trim().replaceFirst("\\.0$", "");
        switch (raw) {
            case "2": case "74": return "/page/sign/signIn";
            case "50": return "/page/topicDiscuss/student/stu_reply_discuss";
            case "42": return "/page/quiz/stu/answerQuestion2";
            case "14": return "/page/quiz/stu/answerQuestion";
            case "43": return "/page/quiz/stu/answerQvote";
            case "68": return "/page/interactivepractice/stu/answerQu";
            default: return "";
        }
    }

    private static int signState(String text) {
        String t = text == null ? "" : text.trim();
        if (t.isEmpty()) return -1;
        if (t.contains("已签")) return 1;
        if (t.contains("未签") || t.contains("缺勤")) return 0;
        return -1;
    }

    private static final class LinkedFacts {
        String status = "";
        String score = "";
        boolean done = false;
        boolean known = false;
    }

    private static LinkedFacts parseLinkedTaskPage(String html, String kind) {
        LinkedFacts f = new LinkedFacts();
        String text = ChaoxingHttpClient.stripHtml(html);
        if (text.isEmpty()) return f;
        f.score = extractScoreLabel(text);
        Matcher labeled = Pattern.compile("(?:作业状态|提交状态|考试状态|作答状态|当前状态|状态)\\s*[:：]?\\s*(未提交|未完成|未交|待提交|待批阅|未批阅|已批阅|已批改|已提交|已完成|已作答|已交卷|已参加|待互评|已互评|进行中|未开始)").matcher(text);
        if (labeled.find()) {
            f.status = labeled.group(1);
        } else {
            for (String w : new String[]{"待批阅", "未批阅", "已批阅", "已批改", "已提交", "已完成", "已作答", "已交卷",
                    "已参加", "已互评", "待互评", "未提交", "未完成", "未交", "待提交"}) {
                if (text.contains(w)) { f.status = w; break; }
            }
        }
        if (f.status.isEmpty() && !f.score.isEmpty()) f.status = "已出成绩 " + f.score;
        else if (!f.score.isEmpty() && !f.status.contains(f.score)) f.status = f.status + " · " + f.score;
        if (f.status.isEmpty() && f.score.isEmpty()) return f;
        f.known = true;
        f.done = "exam".equals(kind) ? TaskLogic.isExamDoneStatus(f.status) : TaskLogic.isWorkDoneStatus(f.status);
        if (!f.done && !f.score.isEmpty() && !f.status.contains("未")) f.done = true;
        return f;
    }

    private static String extractScoreLabel(String text) {
        if (text == null) return "";
        String raw = text.trim().replace("分钟", "");
        if (raw.isEmpty()) return "";
        Matcher labeled = Pattern.compile("(?:得分|成绩|分数|我的得分)\\s*[:：]?\\s*(\\d+(?:\\.\\d+)?)\\s*分?").matcher(raw);
        if (labeled.find()) return labeled.group(1) + "分";
        Matcher fen = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*分").matcher(raw);
        if (fen.find() && !raw.contains("满分") && !raw.contains("赋分")) return fen.group(1) + "分";
        if (raw.matches("^\\d+(?:\\.\\d+)?$")) return raw + "分";
        return "";
    }

    private static final class NoticeFacts {
        String course = "", workName = "", startText = "", endText = "";
        String examStartText = "", examEndText = "", duration = "", hintStatus = "";
    }

    private static NoticeFacts parseNoticeFacts(String title, String content) {
        NoticeFacts f = new NoticeFacts();
        String text = ((title != null ? title : "") + "\n" + (content != null ? content : "")).replace("&nbsp;", " ");
        f.course = labeledValue(text, "课程名称");
        f.workName = labeledValue(text, "作业名称", "试卷名称", "考试名称");
        f.startText = firstDateTime(labeledValue(text, "开始时间"));
        f.endText = firstDateTime(labeledValue(text, "结束时间", "截止时间"));
        f.duration = labeledValue(text, "答题时长", "考试时长");
        String examPeriod = labeledValue(text, "考试时间");
        if (!examPeriod.isEmpty()) {
            Matcher range = Pattern.compile("(\\d{4}-\\d{1,2}-\\d{1,2}[\\sT]+\\d{1,2}:\\d{2}|\\d{1,2}-\\d{1,2}\\s+\\d{1,2}:\\d{2})\\s*至\\s*(\\d{4}-\\d{1,2}-\\d{1,2}[\\sT]+\\d{1,2}:\\d{2}|\\d{1,2}-\\d{1,2}\\s+\\d{1,2}:\\d{2})").matcher(examPeriod);
            if (range.find()) {
                f.examStartText = range.group(1);
                f.examEndText = range.group(2);
            } else {
                f.examStartText = firstDateTime(examPeriod);
            }
        }
        if (text.matches("(?s).*(仍未提交|尚未提交|请尽快作答|请尽快提交).*")) f.hintStatus = "未提交";
        else if (!extractScoreLabel(text).isEmpty() || text.matches("(?s).*(已批阅|成绩已).*")) {
            String sc = extractScoreLabel(text);
            f.hintStatus = sc.isEmpty() ? "已批阅" : ("已出成绩 " + sc);
        }
        if (f.course.isEmpty() && title != null) {
            Matcher book = Pattern.compile("《([^》]+)》").matcher(title);
            if (book.find()) f.course = book.group(1);
        }
        return f;
    }

    private static String labeledValue(String text, String... labels) {
        String[] cutMarks = {"课程名称", "作业名称", "试卷名称", "考试名称", "开始时间", "结束时间",
                "截止时间", "考试时间", "答题时长", "考试时长", "提示", "你的作业"};
        for (String label : labels) {
            int at = text.indexOf(label);
            if (at < 0) continue;
            String rest = text.substring(at + label.length()).replaceFirst("^[\\s:：]+", "");
            int cut = rest.length();
            for (String mk : cutMarks) {
                int pos = rest.indexOf(mk);
                if (pos > 0 && pos < cut) cut = pos;
            }
            rest = rest.substring(0, cut).replaceAll("[\\r\\n]+", " ").trim();
            if (!rest.isEmpty()) return rest;
        }
        return "";
    }

    private static String firstDateTime(String text) {
        Matcher full = Pattern.compile("(\\d{4}-\\d{1,2}-\\d{1,2}[\\sT]+\\d{1,2}:\\d{2}(?::\\d{2})?)").matcher(text);
        if (full.find()) return full.group(1);
        Matcher sd = Pattern.compile("(\\d{1,2}-\\d{1,2}\\s+\\d{1,2}:\\d{2})").matcher(text);
        return sd.find() ? sd.group(1) : "";
    }

    private static String mailKindOfUrl(String url) {
        String l = url.toLowerCase();
        if (l.contains("workorexam=exam")) return "exam";
        if (l.contains("workorexam=work")) return "homework";
        if (l.contains("dowork") || l.contains("workid") || l.contains("/work/")) return "homework";
        if (l.contains("exam") && !l.contains("examorwork")) return "exam";
        if (l.contains("examorwork")) return "homework";
        if (l.contains("quiz") || l.contains("answerquestion") || l.contains("answerqu")) return "quiz";
        return "";
    }

    private static String taskRefIdOfUrl(String url) {
        Matcher m = Pattern.compile("[?&](?:taskrefId|workId|examId|workid|examid)=([^&]+)", Pattern.CASE_INSENSITIVE).matcher(url == null ? "" : url);
        return m.find() ? m.group(1) : "";
    }

    private static boolean mailAlive(List<NoticeItem> notices, String courseId, String courseName, long nowSec) {
        if (notices == null || notices.isEmpty()) return false;
        String name = normalizeCourseName(courseName);
        for (NoticeItem item : notices) {
            String link = item.url != null ? item.url : "";
            if (courseId != null && !courseId.isEmpty()
                    && (link.contains("courseId=" + courseId) || link.contains("courseid=" + courseId)
                    || link.contains("\"courseId\":" + courseId) || link.contains("courseId%3D" + courseId))) {
                return true;
            }
            if (item.atSec > 0 && nowSec - item.atSec > MAIL_LIVE_SEC) continue;
            if (name.length() >= 4 && normalizeCourseName((item.title != null ? item.title : "") + " " + (item.content != null ? item.content : "")).contains(name)) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeCourseName(String v) {
        if (v == null) return "";
        return v.replace("Ⅰ", "I").replace("Ⅱ", "II").replace("Ⅲ", "III").replace("Ⅳ", "IV")
                .replaceAll("[\\s\\u3000，,、;；/／\\\\|·•\\-—_（）()【】\\[\\]《》<>“”\"':：.。!！?？]", "")
                .toUpperCase();
    }

    private static long noticeTimeSec(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) return 0;
        if (s.matches("^\\d+$")) {
            try {
                long n = Long.parseLong(s);
                if (n > 10_000_000_000L) return n / 1000L;
                return n > 1_000_000_000L ? n : 0;
            } catch (Exception e) { return 0; }
        }
        long ms = DateUtils.parseDueMs(s);
        return ms > 0 ? ms / 1000L : 0;
    }

    private static String extractNoticeUrl(JSONObject it) {
        // 1) attachment JSON 数组
        String att = it.optString("attachment", "");
        if (!att.isEmpty() && att.trim().startsWith("[")) {
            try {
                JSONArray arr = new JSONArray(att);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    JSONArray keys = o.names();
                    if (keys == null) continue;
                    for (int k = 0; k < keys.length(); k++) {
                        JSONObject inner = o.optJSONObject(keys.optString(k));
                        if (inner != null) {
                            String u = absChaoxingUrl(inner.optString("url", ""));
                            if (!u.isEmpty()) return u;
                        }
                    }
                }
            } catch (Exception ignored) {}
        }
        String[] keys = {"url", "linkUrl", "link", "jumpUrl", "jumpLink", "targetUrl", "href"};
        for (String k : keys) {
            String u = absChaoxingUrl(it.optString(k, ""));
            if (!u.isEmpty()) return u;
        }
        String c = firstNonEmpty(it.optString("content", ""), it.optString("body", ""));
        if (!c.isEmpty()) {
            Matcher hm = Pattern.compile("href\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(c);
            if (hm.find()) {
                String u = absChaoxingUrl(hm.group(1));
                if (!u.isEmpty()) return u;
            }
            String stripped = c.replaceAll("<[^>]*>", " ");
            Matcher bare = Pattern.compile("(?:https?:)?//[^\\s\"'<>()]+").matcher(stripped);
            while (bare.find()) {
                String u = absChaoxingUrl(bare.group());
                if (!u.isEmpty()) return u;
            }
        }
        return "";
    }

    private static String absChaoxingUrl(String raw) {
        String u = raw == null ? "" : raw.trim();
        if (u.isEmpty()) return "";
        if (u.startsWith("//")) u = "https:" + u;
        if (u.startsWith("http://")) u = "https://" + u.substring(7);
        if (!u.startsWith("https://")) return "";
        return ChaoxingHttpClient.isTrustedHost(ChaoxingHttpClient.hostOf(u)) ? u : "";
    }

    private static String parseExamStart(String raw) {
        if (raw == null) return "";
        Matcher m = Pattern.compile("开始[时间：:\\s]*(\\d{4})-(\\d{1,2})-(\\d{1,2})[\\sT]+(\\d{1,2}):(\\d{2})").matcher(raw);
        if (m.find()) {
            return m.group(1) + "-" + DateUtils.pad2(Integer.parseInt(m.group(2))) + "-" + DateUtils.pad2(Integer.parseInt(m.group(3)))
                    + "T" + DateUtils.pad2(Integer.parseInt(m.group(4))) + ":" + m.group(5) + ":00";
        }
        return "";
    }

    private static String parseChaoxingDue(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String text = raw.trim();
        boolean startOnly = text.contains("开始") && !text.contains("结束") && !text.contains("截止");
        if (!startOnly) {
            boolean cutByKeyword = false;
            for (String kw : new String[]{"结束时间", "截止时间", "结束", "截止"}) {
                int at = text.indexOf(kw);
                if (at >= 0) { text = text.substring(at); cutByKeyword = true; break; }
            }
            if (!cutByKeyword) {
                int at = text.lastIndexOf('至');
                if (at >= 0 && at < text.length() - 1) text = text.substring(at + 1);
            }
            Matcher full = Pattern.compile("(\\d{4})-(\\d{1,2})-(\\d{1,2})[\\sT]+(\\d{1,2}):(\\d{2})").matcher(text);
            if (full.find()) {
                return full.group(1) + "-" + DateUtils.pad2(Integer.parseInt(full.group(2))) + "-"
                        + DateUtils.pad2(Integer.parseInt(full.group(3))) + "T"
                        + DateUtils.pad2(Integer.parseInt(full.group(4))) + ":" + full.group(5) + ":00";
            }
            Matcher mmdd = Pattern.compile("(\\d{1,2})-(\\d{1,2})\\s+(\\d{1,2}):(\\d{2})").matcher(text);
            if (mmdd.find()) {
                Calendar now = Calendar.getInstance();
                int y = now.get(Calendar.YEAR);
                Calendar d = Calendar.getInstance();
                d.set(y, Integer.parseInt(mmdd.group(1)) - 1, Integer.parseInt(mmdd.group(2)),
                        Integer.parseInt(mmdd.group(3)), Integer.parseInt(mmdd.group(4)), 0);
                long diff = d.getTimeInMillis() - now.getTimeInMillis();
                if (diff < -180L * 86400000L) d.add(Calendar.YEAR, 1);
                else if (diff > 180L * 86400000L) d.add(Calendar.YEAR, -1);
                return DateUtils.toLocalIso(d.getTimeInMillis());
            }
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

    private static String hiddenValue(String html, String name) {
        if (html == null) return "";
        Matcher m1 = Pattern.compile("<input[^>]+(?:name|id)=[\"']" + name + "[\"'][^>]*value=[\"']([^\"']*)[\"']", Pattern.CASE_INSENSITIVE).matcher(html);
        if (m1.find()) return m1.group(1);
        Matcher m2 = Pattern.compile("<input[^>]+value=[\"']([^\"']*)[\"'][^>]*(?:name|id)=[\"']" + name + "[\"']", Pattern.CASE_INSENSITIVE).matcher(html);
        return m2.find() ? m2.group(1) : "";
    }

    private static String queryVal(String url, String... keys) {
        if (url == null) return "";
        String decoded = htmlDecode(url).replace("\\u0026", "&").replace("\\x26", "&");
        int q = decoded.indexOf('?');
        String query = q >= 0 ? decoded.substring(q + 1) : decoded;
        for (String pair : query.split("[&;]")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) continue;
            String k = pair.substring(0, eq).trim();
            String v = pair.substring(eq + 1).trim();
            try {
                k = java.net.URLDecoder.decode(k.replace("+", " "), "UTF-8");
                v = java.net.URLDecoder.decode(v.replace("+", " "), "UTF-8");
            } catch (Exception ignored) {}
            for (String key : keys) {
                if (key.equalsIgnoreCase(k)) {
                    return v.replaceAll("[\"'\\\\\\s);,]+$", "").replaceFirst("^[\"'(\\s]+", "");
                }
            }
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
        String plain = ChaoxingHttpClient.stripHtml(t);
        if (ChaoxingHttpClient.LOGIN_PAGE_TEXT.matcher(plain).find()) return true;
        return t.matches("(?s).*(location\\.href|location\\.replace|location\\.assign)\\s*[=(]\\s*[\"'][^\"']*(passport\\d?\\.(chaoxing|xuexitong)\\.com|/m?login).*")
                || t.matches("(?s).*<meta[^>]+http-equiv\\s*=\\s*[\"']refresh[\"'][^>]*url\\s*=\\s*[^>]*(passport|/m?login).*");
    }

    private static boolean looksLikeSecurityBlock(String text) {
        if (text == null || text.isEmpty()) return false;
        String plain = ChaoxingHttpClient.stripHtml(text);
        if (plain.matches("(?s).*(人机验证|安全验证|访问频率限制|请求过于频繁|请完成.{0,8}验证|请输入验证码|滑动验证|拖动滑块|行为验证|操作异常).*")) {
            return true;
        }
        return plain.contains("9010") && plain.matches("(?s).*(验证码|验证).*");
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
        if (host.endsWith(".xuexitong.com")) out.add(host.replace("xuexitong.com", "chaoxing.com"));
        if (portalBase.contains("xuexitong.com") && out.size() == 2) {
            String tmp = out.get(0); out.set(0, out.get(1)); out.set(1, tmp);
        }
        return out;
    }

    private static long normalizeEpochMs(long raw) {
        if (raw <= 0) return 0;
        if (raw > 1_000_000_000_000L) return raw;
        if (raw > 1_000_000_000L) return raw * 1000L;
        return 0;
    }

    private static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) : s;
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
