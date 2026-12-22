package com.chadianwangle.v5.ui;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.chadianwangle.v5.R;
import com.chadianwangle.v5.core.AppStore;
import com.chadianwangle.v5.core.DateUtils;
import com.chadianwangle.v5.core.PrivacyDocs;
import com.chadianwangle.v5.core.SpringEngine;
import com.chadianwangle.v5.core.ThemeTokens;
import com.chadianwangle.v5.model.AppModels;
import com.chadianwangle.v5.model.AppModels.AppSettings;
import com.chadianwangle.v5.model.AppModels.AppState;
import com.chadianwangle.v5.model.AppModels.NoticeItem;
import com.chadianwangle.v5.service.ChaoxingSyncService;

import java.util.Calendar;
import java.util.List;
import java.util.concurrent.ExecutorService;

/**
 * Pure Native Settings & Sync Center, Notices Inbox, Password/SMS Login,
 * Privacy Consent Gate & Legal Document Viewer.
 */
public final class SettingsSheetBuilder {

    public interface Callbacks {
        void onSmartSync();
        void onDeepSync();
        void onDisconnectChaoxing();
        void onOpenWebLogin();
        void onOpenSecurityVerify();
        void onChaoxingLoggedIn();
        void onSettingsMutated(boolean rescheduleAlarms, boolean rescheduleJob);
        void onTestNotification();
        void onExportAllExamsCalendar();
        void onResetCalendarMarkers();
        void onExportBackup();
        void onImportBackup();
        void onFactoryReset();
        void onOpenNoticeUrl(NoticeItem notice);
        void onAcceptPrivacy();
        void onDeclinePrivacy();
        boolean isNotificationPermissionGranted();
    }

    private SettingsSheetBuilder() {}

    // ==================== 1. Settings & Sync Center ====================
    public static void showSettings(
            Context ctx, BottomSheetHost host, AppStore store,
            ChaoxingSyncService cx, ExecutorService bgExec, Callbacks cb) {
        final ThemeTokens.Palette p = store.palette();
        final AppState st = store.getState();
        final AppSettings set = st.settings;
        final boolean connected = cx.isConnected();
        final boolean blocked = cx.hasSecurityBlock();
        final Handler mainHandler = new Handler(Looper.getMainLooper());
        final boolean[] alive = {true};

        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);

        // ---------- Card 1: Chaoxing Sync ----------
        LinearLayout cxCard = cardBox(ctx, p);

