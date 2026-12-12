package com.liquidglass.kb;

import android.content.Context;

/**
 * Fine-tune sliders as multipliers for the universal (non-MagicOS 11) glass.
 *
 * Each slider is stored 0..100 and normalized against fixed calibration references rather than
 * {@link Prefs#defInt}, so custom default slider positions (including 0 for refraction/dispersion)
 * render at their true scaled values and Tint = 40 lands at 1.0x on the calibrated smoky body tint.
 * The same sliders drive Honor's material in HonorGlass; this file is only the universal side.
 */
final class GlassTune {
    private static final int REF_REFRACTION = 30;
    private static final int REF_THICKNESS = 58;
    private static final int REF_DEPTH = 53;
    private static final int REF_DISPERSION = 15;
    private static final int REF_FROST = 40;
    private static final int REF_TINT = 40;
    private static final int REF_EDGE = 70;

    private GlassTune() {}

    private static float factor(Context c, String key, int ref) {
        if (ref <= 0) return 0f;
        float f = Prefs.i(c, key) / (float) ref;
        return Math.max(0f, Math.min(100f / ref, f));
    }

    /** Pressed-key bulge strength (Refraction). */
    static float refraction(Context c) { return factor(c, Prefs.REFRACTION, REF_REFRACTION); }

    /** Lens thickness: width of the dark edge band. */
    static float thickness(Context c) { return Math.max(0.01f, factor(c, Prefs.THICKNESS, REF_THICKNESS)); }

    /** Depth: how far the rim, glare and bevel reach into the cap. */
    static float depth(Context c) { return Math.max(0.1f, factor(c, Prefs.DEPTH, REF_DEPTH)); }   // shader divides by it: never 0

    /** Dispersion: strength of the rainbow fringe. */
    static float dispersion(Context c) { return factor(c, Prefs.DISPERSION, REF_DISPERSION); }

    /** Edge light: fresnel rim and glare. */
    static float edge(Context c) { return factor(c, Prefs.EDGE, REF_EDGE); }

    /** Body blur, with room above the reference up to 1.5 times the base radius. */
    static float frost(Context c) {
        int value = Prefs.i(c, Prefs.FROST);
        if (value <= REF_FROST) return Math.max(0f, value / (float) REF_FROST);
        return 1f + 0.5f * Math.min(1f, (value - REF_FROST) / (float) (100 - REF_FROST));
    }

    /** Tint: body darkness / whiteness (1.0x at default Tint = 40). */
    static float tint(Context c) { return factor(c, Prefs.TINT, REF_TINT); }
}
