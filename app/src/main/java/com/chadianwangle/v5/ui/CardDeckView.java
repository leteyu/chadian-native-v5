package com.chadianwangle.v5.ui;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.chadianwangle.v5.R;
import com.chadianwangle.v5.core.DateUtils;
import com.chadianwangle.v5.core.SpringEngine;
import com.chadianwangle.v5.core.TaskLogic;
import com.chadianwangle.v5.core.ThemeTokens;
import com.chadianwangle.v5.model.AppModels.MeshSkin;
import com.chadianwangle.v5.model.AppModels.TaskItem;
import com.chadianwangle.v5.model.AppModels.TaskStats;

import java.util.ArrayList;
import java.util.List;

/**
 * 120fps Hardware-Accelerated Portrait Iridescent Card Carousel.
 * - Direct 1:1 finger tracking with interruptible Choreographer spring physics
 * - EMA instantaneous velocity + Apple exponential momentum projection (1–3 card flicks)
 * - Progressive Apple rubber-band at deck ends
 * - Swipe-Up-to-Complete with haptic threshold cue & smooth top '+' button dissolve
 * - Continuous crossfading course subtitle + tabular big countdown metric + '查看卡片详情' pill
 */
public final class CardDeckView extends FrameLayout {

    public interface Callbacks {
        void onTapHero();
        void onTapTaskCard(TaskItem task, MeshSkin skin, Rect cardBoundsInParent);
        void onCompleteTask(String taskId);
        void onQuickAdd();
    }

    public static final class DeckEntry {
        public final boolean isHero;
        public final TaskItem task;
        public final MeshSkin skin;
        public final String kindLabel;
        public final String courseLabel;
        public final String title;
        public final String subNote;
        public final String footerLeft;
        public final String bigMetric;

        public DeckEntry(boolean isHero, TaskItem task, MeshSkin skin, String kind, String course,
                         String title, String subNote, String footerLeft, String bigMetric) {
            this.isHero = isHero; this.task = task; this.skin = skin;
            this.kindLabel = kind; this.courseLabel = course; this.title = title;
            this.subNote = subNote; this.footerLeft = footerLeft; this.bigMetric = bigMetric;
        }
    }

    private final Callbacks callbacks;
    private ThemeTokens.Palette palette = ThemeTokens.LIGHT;
    private List<DeckEntry> entries = new ArrayList<>();
    private final List<FrameLayout> cardViews = new ArrayList<>();

    private FrameLayout topPlusZone;
    private FrameLayout plusOrb;
    private ImageView plusIcon;
    private FrameLayout cardStage;
    private LinearLayout swipeCuePill;
    private ImageView swipeCueIcon;
    private TextView swipeCueText;
    private LinearLayout metricBlock;
    private TextView metricSubtitle;
    private TextView metricBigValue;
    private TextView detailPill;

    private float scrollPos = 0f;
    private int lastDetentIdx = 0;
    private float liftY = 0f;
    private int cardW = 0;
    private int cardH = 0;
    private String hiddenCardId = "";
    private boolean chromeHidden = false;

    // Gesture state
    private boolean dragging = false;
    private int dragAxis = 0; // 0=undecided, 1=horiz, 2=vert
    private float downX, downY, startPos;
    private boolean moved = false;
    private boolean wasThresholdReady = false;
    private final SpringEngine.VelocityTracker1D velX = new SpringEngine.VelocityTracker1D(0.62f);

    private final SpringEngine.Spring1D deckSpring = new SpringEngine.Spring1D(
            val -> {
                scrollPos = val;
                checkDetent(val);
                layoutCards();
                updateMetricCrossfade();
            },
            settled -> {
                scrollPos = Math.round(settled);
                layoutCards();
                updateMetricCrossfade();
            }
    );

    private final SpringEngine.Spring1D liftSpring = new SpringEngine.Spring1D(
            val -> {
                liftY = val;
                layoutCards();
                updateSwipeCue();
            },
            null
    );

