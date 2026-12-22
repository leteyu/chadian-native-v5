package com.chadianwangle.v5.ui;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Paint;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;

import com.chadianwangle.v5.R;
import com.chadianwangle.v5.core.DateUtils;
import com.chadianwangle.v5.core.SpringEngine;
import com.chadianwangle.v5.core.TaskLogic;
import com.chadianwangle.v5.core.ThemeTokens;
import com.chadianwangle.v5.model.AppModels.AppState;
import com.chadianwangle.v5.model.AppModels.MeshSkin;
import com.chadianwangle.v5.model.AppModels.TaskItem;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure Native Android All-Cards Catalog View (Zero WebView, Zero Card Squashing!).
 * - Spotlight search bar + multi-select batch bar + inline '+' orb
 * - Horizontal filter chips + kind chips + semester/sort selectors + notices button
 * - Security verification banner when Chaoxing triggers 9010/slider
 * - Native ScrollView task rows with iridescent mesh emblems, tactile checkboxes, progress bars & collapsible archive
 */
public final class TaskCatalogView extends LinearLayout {

    public interface Callbacks {
        void onTapTask(TaskItem task);
        void onToggleDone(String taskId);
        void onEditTask(TaskItem task);
        void onExportCalendar(TaskItem task);
        void onBatchExportCalendar(Set<String> ids);
        void onBatchDelete(Set<String> ids);
        void onClearCompleted();
        void onQuickAdd();
        void onOpenNotices();
        void onOpenSecurityVerify();
    }

    private static final String[][] QUICK_FILTERS = {
        {"all", "全部"}, {"today", "今日"}, {"soon", "临近"},
        {"exam", "考试"}, {"overdue", "逾期"}, {"pinned", "置顶"}
    };
    private static final String[][] KIND_FILTERS = {
        {"all", "全部"}, {"homework", "作业"}, {"exam", "考试"},
        {"chapter", "章节"}, {"quiz", "练习"}, {"topic", "讨论"},
        {"sign", "签到"}, {"notice", "通知"}, {"other", "其他"}
    };

    private final Callbacks callbacks;
    private ThemeTokens.Palette palette = ThemeTokens.LIGHT;
    private AppState state;
    private boolean securityBlocked = false;
    private int unreadNotices = 0;

    private String searchText = "";
    private String quickFilter = "all";
    private String kindFilter = "all";
    private String semesterFilter = "all";
    private String sortMode = "due";
    private boolean selectMode = false;
    private final Set<String> selectedIds = new HashSet<>();
    private boolean showArchived = false;

    // UI references
    private LinearLayout searchBar;
    private ImageView searchIcon;
    private EditText searchInput;
    private FrameLayout clearSearchBtn;
    private TextView selectModeBtn;
    private FrameLayout addOrb;
    private ImageView addOrbIcon;
    private LinearLayout quickChipRow;
    private LinearLayout kindChipRow;
    private TextView semesterBtn;
    private TextView sortBtn;
    private TextView resetFilterBtn;
    private LinearLayout mailBtn;
    private View mailDot;
    private LinearLayout batchBar;
    private TextView batchCountTv;
    private ScrollView listScroll;
    private LinearLayout listCol;
    private ObjectAnimator emptyFloatAnim;

    public TaskCatalogView(Context ctx, Callbacks callbacks) {
        super(ctx);
        this.callbacks = callbacks;
        setOrientation(VERTICAL);
        buildHeaderChrome(ctx);
    }

