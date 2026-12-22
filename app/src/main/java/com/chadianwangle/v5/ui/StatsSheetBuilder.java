package com.chadianwangle.v5.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.chadianwangle.v5.R;
import com.chadianwangle.v5.core.SpringEngine;
import com.chadianwangle.v5.core.TaskLogic;
import com.chadianwangle.v5.core.ThemeTokens;
import com.chadianwangle.v5.model.AppModels.AppState;
import com.chadianwangle.v5.model.AppModels.CategoryStat;
import com.chadianwangle.v5.model.AppModels.DayBar;
import com.chadianwangle.v5.model.AppModels.TaskItem;
import com.chadianwangle.v5.model.AppModels.TaskStats;

import java.util.ArrayList;
import java.util.List;

/**
 * Native 7-Day Learning Stats & Momentum Sheet.
 * - Animated Canvas completion ring (0 -> progress%)
 * - Streak flame pill + 4 KPI cards
 * - Animated 7-day vertical bar chart (bars grow smoothly on appear)
 * - Category progress breakdown bars + quick CTAs
 */
public final class StatsSheetBuilder {

    public interface Callbacks {
        void onStartFocus();
        void onOpenCatalog();
    }

    private StatsSheetBuilder() {}

    public static void show(Context ctx, BottomSheetHost host, AppState state, ThemeTokens.Palette p, Callbacks cb) {
        long now = System.currentTimeMillis();
        List<TaskItem> visible = new ArrayList<>();
        for (TaskItem t : state.tasks) {
            if (TaskLogic.passesSettingsVisibility(t, state.settings)) visible.add(t);
        }
        TaskStats stats = TaskLogic.computeStats(visible, now);
        List<DayBar> week = TaskLogic.buildWeekBars(state.dailyLogs, now);
        int streak = TaskLogic.computeStreakDays(state.dailyLogs, now);
        List<CategoryStat> cats = TaskLogic.buildCategoryBreakdown(visible);

        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);

        // 1. Hero Ring + Streak Card
        LinearLayout heroCard = new LinearLayout(ctx);
        heroCard.setOrientation(LinearLayout.HORIZONTAL);
        heroCard.setGravity(Gravity.CENTER_VERTICAL);
        heroCard.setPadding(UiKit.dp(ctx, 18), UiKit.dp(ctx, 16), UiKit.dp(ctx, 18), UiKit.dp(ctx, 16));
        heroCard.setBackground(UiKit.roundRect(p.tonal, UiKit.dpf(ctx, 22f),
                Math.max(1, UiKit.dp(ctx, 0.6f)), p.border));

