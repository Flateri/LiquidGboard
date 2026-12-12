package com.liquidglass.kb;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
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
        return findFirstText(v, depth) != null;
    }

    private static TextView findFirstText(View v, int depth) {
        if (v == null || v.getVisibility() != View.VISIBLE || depth > 5) return null;
        if (v instanceof TextView) {
            CharSequence t = ((TextView) v).getText();
            return t != null && t.toString().trim().length() > 0 ? (TextView) v : null;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                TextView found = findFirstText(g.getChildAt(i), depth + 1);
                if (found != null) return found;
            }
        }
        return null;
    }

    /** True for search boxes / active search query bars (must never get a category circle or underline). */
    private static boolean isSearchQueryView(View v, int depth) {
        if (v == null || depth > 3) return false;
        if (EmojiSearch.is(v) || v instanceof android.widget.EditText) return true;
        String cls = v.getClass().getName();
        if (cls.contains("Search")) return true;
        String id = Glass.idName(v);
        if (id != null) {
            String lid = id.toLowerCase(java.util.Locale.ROOT);
            if (lid.contains("search") || lid.contains("query")) return true;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View ch = g.getChildAt(i);
                if (ch.getVisibility() == View.VISIBLE && isSearchQueryView(ch, depth + 1)) return true;
            }
        }
        return false;
    }

    private static boolean isTextTab(View v) {
        return v != null && v.getVisibility() == View.VISIBLE && v.getWidth() > 0 && v.getHeight() > 0
                && !isSearchQueryView(v, 0) && findFirstText(v, 0) != null;
    }

    private static ViewGroup findGifCategoryRow(ViewGroup root, int depth) {
        if (root == null || root.getVisibility() != View.VISIBLE || depth > 2 || isSearchQueryView(root, 0)) return null;
        int textTabs = 0;
        for (int i = 0; i < root.getChildCount(); i++) {
            if (isTextTab(root.getChildAt(i))) textTabs++;
        }
        if (textTabs >= 2) return root;
        for (int i = 0; i < root.getChildCount(); i++) {
            View ch = root.getChildAt(i);
            if (ch instanceof ViewGroup && ch.getVisibility() == View.VISIBLE) {
                ViewGroup found = findGifCategoryRow((ViewGroup) ch, depth + 1);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static boolean isTabSelected(View v, int depth) {
        if (v == null || depth > 2) return false;
        if (v.isSelected() || v.isActivated()) return true;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View ch = g.getChildAt(i);
                if ((CategoryRing.is(ch) || "id_0x7f0b0274".equals(Glass.idName(ch)))
                        && ch.getVisibility() == View.VISIBLE && ch.getAlpha() > 0f) return true;
                if (isTabSelected(ch, depth + 1)) return true;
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
        private final IdentityHashMap<TextView, Integer> styledTabs = new IdentityHashMap<>();
        private ViewTreeObserver observer;
        private int pass;
        private PulseHalo halo;
        private TabUnderline underline;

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
            restoreTabAlphas();
            clearHalo();
            clearUnderline();
        }

        private void clearHalo() {
            if (halo == null) return;
            halo.clearUniversal();
            halo = null;
        }

        private void clearUnderline() {
            if (underline == null) return;
            underline.remove();
            underline = null;
        }

        private void restoreTabAlphas() {
            if (styledTabs.isEmpty()) return;
            for (TextView tv : styledTabs.keySet()) {
                if (tv.getAlpha() != 1f) tv.setAlpha(1f);
            }
            styledTabs.clear();
        }

        private void pruneTabAlphas() {
            if (styledTabs.isEmpty()) return;
            Iterator<Map.Entry<TextView, Integer>> it = styledTabs.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<TextView, Integer> e = it.next();
                if (e.getValue() == pass) continue;
                if (e.getKey().getAlpha() != 1f) e.getKey().setAlpha(1f);
                it.remove();
            }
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

        private boolean hideStockRings(View item) {
            boolean stockVisible = false;
            if (!(item instanceof ViewGroup)) return false;
            ViewGroup group = (ViewGroup) item;
            for (int j = 0; j < group.getChildCount(); j++) {
                View indicator = group.getChildAt(j);
                if (!CategoryRing.is(indicator) && !"id_0x7f0b0274".equals(Glass.idName(indicator))) continue;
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
            return stockVisible;
        }

        private void showSelection() {
            pass++;
            // Recommended GIF category text tabs: slim rounded underline bar + brighter selected text,
            // never on active search query bars (which have < 2 text tabs or search/query views).
            ViewGroup gifRow = findGifCategoryRow(track, 0);
            if (gifRow != null) {
                clearHalo();
                if (gifRow != track && universalCategories.containsKey(gifRow)) {
                    prune();
                    restoreTabAlphas();
                    clearUnderline();
                    return;
                }
                View selected = null;
                for (int i = 0; i < gifRow.getChildCount(); i++) {
                    View item = gifRow.getChildAt(i);
                    boolean stockVisible = hideStockRings(item);
                    if (!isTextTab(item)) continue;
                    if (selected == null && (stockVisible || isTabSelected(item, 0))) selected = item;
                }
                prune();
                for (int i = 0; i < gifRow.getChildCount(); i++) {
                    View item = gifRow.getChildAt(i);
                    if (!isTextTab(item)) continue;
                    TextView tv = findFirstText(item, 0);
                    if (tv == null) continue;
                    float wantAlpha = selected == null || item == selected ? 1.0f : 0.62f;
                    if (Math.abs(tv.getAlpha() - wantAlpha) > 0.01f) tv.setAlpha(wantAlpha);
                    styledTabs.put(tv, pass);
                }
                pruneTabAlphas();
                if (selected == null || !selected.getGlobalVisibleRect(visible)
                        || !gifRow.getGlobalVisibleRect(viewport)
                        || !gifRow.getRootView().getGlobalVisibleRect(rootBounds, rootOffset)) {
                    clearUnderline();
                    return;
                }
                underline = TabUnderline.show(underline, selected,
                        viewport.left - rootOffset.x, viewport.right - rootOffset.x,
                        viewport.bottom - rootOffset.y);
                return;
            }
            restoreTabAlphas();
            clearUnderline();
            View selected = null, activated = null, fallback = null;
            for (int i = 0; i < track.getChildCount(); i++) {
                View item = track.getChildAt(i);
                if (!(item instanceof ViewGroup)) continue;
                boolean category = CategoryRing.isItem(item);
                boolean stockVisible = hideStockRings(item);
                if (!category && stockVisible) category = true;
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

    /** Slim, rounded, softly glowing horizontal underline bar beneath the selected GIF category tab. */
    private static final class TabUnderline extends Drawable {
        private final View host;
        private final Paint glowOuter = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glowInner = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint core = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bar = new RectF();
        private final RectF tmp = new RectF();
        private final int[] hostAt = new int[2], tabAt = new int[2], textAt = new int[2];
        private int clipLeft, clipRight;
        private float dp;
        private boolean dark;
        private boolean attached;

        private TabUnderline(View host) {
            this.host = host;
            this.dp = host.getResources().getDisplayMetrics().density;
        }

        static TabUnderline show(TabUnderline current, View sel, int left, int right, int viewBottom) {
            View host = sel.getRootView();
            if (current == null || current.host != host) {
                if (current != null) current.remove();
                current = new TabUnderline(host);
                host.getOverlay().add(current);
                current.attached = true;
            } else if (!current.attached) {
                host.getOverlay().add(current);
                current.attached = true;
            }
            current.update(sel, left, right, viewBottom);
            return current;
        }

        private void update(View sel, int left, int right, int viewBottom) {
            float density = sel.getResources().getDisplayMetrics().density;
            boolean isDark = Glass.dark(sel.getContext());
            boolean styleChanged = density != dp || isDark != dark;
            dp = density;
            dark = isDark;
            if (styleChanged || core.getColor() == 0) {
                glowOuter.setColor(dark ? 0x36ffffff : 0x22000000);
                glowInner.setColor(dark ? 0x58ffffff : 0x34000000);
                core.setColor(dark ? 0xecffffff : 0xcc181b22);
            }
            host.getLocationInWindow(hostAt);
            sel.getLocationInWindow(tabAt);
            float selLeft = tabAt[0] - hostAt[0];
            float selBottom = tabAt[1] - hostAt[1] + sel.getHeight();
            float cx = selLeft + sel.getWidth() / 2f;
            float barH = 2.75f * dp;
            float barW = Math.max(18f * dp, sel.getWidth() * 0.55f);
            float barTop = selBottom - barH - 2.5f * dp;
            TextView tv = findFirstText(sel, 0);
            if (tv != null && tv.getWidth() > 0 && tv.getText() != null) {
                tv.getLocationInWindow(textAt);
                float tvLeft = textAt[0] - hostAt[0];
                float contentLeft = tvLeft + tv.getTotalPaddingLeft();
                float contentRight = tvLeft + tv.getWidth() - tv.getTotalPaddingRight();
                if (contentRight > contentLeft) cx = (contentLeft + contentRight) / 2f;
                float textW = tv.getPaint().measureText(tv.getText(), 0, tv.getText().length());
                float maxW = Math.max(18f * dp, sel.getWidth() - 10f * dp);
                float minW = Math.min(maxW, 22f * dp);
                barW = Math.max(minW, Math.min(textW * 0.88f, maxW));
                if (tv.getLayout() != null && tv.getLayout().getLineCount() > 0) {
                    float textBottom = textAt[1] - hostAt[1] + tv.getTotalPaddingTop() + tv.getLayout().getLineBottom(0);
                    float underText = textBottom + 2.5f * dp;
                    float nearBottom = selBottom - barH - 2f * dp;
                    barTop = Math.min(nearBottom, Math.max(underText, selBottom - barH - 5f * dp));
                }
            }
            if (viewBottom > 0 && barTop + barH > viewBottom - 1f * dp) {
                barTop = viewBottom - barH - 1f * dp;
            }
            float l = cx - barW / 2f, r = cx + barW / 2f, b = barTop + barH;
            if (!styleChanged && clipLeft == left && clipRight == right
                    && Math.abs(bar.left - l) < 0.5f && Math.abs(bar.top - barTop) < 0.5f
                    && Math.abs(bar.right - r) < 0.5f && Math.abs(bar.bottom - b) < 0.5f) {
                return;
            }
            invalidateSelf();
            clipLeft = left;
            clipRight = right;
            bar.set(l, barTop, r, b);
            float padX = 2.5f * dp, padY = 2.5f * dp;
            setBounds((int) Math.floor(l - padX), (int) Math.floor(barTop - padY),
                    (int) Math.ceil(r + padX), (int) Math.ceil(b + padY));
            invalidateSelf();
        }

        void remove() {
            attached = false;
            try { host.getOverlay().remove(this); } catch (Throwable ignored) {}
        }

        @Override public void draw(Canvas c) {
            if (bar.isEmpty()) return;
            int saved = c.save();
            c.clipRect(clipLeft, getBounds().top, clipRight, getBounds().bottom);
            float r = bar.height() / 2f;
            tmp.set(bar.left - 1.5f * dp, bar.top - 1.2f * dp, bar.right + 1.5f * dp, bar.bottom + 1.2f * dp);
            c.drawRoundRect(tmp, tmp.height() / 2f, tmp.height() / 2f, glowOuter);
            tmp.set(bar.left - 0.6f * dp, bar.top - 0.5f * dp, bar.right + 0.6f * dp, bar.bottom + 0.5f * dp);
            c.drawRoundRect(tmp, tmp.height() / 2f, tmp.height() / 2f, glowInner);
            c.drawRoundRect(bar, r, r, core);
            c.restoreToCount(saved);
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter colorFilter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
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
