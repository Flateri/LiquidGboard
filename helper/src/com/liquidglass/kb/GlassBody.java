package com.liquidglass.kb;

import static com.liquidglass.kb.Glass.DEBUG_TREES;
import static com.liquidglass.kb.Glass.TAG;
import static com.liquidglass.kb.Glass.TAG_POPUP_ROOT;
import static com.liquidglass.kb.Glass.TAG_SIG;
import static com.liquidglass.kb.Glass.dark;
import static com.liquidglass.kb.Glass.dumpedRoots;
import static com.liquidglass.kb.Glass.generation;
import static com.liquidglass.kb.Glass.idName;
import static com.liquidglass.kb.Glass.styled;
import static com.liquidglass.kb.GlassWindow.TAG_HOLD;
import static com.liquidglass.kb.GlassWindow.findIms;
import static com.liquidglass.kb.GlassWindow.imeNavFrame;
import static com.liquidglass.kb.GlassWindow.ims;
import static com.liquidglass.kb.GlassWindow.navBar;
import static com.liquidglass.kb.GlassWindow.universalNavColor;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.inputmethodservice.InputMethodService;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import java.lang.reflect.Method;
import java.util.ArrayList;

final class GlassBody {
    private GlassBody() {}

    /**
     * Universal path: the IME window's navigation-bar strip (below Gboard's view, Gboard paints it
     * in the theme colour: a white bar under the glass in light mode) gets the same glass, flat.
     */
    static void universalNavStrip(View root, boolean dark, float dp) {
        View decor = root.getRootView();
        if (decor == null || decor == root) return;
        GlassWindow.clearNavBarBackground(decor);
        GlassWindow.navBarViews(root);
        int[] rl = new int[2];
        root.getLocationInWindow(rl);
        ArrayList<View> strips = new ArrayList<>();
        collectOutside(decor, root, rl[1] + root.getHeight(), strips);
        for (View v : strips) {
            if (v.getId() == android.R.id.navigationBarBackground) continue;
            if (v.getClass().getName().endsWith("NavigationBarFrame")) continue;
            drawUniversalStrip(v, dark, dp);
        }
    }

    /** True when the main keyboard's BodyDrawable already covers {@code v} (prevents double-tinting). */
    static boolean overlapsBody(View v) {
        View root = bodyRoot();
        if (root == null || root == v || root.getRootView() != v.getRootView()) return false;
        if (!(root.getBackground() instanceof BodyDrawable)) return false;
        Rect s = slabRect(root);
        if (s == null || s.isEmpty()) return false;
        int[] rp = new int[2], vp = new int[2];
        root.getLocationOnScreen(rp);
        v.getLocationOnScreen(vp);
        int bodyTop = rp[1] + s.top, bodyBottom = rp[1] + s.bottom;
        int vTop = vp[1], vBottom = vp[1] + v.getHeight();
        return vBottom > bodyTop + 2 && bodyBottom >= vBottom - 4 && bodyTop <= vTop + 2;
    }

    static void drawUniversalStrip(View v, boolean dark, float dp) {
        Drawable bg = v.getBackground();
        if (v.getId() == android.R.id.navigationBarBackground) {
            if (bg instanceof BodyDrawable) ((BodyDrawable) bg).resetBlur();
            if (bg != null) v.setBackground(null);
            return;
        }
        if (Floating.active() || overlapsBody(v)) {        // floating or already covered by InputView's body: no duplicate layer
            if (bg instanceof BodyDrawable) { ((BodyDrawable) bg).resetBlur(); v.setBackground(null); }
            return;
        }
        BodyDrawable nav = bg instanceof BodyDrawable ? (BodyDrawable) bg : null;
        if (nav == null || nav.dark != dark) {
            if (nav != null) nav.resetBlur();
            nav = new BodyDrawable(v, dark, dp);
            nav.flat = true;
            v.setBackground(nav);
        }
        nav.setPanel(lastPanel);
        nav.setLightApp(dark && LightApps.isActiveLight(v.getContext()));
        nav.setSlab(new Rect(0, 0, v.getWidth(), v.getHeight()));
    }

    /**
     * Fast per-frame check on the non-Honor path: when the user switches between a light-background
     * app and the home screen / dark apps, update both the keyboard slab and nav-bar strip immediately.
     */
    static void syncLightApp(View root, boolean dark, float dp) {
        if (HonorGlass.available() || root == null || root.getTag(TAG_POPUP_ROOT) != null) return;
        Drawable bg = root.getBackground();
        if (!(bg instanceof BodyDrawable)) return;
        BodyDrawable body = (BodyDrawable) bg;
        boolean want = dark && LightApps.isActiveLight(root.getContext());
        if (body.isLightApp() == want) return;
        body.setLightApp(want);
        try { universalNavStrip(root, dark, dp); } catch (Throwable ignored) {}
    }

