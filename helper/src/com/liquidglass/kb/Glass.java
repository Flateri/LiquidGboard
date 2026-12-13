package com.liquidglass.kb;

import static com.liquidglass.kb.GlassBody.BodyDrawable;
import static com.liquidglass.kb.GlassBody.HonorBodyDrawable;
import static com.liquidglass.kb.GlassBody.applyBody;
import static com.liquidglass.kb.GlassBody.bodyHost;
import static com.liquidglass.kb.GlassBody.dockedAtBottom;
import static com.liquidglass.kb.GlassBody.glassOutsideRoot;
import static com.liquidglass.kb.GlassBody.keyBounds;
import static com.liquidglass.kb.GlassBody.lastPanel;
import static com.liquidglass.kb.GlassBody.universalNavStrip;
import static com.liquidglass.kb.GlassCandidates.isCandidate;
import static com.liquidglass.kb.GlassCaps.KeyDrawable;
import static com.liquidglass.kb.GlassCaps.Probe;
import static com.liquidglass.kb.GlassGeometry.ROW_CY;
import static com.liquidglass.kb.GlassGeometry.measureKeys;
import static com.liquidglass.kb.GlassGeometry.measureRows;
import static com.liquidglass.kb.GlassGeometry.resetHints;
import static com.liquidglass.kb.GlassHeader.attachSlider;
import static com.liquidglass.kb.GlassHeader.glassPills;
import static com.liquidglass.kb.GlassHeader.glassTabs;
import static com.liquidglass.kb.GlassHeader.headerFills;
import static com.liquidglass.kb.GlassHeader.headerTick;
import static com.liquidglass.kb.GlassHeader.hideLabel;
import static com.liquidglass.kb.GlassHeader.hideSpaceLabel;
import static com.liquidglass.kb.GlassHeader.isThemeButton;
import static com.liquidglass.kb.GlassHeader.lenses;
import static com.liquidglass.kb.GlassHeader.loggedFills;
import static com.liquidglass.kb.GlassHeader.pills;
import static com.liquidglass.kb.GlassHeader.ramblerShowing;
import static com.liquidglass.kb.GlassHeader.tabs;
import static com.liquidglass.kb.GlassHeader.tracks;
import static com.liquidglass.kb.GlassLabels.TAG_LBL;
import static com.liquidglass.kb.GlassLabels.TAG_RETRY;
import static com.liquidglass.kb.GlassLabels.detectTheme;
import static com.liquidglass.kb.GlassLabels.firstText;
import static com.liquidglass.kb.GlassLabels.labelColor;
import static com.liquidglass.kb.GlassLabels.mainText;
import static com.liquidglass.kb.GlassLabels.paintLabels;
import static com.liquidglass.kb.GlassLabels.recolor;
import static com.liquidglass.kb.GlassLabels.themeDark;
import static com.liquidglass.kb.GlassSkin.isEffect;
import static com.liquidglass.kb.GlassSkin.paintsShape;
import static com.liquidglass.kb.GlassSkin.stripBackgrounds;
import static com.liquidglass.kb.GlassStyle.TAG_CAP;
import static com.liquidglass.kb.GlassStyle.TAG_HINT_TRIES;
import static com.liquidglass.kb.GlassStyle.detectHints;
import static com.liquidglass.kb.GlassStyle.hintCurrent;
import static com.liquidglass.kb.GlassStyle.hintsOn;
import static com.liquidglass.kb.GlassStyle.placeHints;
import static com.liquidglass.kb.GlassStyle.sampleKey;
import static com.liquidglass.kb.GlassStyle.styleKey;
import static com.liquidglass.kb.GlassWindow.TAG_HOLD;
import static com.liquidglass.kb.GlassWindow.clearBottomFills;
import static com.liquidglass.kb.GlassWindow.imeNavFrame;
import static com.liquidglass.kb.GlassWindow.imeWindow;
import static com.liquidglass.kb.GlassWindow.makeWindowTranslucent;
import static com.liquidglass.kb.GlassWindow.navBar;
import static com.liquidglass.kb.GlassWindow.navBarAt;
import static com.liquidglass.kb.GlassWindow.navBarViews;
import static com.liquidglass.kb.GlassWindow.restorePaddingFill;
import static com.liquidglass.kb.GlassWindow.reveal;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.WeakHashMap;
import java.util.HashSet;

/**
 * Liquid glass for Gboard.
 *
 * Hooks (smali): InputView / popup views / SoftKeyView get onAttachedToWindow -> attach/popup/key.
 *
 * On MagicOS 11 everything is Honor's own system liquid glass ({@link HonorGlass}): the keyboard
 * slab, every key and every popup (key previews, accent pickers) is an HnLiquidGlassMaterial that
 * refracts the app behind the keyboard. Gboard's own theme fills are removed, not covered. On
 * other systems it falls back to a blur + drawn glass look.
 */
public final class Glass {
    static final String TAG = "LiquidKb";
    static final int TAG_DONE = 0x6c6b0001;
    static final int TAG_SIG = 0x6c6b0002;
    static final HashSet<String> dumpedRoots = new HashSet<>();
    static final ArrayList<WeakReference<View>> roots = new ArrayList<>();
    static int generation;
    private static SharedPreferences.OnSharedPreferenceChangeListener prefListener;

    private Glass() {}

    public static void ramblerWidget(View v) { GlassHeader.ramblerWidget(v); }

    public static void popup(View v) { GlassPopup.popup(v); }

    public static boolean keyBackground(View k, Drawable d) { return GlassStyle.keyBackground(k, d); }

    // ---------------------------------------------------------------- entry points

