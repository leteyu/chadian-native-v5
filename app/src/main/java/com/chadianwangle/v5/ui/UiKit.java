package com.chadianwangle.v5.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.chadianwangle.v5.R;
import com.chadianwangle.v5.core.SpringEngine;
import com.chadianwangle.v5.core.ThemeTokens;
import com.chadianwangle.v5.model.AppModels.MeshSkin;

/**
 * High-craft native Android UI kit:
 * - GPU-friendly IridescentMeshDrawable (3-stop gradient + soft radial pastel orbs + inner glass rim)
 * - Instant ACTION_DOWN tactile press feedback (Emil Kowalski / Apple Fluid Interfaces)
 * - Crisp 28-icon VectorDrawable renderer with tinting
 * - Apple-style animated ToggleSwitchView
 */
public final class UiKit {
    private UiKit() {}

    public static int dp(Context ctx, float dp) {
        return Math.round(dp * ctx.getResources().getDisplayMetrics().density);
    }

    public static float dpf(Context ctx, float dp) {
        return dp * ctx.getResources().getDisplayMetrics().density;
    }

    public static GradientDrawable roundRect(int fill, float radiusPx, int strokePx, int strokeColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(fill);
        gd.setCornerRadius(radiusPx);
        if (strokePx > 0) gd.setStroke(strokePx, strokeColor);
        return gd;
    }

