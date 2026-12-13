package com.liquidglass.kb;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Color;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.util.TypedValue;
import android.view.inputmethod.EditorInfo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;

/**
 * Per-app light-background detection for the non-Honor universal glass path.
 *
 * Keeps the glossy glass 100% untouched on the home screen and dark apps, and activates a smoky
 * dark-gray contrast tint on the keyboard body ONLY while typing inside a white/light-background
 * app (either explicitly listed in {@link Prefs#LIGHT_APPS} or auto-detected from the foreground
 * app's theme via {@link PackageManager}).
 */
final class LightApps {
    private LightApps() {}

    private static final HashMap<String, Boolean> themeCache = new HashMap<>();
    private static int cacheNightMode = -1;
    private static String cachedRawList;
    private static final HashSet<String> included = new HashSet<>();
    private static final HashSet<String> excluded = new HashSet<>();
    private static String homePkg;
    private static boolean homeResolved;
    private static volatile String lastHost;

    /** Most recent foreground app package where the keyboard was opened (excluding LiquidGboard itself). */
    static String lastHostPackage() {
        return lastHost;
    }

    /** Clears cached PackageManager theme probe results (e.g. after user edits the list). */
    static void clearCache() {
        themeCache.clear();
        cachedRawList = null;
    }

    /** Current foreground app package name from the active InputMethodService, or null. */
    static String activePackage(Context c) {
        try {
            InputMethodService ims = GlassWindow.findIms(c);
            EditorInfo ei = ims != null ? ims.getCurrentInputEditorInfo() : null;
            String pkg = ei != null ? ei.packageName : null;
            if (pkg != null && !pkg.isEmpty() && !pkg.equals(c.getPackageName())) {
                lastHost = pkg;
            }
            return pkg;
        } catch (Throwable t) {
            return null;
        }
    }

    /** True when the active foreground app should trigger the dark-mode smoky contrast tint. */
    static boolean isActiveLight(Context c) {
        if (c == null || HonorGlass.available()) return false;
        String pkg = activePackage(c);
        if (pkg == null || pkg.isEmpty() || pkg.equals(c.getPackageName())) return false;
        syncUserList(c);
        String key = pkg.toLowerCase(Locale.ROOT);
        if (excluded.contains(key)) return false;
        if (included.contains(key)) return true;
        if (isLauncher(c, pkg)) return false;
        int night = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        if (night != cacheNightMode) {
            themeCache.clear();
            cacheNightMode = night;
        }
        Boolean cached = themeCache.get(pkg);
        if (cached != null) return cached;
        boolean detected = probeLightTheme(c, pkg);
        if (themeCache.size() > 64) themeCache.clear();
        themeCache.put(pkg, detected);
        return detected;
    }

    /** Normalizes a user-entered list of package names into a clean comma-separated string. */
    static String normalizeList(String raw) {
        if (raw == null) return "";
        ArrayList<String> out = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        for (String part : raw.split("[,\\s;]+")) {
            String s = part.trim();
            if (s.isEmpty()) continue;
            String low = s.toLowerCase(Locale.ROOT);
            if (seen.add(low)) out.add(s);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < out.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(out.get(i));
        }
        return sb.toString();
    }

    /** Number of explicitly listed light-background packages. */
    static int listedCount(Context c) {
        syncUserList(c);
        return included.size();
    }

    private static void syncUserList(Context c) {
        String raw = Prefs.s(c, Prefs.LIGHT_APPS, "");
        if (raw.equals(cachedRawList)) return;
        cachedRawList = raw;
        included.clear();
        excluded.clear();
        for (String part : raw.split("[,\\s;]+")) {
            String s = part.trim().toLowerCase(Locale.ROOT);
            if (s.isEmpty()) continue;
            if (s.startsWith("!") && s.length() > 1) excluded.add(s.substring(1));
            else included.add(s);
        }
    }

    private static boolean isLauncher(Context c, String pkg) {
        if (!homeResolved) {
            homeResolved = true;
            try {
                Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
                ResolveInfo ri = c.getPackageManager().resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY);
                if (ri != null && ri.activityInfo != null) homePkg = ri.activityInfo.packageName;
            } catch (Throwable ignored) {}
        }
        if (pkg.equals(homePkg)) return true;
        String low = pkg.toLowerCase(Locale.ROOT);
        return low.contains("launcher") || low.equals("com.miui.home") || low.equals("com.android.systemui");
    }

    /**
     * Best-effort theme inspection of {@code pkg} via {@link PackageManager}: checks the app's
     * launcher activity theme (falling back to application theme) for bright windowBackground /
     * colorBackground luminance or android.R.attr.isLightTheme. Returns false if unreadable.
     */
    private static boolean probeLightTheme(Context c, String pkg) {
        try {
            PackageManager pm = c.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            int themeRes = 0;
            try {
                Intent launch = pm.getLaunchIntentForPackage(pkg);
                if (launch != null) {
                    ResolveInfo ri = pm.resolveActivity(launch, 0);
                    if (ri != null && ri.activityInfo != null && ri.activityInfo.theme != 0) {
                        themeRes = ri.activityInfo.theme;
                    }
                }
            } catch (Throwable ignored) {}
            if (themeRes == 0) themeRes = ai.theme;
            if (themeRes == 0) return false;
            Resources res = pm.getResourcesForApplication(ai);
            Resources.Theme theme = res.newTheme();
            theme.applyStyle(themeRes, true);

            Boolean bgLight = checkColorAttr(theme, android.R.attr.windowBackground);
            if (bgLight != null) return bgLight;
            Boolean colLight = checkColorAttr(theme, android.R.attr.colorBackground);
            if (colLight != null) return colLight;
            if (Build.VERSION.SDK_INT >= 29) {
                TypedValue tv = new TypedValue();
                if (theme.resolveAttribute(android.R.attr.isLightTheme, tv, true)
                        && tv.type == TypedValue.TYPE_INT_BOOLEAN) {
                    return tv.data != 0;
                }
            }
        } catch (Throwable ignored) {
            // Package visibility restriction or inaccessible theme: fall back to untouched glass.
        }
        return false;
    }

    private static Boolean checkColorAttr(Resources.Theme theme, int attr) {
        TypedValue tv = new TypedValue();
        if (!theme.resolveAttribute(attr, tv, true)) return null;
        if (tv.type < TypedValue.TYPE_FIRST_COLOR_INT || tv.type > TypedValue.TYPE_LAST_COLOR_INT) return null;
        int col = tv.data;
        if (Color.alpha(col) < 180) return null;
        double lum = (0.2126 * Color.red(col) + 0.7152 * Color.green(col) + 0.0722 * Color.blue(col)) / 255.0;
        if (lum >= 0.68) return Boolean.TRUE;
        if (lum <= 0.35) return Boolean.FALSE;
        return null;
    }
}
