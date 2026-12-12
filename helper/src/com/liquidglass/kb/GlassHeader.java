package com.liquidglass.kb;

import static com.liquidglass.kb.Glass.TAG_DONE;
import static com.liquidglass.kb.Glass.TAG_POPUP_ROOT;
import static com.liquidglass.kb.Glass.TAG_SIG;
import static com.liquidglass.kb.Glass.aiSeen;
import static com.liquidglass.kb.Glass.dark;
import static com.liquidglass.kb.Glass.findById;
import static com.liquidglass.kb.Glass.generation;
import static com.liquidglass.kb.Glass.idName;
import static com.liquidglass.kb.Glass.isInInputView;
import static com.liquidglass.kb.Glass.roots;
import static com.liquidglass.kb.Glass.styled;
import static com.liquidglass.kb.GlassCandidates.isCandidate;
import static com.liquidglass.kb.GlassCaps.KeyDrawable;
import static com.liquidglass.kb.GlassCaps.Probe;
import static com.liquidglass.kb.GlassLabels.firstText;
import static com.liquidglass.kb.GlassLabels.labelColor;
import static com.liquidglass.kb.GlassSkin.collectAll;
import static com.liquidglass.kb.GlassSkin.collectKeys;
import static com.liquidglass.kb.GlassSkin.dn;
import static com.liquidglass.kb.GlassSkin.fills;
import static com.liquidglass.kb.GlassSkin.hasShape;
import static com.liquidglass.kb.GlassSkin.stripBackgrounds;
import static com.liquidglass.kb.GlassStyle.TAG_CAP;
import static com.liquidglass.kb.GlassStyle.TAG_CAP_R;
import static com.liquidglass.kb.GlassStyle.headerDrop;
import static com.liquidglass.kb.GlassStyle.shiftContent;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.WeakHashMap;
import java.util.HashSet;

final class GlassHeader {
    private GlassHeader() {}

    private static WeakReference<View> rambler;