    public static void attach(final View root) {
        try {
            L.init(root.getContext());
            HonorGlass.forceUniversal = Prefs.b(root.getContext(), Prefs.UNIVERSAL);
            privacyDefaults(root.getContext());
            listenPrefs(root.getContext());
            Mic.init(root.getContext(), MIC_CHANGED);
            if (root.getTag(TAG_DONE) == null) {
                root.setTag(TAG_DONE, Boolean.TRUE);
                // cold start: Gboard's stock look would draw for a few frames before the glass is
                // in place (first open flickered). Keep the new keyboard view invisible until the
                // first glass pass succeeds, at most 350 ms, then fade it in.
                if (root.getClass().getName().endsWith(".InputView") && Prefs.b(root.getContext(), Prefs.GLASS_ON)) {
                    root.setTag(TAG_HOLD, Boolean.TRUE);
                    root.setAlpha(0f);
                    root.postDelayed(new Runnable() { @Override public void run() { reveal(root); } }, 350);
                }
                for (int i = roots.size() - 1; i >= 0; i--) if (roots.get(i).get() == null) roots.remove(i);
                roots.add(new WeakReference<>(root));
                final Runnable restyle = new Runnable() {
                    @Override public void run() {
                        if (!root.isAttachedToWindow() || root.getWindowVisibility() != View.VISIBLE) return;
                        try { apply(root); } catch (Throwable t) { L.e("apply failed", t); }
                    }
                };
                root.setTag(TAG_SIG, restyle);
                Runnable settle = () -> { styled.remove(root); restyle.run(); };
                Runnable refreshNav = () -> navBar(root);
                ViewTreeObserver.OnWindowVisibilityChangeListener visibility = new ViewTreeObserver.OnWindowVisibilityChangeListener() {
                    @Override public void onWindowVisibilityChanged(int vis) {
                        try {
                        if (root.getTag(TAG_POPUP_ROOT) == null)
                            Universal.light(root.getContext(), vis == View.VISIBLE && Prefs.b(root.getContext(), Prefs.GLASS_ON));
                        if (vis != View.VISIBLE) {
                            root.removeCallbacks(restyle);
                            root.removeCallbacks(settle);
                            root.removeCallbacks(refreshNav);
                            GlassWindow.keyboardHidden(root);
                            if (!HonorGlass.available()) GlassWindow.resetSurfaceBlur(root.getRootView());
                            return;
                        }
                        if (!HonorGlass.available()) {
                            UniversalSurface.watch(root);
                            GlassWindow.resetSurfaceBlur(root.getRootView());
                        }
                        if (root.getTag(TAG_POPUP_ROOT) == null && Prefs.b(root.getContext(), Prefs.GLASS_ON)) {
                            navBar(root);                                   // window bar colour: immediately on show
                            root.postDelayed(refreshNav, 50);
                            root.postDelayed(refreshNav, 160);
                            root.postDelayed(refreshNav, 300);
                        }
                        if (root.getTag(TAG_POPUP_ROOT) == null) Chips.attach(root);
                        // the window surface (and with it the window blur layer) is recreated on
                        // every show: force a full glass pass now and twice more as it settles
                        styled.remove(root);
                        root.setTag(TAG_SIG + 1, null);
                        if (root.getTag(TAG_STALE) != null) {         // settings changed while hidden: every key is re-glassed
                            root.setTag(TAG_STALE, null);
                            Object ks = root.getTag(TAG_KEYS);
                            if (ks instanceof ArrayList) for (Object k : (ArrayList<?>) ks) styled.remove(k);
                        }
                        root.post(restyle);
                        root.postDelayed(settle, 160);
                        root.postDelayed(settle, 450);
                        } catch (Throwable t) { L.e("window visibility", t); }
                    }
                };
                ViewTreeObserver.OnPreDrawListener draw = new ViewTreeObserver.OnPreDrawListener() {
                    @Override public boolean onPreDraw() {
                        try { guard(root, restyle); } catch (Throwable t) { L.e("frame guard", t); }
                        return true;
                    }
                };
                ViewTreeObserver.OnWindowFocusChangeListener windowFocus = new ViewTreeObserver.OnWindowFocusChangeListener() {
                    @Override public void onWindowFocusChanged(boolean hasFocus) {
                        try {
                            if (root.getTag(TAG_POPUP_ROOT) == null && root.getWindowVisibility() == View.VISIBLE
                                    && Prefs.b(root.getContext(), Prefs.GLASS_ON)) {
                                navBar(root);
                            }
                        } catch (Throwable t) { L.e("window focus", t); }
                    }
                };
                ViewTreeObserver.OnGlobalLayoutListener layout = new ViewTreeObserver.OnGlobalLayoutListener() {
                    @Override public void onGlobalLayout() {
                        // Freshly inflated keys (letters <-> ?123 <-> emoji, new header chips) would
                        // show Gboard's stock skin for the frames until the coalesced pass: global
                        // layout runs before this frame's draw, so glass them right now.
                        try {
                            if (root.getWindowVisibility() != View.VISIBLE || !Prefs.b(root.getContext(), Prefs.GLASS_ON)) return;
                            if (FloatHost.retired(root)) return;            // the IME window root taken for a popup: off for good
                            if (root.getTag(TAG_POPUP_ROOT) == null) GlassWindow.enforceNavBar(root);
                            long now = android.os.SystemClock.uptimeMillis();
                            // loop breaker: a pass that itself causes a layout (Gboard's resize
                            // overlay re-laid out every frame = the overlay jumped) backs off
                            if (now - layoutBurstAt > 500) { layoutBurstAt = now; layoutBurst = 0; }
                            boolean storm = layoutBurst > 10;
                            if (!storm && root.getWidth() > 0 && hasFresh((ViewGroup) root, root.getWidth())) {
                                // freshly inflated keys would show Gboard's stock skin: glass them now
                                layoutBurst++;
                                root.removeCallbacks(restyle);
                                trace("layout");
                                restyle.run();
                                return;
                            }
                            if (storm && loggedFills.add("layout storm")) L.d("layout storm: glass passes throttled");
                            // only when the tree really changed since our last pass: our own pass
                            // re-lays out (backgrounds, materials) and used to schedule the next one
                            // forever (25 passes/s, keyboard <-> resize popup ping-pong = flicker)
                            int ls = layoutSig(root, 0);
                            Object last = root.getTag(TAG_DONE + 10);
                            if (last instanceof Integer && (Integer) last == ls) return;
                            root.setTag(TAG_DONE + 10, ls);
                            // resized keys / panel animations: coalesce to one pass per 40 ms
                            // (250 ms while a layout storm lasts), plus a trailing one
                            root.removeCallbacks(restyle);
                            long gap = storm ? 250 : 40;
                            long wait = Math.max(0, gap - (now - lastApplyAt));
                            root.postDelayed(restyle, wait);
                        } catch (Throwable t) { L.e("layout pass", t); }
                    }
                };
                View.OnAttachStateChangeListener attached = new View.OnAttachStateChangeListener() {
                    private ViewTreeObserver observer;

                    @Override public void onViewAttachedToWindow(View v) {
                        observer = v.getViewTreeObserver();
                        observer.addOnWindowVisibilityChangeListener(visibility);
                        observer.addOnWindowFocusChangeListener(windowFocus);
                        observer.addOnPreDrawListener(draw);
                        observer.addOnGlobalLayoutListener(layout);
                        if (!HonorGlass.available()) UniversalSurface.watch(v);
                        if (v.getTag(TAG_POPUP_ROOT) == null && Prefs.b(v.getContext(), Prefs.GLASS_ON)) {
                            makeWindowTranslucent(v);
                            navBar(v);
                        }
                        v.post(restyle);
                    }

                    @Override public void onViewDetachedFromWindow(View v) {
                        if (observer != null && observer.isAlive()) {
                            observer.removeOnWindowVisibilityChangeListener(visibility);
                            observer.removeOnWindowFocusChangeListener(windowFocus);
                            observer.removeOnPreDrawListener(draw);
                            observer.removeOnGlobalLayoutListener(layout);
                        }
                        observer = null;
                        v.removeCallbacks(restyle);
                        v.removeCallbacks(settle);
                        v.removeCallbacks(refreshNav);
                        GlassWindow.keyboardHidden(v);
                        if (!HonorGlass.available()) GlassWindow.resetSurfaceBlur(v.getRootView());
                        try { if (v.getTag(TAG_POPUP_ROOT) == null) Universal.light(v.getContext(), false); } catch (Throwable ignored) {}
                        Chips.detach(v);
                    }
                };
                root.addOnAttachStateChangeListener(attached);
                if (root.isAttachedToWindow()) attached.onViewAttachedToWindow(root);
            }
            if (!HonorGlass.available() && root.isAttachedToWindow()) UniversalSurface.watch(root);
            root.post((Runnable) root.getTag(TAG_SIG));
            if (root.getTag(TAG_POPUP_ROOT) == null) Chips.attach(root);
        } catch (Throwable t) {
            L.e("attach failed", t);
        }
    }

    /** Dictation started/stopped: re-run the glass pass (glow + header keys) on live keyboards. */
    private static final Runnable MIC_CHANGED = new Runnable() {
        @Override public void run() {
            for (WeakReference<View> r : roots) {
                View root = r.get();
                if (root == null || !root.isAttachedToWindow()) continue;
                Object restyle = root.getTag(TAG_SIG);
                if (restyle instanceof Runnable) { root.removeCallbacks((Runnable) restyle); root.post((Runnable) restyle); }
                Object slab = root.getTag(TAG_SIG + 1);
                if (slab instanceof Rect && !((Rect) slab).isEmpty()) AiGlow.update(root, (Rect) slab, aiSeen || ramblerShowing() || Mic.listening());
            }
        }
    };