    private void buildHeaderChrome(Context ctx) {
        // 1. Spotlight Search Bar + Multi-Select + '+' Orb
        LinearLayout topRow = new LinearLayout(ctx);
        topRow.setOrientation(HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        topRow.setPadding(UiKit.dp(ctx, 16), UiKit.dp(ctx, 4), UiKit.dp(ctx, 16), UiKit.dp(ctx, 8));

        searchBar = new LinearLayout(ctx);
        searchBar.setOrientation(HORIZONTAL);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setPadding(UiKit.dp(ctx, 14), 0, UiKit.dp(ctx, 8), 0);

        searchIcon = UiKit.iconView(ctx, R.drawable.ic_search, 16, palette.textMuted);
        searchBar.addView(searchIcon);

        searchInput = new EditText(ctx);
        searchInput.setHint("搜索课程、任务或考试…");
        searchInput.setTextSize(14f);
        searchInput.setSingleLine(true);
        searchInput.setBackground(null);
        searchInput.setPadding(UiKit.dp(ctx, 9), 0, UiKit.dp(ctx, 6), 0);
        searchInput.setOnFocusChangeListener((v, hasFocus) -> {
            searchIcon.animate().scaleX(hasFocus ? 1.12f : 1f).scaleY(hasFocus ? 1.12f : 1f)
                    .setDuration(170).setInterpolator(SpringEngine.EASE_OUT).start();
            searchIcon.setColorFilter(hasFocus ? palette.textPrimary : palette.textMuted);
            searchBar.setBackground(UiKit.pill(hasFocus ? palette.surface : palette.tonal,
                    Math.max(1, UiKit.dp(ctx, hasFocus ? 1f : 0.6f)), hasFocus ? palette.borderStrong : palette.border));
        });
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                searchText = s != null ? s.toString() : "";
                clearSearchBtn.setVisibility(searchText.isEmpty() ? GONE : VISIBLE);
                renderBody();
            }
        });
        searchBar.addView(searchInput, new LayoutParams(0, UiKit.dp(ctx, 42), 1f));

        clearSearchBtn = new FrameLayout(ctx);
        clearSearchBtn.setVisibility(GONE);
        ImageView clrIc = UiKit.iconView(ctx, R.drawable.ic_close, 12, palette.textSecondary);
        clearSearchBtn.addView(clrIc, new FrameLayout.LayoutParams(UiKit.dp(ctx, 12), UiKit.dp(ctx, 12), Gravity.CENTER));
        clearSearchBtn.setOnClickListener(v -> {
            searchInput.setText("");
        });
        searchBar.addView(clearSearchBtn, new LayoutParams(UiKit.dp(ctx, 26), UiKit.dp(ctx, 26)));

        topRow.addView(searchBar, new LayoutParams(0, UiKit.dp(ctx, 42), 1f));

        selectModeBtn = UiKit.label(ctx, "多选", 12.5f, palette.textSecondary, true);
        selectModeBtn.setGravity(Gravity.CENTER);
        selectModeBtn.setPadding(UiKit.dp(ctx, 14), 0, UiKit.dp(ctx, 14), 0);
        UiKit.attachPress(selectModeBtn, SpringEngine.PRESS_BUTTON);
        selectModeBtn.setOnClickListener(v -> {
            SpringEngine.hapticTick(v);
            selectMode = !selectMode;
            selectedIds.clear();
            renderBody();
        });
        LayoutParams sbLp = new LayoutParams(LayoutParams.WRAP_CONTENT, UiKit.dp(ctx, 42));
        sbLp.leftMargin = UiKit.dp(ctx, 8);
        topRow.addView(selectModeBtn, sbLp);

        addOrb = new FrameLayout(ctx);
        addOrbIcon = new ImageView(ctx);
        addOrbIcon.setImageResource(R.drawable.ic_plus);
        addOrb.addView(addOrbIcon, new FrameLayout.LayoutParams(UiKit.dp(ctx, 17), UiKit.dp(ctx, 17), Gravity.CENTER));
        UiKit.attachPress(addOrb, SpringEngine.PRESS_ICON, addOrbIcon, 45f);
        addOrb.setOnClickListener(v -> {
            SpringEngine.hapticTick(v);
            if (callbacks != null) callbacks.onQuickAdd();
        });
        LayoutParams aoLp = new LayoutParams(UiKit.dp(ctx, 42), UiKit.dp(ctx, 42));
        aoLp.leftMargin = UiKit.dp(ctx, 8);
        topRow.addView(addOrb, aoLp);
        addView(topRow, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // 2. Quick Filter Chips
        HorizontalScrollView qScroll = new HorizontalScrollView(ctx);
        qScroll.setHorizontalScrollBarEnabled(false);
        quickChipRow = new LinearLayout(ctx);
        quickChipRow.setOrientation(HORIZONTAL);
        quickChipRow.setPadding(UiKit.dp(ctx, 16), UiKit.dp(ctx, 2), UiKit.dp(ctx, 16), UiKit.dp(ctx, 6));
        qScroll.addView(quickChipRow);
        addView(qScroll, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // 3. Kind Filter Strip
        HorizontalScrollView kScroll = new HorizontalScrollView(ctx);
        kScroll.setHorizontalScrollBarEnabled(false);
        kindChipRow = new LinearLayout(ctx);
        kindChipRow.setOrientation(HORIZONTAL);
        kindChipRow.setGravity(Gravity.CENTER_VERTICAL);
        kindChipRow.setPadding(UiKit.dp(ctx, 16), 0, UiKit.dp(ctx, 16), UiKit.dp(ctx, 6));
        kScroll.addView(kindChipRow);
        addView(kScroll, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // 4. Unified Compact Toolbar: Semester + Sort + Reset + Notices
        LinearLayout metaRow = new LinearLayout(ctx);
        metaRow.setOrientation(HORIZONTAL);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);
        metaRow.setPadding(UiKit.dp(ctx, 16), 0, UiKit.dp(ctx, 16), UiKit.dp(ctx, 8));

        semesterBtn = buildSelectorPill(ctx, "全部学期 ▾");
        semesterBtn.setOnClickListener(v -> showSemesterMenu(v));
        metaRow.addView(semesterBtn);

        sortBtn = buildSelectorPill(ctx, "截止时间 ▾");
        sortBtn.setOnClickListener(v -> showSortMenu(v));
        LayoutParams srtLp = new LayoutParams(LayoutParams.WRAP_CONTENT, UiKit.dp(ctx, 32));
        srtLp.leftMargin = UiKit.dp(ctx, 8);
        metaRow.addView(sortBtn, srtLp);

        metaRow.addView(new View(ctx), new LayoutParams(0, 1, 1f));

        resetFilterBtn = UiKit.label(ctx, "重置", 12f, palette.textPrimary, true);
        resetFilterBtn.setPadding(UiKit.dp(ctx, 8), UiKit.dp(ctx, 5), UiKit.dp(ctx, 8), UiKit.dp(ctx, 5));
        resetFilterBtn.setVisibility(GONE);
        resetFilterBtn.setOnClickListener(v -> resetFilters());
        metaRow.addView(resetFilterBtn);

        mailBtn = new LinearLayout(ctx);
        mailBtn.setOrientation(HORIZONTAL);
        mailBtn.setGravity(Gravity.CENTER_VERTICAL);
        mailBtn.setPadding(UiKit.dp(ctx, 12), 0, UiKit.dp(ctx, 12), 0);
        TextView mailTv = UiKit.label(ctx, "消息", 12f, palette.textPrimary, true);
        mailBtn.addView(mailTv);
        mailDot = new View(ctx);
        mailDot.setVisibility(GONE);
        LayoutParams mdLp = new LayoutParams(UiKit.dp(ctx, 6.5f), UiKit.dp(ctx, 6.5f));
        mdLp.leftMargin = UiKit.dp(ctx, 5);
        mailBtn.addView(mailDot, mdLp);
        UiKit.attachPress(mailBtn, SpringEngine.PRESS_BUTTON);
        mailBtn.setOnClickListener(v -> {
            SpringEngine.hapticTick(v);
            if (callbacks != null) callbacks.onOpenNotices();
        });
        metaRow.addView(mailBtn, new LayoutParams(LayoutParams.WRAP_CONTENT, UiKit.dp(ctx, 32)));
        addView(metaRow, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // 5. Batch Selection Bar
        batchBar = new LinearLayout(ctx);
        batchBar.setOrientation(HORIZONTAL);
        batchBar.setGravity(Gravity.CENTER_VERTICAL);
        batchBar.setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 9), UiKit.dp(ctx, 12), UiKit.dp(ctx, 9));
        batchBar.setVisibility(GONE);
        batchCountTv = UiKit.label(ctx, "已选 0 项", 13f, palette.textPrimary, true);
        batchBar.addView(batchCountTv, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        TextView allBtn = UiKit.pillButton(ctx, "全选", palette.surface, palette.textPrimary, 0, 32);
        allBtn.setTextSize(12f);
        allBtn.setOnClickListener(v -> selectAllVisible());
        batchBar.addView(allBtn, new LayoutParams(LayoutParams.WRAP_CONTENT, UiKit.dp(ctx, 32)));

        TextView calBtn = UiKit.pillButton(ctx, "考试入日历", palette.orangeSoft, palette.orange, 0, 32);
        calBtn.setTextSize(12f);
        calBtn.setOnClickListener(v -> {
            if (!selectedIds.isEmpty() && callbacks != null) callbacks.onBatchExportCalendar(new HashSet<>(selectedIds));
            selectMode = false; selectedIds.clear(); renderBody();
        });
        LayoutParams clp = new LayoutParams(LayoutParams.WRAP_CONTENT, UiKit.dp(ctx, 32));
        clp.leftMargin = UiKit.dp(ctx, 6);
        batchBar.addView(calBtn, clp);

        TextView delBtn = UiKit.pillButton(ctx, "删除", palette.danger, 0xFFFFFFFF, 0, 32);
        delBtn.setTextSize(12f);
        delBtn.setOnClickListener(v -> {
            if (!selectedIds.isEmpty() && callbacks != null) callbacks.onBatchDelete(new HashSet<>(selectedIds));
            selectMode = false; selectedIds.clear(); renderBody();
        });
        LayoutParams dlp = new LayoutParams(LayoutParams.WRAP_CONTENT, UiKit.dp(ctx, 32));
        dlp.leftMargin = UiKit.dp(ctx, 6);
        batchBar.addView(delBtn, dlp);

        LayoutParams bbLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        bbLp.leftMargin = UiKit.dp(ctx, 16);
        bbLp.rightMargin = UiKit.dp(ctx, 16);
        bbLp.bottomMargin = UiKit.dp(ctx, 8);
        addView(batchBar, bbLp);

        // 6. Native ScrollView for Cards (NEVER squashes or freezes!)
        listScroll = new ScrollView(ctx);
        listScroll.setVerticalScrollBarEnabled(false);
        listScroll.setFillViewport(false);
        listCol = new LinearLayout(ctx);
        listCol.setOrientation(VERTICAL);
        listCol.setPadding(UiKit.dp(ctx, 16), UiKit.dp(ctx, 4), UiKit.dp(ctx, 16), UiKit.dp(ctx, 112));
        listScroll.addView(listCol, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addView(listScroll, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private TextView buildSelectorPill(Context ctx, String label) {
        TextView tv = UiKit.label(ctx, label, 12f, palette.textPrimary, true);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(UiKit.dp(ctx, 12), 0, UiKit.dp(ctx, 12), 0);
        tv.setMinimumHeight(UiKit.dp(ctx, 32));
        UiKit.attachPress(tv, SpringEngine.PRESS_BUTTON);
        return tv;
    }

    public void update(AppState st, boolean blocked, int unreadCount, ThemeTokens.Palette p) {
        this.state = st;
        this.securityBlocked = blocked;
        this.unreadNotices = unreadCount;
        this.palette = p;
        applyThemeColors();
        renderBody();
    }

    private void applyThemeColors() {
        Context ctx = getContext();
        searchBar.setBackground(UiKit.pill(palette.tonal, Math.max(1, UiKit.dp(ctx, 0.6f)), palette.border));
        searchIcon.setColorFilter(palette.textMuted);
        searchInput.setTextColor(palette.textPrimary);
        searchInput.setHintTextColor(palette.textMuted);
        clearSearchBtn.setBackground(UiKit.pill(palette.surface, 0, 0));
        addOrb.setBackground(UiKit.pill(palette.inkBg, 0, 0));
        addOrbIcon.setColorFilter(palette.inkFg);
        semesterBtn.setTextColor(palette.textPrimary);
        semesterBtn.setBackground(UiKit.pill(palette.tonal, Math.max(1, UiKit.dp(ctx, 0.6f)), palette.border));
        sortBtn.setTextColor(palette.textPrimary);
        sortBtn.setBackground(UiKit.pill(palette.tonal, Math.max(1, UiKit.dp(ctx, 0.6f)), palette.border));
        resetFilterBtn.setTextColor(palette.textPrimary);
        mailBtn.setBackground(UiKit.pill(palette.tonal, Math.max(1, UiKit.dp(ctx, 0.6f)), palette.border));
        ((TextView) mailBtn.getChildAt(0)).setTextColor(palette.textPrimary);
        mailDot.setBackground(UiKit.pill(palette.danger, 0, 0));
        batchBar.setBackground(UiKit.roundRect(palette.tonal, UiKit.dpf(ctx, 18f), Math.max(1, UiKit.dp(ctx, 0.8f)), palette.border));
        batchCountTv.setTextColor(palette.textPrimary);
    }

    private boolean hasActiveFilters() {
        return !searchText.trim().isEmpty() || !"all".equals(quickFilter)
                || !"all".equals(kindFilter) || !"all".equals(semesterFilter) || !"due".equals(sortMode);
    }

    private void resetFilters() {
        searchText = "";
        searchInput.setText("");
        quickFilter = "all";
        kindFilter = "all";
        semesterFilter = "all";
        sortMode = "due";
        renderBody();
    }

    private void renderBody() {
        if (state == null) return;
        Context ctx = getContext();
        long nowMs = System.currentTimeMillis();

        // Update select mode button & batch bar
        selectModeBtn.setText(selectMode ? "完成" : "多选");
        selectModeBtn.setTextColor(selectMode ? palette.inkFg : palette.textSecondary);
        selectModeBtn.setBackground(UiKit.pill(selectMode ? palette.inkBg : palette.tonal,
                Math.max(1, UiKit.dp(ctx, 0.6f)), selectMode ? palette.inkBg : palette.border));
        batchBar.setVisibility(selectMode ? VISIBLE : GONE);
        batchCountTv.setText("已选 " + selectedIds.size() + " 项");

        semesterBtn.setText(("all".equals(semesterFilter) ? "全部学期" : semesterFilter) + " ▾");
        sortBtn.setText(("created".equals(sortMode) ? "添加时间" : ("progress".equals(sortMode) ? "完成进度" : "截止时间")) + " ▾");
        resetFilterBtn.setVisibility(hasActiveFilters() ? VISIBLE : GONE);
        mailDot.setVisibility(unreadNotices > 0 ? VISIBLE : GONE);

        // Compute scoped counts
        List<TaskItem> scoped = new ArrayList<>();
        Map<String, Integer> kindCounts = new HashMap<>();
        for (TaskItem t : state.tasks) {
            if (TaskLogic.passesSettingsVisibility(t, state.settings)) {
                scoped.add(t);
                String k = TaskLogic.taskKindKey(t);
                kindCounts.put(k, (kindCounts.containsKey(k) ? kindCounts.get(k) : 0) + 1);
            }
        }

        // Rebuild quick filter chips
        quickChipRow.removeAllViews();
        for (final String[] def : QUICK_FILTERS) {
            boolean active = def[0].equals(quickFilter);
            LinearLayout chip = new LinearLayout(ctx);
            chip.setOrientation(HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setPadding(UiKit.dp(ctx, 13), UiKit.dp(ctx, 7), UiKit.dp(ctx, 13), UiKit.dp(ctx, 7));
            chip.setBackground(UiKit.pill(active ? palette.inkBg : palette.surface,
                    Math.max(1, UiKit.dp(ctx, 0.8f)), active ? palette.inkBg : palette.border));
            if (active) {
                ImageView ck = UiKit.iconView(ctx, R.drawable.ic_check, 13, palette.inkFg);
                LayoutParams cklp = new LayoutParams(UiKit.dp(ctx, 13), UiKit.dp(ctx, 13));
                cklp.rightMargin = UiKit.dp(ctx, 5);
                chip.addView(ck, cklp);
            }
            chip.addView(UiKit.label(ctx, def[1], 12.5f, active ? palette.inkFg : palette.textSecondary, active));
            UiKit.attachPress(chip, SpringEngine.PRESS_BUTTON);
            chip.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                quickFilter = def[0];
                renderBody();
            });
            LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            lp.rightMargin = UiKit.dp(ctx, 7);
            quickChipRow.addView(chip, lp);
        }

        // Rebuild kind chips
        kindChipRow.removeAllViews();
        TextView prefix = UiKit.label(ctx, "只看", 11.5f, palette.textMuted, false);
        LayoutParams plp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        plp.rightMargin = UiKit.dp(ctx, 6);
        kindChipRow.addView(prefix, plp);
        for (final String[] def : KIND_FILTERS) {
            int cnt = "all".equals(def[0]) ? scoped.size() : (kindCounts.containsKey(def[0]) ? kindCounts.get(def[0]) : 0);
            if (!"all".equals(def[0]) && cnt == 0) continue;
            boolean active = def[0].equals(kindFilter);
            TextView tv = UiKit.label(ctx, def[1] + (cnt > 0 ? (" " + cnt) : ""), 12f,
                    active ? palette.textPrimary : palette.textSecondary, active);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(UiKit.dp(ctx, 10), UiKit.dp(ctx, 4), UiKit.dp(ctx, 10), UiKit.dp(ctx, 4));
            if (active) tv.setBackground(UiKit.pill(palette.tonal, 0, 0));
            tv.setOnClickListener(v -> { kindFilter = def[0]; renderBody(); });
            LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            lp.rightMargin = UiKit.dp(ctx, 4);
            kindChipRow.addView(tv, lp);
        }

        // Filter and split active vs archived
        List<TaskItem> filtered = TaskLogic.filterAndSort(state.tasks, state.settings, searchText,
                quickFilter, kindFilter, semesterFilter, sortMode, nowMs);
        List<TaskItem> activeList = new ArrayList<>();
        List<TaskItem> doneList = new ArrayList<>();
        for (TaskItem t : filtered) {
            if (TaskLogic.isTaskDone(t)) doneList.add(t);
            else activeList.add(t);
        }

        if (emptyFloatAnim != null) { emptyFloatAnim.cancel(); emptyFloatAnim = null; }
        listCol.removeAllViews();

        // Security Verification Banner
        if (securityBlocked) {
            LinearLayout banner = new LinearLayout(ctx);
            banner.setOrientation(HORIZONTAL);
            banner.setGravity(Gravity.CENTER_VERTICAL);
            banner.setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 12), UiKit.dp(ctx, 12), UiKit.dp(ctx, 12));
            banner.setBackground(UiKit.roundRect(palette.dangerSoft, UiKit.dpf(ctx, 18f),
                    Math.max(1, UiKit.dp(ctx, 0.8f)), ThemeTokens.withAlpha(palette.danger, 0.25f)));
            TextView bt = UiKit.label(ctx, "学习通触发了安全验证，完成官方验证后即可恢复完整同步。", 12.5f, palette.danger, true);
            bt.setLineSpacing(UiKit.dpf(ctx, 2f), 1f);
            banner.addView(bt, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            TextView goBtn = UiKit.pillButton(ctx, "去验证", palette.danger, 0xFFFFFFFF, 0, 34);
            goBtn.setTextSize(12f);
            goBtn.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                if (callbacks != null) callbacks.onOpenSecurityVerify();
            });
            LayoutParams glp = new LayoutParams(LayoutParams.WRAP_CONTENT, UiKit.dp(ctx, 34));
            glp.leftMargin = UiKit.dp(ctx, 10);
            banner.addView(goBtn, glp);
            LayoutParams blp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            blp.bottomMargin = UiKit.dp(ctx, 12);
            listCol.addView(banner, blp);
        }

        // Empty State
        if (activeList.isEmpty() && doneList.isEmpty()) {
            LinearLayout empty = new LinearLayout(ctx);
            empty.setOrientation(VERTICAL);
            empty.setGravity(Gravity.CENTER_HORIZONTAL);
            empty.setPadding(UiKit.dp(ctx, 24), UiKit.dp(ctx, 36), UiKit.dp(ctx, 24), UiKit.dp(ctx, 36));
            empty.setBackground(UiKit.roundRect(palette.surface, UiKit.dpf(ctx, 24f),
                    Math.max(1, UiKit.dp(ctx, 0.8f)), palette.border));
            FrameLayout orb = new FrameLayout(ctx);
            orb.setBackground(UiKit.roundRect(palette.tonal, UiKit.dpf(ctx, 20f), 0, 0));
            ImageView wiv = new ImageView(ctx);
            wiv.setImageResource(R.drawable.ic_wallet);
            wiv.setColorFilter(palette.textPrimary);
            orb.addView(wiv, new FrameLayout.LayoutParams(UiKit.dp(ctx, 26), UiKit.dp(ctx, 26), Gravity.CENTER));
            empty.addView(orb, new LayoutParams(UiKit.dp(ctx, 56), UiKit.dp(ctx, 56)));
            if (!SpringEngine.isReducedMotion(ctx)) {
                emptyFloatAnim = ObjectAnimator.ofFloat(orb, "translationY", 0f, -UiKit.dpf(ctx, 6f));
                emptyFloatAnim.setDuration(2200);
                emptyFloatAnim.setInterpolator(SpringEngine.GENTLE_FLOAT);
                emptyFloatAnim.setRepeatMode(ValueAnimator.REVERSE);
                emptyFloatAnim.setRepeatCount(ValueAnimator.INFINITE);
                emptyFloatAnim.start();
            }
            TextView h = UiKit.label(ctx, hasActiveFilters() ? "没有匹配的票卡" : "票夹里还是空的", 16.5f, palette.textPrimary, true);
            LayoutParams hlp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            hlp.topMargin = UiKit.dp(ctx, 14);
            empty.addView(h, hlp);
            TextView sub = UiKit.label(ctx, hasActiveFilters() ? "清空搜索词或重置筛选条件试试" : "点右上角 + 新建卡片，或连接学习通同步", 12.5f, palette.textMuted, false);
            sub.setGravity(Gravity.CENTER);
            LayoutParams slp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            slp.topMargin = UiKit.dp(ctx, 6);
            empty.addView(sub, slp);
            TextView cta = UiKit.pillButton(ctx, hasActiveFilters() ? "重置筛选" : "新建卡片", palette.inkBg, palette.inkFg, 0, 42);
            cta.setOnClickListener(v -> {
                if (hasActiveFilters()) resetFilters();
                else if (callbacks != null) callbacks.onQuickAdd();
            });
            LayoutParams clp = new LayoutParams(LayoutParams.WRAP_CONTENT, UiKit.dp(ctx, 42));
            clp.topMargin = UiKit.dp(ctx, 16);
            empty.addView(cta, clp);
            listCol.addView(empty, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            return;
        }

        // Active Task Cards
        for (int i = 0; i < activeList.size(); i++) {
            listCol.addView(buildTaskCard(ctx, activeList.get(i), i, nowMs));
        }

        // Collapsible Completed Archive
        if (!doneList.isEmpty()) {
            LinearLayout archBar = new LinearLayout(ctx);
            archBar.setOrientation(HORIZONTAL);
            archBar.setGravity(Gravity.CENTER_VERTICAL);
            archBar.setPadding(UiKit.dp(ctx, 16), UiKit.dp(ctx, 13), UiKit.dp(ctx, 14), UiKit.dp(ctx, 13));
            archBar.setBackground(UiKit.roundRect(palette.surface, UiKit.dpf(ctx, 18f),
                    Math.max(1, UiKit.dp(ctx, 0.8f)), palette.border));
            archBar.addView(UiKit.label(ctx, "已归档票卡", 14f, palette.textPrimary, true));
            TextView cntBadge = UiKit.label(ctx, String.valueOf(doneList.size()), 11.5f, palette.teal, true);
            cntBadge.setPadding(UiKit.dp(ctx, 9), UiKit.dp(ctx, 2), UiKit.dp(ctx, 9), UiKit.dp(ctx, 2));
            cntBadge.setBackground(UiKit.pill(palette.tealSoft, 0, 0));
            LayoutParams cblp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            cblp.leftMargin = UiKit.dp(ctx, 8);
            archBar.addView(cntBadge, cblp);
            archBar.addView(new View(ctx), new LayoutParams(0, 1, 1f));
            if (showArchived) {
                TextView clr = UiKit.label(ctx, "清空", 12.5f, palette.danger, true);
                clr.setPadding(UiKit.dp(ctx, 8), UiKit.dp(ctx, 4), UiKit.dp(ctx, 8), UiKit.dp(ctx, 4));
                clr.setOnClickListener(v -> { if (callbacks != null) callbacks.onClearCompleted(); });
                archBar.addView(clr);
            }
            ImageView chev = UiKit.iconView(ctx, R.drawable.ic_chevron_down, 16, palette.textSecondary);
            chev.setRotation(showArchived ? 180f : 0f);
            archBar.addView(chev);
            UiKit.attachPress(archBar, SpringEngine.PRESS_ROW);
            archBar.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                showArchived = !showArchived;
                renderBody();
            });
            LayoutParams alp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            alp.topMargin = UiKit.dp(ctx, 6);
            alp.bottomMargin = UiKit.dp(ctx, 10);
            listCol.addView(archBar, alp);

            if (showArchived) {
                for (int i = 0; i < doneList.size(); i++) {
                    listCol.addView(buildTaskCard(ctx, doneList.get(i), i, nowMs));
                }
            }
        }
    }

    private LinearLayout buildTaskCard(Context ctx, final TaskItem t, int idx, long nowMs) {
        final boolean done = TaskLogic.isTaskDone(t);
        final boolean isSel = selectedIds.contains(t.id);
        final int tone = TaskLogic.dueTone(t, nowMs);
        MeshSkin skin = TaskLogic.skinForTask(t, idx + 1, nowMs);

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(VERTICAL);
        card.setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 14), UiKit.dp(ctx, 14), UiKit.dp(ctx, 12));
        card.setBackground(UiKit.roundRect(palette.surface, UiKit.dpf(ctx, 20f),
                Math.max(1, UiKit.dp(ctx, isSel ? 1.5f : 0.8f)), isSel ? palette.inkBg : palette.border));
        card.setElevation(UiKit.dpf(ctx, 2f));
        if (done) card.setAlpha(0.72f);

        LinearLayout mainRow = new LinearLayout(ctx);
        mainRow.setOrientation(HORIZONTAL);
        mainRow.setGravity(Gravity.TOP);

        // Left Circular Iridescent Mesh Emblem / Checkbox
        FrameLayout emblem = new FrameLayout(ctx);
        if (selectMode) {
            emblem.setBackground(UiKit.pill(isSel ? palette.inkBg : palette.tonal,
                    Math.max(1, UiKit.dp(ctx, 1f)), isSel ? palette.inkBg : palette.borderStrong));
            if (isSel) {
                ImageView ck = new ImageView(ctx);
                ck.setImageResource(R.drawable.ic_check);
                ck.setColorFilter(palette.inkFg);
                emblem.addView(ck, new FrameLayout.LayoutParams(UiKit.dp(ctx, 17), UiKit.dp(ctx, 17), Gravity.CENTER));
            }
        } else if (done) {
            emblem.setBackground(UiKit.gradCircle(0xFFE5F7EC, 0xFF9FE4B8, Math.max(1, UiKit.dp(ctx, 0.8f)), palette.border));
            ImageView ck = new ImageView(ctx);
            ck.setImageResource(R.drawable.ic_check);
            ck.setColorFilter(0xFF15803D);
            emblem.addView(ck, new FrameLayout.LayoutParams(UiKit.dp(ctx, 17), UiKit.dp(ctx, 17), Gravity.CENTER));
        } else {
            emblem.setBackground(UiKit.gradCircle(skin.gradStart, skin.gradEnd, Math.max(1, UiKit.dp(ctx, 0.8f)), palette.border));
            String glyph = TaskLogic.kindLabel(t).substring(0, 1);
            TextView gv = UiKit.label(ctx, glyph, 15f, skin.inkPrimary, true);
            emblem.addView(gv, new FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        }
        UiKit.attachPress(emblem, SpringEngine.PRESS_ICON);
        emblem.setOnClickListener(v -> {
            if (selectMode) {
                SpringEngine.hapticTick(v);
                if (selectedIds.contains(t.id)) selectedIds.remove(t.id);
                else selectedIds.add(t.id);
                renderBody();
            } else {
                SpringEngine.hapticConfirm(v);
                if (callbacks != null) callbacks.onToggleDone(t.id);
            }
        });
        mainRow.addView(emblem, new LayoutParams(UiKit.dp(ctx, 44), UiKit.dp(ctx, 44)));

        // Right Content Column
        LinearLayout content = new LinearLayout(ctx);
        content.setOrientation(VERTICAL);
        LayoutParams clp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = UiKit.dp(ctx, 12);

        // Tag Row
        LinearLayout tagRow = new LinearLayout(ctx);
        tagRow.setOrientation(HORIZONTAL);
        tagRow.setGravity(Gravity.CENTER_VERTICAL);
        tagRow.addView(makeTag(ctx, TaskLogic.kindLabel(t),
                "exam".equals(TaskLogic.taskKindKey(t)) ? palette.tagExamBg : palette.tagHwBg,
                "exam".equals(TaskLogic.taskKindKey(t)) ? palette.tagExamFg : palette.tagHwFg));
        if (done) {
            tagRow.addView(makeTag(ctx, "已完成", palette.tealSoft, palette.teal));
        } else if (t.sourceStatus != null && !t.sourceStatus.isEmpty()) {
            tagRow.addView(makeTag(ctx, t.sourceStatus, palette.tonal, palette.textSecondary));
        }
        if (t.pinned && !done) {
            ImageView pinIv = UiKit.iconView(ctx, R.drawable.ic_pin, 12, palette.accent);
            LayoutParams pip = new LayoutParams(UiKit.dp(ctx, 12), UiKit.dp(ctx, 12));
            pip.leftMargin = UiKit.dp(ctx, 4);
            tagRow.addView(pinIv, pip);
        }
        tagRow.addView(new View(ctx), new LayoutParams(0, 1, 1f));
        String cd = TaskLogic.countdownText(t, nowMs);
        if (!done && !cd.isEmpty()) {
            int bg = tone == 2 ? palette.dangerSoft : (tone == 1 ? palette.orangeSoft : palette.tonal);
            int fg = tone == 2 ? palette.danger : (tone == 1 ? palette.orange : palette.textSecondary);
            tagRow.addView(makeTag(ctx, cd, bg, fg));
        }
        content.addView(tagRow, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Title
        TextView titleTv = UiKit.label(ctx, t.title, 15.5f, done ? palette.textMuted : palette.textPrimary, true);
        if (done) titleTv.setPaintFlags(titleTv.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
        titleTv.setMaxLines(3);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        LayoutParams tlp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        tlp.topMargin = UiKit.dp(ctx, 6);
        content.addView(titleTv, tlp);

        // Course + Due
        long due = DateUtils.parseDueMs(t.dueAt);
        String metaStr = TaskLogic.courseDisplay(t) + (due > 0 ? (" · 截止 " + DateUtils.formatDateTime(due)) : "");
        TextView metaTv = UiKit.label(ctx, metaStr, 12f, (tone == 2 && !done) ? palette.danger : palette.textMuted, false);
        metaTv.setMaxLines(2);
        metaTv.setEllipsize(TextUtils.TruncateAt.END);
        LayoutParams mlp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        mlp.topMargin = UiKit.dp(ctx, 4);
        content.addView(metaTv, mlp);

        mainRow.addView(content, clp);
        card.addView(mainRow, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Linear Progress Bar when partial
        if (!done && t.progress > 0 && t.progress < 100) {
            FrameLayout track = new FrameLayout(ctx);
            track.setBackground(UiKit.pill(palette.tonal, 0, 0));
            View fill = new View(ctx);
            fill.setBackground(UiKit.pill(palette.inkBg, 0, 0));
            track.addView(fill, new FrameLayout.LayoutParams(
                    Math.max(UiKit.dp(ctx, 12), Math.round(UiKit.dp(ctx, 220) * (t.progress / 100f))),
                    LayoutParams.MATCH_PARENT));
            LayoutParams prLp = new LayoutParams(LayoutParams.MATCH_PARENT, UiKit.dp(ctx, 4));
            prLp.topMargin = UiKit.dp(ctx, 10);
            prLp.leftMargin = UiKit.dp(ctx, 56);
            card.addView(track, prLp);
        }

        // Quick Footer Actions
        if (!selectMode) {
            LinearLayout foot = new LinearLayout(ctx);
            foot.setOrientation(HORIZONTAL);
            foot.setGravity(Gravity.CENTER_VERTICAL);
            foot.setPadding(UiKit.dp(ctx, 56), UiKit.dp(ctx, 8), 0, 0);
            foot.addView(UiKit.label(ctx, "查看详情 ›", 12f, palette.accent, true));
            foot.addView(new View(ctx), new LayoutParams(0, 1, 1f));
            TextView ed = UiKit.label(ctx, "编辑", 12f, palette.textSecondary, false);
            ed.setPadding(UiKit.dp(ctx, 8), UiKit.dp(ctx, 3), UiKit.dp(ctx, 8), UiKit.dp(ctx, 3));
            ed.setOnClickListener(v -> { if (callbacks != null) callbacks.onEditTask(t); });
            foot.addView(ed);
            if (TaskLogic.canExportCalendar(t)) {
                TextView cal = UiKit.label(ctx, "日历", 12f, palette.textSecondary, false);
                cal.setPadding(UiKit.dp(ctx, 8), UiKit.dp(ctx, 3), UiKit.dp(ctx, 4), UiKit.dp(ctx, 3));
                cal.setOnClickListener(v -> { if (callbacks != null) callbacks.onExportCalendar(t); });
                foot.addView(cal);
            }
            card.addView(foot, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        }

        UiKit.attachPress(card, SpringEngine.PRESS_ROW);
        card.setOnClickListener(v -> {
            SpringEngine.hapticTick(v);
            if (selectMode) {
                if (selectedIds.contains(t.id)) selectedIds.remove(t.id);
                else selectedIds.add(t.id);
                renderBody();
            } else if (callbacks != null) {
                callbacks.onTapTask(t);
            }
        });

        LayoutParams cardLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        cardLp.bottomMargin = UiKit.dp(ctx, 11);
        card.setLayoutParams(cardLp);
        return card;
    }

    private TextView makeTag(Context ctx, String text, int bg, int fg) {
        TextView tv = UiKit.label(ctx, text, 10.5f, fg, true);
        tv.setPadding(UiKit.dp(ctx, 8), UiKit.dp(ctx, 3), UiKit.dp(ctx, 8), UiKit.dp(ctx, 3));
        tv.setBackground(UiKit.pill(bg, 0, 0));
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.rightMargin = UiKit.dp(ctx, 5);
        tv.setLayoutParams(lp);
        return tv;
    }

    private void showSemesterMenu(View anchor) {
        if (state == null) return;
        Set<String> sems = new HashSet<>();
        for (TaskItem t : state.tasks) {
            if (t.semester != null && !t.semester.isEmpty()) sems.add(t.semester);
        }
        List<String> list = new ArrayList<>(sems);
        Collections.sort(list, Collections.reverseOrder());
        PopupMenu pm = new PopupMenu(getContext(), anchor);
        pm.getMenu().add(0, 0, 0, "全部学期");
        for (int i = 0; i < list.size(); i++) pm.getMenu().add(0, i + 1, i + 1, list.get(i));
        pm.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            semesterFilter = id == 0 ? "all" : list.get(id - 1);
            renderBody();
            return true;
        });
        pm.show();
    }

    private void showSortMenu(View anchor) {
        PopupMenu pm = new PopupMenu(getContext(), anchor);
        pm.getMenu().add(0, 0, 0, "截止时间");
        pm.getMenu().add(0, 1, 1, "添加时间");
        pm.getMenu().add(0, 2, 2, "完成进度");
        pm.setOnMenuItemClickListener(item -> {
            sortMode = item.getItemId() == 1 ? "created" : (item.getItemId() == 2 ? "progress" : "due");
            renderBody();
            return true;
        });
        pm.show();
    }

    private void selectAllVisible() {
        if (state == null) return;
        List<TaskItem> vis = TaskLogic.filterAndSort(state.tasks, state.settings, searchText,
                quickFilter, kindFilter, semesterFilter, sortMode, System.currentTimeMillis());
        if (selectedIds.size() >= vis.size()) selectedIds.clear();
        else for (TaskItem t : vis) selectedIds.add(t.id);
        renderBody();
    }
}