        LinearLayout cxHead = new LinearLayout(ctx);
        cxHead.setOrientation(LinearLayout.HORIZONTAL);
        cxHead.setGravity(Gravity.CENTER_VERTICAL);
        cxHead.addView(UiKit.label(ctx, "学习通直连同步（只读）", 14f, p.textPrimary, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        String badgeText = blocked ? "需安全验证" : (connected ? "已连接" : "未连接");
        int badgeBg = blocked ? p.dangerSoft : (connected ? p.tealSoft : p.tonal);
        int badgeFg = blocked ? p.danger : (connected ? p.teal : p.textMuted);
        TextView statusTag = UiKit.label(ctx, badgeText, 11.5f, badgeFg, true);
        statusTag.setPadding(UiKit.dp(ctx, 10), UiKit.dp(ctx, 4), UiKit.dp(ctx, 10), UiKit.dp(ctx, 4));
        statusTag.setBackground(UiKit.pill(badgeBg, 0, 0));
        cxHead.addView(statusTag);
        cxCard.addView(cxHead);

        // Status / Verify Banner
        if (blocked) {
            LinearLayout warnBox = new LinearLayout(ctx);
            warnBox.setOrientation(LinearLayout.VERTICAL);
            warnBox.setPadding(UiKit.dp(ctx, 13), UiKit.dp(ctx, 11), UiKit.dp(ctx, 13), UiKit.dp(ctx, 11));
            warnBox.setBackground(UiKit.roundRect(p.dangerSoft, UiKit.dpf(ctx, 14f), 0, 0));
            String sum = (set.lastSyncSummary != null && !set.lastSyncSummary.isEmpty())
                    ? set.lastSyncSummary : "学习通触发了安全滑块验证，点此完成验证后自动续传。";
            String timeStr = formatIsoShort(set.lastSyncAt);
            warnBox.addView(UiKit.label(ctx, timeStr.isEmpty() ? sum : (sum + " · " + timeStr), 12.5f, p.danger, true));
            UiKit.attachPress(warnBox, SpringEngine.PRESS_ROW);
            warnBox.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                host.dismiss();
                if (cb != null) cb.onOpenSecurityVerify();
            });
            cxCard.addView(warnBox, marginTop(ctx, 10));

            TextView verifyCta = UiKit.pillButton(ctx, "去完成学习通安全验证", p.danger, 0xFFFFFFFF, 0, 42);
            verifyCta.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                host.dismiss();
                if (cb != null) cb.onOpenSecurityVerify();
            });
            cxCard.addView(verifyCta, marginTop(ctx, 9));
        } else if (set.lastSyncSummary != null && !set.lastSyncSummary.isEmpty()) {
            String timeStr = formatIsoShort(set.lastSyncAt);
            TextView sumTv = UiKit.label(ctx, timeStr.isEmpty() ? set.lastSyncSummary : (set.lastSyncSummary + " · " + timeStr),
                    12f, p.textSecondary, false);
            sumTv.setPadding(UiKit.dp(ctx, 12), UiKit.dp(ctx, 9), UiKit.dp(ctx, 12), UiKit.dp(ctx, 9));
            sumTv.setBackground(UiKit.roundRect(p.tonal, UiKit.dpf(ctx, 12f), 0, 0));
            cxCard.addView(sumTv, marginTop(ctx, 10));
        }

        String bgAt = formatIsoShort(store.getLastBgSyncAt());
        if (!bgAt.isEmpty()) {
            TextView bgTv = UiKit.label(ctx, "后台最近巡检：" + bgAt, 11.5f, p.textMuted, false);
            cxCard.addView(bgTv, marginTop(ctx, 7));
        }

        // Inline QR container (shown dynamically when user taps QR Login)
        LinearLayout qrBox = new LinearLayout(ctx);
        qrBox.setOrientation(LinearLayout.VERTICAL);
        qrBox.setGravity(Gravity.CENTER_HORIZONTAL);
        qrBox.setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 14), UiKit.dp(ctx, 14), UiKit.dp(ctx, 14));
        qrBox.setBackground(UiKit.roundRect(p.tonal, UiKit.dpf(ctx, 16f), 0, 0));
        qrBox.setVisibility(View.GONE);
        ImageView qrImg = new ImageView(ctx);
        qrImg.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qrImg.setBackground(UiKit.roundRect(0xFFFFFFFF, UiKit.dpf(ctx, 12f), 0, 0));
        qrImg.setPadding(UiKit.dp(ctx, 8), UiKit.dp(ctx, 8), UiKit.dp(ctx, 8), UiKit.dp(ctx, 8));
        qrBox.addView(qrImg, new LinearLayout.LayoutParams(UiKit.dp(ctx, 176), UiKit.dp(ctx, 176)));
        TextView qrHint = UiKit.label(ctx, "正在获取官方二维码…", 12.5f, p.textSecondary, true);
        qrHint.setGravity(Gravity.CENTER);
        qrBox.addView(qrHint, marginTop(ctx, 10));

        if (connected) {
            LinearLayout actRow = new LinearLayout(ctx);
            actRow.setOrientation(LinearLayout.HORIZONTAL);
            TextView smartBtn = UiKit.pillButton(ctx, "智能同步", p.inkBg, p.inkFg, 0, 38);
            smartBtn.setTextSize(12.5f);
            smartBtn.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                host.dismiss();
                if (cb != null) cb.onSmartSync();
            });
            actRow.addView(smartBtn, new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 38), 1f));

            TextView deepBtn = UiKit.pillButton(ctx, "深度全量", p.tonal, p.textPrimary, 0, 38);
            deepBtn.setTextSize(12.5f);
            deepBtn.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                host.dismiss();
                if (cb != null) cb.onDeepSync();
            });
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 38), 1f);
            dlp.leftMargin = UiKit.dp(ctx, 8);
            actRow.addView(deepBtn, dlp);

            TextView discBtn = UiKit.pillButton(ctx, "断开会话", p.dangerSoft, p.danger, 0, 38);
            discBtn.setTextSize(12.5f);
            discBtn.setOnClickListener(v -> {
                SpringEngine.hapticConfirm(v);
                if (cb != null) cb.onDisconnectChaoxing();
                host.dismiss();
            });
            LinearLayout.LayoutParams dclp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 38), 1f);
            dclp.leftMargin = UiKit.dp(ctx, 8);
            actRow.addView(discBtn, dclp);

            cxCard.addView(actRow, marginTop(ctx, 12));
        } else {
            // 4-Way Chaoxing Login Grid (2x2)
            LinearLayout row1 = new LinearLayout(ctx);
            row1.setOrientation(LinearLayout.HORIZONTAL);
            TextView webBtn = UiKit.pillButton(ctx, "官方网页登录", p.inkBg, p.inkFg, 0, 40);
            webBtn.setTextSize(13f);
            webBtn.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                host.dismiss();
                if (cb != null) cb.onOpenWebLogin();
            });
            row1.addView(webBtn, new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 40), 1f));

            TextView qrBtn = UiKit.pillButton(ctx, "扫码登录", p.tonal, p.textPrimary, 0, 40);
            qrBtn.setTextSize(13f);
            qrBtn.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                qrBox.setVisibility(View.VISIBLE);
                qrHint.setText("正在向学习通请求官方二维码…");
                bgExec.execute(() -> {
                    try {
                        ChaoxingSyncService.QrChallenge ch = cx.beginQrLogin();
                        mainHandler.post(() -> {
                            if (!alive[0]) return;
                            qrImg.setImageBitmap(ch.bitmap);
                            qrHint.setText("请使用学习通 App 扫一扫确认登录");
                            pollQrLoop(cx, bgExec, mainHandler, alive, qrHint, host, cb);
                        });
                    } catch (Exception e) {
                        mainHandler.post(() -> {
                            if (alive[0]) qrHint.setText(e.getMessage());
                        });
                    }
                });
            });
            LinearLayout.LayoutParams qblp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 40), 1f);
            qblp.leftMargin = UiKit.dp(ctx, 8);
            row1.addView(qrBtn, qblp);
            cxCard.addView(row1, marginTop(ctx, 12));

            LinearLayout row2 = new LinearLayout(ctx);
            row2.setOrientation(LinearLayout.HORIZONTAL);
            TextView pwdBtn = UiKit.pillButton(ctx, "账号密码登录", p.tonal, p.textPrimary, 0, 40);
            pwdBtn.setTextSize(13f);
            pwdBtn.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                showPasswordSmsLogin(ctx, host, store, cx, bgExec, false, cb);
            });
            row2.addView(pwdBtn, new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 40), 1f));

            TextView smsBtn = UiKit.pillButton(ctx, "短信验证码登录", p.tonal, p.textPrimary, 0, 40);
            smsBtn.setTextSize(13f);
            smsBtn.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                showPasswordSmsLogin(ctx, host, store, cx, bgExec, true, cb);
            });
            LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 40), 1f);
            sblp.leftMargin = UiKit.dp(ctx, 8);
            row2.addView(smsBtn, sblp);
            cxCard.addView(row2, marginTop(ctx, 8));
            cxCard.addView(qrBox, marginTop(ctx, 10));
        }

        // Auto sync toggle + interval
        cxCard.addView(UiKit.divider(ctx, p), marginTop(ctx, 14));
        cxCard.addView(toggleRow(ctx, "后台定时自动同步", "Android JobScheduler 后台静默巡检新通知",
                set.autoSyncEnabled, p, checked -> {
                    set.autoSyncEnabled = checked;
                    store.commit();
                    if (cb != null) cb.onSettingsMutated(false, true);
                }), marginTop(ctx, 12));

        LinearLayout intRow = new LinearLayout(ctx);
        intRow.setOrientation(LinearLayout.HORIZONTAL);
        intRow.setGravity(Gravity.CENTER_VERTICAL);
        intRow.addView(UiKit.label(ctx, "后台同步间隔（分钟，30–1440）", 12.5f, p.textSecondary, false),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        EditText intEt = new EditText(ctx);
        intEt.setInputType(InputType.TYPE_CLASS_NUMBER);
        intEt.setText(String.valueOf(set.syncIntervalMinutes));
        intEt.setGravity(Gravity.CENTER);
        intEt.setTextSize(13.5f);
        intEt.setTextColor(p.textPrimary);
        intEt.setBackground(UiKit.pill(p.tonal, 0, 0));
        intEt.setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 6), UiKit.dp(ctx, 14), UiKit.dp(ctx, 6));
        intEt.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus) {
                try {
                    int m = Math.max(30, Math.min(1440, Integer.parseInt(intEt.getText().toString().trim())));
                    set.syncIntervalMinutes = m;
                    intEt.setText(String.valueOf(m));
                    store.commit();
                    if (cb != null) cb.onSettingsMutated(false, true);
                } catch (Exception ignored) {
                    intEt.setText(String.valueOf(set.syncIntervalMinutes));
                }
            }
        });
        intRow.addView(intEt, new LinearLayout.LayoutParams(UiKit.dp(ctx, 84), UiKit.dp(ctx, 34)));
        cxCard.addView(intRow, marginTop(ctx, 10));

        cxCard.addView(toggleRow(ctx, "同步到新任务时推送通知", "发现新作业或考试时发送系统提醒",
                set.notifyNewTasksEnabled, p, checked -> {
                    set.notifyNewTasksEnabled = checked;
                    store.commit();
                }), marginTop(ctx, 12));

        // 7 Chaoxing kind visibility switches
        cxCard.addView(UiKit.divider(ctx, p), marginTop(ctx, 12));
        cxCard.addView(UiKit.label(ctx, "学习通同步类型显示开关", 12.5f, p.textSecondary, true), marginTop(ctx, 10));
        cxCard.addView(buildKindToggleGrid(ctx, store, p), marginTop(ctx, 8));

        // Date range filter
        cxCard.addView(toggleRow(ctx, "按日期范围筛选展示", "仅显示指定起止日期内的任务卡片",
                set.dateRangeEnabled, p, checked -> {
                    set.dateRangeEnabled = checked;
                    store.commit();
                }), marginTop(ctx, 12));

        LinearLayout drRow = new LinearLayout(ctx);
        drRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView startBtn = UiKit.pillButton(ctx, set.dateStart.isEmpty() ? "起始日期" : set.dateStart,
                p.tonal, p.textPrimary, 0, 34);
        startBtn.setTextSize(12f);
        startBtn.setOnClickListener(v -> pickDateOnly(ctx, set.dateStart, val -> {
            set.dateStart = val;
            startBtn.setText(val);
            store.commit();
        }));
        drRow.addView(startBtn, new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 34), 1f));

        TextView endBtn = UiKit.pillButton(ctx, set.dateEnd.isEmpty() ? "截止日期" : set.dateEnd,
                p.tonal, p.textPrimary, 0, 34);
        endBtn.setTextSize(12f);
        endBtn.setOnClickListener(v -> pickDateOnly(ctx, set.dateEnd, val -> {
            set.dateEnd = val;
            endBtn.setText(val);
            store.commit();
        }));
        LinearLayout.LayoutParams eblp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 34), 1f);
        eblp.leftMargin = UiKit.dp(ctx, 8);
        drRow.addView(endBtn, eblp);
        cxCard.addView(drRow, marginTop(ctx, 8));

        if (!set.ignoredTaskIds.isEmpty()) {
            TextView restoreIgnored = UiKit.pillButton(ctx,
                    "恢复已删除的学习通任务（" + set.ignoredTaskIds.size() + " 条屏蔽）",
                    p.tonal, p.textSecondary, 0, 36);
            restoreIgnored.setTextSize(12f);
            restoreIgnored.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                set.ignoredTaskIds.clear();
                store.commit();
                store.showToast("已清空忽略列表，下次同步将重新拉取", false);
                restoreIgnored.setVisibility(View.GONE);
            });
            cxCard.addView(restoreIgnored, marginTop(ctx, 10));
        }

        body.addView(cxCard);

        // ---------- Card 2: Local AlarmManager Reminders ----------
        LinearLayout remCard = cardBox(ctx, p);
        LinearLayout remHead = new LinearLayout(ctx);
        remHead.setOrientation(LinearLayout.HORIZONTAL);
        remHead.setGravity(Gravity.CENTER_VERTICAL);
        remHead.addView(UiKit.label(ctx, "本地定时提醒（ALARMMANAGER）", 13.5f, p.textPrimary, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        boolean granted = cb == null || cb.isNotificationPermissionGranted();
        TextView permTag = UiKit.label(ctx, granted ? "通知已授权" : "需授权通知", 11f,
                granted ? p.teal : p.orange, true);
        permTag.setPadding(UiKit.dp(ctx, 9), UiKit.dp(ctx, 4), UiKit.dp(ctx, 9), UiKit.dp(ctx, 4));
        permTag.setBackground(UiKit.pill(granted ? p.tealSoft : p.orangeSoft, 0, 0));
        remHead.addView(permTag);
        remCard.addView(remHead);

        remCard.addView(toggleRow(ctx, "每日学习汇总提醒", "每天定时播报待办与逾期条数，重启后自动恢复",
                set.dailyReminderEnabled, p, checked -> {
                    set.dailyReminderEnabled = checked;
                    store.commit();
                    if (cb != null) cb.onSettingsMutated(true, false);
                }), marginTop(ctx, 12));

        LinearLayout timeRow = new LinearLayout(ctx);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        timeRow.setGravity(Gravity.CENTER_VERTICAL);
        timeRow.addView(UiKit.label(ctx, "每日提醒时刻", 12.5f, p.textSecondary, false),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView timePickBtn = UiKit.pillButton(ctx, set.dailyReminderTime, p.tonal, p.textPrimary, 0, 34);
        timePickBtn.setOnClickListener(v -> {
            String[] parts = set.dailyReminderTime.split(":");
            int h = 20, m = 0;
            try { h = Integer.parseInt(parts[0]); m = Integer.parseInt(parts[1]); } catch (Exception ignored) {}
            new TimePickerDialog(ctx, (tp, hh, mm) -> {
                set.dailyReminderTime = DateUtils.pad2(hh) + ":" + DateUtils.pad2(mm);
                timePickBtn.setText(set.dailyReminderTime);
                store.commit();
                if (cb != null) cb.onSettingsMutated(true, false);
            }, h, m, true).show();
        });
        timeRow.addView(timePickBtn);
        remCard.addView(timeRow, marginTop(ctx, 10));

        remCard.addView(UiKit.divider(ctx, p), marginTop(ctx, 12));
        remCard.addView(toggleRow(ctx, "任务截止前闹钟提醒", "为近期未完成任务自动预约系统截止提醒",
                set.deadlineReminderEnabled, p, checked -> {
                    set.deadlineReminderEnabled = checked;
                    store.commit();
                    if (cb != null) cb.onSettingsMutated(true, false);
                }), marginTop(ctx, 12));

        remCard.addView(buildLeadTimeChips(ctx, store, p, cb), marginTop(ctx, 10));

        TextView testNotifBtn = UiKit.pillButton(ctx, "发送一条测试提醒通知", p.tonal, p.textPrimary, 0, 40);
        testNotifBtn.setOnClickListener(v -> {
            SpringEngine.hapticTick(v);
            if (cb != null) cb.onTestNotification();
        });
        remCard.addView(testNotifBtn, marginTop(ctx, 12));
        body.addView(remCard, marginTop(ctx, 12));

        // ---------- Card 3: Appearance, Calendar & Backup ----------
        LinearLayout appCard = cardBox(ctx, p);
        appCard.addView(UiKit.label(ctx, "外观、日历与备份", 14f, p.textPrimary, true));

        // Theme segmented control
        LinearLayout seg = new LinearLayout(ctx);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setPadding(UiKit.dp(ctx, 4), UiKit.dp(ctx, 4), UiKit.dp(ctx, 4), UiKit.dp(ctx, 4));
        seg.setBackground(UiKit.pill(p.tonal, 0, 0));
        String[][] themes = {{"system", "跟随系统"}, {"light", "浅色纸感"}, {"dark", "深色墨韵"}};
        for (int i = 0; i < themes.length; i++) {
            final String mode = themes[i][0];
            boolean active = mode.equals(set.themeMode);
            TextView tb = UiKit.label(ctx, themes[i][1], 12.5f, active ? p.textPrimary : p.textMuted, active);
            tb.setGravity(Gravity.CENTER);
            tb.setMinimumHeight(UiKit.dp(ctx, 34));
            if (active) tb.setBackground(UiKit.pill(p.surfaceElevated, 0, 0));
            tb.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                set.themeMode = mode;
                store.commit();
                host.dismiss();
            });
            seg.addView(tb, new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 34), 1f));
        }
        appCard.addView(seg, marginTop(ctx, 10));

        LinearLayout calRow = new LinearLayout(ctx);
        calRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView expCal = UiKit.pillButton(ctx, "考试导出日历", p.tonal, p.textPrimary, 0, 38);
        expCal.setTextSize(12.5f);
        expCal.setOnClickListener(v -> {
            SpringEngine.hapticTick(v);
            if (cb != null) cb.onExportAllExamsCalendar();
        });
        calRow.addView(expCal, new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 38), 1f));

        TextView resetCal = UiKit.pillButton(ctx, "重置日历标记", p.tonal, p.textSecondary, 0, 38);
        resetCal.setTextSize(12.5f);
        resetCal.setOnClickListener(v -> {
            SpringEngine.hapticTick(v);
            if (cb != null) cb.onResetCalendarMarkers();
        });
        LinearLayout.LayoutParams rclp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 38), 1f);
        rclp.leftMargin = UiKit.dp(ctx, 8);
        calRow.addView(resetCal, rclp);
        appCard.addView(calRow, marginTop(ctx, 10));

        LinearLayout bakRow = new LinearLayout(ctx);
        bakRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView expBak = UiKit.pillButton(ctx, "导出 JSON 备份", p.tonal, p.textPrimary, 0, 38);
        expBak.setTextSize(12.5f);
        expBak.setOnClickListener(v -> {
            SpringEngine.hapticTick(v);
            host.dismiss();
            if (cb != null) cb.onExportBackup();
        });
        bakRow.addView(expBak, new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 38), 1f));

        TextView impBak = UiKit.pillButton(ctx, "导入 JSON 备份", p.tonal, p.textPrimary, 0, 38);
        impBak.setTextSize(12.5f);
        impBak.setOnClickListener(v -> {
            SpringEngine.hapticTick(v);
            host.dismiss();
            if (cb != null) cb.onImportBackup();
        });
        LinearLayout.LayoutParams iblp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 38), 1f);
        iblp.leftMargin = UiKit.dp(ctx, 8);
        bakRow.addView(impBak, iblp);
        appCard.addView(bakRow, marginTop(ctx, 8));

        final boolean[] resetArmed = {false};
        TextView resetBtn = UiKit.pillButton(ctx, "清空全部本地数据", p.dangerSoft, p.danger, 0, 40);
        resetBtn.setOnClickListener(v -> {
            if (!resetArmed[0]) {
                resetArmed[0] = true;
                SpringEngine.hapticTick(v);
                resetBtn.setText("再次点击确认清空全部数据与会话");
                resetBtn.setBackground(UiKit.pill(p.danger, 0, 0));
                resetBtn.setTextColor(0xFFFFFFFF);
            } else {
                SpringEngine.hapticConfirm(v);
                host.dismiss();
                if (cb != null) cb.onFactoryReset();
            }
        });
        appCard.addView(resetBtn, marginTop(ctx, 10));
        body.addView(appCard, marginTop(ctx, 12));

        // ---------- Card 4: Privacy & About ----------
        LinearLayout privCard = cardBox(ctx, p);
        LinearLayout privHead = new LinearLayout(ctx);
        privHead.setOrientation(LinearLayout.HORIZONTAL);
        privHead.addView(UiKit.label(ctx, "隐私合规与关于", 14f, p.textPrimary, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        privHead.addView(UiKit.label(ctx, "v" + AppModels.APP_VERSION + " Native", 12f, p.textMuted, false));
        privCard.addView(privHead);

        LinearLayout docRow = new LinearLayout(ctx);
        docRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView ppBtn = UiKit.pillButton(ctx, "《隐私政策》", p.tonal, p.textPrimary, 0, 38);
        ppBtn.setTextSize(12.5f);
        ppBtn.setOnClickListener(v -> showLegalDoc(ctx, host, "privacy", p));
        docRow.addView(ppBtn, new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 38), 1f));

        TextView tosBtn = UiKit.pillButton(ctx, "《用户协议》", p.tonal, p.textPrimary, 0, 38);
        tosBtn.setTextSize(12.5f);
        tosBtn.setOnClickListener(v -> showLegalDoc(ctx, host, "terms", p));
        LinearLayout.LayoutParams tolp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 38), 1f);
        tolp.leftMargin = UiKit.dp(ctx, 8);
        docRow.addView(tosBtn, tolp);
        privCard.addView(docRow, marginTop(ctx, 10));
        body.addView(privCard, marginTop(ctx, 12));

        host.showSheet("设置与同步中心", "纯原生架构 · 数据完全保存在本机", body, p, () -> {
            alive[0] = false;
            cx.abandonQr();
        });
    }

    private static void pollQrLoop(
            ChaoxingSyncService cx, ExecutorService bgExec, Handler mainHandler,
            boolean[] alive, TextView qrHint, BottomSheetHost host, Callbacks cb) {
        mainHandler.postDelayed(() -> {
            if (!alive[0]) return;
            bgExec.execute(() -> {
                try {
                    ChaoxingSyncService.QrPollResult r = cx.pollQrLogin();
                    mainHandler.post(() -> {
                        if (!alive[0]) return;
                        qrHint.setText(r.message);
                        if ("confirmed".equals(r.state)) {
                            host.dismiss();
                            if (cb != null) cb.onChaoxingLoggedIn();
                        } else if ("waiting".equals(r.state) || "scanned".equals(r.state)) {
                            pollQrLoop(cx, bgExec, mainHandler, alive, qrHint, host, cb);
                        }
                    });
                } catch (Exception e) {
                    mainHandler.post(() -> {
                        if (alive[0]) qrHint.setText(e.getMessage());
                    });
                }
            });
        }, 2800L);
    }

    // ==================== 2. Password / SMS Login Sheet ====================
    public static void showPasswordSmsLogin(
            Context ctx, BottomSheetHost host, AppStore store,
            ChaoxingSyncService cx, ExecutorService bgExec, boolean smsMode, Callbacks cb) {
        ThemeTokens.Palette p = store.palette();
        Handler mainHandler = new Handler(Looper.getMainLooper());

        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);

        body.addView(UiKit.label(ctx, smsMode ? "11 位手机号" : "手机号 / 学习通账号", 12f, p.textSecondary, true));
        EditText accEt = new EditText(ctx);
        accEt.setHint(smsMode ? "请输入 11 位手机号" : "请输入手机号或学号");
        accEt.setInputType(smsMode ? InputType.TYPE_CLASS_PHONE : InputType.TYPE_CLASS_TEXT);
        accEt.setSingleLine(true);
        accEt.setTextSize(14f);
        accEt.setTextColor(p.textPrimary);
        accEt.setHintTextColor(p.textMuted);
        accEt.setBackground(UiKit.roundRect(p.input, UiKit.dpf(ctx, 14f), 0, 0));
        accEt.setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 12), UiKit.dp(ctx, 14), UiKit.dp(ctx, 12));
        body.addView(accEt, marginTop(ctx, 6));

        body.addView(UiKit.label(ctx, smsMode ? "6 位短信验证码" : "登录密码（本地 AES 直连官方）", 12f, p.textSecondary, true),
                marginTop(ctx, 12));

        LinearLayout secRow = new LinearLayout(ctx);
        secRow.setOrientation(LinearLayout.HORIZONTAL);
        secRow.setGravity(Gravity.CENTER_VERTICAL);
        EditText secEt = new EditText(ctx);
        secEt.setHint(smsMode ? "6 位数字验证码" : "请输入密码");
        secEt.setInputType(smsMode ? InputType.TYPE_CLASS_NUMBER
                : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
        secEt.setSingleLine(true);
        secEt.setTextSize(14f);
        secEt.setTextColor(p.textPrimary);
        secEt.setHintTextColor(p.textMuted);
        secEt.setBackground(UiKit.roundRect(p.input, UiKit.dpf(ctx, 14f), 0, 0));
        secEt.setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 12), UiKit.dp(ctx, 14), UiKit.dp(ctx, 12));
        secRow.addView(secEt, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView errTv = UiKit.label(ctx, "", 12f, p.danger, true);
        errTv.setVisibility(View.GONE);

        if (smsMode) {
            TextView sendBtn = UiKit.pillButton(ctx, "获取验证码", p.tonal, p.textPrimary, 0, 44);
            sendBtn.setTextSize(12.5f);
            sendBtn.setOnClickListener(v -> {
                String phone = accEt.getText().toString().trim();
                sendBtn.setEnabled(false);
                sendBtn.setText("发送中…");
                errTv.setVisibility(View.GONE);
                bgExec.execute(() -> {
                    try {
                        String msg = cx.requestSmsCode(phone);
                        mainHandler.post(() -> {
                            sendBtn.setEnabled(true);
                            sendBtn.setText("重新发送");
                            store.showToast(msg, false);
                        });
                    } catch (Exception e) {
                        mainHandler.post(() -> {
                            sendBtn.setEnabled(true);
                            sendBtn.setText("获取验证码");
                            errTv.setText(e.getMessage());
                            errTv.setVisibility(View.VISIBLE);
                        });
                    }
                });
            });
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, UiKit.dp(ctx, 44));
            slp.leftMargin = UiKit.dp(ctx, 8);
            secRow.addView(sendBtn, slp);
        }
        body.addView(secRow, marginTop(ctx, 6));
        body.addView(errTv, marginTop(ctx, 8));

        TextView submitBtn = UiKit.pillButton(ctx, "直连登录学习通", p.inkBg, p.inkFg, 0, 46);
        submitBtn.setOnClickListener(v -> {
            String u = accEt.getText().toString().trim();
            String s = secEt.getText().toString().trim();
            submitBtn.setEnabled(false);
            submitBtn.setText("正在登录…");
            errTv.setVisibility(View.GONE);
            bgExec.execute(() -> {
                try {
                    if (smsMode) cx.loginBySmsCode(u, s);
                    else cx.loginByPassword(u, s);
                    mainHandler.post(() -> {
                        host.dismiss();
                        if (cb != null) cb.onChaoxingLoggedIn();
                    });
                } catch (Exception e) {
                    mainHandler.post(() -> {
                        submitBtn.setEnabled(true);
                        submitBtn.setText("直连登录学习通");
                        errTv.setText(e.getMessage());
                        errTv.setVisibility(View.VISIBLE);
                    });
                }
            });
        });
        body.addView(submitBtn, marginTop(ctx, 16));

        TextView webAlt = UiKit.pillButton(ctx, "触发滑块？改用官方网页登录", p.tonal, p.textSecondary, 0, 40);
        webAlt.setTextSize(12.5f);
        webAlt.setOnClickListener(v -> {
            host.dismiss();
            if (cb != null) cb.onOpenWebLogin();
        });
        body.addView(webAlt, marginTop(ctx, 8));

        host.showSheet(smsMode ? "学习通短信验证码登录" : "学习通账号密码登录",
                "仅在内存中加密直传官方接口，绝不落盘密码", body, p, null);
    }

    // ==================== 3. Notices Inbox Sheet ====================
    public static void showNotices(Context ctx, BottomSheetHost host, AppStore store, Callbacks cb) {
        ThemeTokens.Palette p = store.palette();
        List<NoticeItem> list = store.getState().notices;
        store.markNoticesSeen();

        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);

        if (list == null || list.isEmpty()) {
            LinearLayout empty = new LinearLayout(ctx);
            empty.setOrientation(LinearLayout.VERTICAL);
            empty.setGravity(Gravity.CENTER_HORIZONTAL);
            empty.setPadding(0, UiKit.dp(ctx, 28), 0, UiKit.dp(ctx, 28));
            empty.addView(UiKit.iconView(ctx, R.drawable.ic_inbox_box, 36, p.textMuted));
            TextView et = UiKit.label(ctx, "暂无学习通通知", 14.5f, p.textPrimary, true);
            empty.addView(et, marginTop(ctx, 10));
            empty.addView(UiKit.label(ctx, "同步学习通后，课程通知会自动汇总在这里", 12f, p.textMuted, false), marginTop(ctx, 4));
            body.addView(empty);
        } else {
            for (int i = 0; i < list.size(); i++) {
                NoticeItem n = list.get(i);
                LinearLayout card = new LinearLayout(ctx);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 12), UiKit.dp(ctx, 14), UiKit.dp(ctx, 12));
                card.setBackground(UiKit.roundRect(p.tonal, UiKit.dpf(ctx, 16f), 0, 0));

                card.addView(UiKit.label(ctx, n.title, 14f, p.textPrimary, true));
                if (n.content != null && !n.content.isEmpty()) {
                    TextView ct = UiKit.label(ctx, n.content, 12.5f, p.textSecondary, false);
                    ct.setMaxLines(4);
                    ct.setEllipsize(TextUtils.TruncateAt.END);
                    card.addView(ct, marginTop(ctx, 4));
                }
                String meta = (n.sender != null && !n.sender.isEmpty() ? (n.sender + " · ") : "")
                        + (n.atSec > 0 ? DateUtils.formatDateTime(n.atSec * 1000L) : "");
                if (!meta.isEmpty()) {
                    card.addView(UiKit.label(ctx, meta, 11f, p.textMuted, false), marginTop(ctx, 6));
                }
                if (n.url != null && !n.url.isEmpty()) {
                    UiKit.attachPress(card, SpringEngine.PRESS_ROW);
                    card.setOnClickListener(v -> {
                        SpringEngine.hapticTick(v);
                        host.dismiss();
                        if (cb != null) cb.onOpenNoticeUrl(n);
                    });
                }
                body.addView(card, i == 0 ? new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT) : marginTop(ctx, 8));
            }
        }

        host.showSheet("学习通消息收件箱", "共 " + (list != null ? list.size() : 0) + " 条通知", body, p, null);
    }

    // ==================== 4. Privacy Consent Gate & Legal Doc ====================
    public static void showPrivacyConsent(Context ctx, BottomSheetHost host, ThemeTokens.Palette p, Callbacks cb) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);

        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout badge = new FrameLayout(ctx);
        badge.setBackground(UiKit.gradCircle(ThemeTokens.MESH_SKINS[0].gradStart,
                ThemeTokens.MESH_SKINS[0].gradEnd, 0, 0));
        badge.addView(UiKit.iconView(ctx, R.drawable.ic_spark, 18, ThemeTokens.MESH_SKINS[0].inkPrimary),
                new FrameLayout.LayoutParams(UiKit.dp(ctx, 18), UiKit.dp(ctx, 18), Gravity.CENTER));
        head.addView(badge, new LinearLayout.LayoutParams(UiKit.dp(ctx, 38), UiKit.dp(ctx, 38)));

        LinearLayout tc = new LinearLayout(ctx);
        tc.setOrientation(LinearLayout.VERTICAL);
        tc.addView(UiKit.label(ctx, "欢迎使用差点忘了", 18f, p.textPrimary, true));
        tc.addView(UiKit.label(ctx, "隐私保护与本地数据声明", 12f, p.textMuted, false));
        LinearLayout.LayoutParams tclp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tclp.leftMargin = UiKit.dp(ctx, 12);
        head.addView(tc, tclp);
        root.addView(head);

        TextView summary = UiKit.label(ctx,
                "本应用为纯本机运行的学习任务卡片与考试提醒工具：\n"
                + "• 任务、进度与 90 天统计仅存储在您的手机本机，无开发者服务器。\n"
                + "• 仅当您主动连接学习通时，直连官方 HTTPS 接口只读同步，绝不代签或绕过安全验证。\n"
                + "• 同意后即可使用完整功能、系统提醒与学习通同步。",
                13f, p.textSecondary, false);
        summary.setLineSpacing(UiKit.dpf(ctx, 3.5f), 1f);
        root.addView(summary, marginTop(ctx, 14));

        LinearLayout links = new LinearLayout(ctx);
        links.setOrientation(LinearLayout.HORIZONTAL);
        TextView pp = UiKit.pillButton(ctx, "阅读《隐私政策》", p.tonal, p.textPrimary, 0, 34);
        pp.setTextSize(12f);
        pp.setOnClickListener(v -> showLegalDoc(ctx, host, "privacy", p, () -> showPrivacyConsent(ctx, host, p, cb)));
        links.addView(pp, new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 34), 1f));

        TextView tos = UiKit.pillButton(ctx, "阅读《用户协议》", p.tonal, p.textPrimary, 0, 34);
        tos.setTextSize(12f);
        tos.setOnClickListener(v -> showLegalDoc(ctx, host, "terms", p, () -> showPrivacyConsent(ctx, host, p, cb)));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 34), 1f);
        tlp.leftMargin = UiKit.dp(ctx, 8);
        links.addView(tos, tlp);
        root.addView(links, marginTop(ctx, 14));

        TextView accept = UiKit.pillButton(ctx, "同意并进入差点忘了", p.inkBg, p.inkFg, 0, 44);
        accept.setOnClickListener(v -> {
            SpringEngine.hapticConfirm(v);
            host.dismiss();
            if (cb != null) cb.onAcceptPrivacy();
        });
        root.addView(accept, marginTop(ctx, 14));

        TextView decline = UiKit.pillButton(ctx, "暂不同意并退出", p.tonal, p.textMuted, 0, 38);
        decline.setTextSize(12.5f);
        decline.setOnClickListener(v -> {
            if (cb != null) cb.onDeclinePrivacy();
        });
        root.addView(decline, marginTop(ctx, 8));

        host.showDialog(root, p, true, null);
    }

    public static void showLegalDoc(Context ctx, BottomSheetHost host, String kind, ThemeTokens.Palette p) {
        showLegalDoc(ctx, host, kind, p, null);
    }

    private static void showLegalDoc(Context ctx, BottomSheetHost host, String kind, ThemeTokens.Palette p, Runnable onClose) {
        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);
        TextView tv = UiKit.label(ctx, PrivacyDocs.body(kind), 13.5f, p.textSecondary, false);
        tv.setLineSpacing(UiKit.dpf(ctx, 4f), 1f);
        body.addView(tv);
        TextView ok = UiKit.pillButton(ctx, "我已知晓", p.inkBg, p.inkFg, 0, 42);
        ok.setOnClickListener(v -> host.dismiss());
        body.addView(ok, marginTop(ctx, 16));
        host.showSheet(PrivacyDocs.title(kind), "更新日期：" + AppModels.PRIVACY_VERSION, body, p, onClose);
    }

    // ==================== Helpers ====================
    private static LinearLayout buildKindToggleGrid(Context ctx, AppStore store, ThemeTokens.Palette p) {
        AppSettings s = store.getState().settings;
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);

        String[][] defs = {
            {"homework", "作业"}, {"exam", "考试"}, {"chapter", "章节"},
            {"quiz", "练习/测验"}, {"topic", "讨论"}, {"sign", "签到"}, {"notice", "通知"}
        };
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < defs.length; i++) {
            if (i == 4) {
                wrap.addView(row);
                row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = UiKit.dp(ctx, 7);
                wrap.addView(row, rlp);
            }
            final String key = defs[i][0];
            boolean on = getKindEnabled(s, key);
            TextView chip = UiKit.pillButton(ctx, defs[i][1], on ? p.inkBg : p.tonal,
                    on ? p.inkFg : p.textSecondary, 0, 32);
            chip.setTextSize(12f);
            chip.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                boolean next = !getKindEnabled(s, key);
                setKindEnabled(s, key, next);
                chip.setBackground(UiKit.pill(next ? p.inkBg : p.tonal, 0, 0));
                chip.setTextColor(next ? p.inkFg : p.textSecondary);
                store.commit();
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, UiKit.dp(ctx, 32));
            if (i != 0 && i != 4) clp.leftMargin = UiKit.dp(ctx, 7);
            row.addView(chip, clp);
        }
        if (wrap.getChildCount() == 0) wrap.addView(row);
        return wrap;
    }

    private static boolean getKindEnabled(AppSettings s, String k) {
        switch (k) {
            case "homework": return s.showChaoxingHomework;
            case "exam": return s.showChaoxingExam;
            case "chapter": return s.showChaoxingChapter;
            case "quiz": return s.showChaoxingQuiz;
            case "topic": return s.showChaoxingTopic;
            case "sign": return s.showChaoxingSign;
            default: return s.showChaoxingNotice;
        }
    }

    private static void setKindEnabled(AppSettings s, String k, boolean v) {
        switch (k) {
            case "homework": s.showChaoxingHomework = v; break;
            case "exam": s.showChaoxingExam = v; break;
            case "chapter": s.showChaoxingChapter = v; break;
            case "quiz": s.showChaoxingQuiz = v; break;
            case "topic": s.showChaoxingTopic = v; break;
            case "sign": s.showChaoxingSign = v; break;
            default: s.showChaoxingNotice = v; break;
        }
    }

    private static LinearLayout buildLeadTimeChips(
            Context ctx, AppStore store, ThemeTokens.Palette p, Callbacks cb) {
        AppSettings s = store.getState().settings;
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);

        int[] opts = AppModels.LEAD_OPTIONS;
        TextView[] btns = new TextView[opts.length];
        Runnable refresh = () -> {
            for (int i = 0; i < opts.length; i++) {
                boolean active = s.reminderLeadMinutes == opts[i];
                btns[i].setBackground(UiKit.pill(active ? p.inkBg : p.tonal, 0, 0));
                btns[i].setTextColor(active ? p.inkFg : p.textSecondary);
            }
        };

        LinearLayout row1 = new LinearLayout(ctx);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout row2 = new LinearLayout(ctx);
        row2.setOrientation(LinearLayout.HORIZONTAL);

        for (int i = 0; i < opts.length; i++) {
            final int mins = opts[i];
            String lbl = mins >= 1440 ? "提前 1 天"
                    : (mins >= 60 ? ("提前 " + (mins / 60) + " 小时") : ("提前 " + mins + " 分"));
            TextView b = UiKit.pillButton(ctx, lbl, p.tonal, p.textSecondary, 0, 32);
            b.setTextSize(11.5f);
            b.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                s.reminderLeadMinutes = mins;
                store.commit();
                refresh.run();
                if (cb != null) cb.onSettingsMutated(true, false);
            });
            btns[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 32), 1f);
            if (i % 3 != 0) lp.leftMargin = UiKit.dp(ctx, 7);
            (i < 3 ? row1 : row2).addView(b, lp);
        }
        refresh.run();
        wrap.addView(row1);
        wrap.addView(row2, marginTop(ctx, 7));
        return wrap;
    }

    private static LinearLayout toggleRow(
            Context ctx, String title, String sub, boolean initial,
            ThemeTokens.Palette p, UiKit.ToggleSwitchView.OnToggleListener l) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(UiKit.label(ctx, title, 14f, p.textPrimary, true));
        TextView stv = UiKit.label(ctx, sub, 11.5f, p.textMuted, false);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = UiKit.dp(ctx, 2);
        col.addView(stv, slp);
        row.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        UiKit.ToggleSwitchView sw = new UiKit.ToggleSwitchView(ctx, initial, p, l);
        LinearLayout.LayoutParams swlp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 48), UiKit.dp(ctx, 28));
        swlp.leftMargin = UiKit.dp(ctx, 12);
        row.addView(sw, swlp);
        return row;
    }

    private static LinearLayout cardBox(Context ctx, ThemeTokens.Palette p) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(UiKit.dp(ctx, 16), UiKit.dp(ctx, 15), UiKit.dp(ctx, 16), UiKit.dp(ctx, 15));
        card.setBackground(UiKit.roundRect(p.surface, UiKit.dpf(ctx, 22f),
                Math.max(1, UiKit.dp(ctx, 0.8f)), p.border));
        return card;
    }

    private static void pickDateOnly(Context ctx, String current, DateCallback cb) {
        Calendar c = Calendar.getInstance();
        long ms = DateUtils.parseDueMs(current);
        if (ms > 0) c.setTimeInMillis(ms);
        new DatePickerDialog(ctx, (dp, y, mo, d) -> {
            cb.onPicked(y + "-" + DateUtils.pad2(mo + 1) + "-" + DateUtils.pad2(d));
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show();
    }

    private interface DateCallback { void onPicked(String ymd); }

    private static String formatIsoShort(String iso) {
        long ms = DateUtils.parseDueMs(iso);
        return ms > 0 ? DateUtils.formatDateTime(ms) : "";
    }

    private static LinearLayout.LayoutParams marginTop(Context ctx, int dp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = UiKit.dp(ctx, dp);
        return lp;
    }
}
