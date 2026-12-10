package com.liquidglass.kb;

import static com.liquidglass.kb.Glass.TAG_DONE;
import static com.liquidglass.kb.Glass.TAG_KEYS;
import static com.liquidglass.kb.Glass.dark;
import static com.liquidglass.kb.Glass.generation;
import static com.liquidglass.kb.Glass.idName;
import static com.liquidglass.kb.Glass.trace;
import static com.liquidglass.kb.GlassBody.BodyDrawable;
import static com.liquidglass.kb.GlassBody.StripDrawable;
import static com.liquidglass.kb.GlassBody.navSig;
import static com.liquidglass.kb.GlassBody.navStripGlass;
import static com.liquidglass.kb.GlassCaps.KeyDrawable;
import static com.liquidglass.kb.GlassCaps.Probe;
import static com.liquidglass.kb.GlassLabels.labelColor;

import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.inputmethodservice.InputMethodService;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import java.lang.ref.WeakReference;
import java.util.ArrayList;

final class GlassWindow {
    private GlassWindow() {}

    /** Match the navigation bar to the universal glass when the keyboard window is shown. */
    static void universalNavColor(View root, boolean dark) { navBar(root); }

    static WeakReference<Window> imeWindow;

    /**
     * Seamless navigation bar (both paths): the strip with the hide / switch-keyboard buttons is the
     * window's navigation-bar colour, drawn by the decor ON TOP of the keyboard, and Gboard repaints
     * it with its theme colour on every show (a white bar under the glass). Keep it transparent so
     * the glass slab, which already reaches the bottom of the window, continues under the buttons,
     * and give the buttons the same colour as the key labels. Cheap: field reads unless changed.
     */
    static WeakReference<View> imeNavFrame;
    private static WeakReference<View> imeNavBg;

    /** The IME's nav-button strip (hide-keyboard chevron), if seen. */
    static View navFrame() {
        return imeNavFrame != null ? imeNavFrame.get() : null;
    }
    static long navBarAt;
    private static final java.util.HashSet<String> navLogged = new java.util.HashSet<>();

    /**
     * Android's DecorView paints the system navigation-bar color/scrim on a dedicated view
     * (android.R.id.navigationBarBackground). On HyperOS it can stay solid black or add a contrast
     * veil until focus changes; keep it cleared and transparent before every frame.
     */
    static void clearNavBarBackground(View decor) {
        if (decor == null) return;
        View bg = imeNavBg != null ? imeNavBg.get() : null;
        if (bg == null || bg.getRootView() != decor) {
            bg = decor.findViewById(android.R.id.navigationBarBackground);
            if (bg == null) return;
            imeNavBg = new WeakReference<>(bg);
        }
        Drawable d = bg.getBackground();
        if (d != null) {
            if (d instanceof BodyDrawable) ((BodyDrawable) d).resetBlur();
            bg.setBackground(null);
        }
        if (bg.getForeground() != null) bg.setForeground(null);
        boolean leaf = !(bg instanceof ViewGroup) || ((ViewGroup) bg).getChildCount() == 0;
        if (leaf && bg.getAlpha() != 0f) bg.setAlpha(0f);
    }

    /** Glass turned off: let the system navigationBarBackground draw normally again. */
    static void restoreNavBarBackground(View root) {
        View decor = root != null ? root.getRootView() : null;
        if (decor == null) return;
        View bg = decor.findViewById(android.R.id.navigationBarBackground);
        if (bg != null && bg.getAlpha() == 0f) bg.setAlpha(1f);
    }

    /**
     * Android's own IME navigation-bar frame (holds the hide-keyboard button) sits in the keyboard
     * window below Gboard's keys; the system / Gboard give it an opaque fill on show. Clear it, and
     * the fill of its children, so the glass behind shows through.
     */
    private static void clearImeNavFrame(View decor) {
        clearNavBarBackground(decor);
        View f = imeNavFrame != null ? imeNavFrame.get() : null;
        if (f == null || f.getRootView() != decor) {
            f = findByClass(decor, "android.inputmethodservice.navigationbar.NavigationBarFrame");
            if (f == null) return;
            imeNavFrame = new WeakReference<>(f);
        }
        clearFills(f, 0);
        if (HonorGlass.available() && f.getWidth() > 0 && f.getHeight() > 0) {
            boolean dark = dark(f.getContext());
            String sig = generation + ":" + dark + ":" + f.getWidth() + "x" + f.getHeight() + ":" + HonorGlass.aiEdgeOn();
            // Honor's material can't draw in this strip (the IME window's nav-bar inset): a drawn layer
            // continues the glass there instead: matching tint over the window blur, and the keyboard's
            // rim running down the sides and round the bottom (the AI rainbow too)
            if (!navSig(f, dark).equals(f.getTag(TAG_HOLD + 1))) navStripGlass(f, dark);
            if (f.getBackground() != null) f.setBackground(null);
        } else if (!HonorGlass.available() && f.getWidth() > 0 && f.getHeight() > 0) {
            GlassBody.drawUniversalStrip(f, dark(f.getContext()), f.getResources().getDisplayMetrics().density);
        }
    }

