package com.chadianwangle.v5.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.chadianwangle.v5.core.SpringEngine;
import com.chadianwangle.v5.core.ThemeTokens;
import com.chadianwangle.v5.service.ChaoxingHttpClient;

/**
 * Full-Screen Native Chaoxing Official WebView Overlay (Login / Security Verify / Task View).
 * - Strictly user-driven: displays official Chaoxing pages; NEVER fills, clicks, or bypasses captchas.
 * - Read-only verification auto-probe: checks visible text on onPageFinished & every 1.6s to detect
 *   when official Chaoxing leaves 9010/slider challenge and renders course content, then flushes cookies
 *   and auto-returns smoothly.
 * - Full edge-to-edge top cutout & bottom IME soft-keyboard inset support so inputs are never covered.
 */
public final class ChaoxingWebOverlay extends LinearLayout {

    public interface OnCompleteListener {
        void onClosed(String mode, boolean authed);
    }

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final LinearLayout headerBar;
    private final TextView backBtn;
    private final TextView titleTv;
    private final TextView refreshBtn;
    private final TextView doneBtn;
    private final ProgressBar progressBar;
    private final TextView bannerTv;
    private final WebView webView;

    private ThemeTokens.Palette palette = ThemeTokens.LIGHT;
    private String mode = "login"; // login | verify | task
    private OnCompleteListener listener;
    private boolean open = false;
    private boolean autoClosed = false;
    private int manualVerifyTapCount = 0;

    private int topInset = 0;
    private int bottomInset = 0;
    private int imeBottomInset = 0;

    private final Runnable verifyPoller = new Runnable() {
        @Override
        public void run() {
            if (!open || !"verify".equals(mode) || autoClosed) return;
            probeVerifyPage(false);
            mainHandler.postDelayed(this, 1600L);
        }
    };

    @SuppressLint("SetJavaScriptEnabled")
    public ChaoxingWebOverlay(Context ctx) {
        super(ctx);
        setOrientation(VERTICAL);
        setVisibility(GONE);
        setClickable(true);
        setFocusable(true);

        // Adaptive Header Bar
        headerBar = new LinearLayout(ctx);
        headerBar.setOrientation(HORIZONTAL);
        headerBar.setGravity(Gravity.CENTER_VERTICAL);
        headerBar.setPadding(UiKit.dp(ctx, 12), UiKit.dp(ctx, 8), UiKit.dp(ctx, 12), UiKit.dp(ctx, 8));

        backBtn = UiKit.pillButton(ctx, "返回", 0, 0, 0, 34);
        backBtn.setTextSize(12.5f);
        backBtn.setOnClickListener(v -> {
            SpringEngine.hapticTick(v);
            close(false);
        });
        headerBar.addView(backBtn);

        titleTv = UiKit.label(ctx, "学习通", 15f, palette.textPrimary, true);
        titleTv.setGravity(Gravity.CENTER);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = UiKit.dp(ctx, 8);
        tlp.rightMargin = UiKit.dp(ctx, 8);
        headerBar.addView(titleTv, tlp);

        refreshBtn = UiKit.pillButton(ctx, "刷新", 0, 0, 0, 34);
        refreshBtn.setTextSize(12f);
        refreshBtn.setOnClickListener(v -> {
            SpringEngine.hapticTick(v);
            ChaoxingWebOverlay.this.webView.reload();
        });
        headerBar.addView(refreshBtn);

        doneBtn = UiKit.pillButton(ctx, "完成", 0, 0, 0, 34);
        doneBtn.setTextSize(12.5f);
        doneBtn.setOnClickListener(v -> handleDoneTap());
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, UiKit.dp(ctx, 34));
        dlp.leftMargin = UiKit.dp(ctx, 6);
        headerBar.addView(doneBtn, dlp);

