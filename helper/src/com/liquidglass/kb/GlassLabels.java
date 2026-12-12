package com.liquidglass.kb;

import static com.liquidglass.kb.Glass.TAG_KEYS;
import static com.liquidglass.kb.Glass.generation;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.BlendMode;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import java.util.ArrayList;

final class GlassLabels {
    private GlassLabels() {}

    /** Set from the active Gboard theme's key label colour; null until a keyboard was seen. */
    static Boolean themeDark;

    private static final int TAG_ORIG_COLOR = 0x6c6b0015;
    static final int TAG_LBL = 0x6c6b0016;
    static final int TAG_RETRY = 0x6c6b0017;   // key's labels carry our adaptive colour

    /** Wanted label colour, or 0 to leave Gboard's own (adaptive colour off / backdrop unknown). */
    static int labelColor(Context c) {
        if (!Prefs.b(c, Prefs.ADAPT_COLOR) || !Prefs.b(c, Prefs.GLASS_ON)) return 0;   // 0 = Gboard's own colours (restores)
        if (!HonorGlass.available()) return 0;   // backdrop sampling is Honor-only
        int a = Tint.labelArgb();                                   // gliding greys included (Honor-style spring)
        return a != 0 ? a : 0xffffffff;                             // white until the first sample: clear glass is dark
    }

    private static final int TAG_UNIVERSAL_COLOR = 0x6c6b0057;

    private static final class UniversalColor {
        final Object original;
        final Object applied;
        final int argb;

        UniversalColor(Object original, Object applied, int argb) {
            this.original = original;
            this.applied = applied;
            this.argb = argb;
        }
    }

    static int universalColor(boolean dark) {
        return dark ? Color.WHITE : Color.BLACK;
    }

    private static final int TAG_HINT_COLOR = 0x6c6b0058;
    private static final int TAG_LABEL_SHADOW = 0x6c6b005f;
    private static RenderEffect iconShadow;
    private static float iconShadowDp;

    private static RenderEffect iconDropShadow(float dp) {
        if (Build.VERSION.SDK_INT < 31) return null;
        if (iconShadow != null && iconShadowDp == dp) return iconShadow;
        try {
            RenderEffect identity = RenderEffect.createOffsetEffect(0f, 0f);
            RenderEffect blur = RenderEffect.createBlurEffect(2.0f * dp, 2.0f * dp, Shader.TileMode.DECAL);
            RenderEffect dark = RenderEffect.createColorFilterEffect(
                    new PorterDuffColorFilter(0x8c000000, PorterDuff.Mode.SRC_IN), blur);
            RenderEffect shifted = RenderEffect.createOffsetEffect(0f, 0.8f * dp, dark);
            iconShadow = RenderEffect.createBlendModeEffect(shifted, identity, BlendMode.SRC_OVER);
            iconShadowDp = dp;
            return iconShadow;
        } catch (Throwable t) {
            return null;
        }
    }

    private static void applyTextShadow(TextView text, int color) {
        boolean want = color == Color.WHITE && !(text instanceof android.widget.EditText);
        if (want) {
            if (text.getTag(TAG_LABEL_SHADOW) == null) {
                float dp = text.getResources().getDisplayMetrics().density;
                text.setShadowLayer(2.2f * dp, 0f, 0.8f * dp, 0x99000000);
                text.setTag(TAG_LABEL_SHADOW, Boolean.TRUE);
            }
        } else if (text.getTag(TAG_LABEL_SHADOW) != null) {
            text.setShadowLayer(0f, 0f, 0f, 0);
            text.setTag(TAG_LABEL_SHADOW, null);
        }
    }

    private static void applyIconShadow(ImageView icon, int color) {
        if (Build.VERSION.SDK_INT < 31) return;
        boolean want = color == Color.WHITE;
        try {
            if (want) {
                if (icon.getTag(TAG_LABEL_SHADOW) == null) {
                    RenderEffect fx = iconDropShadow(icon.getResources().getDisplayMetrics().density);
                    if (fx != null) {
                        icon.setRenderEffect(fx);
                        icon.setTag(TAG_LABEL_SHADOW, Boolean.TRUE);
                    }
                }
            } else if (icon.getTag(TAG_LABEL_SHADOW) != null) {
                icon.setRenderEffect(null);
                icon.setTag(TAG_LABEL_SHADOW, null);
            }
        } catch (Throwable ignored) {}
    }

