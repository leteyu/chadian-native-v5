package com.chadianwangle.v5.core;

import android.content.Context;
import android.provider.Settings;
import android.view.Choreographer;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;

/**
 * 120fps Choreographer-Synced Physics & Motion Engine.
 * Grounded in Apple WWDC Fluid Interfaces & Emil Kowalski's design engineering:
 * - Interruptible springs parameterized by Apple (response, dampingRatio)
 * - Velocity handoff on release & retargeting from live presentation value
 * - Apple exponential momentum projection: project(v, d = 0.998)
 * - Progressive Apple rubber-banding at boundaries
 * - Strong custom cubic-bezier curves (never ease-in on UI, never scale(0))
 * - Respects system reduced-motion (Settings.Global.ANIMATOR_DURATION_SCALE == 0)
 */
public final class SpringEngine {
    public static final Interpolator EASE_OUT = new PathInterpolator(0.23f, 1f, 0.32f, 1f);
    public static final Interpolator EASE_IN_OUT = new PathInterpolator(0.77f, 0f, 0.175f, 1f);
    public static final Interpolator DRAWER_CURVE = new PathInterpolator(0.32f, 0.72f, 0f, 1f);
    public static final Interpolator GENTLE_FLOAT = new PathInterpolator(0.45f, 0f, 0.55f, 1f);

    public static final float PRESS_CARD = 0.985f;
    public static final float PRESS_ROW = 0.98f;
    public static final float PRESS_BUTTON = 0.965f;
    public static final float PRESS_ICON = 0.92f;

    private SpringEngine() {}

    public static boolean isReducedMotion(Context ctx) {
        if (ctx == null) return false;
        try {
            float scale = Settings.Global.getFloat(
                    ctx.getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f
            );
            return scale <= 0.01f;
        } catch (Exception ignored) {
            return false;
        }
    }

    /** Apple progressive rubber-band edge resistance */
    public static float rubberband(float overshoot, float dimension, float constant) {
        if (overshoot == 0f || dimension <= 0f) return 0f;
        float abs = Math.abs(overshoot);
        float damped = (abs * dimension * constant) / (dimension + constant * abs);
        return overshoot > 0f ? damped : -damped;
    }

    /** Apple WWDC 2018 exponential momentum projection (velocity in units/sec) */
    public static float project(float velocityPerSec, float decelerationRate) {
        return (velocityPerSec / 1000f) * decelerationRate / (1f - decelerationRate);
    }

    public static void hapticTick(View view) {
        if (view != null) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK,
                    HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
        }
    }

    public static void hapticConfirm(View view) {
        if (view != null) {
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS,
                    HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
        }
    }

    /** EMA instantaneous velocity estimator (units per second) */
    public static final class VelocityTracker1D {
        private final float alpha;
        private float velocityPerSec = 0f;
        private float lastPos = 0f;
        private long lastTimeNs = 0L;

        public VelocityTracker1D(float alpha) {
            this.alpha = alpha;
        }

        public void reset(float pos) {
            this.velocityPerSec = 0f;
            this.lastPos = pos;
            this.lastTimeNs = System.nanoTime();
        }

        public void sample(float pos) {
            long now = System.nanoTime();
            float dtSec = Math.max(0.004f, (now - lastTimeNs) / 1_000_000_000f);
            float inst = (pos - lastPos) / dtSec;
            velocityPerSec = velocityPerSec * (1f - alpha) + inst * alpha;
            lastPos = pos;
            lastTimeNs = now;
        }

        public float getVelocityPerSec() {
            return velocityPerSec;
        }
    }

    /** Interruptible 1D Display-Synced Spring (Choreographer 60/90/120Hz) */
    public static final class Spring1D implements Choreographer.FrameCallback {
        public interface OnUpdate {
            void onUpdate(float value);
        }

        public interface OnSettle {
            void onSettle(float finalValue);
        }

        private float value = 0f;
        private float velocity = 0f;
        private float target = 0f;
        private float stiffness = 300f;
        private float damping = 30f;
        private float precision = 0.001f;
        private boolean running = false;
        private long lastFrameNs = 0L;
        private OnUpdate onUpdate;
        private OnSettle onSettle;

        public Spring1D(OnUpdate onUpdate, OnSettle onSettle) {
            this.onUpdate = onUpdate;
            this.onSettle = onSettle;
        }

        public float getValue() {
            return value;
        }

        public float getVelocity() {
            return velocity;
        }

        public boolean isRunning() {
            return running;
        }

        public void setPrecision(float p) {
            this.precision = Math.max(0.0001f, p);
        }

        public void stop() {
            if (running) {
                running = false;
                Choreographer.getInstance().removeFrameCallback(this);
            }
        }

        public void setImmediate(float v) {
            stop();
            value = v;
            target = v;
            velocity = 0f;
            if (onUpdate != null) onUpdate.onUpdate(v);
        }

        /** Retarget cleanly from live presentation value, preserving or seeding velocity */
        public void animateTo(float newTarget, Float seedVelocity, float responseSec, float dampingRatio) {
            this.target = newTarget;
            if (seedVelocity != null && Float.isFinite(seedVelocity)) {
                this.velocity = seedVelocity;
            }
            float omega = (float) (2.0 * Math.PI / Math.max(0.08f, responseSec));
            this.stiffness = omega * omega;
            this.damping = 2f * dampingRatio * omega;
            if (!running) {
                running = true;
                lastFrameNs = System.nanoTime();
                Choreographer.getInstance().postFrameCallback(this);
            }
        }

        @Override
        public void doFrame(long frameTimeNanos) {
            if (!running) return;
            float dt = (frameTimeNanos - lastFrameNs) / 1_000_000_000f;
            lastFrameNs = frameTimeNanos;
            if (dt <= 0f) dt = 0.008f;
            if (dt > 0.032f) dt = 0.032f;

            // Semi-implicit Euler in 2 substeps for rock-solid stability at any Hz
            float subDt = dt * 0.5f;
            for (int i = 0; i < 2; i++) {
                float accel = -stiffness * (value - target) - damping * velocity;
                velocity += accel * subDt;
                value += velocity * subDt;
            }

            if (Math.abs(value - target) < precision && Math.abs(velocity) < precision * 12f) {
                value = target;
                velocity = 0f;
                running = false;
                if (onUpdate != null) onUpdate.onUpdate(value);
                if (onSettle != null) onSettle.onSettle(value);
                return;
            }

            if (onUpdate != null) onUpdate.onUpdate(value);
            Choreographer.getInstance().postFrameCallback(this);
        }
    }
}
