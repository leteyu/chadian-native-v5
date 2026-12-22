package com.chadianwangle.v5.ui;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.chadianwangle.v5.R;
import com.chadianwangle.v5.core.DateUtils;
import com.chadianwangle.v5.core.SpringEngine;
import com.chadianwangle.v5.core.ThemeTokens;
import com.chadianwangle.v5.model.AppModels.TaskItem;

/**
 * Pure Native Focus Pomodoro Timer Dialog.
 * - Custom Canvas circular ring with rounded stroke cap
 * - Ambient breathing halo ring & pulsing live dot while running
 * - 15 / 25 / 45 min zero-truncation pill presets
 * - -360deg spinning reset icon + completion checkmark pop badge
 * - Task binding with 1-tap '+25% 进度' & '标记已完成'
 */
public final class FocusTimerDialog {

    public interface Callbacks {
        void onBoostProgress(String taskId);
        void onMarkDone(String taskId);
        void onToast(String msg);
    }

    private FocusTimerDialog() {}

    public static void show(Context ctx, BottomSheetHost host, TaskItem task, ThemeTokens.Palette p, Callbacks cb) {
        final int[] presets = {15, 25, 45};
        final int[] minutes = {25};
        final int[] remainSec = {25 * 60};
        final boolean[] running = {false};
        final boolean[] completed = {false};
        final Handler handler = new Handler(Looper.getMainLooper());

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);

        // Header
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleCol = new LinearLayout(ctx);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.addView(UiKit.label(ctx, "专注计时", 18f, p.textPrimary, true));
        TextView subTv = UiKit.label(ctx,
                task != null ? ("当前：" + task.title) : "自由番茄钟 · 屏蔽干扰专注学习",
                12f, p.textMuted, false);
        subTv.setMaxLines(1);
        subTv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = UiKit.dp(ctx, 2);
        titleCol.addView(subTv, slp);
        header.addView(titleCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout closeBtn = new FrameLayout(ctx);
        closeBtn.setBackground(UiKit.pill(p.tonal, 0, 0));
        ImageView closeIc = UiKit.iconView(ctx, R.drawable.ic_close, 16, p.textSecondary);
        closeBtn.addView(closeIc, new FrameLayout.LayoutParams(UiKit.dp(ctx, 16), UiKit.dp(ctx, 16), Gravity.CENTER));
        UiKit.attachPress(closeBtn, SpringEngine.PRESS_ICON, closeIc, 90f);
        closeBtn.setOnClickListener(v -> {
            SpringEngine.hapticTick(v);
            host.dismiss();
        });
        header.addView(closeBtn, new LinearLayout.LayoutParams(UiKit.dp(ctx, 34), UiKit.dp(ctx, 34)));
        root.addView(header, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // Duration presets (15 / 25 / 45 min)
        LinearLayout presetRow = new LinearLayout(ctx);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        presetRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        prLp.topMargin = UiKit.dp(ctx, 14);
        final TextView[] presetBtns = new TextView[presets.length];

        // Dial stage (ambient halo + Canvas ring + live time text + status dot)
        FrameLayout dialStage = new FrameLayout(ctx);
        int dialSize = UiKit.dp(ctx, 198);
        LinearLayout.LayoutParams dsLp = new LinearLayout.LayoutParams(dialSize, dialSize);
        dsLp.topMargin = UiKit.dp(ctx, 16);
        dsLp.bottomMargin = UiKit.dp(ctx, 16);

        View haloView = new View(ctx);
        haloView.setBackground(UiKit.pill(ThemeTokens.withAlpha(p.accent, 0.14f), 0, 0));
        haloView.setAlpha(0f);
        dialStage.addView(haloView, new FrameLayout.LayoutParams(UiKit.dp(ctx, 184), UiKit.dp(ctx, 184), Gravity.CENTER));

        RingProgressView ringView = new RingProgressView(ctx, p);
        dialStage.addView(ringView, new FrameLayout.LayoutParams(UiKit.dp(ctx, 184), UiKit.dp(ctx, 184), Gravity.CENTER));

        LinearLayout centerCol = new LinearLayout(ctx);
        centerCol.setOrientation(LinearLayout.VERTICAL);
        centerCol.setGravity(Gravity.CENTER);

        TextView timeTv = UiKit.label(ctx, "25:00", 38f, p.textPrimary, true);
        timeTv.setLetterSpacing(-0.02f);
        centerCol.addView(timeTv);

        LinearLayout statusRow = new LinearLayout(ctx);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        View liveDot = new View(ctx);
        liveDot.setBackground(UiKit.pill(p.teal, 0, 0));
        liveDot.setVisibility(View.GONE);
        LinearLayout.LayoutParams ldlp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 7), UiKit.dp(ctx, 7));
        ldlp.rightMargin = UiKit.dp(ctx, 6);
        statusRow.addView(liveDot, ldlp);

        TextView statusTv = UiKit.label(ctx, "准备就绪", 12f, p.textMuted, true);
        statusRow.addView(statusTv);

