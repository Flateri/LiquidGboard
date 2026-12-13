package com.liquidgboard.engine;

import com.reandroid.apk.ApkModule;
import com.reandroid.apk.ResFile;
import com.reandroid.archive.ByteInputSource;
import com.reandroid.arsc.chunk.xml.AndroidManifestBlock;
import com.reandroid.arsc.chunk.xml.ResXmlAttribute;
import com.reandroid.arsc.chunk.xml.ResXmlDocument;
import com.reandroid.arsc.chunk.xml.ResXmlElement;
import com.reandroid.arsc.value.Entry;
import com.reandroid.arsc.value.ValueType;
import com.reandroid.dex.key.TypeKey;
import com.reandroid.dex.model.DexClass;
import com.reandroid.dex.model.DexDirectory;
import com.reandroid.dex.model.DexFile;
import com.reandroid.dex.model.DexLayout;
import com.reandroid.dex.smali.SmaliReader;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * LiquidGboard patches, applied on the device to the user's own Gboard 18.4.1.985164140
 * (merged from its installed split APKs). Same steps as patcher/liquidgboard_patch.py, done on
 * the binary APK with ARSCLib instead of an apktool decode/rebuild.
 */
public final class Patcher {
    public interface Log { void line(String s); }

    public static final String GBOARD = "com.google.android.inputmethod.latin";
    public static final String TESTED_VERSION = "18.4.1.985164140";

    private static final String H = "Lcom/liquidglass/kb/Haptics;";
    private static final String G = "Lcom/liquidglass/kb/Glass;";

    // android:* attribute ids
    private static final int A_NAME = 0x01010003, A_LABEL = 0x01010001, A_ICON = 0x01010002, A_THEME = 0x01010000,
            A_EXPORTED = 0x01010010, A_ENABLED = 0x0101000e, A_TASK_AFFINITY = 0x01010012, A_ALLOW_BACKUP = 0x01010280,
            A_AUTHORITIES = 0x01010018, A_TITLE = 0x010101e1, A_SUMMARY = 0x010101e9, A_KEY = 0x010101e8,
            A_PERSISTENT = 0x0101000d, A_SELECTABLE = 0x010101e6, A_FRAGMENT = 0x010102e3, A_TARGET_PACKAGE = 0x01010021,
            A_TARGET_CLASS = 0x0101002f, A_ACTION = 0x0101002d, A_VALUE = 0x01010024;
    private static final int THEME_DAYNIGHT = 0x010302e3;

    private static final String[] OFF = {"WebDebugBridgeContentProvider", "AppDoctorReceiver", "DecoderStateReportActivity",
            "QualityBugReportActivity", "FeatureSplitDebugActivity", "ColdStartupTraceContentProvider", "LifeboatReceiver",
            "FeatureSplitMultiprocessMetricsService", "AccountRemovedBroadcastReceiver", "AccountsCapabilitiesChangedReceiver",
            "LinkReceivingLauncherActivity", "SharingLinkReceiveActivity", "CrossProfileConnector_Service",
            "CanInteractAcrossProfilesBroadcastReceiver", "ExampleStoreServiceMultiplexer",
            "SpeechPrecomputedFeatureExampleStoreService", "NwpSanityCheckEvalExampleStoreService",
            "LocalComputationResultHandlingService", "FederatedResultHandlingService"};

    private final String newPkg;
    private final Log log;
    private DexFile dex;     // the code file being worked on

    private boolean analyticsOff = true;

    /** Block Gboard's Google analytics (on by default). Online features don't use this channel. */
    public Patcher setAnalyticsOff(boolean off) { analyticsOff = off; return this; }

    private byte[] iconBg, iconFg, iconMono;

    /** LiquidGboard's own launcher icon (adaptive layers, PNG); null keeps Gboard's. */
    public Patcher setIcon(byte[] bg, byte[] fg, byte[] mono) {
        iconBg = bg; iconFg = fg; iconMono = mono;
        return this;
    }

    public Patcher(String newPkg, Log log) {
        this.newPkg = newPkg;
        this.log = log;
    }

    public static final class PatchException extends Exception {
        PatchException(String m) { super(m); }
    }

    private static void die(String m) throws PatchException {
        throw new PatchException("patch failed: " + m + " (this Gboard version changed something LiquidGboard looks for;"
                + " please open an issue on GitHub with this log. Tested on " + TESTED_VERSION + ")");
    }

    // ------------------------------------------------------------------ entry