    private static void ownTextColor(TextView text, int tag, int color, boolean hint) {
        UniversalColor saved = (UniversalColor) text.getTag(tag);
        ColorStateList current = hint ? text.getHintTextColors() : text.getTextColors();
        boolean ours = saved != null && saved.applied == current;
        if ((color == 0 && saved == null) || (color != 0 && ours && saved.argb == color)) return;
        if (color != 0 || ours) {
            ColorStateList next = color == 0 ? (ColorStateList) saved.original
                    : new ColorStateList(new int[][]{new int[0]}, new int[]{color});
            if (hint) text.setHintTextColor(next);
            else text.setTextColor(next);
            text.setTag(tag, color == 0 ? null : new UniversalColor(ours ? saved.original : current, next, color));
        } else {
            text.setTag(tag, null);
        }
    }

    static void paintUniversal(View v, int color) {
        if (GlassSkin.isDivider(v)) return;
        if (v instanceof TextView) {
            TextView text = (TextView) v;
            ownTextColor(text, TAG_UNIVERSAL_COLOR, color, false);
            applyTextShadow(text, color);
            if (text instanceof android.widget.EditText) ownTextColor(text, TAG_HINT_COLOR, color, true);
        } else if (v instanceof ImageView) {
            ImageView icon = (ImageView) v;
            UniversalColor saved = (UniversalColor) v.getTag(TAG_UNIVERSAL_COLOR);
            ColorFilter current = icon.getColorFilter();
            boolean ours = saved != null && saved.applied == current;
            if (color == 0) {
                if (ours) icon.setColorFilter((ColorFilter) saved.original);
                if (saved != null) v.setTag(TAG_UNIVERSAL_COLOR, null);
            } else if (!ours || saved.argb != color) {
                icon.setColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN);
                v.setTag(TAG_UNIVERSAL_COLOR, new UniversalColor(ours ? saved.original : current, icon.getColorFilter(), color));
            }
            applyIconShadow(icon, color);
        } else if (v instanceof ViewGroup && (color == 0 || !v.getClass().getName().endsWith("CardView"))) {
            ViewGroup group = (ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); i++) paintUniversal(group.getChildAt(i), color);
        }
    }

    private static int themeLabelColor(TextView text, boolean honor) {
        if (honor) {
            Object orig = text.getTag(TAG_ORIG_COLOR);
            return orig instanceof Integer ? (Integer) orig : text.getCurrentTextColor();
        }
        UniversalColor saved = (UniversalColor) text.getTag(TAG_UNIVERSAL_COLOR);
        if (saved == null || saved.applied != text.getTextColors()) return text.getCurrentTextColor();
        ColorStateList colors = (ColorStateList) saved.original;
        return colors.getColorForState(text.getDrawableState(), colors.getDefaultColor());
    }

    /** Backdrop flipped bright/dark: recolour every key label and icon now (no glass rebuild). */
    static void recolor(View root) {
        try {
            Object o = root.getTag(TAG_KEYS);
            if (!(o instanceof ArrayList)) return;
            int col = labelColor(root.getContext());
            for (Object k : (ArrayList<?>) o) { paintLabels((View) k, col); ((View) k).setTag(TAG_LBL, col != 0 ? Boolean.TRUE : null); }
            FieldColor.paintAll(col);                                   // Translate / search fields follow the labels
            root.invalidate();
        } catch (Throwable t) {
            L.e("recolor", t);
        }
    }

    /** Text and icons inside a key take {@code col} (0 = restore Gboard's colours). */
    private static TextView paintMain;

    /** Adaptive label colour for a key: the main label full strength, hint labels softer. */
    static void paintLabels(View v, int col) {
        paintMain = col != 0 && !(v instanceof TextView) ? mainText(v) : null;
        try { paintLabels0(v, col); } finally { paintMain = null; }
    }

    private static final int TAG_PAINTED = 0x6c6b0028;

    private static void paintLabels0(View v, int colIn) {
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            int col = colIn != 0 && paintMain != null && t != paintMain ? (colIn & 0x00ffffff) | 0x8c000000 : colIn;
            Object orig = t.getTag(TAG_ORIG_COLOR);
            int cur = t.getCurrentTextColor();
            if (col != 0) {
                Object mine = t.getTag(TAG_PAINTED);
                boolean ours = (mine instanceof Integer && cur == (Integer) mine)                 // last colour we set (mid-glide greys too)
                        || cur == 0xff000000 || cur == 0xffffffff || cur == 0x8c000000 || cur == 0x8cffffff;
                if (orig == null ? !ours || cur != col : (cur != col && !ours && cur != (Integer) orig)) t.setTag(TAG_ORIG_COLOR, cur);
                if (cur != col) { t.setTextColor(col); t.setTag(TAG_PAINTED, col); }
            } else if (orig != null) {
                if (cur != (Integer) orig) t.setTextColor((Integer) orig);
                t.setTag(TAG_ORIG_COLOR, null);
            }
        } else if (v instanceof ImageView) {
            ImageView iv = (ImageView) v;
            int col = colIn;
            Object had = iv.getTag(TAG_ORIG_COLOR);
            if (col != 0) {
                if (!Integer.valueOf(col).equals(had)) {
                    iv.setColorFilter(col, android.graphics.PorterDuff.Mode.SRC_IN);
                    iv.setTag(TAG_ORIG_COLOR, col);
                }
            } else if (had != null) {
                iv.clearColorFilter();
                iv.setTag(TAG_ORIG_COLOR, null);
            }
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View ch = g.getChildAt(i);
                if (ch.getClass().getName().endsWith("CardView")) continue; // clipboard thumbnails keep their pixels
                paintLabels0(ch, colIn);
            }
        }
    }

    static void detectTheme(ArrayList<View> keys, boolean panel) {
        // adaptive labels on: the colours on screen are ours, not the theme's. Keep the theme seen
        // before recolouring (was: black labels flipped the whole keyboard to milky light glass)
        if (themeDark != null && keys.size() > 0 && labelColor(keys.get(0).getContext()) != 0) return;
        if (panel) {
            clearThemeVote();
            return;
        }
        // vote over the main (largest) label of up to 9 keys: one key's small hint label (other
        // scripts, e.g. Tamil) used to decide alone and flipped the glass to milky light
        boolean honor = HonorGlass.available();
        int votesDark = 0, votes = 0, lastCol = 0;
        for (View k : keys) {
            if (!honor && (GlassHeader.inHeader(k) || GlassCandidates.isCandidate(k))) continue;
            TextView t = mainText(k);
            if (t == null || t.getText() == null || t.getText().length() == 0) continue;
            int col = themeLabelColor(t, honor);
            double lum = (0.2126 * Color.red(col) + 0.7152 * Color.green(col) + 0.0722 * Color.blue(col)) / 255.0;
            if (lum > 0.5) votesDark++;
            votes++;
            lastCol = col;
            if (votes >= 9) break;
        }
        if (!honor && (votes < 3 || votesDark * 2 == votes
                || (votesDark * 3 > votes && votesDark * 3 < votes * 2))) {
            clearThemeVote();
            return;
        }
        if (votes == 0 || (themeDark != null && (votes < 3 || votesDark * 2 == votes))) return;   // too few / tie: keep
        boolean d = votesDark * 2 > votes;
        if (votes >= 3 && votesDark * 3 > votes && votesDark * 3 < votes * 2) return;   // no clear majority: keep the current theme
        if (themeDark == null || themeDark != d) {
            L.d("theme labels " + votesDark + "/" + votes + " light-coloured (e.g. #" + Integer.toHexString(lastCol) + ") -> " + (d ? "dark" : "light") + " glass");
            themeDark = d;
            generation++;
        }
    }

    private static void clearThemeVote() {
        if (themeDark == null) return;
        themeDark = null;
        generation++;
    }

    /** The key's main label: its largest visible text (not the small hint / long-press label). */
    static TextView mainText(View v) {
        if (v instanceof TextView) return (TextView) v;
        if (!(v instanceof ViewGroup)) return null;
        TextView best = null;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (ch.getVisibility() != View.VISIBLE) continue;
            TextView t = mainText(ch);
            if (t != null && t.getText() != null && t.getText().length() > 0
                    && (best == null || t.getTextSize() > best.getTextSize())) best = t;
        }
        return best;
    }

    static TextView firstText(View v) {
        if (v instanceof TextView) return (TextView) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                TextView t = firstText(g.getChildAt(i));
                if (t != null) return t;
            }
        }
        return null;
    }
}