        FrameLayout ringWrap = new FrameLayout(ctx);
        AnimatedRingView ring = new AnimatedRingView(ctx, p, stats.progress / 100f);
        ringWrap.addView(ring, new FrameLayout.LayoutParams(UiKit.dp(ctx, 84), UiKit.dp(ctx, 84), Gravity.CENTER));
        TextView pctTv = UiKit.label(ctx, stats.progress + "%", 20f, p.textPrimary, true);
        ringWrap.addView(pctTv, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        heroCard.addView(ringWrap, new LinearLayout.LayoutParams(UiKit.dp(ctx, 84), UiKit.dp(ctx, 84)));

        LinearLayout heroMeta = new LinearLayout(ctx);
        heroMeta.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams hmlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        hmlp.leftMargin = UiKit.dp(ctx, 16);

        LinearLayout streakPill = new LinearLayout(ctx);
        streakPill.setOrientation(LinearLayout.HORIZONTAL);
        streakPill.setGravity(Gravity.CENTER_VERTICAL);
        streakPill.setPadding(UiKit.dp(ctx, 10), UiKit.dp(ctx, 4), UiKit.dp(ctx, 10), UiKit.dp(ctx, 4));
        streakPill.setBackground(UiKit.pill(p.orangeSoft, 0, 0));
        ImageView flameIc = UiKit.iconView(ctx, R.drawable.ic_flame, 13, p.orange);
        streakPill.addView(flameIc);
        TextView streakTv = UiKit.label(ctx, "连续打卡 " + streak + " 天", 11.5f, p.orange, true);
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        stlp.leftMargin = UiKit.dp(ctx, 5);
        streakPill.addView(streakTv, stlp);
        heroMeta.addView(streakPill, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView headline = UiKit.label(ctx, "综合学习进度 " + stats.progress + "%", 16f, p.textPrimary, true);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = UiKit.dp(ctx, 7);
        heroMeta.addView(headline, hlp);

        TextView detail = UiKit.label(ctx, "已完成 " + stats.done + " / " + stats.total + " 项 · 48h 临近 " + stats.soon + " 项",
                12f, p.textSecondary, false);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = UiKit.dp(ctx, 3);
        heroMeta.addView(detail, dlp);

        heroCard.addView(heroMeta, hmlp);
        body.addView(heroCard, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // 2. 4 KPI Tiles
        LinearLayout kpiRow = new LinearLayout(ctx);
        kpiRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams krlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        krlp.topMargin = UiKit.dp(ctx, 12);

        String[] kLabels = {"待办", "已完成", "今日到期", "已逾期"};
        int[] kVals = {stats.todo, stats.done, stats.today, stats.overdue};
        int[] kColors = {p.textPrimary, p.teal, p.orange, stats.overdue > 0 ? p.danger : p.textMuted};
        for (int i = 0; i < 4; i++) {
            LinearLayout tile = new LinearLayout(ctx);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setPadding(UiKit.dp(ctx, 8), UiKit.dp(ctx, 12), UiKit.dp(ctx, 8), UiKit.dp(ctx, 12));
            tile.setBackground(UiKit.roundRect(p.tonal, UiKit.dpf(ctx, 16f), 0, 0));
            tile.addView(UiKit.label(ctx, String.valueOf(kVals[i]), 20f, kColors[i], true));
            TextView kl = UiKit.label(ctx, kLabels[i], 11f, p.textMuted, false);
            LinearLayout.LayoutParams kllp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            kllp.topMargin = UiKit.dp(ctx, 3);
            tile.addView(kl, kllp);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) tlp.leftMargin = UiKit.dp(ctx, 8);
            kpiRow.addView(tile, tlp);
        }
        body.addView(kpiRow, krlp);

        // 3. 7-Day Trend Bar Chart
        LinearLayout weekCard = new LinearLayout(ctx);
        weekCard.setOrientation(LinearLayout.VERTICAL);
        weekCard.setPadding(UiKit.dp(ctx, 16), UiKit.dp(ctx, 14), UiKit.dp(ctx, 16), UiKit.dp(ctx, 14));
        weekCard.setBackground(UiKit.roundRect(p.tonal, UiKit.dpf(ctx, 20f), 0, 0));
        LinearLayout.LayoutParams wclp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        wclp.topMargin = UiKit.dp(ctx, 12);

        weekCard.addView(UiKit.label(ctx, "近 7 天完成趋势", 13.5f, p.textPrimary, true));

        LinearLayout barsRow = new LinearLayout(ctx);
        barsRow.setOrientation(LinearLayout.HORIZONTAL);
        barsRow.setGravity(Gravity.BOTTOM);
        LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, UiKit.dp(ctx, 112));
        brlp.topMargin = UiKit.dp(ctx, 12);

        int maxBarH = UiKit.dp(ctx, 74);
        for (int i = 0; i < week.size(); i++) {
            DayBar db = week.get(i);
            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);

            TextView valTv = UiKit.label(ctx, db.progress > 0 ? (db.progress + "%") : "", 9.5f,
                    db.isToday ? p.textPrimary : p.textMuted, db.isToday);
            col.addView(valTv);

            int targetH = Math.max(UiKit.dp(ctx, 6), Math.round(maxBarH * (db.progress / 100f)));
            View bar = new View(ctx);
            bar.setBackground(UiKit.roundRect(db.isToday ? (p.dark ? p.accent : p.inkBg)
                    : ThemeTokens.withAlpha(p.textMuted, 0.32f), UiKit.dpf(ctx, 7f), 0, 0));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 20), targetH);
            blp.topMargin = UiKit.dp(ctx, 4);
            col.addView(bar, blp);

            // Staggered grow-up animation (pivot at bottom!)
            bar.setPivotY(targetH);
            bar.setScaleY(0.08f);
            bar.animate().scaleY(1f).setStartDelay(50L + i * 32L)
                    .setDuration(320).setInterpolator(SpringEngine.EASE_OUT).start();

            TextView dayTv = UiKit.label(ctx, db.isToday ? "今" : db.label, 11f,
                    db.isToday ? p.textPrimary : p.textMuted, db.isToday);
            LinearLayout.LayoutParams dtlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            dtlp.topMargin = UiKit.dp(ctx, 6);
            col.addView(dayTv, dtlp);

            barsRow.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        }
        weekCard.addView(barsRow, brlp);
        body.addView(weekCard, wclp);

        // 4. Category Breakdown
        if (!cats.isEmpty()) {
            LinearLayout catCard = new LinearLayout(ctx);
            catCard.setOrientation(LinearLayout.VERTICAL);
            catCard.setPadding(UiKit.dp(ctx, 16), UiKit.dp(ctx, 14), UiKit.dp(ctx, 16), UiKit.dp(ctx, 14));
            catCard.setBackground(UiKit.roundRect(p.tonal, UiKit.dpf(ctx, 20f), 0, 0));
            LinearLayout.LayoutParams cclp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cclp.topMargin = UiKit.dp(ctx, 12);

            catCard.addView(UiKit.label(ctx, "分类进度分布", 13.5f, p.textPrimary, true));
            for (CategoryStat cs : cats) {
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = UiKit.dp(ctx, 10);

                LinearLayout top = new LinearLayout(ctx);
                top.setOrientation(LinearLayout.HORIZONTAL);
                top.addView(UiKit.label(ctx, cs.label, 12.5f, p.textPrimary, true),
                        new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                top.addView(UiKit.label(ctx, cs.done + "/" + cs.total, 12f, p.textMuted, false));
                row.addView(top);

                FrameLayout track = new FrameLayout(ctx);
                track.setBackground(UiKit.pill(p.surface, 0, 0));
                float ratio = cs.total > 0 ? (cs.done / (float) cs.total) : 0f;
                View fill = new View(ctx);
                fill.setBackground(UiKit.pill(p.dark ? p.accent : p.inkBg, 0, 0));
                LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, UiKit.dp(ctx, 6));
                trlp.topMargin = UiKit.dp(ctx, 5);
                track.addView(fill, new FrameLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT));
                track.post(() -> {
                    int w = Math.max(ratio > 0f ? UiKit.dp(ctx, 8) : 0, Math.round(track.getWidth() * ratio));
                    FrameLayout.LayoutParams flp = (FrameLayout.LayoutParams) fill.getLayoutParams();
                    flp.width = w;
                    fill.setLayoutParams(flp);
                });
                row.addView(track, trlp);
                catCard.addView(row, rlp);
            }
            body.addView(catCard, cclp);
        }

        // 5. Action CTAs
        LinearLayout ctaRow = new LinearLayout(ctx);
        ctaRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams crlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        crlp.topMargin = UiKit.dp(ctx, 14);

        TextView focusBtn = UiKit.pillButton(ctx, "开始 25 分钟专注", p.inkBg, p.inkFg, 0, 44);
        focusBtn.setOnClickListener(v -> {
            SpringEngine.hapticTick(v);
            host.dismiss();
            if (cb != null) cb.onStartFocus();
        });
        ctaRow.addView(focusBtn, new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 44), 1f));

        TextView listBtn = UiKit.pillButton(ctx, "查看全部卡片", p.tonal, p.textPrimary, 0, 44);
        listBtn.setOnClickListener(v -> {
            SpringEngine.hapticTick(v);
            host.dismiss();
            if (cb != null) cb.onOpenCatalog();
        });
        LinearLayout.LayoutParams lblp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 44), 1f);
        lblp.leftMargin = UiKit.dp(ctx, 10);
        ctaRow.addView(listBtn, lblp);
        body.addView(ctaRow, crlp);

        host.showSheet("近 7 天学习统计", "本机实时汇总 · 连续记录 90 天", body, p, null);
        ring.startAnim();
    }

    private static final class AnimatedRingView extends View {
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();
        private final float targetFrac;
        private float currentFrac = 0f;

        AnimatedRingView(Context ctx, ThemeTokens.Palette p, float targetFrac) {
            super(ctx);
            this.targetFrac = Math.max(0f, Math.min(1f, targetFrac));
            float stroke = UiKit.dpf(ctx, 7f);
            trackPaint.setStyle(Paint.Style.STROKE);
            trackPaint.setStrokeWidth(stroke);
            trackPaint.setColor(p.surface);

            arcPaint.setStyle(Paint.Style.STROKE);
            arcPaint.setStrokeWidth(stroke);
            arcPaint.setStrokeCap(Paint.Cap.ROUND);
            arcPaint.setColor(p.dark ? p.accent : p.inkBg);
        }

        void startAnim() {
            if (SpringEngine.isReducedMotion(getContext())) {
                currentFrac = targetFrac;
                invalidate();
                return;
            }
            ValueAnimator va = ValueAnimator.ofFloat(0f, targetFrac);
            va.setDuration(520);
            va.setStartDelay(80);
            va.setInterpolator(SpringEngine.EASE_OUT);
            va.addUpdateListener(a -> {
                currentFrac = (float) a.getAnimatedValue();
                invalidate();
            });
            va.start();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float pad = trackPaint.getStrokeWidth() * 0.6f;
            oval.set(pad, pad, getWidth() - pad, getHeight() - pad);
            canvas.drawOval(oval, trackPaint);
            if (currentFrac > 0.002f) {
                canvas.drawArc(oval, -90f, 360f * currentFrac, false, arcPaint);
            }
        }
    }
}