    /**
     * Gboard's InputView paints its bottom padding (the gesture-bar strip) with a solid theme colour
     * in onDraw, every frame: that is the white bar under the glass. Its Paint (the only Paint field
     * of InputView, found by type, so any Gboard version) gets a "keep destination" blend mode, so
     * the fill draws nothing and the glass slab continues under the navigation buttons.
     */
    /** Glass turned off: Gboard's own gesture-bar fill comes back. */
    static void restorePaddingFill(View root) {
        if (root.getTag(TAG_DONE + 8) == null) return;
        root.setTag(TAG_DONE + 8, null);
        try {
            for (Class<?> k = root.getClass(); k != null && k != android.widget.FrameLayout.class; k = k.getSuperclass())
                for (java.lang.reflect.Field fl : k.getDeclaredFields()) {
                    if (fl.getType() != android.graphics.Paint.class || java.lang.reflect.Modifier.isStatic(fl.getModifiers())) continue;
                    fl.setAccessible(true);
                    android.graphics.Paint p = (android.graphics.Paint) fl.get(root);
                    if (p != null) p.setXfermode(null);
                }
            root.invalidate();
        } catch (Throwable t) {
            L.e("padding fill restore", t);
        }
    }

    static void killPaddingFill(View root) {
        // re-checked on every call (at most ~1/s): Gboard may hand the view a fresh Paint
        int n = 0;
        try {
            for (Class<?> k = root.getClass(); k != null && k != android.widget.FrameLayout.class; k = k.getSuperclass()) {
                for (java.lang.reflect.Field fl : k.getDeclaredFields()) {
                    if (fl.getType() != android.graphics.Paint.class || java.lang.reflect.Modifier.isStatic(fl.getModifiers())) continue;
                    fl.setAccessible(true);
                    android.graphics.Paint pt = (android.graphics.Paint) fl.get(root);
                    if (pt == null || pt.getXfermode() != null) continue;
                    pt.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST));
                    n++;
                }
            }
            if (n > 0) { root.invalidate(); L.d("gesture-bar fill disabled (" + n + " paint)"); }
            root.setTag(TAG_DONE + 8, Boolean.TRUE);
        } catch (Throwable t) {
            L.e("padding fill", t);
        }
    }

    private static void clearFills(View v, int depth) {
        Drawable bg = v.getBackground();
        String cls = v.getClass().getSimpleName();
        if (bg != null && !(bg instanceof BodyDrawable) && !(bg instanceof StripDrawable) && !cls.equals("KeyButtonView")) {      // buttons keep their ripple
            String what = cls + " " + bg.getClass().getSimpleName()
                    + (bg instanceof ColorDrawable ? String.format("#%08x", ((ColorDrawable) bg).getColor()) : "");
            if (navLogged.add(what)) L.d("ime nav fill cleared: " + what);
            v.setBackground(null);
        }
        if (v instanceof ViewGroup && depth < 4)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) clearFills(((ViewGroup) v).getChildAt(i), depth + 1);
    }

    private static View findByClass(View v, String name) {
        if (v.getClass().getName().equals(name)) return v;
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
                View r = findByClass(((ViewGroup) v).getChildAt(i), name);
                if (r != null) return r;
            }
        return null;
    }

    private static final java.util.HashSet<String> bottomLogged = new java.util.HashSet<>();

    /**
     * Every frame: Gboard briefly paints thin layout views at the bottom of the keyboard (the spacer
     * between the last key row and the navigation buttons) in its theme colour while switching
     * layouts (letters <-> numbers): a 1-3 frame white flash under the glass. Shallow layout views
     * only (keys are deeper and have their own guard); plain colour fills only.
     */
    static void clearBottomFills(View root, View v, int depth, float minTop, float maxH) {
        if (depth > 0 && v.getHeight() > 0 && v.getHeight() < maxH && v.getTag(TAG_DONE) == null
                && v.getWidth() >= root.getWidth() * 0.9f && !(v instanceof ViewGroup && ((ViewGroup) v).getChildCount() > 0)) {
            Drawable bg = v.getBackground();
            if (bg instanceof ColorDrawable && ((ColorDrawable) bg).getAlpha() > 0) {
                int[] l = new int[2];
                v.getLocationInWindow(l);
                int[] r = new int[2];
                root.getLocationInWindow(r);
                if (l[1] - r[1] >= minTop) {
                    String what = v.getClass().getSimpleName() + " " + idName(v) + " h=" + v.getHeight();
                    if (bottomLogged.add(what)) L.d("bottom fill cleared: " + what + String.format(" #%08x", ((ColorDrawable) bg).getColor()));
                    trace("bottomfill");
                    v.setBackground(null);
                }
            }
        }
        if (depth < 4 && v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) clearBottomFills(root, g.getChildAt(i), depth + 1, minTop, maxH);
        }
    }

    /** View-level part of the seamless bar (no window writes): safe every frame. */
    static void navBarViews(View root) {
        try {
            Window w = imeWindow != null ? imeWindow.get() : null;
            if (w == null) { navBar(root); return; }
            if (w.getDecorView() != root.getRootView()) return;
            clearImeNavFrame(w.getDecorView());
            if (root.getClass().getName().endsWith(".InputView")) killPaddingFill(root);
        } catch (Throwable t) {
            L.e("nav bar views", t);
        }
    }

    private static int navWrites;
    private static long navWritesAt;
    private static int navBurst;
    private static long navBurstAt;

    /**
     * Cheap per-frame / per-layout guard: clears any DecorView navigationBarBackground scrim and
     * re-applies transparent nav-bar window attributes whenever Gboard or the OEM (e.g. HyperOS on
     * initial open) resets them. Rate-limited only under a layout storm to avoid resize ping-pong.
     */
    static void enforceNavBar(View root) {
        try {
            Window w = imeWindow != null ? imeWindow.get() : null;
            if (w == null || w.getDecorView() != root.getRootView()) {
                navBar(root);
                return;
            }
            View decor = w.getDecorView();
            clearNavBarBackground(decor);
            int flags = w.getAttributes().flags;
            boolean dirty = (flags & WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS) == 0
                    || (flags & WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION) != 0
                    || w.getNavigationBarColor() != Color.TRANSPARENT
                    || w.getNavigationBarDividerColor() != Color.TRANSPARENT
                    || (android.os.Build.VERSION.SDK_INT >= 29 && w.isNavigationBarContrastEnforced());
            if (dirty) {
                long now = android.os.SystemClock.uptimeMillis();
                if (now - navBurstAt > 500) { navBurstAt = now; navBurst = 0; }
                if (++navBurst <= 12) navBar(root);
            }
        } catch (Throwable t) {
            L.e("enforce nav bar", t);
        }
    }

    static void navBar(View root) {
        try {
            Window w = imeWindow != null ? imeWindow.get() : null;
            if (w == null) {
                InputMethodService ims = findIms(root.getContext());
                if (ims == null || ims.getWindow() == null || ims.getWindow().getWindow() == null) return;
                w = ims.getWindow().getWindow();
                imeWindow = new WeakReference<>(w);
            }
            if (w.getDecorView() != root.getRootView()) {
                // a popup window, or a new keyboard window after the IME restarted: re-resolve once
                InputMethodService ims = findIms(root.getContext());
                Window nw = ims != null && ims.getWindow() != null ? ims.getWindow().getWindow() : null;
                if (nw == null || nw.getDecorView() != root.getRootView()) return;
                w = nw;
                imeWindow = new WeakReference<>(w);
            }
            clearImeNavFrame(w.getDecorView());
            if (root.getClass().getName().endsWith(".InputView")) killPaddingFill(root);
            int flags = w.getAttributes().flags;
            if ((flags & WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION) != 0)
                w.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);
            if ((flags & WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS) == 0)
                w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            if (w.getNavigationBarColor() != Color.TRANSPARENT) {
                w.setNavigationBarColor(Color.TRANSPARENT);
                long now = android.os.SystemClock.uptimeMillis();
                navWrites++;
                if (now - navWritesAt > 2000) { L.d("nav bar colour re-set x" + navWrites); navWrites = 0; navWritesAt = now; }
            }
            if (w.getNavigationBarDividerColor() != Color.TRANSPARENT) w.setNavigationBarDividerColor(Color.TRANSPARENT);
            if (android.os.Build.VERSION.SDK_INT >= 29 && w.isNavigationBarContrastEnforced())
                w.setNavigationBarContrastEnforced(false);
            clearNavBarBackground(w.getDecorView());
            android.view.WindowInsetsController ic = w.getInsetsController();
            if (ic != null) {
                int mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                int lc = labelColor(root.getContext());
                boolean darkIcons = lc != 0 ? (lc & 0xff) < 0x80 : !dark(root.getContext());
                int want = darkIcons ? mask : 0;
                if ((ic.getSystemBarsAppearance() & mask) != want) ic.setSystemBarsAppearance(want, mask);
            }
        } catch (Throwable t) {
            L.e("nav bar", t);
        }
    }

    static void removeUniversalBody(View v) {
        Drawable bg = v.getBackground();
        if (bg instanceof BodyDrawable) {
            ((BodyDrawable) bg).resetBlur();
            v.setBackground(null);
        }
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); i++) removeUniversalBody(group.getChildAt(i));
        }
    }

    static void resetSurfaceBlur(View v) {
        resetSurfaceBlur(v, true);
    }

    static void resetSurfaceBlur(View v, boolean includePanelKeys) {
        Drawable background = v.getBackground();
        if (background instanceof BodyDrawable) ((BodyDrawable) background).resetBlur();
        if (includePanelKeys && background instanceof KeyDrawable && ((KeyDrawable) background).panel)
            ((KeyDrawable) background).resetBlur();
        if (!(v instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) v;
        for (int i = 0; i < group.getChildCount(); i++) resetSurfaceBlur(group.getChildAt(i), includePanelKeys);
    }

    static void keyboardHidden(View root) {
        Haptics.cancel(root);
        Goo.cancel(root);
        Object keys = root.getTag(TAG_KEYS);
        if (keys instanceof ArrayList) for (Object entry : (ArrayList<?>) keys) {
            View key = (View) entry;
            Drawable bg = key.getBackground();
            boolean squashed = bg instanceof Probe && ((Probe) bg).resetPress();
            if (bg instanceof KeyDrawable) {
                squashed = ((KeyDrawable) bg).resetPress();
                GlassStyle.reglass(key);
            }
            if (squashed) Goo.restoreTransform(key);
            Universal.lens(key, 0f, 0, 0);
        }
    }

    static void makeWindowTranslucent(View root) {
        InputMethodService ims = findIms(root.getContext());
        Window w = null;
        if (ims != null && ims.getWindow() != null) w = ims.getWindow().getWindow();
        if (w != null && w.getDecorView() == root.getRootView()) {
            if (w.getDecorView().getTag(TAG_DONE + 7) != null) return;
            w.getDecorView().setTag(TAG_DONE + 7, Boolean.TRUE);
            w.setFormat(PixelFormat.TRANSLUCENT);
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            try {
                // let the keyboard window reach under the gesture bar (the glass continues there);
                // (Gboard pads its own keys above the gesture bar from the insets it receives)
                WindowManager.LayoutParams a = w.getAttributes();
                int fit = a.getFitInsetsTypes();
                int nav = android.view.WindowInsets.Type.navigationBars();
                if ((fit & nav) != 0) {
                    a.setFitInsetsTypes(fit & ~nav);
                    w.setAttributes(a);
                }
                // the decor fits system windows separately; without this the content still stops
                // above the gesture bar. Gboard pads its own keys from the insets it receives.
                w.setDecorFitsSystemWindows(false);
                L.d("ime window asked to extend under the navigation bar");
            } catch (Throwable t) { L.e("fit insets", t); }
            try {
                w.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);
                w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
                w.setNavigationBarColor(Color.TRANSPARENT);
                w.setNavigationBarDividerColor(Color.TRANSPARENT);
                if (android.os.Build.VERSION.SDK_INT >= 29) w.setNavigationBarContrastEnforced(false);
                w.getDecorView().setBackground(null);
                clearNavBarBackground(w.getDecorView());
            } catch (Throwable t) { L.e("nav bar", t); }
            L.d("ime window translucent, crossWindowBlur=" + (android.os.Build.VERSION.SDK_INT >= 31
                    && ((WindowManager) ims.getSystemService(Context.WINDOW_SERVICE)).isCrossWindowBlurEnabled()));
        } else {
            View r = root.getRootView();
            if (r != null && r.getBackground() != null
                    && (HonorGlass.available() || !(r.getBackground() instanceof BodyDrawable))) r.setBackground(null);
        }
    }

    static final int TAG_HOLD = 0x6c6b0019;

    /** End of the cold-start hold: fade the keyboard in (once per keyboard view). */
    static void reveal(final View root) {
        if (root.getTag(TAG_HOLD) == null) return;
        root.setTag(TAG_HOLD, null);
        root.animate().alpha(1f).setDuration(110).start();
    }

    static InputMethodService ims(Context c) { return findIms(c); }

    static InputMethodService findIms(Context c) {
        while (c != null) {
            if (c instanceof InputMethodService) return (InputMethodService) c;
            if (!(c instanceof ContextWrapper)) return null;
            c = ((ContextWrapper) c).getBaseContext();
        }
        return null;
    }
}
