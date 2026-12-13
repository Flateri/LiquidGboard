package com.liquidglass.kb;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/** LiquidGboard settings: glass material and Honor haptics. Changes apply to the keyboard live. */
public class SettingsActivity extends Activity {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int FRAME_MS = 33;   // background animation capped at ~30fps

    private SharedPreferences sp;
    private boolean dark;
    private float dp;
    private int fg, sub, cardFill, fill, accent, bg;
    private LinearLayout list;
    private BlobView blobs;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        L.init(this);
        sp = Prefs.get(this);
        dark = Glass.dark(this);
        dp = getResources().getDisplayMetrics().density;
        fg = dark ? 0xfff2f3f7 : 0xff15171c;
        sub = dark ? 0xb3f2f3f7 : 0xb315171c;
        cardFill = dark ? 0x551d2027 : 0x80ffffff;   // translucent; used only when Honor glass is missing
        fill = dark ? 0x33ffffff : 0x14000000;       // unselected pill buttons
        accent = 0xff3f7cff;
        bg = dark ? 0xff0b0d12 : 0xfff1f3f7;

        // Root: animated colour blobs underneath, scrolling settings list on top
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(bg);
        blobs = new BlobView(this, dark, bg);
        root.addView(blobs, new FrameLayout.LayoutParams(MATCH, MATCH));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new ScrollView.LayoutParams(MATCH, WRAP));
        root.addView(scroll, new FrameLayout.LayoutParams(MATCH, MATCH));

        // Edge-to-edge: pad the list so content starts below the status bar and ends above the nav bar
        final int pad = (int) (16 * dp);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            list.setPadding(pad + in.getSystemWindowInsetLeft(), pad + in.getSystemWindowInsetTop(),
                    pad + in.getSystemWindowInsetRight(), (int) (40 * dp) + in.getSystemWindowInsetBottom());
            return in;
        });
        setContentView(root);

        Window w = getWindow();
        w.setStatusBarColor(0x00000000);
        w.setNavigationBarColor(0x00000000);
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
            int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            // dark text icons on light backgrounds, light icons on dark
            w.getInsetsController().setSystemBarsAppearance(dark ? 0 : light, light);
        } else {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }

        // dedicated "Rambler & AI" / "Support" pages when opened from their rows
        String page = getIntent() != null ? getIntent().getStringExtra("section") : null;
        boolean aiPage = "ai".equals(page), supportPage = "support".equals(page), editPage = "longedit".equals(page);
        if (editPage) {
            backLink();
            TextView title = label("Long-press editing", 32, fg, true);
            title.setPadding((int) (4 * dp), (int) (8 * dp), 0, 0);
            list.addView(title);
            TextView subtitle = label("Hold a letter: a glass shortcut appears next to its accents. Slide onto it and let go.", 15, sub, false);
            subtitle.setPadding((int) (4 * dp), (int) (6 * dp), 0, (int) (4 * dp));
            list.addView(subtitle);
            buildLongEdit();
            credits();
            return;
        }
        if (aiPage || supportPage) {
            backLink();
            TextView title = label(aiPage ? "Rambler & AI" : "Support & about", 32, fg, true);
            title.setPadding((int) (4 * dp), (int) (8 * dp), 0, 0);
            if (aiPage) rainbow(title);
            list.addView(title);
            TextView subtitle = label(aiPage ? "Gboard's next-gen voice typing and Google AI Writing Tools."
                    : "Found a bug or have an idea? We read everything.", 15, sub, false);
            subtitle.setPadding((int) (4 * dp), (int) (6 * dp), 0, (int) (4 * dp));
            list.addView(subtitle);
            if (aiPage) buildAi(); else buildSupport();
            credits();
            return;
        }

        hero();

        section("Try it");
        LinearLayout t = glassCard();
        EditText e = new EditText(this);
        e.setHint("Type here to feel the glass");
        e.setTextColor(fg);
        e.setHintTextColor(sub);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.setGravity(Gravity.TOP | Gravity.START);
        e.setMinLines(2);
        GradientDrawable field = new GradientDrawable();
        field.setCornerRadius(18 * dp);
        field.setColor(fill);
        e.setBackground(field);
        int ip = (int) (14 * dp);
        e.setPadding(ip, ip, ip, ip);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(MATCH, WRAP);
        elp.setMargins(0, (int) (10 * dp), 0, (int) (10 * dp));
        t.addView(e, elp);
        addCard(t);

        section("Look");
        LinearLayout g = glassCard();
        toggle(g, Prefs.GLASS_ON, "Liquid glass keyboard", "The keyboard, keys and popups become glass");
        if (HonorGlass.available()) toggle(g, Prefs.FOLLOW_SYSTEM, "Follow system transparency",
                "Same slider and liquid / frosted choice as Settings › Display › Transparency. Now: " + SystemGlass.describe(this));
        if (HonorGlass.available()) toggle(g, Prefs.ADAPT_COLOR, "Adaptive key labels", "Black letters over bright apps, white over dark ones");
        toggle(g, Prefs.WINDOW_BLUR, "Window blur", "A real blur behind the whole keyboard, shaped to the glass");
        toggle(g, Prefs.KEY_GLASS, "Glass keys", "Every key is its own lens");
        toggle(g, Prefs.POPUP_GLASS, "Glass popups", "Key previews and accent pickers");
        if (HonorGlass.available() || Prefs.b(this, Prefs.UNIVERSAL)) {
            toggle(g, Prefs.UNIVERSAL, "Preview universal glass", "How LiquidGboard looks on phones without MagicOS 11. Restarts the keyboard");
        }
        if (!HonorGlass.available()) {
            toggle(g, Prefs.LIGHT_CONTRAST, "Contrast boost for light apps",
                    "Apply a smoky contrast tint while typing in white-background apps");
            toggle(g, Prefs.LIGHT_AUTO, "Auto-detect light apps",
                    "Detect forced-light app themes automatically (off = selected apps only)");
            lightAppsRow(g);
        }
        fineTune(g);
        addCard(g);

        section("Typing");
        LinearLayout ty = glassCard();
        toggle(ty, Prefs.SWIPE_DISMISS, "Swipe down to hide", "Swipe down on the suggestion bar to put the keyboard away");
        action(ty, "Long-press editing", "Hold A, C, X, V, Z or Y for select all, copy, cut, paste, undo, redo. Remap the letters", v ->
                startActivity(new android.content.Intent(this, SettingsActivity.class).putExtra("section", "longedit")));
        toggle(ty, Prefs.HIDE_SPACE_LABEL, "Clean space bar", "Hide the language name on the space bar");
        toggle(ty, Prefs.SMART_CLIP, "Smart clipboard chips", "Copied codes, numbers and links float up as a glass chip to paste");
        addCard(ty);

        section("Gboard features");
        LinearLayout hf = glassCard();
        toggle(hf, Prefs.GRAMMAR, "Grammar check", "Underlines grammar mistakes as you type, with suggestions");
        toggle(hf, Prefs.SMART_COMPOSE, "Smart Compose", "Inline word and phrase predictions; swipe or tap space to accept");
        toggle(hf, Prefs.AUTOFILL, "Inline autofill", "Passwords, addresses and cards as suggestion chips");
        toggle(hf, Prefs.BT_MIC, "Bluetooth microphone", "Adds Voice typing › Use Bluetooth microphone");
        toggle(hf, Prefs.CLOSE_PROACTIVE, "Close proactive suggestions", "A close button on the proactive suggestions bar");
        toggle(hf, Prefs.SPLIT, "Split keyboard", "Gboard's split layout (large screens / landscape)");
        toggle(hf, Prefs.CLIP_HISTORY, "Longer clipboard history", "Unlocks Gboard's \"Keep clipboard history for\" setting");
        restartRow(hf, "These apply after the keyboard restarts");
        addCard(hf);

        section("More");
        LinearLayout more = glassCard();
        action(more, "Rambler & AI", "Voice typing, AI Writing Tools, engine and languages", v ->
                startActivity(new android.content.Intent(this, SettingsActivity.class).putExtra("section", "ai")));
        action(more, "Support & about", "Report a bug, share a log, version and credits", v ->
                startActivity(new android.content.Intent(this, SettingsActivity.class).putExtra("section", "support")));
        action(more, "Buy me a coffee", "Free and open source. Support it on Ko-fi", v -> open(KOFI));
        addCard(more);
        credits();
    }

    // ------------------------------------------------------------------ header

    private TextView statusText;
    private Button statusButton;

    /** App icon, name, version and whether LiquidGboard is the keyboard in use (with a fix-it button). */
    private void hero() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding((int) (4 * dp), (int) (24 * dp), 0, (int) (6 * dp));
        android.widget.ImageView icon = new android.widget.ImageView(this);
        try { icon.setImageDrawable(getPackageManager().getApplicationIcon(getPackageName())); } catch (Throwable ignored) {}
        row.addView(icon, new LinearLayout.LayoutParams((int) (64 * dp), (int) (64 * dp)));
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        names.setPadding((int) (14 * dp), 0, 0, 0);
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(label("LiquidGboard", 28, fg, true));
        TextView ver = label("v" + VERSION, 12, accent, true);
        GradientDrawable vb = new GradientDrawable();
        vb.setCornerRadius(10 * dp);
        vb.setColor((0x26 << 24) | (accent & 0xffffff));
        ver.setBackground(vb);
        ver.setPadding((int) (8 * dp), (int) (2 * dp), (int) (8 * dp), (int) (2 * dp));
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(WRAP, WRAP);
        vlp.leftMargin = (int) (8 * dp);
        titleRow.addView(ver, vlp);
        names.addView(titleRow);
        names.addView(label("Liquid glass for Gboard", 14, sub, false));
        row.addView(names, new LinearLayout.LayoutParams(0, WRAP, 1f));
        list.addView(row);

        LinearLayout st = glassCard();
        LinearLayout sr = new LinearLayout(this);
        sr.setGravity(Gravity.CENTER_VERTICAL);
        sr.setPadding(0, (int) (10 * dp), 0, (int) (10 * dp));
        statusText = label("", 15, fg, false);
        sr.addView(statusText, new LinearLayout.LayoutParams(0, WRAP, 1f));
        statusButton = pillButton("Switch");
        statusButton.setBackground(pill(accent));
        statusButton.setTextColor(Color.WHITE);
        statusButton.setPadding((int) (16 * dp), 0, (int) (16 * dp), 0);
        statusButton.setOnClickListener(v -> fixKeyboard());
        sr.addView(statusButton, new LinearLayout.LayoutParams(WRAP, (int) (38 * dp)));
        st.addView(sr);
        addCard(st);
        refreshStatus();
    }

    private boolean imeEnabled() {
        try {
            android.view.inputmethod.InputMethodManager imm = getSystemService(android.view.inputmethod.InputMethodManager.class);
            for (android.view.inputmethod.InputMethodInfo i : imm.getEnabledInputMethodList())
                if (getPackageName().equals(i.getPackageName())) return true;
        } catch (Throwable ignored) {}
        return false;
    }

    private boolean imeActive() {
        try {
            String cur = android.provider.Settings.Secure.getString(getContentResolver(), android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
            return cur != null && cur.startsWith(getPackageName() + "/");
        } catch (Throwable t) {
            return false;
        }
    }

    private void refreshStatus() {
        if (statusText == null) return;
        boolean active = imeActive(), enabled = active || imeEnabled();
        statusText.setText(active ? "✓  LiquidGboard is your keyboard"
                : enabled ? "Another keyboard is in use" : "LiquidGboard isn't turned on yet");
        statusText.setTextColor(active ? fg : sub);
        statusButton.setVisibility(active ? View.GONE : View.VISIBLE);
        statusButton.setText(enabled ? "Switch" : "Turn on");
    }

    private void fixKeyboard() {
        try {
            if (imeEnabled()) {
                getSystemService(android.view.inputmethod.InputMethodManager.class).showInputMethodPicker();
            } else {
                startActivity(new android.content.Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS));
            }
        } catch (Throwable ignored) {}
    }

    /** Title text in the AI glow's colours (the same rainbow the keyboard wears while AI is on). */
    private void rainbow(final TextView t) {
        t.addOnLayoutChangeListener((v, l, tp, r, b, ol, ot, or, ob) -> {
            float w = t.getPaint().measureText(t.getText().toString());
            if (w <= 0) return;
            t.getPaint().setShader(new android.graphics.LinearGradient(t.getPaddingLeft(), 0, t.getPaddingLeft() + w, 0,
                    new int[]{0xff4f8bff, 0xffa66bff, 0xffff6fae, 0xffffa64d}, null, Shader.TileMode.CLAMP));
            t.invalidate();
        });
    }

    /** Sub-pages: a quiet "‹ LiquidGboard" link back to the main page. */
    private void backLink() {
        TextView b = label("‹  LiquidGboard", 16, accent, false);
        b.setPadding((int) (4 * dp), (int) (20 * dp), (int) (12 * dp), (int) (6 * dp));
        b.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        list.addView(b, lp);
    }

    // ------------------------------------------------------------------ fine tuning

    private TextView lightAppsSummary;

    private String lightAppsSummaryText() {
        int n = LightApps.listedCount(this);
        return n > 0
                ? n + " app" + (n == 1 ? "" : "s") + " selected"
                : "Choose apps that use a smoky contrast tint";
    }

    private void lightAppsRow(LinearLayout card) {
        LinearLayout row = actionRow(card, "Light-background apps", lightAppsSummaryText(), "›");
        LinearLayout labels = (LinearLayout) row.getChildAt(0);
        if (labels.getChildCount() > 1 && labels.getChildAt(1) instanceof TextView) {
            lightAppsSummary = (TextView) labels.getChildAt(1);
        }
        row.setOnClickListener(v -> openLightAppPicker());
    }

    private void openLightAppPicker() {
        final java.util.HashSet<String> selected = LightApps.selectedPackages(this);
        final java.util.ArrayList<LightApps.AppEntry> all = new java.util.ArrayList<>();
        final java.util.ArrayList<LightApps.AppEntry> shown = new java.util.ArrayList<>();

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int padH = (int) (18 * dp);
        wrap.setPadding(padH, (int) (10 * dp), padH, 0);

        final EditText search = new EditText(this);
        search.setHint("Search apps…");
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        wrap.addView(search, new LinearLayout.LayoutParams(MATCH, WRAP));

        final TextView empty = new TextView(this);
        empty.setText("Loading installed apps…");
        empty.setTextSize(14);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(0, (int) (28 * dp), 0, (int) (28 * dp));
        wrap.addView(empty, new LinearLayout.LayoutParams(MATCH, WRAP));

        final ListView lv = new ListView(this);
        lv.setVisibility(View.GONE);
        lv.setDividerHeight(Math.max(1, (int) (0.5f * dp)));
        int listH = Math.min((int) (420 * dp), (int) (getResources().getDisplayMetrics().heightPixels * 0.55f));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(MATCH, listH);
        llp.topMargin = (int) (8 * dp);
        wrap.addView(lv, llp);

        final BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public LightApps.AppEntry getItem(int pos) { return shown.get(pos); }
            @Override public long getItemId(int pos) { return pos; }

            @Override public View getView(int pos, View convertView, ViewGroup parent) {
                LinearLayout row;
                ImageView icon;
                TextView name;
                CheckBox cb;
                if (convertView instanceof LinearLayout && convertView.getTag() instanceof View[]) {
                    row = (LinearLayout) convertView;
                    View[] h = (View[]) row.getTag();
                    icon = (ImageView) h[0];
                    name = (TextView) h[1];
                    cb = (CheckBox) h[2];
                } else {
                    Context dCtx = parent.getContext();
                    row = new LinearLayout(dCtx);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding((int) (4 * dp), (int) (10 * dp), (int) (4 * dp), (int) (10 * dp));
                    icon = new ImageView(dCtx);
                    int iconSize = (int) (36 * dp);
                    LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(iconSize, iconSize);
                    icLp.rightMargin = (int) (12 * dp);
                    row.addView(icon, icLp);
                    name = new TextView(dCtx);
                    name.setTextSize(15);
                    name.setSingleLine(true);
                    name.setEllipsize(TextUtils.TruncateAt.END);
                    LinearLayout.LayoutParams nmLp = new LinearLayout.LayoutParams(0, WRAP, 1f);
                    nmLp.rightMargin = (int) (8 * dp);
                    row.addView(name, nmLp);
                    cb = new CheckBox(dCtx);
                    cb.setClickable(false);
                    cb.setFocusable(false);
                    row.addView(cb, new LinearLayout.LayoutParams(WRAP, WRAP));
                    row.setTag(new View[]{icon, name, cb});
                }
                LightApps.AppEntry entry = shown.get(pos);
                icon.setImageDrawable(entry.icon);
                name.setText(entry.label);
                cb.setChecked(entry.checked);
                return row;
            }
        };
        lv.setAdapter(adapter);

        final Runnable applyFilter = () -> {
            String q = search.getText() != null ? search.getText().toString().trim().toLowerCase(java.util.Locale.ROOT) : "";
            shown.clear();
            for (LightApps.AppEntry e : all) {
                if (q.isEmpty() || e.label.toLowerCase(java.util.Locale.ROOT).contains(q)
                        || e.pkg.toLowerCase(java.util.Locale.ROOT).contains(q)) {
                    shown.add(e);
                }
            }
            adapter.notifyDataSetChanged();
            if (!all.isEmpty()) {
                empty.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
                empty.setText("No matching apps");
                lv.setVisibility(shown.isEmpty() ? View.GONE : View.VISIBLE);
            }
        };

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { applyFilter.run(); }
            @Override public void afterTextChanged(Editable s) {}
        });

        lv.setOnItemClickListener((parent, view, pos, id) -> {
            if (pos < 0 || pos >= shown.size()) return;
            LightApps.AppEntry entry = shown.get(pos);
            entry.checked = !entry.checked;
            String key = entry.pkg.toLowerCase(java.util.Locale.ROOT);
            if (entry.checked) selected.add(key); else selected.remove(key);
            sp.edit().putString(Prefs.LIGHT_APPS, LightApps.encode(selected)).apply();
            LightApps.clearCache();
            if (lightAppsSummary != null) lightAppsSummary.setText(lightAppsSummaryText());
            adapter.notifyDataSetChanged();
        });

        final android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
                .setTitle("Light-background apps")
                .setView(wrap)
                .setPositiveButton("Done", null)
                .show();

        final Context appCtx = getApplicationContext();
        final java.util.HashSet<String> initialSelected = new java.util.HashSet<>(selected);
        new Thread(() -> {
            final java.util.ArrayList<LightApps.AppEntry> loaded = LightApps.loadLaunchableApps(appCtx, initialSelected);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || !dialog.isShowing()) return;
                all.clear();
                all.addAll(loaded);
                if (all.isEmpty()) {
                    empty.setText("No installed apps found");
                    empty.setVisibility(View.VISIBLE);
                    lv.setVisibility(View.GONE);
                } else {
                    applyFilter.run();
                }
            });
        }, "lgb-app-picker").start();
    }

    private static final String[] GLASS_SLIDERS = {Prefs.REFRACTION, Prefs.THICKNESS, Prefs.DEPTH, Prefs.DISPERSION,
            Prefs.FROST, Prefs.TINT, Prefs.EDGE, Prefs.JELLY};

    /** The material sliders, folded away until asked for, with a reset. */
    private void fineTune(final LinearLayout card) {
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setVisibility(View.GONE);
        final TextView[] chev = new TextView[1];
        LinearLayout row = actionRow(card, "Fine-tune glass", "Refraction, thickness, frost, tint and more", "⌄");
        chev[0] = (TextView) row.getTag();
        row.setOnClickListener(v -> {
            boolean open = box.getVisibility() != View.VISIBLE;
            box.setVisibility(open ? View.VISIBLE : View.GONE);
            chev[0].animate().rotation(open ? 180f : 0f).setDuration(200).start();
        });
        boolean nativeGlass = HonorGlass.available();
        if (nativeGlass || Universal.shaders()) {
            slider(box, Prefs.REFRACTION, "Refraction", nativeGlass ? "How strongly the keys bend what's behind them"
                    : "How strongly a pressed key magnifies its letter");
        }
        slider(box, Prefs.THICKNESS, "Thickness", null);
        slider(box, Prefs.DEPTH, "Depth", null);
        slider(box, Prefs.DISPERSION, "Dispersion", "Rainbow fringe at the edges");
        slider(box, Prefs.FROST, "Frost", "Blur of the app behind");
        slider(box, Prefs.TINT, "Tint", "Darkens or whitens the glass so letters stay readable");
        slider(box, Prefs.EDGE, "Edge light", null);
        slider(box, Prefs.JELLY, "Press squish", "How much a key gives when you press it");
        action(box, "Reset glass to defaults", null, v -> {
            SharedPreferences.Editor ed = sp.edit();
            for (String k : GLASS_SLIDERS) ed.remove(k);
            ed.apply();
            for (int i = 0; i < box.getChildCount(); i++) {
                Object k = box.getChildAt(i).getTag();
                if (k instanceof SeekBar) {
                    SeekBar sb = (SeekBar) k;
                    sb.setProgress(Prefs.defInt((String) sb.getTag()));
                }
            }
            android.widget.Toast.makeText(this, "Glass reset", android.widget.Toast.LENGTH_SHORT).show();
        });
        card.addView(box);
        card.setLayoutTransition(new android.animation.LayoutTransition());
    }

    /** "Restart keyboard" row: applies Gboard-side changes now (the keyboard comes back by itself). */
    private void restartRow(LinearLayout parent, String summary) {
        action(parent, "Restart keyboard", summary, v -> {
            android.widget.Toast.makeText(this, "Restarting keyboard…", android.widget.Toast.LENGTH_SHORT).show();
            v.postDelayed(() -> android.os.Process.killProcess(android.os.Process.myPid()), 400);
        });
    }

    static final String VERSION = "1.03";
    private static final String REPO = "https://github.com/SenthilOMG1/LiquidGboard";
    private static final String KOFI = "https://ko-fi.com/senthil27";
    private static final String TIKTOK = "https://www.tiktok.com/@sen_t_hil";

    /** Footer on every page. */
    private void credits() {
        TextView c = label("LiquidGboard " + VERSION + "\nMade with 💜 by Senthil & Miya", 13, sub, false);
        c.setGravity(android.view.Gravity.CENTER);
        c.setPadding(0, (int) (28 * dp), 0, (int) (36 * dp));
        list.addView(c);
    }

    private void buildSupport() {
        section("Get help");
        LinearLayout h = glassCard();
        action(h, "Report a bug", "Opens GitHub issues. Add the device info below and a screenshot.", v -> open(REPO + "/issues/new"));
        action(h, "Copy device info", "Version, phone model and Android build. Nothing personal.", v -> {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("LiquidGboard device info", deviceInfo()));
            android.widget.Toast.makeText(this, "Device info copied", android.widget.Toast.LENGTH_SHORT).show();
        });
        action(h, "Share glass log", "The keyboard's glass/haptics log (never contains what you type). You pick where it goes.", v -> shareLog());
        action(h, "Project page", "Source, releases and how to patch your own Gboard", v -> open(REPO));
        action(h, "Follow on TikTok", "@sen_t_hil: new features first. Made a video of your keyboard? Tag me", v -> open(TIKTOK));
        action(h, "Buy me a coffee", "LiquidGboard is free. If it made your phone feel nicer, support it on Ko-fi", v -> open(KOFI));
        addCard(h);

        section("About");
        LinearLayout a = glassCard();
        a.addView(padded(label("LiquidGboard " + VERSION, 16, fg, true)));
        a.addView(note(label("Honor MagicOS liquid glass, Honor haptics, Rambler and AI Writing Tools for Gboard.\n\n"
                + "Unofficial project. Not affiliated with Google or Honor. Gboard is a trademark of Google LLC; "
                + "MagicOS and Liquid Glass are Honor's.\n\n"
                + "Made by Senthil & Miya.", 13, sub, false)));
        addCard(a);
    }

    private void open(String url) {
        try {
            startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable ignored) {}
    }

    private String deviceInfo() {
        String gboard = "?";
        try { gboard = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Throwable ignored) {}
        return "LiquidGboard " + VERSION + "\n"
                + "Built from Gboard " + gboard + "\n"
                + "Device " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + "\n"
                + "Android " + android.os.Build.VERSION.RELEASE + " (SDK " + android.os.Build.VERSION.SDK_INT + ")\n"
                + "Build " + android.os.Build.DISPLAY + "\n"
                + "Honor glass " + HonorGlass.available();
    }

    /**
     * The log goes out as a FILE: it is saved to Download/LiquidGboard (MediaStore, no permission
     * needed) and shared as an attachment. Sending up to 200 KB as message text failed silently
     * (the share sheet re-parcels the intent past Binder's limit) or flooded chat apps.
     */
    private void shareLog() {
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            String info = deviceInfo();
            byte[] body;
            try {
                java.io.File f = new java.io.File(app.getExternalFilesDir(null), "lkb.log");
                if (f.exists()) {
                    long len = f.length(), skip = Math.max(0, len - 512 * 1024);
                    try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "r")) {
                        r.seek(skip);
                        body = new byte[(int) (len - skip)];
                        r.readFully(body);
                    }
                } else {
                    body = "(no log yet: use the keyboard first)".getBytes(java.nio.charset.StandardCharsets.UTF_8);
                }
            } catch (Throwable t) {
                body = ("(log unreadable: " + t.getClass().getSimpleName() + ")").getBytes(java.nio.charset.StandardCharsets.UTF_8);
            }
            android.net.Uri uri = null;
            try {
                String name = "LiquidGboard-log-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(new java.util.Date()) + ".txt";
                android.content.ContentValues cv = new android.content.ContentValues();
                cv.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name);
                cv.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "text/plain");
                cv.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/LiquidGboard");
                uri = app.getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri != null) try (java.io.OutputStream o = app.getContentResolver().openOutputStream(uri)) {
                    o.write((info + "\n\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    o.write(body);
                }
            } catch (Throwable t) {
                L.e("log export", t);
                uri = null;
            }
            final android.net.Uri u = uri;
            final String tail = new String(body, Math.max(0, body.length - 48 * 1024), Math.min(body.length, 48 * 1024), java.nio.charset.StandardCharsets.UTF_8);
            runOnUiThread(() -> {
                try {
                    android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(android.content.Intent.EXTRA_SUBJECT, "LiquidGboard log");
                    if (u != null) {
                        i.putExtra(android.content.Intent.EXTRA_STREAM, u)
                                .putExtra(android.content.Intent.EXTRA_TEXT, info)
                                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        i.setClipData(android.content.ClipData.newRawUri("LiquidGboard log", u));   // grant survives the chooser
                        android.widget.Toast.makeText(this, "Log saved to Download/LiquidGboard", android.widget.Toast.LENGTH_SHORT).show();
                    } else {
                        i.putExtra(android.content.Intent.EXTRA_TEXT, info + "\n\n" + tail);   // no file: a small text tail
                    }
                    startActivity(android.content.Intent.createChooser(i, "Share LiquidGboard log"));
                } catch (Throwable t) {
                    L.e("log share", t);
                    android.widget.Toast.makeText(this, u != null ? "Couldn't open sharing. The log is in Download/LiquidGboard" : "Couldn't share the log", android.widget.Toast.LENGTH_LONG).show();
                }
            });
        }, "lkb-log-share").start();
    }

    @Override protected void onResume() {
        super.onResume();
        blobs.setRunning(true);
        refreshStatus();       // back from the keyboard picker / settings
    }

    @Override protected void onPause() {
        blobs.setRunning(false);   // no redraws while the settings screen is in the background
        super.onPause();
    }

    private TextView label(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    /** Rambler voice + AI Writing Tools: LiquidGboard's own advanced settings (no PixelBoard needed). */
    private void buildAi() {
        section("Voice typing");
        LinearLayout r = glassCard();
        toggle(r, Prefs.RAMBLER, "Rambler voice typing",
                "Automatic punctuation and spoken edits: \"make this more formal\", \"delete the last sentence\"");
        toggle(r, Prefs.RAMBLER_PRO, "Rambler Pro",
                "Custom instructions, Rambler dictionary, stop on silence, a floating toolbar at the cursor and the gradient listening animation");
        action(r, "Rambler settings", "Custom instructions and dictionary, in Gboard › Voice typing", v -> openGboardSettings());
        action(r, "Offline speech languages", "Dictation without internet", v -> openSpeechLanguages());
        addCard(r);

        section("AI Writing Tools");
        LinearLayout a = glassCard();
        toggle(a, Prefs.AI_TOOLS, "AI Writing Tools",
                "Proofread, rewrite and change tone from the ✨ button. Selected text is processed by Google's AI");
        toggle(a, Prefs.AI_ALL_LANGS, "Every language", "Don't limit Writing Tools to Google's supported languages");
        divider(a);
        a.addView(padded(label("Engine", 16, fg, false)));
        choice(a, Prefs.AI_BACKEND, new String[]{"On-device", "Google cloud"});
        note(a, aiStatus());
        addCard(a);

        section("Apply");
        LinearLayout ap = glassCard();
        restartRow(ap, "Rambler and AI changes take effect after a restart");
        addCard(ap);
    }

    private void openGboardSettings() {
        try {
            startActivity(new android.content.Intent().setClassName(getPackageName(),
                    "com.google.android.apps.inputmethod.latin.preference.SettingsActivity").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable ignored) {}
    }

    private String aiStatus() {
        try {
            getPackageManager().getPackageInfo("com.google.android.aicore", 0);
            return "On-device AI is available on this phone (Google AICore). The first use may download the model.";
        } catch (Throwable t) {
            return "This phone has no Google AICore, so on-device AI isn't available: use Google cloud.";
        }
    }

    private void openSpeechLanguages() {
        android.content.Intent[] tries = {
                new android.content.Intent().setClassName("com.google.android.tts",
                        "com.google.android.apps.speech.tts.googletts.settings.asr.voiceime.ui.VoiceImeSettingsActivity"),
                new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:com.google.android.tts")),
                new android.content.Intent(android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://play.google.com/store/apps/details?id=com.google.android.tts"))};
        for (android.content.Intent i : tries) {
            try { startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); return; } catch (Throwable ignored) {}
        }
    }

    /** A tappable row: title + summary + chevron. */
    // ------------------------------------------------------------------ long-press editing

    private LinearLayout mapCard;
    private TextView positionValue;

    private void buildLongEdit() {
        LinearLayout on = glassCard();
        toggle(on, Prefs.LONG_EDIT, "Long-press shortcuts", "The shortcut bubble on mapped letters");
        LinearLayout pos = actionRow(on, "Shortcut position", "Where the shortcut sits next to the accents", "");
        positionValue = (TextView) pos.getTag();
        positionValue.setTextSize(16);
        positionValue.setTextColor(accent);
        positionValue.setText(sp.getBoolean(Prefs.LONG_EDIT_FIRST, false) ? "First  ›" : "Last  ›");
        pos.setOnClickListener(v -> {
            boolean f = !sp.getBoolean(Prefs.LONG_EDIT_FIRST, false);
            sp.edit().putBoolean(Prefs.LONG_EDIT_FIRST, f).apply();
            positionValue.setText(f ? "First  ›" : "Last  ›");
        });
        addCard(on);

        section("Mappings");
        mapCard = glassCard();
        fillMappings();
        addCard(mapCard);

        LinearLayout more = glassCard();
        action(more, "Add a letter", "Map another letter to an action", v -> pickLetter());
        action(more, "Reset mappings", "A select all · C copy · X cut · V paste · Z undo · Y redo", v -> {
            sp.edit().putString(Prefs.LONG_EDIT_MAP, Shortcuts.DEFAULT_MAP).apply();
            fillMappings();
        });
        addCard(more);
    }

    private java.util.LinkedHashMap<Character, Integer> currentMap() {
        return Shortcuts.map(this);   // Prefs cache is cleared by the change listener
    }

    private void fillMappings() {
        mapCard.removeAllViews();
        java.util.LinkedHashMap<Character, Integer> m = currentMap();
        if (m.isEmpty()) note(mapCard, "No letters mapped. Add one below.");
        for (final java.util.Map.Entry<Character, Integer> e : m.entrySet()) {
            final char ch = e.getKey();
            LinearLayout row = actionRow(mapCard, String.valueOf(Character.toUpperCase(ch)), Shortcuts.NAMES[e.getValue()], "›");
            ((TextView) ((LinearLayout) row.getChildAt(0)).getChildAt(0)).setTextSize(20);
            row.setOnClickListener(v -> pickAction(ch));
        }
    }

    private void saveMap(java.util.LinkedHashMap<Character, Integer> m) {
        sp.edit().putString(Prefs.LONG_EDIT_MAP, Shortcuts.encode(m)).apply();
        fillMappings();
    }

    private void pickAction(final char ch) {
        final String[] items = new String[Shortcuts.NAMES.length];
        for (int i = 1; i < Shortcuts.NAMES.length; i++) items[i - 1] = Shortcuts.NAMES[i];
        items[items.length - 1] = "Remove " + Character.toUpperCase(ch);
        Integer cur = currentMap().get(ch);
        new android.app.AlertDialog.Builder(this)
                .setTitle(String.valueOf(Character.toUpperCase(ch)))
                .setSingleChoiceItems(items, cur != null ? cur - 1 : -1, (d, which) -> {
                    java.util.LinkedHashMap<Character, Integer> m = currentMap();
                    if (which == items.length - 1) m.remove(ch); else m.put(ch, which + 1);
                    saveMap(m);
                    d.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void pickLetter() {
        java.util.LinkedHashMap<Character, Integer> m = currentMap();
        final java.util.ArrayList<String> free = new java.util.ArrayList<>();
        for (char ch = 'a'; ch <= 'z'; ch++) if (!m.containsKey(ch)) free.add(String.valueOf(Character.toUpperCase(ch)));
        if (free.isEmpty()) return;
        new android.app.AlertDialog.Builder(this)
                .setTitle("Letter")
                .setItems(free.toArray(new String[0]), (d, which) -> pickAction(Character.toLowerCase(free.get(which).charAt(0))))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void action(LinearLayout parent, String title, String summary, View.OnClickListener l) {
        actionRow(parent, title, summary, "›").setOnClickListener(l);
    }

    /** Builds the row; its tag is the trailing glyph (so it can be animated). */
    private LinearLayout actionRow(LinearLayout parent, String title, String summary, String glyph) {
        divider(parent);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, (int) (14 * dp), 0, (int) (14 * dp));
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.addView(label(title, 16, fg, false));
        if (summary != null) labels.addView(label(summary, 13, sub, false));
        row.addView(labels, new LinearLayout.LayoutParams(0, WRAP, 1f));
        TextView g = label(glyph, 22, sub, false);
        g.setPadding((int) (12 * dp), 0, (int) (4 * dp), 0);
        row.addView(g);
        row.setTag(g);
        android.util.TypedValue tv = new android.util.TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) row.setBackgroundResource(tv.resourceId);
        parent.addView(row);
        return row;
    }

    /** Hairline between rows of a card (not before the first). */
    private void divider(LinearLayout parent) {
        if (parent.getChildCount() == 0) return;
        View d = new View(this);
        d.setBackgroundColor(dark ? 0x1fffffff : 0x1a000000);
        parent.addView(d, new LinearLayout.LayoutParams(MATCH, Math.max(1, (int) (0.6f * dp))));
    }

    private void note(LinearLayout parent, String s) {
        parent.addView(note(label(s, 13, sub, false)));
    }

    private View note(TextView t) {
        t.setPadding(0, (int) (4 * dp), 0, (int) (12 * dp));
        return t;
    }

    /** Segmented choice stored as an int pref. */
    private void choice(LinearLayout parent, final String key, String[] options) {
        final LinearLayout row = new LinearLayout(this);
        row.setPadding(0, (int) (6 * dp), 0, (int) (10 * dp));
        final TextView[] bs = new TextView[options.length];
        for (int i = 0; i < options.length; i++) {
            final int idx = i;
            TextView b = label(options[i], 14, fg, false);
            b.setGravity(android.view.Gravity.CENTER);
            b.setOnClickListener(v -> {
                Prefs.get(this).edit().putInt(key, idx).apply();
                paintChoice(bs, idx);
            });
            bs[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, (int) (44 * dp), 1f);
            lp.setMargins((int) (3 * dp), 0, (int) (3 * dp), 0);
            row.addView(b, lp);
        }
        paintChoice(bs, Prefs.i(this, key));
        parent.addView(row);
    }

    private void paintChoice(TextView[] bs, int sel) {
        for (int i = 0; i < bs.length; i++) {
            GradientDrawable d = new GradientDrawable();
            d.setCornerRadius(22 * dp);
            d.setColor(i == sel ? accent : (dark ? 0x33ffffff : 0x22000000));
            bs[i].setBackground(d);
            bs[i].setTextColor(i == sel ? 0xffffffff : fg);
        }
    }

    private void section(String s) {
        TextView t = label(s, 14, sub, true);
        t.setLetterSpacing(0.02f);
        t.setPadding((int) (12 * dp), (int) (22 * dp), 0, (int) (8 * dp));
        list.addView(t);
    }

    /** Empty card container; its glass is applied by {@link #addCard} once it has a size. */
    private LinearLayout glassCard() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (16 * dp);
        c.setPadding(p, (int) (6 * dp), p, (int) (6 * dp));
        return c;
    }

    private void addCard(LinearLayout c) {
        final float radius = 28 * dp;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.bottomMargin = (int) (14 * dp);
        list.addView(c, lp);
        c.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l == or - ol && b - t == ob - ot) return;   // only when the size really changed
            if (!HonorGlass.available()) {
                v.setBackground(GlassCaps.KeyDrawable.panel(v, dark, dp, Math.min(radius, Math.min(r - l, b - t) / 2f)));
                return;
            }
            // real MagicOS glass; if the material is missing or refuses, fall back to a flat tint
            boolean ok = HonorGlass.available()
                    && HonorGlass.apply(v, HonorGlass.Kind.PANEL, null, radius, dark, 0, 0, -1);
            if (!ok) {
                GradientDrawable d = new GradientDrawable();
                d.setCornerRadius(radius);
                d.setColor(cardFill);
                d.setStroke((int) dp, dark ? 0x33ffffff : 0x66ffffff);
                v.setBackground(d);
            }
        });
    }

    private void toggle(LinearLayout parent, final String key, String title, String summary) {
        divider(parent);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, (int) (14 * dp), 0, (int) (14 * dp));
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.addView(label(title, 16, fg, false));
        if (summary != null) labels.addView(label(summary, 13, sub, false));
        labels.setPadding(0, 0, (int) (12 * dp), 0);
        row.addView(labels, new LinearLayout.LayoutParams(0, WRAP, 1f));
        final Switch sw = new Switch(this);
        sw.setChecked(sp.getBoolean(key, Prefs.defBool(key)));
        sw.setThumbTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{0xffffffff, dark ? 0xffcfd3dc : 0xffffffff}));
        sw.setTrackTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{accent, dark ? 0x59ffffff : 0x59000000}));
        sw.setOnCheckedChangeListener((b, on) -> {
            if (Prefs.UNIVERSAL.equals(key) || Prefs.GLASS_ON.equals(key)
                    || (Prefs.WINDOW_BLUR.equals(key) && !HonorGlass.available())) {   // universal: its blur is built once per keyboard
                // every key is rebuilt on the other glass path / with Gboard's own skin back (a live
                // undo left drawn caps, pills and listeners behind): restart the keyboard (same process)
                sp.edit().putBoolean(key, on).commit();
                b.postDelayed(() -> android.os.Process.killProcess(android.os.Process.myPid()), 400);
            } else {
                sp.edit().putBoolean(key, on).apply();
            }
        });
        row.setOnClickListener(v -> sw.toggle());
        row.addView(sw);
        parent.addView(row);
    }

    private void slider(LinearLayout parent, final String key, String title, String summary) {
        divider(parent);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, (int) (12 * dp), 0, (int) (6 * dp));
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.addView(label(title, 16, fg, false), new LinearLayout.LayoutParams(0, WRAP, 1f));
        final TextView val = label("", 13, fg, true);
        GradientDrawable vb = new GradientDrawable();
        vb.setCornerRadius(10 * dp);
        vb.setColor(fill);
        val.setBackground(vb);
        val.setMinWidth((int) (36 * dp));
        val.setGravity(Gravity.CENTER);
        val.setPadding((int) (8 * dp), (int) (2 * dp), (int) (8 * dp), (int) (2 * dp));
        top.addView(val);
        box.addView(top);
        if (summary != null) box.addView(label(summary, 13, sub, false));
        SeekBar s = new SeekBar(this);
        s.setTag(key);
        box.setTag(s);
        s.setMax(100);
        int v0 = sp.getInt(key, Prefs.defInt(key));
        s.setProgress(v0);
        val.setText(String.valueOf(v0));
        s.setProgressTintList(ColorStateList.valueOf(accent));
        s.setThumbTintList(ColorStateList.valueOf(accent));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private boolean dragging;

            @Override public void onProgressChanged(SeekBar b, int p, boolean user) {
                val.setText(String.valueOf(p));
                if (!user) return;
                if (!dragging) sp.edit().putInt(key, p).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar b) { dragging = true; }
            @Override public void onStopTrackingTouch(SeekBar b) {
                dragging = false;
                sp.edit().putInt(key, b.getProgress()).apply();
            }
        });
        box.addView(s);
        parent.addView(box);
    }

    private Button pillButton(String s) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding((int) (4 * dp), 0, (int) (4 * dp), 0);
        b.setStateListAnimator(null);   // no Material elevation shadow on the glass
        return b;
    }

    /** Rounded pill (radius = half of the 44dp height) with a ripple on touch. */
    private Drawable pill(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(22 * dp);
        d.setColor(color);
        return new RippleDrawable(ColorStateList.valueOf(0x40ffffff), d, null);
    }

    private View padded(View v) {
        v.setPadding(0, (int) (12 * dp), 0, 0);
        return v;
    }

    /**
     * Slow, blurred colour blobs behind the settings so the glass has something to refract.
     * Each blob is a radial gradient fading to transparent, drawn at most ~30 times a second
     * and only while the activity is resumed.
     */
    static final class BlobView extends View {
        private static final int[] DARK_COLS = {0xff3f7cff, 0xffa35cff, 0xff20c7b0, 0xffff5f8f, 0xffffa23f};
        private static final int[] LIGHT_COLS = {0xff6fa0ff, 0xffc39bff, 0xff7fe3d2, 0xffff9fbf, 0xffffd08a};
        private static final float[] SPEED = {0.11f, 0.08f, 0.13f, 0.09f, 0.07f};
        private static final float[] PHASE = {0f, 1.7f, 3.1f, 4.4f, 5.2f};

        private final int base;
        private final Shader[] shaders = new Shader[DARK_COLS.length];
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix m = new Matrix();
        private final long t0 = SystemClock.uptimeMillis();

        BlobView(Context c, boolean dark, int base) {
            super(c);
            this.base = base;
            int[] cols = dark ? DARK_COLS : LIGHT_COLS;
            int a = dark ? 150 : 190;
            for (int i = 0; i < cols.length; i++) {
                int rgb = cols[i] & 0xffffff;
                // unit-radius gradient; each frame scales it via setLocalMatrix (no allocations per frame)
                shaders[i] = new RadialGradient(0, 0, 1f,
                        new int[]{(a << 24) | rgb, ((a / 2) << 24) | rgb, rgb},
                        new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
            }
        }

        private final Runnable tick = new Runnable() {
            @Override public void run() {
                invalidate();
                postDelayed(this, FRAME_MS);
            }
        };

        void setRunning(boolean on) {
            removeCallbacks(tick);
            if (on) post(tick);
        }

        @Override protected void onDetachedFromWindow() {
            removeCallbacks(tick);
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas canvas) {
            canvas.drawColor(base);
            float t = (SystemClock.uptimeMillis() - t0) / 1000f;
            float w = getWidth(), h = getHeight();
            float big = Math.max(w, h);
            for (int i = 0; i < shaders.length; i++) {
                double p = t * SPEED[i] * 2 * Math.PI + PHASE[i];
                float x = w * (0.5f + 0.38f * (float) Math.sin(p));
                float y = h * (0.5f + 0.30f * (float) Math.cos(p * 0.7 + i));
                float r = big * (0.30f + 0.08f * (float) Math.sin(p * 0.5 + i));
                m.reset();
                m.postScale(r, r);
                m.postTranslate(x, y);
                shaders[i].setLocalMatrix(m);
                paint.setShader(shaders[i]);
                canvas.drawCircle(x, y, r, paint);
            }
        }
    }
}