    public CardDeckView(Context ctx, Callbacks callbacks) {
        super(ctx);
        this.callbacks = callbacks;
        setClipChildren(false);
        setClipToPadding(false);
        buildChrome(ctx);
    }

    private void buildChrome(Context ctx) {
        // Top centered black '+' quick add orb
        topPlusZone = new FrameLayout(ctx);
        plusOrb = new FrameLayout(ctx);
        plusOrb.setElevation(UiKit.dpf(ctx, 4));
        plusIcon = new ImageView(ctx);
        plusIcon.setImageResource(R.drawable.ic_plus);
        plusOrb.addView(plusIcon, new LayoutParams(UiKit.dp(ctx, 16), UiKit.dp(ctx, 16), Gravity.CENTER));
        plusOrb.setOnClickListener(v -> {
            SpringEngine.hapticTick(v);
            if (callbacks != null) callbacks.onQuickAdd();
        });
        UiKit.attachPress(plusOrb, SpringEngine.PRESS_ICON, plusIcon, 45f);
        topPlusZone.addView(plusOrb, new LayoutParams(UiKit.dp(ctx, 38), UiKit.dp(ctx, 38), Gravity.CENTER));
        addView(topPlusZone, new LayoutParams(LayoutParams.MATCH_PARENT, UiKit.dp(ctx, 56), Gravity.TOP));

        // Card stage (full width, clipChildren=false so lift-up & shadows never clip!)
        cardStage = new FrameLayout(ctx);
        cardStage.setClipChildren(false);
        cardStage.setClipToPadding(false);
        addView(cardStage, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // Swipe-up completion cue pill
        swipeCuePill = new LinearLayout(ctx);
        swipeCuePill.setOrientation(LinearLayout.HORIZONTAL);
        swipeCuePill.setGravity(Gravity.CENTER_VERTICAL);
        swipeCuePill.setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 7), UiKit.dp(ctx, 14), UiKit.dp(ctx, 7));
        swipeCuePill.setElevation(UiKit.dpf(ctx, 6));
        swipeCuePill.setVisibility(GONE);
        swipeCueIcon = UiKit.iconView(ctx, R.drawable.ic_check, 13, 0xFF15803D);
        swipeCueText = UiKit.label(ctx, "继续上滑完成", 12f, 0xFF16181D, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = UiKit.dp(ctx, 6);
        swipeCuePill.addView(swipeCueIcon);
        swipeCuePill.addView(swipeCueText, tlp);
        addView(swipeCuePill, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.TOP));

        // Continuous crossfading hero metric & '查看卡片详情' pill underneath the deck
        metricBlock = new LinearLayout(ctx);
        metricBlock.setOrientation(LinearLayout.VERTICAL);
        metricBlock.setGravity(Gravity.CENTER_HORIZONTAL);
        metricBlock.setPadding(UiKit.dp(ctx, 24), 0, UiKit.dp(ctx, 24), 0);

        metricSubtitle = UiKit.label(ctx, "", 12.5f, palette.textMuted, false);
        metricSubtitle.setMaxLines(1);
        metricSubtitle.setEllipsize(TextUtils.TruncateAt.END);
        metricSubtitle.setGravity(Gravity.CENTER);
        metricBlock.addView(metricSubtitle);

        metricBigValue = UiKit.label(ctx, "", 30f, palette.textPrimary, true);
        metricBigValue.setLetterSpacing(-0.02f);
        metricBigValue.setMaxLines(1);
        metricBigValue.setEllipsize(TextUtils.TruncateAt.END);
        metricBigValue.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams bigLp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        bigLp.topMargin = UiKit.dp(ctx, 4);
        metricBlock.addView(metricBigValue, bigLp);