        LinearLayout.LayoutParams srlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        srlp.topMargin = UiKit.dp(ctx, 4);
        centerCol.addView(statusRow, srlp);

        FrameLayout doneBadge = new FrameLayout(ctx);
        doneBadge.setBackground(UiKit.pill(p.tealSoft, 0, 0));
        doneBadge.setVisibility(View.GONE);
        ImageView doneIc = UiKit.iconView(ctx, R.drawable.ic_check, 16, p.teal);
        doneBadge.addView(doneIc, new FrameLayout.LayoutParams(UiKit.dp(ctx, 16), UiKit.dp(ctx, 16), Gravity.CENTER));
        LinearLayout.LayoutParams dblp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 30), UiKit.dp(ctx, 30));
        dblp.topMargin = UiKit.dp(ctx, 6);
        centerCol.addView(doneBadge, dblp);

        dialStage.addView(centerCol, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // Ambient breathing animators
        ObjectAnimator haloAnim = ObjectAnimator.ofPropertyValuesHolder(haloView,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 0.96f, 1.07f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.96f, 1.07f),
                PropertyValuesHolder.ofFloat(View.ALPHA, 0.12f, 0.42f));
        haloAnim.setDuration(1500);
        haloAnim.setRepeatMode(ValueAnimator.REVERSE);
        haloAnim.setRepeatCount(ValueAnimator.INFINITE);
        haloAnim.setInterpolator(SpringEngine.GENTLE_FLOAT);

        ObjectAnimator dotAnim = ObjectAnimator.ofFloat(liveDot, View.ALPHA, 1f, 0.25f);
        dotAnim.setDuration(750);
        dotAnim.setRepeatMode(ValueAnimator.REVERSE);
        dotAnim.setRepeatCount(ValueAnimator.INFINITE);

        // Controls row
        LinearLayout ctrlRow = new LinearLayout(ctx);
        ctrlRow.setOrientation(LinearLayout.HORIZONTAL);
        ctrlRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView primaryBtn = UiKit.pillButton(ctx, "开始专注", p.inkBg, p.inkFg, 0, 44);
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 44), 1f);
        ctrlRow.addView(primaryBtn, pblp);

        FrameLayout resetBtn = new FrameLayout(ctx);
        resetBtn.setBackground(UiKit.pill(p.tonal, 0, 0));
        ImageView resetIc = UiKit.iconView(ctx, R.drawable.ic_undo, 18, p.textPrimary);
        resetBtn.addView(resetIc, new FrameLayout.LayoutParams(UiKit.dp(ctx, 18), UiKit.dp(ctx, 18), Gravity.CENTER));
        UiKit.attachPress(resetBtn, SpringEngine.PRESS_ICON);
        LinearLayout.LayoutParams rblp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 44), UiKit.dp(ctx, 44));
        rblp.leftMargin = UiKit.dp(ctx, 10);
        ctrlRow.addView(resetBtn, rblp);

        final Runnable[] tickRef = new Runnable[1];

        Runnable refreshUi = () -> {
            int m = remainSec[0] / 60;
            int s = remainSec[0] % 60;
            timeTv.setText(DateUtils.pad2(m) + ":" + DateUtils.pad2(s));
            int total = Math.max(1, minutes[0] * 60);
            float frac = 1f - (remainSec[0] / (float) total);
            ringView.setProgress(frac, completed[0]);
            if (completed[0]) {
                statusTv.setText("专注完成！");
                statusTv.setTextColor(p.teal);
                liveDot.setVisibility(View.GONE);
                doneBadge.setVisibility(View.VISIBLE);
                primaryBtn.setText("再来一轮");
            } else if (running[0]) {
                statusTv.setText("专注进行中");
                statusTv.setTextColor(p.teal);
                liveDot.setVisibility(View.VISIBLE);
                doneBadge.setVisibility(View.GONE);
                primaryBtn.setText("暂停");
            } else {
                statusTv.setText(remainSec[0] < total ? "已暂停" : "准备就绪");
                statusTv.setTextColor(p.textMuted);
                liveDot.setVisibility(View.GONE);
                doneBadge.setVisibility(View.GONE);
                primaryBtn.setText(remainSec[0] < total ? "继续专注" : "开始专注");
            }
            for (int i = 0; i < presets.length; i++) {
                boolean active = presets[i] == minutes[0];
                presetBtns[i].setTextColor(active ? p.inkFg : p.textSecondary);
                presetBtns[i].setBackground(UiKit.pill(active ? p.inkBg : p.tonal, 0, 0));
            }
        };

        Runnable stopRunning = () -> {
            running[0] = false;
            handler.removeCallbacks(tickRef[0]);
            haloAnim.cancel();
            dotAnim.cancel();
            haloView.animate().alpha(0f).scaleX(1f).scaleY(1f).setDuration(200).start();
            liveDot.setAlpha(1f);
        };

        tickRef[0] = () -> {
            if (!running[0]) return;
            if (remainSec[0] > 1) {
                remainSec[0]--;
                refreshUi.run();
                handler.postDelayed(tickRef[0], 1000L);
            } else {
                remainSec[0] = 0;
                completed[0] = true;
                stopRunning.run();
                SpringEngine.hapticConfirm(root);
                refreshUi.run();
                doneBadge.setScaleX(0.6f);
                doneBadge.setScaleY(0.6f);
                doneBadge.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(SpringEngine.EASE_OUT).start();
                if (cb != null) cb.onToast("太棒了！已完成 " + minutes[0] + " 分钟专注");
            }
        };

        for (int i = 0; i < presets.length; i++) {
            final int mins = presets[i];
            TextView pb = UiKit.pillButton(ctx, mins + " 分钟", p.tonal, p.textSecondary, 0, 34);
            pb.setTextSize(12.5f);
            pb.setSingleLine(true);
            pb.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                stopRunning.run();
                minutes[0] = mins;
                remainSec[0] = mins * 60;
                completed[0] = false;
                refreshUi.run();
            });
            presetBtns[i] = pb;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 34), 1f);
            if (i > 0) lp.leftMargin = UiKit.dp(ctx, 8);
            presetRow.addView(pb, lp);
        }

        primaryBtn.setOnClickListener(v -> {
            SpringEngine.hapticTick(v);
            if (completed[0]) {
                completed[0] = false;
                remainSec[0] = minutes[0] * 60;
            }
            if (running[0]) {
                stopRunning.run();
                refreshUi.run();
            } else {
                running[0] = true;
                if (!SpringEngine.isReducedMotion(ctx)) {
                    haloAnim.start();
                    dotAnim.start();
                }
                refreshUi.run();
                handler.postDelayed(tickRef[0], 1000L);
            }
        });

        resetBtn.setOnClickListener(v -> {
            SpringEngine.hapticTick(v);
            stopRunning.run();
            completed[0] = false;
            remainSec[0] = minutes[0] * 60;
            resetIc.animate().rotationBy(-360f).setDuration(380).setInterpolator(SpringEngine.EASE_OUT).start();
            refreshUi.run();
        });

        root.addView(presetRow, prLp);
        root.addView(dialStage, dsLp);
        root.addView(ctrlRow, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // Optional bound-task quick actions
        if (task != null) {
            LinearLayout taskRow = new LinearLayout(ctx);
            taskRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            trLp.topMargin = UiKit.dp(ctx, 10);

            TextView boostBtn = UiKit.pillButton(ctx, "进度 +25%", p.tonal, p.textPrimary, 0, 38);
            boostBtn.setTextSize(12.5f);
            boostBtn.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                if (cb != null) cb.onBoostProgress(task.id);
            });
            taskRow.addView(boostBtn, new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 38), 1f));

            TextView markDoneBtn = UiKit.pillButton(ctx, "标记已完成", p.tealSoft, p.teal, 0, 38);
            markDoneBtn.setTextSize(12.5f);
            markDoneBtn.setOnClickListener(v -> {
                SpringEngine.hapticConfirm(v);
                if (cb != null) cb.onMarkDone(task.id);
                host.dismiss();
            });
            LinearLayout.LayoutParams mdLp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 38), 1f);
            mdLp.leftMargin = UiKit.dp(ctx, 8);
            taskRow.addView(markDoneBtn, mdLp);

            root.addView(taskRow, trLp);
        }

        refreshUi.run();
        host.showDialog(root, p, false, stopRunning);
    }

    private static final class RingProgressView extends View {
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();
        private final int activeColor;
        private final int doneColor;
        private float progress = 0f;
        private boolean isDone = false;

        RingProgressView(Context ctx, ThemeTokens.Palette p) {
            super(ctx);
            this.activeColor = p.dark ? p.accent : p.inkBg;
            this.doneColor = p.teal;
            float stroke = UiKit.dpf(ctx, 7.5f);
            trackPaint.setStyle(Paint.Style.STROKE);
            trackPaint.setStrokeWidth(stroke);
            trackPaint.setColor(p.tonal);

            arcPaint.setStyle(Paint.Style.STROKE);
            arcPaint.setStrokeWidth(stroke);
            arcPaint.setStrokeCap(Paint.Cap.ROUND);
            arcPaint.setColor(activeColor);
        }

        void setProgress(float frac, boolean done) {
            this.progress = Math.max(0f, Math.min(1f, frac));
            this.isDone = done;
            arcPaint.setColor(done ? doneColor : activeColor);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float pad = trackPaint.getStrokeWidth() * 0.6f;
            oval.set(pad, pad, getWidth() - pad, getHeight() - pad);
            canvas.drawOval(oval, trackPaint);
            float sweep = Math.max(progress > 0f ? 2f : 0f, 360f * progress);
            if (isDone) sweep = 360f;
            if (sweep > 0f) {
                canvas.drawArc(oval, -90f, sweep, false, arcPaint);
            }
        }
    }
}
