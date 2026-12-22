package com.chadianwangle.v5;

import android.Manifest;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.CalendarContract;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.chadianwangle.v5.core.AppStore;
import com.chadianwangle.v5.core.DateUtils;
import com.chadianwangle.v5.core.SpringEngine;
import com.chadianwangle.v5.core.TaskLogic;
import com.chadianwangle.v5.core.ThemeTokens;
import com.chadianwangle.v5.model.AppModels.AppState;
import com.chadianwangle.v5.model.AppModels.MeshSkin;
import com.chadianwangle.v5.model.AppModels.NoticeItem;
import com.chadianwangle.v5.model.AppModels.TaskItem;
import com.chadianwangle.v5.model.AppModels.TaskStats;
import com.chadianwangle.v5.service.AutoSyncJobService;
import com.chadianwangle.v5.service.ChaoxingSyncService;
import com.chadianwangle.v5.service.ReminderReceiver;
import com.chadianwangle.v5.service.ReminderScheduler;
import com.chadianwangle.v5.ui.BottomSheetHost;
import com.chadianwangle.v5.ui.CardDeckView;
import com.chadianwangle.v5.ui.CardDetailMorphView;
import com.chadianwangle.v5.ui.ChaoxingWebOverlay;
import com.chadianwangle.v5.ui.FocusTimerDialog;
import com.chadianwangle.v5.ui.SettingsSheetBuilder;
import com.chadianwangle.v5.ui.StatsSheetBuilder;
import com.chadianwangle.v5.ui.TaskCatalogView;
import com.chadianwangle.v5.ui.TaskEditorSheet;
import com.chadianwangle.v5.ui.UiKit;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Flagship Pure Native Android MainActivity (v5.0.0).
 * - Zero WebView for App UI (100% hardware-accelerated native Views + 120fps Choreographer Spring Physics)
 * - Full edge-to-edge cutout + IME adaptation
 * - Minimalist top bar (left gear <-> back arrow morph, center title + live status, right spinning sync orb)
 * - Persistent CardDeckView + TaskCatalogView + 90-degree CardDetailMorphView
 * - Dark floating pill dock with gliding spring capsule & unread notice dot
 * - Floating dark undo snackbar, BottomSheetHost, ChaoxingWebOverlay
 */
public final class MainActivity extends Activity {

    private static final int REQ_EXPORT_BACKUP = 5101;
    private static final int REQ_IMPORT_BACKUP = 5102;
    private static final int REQ_POST_NOTIF = 5103;
    private static final String CHAOXING_LOGIN_URL =
            "https://passport2.chaoxing.com/mlogin?fid=-1&newversion=true&refer=https%3A%2F%2Fi.chaoxing.com%2F";

    private AppStore store;
    private ChaoxingSyncService cxService;
    private final ExecutorService bgExec = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private int activeTab = 0; // 0 = Card Deck, 1 = All Catalog
    private boolean detailExpanded = false;
    private boolean syncing = false;
    private String syncProgressText = "";
    private int verifyRetryStep = 0;

    // Root & Shell views
    private FrameLayout rootFrame;
    private LinearLayout mainShell;
    private LinearLayout topBar;
    private FrameLayout leftBtn;
    private ImageView leftIcon;
    private TextView topTitle;
    private TextView topSub;
    private FrameLayout rightBtn;
    private ImageView rightIcon;
    private View rightStatusDot;
    private ObjectAnimator syncSpinAnim;

    private FrameLayout contentStage;
    private CardDeckView deckView;
    private TaskCatalogView catalogView;
    private CardDetailMorphView detailMorphView;

    // Floating Dark Pill Dock
    private FrameLayout dockWrap;
    private View dockCapsule;
    private final ImageView[] dockIcons = new ImageView[4];
    private View dockUnreadDot;
    private int dockSlotW = 0;
    private final SpringEngine.Spring1D dockCapsuleSpring = new SpringEngine.Spring1D(
            val -> {
                if (dockCapsule != null) dockCapsule.setTranslationX(val);
            },
            null
    );

    // Floating Dark Undo Snackbar
    private LinearLayout snackbar;
    private TextView snackbarText;
    private LinearLayout snackbarUndoBtn;
    private ImageView snackbarUndoIcon;
    private final Runnable hideSnackbarTask = this::hideSnackbar;

    // Overlays
    private BottomSheetHost sheetHost;
    private ChaoxingWebOverlay webOverlay;

    private final Runnable verifyRetryRunner = () -> {
        if (!syncing && cxService.isConnected()) {
            triggerSync(false, true);
        }
    };

    private final AppStore.Listener storeListener = state -> runOnUiThread(() -> {
        renderAll();
        ReminderScheduler.reschedule(this, state);
    });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        configureEdgeToEdge();

        store = new AppStore(this);
        cxService = new ChaoxingSyncService();
        store.addListener(storeListener);
        store.setToastListener((msg, allowUndo) -> runOnUiThread(() -> showSnackbar(msg, allowUndo)));

        buildLayout();
        setupInsets();
        renderAll();

        if (!store.isPrivacyAccepted()) {
            rootFrame.post(this::openPrivacyConsent);
        } else {
            onPrivacyReady();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mainHandler.removeCallbacksAndMessages(null);
        if (syncSpinAnim != null) syncSpinAnim.cancel();
        if (store != null) store.removeListener(storeListener);
        if (webOverlay != null) webOverlay.destroy();
        bgExec.shutdownNow();
    }