    static final int TAG_KEYS = 0x6c6b0013;
    private static long guardRanAt;
    private static final Rect floatNow = new Rect(), floatAsked = new Rect();

    /**
     * Last line of defence, before every frame: no key (or anything inside it) may draw Gboard's own
     * skin over the glass, whatever path Gboard used to set it (inner holders, state changes,
     * theme refresh, no layout pass). Inner fills are dropped on the spot; a key that lost its
     * glass entirely gets a synchronous glass pass (rate limited, so a stubborn view can't loop).
     */
    @SuppressWarnings("unchecked")
    /**
     * A dragged floating keyboard: move its glass in THIS frame. A full glass pass per position
     * landed a frame or more late = the glass stuttered / jumped after the keyboard.
     * Universal: the body drawable (its blur follows the drawable's bounds in the same frame).
     * Honor: the body material (set on the view) and the window blur's shape.
     */
    private static boolean dragMove(View root, Rect box) {
        try {
            if (HonorGlass.available()) {
                if (root.getTag(TAG_POPUP_ROOT) != null) return false;
                Context c = root.getContext();
                float dp = c.getResources().getDisplayMetrics().density;
                boolean dark = dark(c);
                RectF ws = new RectF(box);
                int[] rw = new int[2];
                root.getLocationInWindow(rw);
                ws.offset(rw[0], rw[1]);
                boolean win = HonorGlass.window(root, c, dark, GlassBody.lastPanel, false, ws, 28 * dp);
                boolean body = GlassBody.applyBody(root, GlassBody.lastPanel, new RectF(box), dark, dp);
                if (!win || !body) { styled.remove(root); return false; }   // surface not ready: the full pass repairs it
                root.setTag(TAG_SIG + 1, new Rect(box));
            } else {
                if (!(root.getBackground() instanceof BodyDrawable)) return false;
                ((BodyDrawable) root.getBackground()).setSlab(box);
                GlassBody.markBody(root, box);
            }
            AiGlow.update(root, box, lastAi);
            return true;
        } catch (Throwable t) {
            L.e("drag move", t);
            return false;
        }
    }

    private static void guard(View root, Runnable restyle) {
        if (root.getTag(FloatHost.TAG_STOOD) != null) { FloatHost.recover(root); return; }   // hidden while the floating layer owns the glass
        if (root.getWidth() == 0 || root.getWindowVisibility() != View.VISIBLE) return;
        Context c = root.getContext();
        if (!Prefs.b(c, Prefs.GLASS_ON)) return;
        if (root.getTag(TAG_POPUP_ROOT) == null) {
            // every frame: Gboard repaints the bar colour on each layout switch (letters <-> numbers),
            // a throttled check let it show for a few frames = flicker. The colour check is a field read.
            clearBottomFills(root, root, 0, root.getHeight() * 0.6f, 64 * root.getResources().getDisplayMetrics().density);
            // window attributes are NOT re-written per frame: Gboard re-applies its bar colour on every
            // layout and each window write re-laid out the keyboard: a ping-pong that made Gboard's
            // resize overlay jump. The strip itself is handled at view level (padding paint, spacer,
            // nav frame glass); the window colour is set on show only.
            Window nw = imeWindow != null ? imeWindow.get() : null;
            long nb = android.os.SystemClock.uptimeMillis();
            GlassWindow.enforceNavBar(root);
            if (!HonorGlass.available()) GlassBody.syncLightApp(root, dark(c), root.getResources().getDisplayMetrics().density);
            if (nw == null || nb - navBarAt > 1000) { navBarAt = nb; navBarViews(root); }
            else {
                // Gboard re-paints the bottom on layout changes: catch it before this frame draws
                View nf = imeNavFrame != null ? imeNavFrame.get() : null;
                if (nf != null && nf.getBackground() != null && !(nf.getBackground() instanceof BodyDrawable)) navBarViews(root);
            }
        }
        if (root.getTag(TAG_POPUP_ROOT) == null) {
            try { headerTick(root); } catch (Throwable t) { L.e("header tick", t); }
            // a floating keyboard is dragged / resized with setX / setY: no layout pass, so the glass
            // stayed put until release. Its frame is checked every frame (two location reads); a move
            // asks for one glass pass per new position, at most one every 32 ms
            if (Floating.active() && Floating.current(root, floatNow)) {
                Object last = root.getTag(TAG_SIG + 1);
                if (!floatNow.equals(last) && dragMove(root, floatNow)) {
                    root.removeCallbacks(restyle);
                    root.postDelayed(restyle, 150);              // one full pass once the drag rests
                } else if (!floatNow.equals(last) && !floatNow.equals(floatAsked)) {
                    floatAsked.set(floatNow);
                    root.removeCallbacks(restyle);
                    root.postDelayed(restyle, Math.max(0, 32 - (android.os.SystemClock.uptimeMillis() - lastApplyAt)));
                }
            }
        }
        Drawable rb = root.getBackground();
        if (rb != null && !(rb instanceof BodyDrawable) && !(rb instanceof HonorBodyDrawable) && HonorGlass.available()) root.setBackground(null);
        Object o = root.getTag(TAG_KEYS);
        if (!(o instanceof ArrayList)) return;
        boolean lost = false;
        boolean honor = HonorGlass.available();
        int lc = honor ? labelColor(c) : 0;
        for (View k : (ArrayList<View>) o) {
            if (k.getWidth() == 0 || !k.isAttachedToWindow() || k.getVisibility() != View.VISIBLE) continue;
            Drawable bg = k.getBackground();
            if (!(bg instanceof Probe) && !(bg instanceof KeyDrawable)) {
                if (!lost) lostWhat = k.getClass().getSimpleName() + " " + idName(k) + " bg=" + (bg == null ? "null" : bg.getClass().getSimpleName());
                lost = true;
                continue;
            }
            if ((honor || !GlassHeader.inHeader(k) || !GlassHeader.wideHeaderKey(k)) && k instanceof ViewGroup && (innerFill((ViewGroup) k) || (k.getForeground() != null && paintsShape(k.getForeground(), 0)))) { trace("strip " + idName(k)); stripBackgrounds(k); }
            if (!honor) {
                GlassStyle.reconcileUniversalKey(k, bg instanceof KeyDrawable ? (KeyDrawable) bg : null, dark(c));
                continue;
            }
            Object ls = k.getTag(TAG_LBLOBJ);
            if (ls != null && k.getTag(TAG_CAP) != null) {
                TextView mt = mainText(k);
                Object now = mt != null ? mt.getText() : null;
                if (now != ls && (now == null || !now.toString().equals(ls.toString()))) {
                    styled.remove(k);                       // new label at the same key size: re-centre its cap
                    k.setTag(TAG_LBLOBJ, null);
                    relabel = true;
                }
            }
            Object kc = k.getTag(TAG_CAP);
            if (kc instanceof RectF && !hintCurrent(k, (RectF) kc)) placeHints(k, (RectF) kc, k.getResources().getDisplayMetrics().density);
            if (honor && (lc != 0 || k.getTag(TAG_LBL) != null)) labelCheck(k, lc);
        }
        if (!honor) {
            GlassHeader.styleUniversalLabels(root, GlassLabels.universalColor(dark(c)));
            Chips.recolor(root, dark(c));
        }
        if (relabel) {
            relabel = false;
            root.removeCallbacks(restyle);
            root.post(restyle);
        }
        if (lost) {
            long now = android.os.SystemClock.uptimeMillis();
            if (now - guardRanAt < 120) return;
            guardRanAt = now;
            root.removeCallbacks(restyle);
            trace("guard lost " + lostWhat);
            restyle.run();
        }
    }

