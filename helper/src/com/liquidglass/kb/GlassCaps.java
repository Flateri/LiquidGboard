package com.liquidglass.kb;

import static com.liquidglass.kb.Glass.dark;
import static com.liquidglass.kb.Glass.generation;
import static com.liquidglass.kb.Glass.key;
import static com.liquidglass.kb.GlassBody.createBlur;
import static com.liquidglass.kb.GlassGeometry.capRect;
import static com.liquidglass.kb.GlassHeader.accentKeys;
import static com.liquidglass.kb.GlassStyle.TAG_CAP;
import static com.liquidglass.kb.GlassStyle.capRadius;
import static com.liquidglass.kb.GlassStyle.isAccentKey;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.animation.PathInterpolator;

final class GlassCaps {
    private GlassCaps() {}

    // ---------------------------------------------------------------- press probe

    /**
     * Invisible, stateful key background. Gboard drives key pressed state through the background
     * drawable, so this is where we hear presses: it squishes the key like a droplet and moves
     * Honor's environment light to the touch.
     */
    static final class Probe extends Drawable {
        private final View key;
        private final RectF cap;
        private final float radius;
        private boolean pressed;
        private float press;
        private ValueAnimator anim;

        Probe(View key, RectF cap, float radius) {
            this.key = key;
            this.cap = cap;
            this.radius = radius;
        }

        boolean resetPress() {
            boolean changed = press != 0f || anim != null && anim.isRunning();
            if (anim != null) { anim.cancel(); anim = null; }
            press = 0f;
            pressed = false;
            return changed;
        }

        boolean isBare() { return cap == null; }

        @Override public void draw(Canvas c) {}
        @Override public boolean isStateful() { return true; }

        @Override protected boolean onStateChange(int[] state) {
            try { return stateChanged(state); } catch (Throwable t) { L.e("probe", t); return false; }
        }

        private boolean stateChanged(int[] state) {
            boolean p = false;
            for (int s : state) if (s == android.R.attr.state_pressed) p = true;
            if (p == pressed) return false;
            pressed = p;
            if (Goo.owns(key)) return false; // finger-tracked spring handles it (time gate broke on >2 s holds)
            if (cap != null) {
                HonorGlass.apply(key, isAccentKey(key) || accentKeys.containsKey(key) ? HonorGlass.Kind.ACCENT : HonorGlass.Kind.KEY,
                        cap, radius, dark(key.getContext()), cap.centerX(), cap.top + cap.height() * 0.4f, p ? 0 : 1);
            }
            jelly(p);
            return false;
        }

