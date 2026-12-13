package com.liquidglass.kb;

import android.content.Context;
import android.content.SharedPreferences;

/** All Liquid Glass settings. Stored in the keyboard's own process; the IME listens for changes. */
public final class Prefs {
    public static final String FILE = "liquid_glass";

    // Glass
    public static final String GLASS_ON = "glass_on";
    public static final String WINDOW_BLUR = "window_blur"; // real window-level blur behind the keyboard
    public static final String UNIVERSAL = "universal_preview"; // preview the non-Honor glass on MagicOS 11
    public static final String SWIPE_DISMISS = "swipe_dismiss"; // swipe down on the suggestion bar hides the keyboard
    public static final String REFRACTION = "refraction";   // 0..100 -> 0..1
    public static final String THICKNESS = "thickness";     // 0..100 -> 0..1
    public static final String DEPTH = "depth";             // 0..100 -> 0..1
    public static final String DISPERSION = "dispersion";   // 0..100 -> 0..1
    public static final String FROST = "frost";             // blur, 0..100
    public static final String TINT = "tint";               // body tint strength 0..100
    public static final String EDGE = "edge";               // edge light 0..100
    public static final String KEY_GLASS = "key_glass";     // glass on each key
    public static final String JELLY = "jelly";             // press squish 0..100
    public static final String POPUP_GLASS = "popup_glass";
    public static final String FOLLOW_SYSTEM = "follow_system"; // MagicOS transparency slider
    public static final String ADAPT_COLOR = "adapt_color";     // tint glass to the app behind
    public static final String LIGHT_CONTRAST = "light_contrast"; // master toggle: contrast boost for light apps (non-Honor)
    public static final String LIGHT_AUTO = "light_auto";       // auto-detect light apps via PackageManager (non-Honor)
    public static final String LIGHT_APPS = "light_apps";       // comma-separated light-background package names (non-Honor)
    public static final String SMART_CLIP = "smart_clip";       // clipboard chips
    public static final String RAMBLER = "rambler";             // next-gen voice typing flags
    public static final String AI_TOOLS = "ai_tools";           // AI Writing Tools flags (AICore)
    public static final String AI_ALL_LANGS = "ai_all_langs";   // Writing Tools in every language
    public static final String AI_BACKEND = "ai_backend";       // 0 on-device (AICore), 1 Google cloud
    public static final String RAMBLER_PRO = "rambler_pro";     // Gboard's hidden Rambler settings/extras
    public static final String GRAMMAR = "hid_grammar";
    public static final String SMART_COMPOSE = "hid_smart_compose";
    public static final String AUTOFILL = "hid_autofill";
    public static final String BT_MIC = "hid_bt_mic";
    public static final String CLOSE_PROACTIVE = "hid_close_proactive";
    public static final String SPLIT = "hid_split";
    public static final String HIDE_SPACE_LABEL = "hide_space_label";   // no "English" on the space bar
    public static final String LONG_EDIT = "long_edit";             // long-press A/C/X/V/Z/Y: editing shortcut bubble
    public static final String LONG_EDIT_FIRST = "long_edit_first"; // bubble before (left of) the accents
    public static final String LONG_EDIT_MAP = "long_edit_map";     // "a=1,c=4,..." letter -> Shortcuts action
    public static final String CLIP_HISTORY = "hid_clip_history";   // Gboard's hidden "Keep clipboard history for" setting

    // Haptics
    public static final String HAPTICS_ON = "haptics_on";
    public static final String STRENGTH = "strength";       // 0..100
    public static final String STYLE = "style";             // 0 crisp, 1 soft, 2 deep, 3 stock-honor
    public static final String HAPTIC_RELEASE = "haptic_release";
    public static final String HAPTIC_SPACE = "haptic_space";
    public static final String HAPTIC_DELETE = "haptic_delete";
    public static final String HAPTIC_ENTER = "haptic_enter";

    private Prefs() {}

    private static volatile boolean migrated;

