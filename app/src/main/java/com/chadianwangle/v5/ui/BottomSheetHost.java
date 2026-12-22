package com.chadianwangle.v5.ui;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.chadianwangle.v5.R;
import com.chadianwangle.v5.core.SpringEngine;
import com.chadianwangle.v5.core.ThemeTokens;

/**
 * Interruptible Native Modal & Bottom-Sheet Host.
 * - Bottom Sheet: 1:1 finger-tracking drag-down handle with Apple rubberband & velocity projection,
 *   always wraps body in a native ScrollView constrained by (screenHeight - topInset - imeBottomInset)
 *   so tall sheets NEVER clip, freeze, or get hidden under the status bar or soft keyboard.
 * - Centered Dialog: scale 0.94 -> 1.0 + alpha 0 -> 1 (never scale(0)), supports non-dismissible
 *   blocking mode (e.g., first-launch Privacy Consent Gate).
 */
public final class BottomSheetHost extends FrameLayout {

    private final View scrim;
    private final FrameLayout containerSlot;

    private boolean open = false;
    private boolean blocking = false;
    private boolean isDialogMode = false;
    private View activeCard;
    private Runnable onDismissCallback;

    private int topInset = 0;
    private int bottomInset = 0;
    private int imeBottomInset = 0;

    // Sheet drag state
    private float dragOffsetY = 0f;
    private float dragStartY = 0f;
    private boolean draggingSheet = false;
    private final SpringEngine.VelocityTracker1D velY = new SpringEngine.VelocityTracker1D(0.6f);

    private final SpringEngine.Spring1D sheetSpring = new SpringEngine.Spring1D(
            val -> {
                dragOffsetY = val;
                if (activeCard != null && !isDialogMode) {
                    activeCard.setTranslationY(val);
                    float h = Math.max(UiKit.dpf(getContext(), 280), activeCard.getHeight());
                    float frac = Math.max(0f, Math.min(1f, 1f - val / h));
                    BottomSheetHost.this.scrim.setAlpha(frac);
                }
            },
            settled -> {
                if (!open && activeCard != null && !isDialogMode) {
                    finishClose();
                }
            }
    );