    // ==================== Edge-to-Edge & System Bars ====================
    private void configureEdgeToEdge() {
        Window w = getWindow();
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            w.setAttributes(lp);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            w.setDecorFitsSystemWindows(false);
        } else {
            w.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            );
        }
    }

    private void updateSystemBarIcons(boolean dark) {
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController ctrl = w.getInsetsController();
            if (ctrl != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                ctrl.setSystemBarsAppearance(dark ? 0 : mask, mask);
            }
        } else {
            int vis = w.getDecorView().getSystemUiVisibility();
            int lightFlags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            w.getDecorView().setSystemUiVisibility(dark ? (vis & ~lightFlags) : (vis | lightFlags));
        }
    }

    private void setupInsets() {
        rootFrame.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = 0, bottom = 0, imeBottom = 0;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Insets sys = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                Insets ime = insets.getInsets(WindowInsets.Type.ime());
                top = sys.top;
                bottom = sys.bottom;
                imeBottom = ime.bottom;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            mainShell.setPadding(0, top, 0, bottom);
            FrameLayout.LayoutParams dLp = (FrameLayout.LayoutParams) dockWrap.getLayoutParams();
            dLp.bottomMargin = bottom + UiKit.dp(this, 14);
            dockWrap.setLayoutParams(dLp);

            FrameLayout.LayoutParams sLp = (FrameLayout.LayoutParams) snackbar.getLayoutParams();
            sLp.bottomMargin = bottom + UiKit.dp(this, 86);
            snackbar.setLayoutParams(sLp);

            sheetHost.setInsets(top, bottom, imeBottom);
            webOverlay.setInsets(top, bottom, imeBottom);
            return insets;
        });
    }

    // ==================== Build UI Hierarchy ====================
    private void buildLayout() {
        rootFrame = new FrameLayout(this);
        rootFrame.setClipChildren(false);
        rootFrame.setClipToPadding(false);

        mainShell = new LinearLayout(this);
        mainShell.setOrientation(LinearLayout.VERTICAL);
        mainShell.setClipChildren(false);
        mainShell.setClipToPadding(false);

        // 1. Minimalist Top App Bar
        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 8), UiKit.dp(this, 16), UiKit.dp(this, 6));

        leftBtn = new FrameLayout(this);
        leftIcon = UiKit.iconView(this, R.drawable.ic_gear, 20, ThemeTokens.LIGHT.textPrimary);
        leftBtn.addView(leftIcon, new FrameLayout.LayoutParams(UiKit.dp(this, 20), UiKit.dp(this, 20), Gravity.CENTER));
        UiKit.attachPress(leftBtn, SpringEngine.PRESS_ICON, leftIcon, 45f);
        leftBtn.setOnClickListener(v -> {
            SpringEngine.hapticTick(v);
            if (detailMorphView.isOpen()) {
                detailMorphView.handleBack();
            } else {
                openSettingsSheet();
            }
        });
        topBar.addView(leftBtn, new LinearLayout.LayoutParams(UiKit.dp(this, 40), UiKit.dp(this, 40)));

        LinearLayout centerCol = new LinearLayout(this);
        centerCol.setOrientation(LinearLayout.VERTICAL);
        centerCol.setGravity(Gravity.CENTER_HORIZONTAL);
        topTitle = UiKit.label(this, "差点忘了", 17.5f, ThemeTokens.LIGHT.textPrimary, true);
        topTitle.setLetterSpacing(-0.01f);
        centerCol.addView(topTitle);

        topSub = UiKit.label(this, "", 11.5f, ThemeTokens.LIGHT.textMuted, true);
        topSub.setSingleLine(true);
        topSub.setEllipsize(TextUtils.TruncateAt.END);
        topSub.setVisibility(View.GONE);
        topSub.setOnClickListener(v -> {
            if (cxService.hasSecurityBlock()) {
                SpringEngine.hapticTick(v);
                openSecurityVerifyWeb();
            } else if (!cxService.isConnected()) {
                SpringEngine.hapticTick(v);
                openSettingsSheet();
            }
        });
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = UiKit.dp(this, 1);
        centerCol.addView(topSub, stLp);
        topBar.addView(centerCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        rightBtn = new FrameLayout(this);
        rightIcon = UiKit.iconView(this, R.drawable.ic_sync, 19, ThemeTokens.LIGHT.textPrimary);
        rightBtn.addView(rightIcon, new FrameLayout.LayoutParams(UiKit.dp(this, 19), UiKit.dp(this, 19), Gravity.CENTER));
        rightStatusDot = new View(this);
        FrameLayout.LayoutParams dotLp = new FrameLayout.LayoutParams(UiKit.dp(this, 7), UiKit.dp(this, 7), Gravity.TOP | Gravity.END);
        dotLp.topMargin = UiKit.dp(this, 7);
        dotLp.rightMargin = UiKit.dp(this, 7);
        rightBtn.addView(rightStatusDot, dotLp);
        UiKit.attachPress(rightBtn, SpringEngine.PRESS_ICON);
        rightBtn.setOnClickListener(v -> {
            SpringEngine.hapticTick(v);
            if (!cxService.isConnected()) {
                openSettingsSheet();
            } else if (cxService.hasSecurityBlock()) {
                openSecurityVerifyWeb();
            } else {
                triggerSync(false, false);
            }
        });
        topBar.addView(rightBtn, new LinearLayout.LayoutParams(UiKit.dp(this, 40), UiKit.dp(this, 40)));

        mainShell.addView(topBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // 2. Main Content Stage (CardDeck + TaskCatalog + CardDetailMorph)
        contentStage = new FrameLayout(this);
        contentStage.setClipChildren(false);
        contentStage.setClipToPadding(false);

        deckView = new CardDeckView(this, new CardDeckView.Callbacks() {
            @Override public void onTapHero() {
                switchTab(1);
            }
            @Override public void onTapTaskCard(TaskItem task, MeshSkin skin, Rect cardBoundsInParent) {
                openCardDetail(task, skin, cardBoundsInParent);
            }
            @Override public void onCompleteTask(String taskId) {
                store.toggleTaskDone(taskId);
            }
            @Override public void onQuickAdd() {
                openQuickAddSheet();
            }
        });
        contentStage.addView(deckView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        catalogView = new TaskCatalogView(this, new TaskCatalogView.Callbacks() {
            @Override public void onTapTask(TaskItem task) {
                openCardDetailFromCatalog(task);
            }
            @Override public void onToggleDone(String taskId) {
                store.toggleTaskDone(taskId);
            }
            @Override public void onEditTask(TaskItem task) {
                openTaskEditor(task, null);
            }
            @Override public void onExportCalendar(TaskItem task) {
                exportTaskToCalendar(task);
            }
            @Override public void onBatchExportCalendar(Set<String> ids) {
                for (String id : ids) {
                    TaskItem t = store.findTaskById(id);
                    if (t != null && TaskLogic.canExportCalendar(t)) {
                        exportTaskToCalendar(t);
                        break; // System Calendar Intent opens one event at a time cleanly
                    }
                }
            }
            @Override public void onBatchDelete(Set<String> ids) {
                store.deleteTasksBatch(ids);
            }
            @Override public void onClearCompleted() {
                store.clearCompleted();
            }
            @Override public void onQuickAdd() {
                openQuickAddSheet();
            }
            @Override public void onOpenNotices() {
                openNoticesSheet();
            }
            @Override public void onOpenSecurityVerify() {
                openSecurityVerifyWeb();
            }
        });
        catalogView.setVisibility(View.GONE);
        contentStage.addView(catalogView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        detailMorphView = new CardDetailMorphView(this, new CardDetailMorphView.Callbacks() {
            @Override public void onStateChanged(boolean expanded, String hiddenCardId) {
                detailExpanded = expanded;
                deckView.setHiddenCardId(hiddenCardId);
                deckView.setChromeHidden(expanded);
                animateDetailChrome(expanded);
            }
            @Override public void onSelectSkin(String taskId, int skinId) {
                store.setTaskSkin(taskId, skinId);
            }
            @Override public void onCompleteTask(String taskId) {
                detailMorphView.close();
                store.toggleTaskDone(taskId);
            }
            @Override public void onStartFocus(TaskItem task) {
                openFocusTimer(task);
            }
            @Override public void onUpdateProgress(String taskId, int progress) {
                store.updateTaskProgress(taskId, progress);
            }
            @Override public void onOpenChaoxing(TaskItem task) {
                openChaoxingTaskPage(task);
            }
            @Override public void onExportCalendar(TaskItem task) {
                exportTaskToCalendar(task);
            }
            @Override public void onDeferTask(String taskId) {
                store.deferTaskOneDay(taskId);
            }
            @Override public void onTogglePin(String taskId) {
                store.toggleTaskPin(taskId);
            }
            @Override public void onEditTask(TaskItem task) {
                openTaskEditor(task, null);
            }
            @Override public void onDeleteTask(String taskId) {
                detailMorphView.close();
                store.deleteTask(taskId);
            }
            @Override public void onJumpSibling(TaskItem sibling) {
                if (sibling == null) return;
                deckView.jumpToTaskId(sibling.id);
                MeshSkin skin = TaskLogic.skinForTask(sibling, 1, System.currentTimeMillis());
                detailMorphView.refreshTask(sibling, getDeckTasks(), store.palette());
                // Re-open seamlessly on the sibling task
                Rect r = deckView.getActiveCardBounds();
                detailMorphView.open(sibling, skin, r, getDeckTasks(), store.palette());
            }
        });
        contentStage.addView(detailMorphView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        mainShell.addView(contentStage, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        rootFrame.addView(mainShell, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // 3. Sleek Dark Floating Pill Dock
        buildFloatingDock();

        // 4. Floating Dark Undo Snackbar
        buildSnackbar();

        // 5. Native BottomSheetHost & ChaoxingWebOverlay (topmost)
        sheetHost = new BottomSheetHost(this);
        rootFrame.addView(sheetHost, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        webOverlay = new ChaoxingWebOverlay(this);
        rootFrame.addView(webOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        setContentView(rootFrame);
    }

    private void buildFloatingDock() {
        int dockW = UiKit.dp(this, 240);
        int dockH = UiKit.dp(this, 58);
        int pad = UiKit.dp(this, 5);
        dockSlotW = (dockW - pad * 2) / 4;

        dockWrap = new FrameLayout(this);
        dockWrap.setPadding(pad, pad, pad, pad);
        dockWrap.setElevation(UiKit.dpf(this, 12f));

        // Gliding spring active capsule (between slot 0 & slot 1)
        dockCapsule = new View(this);
        dockWrap.addView(dockCapsule, new FrameLayout.LayoutParams(dockSlotW, dockH - pad * 2, Gravity.START | Gravity.CENTER_VERTICAL));

        LinearLayout slots = new LinearLayout(this);
        slots.setOrientation(LinearLayout.HORIZONTAL);
        int[] icons = {R.drawable.ic_wallet, R.drawable.ic_tasks, R.drawable.ic_flame, R.drawable.ic_timer};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            FrameLayout slot = new FrameLayout(this);
            ImageView iv = UiKit.iconView(this, icons[i], 21, 0xFFFFFFFF);
            slot.addView(iv, new FrameLayout.LayoutParams(UiKit.dp(this, 21), UiKit.dp(this, 21), Gravity.CENTER));
            dockIcons[i] = iv;

            if (i == 1) {
                dockUnreadDot = new View(this);
                dockUnreadDot.setVisibility(View.GONE);
                FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(
                        UiKit.dp(this, 6.5f), UiKit.dp(this, 6.5f), Gravity.TOP | Gravity.END);
                dlp.topMargin = UiKit.dp(this, 10);
                dlp.rightMargin = UiKit.dp(this, 14);
                slot.addView(dockUnreadDot, dlp);
            }

            UiKit.attachPress(slot, SpringEngine.PRESS_ICON);
            slot.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                bounceDockIcon(iv);
                if (idx == 0) switchTab(0);
                else if (idx == 1) switchTab(1);
                else if (idx == 2) openStatsSheet();
                else openFocusTimer(null);
            });
            slots.addView(slot, new LinearLayout.LayoutParams(dockSlotW, LinearLayout.LayoutParams.MATCH_PARENT));
        }
        dockWrap.addView(slots, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dockW, dockH, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = UiKit.dp(this, 14);
        rootFrame.addView(dockWrap, lp);
    }

    private void bounceDockIcon(View iv) {
        iv.animate().cancel();
        iv.setScaleX(0.84f);
        iv.setScaleY(0.84f);
        iv.animate().scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(SpringEngine.EASE_OUT).start();
    }

    private void buildSnackbar() {
        snackbar = new LinearLayout(this);
        snackbar.setOrientation(LinearLayout.HORIZONTAL);
        snackbar.setGravity(Gravity.CENTER_VERTICAL);
        snackbar.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 11), UiKit.dp(this, 12), UiKit.dp(this, 11));
        snackbar.setElevation(UiKit.dpf(this, 10f));
        snackbar.setVisibility(View.GONE);

        snackbarText = UiKit.label(this, "", 13f, 0xFFFFFFFF, true);
        snackbarText.setMaxLines(2);
        snackbarText.setEllipsize(TextUtils.TruncateAt.END);
        snackbar.addView(snackbarText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        snackbarUndoBtn = new LinearLayout(this);
        snackbarUndoBtn.setOrientation(LinearLayout.HORIZONTAL);
        snackbarUndoBtn.setGravity(Gravity.CENTER_VERTICAL);
        snackbarUndoBtn.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 6), UiKit.dp(this, 10), UiKit.dp(this, 6));
        snackbarUndoIcon = UiKit.iconView(this, R.drawable.ic_undo, 13, 0xFFFFFFFF);
        snackbarUndoBtn.addView(snackbarUndoIcon);
        TextView undoTv = UiKit.label(this, "撤销", 12.5f, 0xFFFFFFFF, true);
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ulp.leftMargin = UiKit.dp(this, 5);
        snackbarUndoBtn.addView(undoTv, ulp);
        UiKit.attachPress(snackbarUndoBtn, SpringEngine.PRESS_BUTTON, snackbarUndoIcon, -45f);
        snackbarUndoBtn.setOnClickListener(v -> {
            SpringEngine.hapticTick(v);
            hideSnackbar();
            if (store.performUndo()) {
                showSnackbar("已撤销上一步操作", false);
            }
        });
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sblp.leftMargin = UiKit.dp(this, 10);
        snackbar.addView(snackbarUndoBtn, sblp);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        lp.leftMargin = UiKit.dp(this, 20);
        lp.rightMargin = UiKit.dp(this, 20);
        lp.bottomMargin = UiKit.dp(this, 86);
        rootFrame.addView(snackbar, lp);
    }

    // ==================== Render & State Sync ====================
    private List<TaskItem> getDeckTasks() {
        return TaskLogic.getDeckTasks(store.getState().tasks, store.getState().settings, System.currentTimeMillis());
    }

    private void renderAll() {
        ThemeTokens.Palette p = store.palette();
        AppState st = store.getState();
        long now = System.currentTimeMillis();

        updateSystemBarIcons(p.dark);
        rootFrame.setBackgroundColor(p.bg);

        // Top Bar styling
        leftBtn.setBackground(UiKit.pill(p.tonal, 0, 0));
        leftIcon.setColorFilter(p.textPrimary);
        rightBtn.setBackground(UiKit.pill(p.tonal, 0, 0));
        rightIcon.setColorFilter(p.textPrimary);
        topTitle.setTextColor(p.textPrimary);
        updateTopBarText(p);

        // Dock styling
        dockWrap.setBackground(UiKit.pill(p.dockBg, Math.max(1, UiKit.dp(this, 0.8f)), p.dark ? p.border : 0x1AFFFFFF));
        dockCapsule.setBackground(UiKit.pill(p.dockActive, 0, 0));
        for (int i = 0; i < 4; i++) {
            boolean active = (i == activeTab);
            dockIcons[i].setColorFilter(active ? p.dockFg : p.dockMuted);
        }
        int unread = store.unreadNoticeCount();
        dockUnreadDot.setBackground(UiKit.pill(p.danger, 0, 0));
        dockUnreadDot.setVisibility(unread > 0 ? View.VISIBLE : View.GONE);

        // Snackbar styling
        snackbar.setBackground(UiKit.roundRect(p.dockBg, UiKit.dpf(this, 18f),
                Math.max(1, UiKit.dp(this, 0.8f)), p.border));
        snackbarUndoBtn.setBackground(UiKit.pill(p.dockActive, 0, 0));

        // Data for Deck & Catalog
        List<TaskItem> visible = new ArrayList<>();
        for (TaskItem t : st.tasks) {
            if (TaskLogic.passesSettingsVisibility(t, st.settings)) visible.add(t);
        }
        TaskStats stats = TaskLogic.computeStats(visible, now);
        List<TaskItem> deckTasks = TaskLogic.getDeckTasks(st.tasks, st.settings, now);
        String cxStatus = cxService.hasSecurityBlock() ? "需安全验证"
                : (cxService.isConnected() ? "学习通已连接" : "纯本机模式");

        deckView.setData(stats, deckTasks, cxStatus, now, p);
        catalogView.update(st, cxService.hasSecurityBlock(), unread, p);

        if (detailMorphView.isOpen()) {
            // Keep open detail card synchronized if task changed (progress/pin/edit/skin)
            for (TaskItem t : st.tasks) {
                detailMorphView.refreshTask(t, deckTasks, p);
            }
        }
    }

    private void updateTopBarText(ThemeTokens.Palette p) {
        if (detailExpanded) {
            topTitle.setText("卡片详情");
            topSub.setVisibility(View.GONE);
            leftIcon.setImageResource(R.drawable.ic_chevron_right);
            leftIcon.setRotation(180f);
        } else {
            topTitle.setText(activeTab == 0 ? "差点忘了" : "全部卡片");
            leftIcon.setImageResource(R.drawable.ic_gear);
            leftIcon.setRotation(0f);

            if (syncing && !syncProgressText.isEmpty()) {
                topSub.setText(syncProgressText);
                topSub.setTextColor(p.accent);
                topSub.setVisibility(View.VISIBLE);
            } else if (cxService.hasSecurityBlock()) {
                topSub.setText("学习通需安全验证 · 点此处理");
                topSub.setTextColor(p.danger);
                topSub.setVisibility(View.VISIBLE);
            } else {
                topSub.setVisibility(View.GONE);
            }
        }

        if (cxService.hasSecurityBlock()) {
            rightStatusDot.setBackground(UiKit.pill(p.danger, 0, 0));
            rightStatusDot.setVisibility(View.VISIBLE);
        } else if (cxService.isConnected()) {
            rightStatusDot.setBackground(UiKit.pill(p.teal, 0, 0));
            rightStatusDot.setVisibility(View.VISIBLE);
        } else {
            rightStatusDot.setVisibility(View.GONE);
        }
    }

    private void switchTab(int nextTab) {
        if (detailMorphView.isOpen()) {
            detailMorphView.close();
        }
        if (activeTab == nextTab) return;
        activeTab = nextTab;

        dockCapsuleSpring.animateTo(activeTab * dockSlotW, 0f, 0.28f, 0.86f);

        if (activeTab == 0) {
            deckView.setVisibility(View.VISIBLE);
            deckView.setAlpha(0f);
            deckView.animate().alpha(1f).setDuration(200).setInterpolator(SpringEngine.EASE_OUT).start();
            catalogView.animate().alpha(0f).setDuration(150).setInterpolator(SpringEngine.EASE_OUT)
                    .withEndAction(() -> {
                        if (activeTab == 0) catalogView.setVisibility(View.GONE);
                    }).start();
        } else {
            catalogView.setVisibility(View.VISIBLE);
            catalogView.setAlpha(0f);
            catalogView.setTranslationY(UiKit.dpf(this, 10f));
            catalogView.animate().alpha(1f).translationY(0f).setDuration(220)
                    .setInterpolator(SpringEngine.EASE_OUT).start();
            deckView.setVisibility(View.INVISIBLE);
        }
        renderAll();
    }

    private void animateDetailChrome(boolean expanded) {
        updateTopBarText(store.palette());
        dockWrap.animate()
                .alpha(expanded ? 0f : 1f)
                .translationY(expanded ? UiKit.dpf(this, 88f) : 0f)
                .setDuration(expanded ? 220 : 280)
                .setInterpolator(SpringEngine.EASE_OUT)
                .start();
        dockWrap.setEnabled(!expanded);
    }

    private void openCardDetail(TaskItem task, MeshSkin skin, Rect originBounds) {
        if (task == null) return;
        detailMorphView.open(task, skin, originBounds, getDeckTasks(), store.palette());
    }

    private void openCardDetailFromCatalog(TaskItem task) {
        if (task == null) return;
        MeshSkin skin = TaskLogic.skinForTask(task, 1, System.currentTimeMillis());
        int cw = deckView.getCardW() > 0 ? deckView.getCardW() : UiKit.dp(this, 214);
        int ch = deckView.getCardH() > 0 ? deckView.getCardH() : UiKit.dp(this, 326);
        int cx = contentStage.getWidth() / 2;
        int cy = contentStage.getHeight() / 2;
        Rect startRect = new Rect(cx - cw / 2, cy - ch / 2, cx + cw / 2, cy + ch / 2);
        detailMorphView.open(task, skin, startRect, getDeckTasks(), store.palette());
    }

    // ==================== Snackbar ====================
    private void showSnackbar(String msg, boolean allowUndo) {
        if (msg == null || msg.isEmpty()) return;
        mainHandler.removeCallbacks(hideSnackbarTask);
        snackbarText.setText(msg);
        snackbarUndoBtn.setVisibility(allowUndo ? View.VISIBLE : View.GONE);
        snackbar.setVisibility(View.VISIBLE);
        snackbar.setAlpha(0f);
        snackbar.setTranslationY(UiKit.dpf(this, 16f));
        snackbar.animate().alpha(1f).translationY(0f).setDuration(220)
                .setInterpolator(SpringEngine.EASE_OUT).start();
        mainHandler.postDelayed(hideSnackbarTask, allowUndo ? 4400L : 2800L);
    }

    private void hideSnackbar() {
        mainHandler.removeCallbacks(hideSnackbarTask);
        if (snackbar.getVisibility() != View.VISIBLE) return;
        snackbar.animate().alpha(0f).translationY(UiKit.dpf(this, 12f)).setDuration(170)
                .setInterpolator(SpringEngine.EASE_OUT)
                .withEndAction(() -> snackbar.setVisibility(View.GONE))
                .start();
    }

    // ==================== Sheets & Dialogs ====================
    private void openPrivacyConsent() {
        SettingsSheetBuilder.showPrivacyConsent(this, sheetHost, store.palette(), buildSettingsCallbacks());
    }

    private void onPrivacyReady() {
        AppState st = store.getState();
        ReminderScheduler.reschedule(this, st);
        AutoSyncJobService.configure(this, st.settings.autoSyncEnabled, st.settings.syncIntervalMinutes);
        requestNotificationPermissionIfNeeded();
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_POST_NOTIF);
            }
        }
    }

    private void openQuickAddSheet() {
        TaskEditorSheet.openQuickAdd(this, sheetHost, cxService.isConnected(), store.palette(),
                new TaskEditorSheet.QuickAddCallbacks() {
                    @Override public void onPickTemplate(String presetType) {
                        openTaskEditor(null, presetType);
                    }
                    @Override public void onSyncOrConnect() {
                        if (cxService.isConnected()) triggerSync(false, false);
                        else openSettingsSheet();
                    }
                });
    }

    private void openTaskEditor(TaskItem existing, String presetType) {
        TaskEditorSheet.openEditor(this, sheetHost, existing, presetType, store.palette(),
                new TaskEditorSheet.EditorCallbacks() {
                    @Override public void onSave(TaskItem item) {
                        store.upsertTask(item);
                        store.showToast(existing != null ? "已保存卡片修改" : "已创建新任务卡片", false);
                    }
                    @Override public void onDelete(String taskId) {
                        if (detailMorphView.isOpen()) detailMorphView.close();
                        store.deleteTask(taskId);
                    }
                });
    }

    private void openStatsSheet() {
        StatsSheetBuilder.show(this, sheetHost, store.getState(), store.palette(),
                new StatsSheetBuilder.Callbacks() {
                    @Override public void onStartFocus() {
                        openFocusTimer(null);
                    }
                    @Override public void onOpenCatalog() {
                        switchTab(1);
                    }
                });
    }

    private void openFocusTimer(TaskItem task) {
        FocusTimerDialog.show(this, sheetHost, task, store.palette(), new FocusTimerDialog.Callbacks() {
            @Override public void onBoostProgress(String taskId) {
                TaskItem t = store.findTaskById(taskId);
                if (t != null) {
                    int next = Math.min(100, t.progress + 25);
                    store.updateTaskProgress(taskId, next);
                    store.showToast("任务进度已推进至 " + next + "%", false);
                }
            }
            @Override public void onMarkDone(String taskId) {
                store.toggleTaskDone(taskId);
            }
            @Override public void onToast(String msg) {
                store.showToast(msg, false);
            }
        });
    }

    private void openNoticesSheet() {
        SettingsSheetBuilder.showNotices(this, sheetHost, store, buildSettingsCallbacks());
    }

    private void openSettingsSheet() {
        SettingsSheetBuilder.showSettings(this, sheetHost, store, cxService, bgExec, buildSettingsCallbacks());
    }

    private SettingsSheetBuilder.Callbacks buildSettingsCallbacks() {
        return new SettingsSheetBuilder.Callbacks() {
            @Override public void onSmartSync() { triggerSync(false, false); }
            @Override public void onDeepSync() { triggerSync(true, false); }
            @Override public void onDisconnectChaoxing() {
                cxService.disconnect();
                verifyRetryStep = 0;
                mainHandler.removeCallbacks(verifyRetryRunner);
                store.showToast("已断开学习通会话并清除 Cookie", false);
                renderAll();
            }
            @Override public void onOpenWebLogin() { openChaoxingLoginWeb(); }
            @Override public void onOpenSecurityVerify() { openSecurityVerifyWeb(); }
            @Override public void onChaoxingLoggedIn() {
                store.showToast("学习通登录成功，开始同步任务…", false);
                renderAll();
                triggerSync(false, false);
            }
            @Override public void onSettingsMutated(boolean alarms, boolean job) {
                AppState st = store.getState();
                if (alarms) ReminderScheduler.reschedule(MainActivity.this, st);
                if (job) AutoSyncJobService.configure(MainActivity.this, st.settings.autoSyncEnabled, st.settings.syncIntervalMinutes);
            }
            @Override public void onTestNotification() {
                requestNotificationPermissionIfNeeded();
                ReminderReceiver.postNotification(MainActivity.this,
                        "差点忘了 · 测试提醒", "本机系统提醒通道正常，待办与截止闹钟已就绪。", 3999);
                store.showToast("已发送测试系统通知", false);
            }
            @Override public void onExportAllExamsCalendar() {
                exportFirstPendingExamToCalendar();
            }
            @Override public void onResetCalendarMarkers() {
                store.getState().settings.calendarExportedKeys.clear();
                store.commit();
                store.showToast("已重置考试日历导出标记", false);
            }
            @Override public void onExportBackup() { launchExportBackup(); }
            @Override public void onImportBackup() { launchImportBackup(); }
            @Override public void onFactoryReset() {
                cxService.disconnect();
                store.factoryReset();
                store.showToast("已清空全部本机数据", false);
            }
            @Override public void onOpenNoticeUrl(NoticeItem notice) {
                if (notice != null && notice.url != null && notice.url.startsWith("https://")) {
                    webOverlay.open("task", notice.url, notice.title, store.palette(), null);
                }
            }
            @Override public void onAcceptPrivacy() {
                store.acceptPrivacyPolicy();
                onPrivacyReady();
            }
            @Override public void onDeclinePrivacy() {
                finish();
            }
            @Override public boolean isNotificationPermissionGranted() {
                if (Build.VERSION.SDK_INT >= 33) {
                    return checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
                }
                return true;
            }
        };
    }

    // ==================== Chaoxing Web Overlay & Sync Engine ====================
    private void openChaoxingLoginWeb() {
        webOverlay.open("login", CHAOXING_LOGIN_URL, "学习通官方登录", store.palette(), (mode, authed) -> {
            if (!authed) return;
            bgExec.execute(() -> {
                boolean ok = cxService.adoptWebViewSession();
                runOnUiThread(() -> {
                    if (ok) {
                        store.showToast("学习通登录成功，正在同步课程任务…", false);
                        renderAll();
                        triggerSync(false, false);
                    } else {
                        store.showToast("未检测到有效登录态，请重试登录", false);
                    }
                });
            });
        });
    }

    private void openSecurityVerifyWeb() {
        String url = cxService.getVerifyTargetUrl();
        webOverlay.open("verify", url, "学习通安全验证", store.palette(), (mode, authed) -> {
            if (!authed) {
                store.showToast("已取消验证，可随时点击顶部横幅继续", false);
                return;
            }
            cxService.clearSecurityBlock();
            verifyRetryStep = 1;
            renderAll();
            store.showToast("安全验证已通过，6 秒后自动续传同步…", false);
            mainHandler.removeCallbacks(verifyRetryRunner);
            mainHandler.postDelayed(verifyRetryRunner, 6000L);
        });
    }

    private void openChaoxingTaskPage(TaskItem task) {
        String url = (task.webUrl != null && task.webUrl.startsWith("https://")) ? task.webUrl
                : ((task.sourceUrl != null && task.sourceUrl.startsWith("https://")) ? task.sourceUrl : "");
        if (url.isEmpty()) {
            store.showToast("该卡片暂无可直达的学习通链接", false);
            return;
        }
        webOverlay.open("task", url, task.title, store.palette(), null);
    }

    private void setSyncSpinning(boolean active) {
        syncing = active;
        if (active) {
            if (syncSpinAnim == null) {
                syncSpinAnim = ObjectAnimator.ofFloat(rightIcon, View.ROTATION, 0f, 360f);
                syncSpinAnim.setDuration(900);
                syncSpinAnim.setRepeatCount(ValueAnimator.INFINITE);
                syncSpinAnim.setInterpolator(new LinearInterpolator());
            }
            if (!syncSpinAnim.isRunning() && !SpringEngine.isReducedMotion(this)) syncSpinAnim.start();
        } else {
            if (syncSpinAnim != null) syncSpinAnim.cancel();
            rightIcon.setRotation(0f);
            syncProgressText = "";
        }
        updateTopBarText(store.palette());
    }

    private void triggerSync(boolean forceDeep, boolean isPostVerifyRetry) {
        if (!store.isPrivacyAccepted()) {
            openPrivacyConsent();
            return;
        }
        if (syncing) {
            store.showToast("学习通正在同步中，请稍候…", false);
            return;
        }
        if (!cxService.isConnected()) {
            openSettingsSheet();
            return;
        }
        setSyncSpinning(true);
        syncProgressText = forceDeep ? "深度全量同步中…" : "正在同步学习通…";
        updateTopBarText(store.palette());

        bgExec.execute(() -> {
            try {
                AppState st = store.getState();
                ChaoxingSyncService.SyncResult res = cxService.syncTasks(st.chaoxingRest, forceDeep, msg ->
                        runOnUiThread(() -> {
                            syncProgressText = msg;
                            updateTopBarText(store.palette());
                        })
                );
                runOnUiThread(() -> {
                    setSyncSpinning(false);
                    if (res.authExpired) {
                        store.showToast("学习通登录态已失效，请重新登录", false);
                        renderAll();
                        return;
                    }
                    TaskLogic.MergeResult merged = TaskLogic.mergeChaoxingTasks(
                            st.tasks, res.tasks, st.settings.ignoredTaskIds, res.complete, res.scannedCourseKeys);
                    st.tasks = merged.tasks;
                    if (!res.notices.isEmpty()) st.notices = res.notices;
                    st.chaoxingRest = res.rest;
                    st.settings.lastSyncAt = DateUtils.nowIso();

                    if (res.blocked) {
                        st.settings.lastSyncSummary = "已同步 " + res.tasks.size() + " 项（触发安全验证，点此继续）";
                        store.commit();
                        // Staged retry backoff after verify: 6s -> 20s -> 45s
                        if (isPostVerifyRetry && verifyRetryStep == 1) {
                            verifyRetryStep = 2;
                            store.showToast("学习通仍在风控冷静，20 秒后自动重试或可重新验证", false);
                            mainHandler.postDelayed(verifyRetryRunner, 20000L);
                        } else if (isPostVerifyRetry && verifyRetryStep == 2) {
                            verifyRetryStep = 3;
                            store.showToast("45 秒后最后一次自动续传，或点击顶部去验证", false);
                            mainHandler.postDelayed(verifyRetryRunner, 45000L);
                        } else {
                            verifyRetryStep = 0;
                            store.showToast("学习通触发安全验证，点击顶部红字继续", false);
                        }
                    } else {
                        verifyRetryStep = 0;
                        mainHandler.removeCallbacks(verifyRetryRunner);
                        st.settings.lastSyncSummary = "已同步 " + res.tasks.size() + " 项（"
                                + res.readCourses + "/" + res.courseCount + " 门课"
                                + (res.skippedCourses > 0 ? ("，" + res.skippedCourses + " 门休眠跳过") : "") + "）";
                        store.commit();
                        store.showToast(merged.newlyAddedCount > 0
                                ? ("同步完成，新增 " + merged.newlyAddedCount + " 项学习任务")
                                : ("同步完成，共 " + res.tasks.size() + " 项学习通任务"), false);
                    }
                    renderAll();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    setSyncSpinning(false);
                    store.showToast("同步失败：" + e.getMessage(), false);
                    renderAll();
                });
            }
        });
    }

    // ==================== Calendar & SAF Backup ====================
    private void exportTaskToCalendar(TaskItem task) {
        if (task == null || !TaskLogic.canExportCalendar(task)) {
            store.showToast("该任务暂无明确日期，无法写入日历", false);
            return;
        }
        long startMs = DateUtils.parseDueMs(task.startAt);
        long dueMs = DateUtils.parseDueMs(task.dueAt);
        long begin = startMs > 0 ? startMs : Math.max(System.currentTimeMillis(), dueMs - 3600_000L);
        long end = dueMs > begin ? dueMs : (begin + 3600_000L);

        Intent intent = new Intent(Intent.ACTION_INSERT)
                .setData(CalendarContract.Events.CONTENT_URI)
                .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
                .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
                .putExtra(CalendarContract.Events.TITLE, "[" + TaskLogic.kindLabel(task) + "] " + task.title)
                .putExtra(CalendarContract.Events.DESCRIPTION,
                        TaskLogic.courseDisplay(task) + (task.note != null && !task.note.isEmpty() ? ("\n" + task.note) : ""));
        try {
            startActivity(intent);
            String key = TaskLogic.calendarKey(task);
            if (!store.getState().settings.calendarExportedKeys.contains(key)) {
                store.getState().settings.calendarExportedKeys.add(key);
                store.commit();
            }
        } catch (Exception e) {
            store.showToast("未找到系统日历应用", false);
        }
    }

    private void exportFirstPendingExamToCalendar() {
        AppState st = store.getState();
        for (TaskItem t : st.tasks) {
            if ("exam".equals(TaskLogic.taskKindKey(t)) && !TaskLogic.isTaskDone(t) && TaskLogic.canExportCalendar(t)) {
                String key = TaskLogic.calendarKey(t);
                if (!st.settings.calendarExportedKeys.contains(key)) {
                    exportTaskToCalendar(t);
                    return;
                }
            }
        }
        store.showToast("没有待导出的未完成考试卡片", false);
    }

    private void launchExportBackup() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE, "chadian-v5-backup-" + DateUtils.todayKey(System.currentTimeMillis()) + ".json");
        try {
            startActivityForResult(intent, REQ_EXPORT_BACKUP);
        } catch (Exception e) {
            store.showToast("无法打开文件保存器", false);
        }
    }

    private void launchImportBackup() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        try {
            startActivityForResult(intent, REQ_IMPORT_BACKUP);
        } catch (Exception e) {
            store.showToast("无法打开文件选择器", false);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQ_EXPORT_BACKUP) {
            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                if (os != null) {
                    os.write(store.getState().toJson().toString(2).getBytes(StandardCharsets.UTF_8));
                    os.flush();
                    store.showToast("JSON 备份已导出", false);
                }
            } catch (Exception e) {
                store.showToast("导出失败：" + e.getMessage(), false);
            }
        } else if (requestCode == REQ_IMPORT_BACKUP) {
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is != null) {
                    BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line).append('\n');
                    AppState imported = AppState.fromJson(new JSONObject(sb.toString()));
                    store.replaceStateFromBackup(imported);
                    store.showToast("备份已成功恢复（共 " + imported.tasks.size() + " 张卡片）", false);
                }
            } catch (Exception e) {
                store.showToast("导入失败：JSON 格式无效", false);
            }
        }
    }

    @Override
    public void onBackPressed() {
        if (webOverlay.handleBack()) return;
        if (sheetHost.handleBack()) return;
        if (detailMorphView.handleBack()) return;
        if (activeTab != 0) {
            switchTab(0);
            return;
        }
        super.onBackPressed();
    }
}