    private static String lostWhat;
    private static boolean relabel;
    static final int TAG_LBLOBJ = 0x6c6b001f;
    private static int traceN;
    private static long traceAt;
    private static final java.util.HashMap<String, Integer> traceWhy = new java.util.HashMap<>();

    /** Diagnostics: how often and why the glass pass is re-run (logs once per second when busy). */
    static void trace(String why) {
        traceN++;
        Integer c = traceWhy.get(why);
        traceWhy.put(why, c == null ? 1 : c + 1);
        long now = android.os.SystemClock.uptimeMillis();
        if (now - traceAt > 1000) {
            if (traceN > 3) L.d("churn x" + traceN + "/s " + traceWhy);
            traceN = 0;
            traceWhy.clear();
            traceAt = now;
        }
    }

    /** Cheap per-frame check: first label off colour -> repaint the key's labels. */
    private static void labelCheck(View k, int lc) {
        TextView t = firstText(k);
        boolean off = t != null && lc != 0 && t.getCurrentTextColor() != lc;
        if (off || (lc == 0 && k.getTag(TAG_LBL) != null)) {
            trace("label");
            paintLabels(k, lc);
            k.setTag(TAG_LBL, lc != 0 ? Boolean.TRUE : null);   // key-level marker: labels were recoloured
        } else if (lc != 0 && k.getTag(TAG_LBL) == null) {
            paintLabels(k, lc);                                     // icons-only keys (shift, delete, mic)
            k.setTag(TAG_LBL, Boolean.TRUE);
        }
    }