    /** Gboard's Rambler widget (own window with the ✕ / ✓ keys): glass its keys, drive the AI glow. */
    static void ramblerWidget(final View w) {
        try {
            rambler = new WeakReference<>(w);
            // before its very first frame: no flash of Gboard's own Rambler UI
            w.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    if (w.getWidth() == 0) return true;
                    w.getViewTreeObserver().removeOnPreDrawListener(this);
                    try { ramblerPass(w); } catch (Throwable t) { L.e("rambler pass", t); }
                    return true;
                }
            });
            android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper()); // runs even after detach
            h.post(new Runnable() { @Override public void run() { try { ramblerPass(w); } catch (Throwable t) { L.e("rambler pass", t); } } });
            h.postDelayed(new Runnable() { @Override public void run() { try { ramblerPass(w); } catch (Throwable t) { L.e("rambler pass", t); } } }, 250);
        } catch (Throwable t) {
            L.e("rambler hook", t);
        }
    }

    static boolean ramblerShowing() {
        View w = rambler != null ? rambler.get() : null;
        return w != null && w.isAttachedToWindow() && w.isShown() && w.getWidth() > 0;
    }

    private static int ramblerDumps;

    static void aiDiag(View root) {
        try { dumpForRambler(root.getRootView()); } catch (Throwable ignored) {}
    }

    /** Diagnostics (twice): every view with a fill or an animation-like class while Rambler is up. */
    private static void dumpForRambler(View top) {
        if (ramblerDumps >= 2) return;
        ramblerDumps++;
        ArrayList<View> all = new ArrayList<>();
        if (top instanceof ViewGroup) collectAll((ViewGroup) top, all);
        L.d("---- rambler dump " + ramblerDumps + " (" + all.size() + " views) ----");
        int n = 0;
        for (View v : all) {
            String cls = v.getClass().getName();
            Drawable bg = v.getBackground(), fg = v.getForeground();
            boolean anim = cls.matches("(?i).*(rambler|glow|aurora|gradient|shimmer|anim|lottie|wave|orb|spark|light|nga|jetson|voice|dictation).*");
            if (bg == null && fg == null && !anim) continue;
            if (n++ > 80) break;
            int[] l = new int[2];
            v.getLocationInWindow(l);
            L.d("rd " + cls.substring(cls.lastIndexOf('.') + 1) + " id=" + idName(v) + " at " + l[0] + "," + l[1] + " " + v.getWidth() + "x" + v.getHeight()
                    + " vis=" + v.getVisibility() + " a=" + v.getAlpha()
                    + " bg=" + (bg == null ? "-" : bg.getClass().getSimpleName()) + " fg=" + (fg == null ? "-" : fg.getClass().getSimpleName()));
        }
    }

    private static void ramblerPass(View w) {
        boolean on = ramblerShowing();
        L.d("rambler widget shown=" + on + " inInputView=" + isInInputView(w) + " root=" + w.getRootView().getClass().getSimpleName());
        if (on) dumpForRambler(w.getRootView());
        if (on && Prefs.b(w.getContext(), Prefs.GLASS_ON) && w instanceof ViewGroup) {
            ArrayList<View> ks = new ArrayList<>();
            collectKeys((ViewGroup) w, ks);
            boolean honor = HonorGlass.available(), dark = dark(w.getContext());
            float dp = w.getResources().getDisplayMetrics().density;
            View right = null;
            for (View k : ks) if (right == null || k.getX() > right.getX()) right = k;
            for (View k : ks) {
                if (k.getWidth() == 0) continue;
                if (!honor && (isCandidate(k) || (inHeader(k) && wideHeaderKey(k)))) continue;
                stripBackgrounds(k);
                float d = Math.min(k.getWidth(), k.getHeight()) - 6 * dp;
                RectF cap = new RectF((k.getWidth() - d) / 2f, (k.getHeight() - d) / 2f, (k.getWidth() + d) / 2f, (k.getHeight() + d) / 2f);
                if (honor) {
                    HonorGlass.apply(k, k == right ? HonorGlass.Kind.ACCENT : HonorGlass.Kind.KEY, cap, d / 2f, dark, 0, 0, -1);
                    k.setTag(TAG_CAP, cap);
                    k.setTag(TAG_CAP_R, d / 2f);
                    k.setBackground(new Probe(k, cap, d / 2f));
                } else {
                    Drawable bg = k.getBackground();
                    if (!(bg instanceof KeyDrawable) || ((KeyDrawable) bg).dark != dark) {
                        k.setBackground(new KeyDrawable(k, dark, dp));
                    }
                    GlassStyle.styleUniversalLabels(k, dark);
                }
            }
        }
        // glow on the keyboard body
        for (WeakReference<View> r : roots) {
            View root = r.get();
            if (root == null || !root.isAttachedToWindow()) continue;
            Object slab = root.getTag(TAG_SIG + 1);
            if (slab instanceof Rect && !((Rect) slab).isEmpty()) AiGlow.update(root, (Rect) slab, on || aiSeen || Mic.listening());
        }
    }

    static final HashSet<String> loggedFills = new HashSet<>();
    /** Header keys whose Gboard circle was replaced by accent circle glass (styleKey leaves them be). */
    static final WeakHashMap<View, Boolean> accentKeys = new WeakHashMap<>();

    /**
     * Rambler mode swaps the header keys' icons; the confirm key paints its own filled circle that
     * covers the glass. Drop painted shape fills inside header keys and give that key accent glass.
     */
    private static WeakReference<View> headerRef;

    /** Gboard's suggestion / toolbar row of the main keyboard (last glass pass), or null. */
    static View headerView() {
        return headerRef != null ? headerRef.get() : null;
    }

    static void headerFills(View root, boolean dark, float dp) {
        View hdr = findById(root, "keyboard_header_view_holder");
        if (hdr != null && root.getTag(TAG_POPUP_ROOT) == null) headerRef = new WeakReference<>(hdr);
        if (!(hdr instanceof ViewGroup)) return;
        headerPills(hdr, root.getWidth(), dark, dp, false);
        ArrayList<View> ks = new ArrayList<>();
        collectKeys((ViewGroup) hdr, ks);
        for (View k : ks) {
            if (k.getWidth() == 0) continue;
            StringBuilder desc = loggedFills.size() < 40 ? new StringBuilder(idName(k)).append(" bg=").append(dn(k.getBackground())) : null;
            boolean filled = fills(k, k, desc);
            if (desc != null && loggedFills.add(desc.toString())) L.d("header key " + desc + (filled ? " -> accent glass" : ""));
            // the mic / Rambler confirm key: Gboard's filled circle becomes accent circle glass
            if ((filled || accentKeys.containsKey(k)) && "key_pos_header_power_key".equals(idName(k)) && HonorGlass.available()) {
                accentKeys.put(k, Boolean.TRUE);
                String sig = "accent:" + k.getWidth() + "x" + k.getHeight() + ":" + dark + ":" + generation;
                if (sig.equals(styled.get(k)) && k.getBackground() instanceof Probe) continue;
                styled.put(k, sig);
                float d = Math.min(k.getWidth(), k.getHeight()) - 10 * dp;
                float drop = headerDrop(dp);
                RectF cap = new RectF((k.getWidth() - d) / 2f, (k.getHeight() - d) / 2f + drop, (k.getWidth() + d) / 2f, (k.getHeight() + d) / 2f + drop);
                shiftContent(k, drop);
                HonorGlass.apply(k, HonorGlass.Kind.ACCENT, cap, d / 2f, dark, 0, 0, -1);
                k.setTag(TAG_CAP, cap);
                k.setTag(TAG_CAP_R, d / 2f);
                k.setBackground(new Probe(k, cap, d / 2f));
            } else if (!HonorGlass.available() && "key_pos_header_power_key".equals(idName(k))) {
                if (filled) accentKeys.put(k, Boolean.TRUE);
            }
        }
    }

    private static final WeakHashMap<View, String> pillDone = new WeakHashMap<>();

    /**
     * Gboard's chips in the top row (proactive suggestions after Rambler: close, undo, clipboard
     * "Screenshot" chip...) paint their own solid pills. Turn every such pill into a glass pill; inside
     * an already glassed key just drop the paint.
     */
    static boolean hideSpaceLabel;

    /** Reconcile panel and header text without filtering grid artwork or clipboard thumbnails. */
    static void styleUniversalLabels(View v, int color) {
        if (v.getVisibility() != View.VISIBLE) return;
        String cls = v.getClass().getName();
        if (cls.endsWith("SoftKeyView")) return;
        if (v instanceof TextView || CategoryRing.isItem(v) || (cls.contains("AccessPoint")
                && !(cls.endsWith("AccessPointsBar") || cls.endsWith("AccessPointsPanel")))) {
            GlassLabels.paintUniversal(v, color);
            return;
        }
        if (!(v instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) v;
        for (int i = 0; i < group.getChildCount(); i++) styleUniversalLabels(group.getChildAt(i), color);
    }

    /** Space bar without "English": the language name's text goes invisible (keeps its layout). */
    static void hideLabel(View k, boolean hide) {
        if (!(k instanceof ViewGroup)) return;
        if (!hide && k.getTag(TAG_DONE + 14) == null) return;
        ArrayList<View> all = new ArrayList<>();
        collectAll((ViewGroup) k, all);
        float alpha = hide ? 0f : 1f;
        for (View v : all) if (v instanceof TextView && v.getAlpha() != alpha) v.setAlpha(alpha);
        k.setTag(TAG_DONE + 14, hide ? Boolean.TRUE : null);
    }

    /**
     * A chip's visible pill: what is actually drawn inside it (text, icons, the thumbnail) plus
     * padding. Measured from the drawn leaves, transforms included, skipping anything invisible or
     * fully transparent: Gboard animates chips in, and the direct children's boxes caught the
     * animation half way (glass round the ✕ only, or ✕ + thumbnail without the text).
     */
    /** A header pill's glass re-hugs its content (chip resized, new text, ✕ laid out later). */
    static void rehugPill(View v, boolean dark, float dp) {
        if (!HonorGlass.available()) {
            if (v.getBackground() instanceof KeyDrawable && pillDone.containsKey(v))
                ((KeyDrawable) v.getBackground()).setPill(pillShape(v, dp));
            return;
        }
        if (!pillDone.containsKey(v)) return;
        String sig = v.getWidth() + "x" + v.getHeight() + dark + generation + pillShape(v, dp).toShortString();
        if (sig.equals(pillDone.get(v))) return;
        RectF r = pillShape(v, dp);
        HonorGlass.apply(v, HonorGlass.Kind.KEY, r, r.height() / 2f, dark, 0, 0, -1);
        v.setTag(TAG_CAP, r);
        v.setTag(TAG_CAP_R, r.height() / 2f);
        v.setBackground(new Probe(v, r, r.height() / 2f));
        pillDone.put(v, sig);
    }

    /** A header pill's glass shape: its content's hug, the emoji search box's matched to the round buttons. */
    private static RectF pillShape(View v, float dp) {
        RectF r = pillRect(v, dp);
        if (EmojiSearch.is(v)) EmojiSearch.fit(v, r);
        return r;
    }

    private static RectF pillRect(View v, float dp) {
        RectF full = new RectF(0, 0, v.getWidth(), v.getHeight());
        if (!(v instanceof ViewGroup) || ((ViewGroup) v).getChildCount() == 0) return full;
        RectF u = new RectF();
        leafUnion((ViewGroup) v, 0f, 0f, u, 0);
        if (u.isEmpty()) return full;
        RectF r = new RectF(u.left - 8 * dp, u.top - 4 * dp, u.right + 8 * dp, u.bottom + 4 * dp);
        float minH = 30 * dp;
        if (r.height() < minH) { float cy = r.centerY(); r.top = cy - minH / 2f; r.bottom = cy + minH / 2f; }
        r.intersect(full);
        return r;
    }

    private static void leafUnion(ViewGroup g, float ox, float oy, RectF u, int depth) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (ch.getVisibility() != View.VISIBLE || ch.getWidth() == 0 || ch.getHeight() == 0 || ch.getAlpha() < 0.05f) continue;
            RectF b = new RectF(0, 0, ch.getWidth(), ch.getHeight());
            ch.getMatrix().mapRect(b);
            b.offset(ch.getLeft() + ox, ch.getTop() + oy);
            boolean leaf = ch instanceof TextView || ch instanceof android.widget.ImageView || ch.getClass().getName().endsWith("CardView")
                    || !(ch instanceof ViewGroup) || ((ViewGroup) ch).getChildCount() == 0 || depth > 6;
            if (leaf) {
                if (ch instanceof TextView) {          // the text's own width, not the stretched view
                    TextView t = (TextView) ch;
                    CharSequence tx = t.getText();
                    if (tx == null || tx.length() == 0) tx = t.getHint();   // a hint shows too (emoji "Search")
                    if (tx == null || tx.length() == 0) continue;
                    float w = t.getPaint().measureText(tx, 0, tx.length()) + t.getTotalPaddingLeft() + t.getTotalPaddingRight();
                    if (w < b.width()) {
                        int grav = t.getGravity() & android.view.Gravity.HORIZONTAL_GRAVITY_MASK;
                        if (grav == android.view.Gravity.CENTER_HORIZONTAL) b.inset((b.width() - w) / 2f, 0);
                        else if (grav == android.view.Gravity.RIGHT || grav == android.view.Gravity.END) b.left = b.right - w;
                        else b.right = b.left + w;
                    }
                }
                if (!(ch instanceof TextView) && !(ch instanceof android.widget.ImageView) && !ch.getClass().getName().endsWith("CardView")
                        && ch.getBackground() == null && ch.getForeground() == null) continue;   // an empty spacer / focus ring
                if (u.isEmpty()) u.set(b); else u.union(b);
            } else {
                leafUnion((ViewGroup) ch, b.left, b.top, u, depth + 1);
            }
        }
    }

    /** A header key much wider than tall that isn't a suggestion: a row of chips, not an icon button. */
    static boolean wideHeaderKey(View k) {
        // toolbar icon keys are ~1.4x as wide as tall (186x131): never a chip row
        return k.getWidth() > k.getHeight() * 2.2f && !isCandidate(k) && !k.getClass().getName().contains("AccessPoint");
    }

    /**
     * Text and icons on a glassed chip take the keyboard's label colour: Gboard's dark grey was made
     * for its own white chip and vanished on the glass. Photos (the screenshot thumbnail) stay as is.
     */
    private static void paintChip(View v, int col) {
        if (v.getClass().getName().endsWith("CardView")) return;
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            if (t.getCurrentTextColor() != col) t.setTextColor(col);
        } else if (v instanceof android.widget.ImageView) {
            android.widget.ImageView iv = (android.widget.ImageView) v;
            Drawable d = iv.getDrawable();
            boolean icon = d instanceof android.graphics.drawable.VectorDrawable
                    || d instanceof android.graphics.drawable.DrawableWrapper && ((android.graphics.drawable.DrawableWrapper) d).getDrawable() instanceof android.graphics.drawable.VectorDrawable;
            if (icon) {
                android.content.res.ColorStateList want = android.content.res.ColorStateList.valueOf(col);
                if (iv.getImageTintList() == null || iv.getImageTintList().getDefaultColor() != col) iv.setImageTintList(want);
            }
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) paintChip(g.getChildAt(i), col);
        }
    }

    private static long headerTickAt;
    private static String headerShape;
    private static int headerDumps;

    /** Every ~150 ms while drawing: Gboard swaps header chips in without a layout pass we hear about. */
    static void headerTick(View root) {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - headerTickAt < 150) return;
        if (!HonorGlass.available()) {
            headerTickAt = now;
            View header = headerView();
            if (header != null && header.isAttachedToWindow() && header.getRootView() == root.getRootView()) {
                float dp = root.getResources().getDisplayMetrics().density;
                headerPills(header, root.getWidth(), dark(root.getContext()), dp, false);
            }
            return;
        }
        headerTickAt = now;
        if (!sideDone.isEmpty()) {
            int sc = labelColor(root.getContext());
            if (sc != 0) for (View b : sideDone.keySet()) paintSide(b, sc);
        }
        View hdr = headerView();
        if (hdr == null || !hdr.isAttachedToWindow() || hdr.getRootView() != root.getRootView()) return;
        float dp = root.getResources().getDisplayMetrics().density;
        headerPills(hdr, root.getWidth(), dark(root.getContext()), dp, false);
        int col = labelColor(root.getContext());
        if (col != 0) for (View p : pillDone.keySet())
            if (p != null && p.isAttachedToWindow() && p.getBackground() instanceof Probe) paintChip(p, col);
        if (headerDumps < 30) {
            StringBuilder b = new StringBuilder();
            shapeOf(hdr, b, 0);
            String s = b.toString();
            if (!s.equals(headerShape)) {
                boolean first = headerShape == null;
                headerShape = s;
                if (!first) { headerDumps++; L.d("---- header changed ----"); hdump(hdr, 0, 0, 0); }
            }
        }
    }

    private static void hdump(View v, int depth, int ox, int oy) {
        if (depth > 7 || v.getVisibility() == View.GONE) return;
        int x = ox + v.getLeft(), y = oy + v.getTop();
        if (depth > 0) {
            StringBuilder b = new StringBuilder("hd ");
            for (int i = 1; i < depth; i++) b.append("  ");
            Drawable bg = v.getBackground();
            b.append(v.getClass().getSimpleName()).append(' ').append(x).append(',').append(y).append(' ')
                    .append(v.getWidth()).append('x').append(v.getHeight())
                    .append(v.getVisibility() == View.VISIBLE ? "" : " INVIS").append(v.getAlpha() < 1f ? String.format(" a=%.2f", v.getAlpha()) : "")
                    .append(v.getScaleX() != 1f ? String.format(" sx=%.2f", v.getScaleX()) : "")
                    .append(v.getTranslationX() != 0f ? String.format(" tx=%.0f", v.getTranslationX()) : "")
                    .append(" bg=").append(bg == null ? "-" : bg instanceof Probe ? "GLASS" : dn(bg));
            if (bg instanceof Probe && v.getTag(TAG_CAP) instanceof RectF) b.append(" cap=").append(((RectF) v.getTag(TAG_CAP)).toShortString());
            L.d(b.toString());
        }
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) hdump(((ViewGroup) v).getChildAt(i), depth + 1, depth == 0 ? 0 : x, depth == 0 ? 0 : y);
    }

    private static void shapeOf(View v, StringBuilder b, int depth) {
        if (v.getVisibility() != View.VISIBLE || depth > 8) return;
        b.append(v.getClass().getSimpleName()).append(v.getWidth() / 20).append(',');
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) shapeOf(((ViewGroup) v).getChildAt(i), b, depth + 1);
    }

    private static final int TAG_CHIP_SHIFT = 0x6c6b005e;

    /** True when {@code v} sits inside the expression header's middle category / search-query container. */
    private static boolean inExpressionMiddle(View v) {
        for (Object p = v.getParent(); p instanceof View; p = ((View) p).getParent()) {
            String vid = idName((View) p);
            if ("keyboard_expression_header_middle_element_container".equals(vid) || "id_0x7f0b02a9".equals(vid)) return true;
            if (((View) p).getTag(TAG_DONE) != null) return false;
        }
        return false;
    }

    /**
     * Vertically center header suggestion/clipboard chips inside {@code keyboard_header_view_holder}
     * with top clearance below the slab's rounded top edge so neither icon nor text clips.
     */
    private static void centerHeaderChip(View v, float dp) {
        if (v == null || EmojiSearch.is(v) || v.getHeight() <= 0) return;
        View hdr = headerView();
        if (hdr == null || hdr.getHeight() <= 0) return;
        float topInHdr = 0f;
        boolean inHdr = false;
        for (View cur = v; cur != null; ) {
            if (cur == hdr) { inHdr = true; break; }
            topInHdr += cur.getTop();
            if (cur != v) topInHdr += cur.getTranslationY();
            Object p = cur.getParent();
            cur = p instanceof View ? (View) p : null;
        }
        if (!inHdr) return;
        int hdrH = hdr.getHeight();
        int vH = v.getHeight();
        float minTop = Math.min(5f * dp, Math.max(0f, (hdrH - vH) / 2f));
        float desiredTop = (hdrH - vH) / 2f + headerDrop(dp) * 0.5f;
        float maxTop = Math.max(0f, hdrH - vH - 1f * dp);
        float clampedTop = Math.max(minTop, Math.min(desiredTop, maxTop));
        float dy = clampedTop - topInHdr;
        float parentSlackDown = v.getParent() instanceof View
                ? Math.max(0f, ((View) v.getParent()).getHeight() - v.getBottom()) : 0f;
        float parentSlackUp = Math.max(0f, v.getTop());
        float shift = Math.max(-parentSlackUp, Math.min(parentSlackDown, dy));
        if (shift > 0.5f) {
            if (Math.abs(v.getTranslationY() - shift) > 0.5f) v.setTranslationY(shift);
            v.setTag(TAG_CHIP_SHIFT, Boolean.TRUE);
        } else if (v.getTag(TAG_CHIP_SHIFT) != null) {
            if (Math.abs(v.getTranslationY()) > 0.5f) v.setTranslationY(0f);
            v.setTag(TAG_CHIP_SHIFT, null);
        }
        // If the chip fills its parent and sits near the top of the header, center its inner leaves.
        if (parentSlackDown < 1f * dp && topInHdr + Math.max(0f, shift) < 4.5f * dp && v instanceof ViewGroup) {
            RectF raw = new RectF();
            rawLeafUnion((ViewGroup) v, 0f, 0f, raw, 0);
            if (!raw.isEmpty()) {
                float needTop = 4.5f * dp - (topInHdr + Math.max(0f, shift));
                float wantChildDy = Math.max(needTop - raw.top, (vH - raw.height()) / 2f - raw.top);
                float maxChildDy = Math.max(0f, vH - raw.bottom - 2f * dp);
                float childDy = Math.max(0f, Math.min(wantChildDy, maxChildDy));
                if (childDy > 0.5f) shiftContent(v, childDy);
            }
        }
    }

    /** Untranslated leaf bounds inside {@code g}, used to compute idempotent child centering. */
    private static void rawLeafUnion(ViewGroup g, float ox, float oy, RectF u, int depth) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (ch.getVisibility() != View.VISIBLE || ch.getWidth() == 0 || ch.getHeight() == 0 || ch.getAlpha() < 0.05f) continue;
            float l = ch.getLeft() + ox, t = ch.getTop() + oy;
            boolean leaf = ch instanceof TextView || ch instanceof android.widget.ImageView || ch.getClass().getName().endsWith("CardView")
                    || !(ch instanceof ViewGroup) || ((ViewGroup) ch).getChildCount() == 0 || depth > 6;
            if (leaf) {
                if (ch instanceof TextView) {
                    TextView tv = (TextView) ch;
                    CharSequence tx = tv.getText();
                    if (tx == null || tx.length() == 0) tx = tv.getHint();
                    if (tx == null || tx.length() == 0) continue;
                }
                if (!(ch instanceof TextView) && !(ch instanceof android.widget.ImageView) && !ch.getClass().getName().endsWith("CardView")
                        && ch.getBackground() == null && ch.getForeground() == null) continue;
                RectF b = new RectF(l, t, l + ch.getWidth(), t + ch.getHeight());
                if (u.isEmpty()) u.set(b); else u.union(b);
            } else {
                rawLeafUnion((ViewGroup) ch, l, t, u, depth + 1);
            }
        }
    }

    private static void headerPills(View v, int rootW, boolean dark, float dp, boolean insideGlass) {
        if (v.getVisibility() != View.VISIBLE || v.getWidth() == 0 || v.getHeight() == 0) return;
        String cls = v.getClass().getName();
        if (cls.contains("AccessPoint") || cls.contains("CandidatesHolder")) return; // toolbar icons & candidates stay bare
        if (cls.endsWith("CardView") || v instanceof android.widget.ImageView) return; // thumbnails clip to their card
        Drawable bg = v.getBackground();
        boolean softKey = cls.endsWith("SoftKeyView");
        boolean chipRow = softKey && wideHeaderKey(v);
        boolean searchBox = EmojiSearch.is(v);
        boolean exprTextChip = !HonorGlass.available() && !searchBox && inExpressionMiddle(v) && Slider.isTextOrWideItem(v);
        if (exprTextChip) {
            // GIF text category tabs ("Abraços", "Tá bom") and active GIF search query text: no bubble behind/over text.
            if (bg != null && !(bg instanceof Probe)) v.setBackground(null);
            pillDone.remove(v);
            insideGlass = true;
        } else if (chipRow) {
            // container of chips: its own paint goes, the chips inside become glass pills
            if (bg != null && !(bg instanceof Probe) && !(bg instanceof KeyDrawable)) v.setBackground(null);
        } else if (bg instanceof Probe && (v.getTag(TAG_CAP) != null || !softKey) || bg instanceof KeyDrawable || accentKeys.containsKey(v) || softKey) {
            // already glass, or a key that styleKey glasses right after this pass: never a second
            // glass inside it (was: circle glass inside the ✨ / mic key's square on the first pass)
            insideGlass = true;
        } else if (hasShape(bg) && v.getHeight() >= 24 * dp && v.getHeight() <= 64 * dp && v.getWidth() <= rootW * 0.8f) {
            String desc = cls.substring(cls.lastIndexOf('.') + 1) + " " + idName(v) + " " + v.getWidth() + "x" + v.getHeight() + " bg=" + dn(bg);
            if (loggedFills.size() < 60 && loggedFills.add(desc)) L.d("header pill " + desc + (insideGlass ? " (paint dropped)" : " -> glass"));
            v.setBackground(null);
            if (!insideGlass && HonorGlass.available()) {
                centerHeaderChip(v, dp);
                RectF r = pillShape(v, dp);
                HonorGlass.apply(v, HonorGlass.Kind.KEY, r, r.height() / 2f, dark, 0, 0, -1);
                v.setTag(TAG_CAP, r);
                v.setTag(TAG_CAP_R, r.height() / 2f);
                v.setBackground(new Probe(v, r, r.height() / 2f));
                pillDone.put(v, v.getWidth() + "x" + v.getHeight() + dark + generation + r.toShortString());
                insideGlass = true;
            } else if (!insideGlass) {
                centerHeaderChip(v, dp);
                float rad = searchBox ? 15f * dp : -1f;
                v.setBackground(KeyDrawable.pill(v, dark, dp, pillShape(v, dp), rad));
                pillDone.put(v, "");
                paintChip(v, GlassLabels.universalColor(dark));
                if (searchBox) EmojiSearch.follow(v);
                insideGlass = true;
            }
        }
        if (!HonorGlass.available() && bg instanceof KeyDrawable && pillDone.containsKey(v)) {
            centerHeaderChip(v, dp);
            KeyDrawable pill = (KeyDrawable) bg;
            float rad = searchBox ? 15f * dp : -1f;
            if (pill.dark != dark || pill.dp != dp) {
                v.setBackground(KeyDrawable.pill(v, dark, dp, pillShape(v, dp), rad));
                paintChip(v, GlassLabels.universalColor(dark));
            } else {
                pill.setPill(pillShape(v, dp), rad);
            }
        }
        if (bg instanceof Probe && pillDone.containsKey(v)) {
            centerHeaderChip(v, dp);
            rehugPill(v, dark, dp);
            if (EmojiSearch.is(v)) EmojiSearch.follow(v);          // Gboard animates its width between passes
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) headerPills(g.getChildAt(i), rootW, dark, dp, insideGlass);
        }
    }

    /** Gboard's toolbar row (access points / proactive chips), or null. */
    static View header(View root) {
        return findById(root, "keyboard_header_view_holder");
    }

    static final ArrayList<WeakReference<View>> tabs = new ArrayList<>();
    static final ArrayList<View> pills = new ArrayList<>();
    static final ArrayList<View> lenses = new ArrayList<>();
    static final ArrayList<ViewGroup> tracks = new ArrayList<>();
    private static final WeakHashMap<View, Boolean> tabState = new WeakHashMap<>();

    /** Translate bar, emoji search bar, one-handed side frame, header notices: glass pills/panels. */
    static void glassPills(boolean dark, float dp, String sig) {
        boolean honor = HonorGlass.available();
        for (View v : pills) {
            if (v.getWidth() == 0 || v.getHeight() == 0) continue;
            if (!honor && !isSideFrame(v)) {
                glassUniversalPill(v, dark, dp);
                continue;
            }
            String s2 = sig + ":" + v.getWidth() + "x" + v.getHeight();
            if (s2.equals(styled.get(v)) && v.getBackground() == null) continue;
            v.setBackground(null);
            if (v.getClass().getName().endsWith("TranslateLanguageBar")) {
                // its language buttons are glass already: no glass bar around glass buttons
                HonorGlass.clear(v);
                styled.put(v, s2);
                continue;
            }
            if (v.getTag(TAG_DONE + 13) != null) {                   // a text field: one clear glass pill
                if (v instanceof android.widget.EditText) {          // its text follows the key labels' black / white
                    FieldColor.track((android.widget.EditText) v);
                    FieldColor.paint((android.widget.EditText) v, labelColor(v.getContext()));
                }
                RectF fr = new RectF(2 * dp, 3 * dp, v.getWidth() - 2 * dp, v.getHeight() - 3 * dp);
                HonorGlass.apply(v, HonorGlass.Kind.KEY, fr, fr.height() / 2f, dark, 0, 0, -1);
                // Gboard's blue focus ring (drawn by the field's frame) becomes the AI rainbow
                if (v.getParent() instanceof View) {
                    View pf = (View) v.getParent();
                    if (pf.getBackground() != null && pf.getWidth() <= v.getWidth() + 48 * dp && pf.getHeight() <= v.getHeight() + 48 * dp)
                        pf.setBackground(null);
                }
                killFieldOutline(v);
                if (!(v.getForeground() instanceof RainbowStroke)) v.setForeground(new RainbowStroke(v, dp));
                styled.put(v, s2);
                continue;
            }
            boolean side = isSideFrame(v);
            if (side) {
                // one-handed column: no panel of its own (a slab inside the slab), just glass buttons on the body
                HonorGlass.clear(v);
                if (v instanceof ViewGroup) sideButtons((ViewGroup) v, dark, dp);
                styled.put(v, s2);
                continue;
            }
            // the visible pill is shorter than the view: keep the glass to that pill
            RectF r = side ? null : new RectF(0, v.getHeight() * 0.12f, v.getWidth(), v.getHeight() * 0.88f);
            if (side) r = new RectF(4 * dp, 6 * dp, v.getWidth() - 4 * dp, v.getHeight() - 6 * dp);
            HonorGlass.apply(v, side ? HonorGlass.Kind.PANEL : HonorGlass.Kind.POPUP, r,
                    side ? 18 * dp : v.getHeight() * 0.38f, dark, 0, 0, -1);
            if (side && v instanceof ViewGroup) sideButtons((ViewGroup) v, dark, dp);
            styled.put(v, s2);
        }
        for (View v : lenses) {
            if (v.getWidth() == 0 || v.getHeight() == 0) continue;
            String s2 = sig + ":" + v.getWidth() + "x" + v.getHeight();
            if (s2.equals(styled.get(v)) && v.getBackground() == null) continue;
            v.setBackground(null);
            if (honor) HonorGlass.apply(v, HonorGlass.Kind.HIGHLIGHT, null, Math.min(v.getWidth(), v.getHeight()) / 2f, dark, 0, 0, -1);
            else v.setBackground(KeyDrawable.pill(v, dark, dp, new RectF(0, 0, v.getWidth(), v.getHeight())));
            styled.put(v, s2);
        }
    }

    private static final int TAG_FIELD_PAD = 0x6c6b005d;

    private static void glassUniversalPill(View v, boolean dark, float dp) {
        String cls = v.getClass().getName();
        if (cls.endsWith("TranslateLanguageBar") || cls.endsWith("ExpressionSearchBar")) {
            if (v.getBackground() != null) v.setBackground(null);
            return;
        }
        boolean field = v.getTag(TAG_DONE + 13) != null;
        if (field && v.getTag(TAG_FIELD_PAD) == null) {
            v.setTag(TAG_FIELD_PAD, Boolean.TRUE);
            int padV = Math.round(9f * dp);
            int padH = Math.round(14f * dp);
            int pt = Math.max(v.getPaddingTop(), padV);
            int pb = Math.max(v.getPaddingBottom(), padV);
            int pl = Math.max(v.getPaddingLeft(), padH);
            int pr = Math.max(v.getPaddingRight(), padH);
            if (pt != v.getPaddingTop() || pb != v.getPaddingBottom() || pl != v.getPaddingLeft() || pr != v.getPaddingRight()) {
                v.setPadding(pl, pt, pr, pb);
            }
            int minH = Math.round(42f * dp);
            if (v.getMinimumHeight() < minH) v.setMinimumHeight(minH);
        }
        RectF shape = field ? new RectF(1.5f * dp, 0.5f * dp, v.getWidth() - 1.5f * dp, v.getHeight() - 0.5f * dp)
                : new RectF(0, v.getHeight() * 0.12f, v.getWidth(), v.getHeight() * 0.88f);
        float cornerRadius = field ? 15f * dp : -1f;
        Drawable background = v.getBackground();
        KeyDrawable pill = background instanceof KeyDrawable ? (KeyDrawable) background : null;
        if (field) {
            if (v instanceof android.widget.EditText)
                FieldColor.paint((android.widget.EditText) v, GlassLabels.universalColor(dark));
            if (!(v.getForeground() instanceof RainbowStroke)) {
                killFieldOutline(v);
                v.setForeground(new RainbowStroke(v, dp));
            }
        }
        if (!field && pill != null && pillDone.containsKey(v)) shape = pillShape(v, dp);
        if (pill != null && pill.dark == dark && pill.dp == dp) pill.setPill(shape, cornerRadius);
        else v.setBackground(KeyDrawable.pill(v, dark, dp, shape, cornerRadius));
    }

    static boolean isSideFrame(View v) {
        return v.getClass().getName().endsWith("KeyboardSideFrame") || v.getTag(TAG_DONE + 11) != null;
    }

    /** One-handed side column: each round control (expand, move, resize) is a glass button. */
    private static void sideButtons(ViewGroup frame, boolean dark, float dp) {
        ArrayList<View> all = new ArrayList<>();
        collectAll(frame, all);
        for (View b : all) {
            if (b == frame || b instanceof TextView || b.getWidth() == 0 || b.getHeight() == 0) continue;
            Drawable bg = b.getBackground();
            String size = b.getWidth() + "x" + b.getHeight();
            if (bg instanceof Probe || bg instanceof KeyDrawable) { if (size.equals(b.getTag(0x6c6b0027))) continue; }
            else if (bg == null || !hasShape(bg)) continue;
            if (b.getWidth() > frame.getWidth() * 0.95f) continue;           // an inner wrapper, not a button
            b.setTag(0x6c6b0027, size);
            b.setBackground(null);
            if (!HonorGlass.available()) {                       // universal: drawn glass round button
                KeyDrawable kd = new KeyDrawable(b, dark, dp);
                kd.round = true;
                b.setBackground(kd);
                sideDone.put(b, Boolean.TRUE);
                continue;
            }
            float d = Math.min(b.getWidth(), b.getHeight());
            RectF cap = new RectF((b.getWidth() - d) / 2f, (b.getHeight() - d) / 2f, (b.getWidth() + d) / 2f, (b.getHeight() + d) / 2f);
            HonorGlass.apply(b, HonorGlass.Kind.KEY, cap, d / 2f, dark, 0, 0, -1);
            b.setBackground(new Probe(b, cap, d / 2f));
            sideDone.put(b, Boolean.TRUE);
        }
        int col = labelColor(frame.getContext());
        if (col != 0) for (View b : sideDone.keySet()) paintSide(b, col);
    }

    /** Glassed one-handed buttons: their icons follow the key labels (Gboard's pale grey vanished on glass). */
    private static final WeakHashMap<View, Boolean> sideDone = new WeakHashMap<>();

    private static void paintSide(View v, int col) {
        if (v == null || !v.isAttachedToWindow()) return;
        if (v instanceof android.widget.ImageView) {
            android.widget.ImageView iv = (android.widget.ImageView) v;
            if (iv.getImageTintList() == null || iv.getImageTintList().getDefaultColor() != col)
                iv.setImageTintList(android.content.res.ColorStateList.valueOf(col));
        } else if (v instanceof TextView) {
            if (((TextView) v).getCurrentTextColor() != col) ((TextView) v).setTextColor(col);
        } else if (v instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) paintSide(((ViewGroup) v).getChildAt(i), col);
        }
    }

    /** Emoji / GIF / sticker bottom-nav tabs: the selected one is a glass lens, not an accent pill. */
    static void glassTabs(final View root, boolean dark) {
        if (tabs.isEmpty()) return;
        if (!HonorGlass.available()) {
            for (WeakReference<View> ref : tabs) {
                View tab = ref.get();
                if (tab != null) UniversalTab.attach(tab);
            }
            return;
        }
        for (WeakReference<View> w : tabs) {
            View t = w.get();
            if (t == null) continue;
            if (t.getBackground() != null) t.setBackground(null);
            boolean on = t.isActivated() || t.isSelected();
            if (Boolean.valueOf(on).equals(tabState.get(t))) continue;
            tabState.put(t, on);
            HonorGlass.clear(t);
            if (t.getParent() instanceof View) HonorGlass.clear((View) t.getParent()); // the slider draws the selection
        }
        if (root.getTag(TAG_DONE + 9) == null) {
            root.setTag(TAG_DONE + 9, Boolean.TRUE);
            // tab selection flips without a layout pass: check the few tabs before each frame
            root.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    try {
                    if (!tabs.isEmpty() && Prefs.b(root.getContext(), Prefs.GLASS_ON)) {
                        for (WeakReference<View> w : tabs) {
                            View t = w.get();
                            if (t != null && !Boolean.valueOf(t.isActivated() || t.isSelected()).equals(tabState.get(t))) {
                                glassTabs(root, dark(root.getContext()));
                                break;
                            }
                        }
                    }
                    } catch (Throwable t) { L.e("tabs predraw", t); }
                    return true;
                }
            });
        }
    }

    static void attachSlider(ViewGroup track) {
        if ("keyboard_expression_header_middle_element_container".equals(idName(track))) {
            // emoji categories: the item whose (hidden) selection circle is showing
            Slider.attach(track, new Slider.Picker() {
                @Override public View selected(ViewGroup g) {
                    for (int i = 0; i < g.getChildCount(); i++) {
                        View c = g.getChildAt(i);
                        if (c.isSelected() || c.isActivated()) return c;
                        if (c instanceof ViewGroup) {
                            ViewGroup cg = (ViewGroup) c;
                            for (int j = 0; j < cg.getChildCount(); j++) {
                                View ind = cg.getChildAt(j);
                                if (CategoryRing.is(ind) || "id_0x7f0b0274".equals(idName(ind))) {
                                    if (ind.getAlpha() != 0f) ind.setAlpha(0f);
                                    if (ind.getBackground() != null) ind.setBackground(null);
                                    if (ind.getVisibility() == View.VISIBLE) return c;
                                }
                            }
                        }
                    }
                    return null;
                }
            }, 0.0f, true);
        } else if (HonorGlass.available()) {   // other phones: UniversalTab's lens marks the tab
            // expression tabs (emoji / GIF / stickers / emoticons): the activated tab
            Slider.attach(track, new Slider.Picker() {
                @Override public View selected(ViewGroup g) {
                    for (int i = 0; i < g.getChildCount(); i++) {
                        View c = g.getChildAt(i);
                        if (c instanceof ViewGroup) {
                            ViewGroup cg = (ViewGroup) c;
                            for (int j = 0; j < cg.getChildCount(); j++) {
                                View t = cg.getChildAt(j);
                                Object tag = t.getTag();
                                if (tag instanceof String && ((String) tag).contains("scrollable-expression-tab")) {
                                    if (t.getBackground() != null) t.setBackground(null);
                                    if (t.isActivated() || t.isSelected()) return c;
                                }
                            }
                        }
                    }
                    return null;
                }
            }, 0.18f, false);
        }
    }

    private static final java.util.regex.Pattern THEME_CD = java.util.regex.Pattern.compile("^themes?\\b.*");
    private static final java.util.regex.Pattern THEME_TXT = java.util.regex.Pattern.compile("^themes?$");

    static boolean isThemeButton(View v) {
        CharSequence cd = v.getContentDescription();
        if (cd != null && THEME_CD.matcher(cd.toString().trim().toLowerCase(java.util.Locale.ROOT)).matches()) return true;
        // panel tiles: the caption under the icon
        TextView t = firstText(v);
        return t != null && t.getText() != null && THEME_TXT.matcher(t.getText().toString().trim().toLowerCase(java.util.Locale.ROOT)).matches();
    }

    static boolean inHeader(View k) {
        for (Object p = k.getParent(); p instanceof View; p = ((View) p).getParent()) {
            if ("keyboard_header_view_holder".equals(idName((View) p))) return true;
            if (((View) p).getTag(TAG_DONE) != null) return false;
        }
        return false;
    }

    /** Right-side voice / microphone button in the top bar: the only header icon that keeps a circular glass bubble. */
    static boolean isVoiceHeaderKey(View k) {
        if (!inHeader(k)) return false;
        String id = idName(k);
        if (id != null) {
            String lid = id.toLowerCase(java.util.Locale.ROOT);
            if ("key_pos_header_power_key".equals(lid) || lid.contains("voice") || lid.contains("mic")) return true;
        }
        if (accentKeys.containsKey(k)) return true;
        CharSequence cd = k.getContentDescription();
        if (cd != null) {
            String d = cd.toString().toLowerCase(java.util.Locale.ROOT);
            if (d.contains("voice") || d.contains("mic") || d.contains("dictat") || d.contains("voz")) return true;
        }
        return false;
    }

    /**
     * A thin AI-rainbow outline (the colours of the AI glow) around a glass text field, slowly
     * turning while the field is on screen; still under Remove animations.
     */
    private static boolean fieldDumped;

    /**
     * Gboard's blue outline around keyboard text fields: the field's own background (re-applied on
     * focus), a framing parent, or a Material TextInputLayout box. Remove it at every source.
     */
    static void killFieldOutline(View v) {
        try {
            if (v.getBackground() != null && !(v.getBackground() instanceof KeyDrawable)) v.setBackground(null);
            View p = v.getParent() instanceof View ? (View) v.getParent() : null;
            for (int d = 0; p != null && d < 3; d++) {
                String cn = p.getClass().getName();
                if (!fieldDumped) L.d("field parent " + d + " " + cn + " " + p.getWidth() + "x" + p.getHeight()
                        + " bg=" + (p.getBackground() != null ? p.getBackground().getClass().getSimpleName() : "-")
                        + " fg=" + (p.getForeground() != null ? p.getForeground().getClass().getSimpleName() : "-"));
                if (cn.contains("TextInputLayout")) {
                    try { p.getClass().getMethod("setBoxBackgroundMode", int.class).invoke(p, 0); } catch (Throwable ignored) {}
                    try { p.getClass().getMethod("setBoxStrokeWidth", int.class).invoke(p, 0); } catch (Throwable ignored) {}
                    try { p.getClass().getMethod("setBoxStrokeWidthFocused", int.class).invoke(p, 0); } catch (Throwable ignored) {}
                    try { p.getClass().getMethod("setBoxStrokeColor", int.class).invoke(p, Color.TRANSPARENT); } catch (Throwable ignored) {}
                }
                // a frame hugging the field (not the whole keyboard): its outline goes too
                if (p.getBackground() != null && p.getHeight() <= v.getHeight() * 2.2f
                        && (HonorGlass.available() || !(p.getBackground() instanceof KeyDrawable))) p.setBackground(null);
                if (p.getForeground() != null && !(p.getForeground() instanceof RainbowStroke) && p.getHeight() <= v.getHeight() * 2.2f) p.setForeground(null);
                p = p.getParent() instanceof View ? (View) p.getParent() : null;
            }
            // Gboard's EditTextOnKeyboard draws its own outline in onDraw: its own Paint / Drawable
            // fields (not TextView's text paint) draw nothing
            for (Class<?> k = v.getClass(); k != null && k != android.widget.EditText.class && k != android.widget.TextView.class; k = k.getSuperclass()) {
                for (java.lang.reflect.Field f : k.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                    Class<?> ft = f.getType();
                    if (ft != android.graphics.Paint.class && !Drawable.class.isAssignableFrom(ft)) continue;
                    f.setAccessible(true);
                    Object o = f.get(v);
                    if (o instanceof android.graphics.Paint) {
                        ((android.graphics.Paint) o).setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST));
                        if (!fieldDumped) L.d("field outline paint off: " + k.getSimpleName() + "." + f.getName());
                    } else if (o instanceof Drawable && !(o instanceof RainbowStroke)) {
                        ((Drawable) o).setAlpha(0);
                        if (!fieldDumped) L.d("field outline drawable off: " + k.getSimpleName() + "." + f.getName() + " " + o.getClass().getSimpleName());
                    }
                }
            }
            v.invalidate();
            if (!fieldDumped) L.d("field " + v.getClass().getName() + " " + v.getWidth() + "x" + v.getHeight());
            fieldDumped = true;
        } catch (Throwable t) {
            L.e("field outline", t);
        }
    }

    static final class RainbowStroke extends Drawable {
        private final View host;
        private final float dp;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint comet = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Matrix m = new android.graphics.Matrix();
        private final android.graphics.Matrix mc = new android.graphics.Matrix();
        private final RectF r = new RectF();
        private android.graphics.SweepGradient grad, sparkle;
        private float gw, gh;
        private final long t0 = android.os.SystemClock.uptimeMillis();

        RainbowStroke(View host, float dp) {
            this.host = host;
            this.dp = dp;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            comet.setStyle(Paint.Style.STROKE);
            comet.setStrokeCap(Paint.Cap.ROUND);
        }

        private boolean killPosted;

        private static int hue(float h, int a) {
            float r = 0.5f + 0.5f * (float) Math.cos(6.28318 * (h));
            float g = 0.5f + 0.5f * (float) Math.cos(6.28318 * (h + 0.33f));
            float b = 0.5f + 0.5f * (float) Math.cos(6.28318 * (h + 0.67f));
            return Color.argb(a, (int) (r * 255), (int) (g * 255), (int) (b * 255));
        }

        private boolean still;
        private long stillAt;

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            if (b.isEmpty()) return;
            if (!Prefs.b(host.getContext(), Prefs.GLASS_ON)) {       // glass turned off: the ring goes, no more frames
                host.post(new Runnable() { @Override public void run() {
                    if (host.getForeground() == RainbowStroke.this) host.setForeground(null);
                } });
                return;
            }
            if (host.getBackground() != null && !(host.getBackground() instanceof KeyDrawable) && !killPosted) {
                killPosted = true;
                host.post(new Runnable() { @Override public void run() {
                    killPosted = false;
                    killFieldOutline(host);
                    if (!HonorGlass.available() && Prefs.b(host.getContext(), Prefs.GLASS_ON))
                        glassUniversalPill(host, dark(host.getContext()), host.getResources().getDisplayMetrics().density);
                } });
            }
            // View draws its foreground in scrolled coordinates: a long text scrolled the field and
            // dragged the ring sideways with it (Translate box). Pin it to the field itself.
            int saved = c.save();
            c.translate(host.getScrollX(), host.getScrollY());
            if (!HonorGlass.available()) {
                // Non-Honor fallback: clean, static subtle neutral glass outline (no RGB rainbow).
                r.set(b.left + 1.5f * dp, b.top + 0.5f * dp, b.right - 1.5f * dp, b.bottom - 0.5f * dp);
                r.inset(0.5f * dp, 0.5f * dp);
                float rad = Math.min(15f * dp, Math.min(r.width(), r.height()) / 2f);
                p.setShader(null);
                p.setColor(dark(host.getContext()) ? 0x38ffffff : 0x28000000);
                p.setStrokeWidth(1.0f * dp);
                c.drawRoundRect(r, rad, rad, p);
                c.restoreToCount(saved);
                return;
            }
            r.set(b.left + 2 * dp, b.top + 3 * dp, b.right - 2 * dp, b.bottom - 3 * dp);
            r.inset(1.2f * dp, 1.2f * dp);
            float cx = r.centerX(), cy = r.centerY();
            if (grad == null || gw != r.width() || gh != r.height()) {
                int[] cols = new int[13];
                for (int i = 0; i < 13; i++) cols[i] = hue(i / 12f, 255);
                grad = new android.graphics.SweepGradient(cx, cy, cols, null);
                // the travelling light: a bright head with a fading tail, transparent elsewhere
                sparkle = new android.graphics.SweepGradient(cx, cy,
                        new int[]{0x00ffffff, 0x00ffffff, 0x55ffffff, 0xeeffffff, 0x00ffffff},
                        new float[]{0f, 0.72f, 0.9f, 0.985f, 1f});
                gw = r.width();
                gh = r.height();
            }
            long now = android.os.SystemClock.uptimeMillis();
            if (now - stillAt > 2000) { stillAt = now; still = Prefs.reducedMotion(host.getContext()); }
            long t = now - t0;
            float base = still ? 0f : (t % 9000L) * (360f / 9000f);                    // rainbow turns slowly
            float pulse = still ? 0.8f : 0.62f + 0.38f * (0.5f + 0.5f * (float) Math.sin(t * (6.28318 / 1600.0)));   // breathes
            m.setRotate(base, cx, cy);
            grad.setLocalMatrix(m);
            p.setShader(grad);
            float rad = r.height() / 2f;
            // glow: wide and faint -> thin and bright
            float[] widths = {7f, 4f, 1.8f};
            float[] alphas = {0.16f, 0.32f, 0.95f};
            for (int i = 0; i < 3; i++) {
                p.setStrokeWidth(widths[i] * dp);
                p.setAlpha((int) (255 * alphas[i] * (i == 2 ? Math.max(0.75f, pulse) : pulse)));
                c.drawRoundRect(r, rad, rad, p);
            }
            if (!still) {
                mc.setRotate((t % 2400L) * (360f / 2400f), cx, cy);                    // the light runs around
                sparkle.setLocalMatrix(mc);
                comet.setShader(sparkle);
                comet.setStrokeWidth(3.2f * dp);
                comet.setAlpha((int) (255 * (0.55f + 0.45f * pulse)));
                c.drawRoundRect(r, rad, rad, comet);
                if (host.isShown()) invalidateSelf();
            }
            c.restoreToCount(saved);
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }
}
