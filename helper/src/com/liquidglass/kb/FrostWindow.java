package com.liquidglass.kb;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;

import java.lang.ref.WeakReference;

/**
 * A keyboard-sized background blur window for Android 12+ non-Honor devices where per-view blur
 * drawables are restricted. Placed in the parent IME window's coordinates with FLAG_LAYOUT_NO_LIMITS
 * so status-bar offsets and bottom navigation-bar clamping cannot push the blur above the keyboard's
 * rounded top edge.
 */
final class FrostWindow implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener,
        ViewTreeObserver.OnWindowVisibilityChangeListener {
    private static WeakReference<FrostWindow> activeRef;

    private final View host;
    private final GlassBody.BodyDrawable owner;
    private final Rect bounds = new Rect();
    private final int[] location = new int[2];
    private final int[] hostScreen = new int[2];
    private final int[] decorScreen = new int[2];
    private final Runnable show = this::show;
    private final ViewTreeObserver.OnPreDrawListener decorPreDraw = this::onDecorPreDraw;
    private Dialog dialog;
    private GradientDrawable background;
    private View decorView;
    private int radius;
    private float corner;
    private boolean docked;
    private boolean watching;
    private boolean failed;   // the system refused the window once: never retry it every frame
    private int xBias;
    private int yBias;
    private boolean bottomClamped;
    private int maxScreenBottom = Integer.MAX_VALUE;
    private int preDrawCancels;
    private float appliedCorner = -1f;
    private int appliedRadius = -1;

    FrostWindow(View host, GlassBody.BodyDrawable owner) {
        this.host = host;
        this.owner = owner;
    }

    /** True when a FrostWindow for the same IME window is active and covers {@code v} on screen. */
    static boolean covers(View v) {
        FrostWindow f = activeRef != null ? activeRef.get() : null;
        if (f == null || f.failed || !f.watching) return false;
        if (f.host.getRootView() != v.getRootView()) return false;
        if (f.decorView != null && f.decorView.isAttachedToWindow()) {
            int w = f.decorView.getWidth(), h = f.decorView.getHeight();
            if (w > 0 && h > 0) {
                int[] dp = new int[2], vp = new int[2];
                f.decorView.getLocationOnScreen(dp);
                v.getLocationOnScreen(vp);
                return dp[0] <= vp[0] + 2 && dp[1] <= vp[1] + 2
                        && dp[0] + w >= vp[0] + v.getWidth() - 2
                        && dp[1] + h >= vp[1] + v.getHeight() - 2;
            }
        }
        // While FrostWindow is queued to show on the first frame, avoid flashing opaque fallback frost
        // on the docked nav strip; if show() fails or gets bottom-clamped, close()/onDecorPreDraw() invalidates it.
        return f.docked && !f.bottomClamped;
    }

    private void invalidateNavStrips() {
        View nav = GlassWindow.navFrame();
        if (nav != null && nav.getRootView() == host.getRootView()) nav.invalidate();
        TiltRim.tilt();
    }

    private int screenWidth() {
        try {
            WindowManager wm = host.getContext().getSystemService(WindowManager.class);
            if (wm != null) return wm.getCurrentWindowMetrics().getBounds().width();
        } catch (Throwable ignored) {}
        return host.getResources().getDisplayMetrics().widthPixels;
    }

    private int screenHeight() {
        try {
            WindowManager wm = host.getContext().getSystemService(WindowManager.class);
            if (wm != null) return wm.getCurrentWindowMetrics().getBounds().height();
        } catch (Throwable ignored) {}
        return host.getResources().getDisplayMetrics().heightPixels;
    }

    void request(Rect bounds, int radius, float corner, boolean docked) {
        this.bounds.set(bounds);
        this.radius = radius;
        this.corner = corner;
        if (this.docked != docked) {
            this.docked = docked;
            bottomClamped = false;
            maxScreenBottom = Integer.MAX_VALUE;
        }
        if (!watching && !failed && host.isAttachedToWindow()) {
            watching = true;
            activeRef = new WeakReference<>(this);
            host.addOnAttachStateChangeListener(this);
            host.getViewTreeObserver().addOnWindowVisibilityChangeListener(this);
            host.getViewTreeObserver().addOnPreDrawListener(this);
            host.post(show);
        } else if (showing()) {
            syncWindow();
        }
    }

    private boolean visible() {
        return watching && host.isShown() && host.getWindowVisibility() == View.VISIBLE
                && host.getBackground() == owner && !bounds.isEmpty();
    }

    private void show() {
        if (!visible()) { close(); return; }
        if (Build.VERSION.SDK_INT < 31) { failed = true; close(); return; }
        try {
            xBias = 0;
            yBias = 0;
            bottomClamped = false;
            maxScreenBottom = Integer.MAX_VALUE;
            preDrawCancels = 0;

            dialog = new Dialog(host.getContext(), android.R.style.Theme_Translucent_NoTitleBar);
            Window w = dialog.getWindow();
            if (w == null) { failed = true; close(); return; }
            // Realize the decor before configuring attributes/background so PhoneWindow.generateLayout()
            // cannot overwrite flags, cutout mode, background outline, or blur radius.
            decorView = w.getDecorView();
            w.setType(WindowManager.LayoutParams.TYPE_APPLICATION_MEDIA);
            // Omit FLAG_LAYOUT_IN_SCREEN so WindowLayout places this sub-window relative to the parent
            // IME window (matching host.getLocationInWindow()), and add FLAG_LAYOUT_NO_LIMITS so a
            // bottom navigation bar cannot clamp and shift the blur above the keyboard's rounded top edge.
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);
            w.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
            w.setFormat(PixelFormat.TRANSLUCENT);
            w.setWindowAnimations(0);
            w.setDecorFitsSystemWindows(false);

            background = new GradientDrawable();
            background.setColor(Color.TRANSPARENT);
            background.setCornerRadius(corner);
            appliedCorner = corner;
            w.setBackgroundDrawable(background);

            WindowManager.LayoutParams a = w.getAttributes();
            a.token = host.getWindowToken();
            a.gravity = Gravity.TOP | Gravity.LEFT;
            a.setFitInsetsTypes(0);
            a.setFitInsetsSides(0);
            a.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            a.setTitle("LiquidGboard frost");
            position(a);
            w.setAttributes(a);

            decorView.setClipToOutline(true);
            decorView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            w.setBackgroundBlurRadius(radius);
            appliedRadius = radius;
            decorView.getViewTreeObserver().addOnPreDrawListener(decorPreDraw);
            dialog.show();
            activeRef = new WeakReference<>(this);
            host.invalidate();
            invalidateNavStrips();
        } catch (RuntimeException e) {
            L.d("bounded window blur unavailable: " + e);
            failed = true;
            close();
        }
    }

    private void syncWindow() {
        if (!showing()) return;
        Window w = dialog.getWindow();
        if (w == null) return;
        if (background != null && appliedCorner != corner) {
            background.setCornerRadius(corner);
            appliedCorner = corner;
            if (decorView != null) {
                decorView.invalidateOutline();
                decorView.invalidate();
            }
        }
        if (Build.VERSION.SDK_INT >= 31 && appliedRadius != radius) {
            w.setBackgroundBlurRadius(radius);
            appliedRadius = radius;
        }
        WindowManager.LayoutParams a = w.getAttributes();
        if (position(a)) w.setAttributes(a);
    }

    private boolean position(WindowManager.LayoutParams a) {
        host.getLocationInWindow(location);   // parent-window coords (no FLAG_LAYOUT_IN_SCREEN)
        host.getLocationOnScreen(hostScreen);
        int x;
        int w;
        int y = location[1] + bounds.top + yBias;
        int wantScreenTop = hostScreen[1] + bounds.top;
        int h;
        if (docked) {
            // Docked: span full edge-to-edge width (0 to screen width, or full IME window if inset
            // from a landscape cutout) and extend all the way down to the bottom edge of the screen
            // plus corner px off-screen so bottom corners stay flush while top corners stay rounded.
            int winOffsetX = hostScreen[0] - location[0];
            x = xBias;
            w = winOffsetX == 0 ? Math.max(bounds.width(), screenWidth())
                    : Math.max(bounds.width(), host.getRootView().getWidth());
            int dockedBottom = Math.max(hostScreen[1] + bounds.bottom, screenHeight());
            int visibleH = Math.max(bounds.height(), dockedBottom - wantScreenTop);
            int extraBottom = !bottomClamped ? (int) Math.ceil(corner) : 0;
            h = visibleH + extraBottom;
        } else {
            x = location[0] + bounds.left + xBias;
            w = bounds.width();
            h = bounds.height();
        }
        if (bottomClamped) {
            int maxH = Math.max(1, maxScreenBottom - wantScreenTop);
            if (h > maxH) h = maxH;
        }
        if (a.x == x && a.y == y && a.width == w && a.height == h) return false;
        a.x = x;
        a.y = y;
        a.width = w;
        a.height = h;
        return true;
    }

    /**
     * Verify before FrostWindow draws that the compositor placed it at the exact screen bounds of
     * the keyboard container. If an OEM WindowManager (e.g. HyperOS with a bottom nav bar) still
     * shifts the sub-window upward, compensate or trim the bottom height before presenting the frame
     * so blur never bleeds above the rounded top edge of the keyboard.
     */
    private boolean onDecorPreDraw() {
        if (!showing() || decorView == null || !decorView.isAttachedToWindow()) return true;
        int dw = decorView.getWidth(), dh = decorView.getHeight();
        if (dw <= 0 || dh <= 0) return true;
        host.getLocationInWindow(location);
        host.getLocationOnScreen(hostScreen);
        decorView.getLocationOnScreen(decorScreen);

        int winOffsetX = hostScreen[0] - location[0];
        int wantX = docked ? winOffsetX : hostScreen[0] + bounds.left;
        int wantY = hostScreen[1] + bounds.top;
        int dx = wantX - decorScreen[0];
        int dy = wantY - decorScreen[1];
        if (Math.abs(dx) <= 1 && Math.abs(dy) <= 1) {
            preDrawCancels = 0;
            return true;
        }

        Window w = dialog.getWindow();
        if (w == null) return true;
        WindowManager.LayoutParams a = w.getAttributes();
        boolean changed = false;

        if (Math.abs(dx) > 1) {
            if (xBias == 0 && winOffsetX != 0 && Math.abs(dx - winOffsetX) <= 2) {
                xBias = winOffsetX;
                changed = true;
            } else if (xBias != 0) {
                xBias = 0;
                changed = true;
            }
        }
        if (dy > 1) {
            // FrostWindow is sitting above the keyboard's rounded top edge.
            int winOffsetY = hostScreen[1] - location[1];
            if (yBias == 0 && winOffsetY > 0 && Math.abs(dy - winOffsetY) <= 2) {
                // OEM used screen origin despite omitting FLAG_LAYOUT_IN_SCREEN: shift down by parent window top.
                yBias = winOffsetY;
                changed = true;
            } else {
                // OEM clamped the sub-window above the bottom navigation bar / display edge: drop any
                // origin bias and trim height so the top edge stays strictly at the keyboard container top.
                if (yBias != 0) {
                    yBias = 0;
                    changed = true;
                }
                int actualBottom = decorScreen[1] + dh;
                if (!bottomClamped || actualBottom < maxScreenBottom) {
                    bottomClamped = true;
                    maxScreenBottom = actualBottom;
                    changed = true;
                }
            }
        } else if (dy < -1 && yBias != 0) {
            yBias = 0;
            changed = true;
        }
        if (changed && position(a)) {
            w.setAttributes(a);
            invalidateNavStrips();
            if (preDrawCancels < 3) {
                preDrawCancels++;
                return false;
            }
        }
        return true;
    }

    boolean showing() { return dialog != null && dialog.isShowing(); }

    /** Closed (keyboard hidden, detached) but still usable: the next draw asks for it again. */
    boolean idle() { return !watching && !failed; }

    @Override public boolean onPreDraw() {
        if (!visible()) close();
        else if (showing()) syncWindow();
        return true;
    }

    @Override public void onViewAttachedToWindow(View v) {}
    @Override public void onViewDetachedFromWindow(View v) { close(); }
    @Override public void onWindowVisibilityChanged(int visibility) {
        if (visibility != View.VISIBLE) close();
    }

    void close() {
        if (!watching) return;
        watching = false;
        host.removeCallbacks(show);
        host.removeOnAttachStateChangeListener(this);
        ViewTreeObserver observer = host.getViewTreeObserver();
        if (observer.isAlive()) {
            observer.removeOnPreDrawListener(this);
            observer.removeOnWindowVisibilityChangeListener(this);
        }
        if (decorView != null) {
            ViewTreeObserver decorObserver = decorView.getViewTreeObserver();
            if (decorObserver.isAlive()) decorObserver.removeOnPreDrawListener(decorPreDraw);
            decorView = null;
        }
        if (dialog != null) {
            try { dialog.dismiss(); } catch (IllegalArgumentException ignored) {}
            dialog = null;
        }
        background = null;
        appliedCorner = -1f;
        appliedRadius = -1;
        xBias = 0;
        yBias = 0;
        bottomClamped = false;
        maxScreenBottom = Integer.MAX_VALUE;
        preDrawCancels = 0;
        if (activeRef != null && activeRef.get() == this) activeRef = null;
        invalidateNavStrips();
    }
}
