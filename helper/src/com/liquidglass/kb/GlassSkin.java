package com.liquidglass.kb;

import static com.liquidglass.kb.Glass.idName;
import static com.liquidglass.kb.Glass.key;
import static com.liquidglass.kb.GlassCaps.KeyDrawable;
import static com.liquidglass.kb.GlassCaps.Probe;
import static com.liquidglass.kb.GlassHeader.RainbowStroke;
import static com.liquidglass.kb.GlassHeader.loggedFills;

import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.util.ArrayList;

final class GlassSkin {
    private GlassSkin() {}

    private static final java.util.HashMap<Class<?>, Boolean> effectCls = new java.util.HashMap<>();

    /**
     * A background that animates itself (runs a frame callback, an animator or a RuntimeShader), as
     * opposed to a skin fill. Gboard's Rambler dot band is one: stripping it as a "skin" killed it.
     */
    static boolean isEffect(Drawable d) {
        if (d == null) return false;
        if (d instanceof android.graphics.drawable.Animatable) return true;
        if (d instanceof android.graphics.drawable.DrawableWrapper)
            return isEffect(((android.graphics.drawable.DrawableWrapper) d).getDrawable()) || effectFields(d.getClass());
        if (d instanceof android.graphics.drawable.LayerDrawable) {
            android.graphics.drawable.LayerDrawable l = (android.graphics.drawable.LayerDrawable) d;
            for (int i = 0; i < l.getNumberOfLayers(); i++) if (isEffect(l.getDrawable(i))) return true;
            return false;
        }
        return effectFields(d.getClass());
    }

    private static boolean effectFields(Class<?> k0) {
        Boolean b = effectCls.get(k0);
        if (b != null) return b;
        boolean fx = false;
        try {
            for (Class<?> k = k0; k != null && !k.getName().startsWith("android.") && !fx; k = k.getSuperclass())
                for (java.lang.reflect.Field f : k.getDeclaredFields()) {
                    Class<?> t = f.getType();
                    if (t == android.view.Choreographer.FrameCallback.class || t == android.graphics.RuntimeShader.class
                            || android.animation.Animator.class.isAssignableFrom(t)) { fx = true; break; }
                }
        } catch (Throwable ignored) {}
        effectCls.put(k0, fx);
        return fx;
    }

    static String dn(Drawable d) {
        if (d == null) return "-";
        String n = d.getClass().getSimpleName();
        if (d instanceof android.graphics.drawable.LayerDrawable) {
            android.graphics.drawable.LayerDrawable l = (android.graphics.drawable.LayerDrawable) d;
            StringBuilder b = new StringBuilder(n).append('[');
            for (int i = 0; i < l.getNumberOfLayers(); i++) b.append(i > 0 ? "," : "").append(dn(l.getDrawable(i)));
            return b.append(']').toString();
        }
        if (d instanceof android.graphics.drawable.DrawableWrapper) return n + "(" + dn(((android.graphics.drawable.DrawableWrapper) d).getDrawable()) + ")";
        if (d instanceof android.graphics.drawable.StateListDrawable || d instanceof android.graphics.drawable.DrawableContainer) return n + "(" + dn(d.getCurrent() == d ? null : d.getCurrent()) + ")";
        return n;
    }

    /** A painted fill anywhere inside (wrappers, layers, ripples, state lists): Gboard's old button look. */
    static boolean hasShape(Drawable d) {
        if (d == null) return false;
        if (isShape(d)) return true;
        if (d instanceof android.graphics.drawable.DrawableWrapper) return hasShape(((android.graphics.drawable.DrawableWrapper) d).getDrawable());
        if (d instanceof android.graphics.drawable.LayerDrawable) {
            android.graphics.drawable.LayerDrawable l = (android.graphics.drawable.LayerDrawable) d;
            for (int i = 0; i < l.getNumberOfLayers(); i++) if (hasShape(l.getDrawable(i))) return true;
            return false;
        }
        if (d instanceof android.graphics.drawable.DrawableContainer) return d.getCurrent() != d && hasShape(d.getCurrent());
        // Gboard's own wrapper classes (obfuscated, e.g. rhk / FocusRingDrawable) without the platform base
        String n = d.getClass().getName();
        return n.endsWith("FocusRingDrawable") || (!n.startsWith("android.") && !n.startsWith("com.liquidglass") && n.indexOf('.') < 0);
    }

    private static boolean isShape(Drawable d) {
        return d instanceof GradientDrawable || d instanceof android.graphics.drawable.ShapeDrawable;
    }

    /** Remove shape fills (circle backgrounds) from a key's inner views and layered icons. */
    static boolean fills(View v, View key, StringBuilder desc) {
        if (v != key && isDivider(v)) return false;
        boolean found = false;
        if (v != key) {
            Drawable bg = v.getBackground();
            if (bg != null && desc != null) desc.append(" | ").append(v.getClass().getSimpleName()).append(' ').append(v.getWidth()).append("x").append(v.getHeight()).append(" bg=").append(dn(bg));
            if (hasShape(bg)) { v.setBackground(null); found = true; }
            if (v instanceof android.widget.ImageView) {
                Drawable img = ((android.widget.ImageView) v).getDrawable();
                if (desc != null) desc.append(" | img ").append(v.getWidth()).append("x").append(v.getHeight()).append(' ').append(dn(img));
                if (img instanceof android.graphics.drawable.LayerDrawable) {
                    android.graphics.drawable.LayerDrawable l = (android.graphics.drawable.LayerDrawable) img;
                    for (int i = 0; i < l.getNumberOfLayers(); i++) {
                        if (isShape(l.getDrawable(i)) && l.getDrawable(i).getAlpha() != 0) { l.getDrawable(i).setAlpha(0); found = true; }
                    }
                }
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) found |= fills(g.getChildAt(i), key, desc);
        }
        return found;
    }