    public BottomSheetHost(Context ctx) {
        super(ctx);
        setVisibility(GONE);
        setClickable(true);
        setFocusable(true);

        scrim = new View(ctx);
        scrim.setBackgroundColor(0x66000000);
        scrim.setAlpha(0f);
        scrim.setOnClickListener(v -> {
            if (!blocking) dismiss();
        });
        addView(scrim, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        containerSlot = new FrameLayout(ctx);
        addView(containerSlot, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    public void setInsets(int top, int bottom, int imeBottom) {
        this.topInset = Math.max(0, top);
        this.bottomInset = Math.max(0, bottom);
        this.imeBottomInset = Math.max(0, imeBottom);
        applyInsetsToContainer();
    }

    private void applyInsetsToContainer() {
        int effBottom = Math.max(bottomInset, imeBottomInset);
        containerSlot.setPadding(0, topInset + UiKit.dp(getContext(), 12), 0, effBottom);
    }

    public boolean isOpen() {
        return open || getVisibility() == VISIBLE;
    }

    public boolean isBlocking() {
        return open && blocking;
    }

    /** Show a draggable native Bottom Sheet with title bar + ScrollView body */
    public void showSheet(String title, String subtitle, View bodyView, ThemeTokens.Palette p, Runnable onDismiss) {
        prepareNewPresentation(false, false, p, onDismiss);
        Context ctx = getContext();

        LinearLayout sheet = new LinearLayout(ctx);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(UiKit.roundTop(p.surfaceElevated, UiKit.dpf(ctx, 28f)));
        sheet.setElevation(UiKit.dpf(ctx, 20f));
        sheet.setClickable(true);

        // Drag handle zone + header (1:1 finger drag-to-dismiss)
        LinearLayout headerZone = new LinearLayout(ctx);
        headerZone.setOrientation(LinearLayout.VERTICAL);
        headerZone.setPadding(UiKit.dp(ctx, 20), UiKit.dp(ctx, 10), UiKit.dp(ctx, 16), UiKit.dp(ctx, 12));

        View handle = new View(ctx);
        handle.setBackground(UiKit.pill(p.borderStrong, 0, 0));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 38), UiKit.dp(ctx, 4.5f));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = UiKit.dp(ctx, 12);
        headerZone.addView(handle, hlp);

        LinearLayout titleRow = new LinearLayout(ctx);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleCol = new LinearLayout(ctx);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView titleTv = UiKit.label(ctx, title, 18f, p.textPrimary, true);
        titleCol.addView(titleTv);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView subTv = UiKit.label(ctx, subtitle, 12f, p.textMuted, false);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            slp.topMargin = UiKit.dp(ctx, 2);
            titleCol.addView(subTv, slp);
        }
        titleRow.addView(titleCol, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout closeBtn = new FrameLayout(ctx);
        closeBtn.setBackground(UiKit.pill(p.tonal, 0, 0));
        ImageView closeIc = UiKit.iconView(ctx, R.drawable.ic_close, 16, p.textSecondary);
        closeBtn.addView(closeIc, new LayoutParams(UiKit.dp(ctx, 16), UiKit.dp(ctx, 16), Gravity.CENTER));
        UiKit.attachPress(closeBtn, SpringEngine.PRESS_ICON, closeIc, 90f);
        closeBtn.setOnClickListener(v -> {
            SpringEngine.hapticTick(v);
            dismiss();
        });
        titleRow.addView(closeBtn, new LinearLayout.LayoutParams(UiKit.dp(ctx, 34), UiKit.dp(ctx, 34)));
        headerZone.addView(titleRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        attachSheetDragHandle(headerZone);

        sheet.addView(headerZone, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        sheet.addView(UiKit.divider(ctx, p));

        // Scrollable content body
        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(OVER_SCROLL_ALWAYS);
        scroll.setFillViewport(false);
        FrameLayout bodyWrap = new FrameLayout(ctx);
        bodyWrap.setPadding(UiKit.dp(ctx, 18), UiKit.dp(ctx, 14), UiKit.dp(ctx, 18), UiKit.dp(ctx, 22));
        if (bodyView.getParent() instanceof ViewGroup) {
            ((ViewGroup) bodyView.getParent()).removeView(bodyView);
        }
        bodyWrap.addView(bodyView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        scroll.addView(bodyWrap, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        sheet.addView(scroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 1f));

        LayoutParams sheetLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        activeCard = sheet;
        containerSlot.addView(sheet, sheetLp);

        // Animate in smoothly from bottom once measured
        sheet.setAlpha(0f);
        sheet.post(() -> {
            if (activeCard != sheet) return;
            float startY = Math.max(UiKit.dpf(ctx, 320), sheet.getHeight());
            sheet.setAlpha(1f);
            sheetSpring.setImmediate(startY);
            sheetSpring.animateTo(0f, 0f, 0.34f, 0.92f);
        });
    }

    /** Show a centered modal dialog (scale 0.94 -> 1.0, never scale(0)) */
    public void showDialog(View contentView, ThemeTokens.Palette p, boolean isBlocking, Runnable onDismiss) {
        prepareNewPresentation(true, isBlocking, p, onDismiss);
        Context ctx = getContext();

        ScrollView scrollWrap = new ScrollView(ctx);
        scrollWrap.setVerticalScrollBarEnabled(false);
        scrollWrap.setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);

        FrameLayout card = new FrameLayout(ctx);
        card.setBackground(UiKit.roundRect(p.surfaceElevated, UiKit.dpf(ctx, 26f),
                Math.max(1, UiKit.dp(ctx, 0.8f)), p.border));
        card.setElevation(UiKit.dpf(ctx, 20f));
        card.setClickable(true);
        card.setPadding(UiKit.dp(ctx, 20), UiKit.dp(ctx, 20), UiKit.dp(ctx, 20), UiKit.dp(ctx, 20));
        if (contentView.getParent() instanceof ViewGroup) {
            ((ViewGroup) contentView.getParent()).removeView(contentView);
        }
        card.addView(contentView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        scrollWrap.addView(card, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        int maxW = Math.min(ctx.getResources().getDisplayMetrics().widthPixels - UiKit.dp(ctx, 36), UiKit.dp(ctx, 380));
        LayoutParams dlp = new LayoutParams(maxW, LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        activeCard = scrollWrap;
        containerSlot.addView(scrollWrap, dlp);

        scrim.animate().alpha(1f).setDuration(200).setInterpolator(SpringEngine.EASE_OUT).start();
        scrollWrap.setAlpha(0f);
        scrollWrap.setScaleX(0.94f);
        scrollWrap.setScaleY(0.94f);
        scrollWrap.setTranslationY(UiKit.dpf(ctx, 10f));
        scrollWrap.animate()
                .alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                .setDuration(240).setInterpolator(SpringEngine.EASE_OUT).start();
    }

    private void prepareNewPresentation(boolean dialogMode, boolean isBlocking, ThemeTokens.Palette p, Runnable onDismiss) {
        sheetSpring.stop();
        containerSlot.removeAllViews();
        applyInsetsToContainer();
        this.isDialogMode = dialogMode;
        this.blocking = isBlocking;
        this.onDismissCallback = onDismiss;
        this.open = true;
        this.dragOffsetY = 0f;
        this.draggingSheet = false;
        scrim.setBackgroundColor(p.scrim);
        scrim.animate().cancel();
        setVisibility(VISIBLE);
        bringToFront();
    }

    private void attachSheetDragHandle(View handle) {
        handle.setOnTouchListener((v, ev) -> {
            if (activeCard == null || isDialogMode || blocking) return false;
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                sheetSpring.stop();
                draggingSheet = true;
                dragStartY = ev.getRawY() - dragOffsetY;
                velY.reset(ev.getRawY());
                return true;
            }
            if (action == MotionEvent.ACTION_MOVE && draggingSheet) {
                float rawDy = ev.getRawY() - dragStartY;
                velY.sample(ev.getRawY());
                float nextY = rawDy < 0f
                        ? SpringEngine.rubberband(rawDy, UiKit.dpf(getContext(), 120f), 0.25f)
                        : rawDy;
                dragOffsetY = nextY;
                activeCard.setTranslationY(nextY);
                float h = Math.max(UiKit.dpf(getContext(), 280), activeCard.getHeight());
                scrim.setAlpha(Math.max(0f, Math.min(1f, 1f - Math.max(0f, nextY) / h)));
                return true;
            }
            if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) && draggingSheet) {
                draggingSheet = false;
                float vy = velY.getVelocityPerSec();
                float h = Math.max(UiKit.dpf(getContext(), 280), activeCard.getHeight());
                float projected = dragOffsetY + SpringEngine.project(vy, 0.992f);
                if (dragOffsetY > h * 0.28f || (vy > 680f && dragOffsetY > UiKit.dpf(getContext(), 24)) || projected > h * 0.45f) {
                    open = false;
                    hideKeyboard();
                    sheetSpring.animateTo(h + UiKit.dpf(getContext(), 40), Math.max(400f, vy), 0.28f, 0.96f);
                } else {
                    sheetSpring.animateTo(0f, vy, 0.30f, 0.88f);
                }
                return true;
            }
            return false;
        });
    }

    public void dismiss() {
        if (!open) return;
        open = false;
        blocking = false;
        hideKeyboard();

        if (activeCard == null) {
            finishClose();
            return;
        }
        if (isDialogMode) {
            scrim.animate().alpha(0f).setDuration(170).setInterpolator(SpringEngine.EASE_OUT).start();
            activeCard.animate()
                    .alpha(0f).scaleX(0.95f).scaleY(0.95f).translationY(UiKit.dpf(getContext(), 8f))
                    .setDuration(170).setInterpolator(SpringEngine.EASE_OUT)
                    .withEndAction(this::finishClose)
                    .start();
        } else {
            float targetY = Math.max(UiKit.dpf(getContext(), 340), activeCard.getHeight() + UiKit.dpf(getContext(), 40));
            sheetSpring.animateTo(targetY, 420f, 0.28f, 0.96f);
        }
    }

    public boolean handleBack() {
        if (!isOpen()) return false;
        if (blocking) return true; // Absorb back press on Privacy Consent Gate
        dismiss();
        return true;
    }

    private void finishClose() {
        sheetSpring.stop();
        containerSlot.removeAllViews();
        activeCard = null;
        scrim.setAlpha(0f);
        setVisibility(GONE);
        Runnable cb = onDismissCallback;
        onDismissCallback = null;
        if (cb != null) cb.run();
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && getWindowToken() != null) {
                imm.hideSoftInputFromWindow(getWindowToken(), 0);
            }
        } catch (Exception ignored) {}
    }
}
