package com.liquidglass.kb;

import android.graphics.Rect;
import android.graphics.Point;
import android.graphics.RectF;
import android.view.Choreographer;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.TextView;

import java.util.WeakHashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Liquid-glass selection slider for tab bars (emoji categories, expression tabs), MagicOS
 * "follow indicator" style: ONE glass lens that glides to the selected item, stretching with
 * speed like a drop being dragged, squashing slightly, then settling with a little wobble.
 *
 * The lens is a glass shape on the bar view itself (a material on a parent renders behind its
 * children), so the icons stay on top. Gboard's own solid selection fill is hidden.
 */
final class Slider {
    interface Picker { View selected(ViewGroup track); }

    private static final int TAG_SLIDER = 0x6c6b0021;
    private static final WeakHashMap<ViewGroup, Boolean> universalCategories = new WeakHashMap<>();

    private final ViewGroup track;
    private final Picker picker;
    private final float inset;           // fraction trimmed from the item box (visual pill size)
    private final boolean circle;
    // springs (track coordinates)
    private float cx = Float.NaN, cy, w, h, vx, vw;
    private float tx, ty, tw, th;
    private boolean running;
    private long lastNs;
    private View lastSel;

    private Slider(ViewGroup track, Picker picker, float inset, boolean circle) {
        this.track = track;
        this.picker = picker;
        this.inset = inset;
        this.circle = circle;
    }

