package com.liquidglass.kb;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.util.TypedValue;
import android.view.inputmethod.EditorInfo;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/**
 * Per-app light-background detection for the non-Honor universal glass path.
 *
 * Keeps the glossy glass 100% untouched on the home screen and dark apps, and activates a smoky
 * dark-gray contrast tint on the keyboard body ONLY while {@link Prefs#LIGHT_CONTRAST} is ON and
 * the active foreground app is either checked in {@link Prefs#LIGHT_APPS} or (when
 * {@link Prefs#LIGHT_AUTO} is ON) auto-detected as light-themed via {@link PackageManager}.
 */
final class LightApps {
    private LightApps() {}

    static final class AppEntry {
        final String pkg;
        final String label;
        final Drawable icon;
        boolean checked;

        AppEntry(String pkg, String label, Drawable icon, boolean checked) {
            this.pkg = pkg;
            this.label = label;
            this.icon = icon;
            this.checked = checked;
        }
    }

    private static final HashMap<String, Boolean> themeCache = new HashMap<>();
    private static int cacheNightMode = -1;
    private static String cachedRawList;
    private static final HashSet<String> included = new HashSet<>();
    private static final HashSet<String> excluded = new HashSet<>();
    private static final HashSet<String> homePkgs = new HashSet<>();
    private static boolean homeResolved;

    /** Clears cached PackageManager theme probe results and parsed list cache. */
    static void clearCache() {
        themeCache.clear();
        cachedRawList = null;
    }

    /** Current foreground app package name from the active InputMethodService, or null. */
    static String activePackage(Context c) {
        try {
            InputMethodService ims = GlassWindow.findIms(c);
            EditorInfo ei = ims != null ? ims.getCurrentInputEditorInfo() : null;
            return ei != null ? ei.packageName : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** True when the active foreground app should trigger the dark-mode smoky contrast tint. */
    static boolean isActiveLight(Context c) {
        if (c == null || HonorGlass.available() || !Prefs.b(c, Prefs.LIGHT_CONTRAST)) return false;
        String pkg = activePackage(c);
        if (pkg == null || pkg.isEmpty() || pkg.equals(c.getPackageName())) return false;
        syncUserList(c);
        String key = pkg.toLowerCase(Locale.ROOT);
        if (excluded.contains(key)) return false;
        if (included.contains(key)) return true;
        if (!Prefs.b(c, Prefs.LIGHT_AUTO)) return false;
        if (isLauncherPackage(c, pkg)) return false;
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

    /** Returns a mutable set of currently selected package names (lowercased). */
    static HashSet<String> selectedPackages(Context c) {
        syncUserList(c);
        return new HashSet<>(included);
    }

    /** Encodes a set of package names into a clean comma-separated pref string. */
    static String encode(Collection<String> pkgs) {
        if (pkgs == null || pkgs.isEmpty()) return "";
        ArrayList<String> sorted = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        for (String p : pkgs) {
            if (p == null) continue;
            String s = p.trim().toLowerCase(Locale.ROOT);
            if (!s.isEmpty() && seen.add(s)) sorted.add(s);
        }
        Collections.sort(sorted);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < sorted.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(sorted.get(i));
        }
        return sb.toString();
    }

    /** Number of explicitly checked light-background apps. */
    static int listedCount(Context c) {
        syncUserList(c);
        return included.size();
    }

    /**
     * Loads all installed launchable apps (excluding launchers and LiquidGboard itself), sorted
     * with checked apps first, then alphabetical by app name. Call on a background thread.
     */
    static ArrayList<AppEntry> loadLaunchableApps(Context c, HashSet<String> selected) {
        ArrayList<AppEntry> entries = new ArrayList<>();
        try {
            PackageManager pm = c.getPackageManager();
            String selfPkg = c.getPackageName();
            Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> activities = pm.queryIntentActivities(query, 0);
            HashSet<String> seen = new HashSet<>();
            for (ResolveInfo ri : activities) {
                if (ri == null || ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (pkg == null || pkg.isEmpty() || pkg.equals(selfPkg)) continue;
                String low = pkg.toLowerCase(Locale.ROOT);
                if (!seen.add(low)) continue;
                if (isLauncherPackage(c, pkg)) continue;
                CharSequence cs = null;
                try { cs = ri.loadLabel(pm); } catch (Throwable ignored) {}
                String label = cs != null && cs.length() > 0 ? cs.toString().trim() : pkg;
                Drawable icon = null;
                try { icon = ri.loadIcon(pm); } catch (Throwable ignored) {}
                entries.add(new AppEntry(pkg, label, icon, selected.contains(low)));
            }
            Collections.sort(entries, new Comparator<AppEntry>() {
                @Override public int compare(AppEntry a, AppEntry b) {
                    if (a.checked != b.checked) return a.checked ? -1 : 1;
                    int cmp = String.CASE_INSENSITIVE_ORDER.compare(a.label, b.label);
                    return cmp != 0 ? cmp : a.pkg.compareToIgnoreCase(b.pkg);
                }
            });
        } catch (Throwable t) {
            L.e("load launchable apps", t);
        }
        return entries;
    }

    static boolean isLauncherPackage(Context c, String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        synchronized (homePkgs) {
            if (!homeResolved) {
                homeResolved = true;
                try {
                    PackageManager pm = c.getPackageManager();
                    Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
                    List<ResolveInfo> homes = pm.queryIntentActivities(i, PackageManager.MATCH_DEFAULT_ONLY);
                    if (homes != null) {
                        for (ResolveInfo ri : homes) {
                            if (ri != null && ri.activityInfo != null && ri.activityInfo.packageName != null) {
                                homePkgs.add(ri.activityInfo.packageName.toLowerCase(Locale.ROOT));
                            }
                        }
                    }
                    ResolveInfo def = pm.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY);
                    if (def != null && def.activityInfo != null && def.activityInfo.packageName != null) {
                        homePkgs.add(def.activityInfo.packageName.toLowerCase(Locale.ROOT));
                    }
                } catch (Throwable ignored) {}
            }
            String low = pkg.toLowerCase(Locale.ROOT);
            if (homePkgs.contains(low)) return true;
            return low.contains("launcher") || low.equals("com.miui.home") || low.equals("com.android.systemui");
        }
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