    /**
     * Step 1, code: reads the dex files straight from Gboard's base APK (only the base has code),
     * one at a time, and writes the changed ones plus the patched-classes dex and our helper dex
     * into {@code outDir}. Done before merging the splits: the merged app (~200 MB) and one open
     * dex (~250-290 MB) don't fit together in an app's 512 MB heap.
     * @return code file name -> file to put in the APK
     */
    public java.util.Map<String, java.io.File> patchCode(java.io.File baseApk, byte[] helperDex, java.io.File outDir) throws Exception {
        outDir.mkdirs();
        java.util.Map<String, java.io.File> out = new java.util.LinkedHashMap<>();
        log.line("[0] finding Gboard's internals by fingerprint, one code file at a time");
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(baseApk)) {
            int n = 1;
            for (; z.getEntry(n == 1 ? "classes.dex" : "classes" + n + ".dex") != null; n++) {
                String name = n == 1 ? "classes.dex" : "classes" + n + ".dex";
                byte[] bytes;
                java.util.zip.ZipEntry ze = z.getEntry(name);
                try (java.io.InputStream in = z.getInputStream(ze)) { bytes = readAll(in, ze.getSize()); }
                dex = DexFile.read(bytes);
                bytes = null;
                int before = applied;
                scan(dex);
                rules();
                if (applied > before) {
                    dex.refreshFull();      // recompute sizes, offsets, checksums and sort tables before writing
                    java.io.File f = new java.io.File(outDir, name);
                    try (java.io.OutputStream o = new java.io.FileOutputStream(f)) { dex.write(o); }
                    out.put(name, f);
                }
                dex.close();
                dex = null;
                System.gc();
            }
            checkRequired();
            java.io.File pf = new java.io.File(outDir, "classes" + n + ".dex");
            patched.refreshFull();   // sorts the string / type / method tables: ART rejects an unsorted dex
            try (java.io.OutputStream o = new java.io.FileOutputStream(pf)) { patched.write(o); }
            patched.close();
            patched = null;
            out.put(pf.getName(), pf);
            log.line("patched Gboard classes -> " + pf.getName() + " (" + pf.length() / 1024 + " KB)");
            java.io.File hf = new java.io.File(outDir, "classes" + (n + 1) + ".dex");
            try (java.io.OutputStream o = new java.io.FileOutputStream(hf)) { o.write(helperDex); }
            out.put(hf.getName(), hf);
            log.line("LiquidGboard helper -> " + hf.getName() + " (" + hf.length() / 1024 + " KB)");
        }
        System.gc();
        return out;
    }

    /** Step 2, the merged app: patched code files in, manifest + settings screens. */
    public void patchApp(ApkModule m, java.util.Map<String, java.io.File> code) throws Exception {
        AndroidManifestBlock mf = m.getAndroidManifest();
        String old = mf.getPackageName();
        if (!GBOARD.equals(old)) die("Expected the original Google Gboard (" + GBOARD + "), found " + old
                + ". Install or select the original Gboard as the patch source.");
        for (java.util.Map.Entry<String, java.io.File> e : code.entrySet())
            m.getZipEntryMap().add(new com.reandroid.archive.FileInputSource(e.getValue(), e.getKey()));
        manifest(mf, old);
        resPackage(m, old);
        icon(m, mf);
        m.keepManifestChanges();
        settings(m, old);
        log.line("patches applied");
    }

    // ------------------------------------------------------------------ Rambler (dictation native lib)

    public static final String DICTATION_LIB = "libdictation_jni.so";

    /** Rambler voice typing needs Gboard's dictation feature split's native library. */
    public static boolean hasDictation(ApkModule m, String abi) {
        return m.getZipEntryMap().contains("lib/" + abi + "/" + DICTATION_LIB);
    }

    /**
     * Finds lib/<abi>/libdictation_jni.so in what the user supplies: the .so itself, Gboard's
     * dictation split APK, or a whole APKMirror bundle (.apkm / .apks / .xapk: zips of split APKs).
     * Its JNI interface is unobfuscated and has stayed identical across Gboard versions.
     */
    private static final int MAX_LIB = 64 << 20;   // the real library is ~4 MB

    public static byte[] findDictationLib(java.io.File src, String abi) throws java.io.IOException {
        String want = "lib/" + abi + "/" + DICTATION_LIB;
        // a bare .so: recognised by its ELF header, not the file name (the picked file is a temp copy)
        try (java.io.InputStream in = new java.io.FileInputStream(src)) {
            byte[] h = new byte[4];
            if (in.read(h) == 4 && h[0] == 0x7f && h[1] == 'E' && h[2] == 'L' && h[3] == 'F') {
                return src.length() <= MAX_LIB ? java.nio.file.Files.readAllBytes(src.toPath()) : null;
            }
        }
        // a split APK or an APK bundle (.apkm / .apks / .xapk = zip of APKs): random access, streamed,
        // only the one library is ever held in memory (a whole 130 MB bundle in RAM ran out of heap)
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(src)) {
            java.util.zip.ZipEntry direct = z.getEntry(want);
            if (direct != null) return readCapped(z.getInputStream(direct));
            java.util.List<java.util.zip.ZipEntry> apks = new ArrayList<>();
            java.util.Enumeration<? extends java.util.zip.ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                java.util.zip.ZipEntry e = en.nextElement();
                if (e.getName().endsWith(".apk") && !e.getName().contains("..")) apks.add(e);
            }
            // the dictation split first, then the ABI split, then the rest
            apks.sort((a, b) -> rank(a.getName(), abi) - rank(b.getName(), abi));
            for (java.util.zip.ZipEntry e : apks) {
                try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(z.getInputStream(e))) {
                    java.util.zip.ZipEntry ne;
                    while ((ne = in.getNextEntry()) != null) {
                        if (ne.getName().equals(want)) return readCapped(in);
                    }
                }
            }
        } catch (java.util.zip.ZipException notAZip) {
            return null;
        }
        return null;
    }

    private static int rank(String name, String abi) {
        if (name.contains("dictation")) return 0;
        if (name.contains(abi.replace('-', '_')) || name.contains(abi)) return 1;
        return 2;
    }

    private static byte[] readCapped(java.io.InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        int r;
        while ((r = in.read(buf)) > 0) {
            bo.write(buf, 0, r);
            if (bo.size() > MAX_LIB) throw new java.io.IOException("voice module too large");
        }
        return bo.toByteArray();
    }

    private static byte[] readAll(java.io.InputStream in, long size) throws java.io.IOException {
        if (size <= 0 || size > Integer.MAX_VALUE - 8) return readAll(in);
        byte[] b = new byte[(int) size];
        new java.io.DataInputStream(in).readFully(b);
        return b;
    }

    private static byte[] readAll(java.io.InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        int r;
        while ((r = in.read(buf)) > 0) bo.write(buf, 0, r);
        return bo.toByteArray();
    }

    /** Adds the dictation library (stored uncompressed, like Gboard's own native libs). */
    public void addDictation(ApkModule m, String abi, byte[] so) {
        ByteInputSource src = new ByteInputSource(so, "lib/" + abi + "/" + DICTATION_LIB);
        src.setMethod(java.util.zip.ZipEntry.STORED);
        m.getZipEntryMap().add(src);
        log.line("Rambler: dictation library added (" + so.length / 1024 + " KB)");
    }

    /** Native libs stored and 16 KB aligned (16 KB page devices), everything else 4 bytes. */
    public static void align(java.io.File in, java.io.File out) throws java.io.IOException {
        com.reandroid.archive.writer.ZipAligner za = com.reandroid.archive.writer.ZipAligner.apkAligner();
        za.setFileAlignment(com.reandroid.archive.writer.ZipAligner.PREDICATE_NATIVE_LIBS, 16384);
        com.reandroid.archive.ZipAlign.align(in, out, za);
    }

    // ------------------------------------------------------------------ code (smali)

    /**
     * Every class we change moves into one new dex of its own: Gboard's dex files sit at the 64K
     * method-reference limit, so adding our hook calls to them overflows (the Python patcher had a
     * rebalancing step for this). Classes in different dex files see each other normally.
     */
    private DexFile patched;

    private DexClass find(String type) {
        TypeKey k = TypeKey.create(type);
        DexClass c = patched != null ? patched.getDexClass(k) : null;
        return c != null ? c : dex.getDexClass(k);
    }

    private String get(String type) throws Exception {
        DexClass c = find(type);
        if (c == null) die("class " + type + " not found");
        return c.toSmali();
    }

    private void put(String type, String smali) throws Exception {
        if (patched == null) patched = DexFile.createDefault();
        DexClass c = find(type);
        c.removeSelf();
        patched.getOrCreateFirst().fromSmali(SmaliReader.of(smali));
    }

    private boolean has(String type) {
        return find(type) != null;
    }

    private static String insertAfter(String s, String anchor, String add, String what) throws PatchException {
        int i = s.indexOf(anchor);
        if (i < 0) die(what);
        return s.substring(0, i + anchor.length()) + add + s.substring(i + anchor.length());
    }

    private static String attachMethod(String superclass, String call) {
        return "\n.method protected onAttachedToWindow()V\n    .locals 0\n\n"
                + "    invoke-super {p0}, " + superclass + "->onAttachedToWindow()V\n\n"
                + "    invoke-static {p0}, " + G + "->" + call + "(Landroid/view/View;)V\n\n"
                + "    return-void\n.end method\n";
    }

    private void addAttach(String type, String superclass, String call) throws Exception {
        String s = get(type);
        if (declares(s, "onAttachedToWindow()V")) die(type + " already declares onAttachedToWindow");
        put(type, s + attachMethod(superclass, call));
    }

    // ---- fingerprints: Gboard's obfuscated names change every build, these strings / shapes don't
    private static final String FP_PRESS = "com/google/android/libraries/inputmethod/keypresseffect/module/PressEffectPlayerImpl";
    private static final String FP_LANG_QUEUE = "com/google/android/libraries/inputmethod/voice/smartdictation/service/languagedownload/LanguageDownloadQueue";
    private static final String FP_SIGNATURE = "com/google/android/libraries/inputmethod/utils/SignatureUtils";
    private static final String FP_FLAG = "Invalid flag: ";
    /** Play Services' analytics (Clearcut) service: the only channel Gboard's usage logging leaves through. */
    private static final String FP_CLEARCUT = "com.google.android.gms.clearcut.service.START";
    private static final String CLEARCUT_DEAD = "com.liquidgboard.analytics.disabled";
    private static final String T_SOFT_KEYBOARD = "Lcom/google/android/libraries/inputmethod/widgets/SoftKeyboardView;";
    private static final String T_ACTION_DEF = "Lcom/google/android/libraries/inputmethod/metadata/ActionDef;";

    private final java.util.Map<String, String> owner = new java.util.HashMap<>();   // fingerprint string -> class

    private static final java.util.Set<String> WANT = new java.util.HashSet<>(java.util.Arrays.asList(FP_PRESS, FP_LANG_QUEUE, FP_SIGNATURE, FP_FLAG, FP_CLEARCUT));

    /** One pass over every instruction of a code file: which class uses each fingerprint string. */
    private void scan(DexFile f) {
        java.util.Set<String> want = WANT;
        {
            for (DexLayout l : f) {
                Iterator<com.reandroid.dex.model.DexInstruction> it = l.getDexInstructions();
                while (it.hasNext() && owner.size() < want.size()) {
                    com.reandroid.dex.model.DexInstruction ins = it.next();
                    String str = ins.getString();
                    if (str == null || !want.contains(str) || owner.containsKey(str)) continue;
                    com.reandroid.dex.model.DexMethod dm = ins.getDexMethod();
                    // logger names are set in the class's own static initializer; other classes
                    // may mention them too. The flag message lives in a regular method.
                    if (!FP_FLAG.equals(str) && !FP_CLEARCUT.equals(str) && !"<clinit>".equals(dm.getName())) continue;
                    owner.put(str, dm.getDexClass().getKey().getTypeName());
                }
            }
        }
    }

    private String ownerOf(String fp, String what) throws PatchException {
        String t = owner.get(fp);
        if (t == null) die(what + " not found (fingerprint changed in this Gboard build)");
        return t;
    }

    /** Static-method variant (the signature check is a static utility). */
    private static Matcher staticHeader(String smali, String sigRegex) {
        Matcher m = Pattern.compile("\\.method [^\\n]*\\bstatic\\b[^\\n]*?" + sigRegex + "\\n    \\.locals (\\d+)\\n").matcher(smali);
        return m.find() ? m : null;
    }

    /** Header ".method ... name(params)ret\n    .locals N\n" of a method whose body contains {@code mustContain}. */
    private static Matcher methodHeader(String smali, String sigRegex, String mustContain) {
        // instance methods only: in a static method p0/p1 are different arguments (VerifyError)
        Matcher m = Pattern.compile("\\.method (?![^\\n]*\\bstatic\\b)[^\\n]*?" + sigRegex + "\\n    \\.locals (\\d+)\\n").matcher(smali);
        while (m.find()) {
            int end = smali.indexOf(".end method", m.end());
            if (mustContain == null || smali.substring(m.end(), end).contains(mustContain)) return m;
        }
        return null;
    }

    /** The class itself declares this method (not merely calls it). */
    private static boolean declares(String smali, String nameSig) {
        return Pattern.compile("\\n\\.method [^\\n]*" + Pattern.quote(nameSig) + "\\n").matcher(smali).find();
    }

    private static String insertAt(String s, int at, String add) {
        return s.substring(0, at) + add + s.substring(at);
    }

    // ---- rules: each runs once, in whichever code file holds its target class
    private int applied;
    private final java.util.Set<String> done = new java.util.HashSet<>();
    private int popupCount;

    private boolean here(String type) {
        return type != null && dex.getDexClass(TypeKey.create(type)) != null;
    }

    private boolean once(String rule, String type) {
        if (done.contains(rule) || !here(type)) return false;
        done.add(rule);
        applied++;
        return true;
    }

    private static final String T_INPUT_VIEW = "Lcom/google/android/libraries/inputmethod/inputview/InputView;";
    private static final String T_LANG_SETTINGS = "Lcom/google/android/apps/inputmethod/libs/languageselection/preference/LanguageSpecificSettingFragment;";
    private static final String T_SOFT_KEY = "Lcom/google/android/libraries/inputmethod/widgets/SoftKeyView;";
    private static final String T_DRAG = "Lcom/google/android/libraries/inputmethod/accesspoint/impl/AccessPointDragPopupView;";
    private static final String T_HEADER_PREF = "com.google.android.libraries.inputmethod.settings.widget.HeaderPreference";
    private static final String T_RAMBLER = "Lcom/google/android/libraries/inputmethod/companionwidget/widget/RamblerAlWidgetSoftKeyboardView;";

    private void rules() throws Exception {
        String s;
        if (once("press", owner.get(FP_PRESS))) {
            log.line("[1] haptics: Gboard's press effects -> Honor haptic engine");
            String press = ownerOf(FP_PRESS, "key press effects");
            s = get(press);
            Matcher mo = Pattern.compile("invoke-virtual \\{(\\w+), (\\w+)\\}, Landroid/view/View;->performHapticFeedback\\(I\\)Z").matcher(s);
            int n = 0;
            StringBuffer sb = new StringBuffer();
            while (mo.find()) {
                n++;
                mo.appendReplacement(sb, Matcher.quoteReplacement("invoke-static {" + mo.group(1) + ", " + mo.group(2) + "}, " + H + "->perform(Landroid/view/View;I)Z"));
            }
            mo.appendTail(sb);
            s = sb.toString();
            if (n == 0) die("haptic calls");
            // the (View, int) effect entry point: the one that plays the basic tap effect
            Matcher d = methodHeader(s, "\\w+\\(Landroid/view/View;I\\)V", "performBasicTapEffect");
            if (d == null) die("press effect entry");
            s = insertAt(s, d.end(), "\n    invoke-static {p1}, " + H + "->note(Landroid/view/View;)V\n");
            // the custom-strength path: the (int) method that builds a VibrationEffect
            Matcher f = methodHeader(s, "\\w+\\(I\\)V", "VibrationEffect");
            if (f == null || Integer.parseInt(f.group(1)) < 1) die("custom vibration method");
            s = insertAt(s, f.end(), "\n    invoke-static {p1}, " + H + "->vibrate(I)Z\n\n    move-result v0\n\n    if-eqz v0, :lkb_0\n\n    return-void\n\n    :lkb_0\n");
            put(press, s);

        }
        if (once("inputview", T_INPUT_VIEW)) {
            log.line("[2] glass + touch hooks on the keyboard view");
            String iv = "Lcom/google/android/libraries/inputmethod/inputview/InputView;";
            s = get(iv);
            Matcher dt = Pattern.compile("(\\.method public [^\\n]*dispatchTouchEvent\\(Landroid/view/MotionEvent;\\)Z\\n    \\.locals (\\d+)\\n)").matcher(s);
            if (!dt.find()) die("InputView.dispatchTouchEvent");
            String hook = Integer.parseInt(dt.group(2)) >= 1
                    // editing shortcuts may take a gesture: then Gboard doesn't see it
                    ? "\n    invoke-static {p0, p1}, " + H + "->touchConsume(Landroid/view/View;Landroid/view/MotionEvent;)Z\n\n    move-result v0\n\n"
                      + "    if-eqz v0, :lkb_touch\n\n    const/4 v0, 0x1\n\n    return v0\n\n    :lkb_touch\n"
                    : "\n    invoke-static {p0, p1}, " + H + "->touch(Landroid/view/View;Landroid/view/MotionEvent;)V\n";
            s = s.substring(0, dt.end()) + hook + s.substring(dt.end());
            if (declares(s, "onAttachedToWindow()V")) die("InputView already declares onAttachedToWindow");
            put(iv, s + attachMethod(superOf(iv), "attach"));

        }
        for (String t : popupClasses()) {
            if (done.contains("popup:" + t) || declares(get(t), "onAttachedToWindow()V")) continue;
            done.add("popup:" + t);
            applied++;
            addAttach(t, superOf(t), "popup");
            popupCount++;
        }
        if (once("drag", T_DRAG) && !declares(get(T_DRAG), "onAttachedToWindow()V")) { addAttach(T_DRAG, superOf(T_DRAG), "popup"); popupCount++; }
        if (once("key", T_SOFT_KEY)) {
            log.line("[3] keys: glass + background gate");
            String key = "Lcom/google/android/libraries/inputmethod/widgets/SoftKeyView;";
            String keySuper = superOf(key);
            addAttach(key, keySuper, "key");

            s = get(key);
            if (declares(s, "setBackgroundDrawable(Landroid/graphics/drawable/Drawable;)V")) die("SoftKeyView already overrides setBackgroundDrawable");
            put(key, s + "\n.method public setBackgroundDrawable(Landroid/graphics/drawable/Drawable;)V\n    .locals 1\n\n"
                    + "    invoke-static {p0, p1}, " + G + "->keyBackground(Landroid/view/View;Landroid/graphics/drawable/Drawable;)Z\n\n"
                    + "    move-result v0\n\n    if-eqz v0, :lkb_set\n\n    return-void\n\n    :lkb_set\n"
                    + "    invoke-super {p0, p1}, " + keySuper + "->setBackgroundDrawable(Landroid/graphics/drawable/Drawable;)V\n\n"
                    + "    return-void\n.end method\n");

        }
        String ims = imeService();
        if (once("ime", ims)) {
            log.line("[4] held-delete ticks");
            s = get(ims);
            Matcher us = methodHeader(s, "onUpdateSelection\\(IIIIII\\)V", null);
            if (us == null) die("onUpdateSelection");
            s = insertAt(s, us.end(), "\n    invoke-static {p1, p3}, " + H + "->selection(II)V\n");
            // the keyboard always in night mode (dark theme layers under the glass), set before Gboard
            // reads the configuration to pick its theme
            String dm = "Lcom/liquidglass/kb/DarkMode;";
            Matcher oc = methodHeader(s, "onCreate\\(\\)V", null);
            if (oc != null) s = insertAt(s, oc.end(), "\n    invoke-static/range {p0 .. p0}, " + dm + "->force(Landroid/content/Context;)V\n");
            else log.line("    (no onCreate on the keyboard service: night mode from config changes only)");
            Matcher cc = methodHeader(s, "onConfigurationChanged\\(Landroid/content/res/Configuration;\\)V", null);
            if (cc != null) s = insertAt(s, cc.end(), "\n    invoke-static/range {p0 .. p1}, " + dm + "->force(Landroid/content/Context;Landroid/content/res/Configuration;)V\n");
            else log.line("    (no onConfigurationChanged on the keyboard service)");
            put(ims, s);

        }
        if (once("flag", owner.get(FP_FLAG))) {
            log.line("[5] Rambler voice + AI Writing Tools flags");
            if (!patchFlagGetter()) log.line("    Optional feature flags unavailable on this Gboard version. Keeping Gboard's own flags.");
        }
        if (once("queue", owner.get(FP_LANG_QUEUE))) {
            log.line("[6] language download guard");
            String queue = owner.get(FP_LANG_QUEUE);
            {
                s = get(queue);
                Matcher dl = methodHeader(s, "\\w+\\(Ljava/lang/String;L[^;]+;Ljava/util/function/Consumer;\\)V", null);
                if (dl != null && Integer.parseInt(dl.group(1)) >= 1) {
                    put(queue, insertAt(s, dl.end(), "\n    invoke-static {p1, p2}, Lcom/liquidglass/kb/Flags;->skipDownload(Ljava/lang/String;Ljava/lang/Object;)Z\n\n"
                            + "    move-result v0\n\n    if-eqz v0, :lkb_dl\n\n    return-void\n\n    :lkb_dl\n"));
                } else log.line("  (download guard method not found: skipped)");
            }

        }
        if (once("signature", owner.get(FP_SIGNATURE))) {
            log.line("[7] signature check (Gboard refuses to run when not signed by Google)");
            String sig = ownerOf(FP_SIGNATURE, "signature check");
            s = get(sig);
            Matcher sc = staticHeader(s, "\\w+\\(Landroid/content/Context;Ljava/lang/String;\\)Z");
            if (sc == null) die("signature verifier");
            if (Integer.parseInt(sc.group(1)) < 1) die("signature verifier registers");
            // only LiquidGboard itself is treated as Google-signed; every other package keeps Gboard's real check
            String hook = "Lcom/liquidglass/kb/Flags;->trusted(Landroid/content/Context;Ljava/lang/String;)Z";
            if (!s.contains(hook)) {
                put(sig, insertAt(s, sc.end(), "\n    invoke-static {p0, p1}, " + hook + "\n\n    move-result v0\n\n"
                        + "    if-eqz v0, :lkb_sig_real\n\n    const/4 v0, 0x1\n\n    return v0\n\n    :lkb_sig_real\n"));
            }

        }
        if (once("languages", T_LANG_SETTINGS)) {
            // multilingual typing: Gboard caps the extra languages (2 = 3 in total) in its language
            // settings screen; when a language supports multilingual typing at all, lift the cap
            String ls = get(T_LANG_SETTINGS);
            Matcher lm = Pattern.compile("(invoke-interface \\{(v\\d+)\\}, L[^;]+;->d\\(\\)I\\s*\\n(?:\\s*\\.line \\d+\\s*\\n)*\\s*move-result \\2\\s*\\n)").matcher(ls);
            if (lm.find() && !ls.contains(":lkb_langs")) {
                String r = lm.group(2);
                String ins = "\n    if-lez " + r + ", :lkb_langs\n\n    const/16 " + r + ", 0x63\n\n    :lkb_langs\n";
                put(T_LANG_SETTINGS, ls.substring(0, lm.end()) + ins + ls.substring(lm.end()));
                log.line("[8c] multilingual typing: no 3-language limit");
            } else log.line("  (multilingual limit not found: skipped)");
        }
        if (analyticsOff && once("analytics", owner.get(FP_CLEARCUT))) {
            log.line("[8b] analytics off: Gboard's Clearcut logging can't reach Play Services");
            // the Clearcut client's service action: point it at an action nothing answers, so the
            // client fails to connect (the normal "Play Services unavailable" path) and log events
            // are dropped inside the keyboard. Search, voice, AI tools and flags use other channels.
            String cc = owner.get(FP_CLEARCUT);
            s = get(cc);
            String q = "\"" + FP_CLEARCUT + "\"";
            if (!s.contains(q)) die("analytics client");
            put(cc, s.replace(q, "\"" + CLEARCUT_DEAD + "\""));
        }
        if (once("rambler", T_RAMBLER)) {
            log.line("[8] Rambler widget hooks");
            String rw = T_RAMBLER;
        {
                s = get(rw);
                String hook = "\n    invoke-static {p0}, " + G + "->ramblerWidget(Landroid/view/View;)V\n";
                if (!s.contains("Glass;->ramblerWidget")) {
                    Matcher a = Pattern.compile("invoke-super \\{p0\\}, L[^;]+;->onDetachedFromWindow\\(\\)V\\n").matcher(s);
                    Matcher b = Pattern.compile("invoke-super \\{p0, p1, p2\\}, L[^;]+;->onVisibilityChanged\\(Landroid/view/View;I\\)V\\n").matcher(s);
                    if (a.find() && b.find()) {
                        int first = Math.min(a.end(), b.end()), second = Math.max(a.end(), b.end());
                        s = insertAt(insertAt(s, second, hook), first, hook);
                        put(rw, s);
                    } else log.line("  (Rambler widget changed: glow hook skipped)");
                }
            }
        }
    }

    private boolean patchFlagGetter() throws Exception {
        String flag = ownerOf(FP_FLAG, "feature flag class");
        String s = get(flag);
        String fc = Pattern.quote(flag);
        // value getter: iget-object vX, p0, <flag>-><holder>:<H>  ...  iget-object p0, vX, <H>-><v>:Object ... return-object p0
        // the value getter: the ()Object method that throws "Invalid flag: "
        Matcher gm = methodHeader(s, "\\w+\\(\\)Ljava/lang/Object;", FP_FLAG);
        if (gm == null) return false;
        int gEnd = s.indexOf(".end method", gm.end());
        String body = s.substring(gm.end(), gEnd);
        // iget-object vX, p0, <flag>-><holder>:<Holder> ... iget-object p0, vX, <Holder>-><v>:Object ... return-object p0
        Matcher fg = Pattern.compile("^(.*?iget-object (v\\d+), p0, " + fc + "->\\w+:(L[^;]+;).*?)iget-object p0, \\2, \\3->(\\w+):Ljava/lang/Object;(.*?)return-object p0", Pattern.DOTALL).matcher(body);
        if (!fg.find()) return false;
        Matcher nameField = Pattern.compile("iget-object (\\w+), \\1, " + fc + "->(\\w+):Ljava/lang/String;\\n").matcher(s);
        if (!nameField.find()) return false;
        // two fresh registers (.locals + 2): no existing register is overwritten, whatever the
        // rest of the method still reads (p registers renumber themselves with .locals)
        int loc = Integer.parseInt(gm.group(1));
        if (loc + 2 > 15) return false;   // p0 becomes v(loc+2): must fit 4-bit iget operands
        String reg = fg.group(2), other = "v" + loc, nameReg = "v" + (loc + 1);
        String newBody = fg.group(1)
                + "iget-object " + other + ", " + reg + ", " + fg.group(3) + "->" + fg.group(4) + ":Ljava/lang/Object;\n\n"
                + "    iget-object " + nameReg + ", p0, " + flag + "->" + nameField.group(2) + ":Ljava/lang/String;\n\n"
                + "    invoke-static {" + nameReg + ", " + other + "}, Lcom/liquidglass/kb/Flags;->value(Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/Object;\n\n"
                + "    move-result-object p0\n" + fg.group(5) + "return-object p0" + body.substring(fg.end());
        String header = s.substring(0, gm.start(1)) + (loc + 2) + s.substring(gm.end(1), gm.end());
        s = header + newBody + s.substring(gEnd);
        put(flag, s);
        return true;
    }

    private void checkRequired() throws PatchException {
        String[][] req = {{"press", "key press effects (haptics)"}, {"inputview", "keyboard view"}, {"key", "key view"},
                {"ime", "keyboard service"}, {"signature", "signature check"}};
        for (String[] r : req) if (!done.contains(r[0])) die(r[1] + " not found (fingerprint changed in this Gboard build)");
        if (analyticsOff && !done.contains("analytics")) log.line("  analytics client not found in this build: analytics NOT blocked");
        log.line("  " + popupCount + " popup types" + (done.contains("queue") ? "" : ", no download queue (skipped)")
                + (done.contains("rambler") ? "" : ", no Rambler widget (skipped)"));
    }

    private String superOf(String type) throws Exception {
        DexClass c = find(type);
        if (c == null) die("class " + type);
        return c.getSuperClassKey().getTypeName();
    }

    /** Gboard's IME service: the InputMethodService subclass that handles selection updates. */
    private String imeService() throws Exception {
        Iterator<DexClass> it = dex.searchExtending(TypeKey.create("Landroid/inputmethodservice/InputMethodService;"));
        while (it.hasNext()) {
            DexClass c = it.next();
            Iterator<com.reandroid.dex.model.DexMethod> ms = c.getDeclaredMethods();
            while (ms.hasNext()) if ("onUpdateSelection".equals(ms.next().getName())) return c.getKey().getTypeName();
        }
        return null;   // not in this code file
    }

    /** Every popup view type: a View subclass with Gboard's popup method (SoftKeyboardView, View, x, y, ActionDef, ...). */
    private List<String> popupClasses() {
        List<String> out = new ArrayList<>();
        Iterator<DexClass> it = dex.getDexClasses(k -> true);
        while (it.hasNext()) {
            DexClass c = it.next();
            String sup = c.getSuperClassKey() != null ? c.getSuperClassKey().getTypeName() : "";
            if (!sup.equals("Landroid/widget/LinearLayout;") && !sup.equals("Landroid/widget/FrameLayout;")) continue;
            Iterator<com.reandroid.dex.model.DexMethod> ms = c.getDeclaredMethods();
            while (ms.hasNext()) {
                com.reandroid.dex.key.MethodKey mk = ms.next().getKey();
                if (mk.getParametersCount() >= 5 && T_SOFT_KEYBOARD.equals(mk.getParameter(0).getTypeName())
                        && T_ACTION_DEF.equals(mk.getParameter(4).getTypeName())) {
                    out.add(c.getKey().getTypeName());
                    break;
                }
            }
        }
        return out;
    }

    private void addDex(ApkModule m, byte[] bytes, String what) {
        int n = 1;
        while (m.getZipEntryMap().contains(n == 1 ? "classes.dex" : "classes" + n + ".dex")) n++;
        String name = "classes" + n + ".dex";
        m.getZipEntryMap().add(new ByteInputSource(bytes, name));
        log.line(what + " -> " + name + " (" + bytes.length / 1024 + " KB)");
    }

    // ------------------------------------------------------------------ manifest

    private static ResXmlAttribute attr(ResXmlElement e, int id) {
        return e.searchAttributeByResourceId(id);
    }

    private static String str(ResXmlElement e, int id) {
        ResXmlAttribute a = attr(e, id);
        return a == null ? null : a.getValueAsString();
    }

    private static void setStr(ResXmlElement e, String name, int id, String v) {
        e.getOrCreateAndroidAttribute(name, id).setValueAsString(v);
    }

    private static void setBool(ResXmlElement e, String name, int id, boolean v) {
        e.getOrCreateAndroidAttribute(name, id).setValueAsBoolean(v);
    }

    private static void setRef(ResXmlElement e, String name, int id, int ref) {
        ResXmlAttribute a = e.getOrCreateAndroidAttribute(name, id);
        a.setValueType(ValueType.REFERENCE);
        a.setData(ref);
    }

    @SuppressWarnings("unchecked")
    private static List<ResXmlElement> children(ResXmlElement e) {
        List<ResXmlElement> out = new ArrayList<>();
        Iterator<ResXmlElement> it = e.getElements();
        while (it.hasNext()) out.add(it.next());
        return out;
    }

    private static List<ResXmlElement> all(ResXmlElement e) {
        List<ResXmlElement> out = new ArrayList<>();
        all(e, out);
        return out;
    }

    private static void all(ResXmlElement e, List<ResXmlElement> out) {
        out.add(e);
        for (ResXmlElement c : children(e)) all(c, out);
    }

    /**
     * The keyboard app's launcher icon becomes LiquidGboard's: three new nodpi drawables (adaptive
     * background / foreground / monochrome) and Gboard's adaptive icon XMLs (app icon + round icon)
     * pointed at them. Adaptive layers let every launcher shape it (no square tile) and restyle it
     * (themed icons, Honor's glass home screen).
     */
    private void icon(ApkModule m, AndroidManifestBlock mf) {
        if (iconBg == null || iconFg == null) return;
        try {
            com.reandroid.arsc.chunk.PackageBlock pkg = m.getTableBlock().pickOne();
            int bg = drawable(m, pkg, "lgb_icon_bg", iconBg);
            int fg = drawable(m, pkg, "lgb_icon_fg", iconFg);
            int mono = iconMono != null ? drawable(m, pkg, "lgb_icon_mono", iconMono) : 0;
            ResXmlElement app = mf.getApplicationElement();
            int n = 0;
            java.util.Set<String> done = new java.util.HashSet<>();
            for (int attr : new int[]{A_ICON, 0x0101052c /* roundIcon */}) {
                ResXmlAttribute a = app.searchAttributeByResourceId(attr);
                if (a == null) continue;
                for (java.util.Iterator<com.reandroid.arsc.value.Entry> it = m.getTableBlock().resolveReference(a.getData()).iterator(); it.hasNext();) {
                    com.reandroid.arsc.value.Entry e = it.next();
                    if (e.getResValue() == null) continue;
                    String path = e.getResValue().getValueAsString();
                    if (path == null || !path.endsWith(".xml") || !done.add(path)) continue;
                    com.reandroid.archive.InputSource src = m.getZipEntryMap().getInputSource(path);
                    if (src == null) continue;
                    com.reandroid.arsc.chunk.xml.ResXmlDocument d = new com.reandroid.arsc.chunk.xml.ResXmlDocument();
                    try (java.io.InputStream in = src.openStream()) { d.readBytes(in); }
                    if (!"adaptive-icon".equals(d.getDocumentElement().getName())) continue;
                    for (ResXmlElement c : children(d.getDocumentElement())) {
                        int id = "background".equals(c.getName()) ? bg : "foreground".equals(c.getName()) ? fg
                                : "monochrome".equals(c.getName()) ? mono : 0;
                        ResXmlAttribute dr = c.searchAttributeByResourceId(0x01010199 /* drawable */);
                        if (id != 0 && dr != null) dr.setData(id);
                    }
                    if (mono == 0) d.getDocumentElement().removeElementsIf(x -> "monochrome".equals(((ResXmlElement) x).getName()));
                    d.refresh();
                    m.getZipEntryMap().add(new ByteInputSource(d.getBytes(), path));
                    n++;
                }
            }
            // no roundIcon: MagicOS's launcher showed a declared round icon as-is (a big unmasked
            // square, no glass tile); with only the adaptive icon every launcher shapes it itself
            for (ResXmlElement el : all(app)) {
                ResXmlAttribute r = el.searchAttributeByResourceId(0x0101052c);
                if (r != null) el.removeAttribute(r);
            }
            log.line("  LiquidGboard app icon (" + n + " adaptive icon" + (n == 1 ? "" : "s") + ", round icon dropped)");
        } catch (Throwable t) {
            log.line("  (app icon kept: " + t + ")");     // cosmetic: never fail the patch over it
        }
    }

    /**
     * The resource table's package name follows the app's. Left as Gboard's, two things broke:
     * MagicOS's theme engine keys launcher icons as "iconId#" + the table's package and never found
     * ours (the icon came out as a raw, unmasked square), and Gboard's own
     * getIdentifier(..., getPackageName()) lookups found nothing. No Gboard code names the old
     * package in a resource lookup (checked: 18.6.3, 19 call sites).
     */
    private void resPackage(ApkModule m, String old) {
        int n = 0;
        for (java.util.Iterator<com.reandroid.arsc.chunk.PackageBlock> it = m.getTableBlock().getPackages(); it.hasNext();) {
            com.reandroid.arsc.chunk.PackageBlock p = it.next();
            if (old.equals(p.getName())) { p.setName(newPkg); n++; }
        }
        log.line("  resource package renamed (" + n + ")");
    }

    private static int drawable(ApkModule m, com.reandroid.arsc.chunk.PackageBlock pkg, String name, byte[] png) {
        String path = "res/" + name + ".png";
        com.reandroid.arsc.value.Entry e = pkg.getOrCreate("-nodpi", "drawable", name);
        e.setValueAsString(path);
        m.getZipEntryMap().add(new ByteInputSource(png, path));
        return e.getResourceId();
    }

    private void manifest(AndroidManifestBlock mf, String old) {
        log.line("[9] package " + newPkg + ", settings screen, privacy");
        mf.setPackageName(newPkg);
        List<ResXmlElement> els = new ArrayList<>();
        all(mf.getDocumentElement(), els);
        for (ResXmlElement e : els) {
            String auth = str(e, A_AUTHORITIES);
            if (auth != null && auth.contains(old)) setStr(e, "authorities", A_AUTHORITIES, auth.replace(old, newPkg));
            String tag = e.getName();
            if ("permission".equals(tag) || "uses-permission".equals(tag)) {
                String nm = str(e, A_NAME);
                if (nm != null && nm.startsWith(old + ".")) setStr(e, "name", A_NAME, newPkg + nm.substring(old.length()));
            }
        }
        ResXmlElement app = mf.getApplicationElement();
        ResXmlElement act = app.newElement("activity");
        setStr(act, "name", A_NAME, "com.liquidglass.kb.SettingsActivity");
        setBool(act, "exported", A_EXPORTED, true);
        setStr(act, "label", A_LABEL, "LiquidGboard");
        setRef(act, "theme", A_THEME, THEME_DAYNIGHT);
        setStr(act, "taskAffinity", A_TASK_AFFINITY, "");
        setBool(app, "allowBackup", A_ALLOW_BACKUP, false);
        setStr(app, "label", A_LABEL, "LiquidGboard");

        int off = 0;
        for (ResXmlElement c : children(app)) {
            String nm = str(c, A_NAME);
            if (nm == null) continue;
            for (String o : OFF) {
                if (nm.endsWith("." + o)) { setBool(c, "enabled", A_ENABLED, false); off++; }
            }
        }
        ResXmlElement root = mf.getDocumentElement();
        root.removeElementsIf(x -> {
            ResXmlElement el = (ResXmlElement) x;
            if (!"uses-permission".equals(el.getName())) return false;
            String nm = str(el, A_NAME);
            return nm != null && (nm.equals("android.permission.INJECT_KEY_EVENTS") || nm.equals("android.permission.GET_PACKAGE_SIZE")
                    || nm.contains("READ_DEVICE_ORIGIN_FIRST_PARTY"));
        });
        boolean hasQueryAll = false;
        for (ResXmlElement c : children(root)) {
            if ("uses-permission".equals(c.getName()) && "android.permission.QUERY_ALL_PACKAGES".equals(str(c, A_NAME))) {
                hasQueryAll = true;
                break;
            }
        }
        if (!hasQueryAll) {
            ResXmlElement perm = root.newElement("uses-permission");
            setStr(perm, "name", A_NAME, "android.permission.QUERY_ALL_PACKAGES");
        }
        // a fresh versionCode so Gboard rebuilds its cached keyboard layouts (minutes since 1970)
        mf.setVersionCode((int) (176027078L + System.currentTimeMillis() / 60000L));
        log.line("  " + off + " telemetry / debug components off");
    }

    // ------------------------------------------------------------------ settings screens

    private ResFile xml(ApkModule m, String name) {
        for (ResFile f : m.listResFiles()) {
            Entry e = f.pickOne();
            if (e != null && "xml".equals(e.getTypeName()) && name.equals(e.getName())) return f;
        }
        return null;
    }

    private void settings(ApkModule m, String old) throws Exception {
        log.line("[10] LiquidGboard entry in Gboard's settings, Theme entry removed");
        boolean main = true;
        for (String name : new String[]{"settings", "settings_legacy"}) {
            ResFile f = xml(m, name);
            if (f == null) { if (main) die("settings screen"); continue; }
            ResXmlDocument doc = f.readAsXmlDocument();
            ResXmlElement root = doc.getDocumentElement();
            List<ResXmlElement> els = new ArrayList<>();
            all(root, els);
            ResXmlAttribute themeIcon = null;
            ResXmlElement theme = null;
            for (ResXmlElement e : els) {
                String tp = str(e, A_TARGET_PACKAGE);
                if (old.equals(tp)) setStr(e, "targetPackage", A_TARGET_PACKAGE, newPkg);
                String frag = str(e, A_FRAGMENT);
                if (frag != null && frag.endsWith("ThemeListingFragment")) { theme = e; themeIcon = attr(e, A_ICON); }
            }
            boolean present = false, headerType = false;
            for (ResXmlElement e : els) {
                if ("liquid_glass_entry".equals(str(e, A_KEY))) present = true;
                if (T_HEADER_PREF.equals(e.getName())) headerType = true;
            }
            // only reuse Gboard's own preference type if this screen still uses it (else settings would crash)
            if (!present && !headerType) log.line("  (" + name + ": Gboard's header preference changed, entry skipped; open LiquidGboard settings from its icon)");
            if (!present && headerType) {
                ResXmlElement cat = root.newElementAt(0, "androidx.preference.PreferenceCategory");
                header(cat, themeIcon, "LiquidGboard", "Liquid glass, haptics and smart features", "liquid_glass_entry", null);
                header(cat, themeIcon, "Rambler & AI", "Next-gen voice typing and AI Writing Tools", "liquid_ai_entry", "ai");
            }
            if (theme != null) theme.removeSelf();
            doc.refreshFull();
            m.getZipEntryMap().add(new ByteInputSource(doc.getBytes(), f.getFilePath()));
            main = false;
        }
    }

    private void header(ResXmlElement parent, ResXmlAttribute icon, String title, String summary, String key, String section) {
        ResXmlElement h = parent.newElement(T_HEADER_PREF);
        if (icon != null) {
            ResXmlAttribute a = h.getOrCreateAndroidAttribute("icon", A_ICON);
            a.setValueType(icon.getValueType());
            a.setData(icon.getData());
        } else {
            setRef(h, "icon", A_ICON, 0x01080049); // @android:drawable/ic_menu_preferences
        }
        setBool(h, "persistent", A_PERSISTENT, false);
        setStr(h, "title", A_TITLE, title);
        setStr(h, "summary", A_SUMMARY, summary);
        setBool(h, "selectable", A_SELECTABLE, true);
        setStr(h, "key", A_KEY, key);
        ResXmlElement in = h.newElement("intent");
        setStr(in, "targetPackage", A_TARGET_PACKAGE, newPkg);
        setStr(in, "action", A_ACTION, "android.intent.action.MAIN");
        setStr(in, "targetClass", A_TARGET_CLASS, "com.liquidglass.kb.SettingsActivity");
        if (section != null) {
            ResXmlElement ex = in.newElement("extra");
            setStr(ex, "name", A_NAME, "section");
            setStr(ex, "value", A_VALUE, section);
        }
    }
}