        addView(headerBar, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // 3dp horizontal progress bar
        progressBar = new ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(0);
        addView(progressBar, new LayoutParams(LayoutParams.MATCH_PARENT, UiKit.dp(ctx, 3)));

        // Guidance / Status banner
        bannerTv = UiKit.label(ctx, "", 12f, palette.textSecondary, true);
        bannerTv.setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 8), UiKit.dp(ctx, 14), UiKit.dp(ctx, 8));
        addView(bannerTv, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Official Chaoxing WebView
        webView = new WebView(ctx);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);
        ws.setSupportZoom(true);
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        ws.setUserAgentString(ChaoxingHttpClient.USER_AGENT);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progressBar.setProgress(newProgress);
                progressBar.setVisibility(newProgress >= 100 ? INVISIBLE : VISIBLE);
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return false;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                progressBar.setVisibility(VISIBLE);
                if ("verify".equals(mode)) {
                    bannerTv.setText("正在加载学习通官方验证页面…");
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                CookieManager.getInstance().flush();
                if (!open || autoClosed) return;
                if ("login".equals(mode)) {
                    String host = ChaoxingHttpClient.hostOf(url);
                    if (!host.startsWith("passport") && ChaoxingHttpClient.isTrustedHost(host)
                            && ChaoxingHttpClient.hasAuthCookies()) {
                        autoClosed = true;
                        bannerTv.setText("已检测到学习通登录成功，正在同步…");
                        mainHandler.postDelayed(() -> close(true), 420L);
                    }
                } else if ("verify".equals(mode)) {
                    probeVerifyPage(false);
                }
            }
        });

        addView(webView, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
    }

    public void setInsets(int top, int bottom, int imeBottom) {
        this.topInset = Math.max(0, top);
        this.bottomInset = Math.max(0, bottom);
        this.imeBottomInset = Math.max(0, imeBottom);
        applyInsets();
    }

    private void applyInsets() {
        int effBottom = Math.max(bottomInset, imeBottomInset);
        setPadding(0, topInset, 0, effBottom);
    }

    public boolean isOpen() {
        return open || getVisibility() == VISIBLE;
    }

    public void open(String mode, String url, String title, ThemeTokens.Palette p, OnCompleteListener l) {
        this.mode = mode != null ? mode : "login";
        this.palette = p;
        this.listener = l;
        this.open = true;
        this.autoClosed = false;
        this.manualVerifyTapCount = 0;

        applyTheme(p);
        applyInsets();

        titleTv.setText(title != null && !title.isEmpty() ? title : "学习通");
        if ("verify".equals(this.mode)) {
            doneBtn.setText("验证完成");
            bannerTv.setText("请在此完成学习通官方滑块或安全验证，验证通过后会自动返回同步。");
            bannerTv.setVisibility(VISIBLE);
            mainHandler.removeCallbacks(verifyPoller);
            mainHandler.postDelayed(verifyPoller, 2000L);
        } else if ("login".equals(this.mode)) {
            doneBtn.setText("我已登录");
            bannerTv.setText("请在学习通官方页面完成登录，成功后会自动返回。");
            bannerTv.setVisibility(VISIBLE);
        } else {
            doneBtn.setText("关闭");
            bannerTv.setVisibility(GONE);
        }

        setVisibility(VISIBLE);
        bringToFront();
        setAlpha(0f);
        setTranslationY(UiKit.dpf(getContext(), 22f));
        animate().alpha(1f).translationY(0f).setDuration(240).setInterpolator(SpringEngine.EASE_OUT).start();

        webView.stopLoading();
        webView.loadUrl(url);
    }

    private void applyTheme(ThemeTokens.Palette p) {
        setBackgroundColor(p.bg);
        headerBar.setBackgroundColor(p.surfaceElevated);
        titleTv.setTextColor(p.textPrimary);
        backBtn.setBackground(UiKit.pill(p.tonal, 0, 0));
        backBtn.setTextColor(p.textPrimary);
        refreshBtn.setBackground(UiKit.pill(p.tonal, 0, 0));
        refreshBtn.setTextColor(p.textSecondary);
        doneBtn.setBackground(UiKit.pill("verify".equals(mode) ? p.teal : p.inkBg, 0, 0));
        doneBtn.setTextColor("verify".equals(mode) ? 0xFFFFFFFF : p.inkFg);
        bannerTv.setBackgroundColor("verify".equals(mode) ? p.orangeSoft : p.tonal);
        bannerTv.setTextColor("verify".equals(mode) ? p.orange : p.textSecondary);
    }

    private void handleDoneTap() {
        SpringEngine.hapticTick(doneBtn);
        CookieManager.getInstance().flush();
        if ("task".equals(mode)) {
            close(false);
            return;
        }
        if ("login".equals(mode)) {
            close(ChaoxingHttpClient.hasAuthCookies());
            return;
        }
        // Verify mode: read-only check before returning (2nd tap forces return if user confirms visually)
        manualVerifyTapCount++;
        if (manualVerifyTapCount >= 2) {
            close(true);
            return;
        }
        probeVerifyPage(true);
    }

    /**
     * Strictly read-only inspection of current page visible text & URL.
     * NEVER simulates clicks, drags, or fills any form/captcha.
     */
    private void probeVerifyPage(boolean userTriggered) {
        if (!open || autoClosed) return;
        String currentUrl = webView.getUrl() != null ? webView.getUrl() : "";
        String host = ChaoxingHttpClient.hostOf(currentUrl);
        if (!ChaoxingHttpClient.isTrustedHost(host)) {
            if (userTriggered) bannerTv.setText("当前不在学习通页面，若已验证请再点一次「验证完成」。");
            return;
        }
        if (host.startsWith("passport")) {
            if (userTriggered) bannerTv.setText("当前仍在登录页，请先完成登录再点「验证完成」。");
            return;
        }

        String js = "(function(){try{var t=(document.body&&document.body.innerText)||'';return JSON.stringify({len:t.length,head:t.slice(0,900)});}catch(e){return '{}';}})();";
        webView.evaluateJavascript(js, raw -> {
            if (!open || autoClosed) return;
            String text = decodeJsString(raw);
            boolean stillBlocked = (text.contains("9010") && (text.contains("验证") || text.contains("验证码")))
                    || text.contains("滑块")
                    || text.contains("安全验证") || text.contains("人机验证")
                    || text.contains("拖动下方滑块") || text.contains("点击完成验证")
                    || text.contains("访问频率") || text.contains("操作频繁");
            boolean looksRealPage = text.contains("我学的课") || text.contains("课程")
                    || text.contains("收件箱") || text.contains("通知")
                    || text.contains("作业") || text.contains("考试")
                    || text.contains("学号") || text.length() > 160;

            if (!stillBlocked && looksRealPage && ChaoxingHttpClient.hasAuthCookies()) {
                autoClosed = true;
                CookieManager.getInstance().flush();
                bannerTv.setBackgroundColor(palette.tealSoft);
                bannerTv.setTextColor(palette.teal);
                bannerTv.setText("安全验证已通过！正在恢复同步…");
                mainHandler.postDelayed(() -> close(true), 450L);
            } else if (userTriggered) {
                bannerTv.setText(stillBlocked
                        ? "页面仍显示安全验证，请先拖动滑块；如已通过请再点一次「验证完成」。"
                        : "正在确认验证状态，如页面已正常显示请再点一次「验证完成」。");
            }
        });
    }

    private static String decodeJsString(String raw) {
        if (raw == null || raw.length() < 2) return "";
        try {
            return new org.json.JSONTokener(raw).nextValue().toString();
        } catch (Exception ignored) {
            return raw;
        }
    }

    public boolean handleBack() {
        if (!isOpen()) return false;
        if (webView.canGoBack()) {
            webView.goBack();
            return true;
        }
        close(false);
        return true;
    }

    public void close(boolean authed) {
        if (!open) return;
        open = false;
        mainHandler.removeCallbacks(verifyPoller);
        CookieManager.getInstance().flush();
        final String finishedMode = this.mode;
        final OnCompleteListener cb = this.listener;
        this.listener = null;

        animate().alpha(0f).translationY(UiKit.dpf(getContext(), 22f))
                .setDuration(190).setInterpolator(SpringEngine.EASE_OUT)
                .withEndAction(() -> {
                    setVisibility(GONE);
                    webView.stopLoading();
                    webView.loadUrl("about:blank");
                    if (cb != null) cb.onClosed(finishedMode, authed);
                }).start();
    }

    public void destroy() {
        mainHandler.removeCallbacks(verifyPoller);
        webView.destroy();
    }
}