        detailPill = UiKit.label(ctx, "查看卡片详情", 12.5f, palette.textPrimary, true);
        detailPill.setGravity(Gravity.CENTER);
        detailPill.setPadding(UiKit.dp(ctx, 20), 0, UiKit.dp(ctx, 20), 0);
        detailPill.setMinimumHeight(UiKit.dp(ctx, 36));
        UiKit.attachPress(detailPill, SpringEngine.PRESS_BUTTON);
        detailPill.setOnClickListener(v -> triggerTapActiveCard());
        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, UiKit.dp(ctx, 36));
        pillLp.topMargin = UiKit.dp(ctx, 10);
        metricBlock.addView(detailPill, pillLp);

        addView(metricBlock, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP));
    }

    public void applyTheme(ThemeTokens.Palette p) {
        this.palette = p;
        plusOrb.setBackground(UiKit.pill(p.inkBg, 0, 0));
        plusIcon.setColorFilter(p.inkFg);
        metricSubtitle.setTextColor(p.textMuted);
        metricBigValue.setTextColor(p.textPrimary);
        detailPill.setTextColor(p.textPrimary);
        detailPill.setBackground(UiKit.pill(p.surface, Math.max(1, UiKit.dp(getContext(), 1f)), p.borderStrong));
    }

    public void setData(TaskStats stats, List<TaskItem> deckTasks, String cxStatus, long nowMs, ThemeTokens.Palette p) {
        this.palette = p;
        applyTheme(p);
        List<DeckEntry> next = new ArrayList<>();

        // Card 0: Hero Summary Iridescent Card
        MeshSkin heroSkin = stats.overdue > 0 ? ThemeTokens.MESH_SKINS[1]
                : (stats.todo == 0 ? ThemeTokens.MESH_SKINS[2] : ThemeTokens.MESH_SKINS[0]);
        String heroTitle = stats.todo == 0
                ? "所有任务已清零"
                : (stats.overdue > 0 ? (stats.overdue + " 项已逾期 · 优先处理") : ("今日到期 " + stats.today + " · 临近 " + stats.soon));
        String heroNote = stats.total > 0
                ? ("总完成率 " + stats.rate + "% · 平均进度 " + stats.progress + "%")
                : "点上方 + 新建第一张任务卡，或连接学习通";
        next.add(new DeckEntry(true, null, heroSkin, "学习总览", cxStatus,
                heroTitle, heroNote, "已完成 " + stats.done + "/" + stats.total,
                stats.todo + " 项待办"));

        // Task cards
        for (int i = 0; i < deckTasks.size(); i++) {
            TaskItem t = deckTasks.get(i);
            MeshSkin skin = TaskLogic.skinForTask(t, i + 1, nowMs);
            long due = DateUtils.parseDueMs(t.dueAt);
            String footer = due > 0 ? ("截止 " + DateUtils.formatDateTime(due)) : ("进度 " + t.progress + "%");
            String note = (t.note != null && !t.note.isEmpty()) ? t.note
                    : (t.sourceStatus != null && !t.sourceStatus.isEmpty() ? t.sourceStatus : "轻点展开详情 · 上滑完成");
            next.add(new DeckEntry(false, t, skin, TaskLogic.kindLabel(t), TaskLogic.courseDisplay(t),
                    t.title, note, footer, TaskLogic.bigMetric(t, nowMs)));
        }

        this.entries = next;
        int maxIdx = Math.max(0, entries.size() - 1);
        if (scrollPos > maxIdx) scrollPos = maxIdx;
        lastDetentIdx = clampIdx(Math.round(scrollPos));

        rebuildCardViews();
        computeGeometry();
        layoutCards();
        updateMetricCrossfade();
    }

    public void setHiddenCardId(String taskId) {
        this.hiddenCardId = taskId != null ? taskId : "";
        for (int i = 0; i < cardViews.size() && i < entries.size(); i++) {
            DeckEntry e = entries.get(i);
            boolean hide = !e.isHero && e.task != null && hiddenCardId.equals(e.task.id);
            cardViews.get(i).setVisibility(hide ? INVISIBLE : VISIBLE);
        }
    }

    public void setChromeHidden(boolean hidden) {
        if (this.chromeHidden == hidden) return;
        this.chromeHidden = hidden;
        long dur = 210;
        topPlusZone.animate().alpha(hidden ? 0f : 1f).translationY(hidden ? -UiKit.dp(getContext(), 14) : 0f)
                .setDuration(dur).setInterpolator(SpringEngine.EASE_OUT).start();
        metricBlock.animate().alpha(hidden ? 0f : 1f).translationY(hidden ? UiKit.dp(getContext(), 18) : 0f)
                .setDuration(dur).setInterpolator(SpringEngine.EASE_OUT).start();
        setEnabled(!hidden);
    }

    public void jumpToTaskId(String taskId) {
        if (taskId == null) return;
        for (int i = 0; i < entries.size(); i++) {
            DeckEntry e = entries.get(i);
            if (!e.isHero && e.task != null && taskId.equals(e.task.id)) {
                deckSpring.animateTo(i, 0f, 0.34f, 0.90f);
                break;
            }
        }
    }

    public Rect getActiveCardBounds() {
        int idx = clampIdx(Math.round(scrollPos));
        Rect r = new Rect();
        if (idx >= 0 && idx < cardViews.size()) {
            View v = cardViews.get(idx);
            int cx = Math.round(v.getLeft() + v.getTranslationX() + v.getWidth() * 0.5f);
            int cy = Math.round(v.getTop() + v.getTranslationY() + v.getHeight() * 0.5f);
            r.set(cx - cardW / 2, cy - cardH / 2, cx + cardW / 2, cy + cardH / 2);
        } else {
            int cx = getWidth() / 2;
            int top = getCardTopY();
            r.set(cx - cardW / 2, top, cx + cardW / 2, top + cardH);
        }
        return r;
    }

    public int getCardW() { return cardW; }
    public int getCardH() { return cardH; }

    private int getCardTopY() {
        int h = getHeight();
        int plusH = UiKit.dp(getContext(), 56);
        int metricReserve = UiKit.dp(getContext(), 196); // metric block + dock space
        int avail = Math.max(cardH, h - plusH - metricReserve);
        return plusH + Math.max(UiKit.dp(getContext(), 6), (avail - cardH) / 3);
    }

    private void computeGeometry() {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            cardW = UiKit.dp(getContext(), 214);
            cardH = UiKit.dp(getContext(), 330);
            return;
        }
        int maxH = Math.max(UiKit.dp(getContext(), 256), h - UiKit.dp(getContext(), 262));
        cardW = Math.min(UiKit.dp(getContext(), 236), Math.max(UiKit.dp(getContext(), 194), Math.round(w * 0.57f)));
        cardH = Math.min(UiKit.dp(getContext(), 356), Math.min(maxH, Math.round(cardW * 1.54f)));

        int topY = getCardTopY();
        for (FrameLayout card : cardViews) {
            LayoutParams lp = (LayoutParams) card.getLayoutParams();
            if (lp.width != cardW || lp.height != cardH || lp.topMargin != topY) {
                lp.width = cardW;
                lp.height = cardH;
                lp.topMargin = topY;
                lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
                card.setLayoutParams(lp);
            }
        }
        LayoutParams cueLp = (LayoutParams) swipeCuePill.getLayoutParams();
        cueLp.topMargin = topY + cardH - UiKit.dp(getContext(), 44);
        swipeCuePill.setLayoutParams(cueLp);

        LayoutParams metLp = (LayoutParams) metricBlock.getLayoutParams();
        metLp.topMargin = topY + cardH + UiKit.dp(getContext(), 20);
        metricBlock.setLayoutParams(metLp);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        computeGeometry();
        layoutCards();
    }

    private void rebuildCardViews() {
        cardStage.removeAllViews();
        cardViews.clear();
        Context ctx = getContext();
        float radius = UiKit.dpf(ctx, 26f);

        for (int i = 0; i < entries.size(); i++) {
            DeckEntry e = entries.get(i);
            FrameLayout card = new FrameLayout(ctx);
            card.setBackground(new UiKit.IridescentMeshDrawable(e.skin, radius, false));
            card.setElevation(UiKit.dpf(ctx, 14f));
            card.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
            card.setClipToOutline(true);

            LinearLayout inner = new LinearLayout(ctx);
            inner.setOrientation(LinearLayout.VERTICAL);
            int pad = UiKit.dp(ctx, 20);
            inner.setPadding(pad, pad, pad, pad);

            // Top Swiss left-right header
            LinearLayout topRow = new LinearLayout(ctx);
            topRow.setOrientation(LinearLayout.HORIZONTAL);
            topRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView kindTv = UiKit.label(ctx, e.kindLabel, 12f, e.skin.inkSecondary, true);
            kindTv.setMaxLines(1);
            topRow.addView(kindTv);

            View sp1 = new View(ctx);
            topRow.addView(sp1, new LinearLayout.LayoutParams(0, 1, 1f));

            if (!e.isHero && e.task != null && e.task.pinned) {
                ImageView pinIv = UiKit.iconView(ctx, R.drawable.ic_pin, 13, e.skin.inkPrimary);
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 13), UiKit.dp(ctx, 13));
                plp.rightMargin = UiKit.dp(ctx, 5);
                topRow.addView(pinIv, plp);
            }
            TextView courseTv = UiKit.label(ctx, e.courseLabel, 11.5f, e.skin.inkSecondary, false);
            courseTv.setMaxLines(1);
            courseTv.setEllipsize(TextUtils.TruncateAt.END);
            courseTv.setMaxWidth(UiKit.dp(ctx, 116));
            topRow.addView(courseTv);
            inner.addView(topRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

            // Middle content
            View flexTop = new View(ctx);
            inner.addView(flexTop, new LinearLayout.LayoutParams(1, 0, 1f));

            if (e.isHero) {
                TextView bigNum = UiKit.label(ctx, e.bigMetric, 28f, e.skin.inkPrimary, true);
                bigNum.setLetterSpacing(-0.02f);
                inner.addView(bigNum);
            }

            TextView titleTv = UiKit.label(ctx, e.title, e.isHero ? 15f : 18.5f, e.skin.inkPrimary, true);
            titleTv.setLineSpacing(UiKit.dpf(ctx, 4f), 1f);
            titleTv.setMaxLines(3);
            titleTv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams ttlLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            if (e.isHero) ttlLp.topMargin = UiKit.dp(ctx, 8);
            inner.addView(titleTv, ttlLp);

            TextView noteTv = UiKit.label(ctx, e.subNote, 11.5f, e.skin.inkSecondary, false);
            noteTv.setMaxLines(2);
            noteTv.setEllipsize(TextUtils.TruncateAt.END);
            noteTv.setLineSpacing(UiKit.dpf(ctx, 3f), 1f);
            LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            nLp.topMargin = UiKit.dp(ctx, 8);
            inner.addView(noteTv, nLp);

            View flexBot = new View(ctx);
            inner.addView(flexBot, new LinearLayout.LayoutParams(1, 0, 1f));

            // Bottom footer: date/progress + frosted spark seal
            LinearLayout footRow = new LinearLayout(ctx);
            footRow.setOrientation(LinearLayout.HORIZONTAL);
            footRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView footTv = UiKit.label(ctx, e.footerLeft, 11.5f, e.skin.inkSecondary, false);
            footTv.setMaxLines(1);
            footTv.setEllipsize(TextUtils.TruncateAt.END);
            footRow.addView(footTv, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            footRow.addView(UiKit.buildSparkSeal(ctx, e.skin, 1.0f));
            inner.addView(footRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

            card.addView(inner, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            boolean hide = !e.isHero && e.task != null && hiddenCardId.equals(e.task.id);
            card.setVisibility(hide ? INVISIBLE : VISIBLE);
            cardStage.addView(card, new LayoutParams(cardW > 0 ? cardW : UiKit.dp(ctx, 214),
                    cardH > 0 ? cardH : UiKit.dp(ctx, 330), Gravity.TOP | Gravity.CENTER_HORIZONTAL));
            cardViews.add(card);
        }
    }

    private void layoutCards() {
        if (cardViews.isEmpty()) return;
        float stepX = cardW * 1.07f;
        int centerIdx = clampIdx(Math.round(scrollPos));
        for (int i = 0; i < cardViews.size(); i++) {
            FrameLayout card = cardViews.get(i);
            DeckEntry e = entries.get(i);
            float rel = i - scrollPos;
            float absRel = Math.abs(rel);
            boolean hiddenByMorph = !e.isHero && e.task != null && hiddenCardId.equals(e.task.id);
            if (hiddenByMorph) {
                card.setVisibility(INVISIBLE);
                continue;
            }
            if (absRel > 2.3f) {
                card.setVisibility(GONE);
                continue;
            }
            card.setVisibility(VISIBLE);
            float tx = rel * stepX;
            float scale = Math.max(0.87f, 1.0f - absRel * 0.085f);
            float alpha = absRel > 1.85f ? Math.max(0f, 1f - (absRel - 1.85f) / 0.45f)
                    : Math.max(0.50f, 1.0f - absRel * 0.24f);
            float yLift = (i == centerIdx && !e.isHero) ? liftY : 0f;
            float yArc = absRel * UiKit.dpf(getContext(), 6f);
            card.setTranslationX(tx);
            card.setTranslationY(yArc + yLift);
            card.setScaleX(scale);
            card.setScaleY(scale);
            card.setAlpha(alpha);
            card.setTranslationZ((2.5f - absRel) * UiKit.dpf(getContext(), 4f));
        }
    }

    private void updateMetricCrossfade() {
        if (entries.isEmpty()) return;
        int idx = clampIdx(Math.round(scrollPos));
        DeckEntry e = entries.get(idx);
        float frac = Math.abs(scrollPos - idx); // 0 at rest, 0.5 mid-swipe
        float alpha = Math.max(0f, 1f - frac * 2.2f);
        float ty = frac * UiKit.dpf(getContext(), 10f);

        metricSubtitle.setText(entries.size() > 1 ? ((idx + 1) + "/" + entries.size() + " · " + e.courseLabel) : e.courseLabel);
        metricBigValue.setText(e.bigMetric);
        detailPill.setText(!e.isHero ? "查看卡片详情" : (entries.size() > 1 ? "查看全部票卡" : "新建第一张卡"));
        if (!chromeHidden) {
            metricBlock.setAlpha(alpha);
            metricBlock.setTranslationY(ty);
        }
    }

    private void updateSwipeCue() {
        float thresh = -UiKit.dpf(getContext(), 88f);
        float progress = Math.min(1f, Math.max(0f, -liftY / Math.abs(thresh)));
        if (!chromeHidden) {
            topPlusZone.setAlpha(Math.max(0f, 1f - progress * 1.8f));
        }
        if (liftY < -UiKit.dpf(getContext(), 14f)) {
            boolean ready = liftY <= thresh;
            swipeCuePill.setVisibility(VISIBLE);
            swipeCuePill.setAlpha(Math.min(1f, progress * 1.4f));
            swipeCuePill.setBackground(UiKit.pill(ready ? 0xFF16A34A : palette.surface,
                    Math.max(1, UiKit.dp(getContext(), 0.8f)), ready ? 0xFF16A34A : palette.border));
            swipeCueText.setText(ready ? "松手完成任务" : "继续上滑完成");
            swipeCueText.setTextColor(ready ? 0xFFFFFFFF : palette.textPrimary);
            swipeCueIcon.setColorFilter(ready ? 0xFFFFFFFF : palette.teal);
            swipeCueIcon.animate().scaleX(ready ? 1.18f : 1f).scaleY(ready ? 1.18f : 1f)
                    .setDuration(150).setInterpolator(SpringEngine.EASE_OUT).start();
        } else {
            swipeCuePill.setVisibility(GONE);
        }
    }

    private void checkDetent(float pos) {
        int idx = clampIdx(Math.round(pos));
        if (idx != lastDetentIdx) {
            lastDetentIdx = idx;
            SpringEngine.hapticTick(this);
        }
    }

    private int clampIdx(int idx) {
        return Math.max(0, Math.min(Math.max(0, entries.size() - 1), idx));
    }

    private void triggerTapActiveCard() {
        if (entries.isEmpty()) return;
        int idx = clampIdx(Math.round(scrollPos));
        DeckEntry e = entries.get(idx);
        SpringEngine.hapticTick(this);
        if (e.isHero) {
            if (callbacks != null) callbacks.onTapHero();
        } else if (e.task != null && callbacks != null) {
            callbacks.onTapTaskCard(e.task, e.skin, getActiveCardBounds());
        }
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (chromeHidden) return false;
        // Let top '+' orb & bottom '查看卡片详情' pill handle their own clicks cleanly
        if (isInside(plusOrb, ev) || isInside(detailPill, ev)) {
            return false;
        }
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = ev.getX();
            downY = ev.getY();
            return false;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            float slop = UiKit.dpf(getContext(), 7f);
            if (Math.abs(ev.getX() - downX) > slop || Math.abs(ev.getY() - downY) > slop) {
                return true;
            }
        }
        return false;
    }

    private boolean isInside(View v, MotionEvent ev) {
        if (v == null || v.getVisibility() != VISIBLE) return false;
        int[] loc = new int[2];
        int[] selfLoc = new int[2];
        v.getLocationOnScreen(loc);
        getLocationOnScreen(selfLoc);
        float rx = ev.getRawX() - loc[0];
        float ry = ev.getRawY() - loc[1];
        return rx >= -UiKit.dp(getContext(), 6) && rx <= v.getWidth() + UiKit.dp(getContext(), 6)
                && ry >= -UiKit.dp(getContext(), 6) && ry <= v.getHeight() + UiKit.dp(getContext(), 6);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (chromeHidden || entries.isEmpty()) return false;
        int action = ev.getActionMasked();
        float slop = UiKit.dpf(getContext(), 8f);
        float thresh = -UiKit.dpf(getContext(), 88f);
        float softCeil = -UiKit.dpf(getContext(), 116f);

        switch (action) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                dragAxis = 0;
                moved = false;
                wasThresholdReady = false;
                deckSpring.stop();
                liftSpring.stop();
                downX = ev.getX();
                downY = ev.getY();
                startPos = scrollPos;
                velX.reset(scrollPos);
                return true;

            case MotionEvent.ACTION_MOVE:
                if (!dragging) return false;
                float dx = ev.getX() - downX;
                float dy = ev.getY() - downY;
                if (dragAxis == 0 && (Math.abs(dx) > slop || Math.abs(dy) > slop)) {
                    moved = true;
                    int cIdx = clampIdx(Math.round(scrollPos));
                    boolean canSwipeUp = cIdx < entries.size() && !entries.get(cIdx).isHero;
                    if (canSwipeUp && dy < -slop && Math.abs(dy) > Math.abs(dx) * 1.15f) {
                        dragAxis = 2;
                    } else {
                        dragAxis = 1;
                    }
                }
                if (dragAxis == 1) {
                    float stepPx = Math.max(UiKit.dpf(getContext(), 170f), cardW * 1.07f);
                    float raw = startPos - dx / stepPx;
                    int maxIdx = Math.max(0, entries.size() - 1);
                    if (raw < 0f) scrollPos = SpringEngine.rubberband(raw, 0.9f, 0.36f);
                    else if (raw > maxIdx) scrollPos = maxIdx + SpringEngine.rubberband(raw - maxIdx, 0.9f, 0.36f);
                    else scrollPos = raw;
                    velX.sample(scrollPos);
                    checkDetent(scrollPos);
                    layoutCards();
                    updateMetricCrossfade();
                } else if (dragAxis == 2) {
                    if (dy > 0f) {
                        liftY = SpringEngine.rubberband(dy, UiKit.dpf(getContext(), 60f), 0.25f);
                    } else if (dy < softCeil) {
                        liftY = softCeil + SpringEngine.rubberband(dy - softCeil, UiKit.dpf(getContext(), 90f), 0.28f);
                    } else {
                        liftY = dy;
                    }
                    boolean ready = liftY <= thresh;
                    if (ready != wasThresholdReady) {
                        wasThresholdReady = ready;
                        SpringEngine.hapticTick(this);
                    }
                    layoutCards();
                    updateSwipeCue();
                }
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!dragging) return false;
                dragging = false;
                if (!moved) {
                    // Check tapped card: center -> open detail; side -> spring jump to it
                    int cIdx = clampIdx(Math.round(scrollPos));
                    float centerX = getWidth() * 0.5f;
                    float tapDx = ev.getX() - centerX;
                    int cardTop = getCardTopY();
                    if (ev.getY() >= cardTop - UiKit.dp(getContext(), 12) && ev.getY() <= cardTop + cardH + UiKit.dp(getContext(), 12)) {
                        if (Math.abs(tapDx) <= cardW * 0.52f) {
                            triggerTapActiveCard();
                        } else if (tapDx < 0 && cIdx > 0) {
                            deckSpring.animateTo(cIdx - 1, -1.2f, 0.34f, 0.88f);
                        } else if (tapDx > 0 && cIdx < entries.size() - 1) {
                            deckSpring.animateTo(cIdx + 1, 1.2f, 0.34f, 0.88f);
                        }
                    }
                    return true;
                }
                if (dragAxis == 2) {
                    int cIdx = clampIdx(Math.round(scrollPos));
                    DeckEntry e = cIdx < entries.size() ? entries.get(cIdx) : null;
                    if (liftY <= thresh && e != null && !e.isHero && e.task != null) {
                        SpringEngine.hapticConfirm(this);
                        swipeCuePill.setVisibility(GONE);
                        final String doneId = e.task.id;
                        FrameLayout card = cardViews.get(cIdx);
                        card.animate().translationY(-UiKit.dpf(getContext(), 320f)).alpha(0f).scaleX(0.90f).scaleY(0.90f)
                                .setDuration(210).setInterpolator(SpringEngine.EASE_OUT)
                                .withEndAction(() -> {
                                    liftY = 0f;
                                    topPlusZone.setAlpha(1f);
                                    if (callbacks != null) callbacks.onCompleteTask(doneId);
                                }).start();
                    } else {
                        liftSpring.setImmediate(liftY);
                        liftSpring.animateTo(0f, 0f, 0.28f, 0.84f);
                    }
                } else {
                    float vSec = velX.getVelocityPerSec();
                    float projected = scrollPos + SpringEngine.project(vSec, 0.9965f) * 0.14f;
                    int target = Math.round(projected);
                    if (Math.abs(vSec) > 0.65f && target == Math.round(startPos) && Math.abs(scrollPos - startPos) > 0.08f) {
                        target = Math.round(startPos) + (vSec > 0f ? 1 : -1);
                    }
                    int cur = Math.round(scrollPos);
                    target = Math.max(cur - 3, Math.min(cur + 3, target));
                    target = clampIdx(target);
                    float clampedV = Math.max(-8f, Math.min(8f, vSec));
                    deckSpring.setImmediate(scrollPos);
                    deckSpring.animateTo(target, clampedV, 0.34f, 0.86f);
                }
                return true;
        }
        return super.onTouchEvent(ev);
    }
}