    /**
     * Device-protected storage: Gboard runs before the first unlock after a reboot (direct boot),
     * when normal (credential-encrypted) storage throws. Settings written by older versions are
     * moved over once, as soon as the user has unlocked.
     */
    public static SharedPreferences get(Context c) {
        Context app = c.getApplicationContext();
        Context de = app.createDeviceProtectedStorageContext();
        if (!migrated) {
            try {
                android.os.UserManager um = (android.os.UserManager) app.getSystemService(Context.USER_SERVICE);
                if (um == null || um.isUserUnlocked()) {
                    de.moveSharedPreferencesFrom(app, FILE);   // no-op when already moved
                    migrated = true;
                }
            } catch (Throwable ignored) {}
        }
        return de.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    private static final java.util.concurrent.ConcurrentHashMap<String, Object> cache = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile boolean listening;
    /** Bumped on every change: a reader that started before it must not cache its (old) value. */
    private static final java.util.concurrent.atomic.AtomicInteger gen = new java.util.concurrent.atomic.AtomicInteger();

    private static void listen(Context c) {
        if (listening) return;
        try {
            get(c).registerOnSharedPreferenceChangeListener(LISTENER);
            listening = true;      // only once it really worked: retried otherwise
        } catch (Throwable ignored) {}
    }

    private static final SharedPreferences.OnSharedPreferenceChangeListener LISTENER =
            new SharedPreferences.OnSharedPreferenceChangeListener() {
                @Override public void onSharedPreferenceChanged(SharedPreferences sp, String key) {
                    gen.incrementAndGet();
                    cache.clear();
                }
            };

    public static int i(Context c, String k) {
        Object v = cache.get(k);
        if (v instanceof Integer) return (Integer) v;
        listen(c);
        int g = gen.get();
        int r = get(c).getInt(k, defInt(k));
        if (k.equals(JELLY) && reducedMotion(c)) r = 0;   // system "remove animations": no swell / wobble
        if (g == gen.get()) cache.put(k, r);
        return r;
    }

    public static String s(Context c, String k, String def) {
        Object v = cache.get(k);
        if (v instanceof String) return (String) v;
        listen(c);
        int g = gen.get();
        String r = get(c).getString(k, def);
        if (r == null) r = def;
        if (g == gen.get()) cache.put(k, r);
        return r;
    }

    public static boolean b(Context c, String k) {
        Object v = cache.get(k);
        if (v instanceof Boolean) return (Boolean) v;
        listen(c);
        int g = gen.get();
        boolean r = get(c).getBoolean(k, defBool(k));
        if (g == gen.get()) cache.put(k, r);
        return r;
    }

    /** Settings > Accessibility > Remove animations (animator duration scale 0). */
    static boolean reducedMotion(Context c) {
        try {
            return android.provider.Settings.Global.getFloat(c.getContentResolver(),
                    android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f;
        } catch (Throwable t) {
            return false;
        }
    }

    static int defInt(String k) {
        switch (k) {
            case REFRACTION: return 0;
            case THICKNESS: return 15;
            case DEPTH: return 30;
            case DISPERSION: return 0;
            case FROST: return 47;
            case TINT: return 40;
            case EDGE: return 33;
            case JELLY: return 35;
            case STRENGTH: return 70;
            case STYLE: return 0;
            case AI_BACKEND: return 0;
            default: return 50;
        }
    }

    static boolean defBool(String k) {
        if (AI_ALL_LANGS.equals(k) || SPLIT.equals(k) || UNIVERSAL.equals(k) || HIDE_SPACE_LABEL.equals(k)
                || LONG_EDIT_FIRST.equals(k) || LIGHT_AUTO.equals(k)
                || HAPTICS_ON.equals(k) || HAPTIC_RELEASE.equals(k)
                || HAPTIC_SPACE.equals(k) || HAPTIC_DELETE.equals(k) || HAPTIC_ENTER.equals(k)) return false;
        return true;
    }
}