    public static GradientDrawable roundTop(int fill, float radiusPx) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(fill);
        gd.setCornerRadii(new float[]{radiusPx, radiusPx, radiusPx, radiusPx, 0, 0, 0, 0});
        return gd;
    }

    public static GradientDrawable pill(int fill, int strokePx, int strokeColor) {
        return roundRect(fill, 9999f, strokePx, strokeColor);
    }

    public static GradientDrawable gradCircle(int startColor, int endColor, int strokePx, int strokeColor) {
        GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{startColor, endColor});
        gd.setShape(GradientDrawable.OVAL);
        if (strokePx > 0) gd.setStroke(strokePx, strokeColor);
        return gd;
    }

    public static ImageView iconView(Context ctx, int resId, int sizeDp, int tintColor) {
        ImageView iv = new ImageView(ctx);
        iv.setImageResource(resId);
        iv.setColorFilter(tintColor);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int px = dp(ctx, sizeDp);
        iv.setLayoutParams(new LinearLayout.LayoutParams(px, px));
        return iv;
    }

    public static TextView label(Context ctx, String text, float sp, int color, boolean bold) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        tv.setFontFeatureSettings("tnum");
        return tv;
    }

    /** Instant pointer-down tactile compression (130ms strong ease-out, never delays click) */
    public static void attachPress(final View v, final float pressedScale) {
        attachPress(v, pressedScale, null, 0f);
    }

    public static void attachPress(final View v, final float pressedScale, final View iconChild, final float iconRotateDeg) {
        v.setOnTouchListener((view, ev) -> {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(pressedScale).scaleY(pressedScale)
                        .setDuration(130).setInterpolator(SpringEngine.EASE_OUT).start();
                if (iconChild != null && iconRotateDeg != 0f) {
                    iconChild.animate().rotation(iconRotateDeg)
                            .setDuration(170).setInterpolator(SpringEngine.EASE_OUT).start();
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f)
                        .setDuration(190).setInterpolator(SpringEngine.EASE_OUT).start();
                if (iconChild != null && iconRotateDeg != 0f) {
                    iconChild.animate().rotation(0f)
                            .setDuration(220).setInterpolator(SpringEngine.EASE_OUT).start();
                }
            }
            return false;
        });
    }

    /** Signature Frosted Glass Twin-Star Spark Seal (replaces Mastercard circles) */
    public static FrameLayout buildSparkSeal(Context ctx, MeshSkin skin, float scale) {
        int size = dp(ctx, 28f * scale);
        int iconSz = dp(ctx, 14f * scale);
        FrameLayout box = new FrameLayout(ctx);
        box.setBackground(pill(0x52FFFFFF, Math.max(1, dp(ctx, 0.8f)), 0x78FFFFFF));
        ImageView iv = new ImageView(ctx);
        iv.setImageResource(R.drawable.ic_spark);
        iv.setColorFilter(ThemeTokens.withAlpha(skin.inkPrimary, 0.82f));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(iconSz, iconSz, Gravity.CENTER);
        box.addView(iv, lp);
        box.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        return box;
    }

    public static TextView pillButton(Context ctx, String text, int bgColor, int fgColor, int borderColor, int heightDp) {
        TextView tv = label(ctx, text, 13.5f, fgColor, true);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(ctx, 16), 0, dp(ctx, 16), 0);
        tv.setMinimumHeight(dp(ctx, heightDp));
        tv.setBackground(pill(bgColor, borderColor != 0 ? Math.max(1, dp(ctx, 0.8f)) : 0, borderColor));
        attachPress(tv, SpringEngine.PRESS_BUTTON);
        return tv;
    }

    public static View divider(Context ctx, ThemeTokens.Palette p) {
        View d = new View(ctx);
        d.setBackgroundColor(p.border);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(ctx, 0.7f)));
        d.setLayoutParams(lp);
        return d;
    }

    /** Hardware-accelerated custom Canvas iridescent pastel mesh drawable */
    public static final class IridescentMeshDrawable extends Drawable {
        private MeshSkin skin;
        private final float radiusPx;
        private final boolean landscape;
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint orbPaintA = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint orbPaintB = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private int lastW = -1, lastH = -1;

        public IridescentMeshDrawable(MeshSkin skin, float radiusPx, boolean landscape) {
            this.skin = skin;
            this.radiusPx = radiusPx;
            this.landscape = landscape;
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(Math.max(1.5f, radiusPx * 0.04f));
            borderPaint.setColor(0x66FFFFFF);
        }

        public void setSkin(MeshSkin next) {
            this.skin = next;
            this.lastW = -1;
            invalidateSelf();
        }

        private void rebuildShaders(int w, int h) {
            lastW = w; lastH = h;
            if (!landscape) {
                bgPaint.setShader(new LinearGradient(0, 0, w * 0.72f, h,
                        new int[]{skin.gradStart, skin.gradMid, skin.gradEnd},
                        new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
                float rA = w * 0.56f;
                orbPaintA.setShader(new RadialGradient(w * 0.74f, h * 0.72f, Math.max(1f, rA),
                        new int[]{skin.orbA, 0x00FFFFFF}, new float[]{0f, 1f}, Shader.TileMode.CLAMP));
                float rB = w * 0.48f;
                orbPaintB.setShader(new RadialGradient(w * 0.14f, h * 0.78f, Math.max(1f, rB),
                        new int[]{skin.orbB, 0x00FFFFFF}, new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            } else {
                // Exact -90deg rotated parity so portrait->landscape handoff has 0px color jump!
                bgPaint.setShader(new LinearGradient(0, h, w, h * 0.28f,
                        new int[]{skin.gradStart, skin.gradMid, skin.gradEnd},
                        new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
                float rA = h * 0.56f;
                orbPaintA.setShader(new RadialGradient(w * 0.72f, h * 0.26f, Math.max(1f, rA),
                        new int[]{skin.orbA, 0x00FFFFFF}, new float[]{0f, 1f}, Shader.TileMode.CLAMP));
                float rB = h * 0.48f;
                orbPaintB.setShader(new RadialGradient(w * 0.78f, h * 0.86f, Math.max(1f, rB),
                        new int[]{skin.orbB, 0x00FFFFFF}, new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            }
        }

        @Override
        public void draw(Canvas canvas) {
            int w = getBounds().width();
            int h = getBounds().height();
            if (w <= 0 || h <= 0) return;
            if (w != lastW || h != lastH) rebuildShaders(w, h);
            rect.set(0, 0, w, h);
            canvas.drawRoundRect(rect, radiusPx, radiusPx, bgPaint);
            canvas.drawRoundRect(rect, radiusPx, radiusPx, orbPaintA);
            canvas.drawRoundRect(rect, radiusPx, radiusPx, orbPaintB);
            float inset = borderPaint.getStrokeWidth() * 0.5f;
            rect.inset(inset, inset);
            canvas.drawRoundRect(rect, radiusPx - inset, radiusPx - inset, borderPaint);
        }

        @Override public void setAlpha(int alpha) { bgPaint.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter cf) { bgPaint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Crisp Apple-style animated switch with tactile spring thumb slide */
    public static final class ToggleSwitchView extends View {
        public interface OnToggleListener { void onToggle(boolean checked); }

        private boolean checked;
        private float frac;
        private int onColor;
        private int offColor;
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF trackRect = new RectF();
        private ValueAnimator anim;
        private OnToggleListener listener;

        public ToggleSwitchView(Context ctx, boolean initial, ThemeTokens.Palette p, OnToggleListener l) {
            super(ctx);
            this.checked = initial;
            this.frac = initial ? 1f : 0f;
            this.onColor = p.dark ? p.teal : p.inkBg;
            this.offColor = p.tonal;
            this.listener = l;
            thumbPaint.setColor(Color.WHITE);
            thumbPaint.setShadowLayer(dpf(ctx, 2.5f), 0, dpf(ctx, 1f), 0x36000000);
            setLayerType(LAYER_TYPE_SOFTWARE, null);
            setLayoutParams(new LinearLayout.LayoutParams(dp(ctx, 48), dp(ctx, 28)));
            setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                setChecked(!checked, true);
                if (listener != null) listener.onToggle(checked);
            });
        }

        public void setChecked(boolean next, boolean animate) {
            checked = next;
            if (anim != null) anim.cancel();
            if (!animate) {
                frac = next ? 1f : 0f;
                invalidate();
                return;
            }
            anim = ValueAnimator.ofFloat(frac, next ? 1f : 0f);
            anim.setDuration(200);
            anim.setInterpolator(SpringEngine.EASE_OUT);
            anim.addUpdateListener(a -> {
                frac = (float) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
        }

        private static int blendColor(int a, int b, float t) {
            int r = Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t);
            int g = Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t);
            int bl = Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
            return Color.rgb(r, g, bl);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            float r = h * 0.5f;
            trackRect.set(0, 0, w, h);
            trackPaint.setColor(blendColor(offColor, onColor, frac));
            canvas.drawRoundRect(trackRect, r, r, trackPaint);
            float pad = h * 0.11f;
            float thumbR = r - pad;
            float cx = r + (w - h) * frac;
            canvas.drawCircle(cx, r, thumbR, thumbPaint);
        }
    }
}