    /**
     * The keyboard reaches the bottom of the screen (docked, any phone): only then does the display's
     * own corner cut the glass. Floating / one-handed / tablet-raised keyboards keep their corners.
     */
    static boolean dockedAtBottom(View root, Rect slab) {
        try {
            if (slab == null || slab.bottom < root.getHeight() - 4) return false;
            int[] p = new int[2];
            root.getLocationOnScreen(p);
            int screenH = root.getResources().getDisplayMetrics().heightPixels;
            android.view.WindowMetrics wm = root.getContext().getSystemService(android.view.WindowManager.class).getCurrentWindowMetrics();
            if (wm != null) screenH = wm.getBounds().height();
            int bottom = p[1] + slab.bottom;
            if (bottom >= screenH - 4) return true;
            // On devices with a bottom navigation bar (e.g. HyperOS 3-button / gesture bar), InputView
            // may end right above the nav-bar inset instead of overlapping it: still docked at bottom.
            android.view.WindowInsets wi = root.getRootWindowInsets();
            int navBottom = wi != null ? wi.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom : 0;
            if (navBottom > 0 && bottom + navBottom >= screenH - 4) return true;
            View nav = GlassWindow.navFrame();
            return nav != null && nav.isShown() && nav.getHeight() > 0 && bottom + nav.getHeight() >= screenH - 4;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Extend the body material through the navigation strip. */
    static boolean navStripGlass(View f, boolean dark) {
        if (Floating.active()) {
            // floating: the keyboard isn't down here, the strip is the app's (buttons over it, like stock)
            String sig = navSig(f, dark);
            if (!sig.equals(f.getTag(TAG_HOLD + 1))) { HonorGlass.clear(f); f.setTag(TAG_HOLD + 1, sig); }
            return true;
        }
        float dp = f.getResources().getDisplayMetrics().density;
        // its top sits on the keyboard's top with the body's own rounded corners (reaching -4000 left
        // square grey corners beside the body's round ones); clipped to the strip, no top rim shows
        RectF shape = new RectF(0, navTop(f), f.getWidth(), f.getHeight() + 600);
        f.setTag(TAG_HOLD + 1, navSig(f, dark));
        return HonorGlass.apply(f, lastPanel ? HonorGlass.Kind.PANEL : HonorGlass.Kind.BODY, shape, 28 * dp, dark, 0, 0, -1);
    }

    static String navSig(View f, boolean dark) {
        return generation + ":" + dark + ":" + lastPanel + ":" + f.getWidth() + "x" + f.getHeight() + ":" + Math.round(navTop(f))
                + (Floating.active() ? ":float" : "");
    }

    /** The keyboard slab's top in the strip's coordinates (far above it when unknown). */
    private static float navTop(View f) {
        View root = bodyRoot();
        if (root == null || root.getRootView() != f.getRootView()) return -4000;
        Object o = root.getTag(TAG_SIG + 1);
        if (!(o instanceof Rect) || ((Rect) o).isEmpty()) return -4000;
        int[] a = new int[2], b = new int[2];
        root.getLocationInWindow(a);
        f.getLocationInWindow(b);
        float top = a[1] + ((Rect) o).top - b[1];
        return top < 0 ? top : -4000;
    }

    static View bodyHost(View root) {
        if (root.getTag(TAG_POPUP_ROOT) != null || !(root.getParent() instanceof ViewGroup)) return root;
        View p = (View) root.getParent();
        if ("inputArea".equals(idName(p)) && p.getPaddingTop() == 0 && p.getPaddingBottom() == 0
                && p.getWidth() >= root.getWidth() && p.getHeight() >= root.getHeight()) return p;
        return root;
    }

    /**
     * The keyboard body on Honor: ONE drawn surface from the top of the keyboard to the bottom of the
     * screen, over the real window blur, using the BODY material's exact colour stack. (Honor's
     * material can't draw in the IME's nav-bar inset, so a material body always ended in a band
     * above the nav buttons.) Keys stay real liquid-glass lenses on top; the rim and the AI rainbow
     * are drawn round the whole shape.
     */
    /**
     * Keyboard body: Honor's real liquid-glass material on the InputView (the drawn surface lost the
     * material's own blur and frost). The strip behind the nav buttons, where this material can't
     * reach, gets its own piece of the SAME material and mode (navStripGlass): one look from the keys
     * to the screen edge, one rim, and the AI rainbow round both.
     */
    static boolean applyBody(View root, boolean panel, RectF r, boolean dark, float dp) {
        if (root.getTag(0x6c6b0023) == null) {
            root.setTag(0x6c6b0023, Boolean.TRUE);
            View host = bodyHost(root);
            if (host != root) HonorGlass.clear(host);              // material briefly lived on inputArea
            if (root.getBackground() instanceof HonorBodyDrawable) root.setBackground(null);
        }
        if (root.getBackground() instanceof HonorBodyDrawable) root.setBackground(null);
        lastPanel = panel;
        if (root.getTag(TAG_POPUP_ROOT) == null) bodyRootRef = new java.lang.ref.WeakReference<>(root);   // the keyboard, never a popup's own root
        boolean ok = HonorGlass.apply(root, panel ? HonorGlass.Kind.PANEL : HonorGlass.Kind.BODY, r, 28 * dp, dark, 0, 0, -1);
        View f = imeNavFrame != null ? imeNavFrame.get() : null;
        if (f != null && f.isAttachedToWindow() && f.getWidth() > 0 && f.getRootView() == root.getRootView()) navStripGlass(f, dark);
        return ok;
    }

    /** Re-apply the Honor body when its adaptive tint or AI edge changes. */
    static void refreshBody(View root) {
        try {
            if (!Prefs.b(root.getContext(), Prefs.GLASS_ON)) return;
            Object r = root.getTag(TAG_SIG + 1);
            if (!(r instanceof Rect) || ((Rect) r).isEmpty()) return;
            float dp = root.getResources().getDisplayMetrics().density;
            boolean dark = dark(root.getContext());
            applyBody(root, lastPanel, new RectF((Rect) r), dark, dp);
        } catch (Throwable t) {
            L.e("tint refresh", t);
        }
    }

    static boolean lastPanel;
    private static java.lang.ref.WeakReference<View> bodyRootRef;

    /** Universal path: the keyboard root and its slab, for {@link Focus}, the AI glow and the chips. */
    static void markBody(View root, Rect slab) {
        if (root.getTag(TAG_POPUP_ROOT) != null) return;
        bodyRootRef = new java.lang.ref.WeakReference<>(root);
        root.setTag(TAG_SIG + 1, new Rect(slab));
    }

    /** The keyboard root that wears the body glass (for {@link Focus}), or null. */
    static View bodyRoot() {
        View r = bodyRootRef != null ? bodyRootRef.get() : null;
        return r != null && r.isAttachedToWindow() ? r : null;
    }

    /** The glass slab in the root's own coordinates (the whole root when unknown). */
    static Rect bodyRect(View root) {
        Rect r = slabRect(root);
        return r != null ? r : new Rect(0, 0, root.getWidth(), root.getHeight());
    }

    /** The glass slab (root coordinates), or null when none is known yet. */
    static Rect slabRect(View root) {
        Object r = root.getTag(TAG_SIG + 1);
        return r instanceof Rect && !((Rect) r).isEmpty() ? new Rect((Rect) r) : null;
    }

    static void keyBounds(ViewGroup g, View root, Rect out) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v.getVisibility() != View.VISIBLE || v.getWidth() == 0 || v.getHeight() == 0 || v.getAlpha() < 0.02f) continue;
            if (v.getClass().getName().endsWith("SoftKeyView")) {
                Rect r = new Rect();
                v.getDrawingRect(r);
                ((ViewGroup) root).offsetDescendantRectToMyCoords(v, r);
                out.union(r);
            } else if (v instanceof ViewGroup) {
                keyBounds((ViewGroup) v, root, out);
            }
        }
    }

    /**
     * The IME window's own navigation-bar strip (back/hide chevron) is a sibling of Gboard's
     * InputView inside the window decor, so the slab never covers it, and Gboard repaints its
     * colour on every show. Clear it every time and give it the same glass as the body.
     */
    static void glassOutsideRoot(View root, boolean dark, boolean panel, float dp) {
        View decor = root.getRootView();
        if (decor == null || decor == root) return;
        InputMethodService ims = findIms(root.getContext());
        try {
            if (ims != null && ims.getWindow() != null && ims.getWindow().getWindow() != null) {
                Window w = ims.getWindow().getWindow();
                if (w.getNavigationBarColor() != Color.TRANSPARENT) w.setNavigationBarColor(Color.TRANSPARENT);
            }
        } catch (Throwable ignored) {}
        navBar(root);
        int[] rl = new int[2];
        root.getLocationInWindow(rl);
        int rootBottom = rl[1] + root.getHeight();
        if (dumpedRoots.add("strip")) {
            try { dumpStrip(decor, decor.getHeight() - 140); } catch (Throwable t) { L.e("strip dump", t); }
            final View dd = decor;
            decor.postDelayed(new Runnable() { @Override public void run() {
                try { L.d("---- strip later ----"); dumpStrip(dd, dd.getHeight() - 140); } catch (Throwable t) { L.e("strip dump", t); }
            } }, 1500);
        }
        if (dumpedRoots.add("decor")) {
            L.d("---- decor (root at y=" + rl[1] + " h=" + root.getHeight() + " bottom=" + rootBottom + ", window h=" + decor.getHeight() + ") ----");
            dumpDecor(decor, root, 0);
        }
        ArrayList<View> strips = new ArrayList<>();
        collectOutside(decor, root, rootBottom, strips);
        for (View v : strips) {
            if (v.getClass().getName().endsWith("NavigationBarFrame")) continue;   // owned by clearImeNavFrame
            if (Floating.active()) {                              // the keyboard floats: the strip is the app's
                if (styled.remove(v) != null && HonorGlass.available()) HonorGlass.clear(v);
                continue;
            }
            String sig = generation + ":" + dark + ":" + panel + ":" + v.getWidth() + "x" + v.getHeight();
            if (sig.equals(styled.get(v)) && v.getBackground() == null) continue;
            v.setBackground(null);
            if (HonorGlass.available()) {
                HonorGlass.apply(v, panel ? HonorGlass.Kind.PANEL : HonorGlass.Kind.BODY, null, 0f, dark, 0, 0, -1);
            }
            if (!sig.equals(styled.get(v))) L.d("nav strip glass " + v.getClass().getSimpleName() + " " + idName(v) + " " + v.getWidth() + "x" + v.getHeight());
            styled.put(v, sig);
        }
    }

    /** One-off: every view reaching into the bottom strip (gesture-bar area) of the IME window. */
    private static void dumpStrip(View v, int top) {
        int[] l = new int[2];
        v.getLocationInWindow(l);
        if (l[1] + v.getHeight() > top && v.getHeight() > 0) {
            Drawable bg = v.getBackground();
            L.d("strip " + v.getClass().getName() + " id=" + idName(v) + " y=" + l[1] + " " + v.getWidth() + "x" + v.getHeight()
                    + " pad=" + v.getPaddingBottom() + " vis=" + v.getVisibility()
                    + " bg=" + (bg == null ? "-" : bg.getClass().getName() + (bg instanceof ColorDrawable ? String.format("#%08x", ((ColorDrawable) bg).getColor()) : ""))
                    + " fg=" + (v.getForeground() == null ? "-" : v.getForeground().getClass().getSimpleName()));
        }
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) dumpStrip(((ViewGroup) v).getChildAt(i), top);
    }

    private static void dumpDecor(View v, View root, int depth) {
        if (!DEBUG_TREES) return;
        if (v == root) { L.d("decor " + "  ".repeat(depth) + "[InputView]"); return; }
        int[] l = new int[2];
        v.getLocationInWindow(l);
        Drawable bg = v.getBackground();
        L.d("decor " + "  ".repeat(depth) + v.getClass().getName() + " id=" + idName(v) + " y=" + l[1] + " " + v.getWidth() + "x" + v.getHeight()
                + " bg=" + (bg == null ? "-" : bg.getClass().getSimpleName() + (bg instanceof ColorDrawable ? String.format("#%08x", ((ColorDrawable) bg).getColor()) : ""))
                + (v.getVisibility() == View.VISIBLE ? "" : " hidden"));
        if (v instanceof ViewGroup && depth < 8) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) dumpDecor(g.getChildAt(i), root, depth + 1);
        }
    }

    private static void collectOutside(View v, View root, int rootBottom, ArrayList<View> out) {
        if (v == root || v.getVisibility() != View.VISIBLE) return;
        int[] l = new int[2];
        v.getLocationInWindow(l);
        boolean belowKeyboard = l[1] >= rootBottom - 4 && v.getHeight() > 0 && v.getHeight() < 400;
        if (belowKeyboard && v.getWidth() >= root.getWidth() * 0.9f) {
            out.add(v);
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collectOutside(g.getChildAt(i), root, rootBottom, out);
        }
        // a container spanning the whole window: its fill would sit behind the strip too
        Drawable bg = v.getBackground();
        if (!belowKeyboard && bg instanceof ColorDrawable && Color.alpha(((ColorDrawable) bg).getColor()) > 0 && !isAncestorOf(v, root)) {
            v.setBackground(null);
        }
    }

    private static boolean isAncestorOf(View a, View b) {
        for (Object p = b.getParent(); p instanceof View; p = ((View) p).getParent()) if (p == a) return true;
        return false;
    }

    /**
     * The strip behind the nav buttons, drawn (no system material there): the keyboard glass's tint
     * over the window blur, and its rim continued down both sides and round the bottom corners. While
     * AI / Rambler is active the rim takes the same colour and pulse as the glass's AI edge light.
     */
    static final class HonorBodyDrawable extends Drawable {
        private final View host;
        final boolean dark;
        boolean panel;
        float top;
        private final float dp;
        private final Paint l0 = new Paint(Paint.ANTI_ALIAS_FLAG), l1 = new Paint(Paint.ANTI_ALIAS_FLAG),
                mk = new Paint(Paint.ANTI_ALIAS_FLAG), extra = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path();
        private final RectF rf = new RectF();
        private Boolean layersAt;

        HonorBodyDrawable(View host, boolean dark) {
            this.host = host;
            this.dark = dark;
            this.dp = host.getResources().getDisplayMetrics().density;
            rim.setStyle(Paint.Style.STROKE);
            extra.setColor(dark ? 0x2a101217 : 0x30ffffff);   // panels (emoji grid) a touch denser
        }

        private void layers() {
            layersAt = Tint.lifted();
            int[] L = HonorGlass.bodyLayers(host.getContext(), dark);
            l0.setColor(L[0]);
            l1.setColor(L[1]);
            l1.setBlendMode(L[2] == 1 ? android.graphics.BlendMode.LIGHTEN : android.graphics.BlendMode.LUMINOSITY);
            mk.setColor(L[3]);
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            if (b.isEmpty()) return;
            if (layersAt == null || layersAt != Tint.lifted()) layers();
            float R = 28 * dp;
            rf.set(b.left, Math.max(b.top, top), b.right, b.bottom);
            path.reset();
            path.addRoundRect(rf, R, R, android.graphics.Path.Direction.CW);
            c.drawPath(path, l0);
            c.drawPath(path, l1);
            c.drawPath(path, mk);
            if (panel) c.drawPath(path, extra);
            // rim round the whole shape, bottom included; the AI rainbow takes it over
            int ai = HonorGlass.aiEdgeColor;
            float in = 1.2f * dp;
            rf.inset(in, in);
            if (ai != 0) {
                float th = Math.max(2f, HonorGlass.aiEdgeThickness) * dp * 0.55f;
                rim.setColor(ai);
                rim.setAlpha((int) (Color.alpha(ai) * 0.35f));
                rim.setStrokeWidth(th * 2.2f);
                c.drawRoundRect(rf, R - in, R - in, rim);
                rim.setColor(ai);
                rim.setStrokeWidth(th);
                c.drawRoundRect(rf, R - in, R - in, rim);
            } else {
                rim.setColor(dark ? 0x40ffffff : 0x66ffffff);
                rim.setStrokeWidth(1.2f * dp);
                c.drawRoundRect(rf, R - in, R - in, rim);
            }
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    static final class StripDrawable extends Drawable {
        private final View host;
        private final boolean dark;
        private final float dp;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint l1 = new Paint(Paint.ANTI_ALIAS_FLAG), mk = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path();

        StripDrawable(View host, boolean dark) {
            this.host = host;
            this.dark = dark;
            this.dp = host.getResources().getDisplayMetrics().density;
            layers();
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            if (b.isEmpty()) return;
            float R = Math.min(28 * dp, b.height());
            // fill: the strip, bottom corners rounded like the screen
            path.reset();
            path.moveTo(b.left, b.top);
            path.lineTo(b.left, b.bottom - R);
            path.quadTo(b.left, b.bottom, b.left + R, b.bottom);
            path.lineTo(b.right - R, b.bottom);
            path.quadTo(b.right, b.bottom, b.right, b.bottom - R);
            path.lineTo(b.right, b.top);
            path.close();
            if (layersAt != Tint.lifted()) layers();
            c.drawPath(path, fill);                                  // the glass recipe's layers, in its order
            c.drawPath(path, l1);
            c.drawPath(path, mk);
            // rim: down the left, round the bottom, up the right (no top edge: no seam)
            int ai = HonorGlass.aiEdgeColor;
            float in = 1.2f * dp;
            path.reset();
            path.moveTo(b.left + in, b.top);
            path.lineTo(b.left + in, b.bottom - R);
            path.quadTo(b.left + in, b.bottom - in, b.left + R, b.bottom - in);
            path.lineTo(b.right - R, b.bottom - in);
            path.quadTo(b.right - in, b.bottom - in, b.right - in, b.bottom - R);
            path.lineTo(b.right - in, b.top);
            if (ai != 0) {
                float th = Math.max(2f, HonorGlass.aiEdgeThickness) * dp * 0.55f;
                rim.setColor(ai);
                rim.setAlpha((int) (Color.alpha(ai) * 0.35f));
                rim.setStrokeWidth(th * 2.2f);                       // soft glow
                c.drawPath(path, rim);
                rim.setColor(ai);
                rim.setStrokeWidth(th);                              // bright core
                c.drawPath(path, rim);
            } else {
                rim.setColor(dark ? 0x40ffffff : 0x66ffffff);        // the glass's own quiet edge light
                rim.setStrokeWidth(1.2f * dp);
                c.drawPath(path, rim);
            }
        }

        private boolean layersAt;

        /** Same colour stack as the keyboard's BODY glass (milk / smoke, lighten / luminosity, mask). */
        private void layers() {
            layersAt = Tint.lifted();
            int[] L = HonorGlass.bodyLayers(host.getContext(), dark);
            fill.setColor(L[0]);
            l1.setColor(L[1]);
            l1.setBlendMode(L[2] == 1 ? android.graphics.BlendMode.LIGHTEN : android.graphics.BlendMode.LUMINOSITY);
            mk.setColor(L[3]);
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** Real cross-window blur, or null when blur is off (battery saver) or not allowed. */
    static Drawable createBlur(View host, int radius, float corner) {
        return createBlur(host, radius, corner, false);
    }

    /** {@code roundBottom}: a popup (all four corners); the keyboard slab runs off the screen's bottom. */
    static Drawable createBlur(View host, int radius, float corner, boolean roundBottom) {
        Drawable d = null;
        try {
            if (android.os.Build.VERSION.SDK_INT < 31) return null;   // cross-window blur: Android 12+
            WindowManager wm = (WindowManager) host.getContext().getSystemService(Context.WINDOW_SERVICE);
            if (!wm.isCrossWindowBlurEnabled()) return null;
            Object vri = View.class.getMethod("getViewRootImpl").invoke(host);
            if (vri == null) return null;
            d = (Drawable) vri.getClass().getMethod("createBackgroundBlurDrawable").invoke(vri);
            Class<?> c = d.getClass();
            c.getMethod("setBlurRadius", int.class).invoke(d, radius);
            Method cr = c.getMethod("setCornerRadius", float.class, float.class, float.class, float.class);
            float bottom = roundBottom ? corner : 0f;
            cr.invoke(d, corner, corner, bottom, bottom);   // TL, TR, BL, BR
            return d;
        } catch (Throwable t) {
            if (d != null) d.setVisible(false, false);
            Log.w(TAG, "blur unavailable: " + t);
            return null;
        }
    }

    /** The glass slab behind the whole keyboard. */
    static final class BodyDrawable extends Drawable {
        final boolean dark;
        private final View host;
        private final float dp;
        private final RectF slab = new RectF();
        private Drawable blur;
        private boolean blurTried;
        private final Paint tint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bevel = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sides = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint frost = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint frostSheen = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int blurRadius = -1;
        private FrostWindow windowBlur;
        private final Rect blurBounds = new Rect();
        private final Path clip = new Path();
        private final RectF edge = new RectF();
        private float tintFactor = -1f;
        private float edgeFactor = -1f;

        void resetBlur() {
            if (windowBlur != null) { windowBlur.close(); windowBlur = null; }
            if (blur != null) blur.setVisible(false, false);
            blur = null;
            blurTried = false;
            invalidateSelf();
        }

        BodyDrawable(View host, boolean dark, float dp) {
            this.host = host;
            this.dark = dark;
            this.dp = dp;
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(1.2f * dp);
        }

        /** Docked at the screen's bottom: only the top corners round (the display's own cut the rest). */
        private boolean docked = true;
        /** Active foreground app has a light/white background (temporary smoky contrast tint in dark mode). */
        private boolean lightApp;

        boolean isLightApp() { return lightApp; }

        void setLightApp(boolean on) {
            if (lightApp == on) return;
            lightApp = on;
            tintFactor = -1f;
            if (!slab.isEmpty()) {
                float tintK = GlassTune.tint(host.getContext());
                float edgeK = GlassTune.edge(host.getContext());
                applyTintShaders(tintK, edgeK);
            }
            invalidateSelf();
        }

        void setDocked(boolean d) {
            if (docked == d) return;
            docked = d;
            slab.setEmpty();             // re-shape on the next setSlab
            resetBlur();                 // its corners follow
        }

        void setSlab(Rect r) {
            float tintK = GlassTune.tint(host.getContext());
            float edgeK = GlassTune.edge(host.getContext());
            float frostK = GlassTune.frost(host.getContext());
            int radiusPx = Math.round(100 * frostK);
            boolean frostChanged = blurRadius != radiusPx;
            if (frostChanged) {
                blurRadius = radiusPx;
                resetBlur();
            }
            int left = r.left, right = r.right;
            if (docked && !flat && !r.isEmpty() && host.getWidth() > 0 && !Floating.active()) {
                left = 0;
                right = host.getWidth();
            }
            boolean sameBounds = slab.left == left && slab.top == r.top && slab.right == right && slab.bottom == r.bottom;
            if (sameBounds && !frostChanged && tintFactor == tintK && edgeFactor == edgeK) return;
            slab.set(left, r.top, right, r.bottom);
            if (!flat && !slab.isEmpty() && host.getTag(TAG_POPUP_ROOT) == null) TiltRim.slab(host, slab);
            if (!sameBounds || (docked && !flat && topFade == null)) {
                float radius = flat ? 0f : 26 * dp;
                clip.rewind();
                float low = docked ? 0f : radius;   // docked: top-only corners; floating: all four round
                clip.addRoundRect(slab, new float[]{radius, radius, radius, radius, low, low, low, low}, Path.Direction.CW);
                edge.set(slab.left + 0.6f * dp, slab.top + 0.6f * dp, slab.right - 0.6f * dp,
                        docked ? slab.bottom + radius : slab.bottom - 0.6f * dp);
                if (docked && !flat && !slab.isEmpty()) {
                    float in = 0.6f * dp;
                    float l = slab.left + in, t = slab.top + in, rt = slab.right - in;
                    float rr = Math.max(0f, Math.min(radius - in, Math.min((rt - l) / 2f, slab.height())));
                    topRim.rewind();
                    topRim.moveTo(l, t + rr);
                    arcRect.set(l, t, l + 2f * rr, t + 2f * rr);
                    topRim.arcTo(arcRect, 180f, 90f, false);
                    topRim.lineTo(rt - rr, t);
                    arcRect.set(rt - 2f * rr, t, rt, t + 2f * rr);
                    topRim.arcTo(arcRect, 270f, 90f, false);
                    float fadeEnd = t + Math.max(1f, rr);
                    topFade = new LinearGradient(0, t, 0, fadeEnd,
                            new int[]{0xffffffff, 0xd0ffffff, 0x00ffffff},
                            new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
                } else {
                    topFade = null;
                }
            }
            if ((!sameBounds || frostChanged) && !slab.isEmpty()) updateFrost(frostK);
            if (slab.isEmpty()) resetBlur();
            else if (windowBlur != null) {
                slab.round(blurBounds);
                windowBlur.request(blurBounds, radiusPx, flat ? 0f : 26 * dp, docked);
            }
            applyTintShaders(tintK, edgeK);
            invalidateSelf();
        }

        private void applyTintShaders(float tintK, float edgeK) {
            tintFactor = tintK;
            edgeFactor = edgeK;

            float top = slab.top, bottom = slab.bottom;
            // Default dark mode (home screen / dark apps): untouched crisp, glossy frosted lift (4f7f9b3).
            // Only when a white/light-background foreground app is active in dark mode, apply a temporary
            // smoky dark-gray contrast tint (~#24272E @ ~60% alpha) so white labels remain crisp.
            int base;
            int topColor;
            if (dark && lightApp) {
                float k = Math.max(0.85f, Math.min(1.25f, tintK));
                topColor = scaleAlpha(0x99262930, k);
                base = scaleAlpha(0x9e22252c, k);
            } else {
                topColor = scaleAlpha(dark ? 0x22dce2ec : 0x40f6f7fb, tintK);
                base = scaleAlpha(dark ? 0x1cd8dee8 : 0x55e9ecf2, tintK);
            }
            if (!flat && !docked && !slab.isEmpty()) {
                float side = Math.min(12 * dp / slab.width(), 0.49f);
                int falloff = scaleAlpha(dark ? 0x5910141c : 0x35253855, edgeK);
                sides.setShader(new LinearGradient(slab.left, 0, slab.right, 0,
                        new int[]{falloff, 0x0010141c, 0x0010141c, falloff},
                        new float[]{0f, side, 1f - side, 1f}, Shader.TileMode.CLAMP));
            }
            if (flat) {
                tint.setShader(null);
                tint.setColor(base);  // continue the slab's bottom tint with no seam
            } else if (!slab.isEmpty()) {
                tint.setShader(new LinearGradient(0, top, 0, bottom,
                        topColor, base, Shader.TileMode.CLAMP));
                sheen.setShader(new LinearGradient(0, top, 0, top + 90 * dp,
                        scaleAlpha(dark ? 0x16ffffff : 0x40ffffff, edgeK), 0x00ffffff, Shader.TileMode.CLAMP));
                float bevelDepth = Math.min(18 * dp, slab.height() / 2f);
                bevel.setShader(new LinearGradient(0, top, 0, top + bevelDepth,
                        new int[]{scaleAlpha(dark ? 0x42ffffff : 0xb0ffffff, edgeK),
                                scaleAlpha(dark ? 0x1210141c : 0x221f304f, edgeK), 0x0010141c},
                        new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
            }
        }

        private void updateFrost(float factor) {
            int baseAlpha = dark ? 242 : 245;
            int alpha = Math.min(255, Math.round(factor <= 1f ? baseAlpha * factor
                    : baseAlpha + (255 - baseAlpha) * (factor - 1f) * 2f));
            int bottom = dark ? 0xff222630 : 0xffe6e9ef;
            if (flat) {
                frost.setColor(dark ? 0xff121419 : bottom);
                frost.setAlpha(alpha);
                return;
            }
            frost.setAlpha(alpha);
            frostSheen.setAlpha(Math.min(255, Math.round(255 * factor)));
            frost.setShader(new LinearGradient(0, slab.top, 0, slab.bottom,
                    dark ? new int[]{0xff343b48, 0xff2c323e, 0xff20242d, bottom}
                         : new int[]{0xfff6f8fc, 0xffedf1f7, 0xffe2e6ee, bottom},
                    new float[]{0f, 0.26f, 0.76f, 1f}, Shader.TileMode.CLAMP));
            frostSheen.setShader(new LinearGradient(slab.left, slab.top, slab.right, slab.centerY(),
                    new int[]{0x00ffffff, dark ? 0x12ffffff : 0x36ffffff, 0x00ffffff},
                    new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP));
        }

        private static int scaleAlpha(int color, float factor) {
            int alpha = Math.min(255, Math.round((color >>> 24) * factor));
            return (color & 0x00ffffff) | (alpha << 24);
        }

        @Override public void draw(Canvas c) {
            try { drawSlab(c); } catch (Throwable t) { L.e("body draw", t); }
        }

        /** Navigation-bar strip: flat glass continuing the slab (no corners, no top rim). */
        boolean flat;

        /** Emoji / GIF panel: a denser layer, like Honor's PANEL material (the grid sits on it, not on the app). */
        private boolean panel;
        private Paint panelPaint;

        void setPanel(boolean p) {
            if (panel == p) return;
            panel = p;
            invalidateSelf();
        }

        private void drawSlab(Canvas c) {
            if (slab.isEmpty()) return;
            // If InputView's own BodyDrawable already spans this nav-bar strip, draw nothing here
            // so the strip never double-tints or draws a seam on top of the main glass body.
            if (flat && overlapsBody(host)) return;
            float r = flat ? 0f : 26 * dp;
            if (!blurTried) {
                blurTried = true;
                // "Window blur" off (universal honours it too): the drawn frost alone
                if (blurRadius > 0 && android.os.Build.VERSION.SDK_INT >= 31 && Prefs.b(host.getContext(), Prefs.WINDOW_BLUR)) {
                    blur = createBlur(host, blurRadius, r, !docked);
                    WindowManager wm = host.getContext().getSystemService(WindowManager.class);
                    if (blur == null && !flat && host.getTag(TAG_POPUP_ROOT) == null && host.isAttachedToWindow()
                            && wm != null && wm.isCrossWindowBlurEnabled()) {
                        windowBlur = new FrostWindow(host, this);
                        slab.round(blurBounds);
                        windowBlur.request(blurBounds, blurRadius, r, docked);
                    }
                }
                Log.i(TAG, "body blur=" + (blur != null) + " slab=" + slab);
            } else if (windowBlur != null && windowBlur.idle()) {
                // the frost window closes whenever the keyboard hides: reopen it on the next show
                slab.round(blurBounds);
                windowBlur.request(blurBounds, blurRadius, r, docked);
            }
            if (blur != null) {
                blur.setBounds((int) slab.left, (int) slab.top, (int) slab.right, (int) slab.bottom);
                blur.draw(c);
            } else if (blurRadius > 0 && (windowBlur == null || !windowBlur.showing())
                    && (!flat || !FrostWindow.covers(host))) {
                c.drawPath(clip, frost);
                if (!flat) c.drawPath(clip, frostSheen);
            }
            c.drawPath(clip, tint);
            if (panel) {
                if (panelPaint == null) panelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                panelPaint.setColor(dark ? 0x38282c34 : 0x30ffffff);
                c.drawPath(clip, panelPaint);
            }
            if (flat) {
                // Docked bottom nav strip: edge-to-edge glass with no side/bottom rim or rounded bottom corners.
                return;
            }
            TiltRim.register(this);
            if (host.getTag(TAG_POPUP_ROOT) == null) TiltRim.slab(host, slab);   // follows a moved / floating keyboard
            float width = rimLight.shade(rim, host, getBounds(), dark, edgeFactor > 0 ? edgeFactor : 1f, dp);
            boolean ai = HonorGlass.aiEdgeColor != 0;
            c.drawPath(clip, sheen);
            if (!docked) c.drawPath(clip, sides);
            c.drawPath(clip, bevel);
            if (docked) {
                // Docked: draw only the top edge and top rounded corners, fading cleanly into the screen sides.
                Shader orig = rim.getShader();
                if (topFade != null) {
                    if (orig != null) {
                        rim.setShader(new ComposeShader(orig, topFade, PorterDuff.Mode.DST_IN));
                    } else {
                        int col = rim.getColor();
                        rim.setShader(new LinearGradient(0, slab.top, 0, slab.top + Math.max(1f, r),
                                new int[]{col, (col & 0x00ffffff) | ((Math.round(Color.alpha(col) * 0.8f)) << 24), col & 0x00ffffff},
                                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
                    }
                }
                strokeRim(c, topRim, null, 0f, width, ai);
                rim.setShader(orig);
            } else {
                strokeRim(c, null, edge, r, width, ai);
            }
        }

        private final TiltRim rimLight = new TiltRim();
        private final Path topRim = new Path();
        private final RectF arcRect = new RectF();
        private Shader topFade;

        /** The rim: a soft glow under a bright core while AI is on, else the tilt-lit edge. */
        private void strokeRim(Canvas c, Path path, RectF rect, float r, float width, boolean ai) {
            if (ai) {
                int col = rim.getColor();
                rim.setAlpha((int) (Color.alpha(col) * 0.35f));
                rim.setStrokeWidth(width * 2.2f);
                if (path != null) c.drawPath(path, rim); else c.drawRoundRect(rect, r, r, rim);
                rim.setColor(col);
            }
            rim.setStrokeWidth(width);
            if (path != null) c.drawPath(path, rim); else c.drawRoundRect(rect, r, r, rim);
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
