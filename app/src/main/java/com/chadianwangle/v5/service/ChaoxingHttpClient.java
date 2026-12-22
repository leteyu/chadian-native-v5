package com.chadianwangle.v5.service;

import android.util.Base64;
import android.webkit.CookieManager;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Trusted HTTPS-only Chaoxing HTTP client integrated directly with Android CookieManager.
 * Strictly allows only *.chaoxing.com and *.xuexitong.com.
 */
public final class ChaoxingHttpClient {
    public static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/125.0.0.0 Mobile Safari/537.36";
    private static final String CX_AES_KEY = "u2oh6Vu^HWe4_AES";
    private static final long REQ_GAP_MS = 380L;

    public static final Pattern SECURITY_BLOCK_TEXT = Pattern.compile(
            "人机验证|安全验证|访问频率限制|请求过于频繁|请完成.{0,8}验证|请输入验证码|请输入图片中的验证码|滑动验证|拖动滑块|行为验证|操作异常"
    );
    /** 9010 只有在伴随“验证”字样时才视为安全拦截，避免把正常页面里的错误码误判。 */
    public static final Pattern SECURITY_BLOCK_9010 = Pattern.compile(
            "9010[\\s\\S]{0,80}(验证码|验证)|(验证码|验证)[\\s\\S]{0,80}9010"
    );
    public static final Pattern LOGIN_PAGE_TEXT = Pattern.compile(
            "passport2\\.(?:chaoxing|xuexitong)\\.com/(?:m?login|login)|用户登录|请先登录|请登录|登录后查看|用户未登录|未登录|登录超时|重新登录|扫码登录"
    );
    public static final Pattern SCRIPT_REDIRECT_TEXT = Pattern.compile(
            "(?s)(location\\.href|location\\.replace|location\\.assign)\\s*[=(]\\s*[\"'][^\"']*(passport\\d?\\.(?:chaoxing|xuexitong)\\.com|/m?login)"
    );
    public static final Pattern META_REFRESH_TEXT = Pattern.compile(
            "(?is)<meta[^>]+http-equiv\\s*=\\s*[\"']refresh[\"'][^>]*url\\s*=\\s*[^>]*(passport|/m?login)"
    );

    private long lastRequestAt = 0L;

    public static final class HttpResult {
        public int status;
        public String finalUrl = "";
        public String contentType = "";
        public String body = "";
        public byte[] bytes = new byte[0];
    }

    public static final class SecurityBlockException extends Exception {
        public final String blockedUrl;
        public final boolean cooldown202;
        public SecurityBlockException(String message, String blockedUrl, boolean cooldown202) {
            super(message);
            this.blockedUrl = blockedUrl != null ? blockedUrl : "";
            this.cooldown202 = cooldown202;
        }
    }

    public static final class AuthExpiredException extends Exception {
        public AuthExpiredException(String message) { super(message); }
    }

    public static boolean isTrustedHost(String host) {
        if (host == null) return false;
        String h = host.toLowerCase();
        return h.equals("chaoxing.com") || h.endsWith(".chaoxing.com")
                || h.equals("xuexitong.com") || h.endsWith(".xuexitong.com");
    }

    public static String hostOf(String urlStr) {
        try {
            return new URL(urlStr).getHost().toLowerCase();
        } catch (Exception e) {
            return "";
        }
    }

