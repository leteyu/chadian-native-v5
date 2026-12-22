package com.chadianwangle.v5.ui;

import android.content.Context;
import android.graphics.Rect;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.chadianwangle.v5.R;
import com.chadianwangle.v5.core.DateUtils;
import com.chadianwangle.v5.core.SpringEngine;
import com.chadianwangle.v5.core.TaskLogic;
import com.chadianwangle.v5.core.ThemeTokens;
import com.chadianwangle.v5.model.AppModels.MeshSkin;
import com.chadianwangle.v5.model.AppModels.TaskItem;

import java.util.ArrayList;
import java.util.List;

/**
 * True 90-Degree Physical Portrait -> Landscape Card Click-to-Detail Morph & Detail Stage.
 * - Zero double-ghost: source card hides on Frame 0 while Hero Morph Card takes over at exact Rect
 * - Zero blank mid-flight frame: portrait text fades out overlapping counter-rotated (+90°) landscape text fade-in
 * - Fully interruptible: tapping Back mid-open reverses smoothly from live presentation progress (0..1)
 * - Includes live 6-color iridescent pastel skin customizer, 3 circular actions, centered Card Info modal,
 *   quick progress stops (0/25/50/75/100%), and full action rows.
 */
public final class CardDetailMorphView extends FrameLayout {

    public interface Callbacks {
        void onStateChanged(boolean expanded, String hiddenCardId);
        void onSelectSkin(String taskId, int skinId);
        void onCompleteTask(String taskId);
        void onStartFocus(TaskItem task);
        void onUpdateProgress(String taskId, int progress);
        void onOpenChaoxing(TaskItem task);
        void onExportCalendar(TaskItem task);
        void onDeferTask(String taskId);
        void onTogglePin(String taskId);
        void onEditTask(TaskItem task);
        void onDeleteTask(String taskId);
        void onJumpSibling(TaskItem sibling);
    }

    private final Callbacks callbacks;
    private ThemeTokens.Palette palette = ThemeTokens.LIGHT;
    private TaskItem activeTask;
    private List<TaskItem> allDeckTasks = new ArrayList<>();
    private MeshSkin activeSkin = ThemeTokens.MESH_SKINS[0];
    private Rect originRect = new Rect();
    private boolean expanded = false;
    private boolean showCustomizer = false;
    private float morphProgress = 0f; // 0 = portrait at originRect, 1 = settled landscape at top

    // Layers
    private View backdropView;
    private ScrollView detailScroll;
    private LinearLayout detailCol;
    private FrameLayout settledLandscapeCard;
    private UiKit.IridescentMeshDrawable settledDrawable;
    private FrameLayout settledSparkSeal;
    private LinearLayout customizerBox;
    private LinearLayout controlsWrap;

    // Flying 90-deg Hero Morph Card
    private FrameLayout heroMorphCard;
    private UiKit.IridescentMeshDrawable heroDrawable;
    private LinearLayout heroPortraitInner;
    private FrameLayout heroLandscapeWrap;

    // Centered Card Info Modal
    private FrameLayout infoModalBackdrop;
    private boolean confirmDelete = false;

    private final SpringEngine.Spring1D morphSpring = new SpringEngine.Spring1D(
            val -> {
                morphProgress = Math.max(0f, Math.min(1.08f, val));
                applyMorphFrame(val);
            },
            settled -> {
                if (expanded && settled >= 0.98f) {
                    morphProgress = 1f;
                    applyMorphFrame(1f);
                    heroMorphCard.setVisibility(GONE);
                    if (settledLandscapeCard != null) settledLandscapeCard.setAlpha(1f);
                } else if (!expanded && settled <= 0.02f) {
                    morphProgress = 0f;
                    setVisibility(GONE);
                    heroMorphCard.setVisibility(GONE);
                    detailScroll.setVisibility(GONE);
                    if (CardDetailMorphView.this.callbacks != null) CardDetailMorphView.this.callbacks.onStateChanged(false, "");
                }
            }
    );