    private static boolean innerFill(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (GlassSkin.isDivider(ch)) continue;
            if (ch.getBackground() != null && !ch.getClass().getName().endsWith("CardView")) return true;
            if (ch instanceof ViewGroup && !(ch instanceof TextView) && innerFill((ViewGroup) ch)) return true;
        }
        return false;
    }

    /** A visible key the glass pass would style that still wears Gboard's skin (or none of ours). */
    /** Cheap structural signature: views, visibility and sizes (not backgrounds / colours). */
    private static int layoutSig(View v, int depth) {
        return layoutSig(v, depth, !HonorGlass.available());
    }

    private static int layoutSig(View v, int depth, boolean universal) {
        int h = v.getVisibility() * 31 + v.getWidth() * 7 + v.getHeight();
        if (universal) {
            h = 31 * (31 * h + v.getLeft()) + v.getTop();
            h = 31 * h + v.getClass().hashCode();
            if (v.getClass().getName().endsWith("SoftKeyView")) return h;
        }
        if (v instanceof ViewGroup && depth < 10) {
            ViewGroup g = (ViewGroup) v;
            if (!universal) h = h * 31 + g.getChildCount();
            for (int i = 0; i < g.getChildCount(); i++) {
                View child = g.getChildAt(i);
                if (universal && (!(child instanceof ViewGroup) || isCandidate(child))) continue;
                h = h * 31 + layoutSig(child, depth + 1, universal);
            }
        }
        return h;
    }

    private static long layoutBurstAt;
    private static int layoutBurst;

    /** Keys still wearing Gboard's own skin (newly inflated), not merely resized. */
    private static boolean hasFresh(ViewGroup g, int rootW) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v.getVisibility() != View.VISIBLE) continue;
            if (v.getClass().getName().endsWith("SoftKeyView")) {
                if (v.getWidth() == 0 || v.getHeight() == 0) continue;
                if (!(v.getWidth() < rootW * 0.7f || isCandidate(v))) continue;
                Drawable bg = v.getBackground();
                if (!(bg instanceof Probe) && !(bg instanceof KeyDrawable)) return true;
            } else if (v instanceof ViewGroup) {
                if (hasFresh((ViewGroup) v, rootW)) return true;
            }
        }
        return false;
    }

    private static boolean hasUnstyled(ViewGroup g, int rootW) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v.getVisibility() != View.VISIBLE) continue;
            if (v.getClass().getName().endsWith("SoftKeyView")) {
                if (v.getWidth() == 0 || v.getHeight() == 0) continue;
                if (!(v.getWidth() < rootW * 0.7f || isCandidate(v))) continue;
                Drawable bg = v.getBackground();
                if (!(bg instanceof Probe) && !(bg instanceof KeyDrawable)) return true;
                if (bg instanceof Probe && sizeChanged(v)) return true;
            } else if (v instanceof ViewGroup) {
                if (hasUnstyled((ViewGroup) v, rootW)) return true;
            }
        }
        return false;
    }

    /** Key resized since its glass was shaped (Gboard reuses key views across layouts). */
    private static boolean sizeChanged(View k) {
        String s = styled.get(k);
        if (s == null) return true;
        int x = s.lastIndexOf(':' + "" + k.getWidth() + "x" + k.getHeight() + ":");
        return x < 0;
    }

    /** Every SoftKeyView: if it lives outside the main keyboard (a popup window), glass that window. */
    public static void key(View k) {
        try {
            View root = k.getRootView();
            if (root != null) {
                // the keyboard's own window, beside the InputView: Gboard's floating layer, a keyboard root
                View layer = FloatHost.layerOf(k);
                if (layer != null) {
                    if (layer.getTag(TAG_DONE) == null) {
                        if (root.getTag(TAG_DONE) != null && root.getTag(TAG_POPUP_ROOT) != null) FloatHost.retire(root);
                        layer.setTag(FloatHost.TAG_HOST, Boolean.TRUE);
                        layer.setTag(TAG_POPUP_ROOT, Boolean.TRUE);   // until its first pass sees it float
                        L.d("floating layer found: " + layer.getClass().getSimpleName() + " " + layer.getWidth() + "x" + layer.getHeight());
                        attach(layer);
                    }
                    return;
                }
            }
            if (root != null && root.getTag(TAG_DONE) == null && !(isInInputView(k))) {
                root.setTag(TAG_POPUP_ROOT, Boolean.TRUE);
                attach(root);
            }
        } catch (Throwable t) {
            L.e("key hook failed", t);
        }
    }

    static boolean isInInputView(View v) {
        for (Object p = v.getParent(); p instanceof View; p = ((View) p).getParent()) {
            if (((View) p).getTag(TAG_DONE) != null) return true;
        }
        return false;
    }

    /** Smart contrast flipped: restyle everything and recolour the labels. */
    static void contrastChanged(View root) {
        generation++;
        root.removeCallbacks((Runnable) root.getTag(TAG_SIG));
        root.post((Runnable) root.getTag(TAG_SIG));
    }

    private static void listenPrefs(Context c) {
        if (prefListener != null) return;
        prefListener = new SharedPreferences.OnSharedPreferenceChangeListener() {
            @Override public void onSharedPreferenceChanged(SharedPreferences sp, String key) {
                generation++;
                for (WeakReference<View> w : roots) {
                    View r = w.get();
                    if (r != null && r.isAttachedToWindow()) {
                        // a slider changed in the settings page: the keyboard window is hidden, its surface
                        // gone, so glass applied to the keys now never reaches the compositor, yet the keys
                        // are marked as styled for the new generation. Re-glass every key when it is shown.
                        if (r.getWindowVisibility() != View.VISIBLE) r.setTag(TAG_STALE, Boolean.TRUE);
                        r.removeCallbacks((Runnable) r.getTag(TAG_SIG));
                        r.post((Runnable) r.getTag(TAG_SIG));
                    }
                }
            }
        };
        Prefs.get(c).registerOnSharedPreferenceChangeListener(prefListener);
        try {
            android.database.ContentObserver obs = new android.database.ContentObserver(new android.os.Handler(android.os.Looper.getMainLooper())) {
                @Override public void onChange(boolean self) {
                    SystemGlass.invalidate();
                    L.d("system glass changed: " + SystemGlass.describe(appCtx));
                    prefListener.onSharedPreferenceChanged(null, "system");
                }
            };
            appCtx = c.getApplicationContext();
            for (String k : SystemGlass.KEYS) {
                c.getContentResolver().registerContentObserver(android.provider.Settings.System.getUriFor(k), false, obs);
            }
            L.d("system glass: " + SystemGlass.describe(c));
        } catch (Throwable t) {
            L.e("system glass observer failed", t);
        }
    }

    private static Context appCtx;

    private static final int TAG_STALE = 0x6c6b0031;
    static final int TAG_POPUP_ROOT = 0x6c6b0011;


    /**
     * Set once Gboard's preferences are readable.
     */
    private static boolean privacyDone;

    /** "Improve for everyone" (federated training) and usage statistics off. */
    private static void privacyDefaults(Context c) {
        if (privacyDone) return;
        try {
            SharedPreferences gp = c.getApplicationContext().getSharedPreferences(c.getPackageName() + "_preferences", Context.MODE_PRIVATE);
            privacyDone = true;   // set only once Gboard's prefs were readable (not before first unlock)
            // once per install: a user who turns them back on keeps their choice
            if (!gp.getBoolean("lkb_privacy_defaults_done", false)) {
                gp.edit().putBoolean("user_enable_federated_training", false).putBoolean("enable_user_metrics", false)
                        .putBoolean("lkb_privacy_defaults_done", true).apply();
                L.d("privacy: federated training + usage metrics off");
            }
        } catch (Throwable t) {
            L.e("privacy defaults", t);
        }
    }

    /** Follow the active Gboard theme, falling back to system night mode. */
    static boolean dark(Context c) {
        // adaptive labels on: letters pick their own colour from the app behind, so the glass no
        // longer has to follow Gboard's light/dark theme. Always the clear (smoky) glass: Gboard's
        // light theme made it milky whenever system dark mode was off.
        if (Prefs.b(c, Prefs.ADAPT_COLOR) && HonorGlass.available()) return true;
        if (themeDark != null) return themeDark;
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    // ---------------------------------------------------------------- main keyboard

    static final WeakHashMap<View, String> styled = new WeakHashMap<>();
    private static boolean lastAi;   // the main keyboard's AI state, for the drag fast path
    static boolean panelShowing, aiSeen;

    /** Gboard's toolbar customise panel is open (tools are being rearranged by dragging). */
    static boolean toolbarEditing() {
        return panelShowing;
    }
    private static int treeSig;

    private static long lastApplyAt;
    private static WeakReference<View> springRoot;

    private static void apply(View root) {
        trace(root.getTag(TAG_POPUP_ROOT) != null ? "apply popup" : "apply");
        if (!(root instanceof ViewGroup) || root.getWidth() == 0) return;
        Rect floatBox = new Rect();
        boolean[] hostFloats = new boolean[1];
        if (!FloatHost.gate(root, floatBox, hostFloats)) return;   // another root owns the keyboard glass
        if (root.getTag(TAG_POPUP_ROOT) == null && root.getTag(FloatHost.TAG_HOST) == null) FloatHost.reconcile(root);
        lastApplyAt = android.os.SystemClock.uptimeMillis();
        if (root.getTag(TAG_POPUP_ROOT) == null) floatAsked.setEmpty();   // this pass answers any pending drag request
        if (root.getHeight() != lastRootH) {
            lastRootH = root.getHeight();
            L.d("root h=" + lastRootH + " padBottom=" + root.getPaddingBottom());
        }
        Context c = root.getContext();
        geometryCheck(root, c);
        String rootName = root.getClass().getName();
        if (dumpedRoots.add(rootName + root.getWidth())) {
            L.d("---- tree of " + rootName + " ----");
            dump(root, 0);
        }
        if (!Prefs.b(c, Prefs.GLASS_ON)) {
            if (!HonorGlass.available() && root.getBackground() instanceof BodyDrawable) {
                GlassWindow.removeUniversalBody(root.getRootView());
            }
            // glass turned off: Gboard's own label colours back, no backdrop sampling
            Tint.stop();
            DarkMode.sync(c);
            PanelClip.off();
            PulseHalo.off();
            SlabClip.off(root);
            Universal.light(c, false);
            FieldColor.paintAll(0);
            if (HonorGlass.available()) recolor(root);
            else GlassLabels.paintUniversal(root, 0);
            restorePaddingFill(root);
            GlassWindow.restoreNavBarBackground(root);
            Object ks = root.getTag(TAG_KEYS);
            if (ks instanceof ArrayList) for (Object k : (ArrayList<?>) ks) if (k instanceof View) {
                resetHints((View) k);
                if (HonorGlass.available()) HonorGlass.clear((View) k);
            }
            if (HonorGlass.available()) { HonorGlass.clear(root); HonorGlass.clear(bodyHost(root)); }
            styled.remove(root);
            if (ks instanceof ArrayList) for (Object k : (ArrayList<?>) ks) if (k instanceof View && "space".equals(Haptics.kind((View) k))) hideLabel((View) k, false);
            return;
        }
        if (!Prefs.b(c, Prefs.ADAPT_COLOR)) Tint.stop();
        DarkMode.sync(c);
        float dp = c.getResources().getDisplayMetrics().density;
        boolean honor = HonorGlass.available();

        makeWindowTranslucent(root);

        Rect slab = new Rect();
        ArrayList<View> keys = new ArrayList<>();
        panelShowing = false;
        aiSeen = false;
        treeSig = 0;
        tabs.clear();
        pills.clear();
        lenses.clear();
        tracks.clear();
        hideSpaceLabel = Prefs.b(c, Prefs.HIDE_SPACE_LABEL);
        // floating keyboard: a frame inside the full-screen IME window; its width is the skin width
        // (a small floating keyboard kept Gboard's own frame fill: under 0.6 of the window it wasn't "wide")
        boolean floating = root.getTag(FloatHost.TAG_HOST) != null ? hostFloats[0]
                : root.getTag(TAG_POPUP_ROOT) == null && Floating.detect(root, Floating.holder((ViewGroup) root), floatBox);
        skinW = floating ? floatBox.width() : keyboardWidth(root);
        walk((ViewGroup) root, root, slab, keys, false);
        if (root.getTag(TAG_POPUP_ROOT) == null) detectTheme(keys, !honor && panelShowing);
        boolean dark = dark(c);
        // The glass slab hugs the keyboard: from just above the topmost key / toolbar icon to the
        // bottom. Gboard sometimes adds full-screen layers (expanded toolbar panel); those must
        // never pull the glass up over the app.
        // Gboard's keyboard_holder wraps whatever is showing (letters, emoji grid, panels); keys
        // alone miss the emoji grid. Union both, and never accept something near full screen.
        int screenH = root.getResources().getDisplayMetrics().heightPixels;
        Rect content = new Rect();
        keyBounds((ViewGroup) root, root, content);
        View holder = findById(root, "keyboard_holder");
        // the holder only when there are no keys to hug (emoji / GIF panels): in resize mode Gboard
        // stretches it above the keyboard, and the slab jumped between the two edges (flicker)
        if (holder != null && holder.getVisibility() == View.VISIBLE && holder.getHeight() > 0
                && holder.getHeight() < screenH * 0.8f) {
            Rect hr = new Rect();
            holder.getDrawingRect(hr);
            ((ViewGroup) root).offsetDescendantRectToMyCoords(holder, hr);
            content.union(hr);
        }
        View hdrView = findById(root, "keyboard_header_view_holder");
        if (hdrView != null && hdrView.getVisibility() == View.VISIBLE && hdrView.getHeight() > 0
                && hdrView.getHeight() < screenH * 0.25f) {
            Rect hr = new Rect();
            hdrView.getDrawingRect(hr);
            ((ViewGroup) root).offsetDescendantRectToMyCoords(hdrView, hr);
            if (hr.top >= 0 && root.getHeight() - hr.top < screenH * 0.8f) content.union(hr);
        }
        if (!content.isEmpty() && root.getHeight() - content.top > screenH * 0.8f && holder != null) {
            // a stray key far up (hidden placeholder): trust the holder only
            Rect hr = new Rect();
            holder.getDrawingRect(hr);
            ((ViewGroup) root).offsetDescendantRectToMyCoords(holder, hr);
            content.set(hr);
        }
        if (!content.isEmpty() && root.getHeight() - content.top < screenH * 0.85f) {
            slab.set(0, Math.max(0, content.top), root.getWidth(), root.getHeight());   // no overhang above the keyboard
        } else if (!slab.isEmpty()) {
            slab.bottom = Math.max(slab.bottom, root.getHeight());
            if (slab.height() > screenH * 0.6f) slab.setEmpty();
        }
        // Floating: the glass is the floating frame (keys + drag handle), both paths. Honor used the
        // full width down to the screen's bottom = window blur and body glass over the whole screen;
        // universal hugged the keys only (the drag handle sat on the bare app).
        if (floating) slab.set(floatBox);
        // No slab this pass (transient layouts): hold the last one. An empty shape means "the whole
        // view" to the window blur and the body material, and the IME window is full screen.
        if (slab.isEmpty() && root.getTag(TAG_POPUP_ROOT) == null) {
            Object prev = root.getTag(TAG_SIG + 1);
            if (prev instanceof Rect && !((Rect) prev).isEmpty()) slab.set((Rect) prev);
        }
        stripSolidBars((ViewGroup) root);

        // few key caps (emoji grid, toolbar panel) = the slab itself must carry the frost
        boolean panel = keys.size() < 14 || panelShowing;
        if (root.getTag(TAG_POPUP_ROOT) == null) lastPanel = panel;
        if (honor && root.getTag(TAG_POPUP_ROOT) == null) {     // adaptive tint follows the main keyboard only
            if (!panel) Tint.start(root, sampleKey(root, keys, slab));
            else if (!Tint.running()) Tint.start(root, null);    // keep the key's last reading while a panel covers the keys

        }
        boolean ai = aiSeen || ramblerShowing() || Mic.listening();
        if (root.getTag(TAG_POPUP_ROOT) == null) lastAi = ai;
        try { headerFills(root, dark, dp); } catch (Throwable t) { L.e("header fills", t); }
        if (root.getTag(TAG_POPUP_ROOT) == null) {     // glow + chips live on the main keyboard only
            try { AiGlow.update(root, slab, ai); } catch (Throwable t) { L.e("ai glow", t); }
            try { Chips.attach(root); } catch (Throwable t) { L.e("chips", t); }
        }
        String sig = generation + ":" + dark + ":" + panel;
        if (DEBUG_TREES && dumpedRoots.size() < 60 && dumpedRoots.add("sig:" + treeSig)) {
            L.d("---- tree (structure changed, ai=" + aiSeen + ", " + keys.size() + " keys) ----");
            dump(root, 0);
        } else if (dumpedRoots.add("mode:" + panel + ":" + keys.size() / 5)) {
            L.d("---- tree (" + (panel ? "panel" : "keys") + " mode, " + keys.size() + " keys) ----");
            dump(root, 0);
        }
        if (honor) {
            // the idle floating layer (apps grid over the docked keyboard) never touches the window
            if (!FloatHost.idle(root) && (!sig.equals(styled.get(root)) || slabChanged(root, slab))) {
                // bottom edge runs past the screen: the display's own rounded corner cuts it (no second,
                // tighter corner of ours inside the screen's curve)
                RectF ws = slab.isEmpty() ? null : new RectF(slab);
                if (ws != null && !floating && dockedAtBottom(root, slab)) ws.bottom += 600;   // floating keyboard keeps its own corners
                if (ws != null) {                                    // the window's shape counts from the window, not the root
                    int[] rw = new int[2];
                    root.getLocationInWindow(rw);
                    ws.offset(rw[0], rw[1]);
                }
                boolean win, body;
                boolean bigWindow = root.getTag(TAG_POPUP_ROOT) != null && root.getWidth() * (long) root.getHeight()
                        > 0.4 * root.getResources().getDisplayMetrics().widthPixels * (long) root.getResources().getDisplayMetrics().heightPixels;
                if (bigWindow) Floating.diagnoseWindow(root, keys.size());
                if (ws == null && (root.getTag(TAG_POPUP_ROOT) == null || bigWindow)) {
                    // nothing to hug yet: no glass at all (a null shape = the whole full-screen window)
                    if (!Floating.active()) HonorGlass.windowOff(root);   // a floating layer may own the window
                    HonorGlass.clear(root);
                    win = body = true;
                } else {
                    win = HonorGlass.window(root, c, dark, panel, false, ws, 28 * dp);
                    RectF r = slab.isEmpty() ? null : new RectF(slab);
                    // the body reaches the screen's bottom edge (the keyboard window's): it covers the strip
                    // behind the nav buttons too, and its rim (and the AI rainbow) wraps round the bottom
                    body = applyBody(root, panel, r, dark, dp);
                }
                root.setTag(TAG_SIG + 1, new Rect(slab));
                if (root.getTag(TAG_POPUP_ROOT) == null) {
                    Chips.reposition(root);
                    // floating: no clip (it would lag a dragged keyboard by a frame and cut it off)
                    if (floating) SlabClip.off(root);
                    else SlabClip.update(root, slab, 28 * dp, dockedAtBottom(root, slab));
                }
                if (win && body) { styled.put(root, sig); root.setTag(TAG_RETRY, null); reveal(root); }
                else {
                    // surface not ready: retry, but one pending retry at a time and at most 8 in a row
                    Object n = root.getTag(TAG_RETRY);
                    int tries = n instanceof Integer ? (Integer) n : 0;
                    if (tries < 8) {
                        root.setTag(TAG_RETRY, tries + 1);
                        root.postDelayed(new Runnable() { @Override public void run() { styled.remove(root); Object rs = root.getTag(TAG_SIG); if (rs instanceof Runnable) ((Runnable) rs).run(); } }, 120);
                    } else {
                        styled.put(root, sig);
                    }
                }
                glassOutsideRoot(root, dark, panel, dp);
                L.d("body glass slab=" + slab + " keys=" + keys.size());
            }
            if (root.getBackground() != null && !(root.getBackground() instanceof HonorBodyDrawable) && !(root.getBackground() instanceof ColorDrawable
                    && ((ColorDrawable) root.getBackground()).getColor() == Color.TRANSPARENT)) {
                root.setBackground(null);
            }
        } else {
            Drawable bg = root.getBackground();
            BodyDrawable body = bg instanceof BodyDrawable ? (BodyDrawable) bg : null;
            if (root.getTag(TAG_POPUP_ROOT) != null && root.getWidth() * (long) root.getHeight()
                    > 0.4 * root.getResources().getDisplayMetrics().widthPixels * (long) root.getResources().getDisplayMetrics().heightPixels)
                Floating.diagnoseWindow(root, keys.size());
            if (root.getTag(TAG_POPUP_ROOT) != null) {
                // a popup window (accent picker: its accents are key views): GlassPopup glasses the
                // bubble itself; a body slab round the accent keys drew a second, misaligned box inside it
                if (body != null) { body.resetBlur(); root.setBackground(null); }
                body = null;
            } else {
            if (body == null || body.dark != dark) {
                navBar(root);
                if (body != null) body.resetBlur();                  // the old blur drawable leaves with it
                body = new BodyDrawable(root, dark, dp);
                root.setBackground(body);
            }
            boolean docked = !floating && dockedAtBottom(root, slab);   // floating keeps all four corners
            body.setPanel(panel);
            body.setDocked(docked);
            body.setLightApp(dark && LightApps.isActiveLight(c));
            body.setSlab(slab);
            GlassBody.markBody(root, slab);
            Chips.reposition(root);
            if (floating) SlabClip.off(root);                         // a clip would lag a dragged keyboard
            else SlabClip.update(root, slab, 26 * dp, docked);
            try { universalNavStrip(root, dark, dp); } catch (Throwable t) { L.e("nav strip", t); }
            }
            reveal(root);
        }

        try { glassPills(dark, dp, sig); } catch (Throwable t) { L.e("pills", t); }
        try { glassTabs(root, dark); } catch (Throwable t) { L.e("tabs", t); }
        try { for (ViewGroup t : tracks) attachSlider(t); } catch (Throwable t) { L.e("slider", t); }   // universal: the category lens (Slider draws it)

        try { clipUnderBar((ViewGroup) root, keys, panel); } catch (Throwable t) { L.e("clip under bar", t); }

        boolean keyGlass = Prefs.b(c, Prefs.KEY_GLASS);
        if (root.getTag(TAG_POPUP_ROOT) == null) {
            measureKeys(keys);
            measureRows(root, keys);
            if (!hintsOn && detectHints(keys)) { hintsOn = true; L.d("symbol hints on: tighter key corners"); }
        }
        final String ksigBase = (honor ? sig : dark + ":" + keyGlass + ":" + dp) + (hintsOn ? ":hints" : "");
        if (!honor) GlassHeader.styleUniversalLabels(root, GlassLabels.universalColor(dark));
        if (root.getTag(TAG_POPUP_ROOT) == null) {
            if (honor || springRoot == null || springRoot.get() != root || !keys.equals(root.getTag(TAG_KEYS))) {
                Goo.setKeys(keys);
                Universal.setKeys(keys);
                springRoot = new WeakReference<>(root);
            }
        }   // a popup's keys must not replace the board's (liquid merge)
        int lc = honor ? labelColor(c) : 0;
        for (View k : keys) {
            try { styleKey(k, honor && keyGlass, keyGlass, dark, dp, ksigBase); } catch (Throwable t) { L.e("style key", t); }
            if (lc != 0) { paintLabels(k, lc); k.setTag(TAG_LBL, Boolean.TRUE); }
        }
        root.setTag(TAG_KEYS, keys);
        if (!honor) root.setTag(TAG_DONE + 10, layoutSig(root, 0));
    }


    private static void clipUnderBar(ViewGroup root, ArrayList<View> keys, boolean panel) {
        PanelClip.update(root, keys, tracks, panel);   // grids clipped between the category row and the bottom bar
    }

    private static int topIn(ViewGroup root, View v) {
        Rect r = new Rect();
        v.getDrawingRect(r);
        root.offsetDescendantRectToMyCoords(v, r);
        return r.top;
    }

    /** Gboard paints a solid #181920 spacer under the keys (nav-bar padding); clear any such fill. */
    private static void stripSolidBars(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (GlassSkin.isDivider(v)) continue;
            Drawable bg = v.getBackground();
            if (bg instanceof ColorDrawable && Color.alpha(((ColorDrawable) bg).getColor()) > 0) v.setBackground(null);
            if (v instanceof ViewGroup && !v.getClass().getName().endsWith("SoftKeyView")) stripSolidBars((ViewGroup) v);
        }
    }

    static View findById(View v, String name) {
        try {
            if (v.getId() != View.NO_ID && name.equals(idName(v))) return v;
        } catch (Throwable ignored) {}
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View r = findById(g.getChildAt(i), name);
                if (r != null) return r;
            }
        }
        return null;
    }

    /** Keys stay above the gesture bar: pad by its height; the glass slab still reaches the bottom. */
    private static int lastRootH;
    private static String lastGeometry;
    private static final int TAG_GEOMETRY = 0x6c6b0055;

    /**
     * Fold / unfold, rotation, display or window size change: Gboard re-lays its keys, often at the
     * same key size with labels and hints moved inside. Every per-key cache (caps measured from the
     * labels, hint placement, row levels) is keyed by size and stayed stale until a restart (period
     * and comma/emoji keys out of place on foldables). Start clean, as a restart would.
     */
    private static void geometryCheck(View root, Context c) {
        android.content.res.Configuration cf = c.getResources().getConfiguration();
        String g = root.getWidth() + ":" + cf.screenWidthDp + "x" + cf.screenHeightDp + ":" + cf.smallestScreenWidthDp
                + ":" + cf.densityDpi + ":" + cf.orientation;
        boolean honor = HonorGlass.available();
        Object previous = honor ? lastGeometry : root.getTag(TAG_GEOMETRY);
        if (g.equals(previous)) return;
        if (honor) lastGeometry = g;
        else root.setTag(TAG_GEOMETRY, g);
        if (previous == null) return;
        if (honor) generation++;
        if (honor) ROW_CY.clear();
        Object o = root.getTag(TAG_KEYS);
        if (o instanceof ArrayList) for (Object k : (ArrayList<?>) o) {
            if (!(k instanceof View)) continue;
            resetHints((View) k);
            ((View) k).setTag(TAG_HINT_TRIES, null);
            if (!honor) {
                styled.remove((View) k);
                ROW_CY.remove((View) k);
            }
        }
        L.d("geometry changed (" + g + "): per-key caches cleared, full restyle");
    }

    private static boolean slabChanged(View root, Rect slab) {
        Object o = root.getTag(TAG_SIG + 1);
        return !(o instanceof Rect) || !o.equals(slab);
    }

    /** Width a "skin" spans: the keyboard's own (one-handed / floating keyboards are narrower than the window). */
    private static int skinW;

    private static int keyboardWidth(View root) {
        int[] best = {0};
        boardWidth(root, best, 0);
        int w = root.getWidth();
        if (best[0] <= 0) return w;
        return Math.max((int) (w * 0.6f), Math.min(w, best[0]));
    }

    private static void boardWidth(View v, int[] best, int depth) {
        if (v.getVisibility() != View.VISIBLE || depth > 24) return;
        if (v.getClass().getName().endsWith(".SoftKeyboardView")) { best[0] = Math.max(best[0], v.getWidth()); return; }
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) boardWidth(((ViewGroup) v).getChildAt(i), best, depth + 1);
    }

    private static void walk(ViewGroup g, View root, Rect slab, ArrayList<View> keys, boolean inKeyboard) {
        int rootW = root.getWidth();
        int sw = skinW > 0 ? skinW : rootW;
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v.getVisibility() != View.VISIBLE) continue;
            String cls = v.getClass().getName();
            if (DEBUG_TREES) treeSig = treeSig * 31 + cls.hashCode() + v.getId();
            boolean isKey = cls.endsWith("SoftKeyView");
            boolean isBoard = cls.endsWith(".SoftKeyboardView");
            Drawable bg = v.getBackground();
            // the toolbar's own pill/panel fills (seen in edit mode): the glass replaces them
            if (cls.endsWith("AccessPointsPanel") && v.getHeight() > 0) panelShowing = true;
            // Rambler voice / AI Writing Tools (Jarvis) / Gboard's assistant glow on screen = AI active
            if (v.getWidth() > 0 && v.getHeight() > 0 && (cls.contains("Rambler") || cls.contains("Jarvis")
                    || cls.endsWith("VoiceSolidPulsatingAnimationView") || cls.endsWith("AssistantP6GlowView")
                    || cls.endsWith("TranslateLanguageBar"))) aiSeen = true;     // Translate is an AI surface too
            Object vt = v.getTag();
            if (vt instanceof String && ((String) vt).contains("scrollable-expression-tab")) {
                tabs.add(new WeakReference<>(v));
                // the bar holding the tabs (its id is obfuscated in current Gboard): tab -> item -> bar
                if (v.getParent() instanceof View && ((View) v.getParent()).getParent() instanceof ViewGroup) {
                    ViewGroup bar = (ViewGroup) ((View) v.getParent()).getParent();
                    if (!tracks.contains(bar)) tracks.add(bar);
                }
            }
            String vid = idName(v);
            if (!HonorGlass.available()) {
                if (CategoryRing.isItem(v)) Slider.attachUniversalCategories(g);
                else if (v instanceof ViewGroup && "keyboard_expression_header_middle_element_container".equals(vid))
                    Slider.attachUniversalCategories((ViewGroup) v);
            }
            if ((CategoryRing.is(v) || "id_0x7f0b0274".equals(vid)) && HonorGlass.available()) { // Gboard's selected-category ring (the slider replaces it)
                if (v.getBackground() != null) v.setBackground(null);
                v.setAlpha(0f);                                      // the liquid slider replaces it
            }
            if (v instanceof ViewGroup && ("keyboard_expression_header_middle_element_container".equals(vid)
                    || "id_0x7f0b02a9".equals(vid))) tracks.add((ViewGroup) v);
            if (cls.endsWith("ReadingTextCandidateHolderView") && v.getParent() instanceof View) {
                // number pad: the operator column's frame paints a solid slate panel
                View col = (View) v.getParent();
                col.setTag(TAG_DONE + 11, Boolean.TRUE);
                pills.add(col);
            }
            if (cls.endsWith("TranslateLanguageBar") || cls.endsWith("ExpressionSearchBar") || cls.endsWith("KeyboardSideFrame")
                    || cls.endsWith("NoticeHolderView")) pills.add(v);
            // text fields inside the keyboard (Translate's "Type here to translate", emoji / GIF search):
            // Gboard's stroked outline goes, a glass pill takes its place
            if (v instanceof android.widget.EditText && v.getWidth() > 0) {
                v.setTag(TAG_DONE + 13, Boolean.TRUE);
                if (!pills.contains(v)) pills.add(v);
            }
            if (!isKey && bg != null && (cls.endsWith("AccessPointsBar") || cls.endsWith("AccessPointsPanel"))) {
                v.setBackground(null);
                bg = null;
            }
            // a keyboard surface is always skin, whatever its width: in one-handed mode Gboard shrinks
            // the toolbar board to 0.9 of the screen and its solid fill stayed (white bar over the glass)
            boolean wide = (v.getWidth() >= sw * 0.9f || isBoard) && v.getHeight() > 0;
            if (!isKey && wide && (bg != null || isBoard) && !(bg instanceof BodyDrawable) && (HonorGlass.available() || !(bg instanceof KeyDrawable))) {
                Rect r = new Rect();
                v.getDrawingRect(r);
                ((ViewGroup) root).offsetDescendantRectToMyCoords(v, r);
                slab.union(r);
                if (bg != null && isEffect(bg)) {
                    // Google's own animation (Rambler's dot band is a shader drawable): it stays
                    if (loggedFills.add("effect " + cls + " " + bg.getClass().getName()))
                        L.d("kept animated effect: " + cls + " " + v.getWidth() + "x" + v.getHeight() + " bg=" + bg.getClass().getName());
                } else if (bg != null) {
                    if (loggedFills.add("skin " + cls + " " + bg.getClass().getName()))
                        L.d("skin stripped: " + cls + " id=" + idName(v) + " " + v.getWidth() + "x" + v.getHeight() + " bg=" + bg.getClass().getName());
                    v.setBackground(null);
                }
            }
            if (isKey && "space".equals(Haptics.kind(v))) hideLabel(v, hideSpaceLabel);
            if (isKey && isThemeButton(v)) {        // Theme menu removed: hide its toolbar / panel button
                v.setVisibility(View.GONE);
                continue;
            }
            if (isKey && v.getWidth() > 0 && (v.getWidth() < rootW * 0.7f || isCandidate(v))) {
                keys.add(v);
                continue;
            }
            if (v instanceof ViewGroup) walk((ViewGroup) v, root, slab, keys, inKeyboard || isBoard);
        }
    }

    /** Layout dumps for debugging only: off in normal use (they cost a main-thread walk per mode switch). */
    static boolean DEBUG_TREES = false;

    static void dump(View v, int depth) {
        if (!DEBUG_TREES) return;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < depth; i++) sb.append("  ");
        Drawable bg = v.getBackground();
        sb.append(v.getClass().getName()).append(" id=").append(idName(v))
                .append(' ').append(v.getWidth()).append('x').append(v.getHeight())
                .append(" bg=").append(bg == null ? "-" : bg.getClass().getSimpleName()
                        + (bg instanceof ColorDrawable ? String.format("#%08x", ((ColorDrawable) bg).getColor()) : ""))
                .append(v.getVisibility() == View.VISIBLE ? "" : " hidden");
        if (v.getClass().getName().endsWith("SoftKeyView") && v.getContentDescription() != null)
            sb.append(" desc=").append(v.getContentDescription().toString().length() > 24 ? "?" : v.getContentDescription());
        // (no text / content descriptions: they can contain what the user typed)
        L.d("tree " + sb);
        if (v instanceof ViewGroup && depth < 16) {
            ViewGroup g = (ViewGroup) v;
            int n = Math.min(g.getChildCount(), depth > 6 ? 4 : 60);
            for (int i = 0; i < n; i++) dump(g.getChildAt(i), depth + 1);
        }
    }

    private static final java.util.HashMap<Integer, String> idNames = new java.util.HashMap<>();

    static String idName(View v) {
        int id = v.getId();
        if (id == View.NO_ID) return "-";
        String n = idNames.get(id);
        if (n != null) return n;
        try {
            n = v.getResources().getResourceEntryName(id);
        } catch (Throwable t) {
            n = Integer.toHexString(id);
        }
        idNames.put(id, n);
        return n;
    }
}