    public static String encryptField(String plain) throws Exception {
        byte[] key = CX_AES_KEY.getBytes(StandardCharsets.UTF_8);
        SecretKeySpec spec = new SecretKeySpec(key, "AES");
        IvParameterSpec iv = new IvParameterSpec(key);
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE, spec, iv);
        byte[] enc = cipher.doFinal((plain != null ? plain : "").getBytes(StandardCharsets.UTF_8));
        return Base64.encodeToString(enc, Base64.NO_WRAP);
    }

    public static boolean hasAuthCookies() {
        try {
            CookieManager cm = CookieManager.getInstance();
            String[] hosts = {
                "https://i.chaoxing.com", "https://mooc1.chaoxing.com",
                "https://i.xuexitong.com", "https://notice.chaoxing.com"
            };
            StringBuilder sb = new StringBuilder();
            for (String h : hosts) {
                String c = cm.getCookie(h);
                if (c != null) sb.append(c).append(';');
            }
            String all = sb.toString();
            return all.contains("UID=") || all.contains("_uid=") || all.contains("uf=") || all.contains("vc3=");
        } catch (Exception e) {
            return false;
        }
    }

    public static void clearCookies() {
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.removeAllCookies(null);
            cm.flush();
        } catch (Exception ignored) {}
    }

    public static String stripHtml(String html) {
        if (html == null || html.isEmpty()) return "";
        String s = html.replaceAll("(?is)<script[^>]*>.*?</script>", " ")
                .replaceAll("(?is)<style[^>]*>.*?</style>", " ")
                .replaceAll("<[^>]+>", " ")
                .replace("&nbsp;", " ").replace("&amp;", "&")
                .replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'")
                .replaceAll("\\s+", " ").trim();
        return s;
    }

    public synchronized HttpResult request(
            String urlStr, String method, String body,
            String referer, String accept, boolean binary, boolean ajax) throws Exception {
        long elapsed = System.currentTimeMillis() - lastRequestAt;
        if (lastRequestAt > 0 && elapsed < REQ_GAP_MS) {
            try { Thread.sleep(REQ_GAP_MS - elapsed); } catch (InterruptedException ignored) {}
        }
        lastRequestAt = System.currentTimeMillis();

        String currentUrl = urlStr != null && urlStr.startsWith("http://")
                ? ("https://" + urlStr.substring(7)) : urlStr;
        String currentMethod = (method != null && !method.isEmpty()) ? method : "GET";
        String currentBody = body != null ? body : "";
        String currentReferer = referer != null ? referer : "";

        int statusCode = 0;
        String contentType = "";
        byte[] responseBytes = new byte[0];
        CookieManager cm = CookieManager.getInstance();

        for (int hop = 0; hop <= 7; hop++) {
            URL url = new URL(currentUrl);
            if (!"https".equalsIgnoreCase(url.getProtocol()) || !isTrustedHost(url.getHost())) {
                throw new SecurityException("安全限制：仅允许访问学习通官方 HTTPS 域名");
            }
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            conn.setUseCaches(false);
            conn.setRequestMethod(currentMethod);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8");
            conn.setRequestProperty("Accept", (accept != null && !accept.isEmpty()) ? accept : "*/*");
            String hopReferer = hop == 0 ? referer : currentReferer;
            if (hopReferer != null && !hopReferer.isEmpty()) {
                conn.setRequestProperty("Referer", hopReferer);
            }
            if (hop == 0 && (ajax || "POST".equalsIgnoreCase(currentMethod))) {
                conn.setRequestProperty("X-Requested-With", "XMLHttpRequest");
            }
            String cookies = cm.getCookie(currentUrl);
            if (cookies != null && !cookies.isEmpty()) {
                conn.setRequestProperty("Cookie", cookies);
            }
            if ("POST".equalsIgnoreCase(currentMethod) && hop == 0) {
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
                if (!currentBody.isEmpty()) {
                    conn.setDoOutput(true);
                    try (OutputStream os = conn.getOutputStream()) {
                        os.write(currentBody.getBytes(StandardCharsets.UTF_8));
                    }
                }
            }

            statusCode = conn.getResponseCode();
            String ct = conn.getHeaderField("Content-Type");
            contentType = ct != null ? ct : "";

            Map<String, List<String>> hdrs = conn.getHeaderFields();
            if (hdrs != null) {
                for (Map.Entry<String, List<String>> e : hdrs.entrySet()) {
                    if (e.getKey() != null && "Set-Cookie".equalsIgnoreCase(e.getKey()) && e.getValue() != null) {
                        for (String sc : e.getValue()) cm.setCookie(currentUrl, sc);
                    }
                }
            }

            if (statusCode == 301 || statusCode == 302 || statusCode == 303 || statusCode == 307 || statusCode == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.trim().isEmpty()) break;
                URL next = new URL(url, loc.trim());
                String nextStr = next.toString();
                if (nextStr.startsWith("http://") && isTrustedHost(next.getHost())) {
                    nextStr = "https://" + nextStr.substring(7);
                }
                if (!isTrustedHost(new URL(nextStr).getHost())) {
                    throw new SecurityException("安全限制：已阻止重定向到非学习通域名");
                }
                currentReferer = currentUrl;
                currentUrl = nextStr;
                currentMethod = "GET";
                currentBody = "";
                continue;
            }

            InputStream is = statusCode >= 400 ? conn.getErrorStream() : conn.getInputStream();
            if (is != null) {
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) != -1) baos.write(buf, 0, n);
                is.close();
                responseBytes = baos.toByteArray();
            }
            conn.disconnect();
            break;
        }

        cm.flush();

        if (statusCode == 202) {
            throw new SecurityBlockException("学习通排队限流（HTTP 202），已暂停自动请求，请完成安全验证或稍后再试。", currentUrl, true);
        }
        if (statusCode == 401) {
            throw new AuthExpiredException("学习通登录态已失效（HTTP 401），请重新登录。");
        }
        if (statusCode == 403 || statusCode == 429) {
            throw new SecurityBlockException("学习通拒绝请求（HTTP " + statusCode + "），请先在官方页面完成安全验证。", currentUrl, false);
        }

        String text = binary ? "" : new String(responseBytes, StandardCharsets.UTF_8);
        if (!binary && !text.isEmpty()) {
            String plain = stripHtml(text);
            if (SECURITY_BLOCK_TEXT.matcher(plain).find() || SECURITY_BLOCK_9010.matcher(plain).find()) {
                throw new SecurityBlockException("学习通要求完成安全验证，已暂停自动请求。", currentUrl, false);
            }
        }
        if (statusCode == 0) throw new Exception("连不上学习通：请检查网络连接。");
        if (statusCode < 200 || statusCode >= 400) throw new Exception("学习通返回 HTTP " + statusCode);

        HttpResult res = new HttpResult();
        res.status = statusCode;
        res.finalUrl = currentUrl;
        res.contentType = contentType;
        res.bytes = responseBytes;
        res.body = text;
        return res;
    }

    public HttpResult getText(String url, String referer) throws Exception {
        return request(url, "GET", "", referer,
                "text/html,application/xhtml+xml,application/json,text/plain,*/*", false, false);
    }
}