    public CardDetailMorphView(Context ctx, Callbacks callbacks) {
        super(ctx);
        this.callbacks = callbacks;
        setVisibility(GONE);
        setClipChildren(false);
        setClipToPadding(false);

        backdropView = new View(ctx);
        backdropView.setAlpha(0f);
        backdropView.setClickable(true);
        addView(backdropView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        detailScroll = new ScrollView(ctx);
        detailScroll.setOverScrollMode(OVER_SCROLL_ALWAYS);
        detailScroll.setVerticalScrollBarEnabled(false);
        detailCol = new LinearLayout(ctx);
        detailCol.setOrientation(LinearLayout.VERTICAL);
        detailCol.setGravity(Gravity.CENTER_HORIZONTAL);
        detailScroll.addView(detailCol, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addView(detailScroll, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        heroMorphCard = new FrameLayout(ctx);
        heroMorphCard.setElevation(UiKit.dpf(ctx, 16f));
        heroMorphCard.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        heroMorphCard.setClipToOutline(true);
        heroMorphCard.setVisibility(GONE);
        addView(heroMorphCard, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.LEFT));

        infoModalBackdrop = new FrameLayout(ctx);
        infoModalBackdrop.setVisibility(GONE);
        addView(infoModalBackdrop, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    public boolean isOpen() {
        return expanded || getVisibility() == VISIBLE;
    }

    public boolean isInfoModalOpen() {
        return infoModalBackdrop.getVisibility() == VISIBLE;
    }

    public void open(TaskItem task, MeshSkin skin, Rect startRect, List<TaskItem> deckTasks, ThemeTokens.Palette p) {
        if (task == null) return;
        this.palette = p;
        this.activeTask = task;
        this.activeSkin = skin;
        this.allDeckTasks = deckTasks != null ? new ArrayList<>(deckTasks) : new ArrayList<>();
        this.originRect = new Rect(startRect);
        this.showCustomizer = false;
        this.confirmDelete = false;
        this.infoModalBackdrop.setVisibility(GONE);
        boolean wasAlreadySettled = this.expanded && morphProgress >= 0.96f;
        this.expanded = true;

        backdropView.setBackgroundColor(p.bg);
        setVisibility(VISIBLE);
        detailScroll.setVisibility(VISIBLE);
        detailScroll.scrollTo(0, 0);
        buildDetailContent();
        buildHeroMorphCard();

        if (callbacks != null) callbacks.onStateChanged(true, task.id);

        if (wasAlreadySettled) {
            morphProgress = 1f;
            backdropView.setAlpha(1f);
            heroMorphCard.setVisibility(GONE);
            if (settledLandscapeCard != null) {
                settledLandscapeCard.setAlpha(1f);
                settledLandscapeCard.setScaleX(0.96f);
                settledLandscapeCard.setScaleY(0.96f);
                settledLandscapeCard.animate().scaleX(1f).scaleY(1f)
                        .setDuration(220).setInterpolator(SpringEngine.EASE_OUT).start();
            }
            if (controlsWrap != null) {
                controlsWrap.setAlpha(1f);
                controlsWrap.setTranslationY(0f);
            }
        } else {
            if (settledLandscapeCard != null) settledLandscapeCard.setAlpha(0f);
            heroMorphCard.setVisibility(VISIBLE);
            morphSpring.setImmediate(morphProgress > 0.02f ? morphProgress : 0f);
            morphSpring.animateTo(1f, 0f, 0.36f, 0.90f);
        }
    }

    public void refreshTask(TaskItem updated, List<TaskItem> deckTasks, ThemeTokens.Palette p) {
        this.palette = p;
        this.allDeckTasks = deckTasks != null ? new ArrayList<>(deckTasks) : new ArrayList<>();
        if (!expanded || updated == null || activeTask == null || !updated.id.equals(activeTask.id)) return;
        this.activeTask = updated;
        this.activeSkin = TaskLogic.skinForTask(updated, 1, System.currentTimeMillis());
        backdropView.setBackgroundColor(p.bg);
        buildDetailContent();
        if (settledLandscapeCard != null && morphProgress >= 0.98f) {
            settledLandscapeCard.setAlpha(1f);
        }
        if (controlsWrap != null) {
            controlsWrap.setAlpha(1f);
            controlsWrap.setTranslationY(0f);
        }
        if (infoModalBackdrop.getVisibility() == VISIBLE) {
            showInfoModal();
        }
    }

    public boolean handleBack() {
        if (infoModalBackdrop.getVisibility() == VISIBLE) {
            hideInfoModal();
            return true;
        }
        if (showCustomizer) {
            showCustomizer = false;
            if (customizerBox != null) customizerBox.setVisibility(GONE);
            return true;
        }
        if (expanded) {
            close();
            return true;
        }
        return false;
    }

    public void close() {
        if (!expanded) return;
        hideInfoModal();
        expanded = false;
        showCustomizer = false;
        detailScroll.scrollTo(0, 0);
        buildHeroMorphCard();
        if (settledLandscapeCard != null) settledLandscapeCard.setAlpha(0f);
        heroMorphCard.setVisibility(VISIBLE);

        // Reveal carousel chrome immediately on close start (zero blank return frame!)
        if (callbacks != null) callbacks.onStateChanged(false, activeTask != null ? activeTask.id : "");

        morphSpring.setImmediate(morphProgress);
        morphSpring.animateTo(0f, 0f, 0.32f, 0.92f);
    }

    private void applyMorphFrame(float t) {
        float clamped = Math.max(0f, Math.min(1f, t));
        int pw = Math.max(UiKit.dp(getContext(), 200), originRect.width());
        int ph = Math.max(UiKit.dp(getContext(), 310), originRect.height());

        // Start center (portrait) -> End center (landscape top-center inside ScrollView)
        float startCx = originRect.exactCenterX();
        float startCy = originRect.exactCenterY();
        float endCx = getWidth() * 0.5f;
        float endCy = UiKit.dpf(getContext(), 10f) + pw * 0.5f;

        float cx = startCx + (endCx - startCx) * t;
        float cy = startCy + (endCy - startCy) * t;

        heroMorphCard.setTranslationX(cx - pw * 0.5f);
        heroMorphCard.setTranslationY(cy - ph * 0.5f);
        heroMorphCard.setRotation(-90f * t);

        // Overlapping crossfade (portrait 1->0 over 0..0.46, landscape 0->1 over 0.24..0.78 -> NEVER blank!)
        float portA = Math.max(0f, Math.min(1f, 1f - clamped / 0.46f));
        float landA = Math.max(0f, Math.min(1f, (clamped - 0.24f) / 0.54f));
        if (heroPortraitInner != null) heroPortraitInner.setAlpha(portA);
        if (heroLandscapeWrap != null) heroLandscapeWrap.setAlpha(landA);

        // Smoothly dissolve background veil so neighbor cards / catalog fade away cleanly behind the flying card
        backdropView.setAlpha(Math.max(0f, Math.min(1f, clamped / 0.52f)));

        if (controlsWrap != null) {
            float cA = Math.max(0f, Math.min(1f, (clamped - 0.18f) / 0.62f));
            controlsWrap.setAlpha(cA);
            controlsWrap.setTranslationY((1f - cA) * UiKit.dpf(getContext(), 26f));
        }
    }

    private void buildHeroMorphCard() {
        Context ctx = getContext();
        int pw = Math.max(UiKit.dp(ctx, 200), originRect.width());
        int ph = Math.max(UiKit.dp(ctx, 310), originRect.height());
        float radius = UiKit.dpf(ctx, 26f);

        heroMorphCard.removeAllViews();
        LayoutParams hlp = (LayoutParams) heroMorphCard.getLayoutParams();
        hlp.width = pw;
        hlp.height = ph;
        heroMorphCard.setLayoutParams(hlp);
        heroMorphCard.setPivotX(pw * 0.5f);
        heroMorphCard.setPivotY(ph * 0.5f);
        heroDrawable = new UiKit.IridescentMeshDrawable(activeSkin, radius, false);
        heroMorphCard.setBackground(heroDrawable);

        // Portrait layer
        heroPortraitInner = new LinearLayout(ctx);
        heroPortraitInner.setOrientation(LinearLayout.VERTICAL);
        int pad = UiKit.dp(ctx, 20);
        heroPortraitInner.setPadding(pad, pad, pad, pad);
        TextView pk = UiKit.label(ctx, TaskLogic.kindLabel(activeTask) + " · " + TaskLogic.courseDisplay(activeTask),
                12f, activeSkin.inkSecondary, true);
        pk.setMaxLines(1);
        pk.setEllipsize(TextUtils.TruncateAt.END);
        heroPortraitInner.addView(pk);
        heroPortraitInner.addView(new View(ctx), new LinearLayout.LayoutParams(1, 0, 1f));
        TextView pt = UiKit.label(ctx, activeTask.title, 18.5f, activeSkin.inkPrimary, true);
        pt.setMaxLines(3);
        pt.setEllipsize(TextUtils.TruncateAt.END);
        heroPortraitInner.addView(pt);
        heroPortraitInner.addView(new View(ctx), new LinearLayout.LayoutParams(1, 0, 1f));
        heroPortraitInner.addView(UiKit.buildSparkSeal(ctx, activeSkin, 1f));
        heroMorphCard.addView(heroPortraitInner, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // Counter-rotated (+90°) Landscape layer so when shell hits -90° it reads 100% upright!
        heroLandscapeWrap = new FrameLayout(ctx);
        heroLandscapeWrap.addView(buildLandscapeInner(ctx, activeTask, activeSkin),
                new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        heroLandscapeWrap.setRotation(90f);
        heroMorphCard.addView(heroLandscapeWrap, new LayoutParams(ph, pw, Gravity.CENTER));
    }

    private LinearLayout buildLandscapeInner(Context ctx, TaskItem task, MeshSkin skin) {
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(UiKit.dp(ctx, 22), UiKit.dp(ctx, 18), UiKit.dp(ctx, 22), UiKit.dp(ctx, 18));

        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView meta = UiKit.label(ctx, TaskLogic.kindLabel(task) + " · " + TaskLogic.courseDisplay(task),
                12.5f, skin.inkSecondary, true);
        meta.setMaxLines(1);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(meta, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        settledSparkSeal = UiKit.buildSparkSeal(ctx, skin, 0.95f);
        top.addView(settledSparkSeal);
        col.addView(top, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        col.addView(new View(ctx), new LinearLayout.LayoutParams(1, 0, 1f));

        TextView title = UiKit.label(ctx, task.title, 19f, skin.inkPrimary, true);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setLineSpacing(UiKit.dpf(ctx, 4f), 1f);
        col.addView(title, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        col.addView(new View(ctx), new LinearLayout.LayoutParams(1, 0, 1f));

        LinearLayout foot = new LinearLayout(ctx);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        long due = DateUtils.parseDueMs(task.dueAt);
        String leftStr = due > 0 ? ("截止 " + DateUtils.formatDateTime(due)) : "无截止时间";
        TextView leftTv = UiKit.label(ctx, leftStr, 12f, skin.inkSecondary, false);
        foot.addView(leftTv, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        TextView rightTv = UiKit.label(ctx, "进度 " + task.progress + "%", 12f, skin.inkPrimary, true);
        foot.addView(rightTv);
        col.addView(foot, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        return col;
    }

    private void buildDetailContent() {
        Context ctx = getContext();
        long nowMs = System.currentTimeMillis();
        int pw = Math.max(UiKit.dp(ctx, 200), originRect.width());
        int ph = Math.max(UiKit.dp(ctx, 310), originRect.height());
        float radius = UiKit.dpf(ctx, 26f);

        detailCol.removeAllViews();
        detailCol.setPadding(UiKit.dp(ctx, 18), UiKit.dp(ctx, 10), UiKit.dp(ctx, 18), UiKit.dp(ctx, 44));

        // 1. Settled Landscape Card (exact ph x pw matching rotated portrait card)
        settledLandscapeCard = new FrameLayout(ctx);
        settledDrawable = new UiKit.IridescentMeshDrawable(activeSkin, radius, true);
        settledLandscapeCard.setBackground(settledDrawable);
        settledLandscapeCard.setElevation(UiKit.dpf(ctx, 14f));
        settledLandscapeCard.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        settledLandscapeCard.setClipToOutline(true);
        settledLandscapeCard.addView(buildLandscapeInner(ctx, activeTask, activeSkin),
                new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        detailCol.addView(settledLandscapeCard, new LinearLayout.LayoutParams(ph, pw));

        // 2. Controls container (fades & rises in during morph)
        controlsWrap = new LinearLayout(ctx);
        controlsWrap.setOrientation(LinearLayout.VERTICAL);
        controlsWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams cwLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        cwLp.topMargin = UiKit.dp(ctx, 18);
        detailCol.addView(controlsWrap, cwLp);

        // Big metric + Customize Appearance pill
        TextView bigMetric = UiKit.label(ctx, TaskLogic.bigMetric(activeTask, nowMs), 28f, palette.textPrimary, true);
        bigMetric.setLetterSpacing(-0.02f);
        controlsWrap.addView(bigMetric);

        LinearLayout customPill = new LinearLayout(ctx);
        customPill.setOrientation(LinearLayout.HORIZONTAL);
        customPill.setGravity(Gravity.CENTER_VERTICAL);
        customPill.setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 6), UiKit.dp(ctx, 13), UiKit.dp(ctx, 6));
        customPill.setBackground(UiKit.pill(palette.tonal, 0, 0));
        TextView custLbl = UiKit.label(ctx, showCustomizer ? "收起配色" : "自定义外观", 12f, palette.textSecondary, true);
        ImageView custIc = UiKit.iconView(ctx, R.drawable.ic_edit, 13, palette.textMuted);
        custIc.setRotation(showCustomizer ? -14f : 0f);
        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 13), UiKit.dp(ctx, 13));
        icLp.leftMargin = UiKit.dp(ctx, 5);
        customPill.addView(custLbl);
        customPill.addView(custIc, icLp);
        UiKit.attachPress(customPill, SpringEngine.PRESS_BUTTON);
        customPill.setOnClickListener(v -> {
            SpringEngine.hapticTick(v);
            showCustomizer = !showCustomizer;
            custLbl.setText(showCustomizer ? "收起配色" : "自定义外观");
            custIc.animate().rotation(showCustomizer ? -14f : 0f).setDuration(180).setInterpolator(SpringEngine.EASE_OUT).start();
            if (showCustomizer) {
                customizerBox.setVisibility(VISIBLE);
                customizerBox.setAlpha(0f);
                customizerBox.setTranslationY(-UiKit.dpf(ctx, 8f));
                customizerBox.animate().alpha(1f).translationY(0f).setDuration(200).setInterpolator(SpringEngine.EASE_OUT).start();
            } else {
                customizerBox.setVisibility(GONE);
            }
        });
        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        cpLp.topMargin = UiKit.dp(ctx, 8);
        controlsWrap.addView(customPill, cpLp);

        // Live 6-Color Iridescent Swatch Picker
        customizerBox = new LinearLayout(ctx);
        customizerBox.setOrientation(LinearLayout.HORIZONTAL);
        customizerBox.setGravity(Gravity.CENTER);
        customizerBox.setPadding(0, UiKit.dp(ctx, 14), 0, UiKit.dp(ctx, 4));
        customizerBox.setVisibility(showCustomizer ? VISIBLE : GONE);
        for (final MeshSkin skin : ThemeTokens.MESH_SKINS) {
            FrameLayout slot = new FrameLayout(ctx);
            int sz = UiKit.dp(ctx, 42);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(sz, sz);
            slp.leftMargin = UiKit.dp(ctx, 4);
            slp.rightMargin = UiKit.dp(ctx, 4);
            if (skin.id == activeSkin.id) {
                slot.setBackground(UiKit.pill(0x00000000, UiKit.dp(ctx, 2f), palette.textPrimary));
            }
            View dot = new View(ctx);
            dot.setBackground(UiKit.gradCircle(skin.gradStart, skin.gradEnd, Math.max(1, UiKit.dp(ctx, 0.8f)), palette.border));
            slot.addView(dot, new LayoutParams(UiKit.dp(ctx, 32), UiKit.dp(ctx, 32), Gravity.CENTER));
            UiKit.attachPress(slot, SpringEngine.PRESS_ICON);
            slot.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                activeSkin = skin;
                settledDrawable.setSkin(skin);
                settledLandscapeCard.setScaleX(0.97f);
                settledLandscapeCard.setScaleY(0.97f);
                settledLandscapeCard.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(SpringEngine.EASE_OUT).start();
                if (settledSparkSeal != null) {
                    settledSparkSeal.animate().rotationBy(90f).setDuration(260).setInterpolator(SpringEngine.EASE_OUT).start();
                }
                if (callbacks != null) callbacks.onSelectSkin(activeTask.id, skin.id);
            });
            customizerBox.addView(slot, slp);
        }
        controlsWrap.addView(customizerBox, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // 3 Circular Quick Actions: 卡片信息 / 专注计时 / 标记完成
        LinearLayout circleRow = new LinearLayout(ctx);
        circleRow.setOrientation(LinearLayout.HORIZONTAL);
        circleRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams crLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        crLp.topMargin = UiKit.dp(ctx, 18);
        circleRow.addView(buildCircleAction(ctx, R.drawable.ic_notebook, "卡片信息", palette.tonal, palette.textPrimary, -8f, this::showInfoModal));
        circleRow.addView(buildCircleAction(ctx, R.drawable.ic_timer, "专注计时", palette.tagHwBg, palette.tagHwFg, -14f, () -> {
            if (callbacks != null) callbacks.onStartFocus(activeTask);
        }));
        boolean done = TaskLogic.isTaskDone(activeTask);
        circleRow.addView(buildCircleAction(ctx, R.drawable.ic_check, done ? "恢复待办" : "标记完成",
                done ? palette.orangeSoft : palette.tealSoft, done ? palette.orange : palette.teal, 10f, () -> {
                    if (callbacks != null) callbacks.onCompleteTask(activeTask.id);
                    close();
                }));
        controlsWrap.addView(circleRow, crLp);

        // Quick Progress Stops (0 / 25 / 50 / 75 / 100%)
        LinearLayout progRow = new LinearLayout(ctx);
        progRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        prLp.topMargin = UiKit.dp(ctx, 18);
        int[] stops = {0, 25, 50, 75, 100};
        for (int i = 0; i < stops.length; i++) {
            final int stop = stops[i];
            boolean sel = activeTask.progress == stop;
            TextView tv = UiKit.label(ctx, stop + "%", 12f, sel ? palette.inkFg : palette.textSecondary, sel);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(0, UiKit.dp(ctx, 9), 0, UiKit.dp(ctx, 9));
            tv.setBackground(UiKit.pill(sel ? palette.inkBg : palette.tonal, 0, 0));
            UiKit.attachPress(tv, SpringEngine.PRESS_BUTTON);
            tv.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                if (callbacks != null) callbacks.onUpdateProgress(activeTask.id, stop);
            });
            LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) stLp.leftMargin = UiKit.dp(ctx, 7);
            progRow.addView(tv, stLp);
        }
        controlsWrap.addView(progRow, prLp);

        // Action List Card
        LinearLayout actionsBox = new LinearLayout(ctx);
        actionsBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        abLp.topMargin = UiKit.dp(ctx, 20);

        TextView secTitle = UiKit.label(ctx, "操作与日程", 13.5f, palette.textPrimary, true);
        LinearLayout.LayoutParams stTitleLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        stTitleLp.bottomMargin = UiKit.dp(ctx, 6);
        actionsBox.addView(secTitle, stTitleLp);

        if ("chaoxing".equals(activeTask.source)) {
            actionsBox.addView(buildActionRow(ctx, R.drawable.ic_sync, palette.tagHwBg, palette.tagHwFg,
                    "打开学习通任务点", "直达课程作业或考试官方页面", "前往 ›", () -> {
                        if (callbacks != null) callbacks.onOpenChaoxing(activeTask);
                    }));
            actionsBox.addView(UiKit.divider(ctx, palette));
        }
        if (TaskLogic.canExportCalendar(activeTask)) {
            actionsBox.addView(buildActionRow(ctx, R.drawable.ic_calendar, palette.orangeSoft, palette.orange,
                    "加入系统日历", "写入课程日程并设置提醒", "导出 ›", () -> {
                        if (callbacks != null) callbacks.onExportCalendar(activeTask);
                    }));
            actionsBox.addView(UiKit.divider(ctx, palette));
        }
        if (!done) {
            long due = DateUtils.parseDueMs(activeTask.dueAt);
            actionsBox.addView(buildActionRow(ctx, R.drawable.ic_clock, palette.tonal, palette.textPrimary,
                    "截止时间延后 1 天", due > 0 ? ("当前 " + DateUtils.formatDateTime(due)) : "设置并推迟一天", "+1天", () -> {
                        if (callbacks != null) callbacks.onDeferTask(activeTask.id);
                    }));
            actionsBox.addView(UiKit.divider(ctx, palette));
        }
        actionsBox.addView(buildActionRow(ctx, R.drawable.ic_pin, palette.tagExamBg, palette.tagExamFg,
                activeTask.pinned ? "取消置顶此卡" : "置顶此任务卡", "置顶后始终排在卡包最前方",
                activeTask.pinned ? "已置顶" : "置顶", () -> {
                    if (callbacks != null) callbacks.onTogglePin(activeTask.id);
                }));
        actionsBox.addView(UiKit.divider(ctx, palette));
        actionsBox.addView(buildActionRow(ctx, R.drawable.ic_edit, palette.tonal, palette.textPrimary,
                "编辑任务与备注", "修改名称、课程、截止时间或进度", "编辑 ›", () -> {
                    if (callbacks != null) callbacks.onEditTask(activeTask);
                }));

        // Other pending cards
        List<TaskItem> siblings = new ArrayList<>();
        for (TaskItem s : allDeckTasks) {
            if (!s.id.equals(activeTask.id)) {
                siblings.add(s);
                if (siblings.size() >= 4) break;
            }
        }
        if (!siblings.isEmpty()) {
            TextView sibHead = UiKit.label(ctx, "其他待办卡片", 13.5f, palette.textPrimary, true);
            LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            shLp.topMargin = UiKit.dp(ctx, 16);
            shLp.bottomMargin = UiKit.dp(ctx, 4);
            actionsBox.addView(sibHead, shLp);
            for (final TaskItem sib : siblings) {
                String cd = TaskLogic.countdownText(sib, nowMs);
                actionsBox.addView(buildActionRow(ctx, R.drawable.ic_wallet, palette.tonal, palette.textSecondary,
                        sib.title, TaskLogic.courseDisplay(sib), cd.isEmpty() ? TaskLogic.kindLabel(sib) : cd, () -> {
                            activeTask = sib;
                            activeSkin = TaskLogic.skinForTask(sib, 1, System.currentTimeMillis());
                            buildDetailContent();
                            if (settledLandscapeCard != null) settledLandscapeCard.setAlpha(1f);
                            if (controlsWrap != null) { controlsWrap.setAlpha(1f); controlsWrap.setTranslationY(0f); }
                            detailScroll.smoothScrollTo(0, 0);
                            if (callbacks != null) callbacks.onJumpSibling(sib);
                        }));
            }
        }

        controlsWrap.addView(actionsBox, abLp);
    }

    private LinearLayout buildCircleAction(Context ctx, int iconRes, String label, int bg, int fg, float rotDeg, Runnable onClick) {
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout orb = new FrameLayout(ctx);
        orb.setBackground(UiKit.pill(bg, Math.max(1, UiKit.dp(ctx, 0.8f)), palette.border));
        ImageView iv = new ImageView(ctx);
        iv.setImageResource(iconRes);
        iv.setColorFilter(fg);
        orb.addView(iv, new LayoutParams(UiKit.dp(ctx, 20), UiKit.dp(ctx, 20), Gravity.CENTER));
        col.addView(orb, new LinearLayout.LayoutParams(UiKit.dp(ctx, 52), UiKit.dp(ctx, 52)));
        TextView tv = UiKit.label(ctx, label, 11.5f, palette.textSecondary, false);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        tlp.topMargin = UiKit.dp(ctx, 7);
        col.addView(tv, tlp);
        UiKit.attachPress(col, SpringEngine.PRESS_ICON, iv, rotDeg);
        col.setOnClickListener(v -> {
            SpringEngine.hapticTick(v);
            onClick.run();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 86), LayoutParams.WRAP_CONTENT);
        col.setLayoutParams(lp);
        return col;
    }

    private LinearLayout buildActionRow(Context ctx, int iconRes, int iconBg, int iconFg,
                                        String title, String sub, String right, Runnable onClick) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, UiKit.dp(ctx, 11), 0, UiKit.dp(ctx, 11));

        FrameLayout badge = new FrameLayout(ctx);
        badge.setBackground(UiKit.pill(iconBg, 0, 0));
        ImageView iv = new ImageView(ctx);
        iv.setImageResource(iconRes);
        iv.setColorFilter(iconFg);
        badge.addView(iv, new LayoutParams(UiKit.dp(ctx, 17), UiKit.dp(ctx, 17), Gravity.CENTER));
        row.addView(badge, new LinearLayout.LayoutParams(UiKit.dp(ctx, 38), UiKit.dp(ctx, 38)));

        LinearLayout txtCol = new LinearLayout(ctx);
        txtCol.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = UiKit.label(ctx, title, 14f, palette.textPrimary, true);
        t1.setMaxLines(1); t1.setEllipsize(TextUtils.TruncateAt.END);
        TextView t2 = UiKit.label(ctx, sub, 11.5f, palette.textMuted, false);
        t2.setMaxLines(1); t2.setEllipsize(TextUtils.TruncateAt.END);
        txtCol.addView(t1);
        txtCol.addView(t2);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = UiKit.dp(ctx, 12);
        tlp.rightMargin = UiKit.dp(ctx, 10);
        row.addView(txtCol, tlp);

        TextView rtv = UiKit.label(ctx, right, 12.5f, palette.textPrimary, true);
        row.addView(rtv);

        UiKit.attachPress(row, SpringEngine.PRESS_ROW);
        row.setOnClickListener(v -> {
            SpringEngine.hapticTick(v);
            onClick.run();
        });
        return row;
    }

    /** Centered Frosted Card Info Modal with Miniature Iridescent Card Preview */
    private void showInfoModal() {
        Context ctx = getContext();
        confirmDelete = false;
        infoModalBackdrop.removeAllViews();
        infoModalBackdrop.setBackgroundColor(palette.scrim);
        infoModalBackdrop.setOnClickListener(v -> hideInfoModal());

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(UiKit.dp(ctx, 22), UiKit.dp(ctx, 20), UiKit.dp(ctx, 22), UiKit.dp(ctx, 20));
        card.setBackground(UiKit.roundRect(palette.surfaceElevated, UiKit.dpf(ctx, 26f),
                Math.max(1, UiKit.dp(ctx, 0.8f)), palette.border));
        card.setElevation(UiKit.dpf(ctx, 22f));
        card.setClickable(true);

        card.addView(UiKit.label(ctx, "卡片信息", 15.5f, palette.textPrimary, true));

        // Miniature iridescent landscape card preview
        FrameLayout mini = new FrameLayout(ctx);
        mini.setBackground(new UiKit.IridescentMeshDrawable(activeSkin, UiKit.dpf(ctx, 12f), true));
        mini.setElevation(UiKit.dpf(ctx, 4f));
        FrameLayout seal = UiKit.buildSparkSeal(ctx, activeSkin, 0.72f);
        LayoutParams slp = new LayoutParams(seal.getLayoutParams().width, seal.getLayoutParams().height, Gravity.BOTTOM | Gravity.END);
        slp.rightMargin = UiKit.dp(ctx, 7);
        slp.bottomMargin = UiKit.dp(ctx, 6);
        mini.addView(seal, slp);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 112), UiKit.dp(ctx, 70));
        mlp.topMargin = UiKit.dp(ctx, 14);
        mlp.bottomMargin = UiKit.dp(ctx, 14);
        card.addView(mini, mlp);

        ScrollView sv = new ScrollView(ctx);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout specs = new LinearLayout(ctx);
        specs.setOrientation(LinearLayout.VERTICAL);
        addSpecRow(ctx, specs, "任务名称", activeTask.title);
        addSpecRow(ctx, specs, "所属课程", TaskLogic.courseDisplay(activeTask));
        addSpecRow(ctx, specs, "任务类型", TaskLogic.kindLabel(activeTask));
        long due = DateUtils.parseDueMs(activeTask.dueAt);
        addSpecRow(ctx, specs, "截止时间", due > 0 ? DateUtils.formatFullDateTime(due) : "未设置");
        addSpecRow(ctx, specs, "完成进度", activeTask.progress + "% · " + (TaskLogic.isTaskDone(activeTask) ? "已完成" : "进行中"));
        if (activeTask.sourceStatus != null && !activeTask.sourceStatus.isEmpty()) {
            addSpecRow(ctx, specs, "平台状态", activeTask.sourceStatus);
        }
        if (activeTask.note != null && !activeTask.note.isEmpty()) {
            addSpecRow(ctx, specs, "备注说明", activeTask.note);
        }
        sv.addView(specs, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        svLp.weight = 1f;
        card.addView(sv, svLp);

        final LinearLayout btnRow = new LinearLayout(ctx);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        brLp.topMargin = UiKit.dp(ctx, 16);
        populateInfoButtons(ctx, btnRow);
        card.addView(btnRow, brLp);

        int maxW = Math.min(UiKit.dp(ctx, 380), Math.round(getResources().getDisplayMetrics().widthPixels * 0.88f));
        LayoutParams clp = new LayoutParams(maxW, LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        infoModalBackdrop.addView(card, clp);

        // Crisp 0.94 -> 1.0 entrance (never scale(0))
        infoModalBackdrop.setVisibility(VISIBLE);
        infoModalBackdrop.setAlpha(0f);
        card.setScaleX(0.94f);
        card.setScaleY(0.94f);
        infoModalBackdrop.animate().alpha(1f).setDuration(190).setInterpolator(SpringEngine.EASE_OUT).start();
        card.animate().scaleX(1f).scaleY(1f).setDuration(230).setInterpolator(SpringEngine.EASE_OUT).start();
    }

    private void populateInfoButtons(Context ctx, LinearLayout btnRow) {
        btnRow.removeAllViews();
        if (confirmDelete) {
            TextView cancel = UiKit.pillButton(ctx, "取消", palette.tonal, palette.textSecondary, 0, 42);
            cancel.setOnClickListener(v -> { confirmDelete = false; populateInfoButtons(ctx, btnRow); });
            TextView del = UiKit.pillButton(ctx, "确认删除", palette.danger, 0xFFFFFFFF, 0, 42);
            del.setOnClickListener(v -> {
                SpringEngine.hapticConfirm(v);
                hideInfoModal();
                String id = activeTask.id;
                close();
                if (callbacks != null) callbacks.onDeleteTask(id);
            });
            btnRow.addView(cancel, new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 42), 1f));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 42), 1f);
            dlp.leftMargin = UiKit.dp(ctx, 10);
            btnRow.addView(del, dlp);
        } else {
            TextView edit = UiKit.pillButton(ctx, "编辑", palette.inkBg, palette.inkFg, 0, 42);
            edit.setOnClickListener(v -> {
                hideInfoModal();
                if (callbacks != null) callbacks.onEditTask(activeTask);
            });
            TextView del = UiKit.pillButton(ctx, "删除", palette.dangerSoft, palette.danger, 0, 42);
            del.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                confirmDelete = true;
                populateInfoButtons(ctx, btnRow);
            });
            btnRow.addView(edit, new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 42), 1f));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 42), 1f);
            dlp.leftMargin = UiKit.dp(ctx, 10);
            btnRow.addView(del, dlp);
        }
    }

    private void addSpecRow(Context ctx, LinearLayout parent, String k, String v) {
        if (parent.getChildCount() > 0) parent.addView(UiKit.divider(ctx, palette));
        LinearLayout r = new LinearLayout(ctx);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setPadding(0, UiKit.dp(ctx, 8), 0, UiKit.dp(ctx, 8));
        TextView kt = UiKit.label(ctx, k, 12.5f, palette.textMuted, false);
        TextView vt = UiKit.label(ctx, v, 13f, palette.textPrimary, true);
        vt.setGravity(Gravity.END);
        vt.setMaxLines(3);
        vt.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(kt, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        vlp.leftMargin = UiKit.dp(ctx, 12);
        r.addView(vt, vlp);
        parent.addView(r);
    }

    private void hideInfoModal() {
        if (infoModalBackdrop.getVisibility() != VISIBLE) return;
        infoModalBackdrop.animate().alpha(0f).setDuration(140).setInterpolator(SpringEngine.EASE_OUT)
                .withEndAction(() -> infoModalBackdrop.setVisibility(GONE)).start();
    }
}