    static void attach(ViewGroup track, Picker picker, float inset, boolean circle) {
        Object o = track.getTag(TAG_SLIDER);
        if (o instanceof Slider) {
            ((Slider) o).check();
            return;
        }
        final Slider s = new Slider(track, picker, inset, circle);
        track.setTag(TAG_SLIDER, s);
        track.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                try { s.check(); } catch (Throwable t) { L.e("slider check", t); }
                return true;
            }
        });
        s.check();
    }

    /** True for text tabs (e.g. GIF categories) or wide search-query bars that must never get a circular lens/halo. */
    static boolean isTextOrWideItem(View v) {
        if (v == null) return false;
        int w = v.getWidth(), h = v.getHeight();
        if (w > 0 && h > 0 && w > h * 1.45f) return true;
        return hasVisibleText(v, 0);
    }

    private static boolean hasVisibleText(View v, int depth) {
        if (v == null || v.getVisibility() != View.VISIBLE || depth > 5) return false;
        if (v instanceof TextView) {
            CharSequence t = ((TextView) v).getText();
            return t != null && t.toString().trim().length() > 0;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                if (hasVisibleText(g.getChildAt(i), depth + 1)) return true;
            }
        }
        return false;
    }

    static void attachUniversalCategories(ViewGroup track) {
        if (universalCategories.containsKey(track)) return;
        universalCategories.put(track, Boolean.TRUE);
        UniversalCategories categories = new UniversalCategories(track);
        track.addOnAttachStateChangeListener(categories);
        if (track.isAttachedToWindow()) categories.onViewAttachedToWindow(track);
    }

    private static final class UniversalCategories implements ViewTreeObserver.OnPreDrawListener,
            ViewTreeObserver.OnWindowVisibilityChangeListener, View.OnAttachStateChangeListener {
        private final ViewGroup track;
        private final Rect visible = new Rect();
        private final Rect viewport = new Rect();
        private final Rect rootBounds = new Rect();
        private final Point rootOffset = new Point();
        private final IdentityHashMap<View, StockIndicator> indicators = new IdentityHashMap<>();
        private ViewTreeObserver observer;
        private int pass;
        private PulseHalo halo;

        UniversalCategories(ViewGroup track) {
            this.track = track;
        }

        @Override public void onViewAttachedToWindow(View v) {
            observer = v.getViewTreeObserver();
            observer.addOnPreDrawListener(this);
            observer.addOnWindowVisibilityChangeListener(this);
        }

        @Override public void onWindowVisibilityChanged(int visibility) {
            if (visibility != View.VISIBLE) clear();
        }

        @Override public void onViewDetachedFromWindow(View v) {
            if (observer != null && observer.isAlive()) {
                observer.removeOnPreDrawListener(this);
                observer.removeOnWindowVisibilityChangeListener(this);
            }
            observer = null;
            clear();
        }

        @Override public boolean onPreDraw() {
            try {
                if (!track.isShown() || track.getWindowVisibility() != View.VISIBLE || HonorGlass.available()
                        || !Prefs.b(track.getContext(), Prefs.GLASS_ON)) clear();
                else showSelection();
            } catch (Throwable t) { L.e("category halo", t); }
            return true;
        }

        private void clear() {
            pass++;
            prune();
            clearHalo();
        }

        private void clearHalo() {
            if (halo == null) return;
            halo.clearUniversal();
            halo = null;
        }

        private void prune() {
            Iterator<Map.Entry<View, StockIndicator>> entries = indicators.entrySet().iterator();
            while (entries.hasNext()) {
                Map.Entry<View, StockIndicator> entry = entries.next();
                StockIndicator stock = entry.getValue();
                if (stock.pass == pass) continue;
                View view = entry.getKey();
                if (view.getTransitionAlpha() == 0f) view.setTransitionAlpha(stock.alpha);
                entries.remove();
            }
        }

        private void showSelection() {
            pass++;
            View selected = null, activated = null, fallback = null;
            for (int i = 0; i < track.getChildCount(); i++) {
                View item = track.getChildAt(i);
                if (!(item instanceof ViewGroup)) continue;
                ViewGroup group = (ViewGroup) item;
                boolean category = CategoryRing.isItem(item);
                boolean stockVisible = false;
                for (int j = 0; j < group.getChildCount(); j++) {
                    View indicator = group.getChildAt(j);
                    if (!CategoryRing.is(indicator) && !"id_0x7f0b0274".equals(Glass.idName(indicator))) continue;
                    category = true;
                    StockIndicator stock = indicators.get(indicator);
                    if (stock == null) {
                        stock = new StockIndicator(indicator.getTransitionAlpha());
                        indicators.put(indicator, stock);
                    }
                    stock.pass = pass;
                    if (indicator.getTransitionAlpha() != 0f) {
                        stock.alpha = indicator.getTransitionAlpha();
                        indicator.setTransitionAlpha(0f);
                    }
                    stockVisible |= indicator.getVisibility() == View.VISIBLE && indicator.getAlpha() > 0f;
                }
                if (!category || item.getVisibility() != View.VISIBLE) continue;
                if (selected == null && item.isSelected()) selected = item;
                if (activated == null && item.isActivated()) activated = item;
                if (fallback == null && stockVisible) fallback = item;
            }
            prune();
            if (selected == null) selected = activated != null ? activated : fallback;
            if (selected == null || isTextOrWideItem(selected) || !selected.getGlobalVisibleRect(visible)
                    || !track.getGlobalVisibleRect(viewport)
                    || !track.getRootView().getGlobalVisibleRect(rootBounds, rootOffset)) {
                clearHalo();
                return;
            }
            halo = PulseHalo.showUniversal(halo, selected, viewport.left - rootOffset.x, viewport.right - rootOffset.x);
        }

        private static final class StockIndicator {
            float alpha;
            int pass;

            StockIndicator(float alpha) { this.alpha = alpha; }
        }
    }

    /** Selection or scroll moved? Retarget the lens. Cheap: a handful of children. */
    private void check() {
        boolean honor = HonorGlass.available();
        if (!track.isShown() || track.getWidth() == 0 || !Prefs.b(track.getContext(), Prefs.GLASS_ON)) {
            if (!honor) clearUniversal();
            return;
        }
        View sel = picker.selected(track);
        if (sel == null || (!honor && circle && isTextOrWideItem(sel))) {
            if (!honor) clearUniversal();
            return;
        }
        if (circle) {                                       // emoji categories: the chip itself glows
            if (honor) SelectGlow.select(sel); else universalChip(sel);
        }
        float bw = sel.getWidth(), bh = sel.getHeight();
        float iw = circle ? Math.min(bw, bh) * (1f - inset) : bw * (1f - inset);
        float ih = circle ? iw : bh * (1f - inset * 0.6f);
        float ncx = sel.getLeft() + sel.getTranslationX() + bw / 2f - track.getScrollX();
        float ncy = sel.getTop() + sel.getTranslationY() + bh / 2f - track.getScrollY();
        boolean moved = Math.abs(ncx - tx) > 0.5f || Math.abs(ncy - ty) > 0.5f || Math.abs(iw - tw) > 0.5f;
        if (!moved && !Float.isNaN(cx)) return;
        boolean newItem = sel != lastSel;
        lastSel = sel;
        tx = ncx; ty = ncy; tw = iw; th = ih;
        if (Float.isNaN(cx)) { // first time: appear in place
            cx = tx; cy = ty; w = tw; h = th;
            render();
            return;
        }
        if (newItem) Haptics.land(track.getContext());   // the slider's detent as it lands on a new item
        cy = ty; h = th;                                  // vertical follows instantly (single row)
        start();
    }

    private void start() {
        if (running) return;
        running = true;
        lastNs = 0;
        Perf.hold(700);
        Choreographer.getInstance().postFrameCallback(frame);
    }

    private final Choreographer.FrameCallback frame = new Choreographer.FrameCallback() {
        @Override public void doFrame(long ns) {
            try { frame(ns); } catch (Throwable t) { L.e("slider frame", t); running = false; }
        }
    };

    private long lastRenderNs;

    private void frame(long ns) {
        {
            float dt = lastNs == 0 ? 1f / 120f : Math.min(0.05f, (ns - lastNs) / 1e9f);
            lastNs = ns;
            float rem = dt;
            while (rem > 0) {
                float s = Math.min(0.004f, rem);
                // position: snappy with a small overshoot; width: softer, so it lags and stretches
                float ax = 420f * (tx - cx) - 2f * 0.62f * (float) Math.sqrt(420f) * vx;
                vx += ax * s;
                cx += vx * s;
                float aw = 300f * (tw - w) - 2f * 0.72f * (float) Math.sqrt(300f) * vw; // width: ~4% overshoot, not 16%
                vw += aw * s;
                w += vw * s;
                rem -= s;
            }
            boolean settled = Math.abs(tx - cx) < 0.3f && Math.abs(vx) < 4f && Math.abs(tw - w) < 0.3f && Math.abs(vw) < 4f;
            if (settled) {
                cx = tx; w = tw; vx = 0; vw = 0;
                render();
                running = false;
            } else {
                if (ns - lastRenderNs > 15_000_000L) { lastRenderNs = ns; render(); } // material rebuild <= ~60 Hz
                Choreographer.getInstance().postFrameCallback(frame);
            }
        }
    }

    private void render() {
        float dp = track.getResources().getDisplayMetrics().density;
        // liquid stretch: faster = longer and slightly thinner (volume-ish preserved)
        float speed = Math.min(1f, Math.abs(vx) / (1800f * dp / 2.6f));
        float sw = w * (1f + 0.55f * speed);
        float sh = h * (1f - 0.12f * speed);
        RectF r = new RectF(cx - sw / 2f, cy - sh / 2f, cx + sw / 2f, cy + sh / 2f);
        if (!HonorGlass.available()) { universalLens(r); return; }
        HonorGlass.apply(track, HonorGlass.Kind.CHOSEN, r, sh / 2f, Glass.dark(track.getContext()), 0, 0, -1);   // white glow, no ring
    }

    private GlassCaps.KeyDrawable lens;
    private View lit;

    /**
     * Other phones: the same gliding, stretching lens, drawn: one white-tinted glass pill behind the
     * category icons (the track's own background, which a scrolling track keeps fixed, like the
     * spring's coordinates). Gboard's own track background is never replaced.
     */
    private void universalLens(RectF r) {
        android.graphics.drawable.Drawable bg = track.getBackground();
        if (bg != null && bg != lens) return;
        boolean dark = Glass.dark(track.getContext());
        float dp = track.getResources().getDisplayMetrics().density;
        if (lens == null || lens.dark != dark || lens.dp != dp) {
            lens = GlassCaps.KeyDrawable.pill(track, dark, dp, r);
            lens.accent = dark ? 0x30ffffff : 0x40ffffff;
        } else lens.setPill(r);
        if (track.getBackground() != lens) track.setBackground(lens);
    }

    private void clearUniversal() {
        running = false;
        cx = Float.NaN;
        lastSel = null;
        if (lens != null && track.getBackground() == lens) track.setBackground(null);
        lens = null;
        if (lit != null && lit.getBackground() instanceof GlassCaps.KeyDrawable) {
            ((GlassCaps.KeyDrawable) lit.getBackground()).accent = 0;
            lit.getBackground().invalidateSelf();
        }
        lit = null;
    }

    /** Universal: the selected chip's own glass brightens a little (Honor's SelectGlow, drawn). */
    private void universalChip(View sel) {
        if (sel == lit) return;
        if (lit != null && lit.getBackground() instanceof GlassCaps.KeyDrawable) {
            ((GlassCaps.KeyDrawable) lit.getBackground()).accent = 0;
            lit.getBackground().invalidateSelf();
        }
        lit = sel;
        if (sel.getBackground() instanceof GlassCaps.KeyDrawable) {
            ((GlassCaps.KeyDrawable) sel.getBackground()).accent = Glass.dark(sel.getContext()) ? 0x26ffffff : 0x33ffffff;
            sel.getBackground().invalidateSelf();
        }
    }
}