    static void collectKeys(ViewGroup g, ArrayList<View> out) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v.getVisibility() != View.VISIBLE) continue;
            if (v.getClass().getName().endsWith("SoftKeyView")) out.add(v);
            else if (v instanceof ViewGroup) collectKeys((ViewGroup) v, out);
        }
    }

    static void collectAll(ViewGroup g, ArrayList<View> out) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            out.add(v);
            if (v instanceof ViewGroup) collectAll((ViewGroup) v, out);
        }
    }

    /** Subtle vertical divider (e.g. between suggestion words): keep intact, never strip as a skin fill. */
    static boolean isDivider(View v) {
        int w = v.getWidth(), h = v.getHeight();
        float dp = v.getResources().getDisplayMetrics().density;
        if (w > 0 && h > 0 && w <= Math.ceil(3f * dp) && h >= 8f * dp && h >= w * 3) return true;
        String id = idName(v);
        return id != null && id.toLowerCase(java.util.Locale.ROOT).contains("divider")
                && (w == 0 || w <= Math.ceil(6f * dp));
    }

    /** Remove Gboard's painted fills inside a key, keep its label/icon and candidate dividers. */
    static void stripBackgrounds(View v) {
        Drawable bg = v.getBackground();
        if (bg != null && !(bg instanceof Probe) && !(bg instanceof KeyDrawable)) v.setBackground(null);
        stripKeyForeground(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View ch = g.getChildAt(i);
                if (isDivider(ch)) continue;
                if (ch.getBackground() instanceof Probe) HonorGlass.clear(ch);          // stale inner glass: one body per key
                if (ch.getBackground() != null && !ch.getClass().getName().endsWith("CardView")) ch.setBackground(null); // thumbnails clip to their card
                if (ch instanceof ViewGroup && !(ch instanceof TextView)) stripBackgrounds(ch);
            }
        }
    }

    /**
     * Gboard's key skin is not only the background: the keys also carry a foreground LayerDrawable
     * (log: "bg=InsetDrawable fg=LayerDrawable"). Its painted shape layers (a key outline in the light
     * theme) were never removed, only the background was, so it stayed over the glass. Drop a
     * foreground that holds a painted shape; icons / our own strokes stay.
     */
    static void stripKeyForeground(View v) {
        if (!v.getClass().getName().endsWith("SoftKeyView")) return;
        Drawable fg = v.getForeground();
        if (fg == null || fg instanceof RainbowStroke || !paintsShape(fg, 0)) return;
        if (loggedFills.add("key fg " + dn(fg))) L.d("key foreground stripped: " + idName(v) + " fg=" + dn(fg));
        if (isShape(fg)) { v.setForeground(null); return; }
        // hide only the painted shapes inside it: icon layers (the comma key's emoji) stay
        fg.mutate();
        hideShapes(fg, 0);
        fg.invalidateSelf();
    }

    private static void hideShapes(Drawable d, int depth) {
        if (d == null || depth > 6) return;
        if (d instanceof android.graphics.drawable.RippleDrawable || d.getClass().getName().endsWith("FocusRingDrawable")) return;
        if (isShape(d)) { d.setAlpha(0); return; }
        if (d instanceof android.graphics.drawable.DrawableWrapper) { hideShapes(((android.graphics.drawable.DrawableWrapper) d).getDrawable(), depth + 1); return; }
        if (d instanceof android.graphics.drawable.LayerDrawable) {
            android.graphics.drawable.LayerDrawable l = (android.graphics.drawable.LayerDrawable) d;
            for (int i = 0; i < l.getNumberOfLayers(); i++) hideShapes(l.getDrawable(i), depth + 1);
            return;
        }
        if (d instanceof android.graphics.drawable.DrawableContainer && d.getCurrent() != d) hideShapes(d.getCurrent(), depth + 1);
    }

    static boolean paintsShape(Drawable d, int depth) {
        if (d == null || depth > 6) return false;
        if (d instanceof android.graphics.drawable.RippleDrawable || d.getClass().getName().endsWith("FocusRingDrawable")) return false;
        if (isShape(d)) return d.getAlpha() > 0;              // already hidden by us: not a fill any more
        if (d instanceof android.graphics.drawable.DrawableWrapper) return paintsShape(((android.graphics.drawable.DrawableWrapper) d).getDrawable(), depth + 1);
        if (d instanceof android.graphics.drawable.LayerDrawable) {
            android.graphics.drawable.LayerDrawable l = (android.graphics.drawable.LayerDrawable) d;
            for (int i = 0; i < l.getNumberOfLayers(); i++) if (paintsShape(l.getDrawable(i), depth + 1)) return true;
            return false;
        }
        if (d instanceof android.graphics.drawable.DrawableContainer) return d.getCurrent() != d && paintsShape(d.getCurrent(), depth + 1);
        return false;
    }
}