        private void jelly(final boolean down) {
            final float amount = Prefs.i(key.getContext(), Prefs.JELLY) / 100f;
            if (amount <= 0.01f) return;
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofFloat(press, down ? 1f : 0f);
            anim.setDuration(down ? 90 : 460);
            anim.setInterpolator(down ? new PathInterpolator(0.2f, 0f, 0f, 1f)
                    : new PathInterpolator(0.3f, 1.35f, 0.6f, 1f));   // one soft overshoot, no snap-back
            anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator a) {
                    if (Goo.recentlyTouched(key)) { a.cancel(); return; }   // the finger spring took over
                    press = (Float) a.getAnimatedValue();
                    key.setScaleX(1f + 0.08f * amount * press);
                    key.setScaleY(1f - 0.1f * amount * press);
                    key.setTranslationY(-1.5f * key.getResources().getDisplayMetrics().density * amount * press);
                }
            });
            anim.start();
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSPARENT; }
    }

    /** A glass key cap. Reacts to the pressed state with a jelly squish. */
    static final class KeyDrawable extends Drawable {
        /** Accent tint (ARGB) under the glass for action keys, 0 = none. */
        int accent;
        private Paint accentPaint;

        final boolean dark;
        private final View key;
        final float dp;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint spec = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint lip = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF cap = new RectF();
        private boolean pressed;
        private float press; // 0..1 animated
        private ValueAnimator anim;

        KeyDrawable(View key, boolean dark, float dp) {
            this.key = key;
            this.dark = dark;
            this.dp = dp;
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(1f * dp);
            lip.setStyle(Paint.Style.STROKE);
            lip.setStrokeWidth(1.4f * dp);
        }

        /** Toolbar buttons are round glass (like Honor's path), keys are rounded rects. */
        boolean round;
        /** Header buttons: the round cap (and its label, see shiftContent) sits this many px lower. */
        float drop;
        /** Popup / accent picker: the whole view is the glass, denser (it floats over other keys). */
        boolean panel;
        /** No system blur (popups: Gboard draws them scaled, the blur doesn't follow: a second box). */
        boolean noBlur;
        float panelRadius;
        private RectF pill;
        private float pillRadius = -1f;

        static KeyDrawable pill(View view, boolean dark, float dp, RectF shape) {
            return pill(view, dark, dp, shape, -1f);
        }

        static KeyDrawable pill(View view, boolean dark, float dp, RectF shape, float cornerRadius) {
            KeyDrawable drawable = new KeyDrawable(view, dark, dp);
            drawable.setPill(shape, cornerRadius);
            return drawable;
        }

        static KeyDrawable panel(View view, boolean dark, float dp, float radius) {
            KeyDrawable drawable = new KeyDrawable(view, dark, dp);
            drawable.panel = true;
            drawable.panelRadius = radius;
            return drawable;
        }

        void updateAccent(boolean enabled) {
            int color = enabled ? (0x66 << 24) | (HonorGlass.accent(key.getContext()) & 0xffffff) : 0;
            if (color == accent) return;
            accent = color;
            invalidateSelf();
        }

        void setPill(RectF shape) {
            setPill(shape, pillRadius);
        }

        void setPill(RectF shape, float cornerRadius) {
            if (shape.equals(pill) && pillRadius == cornerRadius) return;
            pillRadius = cornerRadius;
            if (pill == null) pill = new RectF(shape);
            else pill.set(shape);
            refreshCap();
        }
        private Drawable blur;
        private boolean blurTried;
        // liquid merge (universal path): neighbour cap in this cap's coordinates + blend radius
        private final RectF mergeRect = new RectF();
        private boolean merged;
        private float mergeK, mergeRadius;
        private boolean hidden;

        void merge(RectF neighbour, float offsetX, float offsetY, float k, float radius) {
            if (neighbour == null) {
                if (!merged) return;
                merged = false;
                mergeK = mergeRadius = 0f;
            } else {
                float left = neighbour.left + offsetX, top = neighbour.top + offsetY;
                float right = neighbour.right + offsetX, bottom = neighbour.bottom + offsetY;
                if (merged && mergeK == k && mergeRadius == radius && mergeRect.left == left
                        && mergeRect.top == top && mergeRect.right == right && mergeRect.bottom == bottom) return;
                mergeRect.set(left, top, right, bottom);
                mergeK = k;
                mergeRadius = radius;
                merged = true;
            }
            mergeDirty = true;
            invalidateSelf();
        }

        /** The neighbour of a merge: its cap is drawn by the dragged key as one body. */
        void hide(boolean h) {
            if (hidden == h) return;
            hidden = h;
            invalidateSelf();
        }

        RectF capRect() { return cap; }

        /**
         * Glass casts no shadow. Without this Android derives a plain dark rectangle from the
         * bounds, and the finger spring lifts the key (elevation) -> a black patch shows through
         * the see-through cap, worst while dragging a merge.
         */
        @Override public void getOutline(android.graphics.Outline o) {
            if (cap.isEmpty()) { o.setEmpty(); return; }
            o.setRoundRect((int) cap.left, (int) cap.top, (int) cap.right, (int) cap.bottom, panel ? panelRadius : capRadius());
            o.setAlpha(0f);
        }

        float capRadius() {
            if (pill != null) {
                float half = Math.min(cap.width(), cap.height()) / 2f;
                return pillRadius >= 0f ? Math.min(pillRadius, half) : half;
            }
            return round ? cap.height() / 2f : GlassStyle.capRadius(cap, dp);
        }

        boolean matches(boolean dark, float dp, boolean round) {
            return this.dark == dark && this.dp == dp && this.round == round && !panel && pill == null;
        }

        boolean resetPress() {
            boolean changed = press != 0f || anim != null && anim.isRunning();
            if (anim != null) { anim.cancel(); anim = null; }
            press = 0f;
            pressed = false;
            if (changed) invalidateSelf();
            return changed;
        }

        void refreshCap() {
            onBoundsChange(getBounds());
            key.invalidateOutline();
            invalidateSelf();
        }

        void resetBlur() {
            if (blur != null) blur.setVisible(false, false);
            blur = null;
            blurTried = false;
            invalidateSelf();
        }

        @Override protected void onBoundsChange(Rect b) {
            float ix = panel ? 0 : 3 * dp, iy = panel ? 0 : 5 * dp;
            cap.set(b.left + ix, b.top + iy, b.right - ix, b.bottom - iy);
            Object kc = key.getTag(TAG_CAP);
            if (!panel && !round && kc instanceof RectF) cap.set((RectF) kc);   // centred on the label (issue #1)
            if (round) {
                float d = Math.min(b.width(), b.height()) - 10 * dp;
                cap.set(b.exactCenterX() - d / 2f, b.exactCenterY() - d / 2f + drop, b.exactCenterX() + d / 2f, b.exactCenterY() + d / 2f + drop);
            }
            if (pill != null) cap.set(pill);
            paintGeneration = -1;
        }

        private int paintGeneration = -1;
        private final Paint fringe = new Paint(Paint.ANTI_ALIAS_FLAG);

        /** Android 12 and GPUs without a working runtime shader use these gradients. */
        private void updatePaints() {
            if (paintGeneration == generation) return;
            Context context = key.getContext();
            float thickness = GlassTune.thickness(context);
            float depth = GlassTune.depth(context);
            float edge = GlassTune.edge(context);
            float tint = GlassTune.tint(context);
            float dispersion = GlassTune.dispersion(context);
            lip.setStrokeWidth(1.4f * dp * thickness);
            rim.setStrokeWidth(dp);
            fringe.setStyle(Paint.Style.STROKE);
            fringe.setStrokeWidth(dp);
            fringe.setShader(new LinearGradient(cap.left, cap.top, cap.right, cap.bottom,
                    new int[]{0x194ecbff, 0x00ffffff, 0x19ff78b5}, null, Shader.TileMode.CLAMP));
            fringe.setAlpha(Math.min(255, Math.round(32 * dispersion)));
            innerEdge.set(cap);
            innerEdge.inset(1.5f * dp * depth, 1.5f * dp * depth);
            outerEdge.set(cap);
            outerEdge.inset(0.5f * dp, 0.5f * dp);
            fill.setShader(new LinearGradient(0, cap.top, 0, cap.bottom,
                    dark ? tintColor(0x1e2128, 115, tint) : white(140, tint),
                    dark ? tintColor(0x1e2128, 102, tint) : white(89, tint), Shader.TileMode.CLAMP));
            // Rim lit from the top-left, fading to a faint edge bottom-right: reads as a curved edge
            rim.setShader(new LinearGradient(cap.left, cap.top, cap.right, cap.bottom,
                    new int[]{white(dark ? 155 : 255, edge), white(dark ? 34 : 102, edge), white(dark ? 74 : 179, edge)},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            // Light caught inside the bottom edge, like a lens focusing it
            lip.setShader(new LinearGradient(0, cap.bottom - 8 * dp * depth, 0, cap.bottom,
                    0x00ffffff, white(dark ? 51 : 128, edge), Shader.TileMode.CLAMP));
            float sr = Math.max(1f, Math.max(cap.width(), cap.height()) * 0.7f);   // radius must be > 0
            spec.setShader(new RadialGradient(cap.left + cap.width() * 0.3f, cap.top, sr,
                    white(dark ? 48 : 115, edge), 0x00ffffff, Shader.TileMode.CLAMP));
            glow.setShader(new RadialGradient(cap.centerX(), cap.centerY(), Math.max(1f, Math.max(cap.width(), cap.height()) * 0.8f),
                    dark ? 0x40ffffff : 0x66ffffff, 0x00ffffff, Shader.TileMode.CLAMP));
            paintGeneration = generation;
        }

        private static int white(int alpha, float factor) {
            return tintColor(0x00ffffff, alpha, factor);
        }

        private static int tintColor(int rgb, int alpha, float factor) {
            return (Math.min(255, Math.round(alpha * factor)) << 24) | (rgb & 0x00ffffff);
        }

        private android.graphics.RuntimeShader shader;
        private int shaderGeneration = -1;
        private float tintFactor, edgeFactor, dispersionFactor, depthFactor, thicknessFactor;
        private final Paint glass = new Paint(Paint.ANTI_ALIAS_FLAG);
        private Paint popupFrost;
        private final RectF innerEdge = new RectF();
        private final RectF outerEdge = new RectF();
        private float shaderWidth = -1f, shaderHeight = -1f, shaderRadius = -1f;
        private float shaderPress = -1f, shaderLightX = Float.NaN, shaderLightY;
        private boolean mergeDirty = true;

        void refreshTuning() {
            if ((shader != null && updateTuning()) || (paintGeneration >= 0 && paintGeneration != generation)) {
                invalidateSelf();
            }
        }

        private boolean updateTuning() {
            if (shaderGeneration == generation) return false;
            Context context = key.getContext();
            float tint = GlassTune.tint(context), edge = GlassTune.edge(context);
            float dispersion = GlassTune.dispersion(context), depth = GlassTune.depth(context);
            float thickness = GlassTune.thickness(context);
            boolean first = shaderGeneration == -1;
            if (first || tintFactor != tint) shader.setFloatUniform("tintK", tint);
            if (first || edgeFactor != edge) shader.setFloatUniform("edgeK", edge);
            if (first || dispersionFactor != dispersion) shader.setFloatUniform("dispK", dispersion);
            if (first || depthFactor != depth) shader.setFloatUniform("depthK", depth);
            if (first || thicknessFactor != thickness) shader.setFloatUniform("thickK", thickness);
            boolean changed = first || tintFactor != tint || edgeFactor != edge || dispersionFactor != dispersion
                    || depthFactor != depth || thicknessFactor != thickness;
            tintFactor = tint;
            edgeFactor = edge;
            dispersionFactor = dispersion;
            depthFactor = depth;
            thicknessFactor = thickness;
            shaderGeneration = generation;
            return changed;
        }

        @Override public void draw(Canvas c) {
            if (cap.isEmpty() || hidden) return;
            float r = panel ? panelRadius : capRadius();
            if (panel && !noBlur && !blurTried) {
                blurTried = true;
                blur = createBlur(key, 40, r, true);   // popups: the system blur behind the bubble, round all round
            }
            if (blur != null) {
                blur.setBounds((int) cap.left, (int) cap.top, (int) cap.right, (int) cap.bottom);
                blur.draw(c);
            }
            if (panel) {
                // popup over the keys: the system blur behind a keyboard sub-window reaches only the
                // app, never the keys under it, so letters read straight through (long-press "."
                // symbols unreadable). The same frost as Honor's picker (PickerFrost); denser with no blur.
                if (popupFrost == null) popupFrost = new Paint(Paint.ANTI_ALIAS_FLAG);
                popupFrost.setColor(blur != null ? (dark ? 0xe01a1d24 : 0xe0f6f7f9) : (dark ? 0xeb1c1f27 : 0xf0eef0f4));
                c.drawRoundRect(cap, r, r, popupFrost);
            }
            if (accent != 0) {                       // Enter / action key: lightly tinted glass, like Honor's ACCENT
                if (accentPaint == null) accentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                accentPaint.setColor(accent);
                c.drawRoundRect(cap, r, r, accentPaint);
            }
            if (Universal.shaders() && c.isHardwareAccelerated()) {
                int saved = -1;
                try {
                    // one shader pass per key: SDF lens, compressed rim, dispersion, tilt-lit specular
                    if (shader == null) {
                        shader = new android.graphics.RuntimeShader(Universal.CAP);
                        glass.setShader(shader);
                        shader.setFloatUniform("dark", dark ? 1f : 0f);
                        shader.setFloatUniform("dp", dp);
                        shader.setFloatUniform("density", panel ? 2.4f : 1f);
                    }
                    updateTuning();
                    float width = cap.width(), height = cap.height();
                    if (shaderWidth != width || shaderHeight != height) {
                        shader.setFloatUniform("size", width, height);
                        shaderWidth = width;
                        shaderHeight = height;
                    }
                    if (shaderRadius != r) { shader.setFloatUniform("radius", r); shaderRadius = r; }
                    float x = Universal.lightX, y = Universal.lightY;
                    if (shaderLightX != x || shaderLightY != y) {
                        shader.setFloatUniform("light", x, y);
                        shaderLightX = x;
                        shaderLightY = y;
                    }
                    float amount = Math.min(1f, Math.max(press, Goo.pressOf(key)));
                    if (shaderPress != amount) { shader.setFloatUniform("press", amount); shaderPress = amount; }
                    RectF m = merged ? mergeRect : null;
                    if (mergeDirty) {
                        shader.setFloatUniform("merge", merged ? 1f : 0f);
                        if (merged) shader.setFloatUniform("rectB", m.left, m.top, m.right, m.bottom);
                        shader.setFloatUniform("radiusB", mergeRadius);
                        shader.setFloatUniform("k", mergeK);
                        mergeDirty = false;
                    }
                    saved = c.save();
                    c.translate(cap.left, cap.top);
                    if (m != null) {
                        // the fused drop reaches over the neighbour: draw the union (ancestors are unclipped)
                        float pad = mergeK;
                        c.drawRect(Math.min(0, m.left) - pad, Math.min(0, m.top) - pad,
                                Math.max(cap.width(), m.right) + pad, Math.max(cap.height(), m.bottom) + pad, glass);
                    } else {
                        c.drawRect(0, 0, cap.width(), cap.height(), glass);
                    }
                    c.restore();
                    Universal.failures = 0;                                  // "in a row": a good frame clears it
                    return;
                } catch (Throwable t) {
                    if (saved >= 0) try { c.restoreToCount(saved); } catch (Throwable ignored) {}
                    if (++Universal.failures >= 3) Universal.broken = true;  // this GPU can't run it: drawn glass from now on
                    L.e("glass shader disabled", t);
                }
            }
            updatePaints();
            c.drawRoundRect(cap, r, r, fill);
            c.drawRoundRect(cap, r, r, spec);
            if (press > 0.01f) {
                glow.setAlpha((int) (255 * press));
                c.drawRoundRect(cap, r, r, glow);
            }
            c.drawRoundRect(innerEdge, r - 1.5f * dp, r - 1.5f * dp, lip);
            c.drawRoundRect(outerEdge, r, r, rim);
            c.drawRoundRect(outerEdge, r, r, fringe);
        }

        @Override public boolean isStateful() { return true; }

        @Override protected boolean onStateChange(int[] state) {
            boolean p = false;
            for (int s : state) if (s == android.R.attr.state_pressed) p = true;
            if (p == pressed) return false;
            pressed = p;
            animate(p);
            return true;
        }

        private void animate(final boolean down) {
            if (Goo.owns(key)) return; // the finger-tracked spring owns scale: never fight it
            float amount = Prefs.i(key.getContext(), Prefs.JELLY) / 60f;
            if (amount == 0f) return;
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofFloat(press, down ? 1f : 0f);
            anim.setDuration(down ? 90 : 420);
            // Release overshoots below zero and settles: the cap wobbles back like a droplet
            anim.setInterpolator(down ? new PathInterpolator(0.2f, 0f, 0f, 1f)
                    : new PathInterpolator(0.34f, 1.56f, 0.64f, 1f));
            anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator a) {
                    if (Goo.recentlyTouched(key)) { a.cancel(); return; }   // the finger spring took over
                    press = (Float) a.getAnimatedValue();
                    float sq = press * amount;
                    key.setScaleX(1f + 0.06f * sq);
                    key.setScaleY(1f - 0.08f * sq);
                    invalidateSelf();
                }
            });
            anim.start();
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
