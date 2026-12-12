package com.liquidglass.kb;

import android.graphics.RectF;
import android.view.View;

/**
 * The emoji / GIF search box in the expression header (magnifier + "Search"). It is glassed as a
 * header pill hugging its content, but Gboard grows it from a magnifier-only circle to the full
 * pill (and back) with no pass of ours in between: the glass stayed a circle round the magnifier
 * and the word sat outside it. The box and the views inside it now re-hug the glass whenever
 * they change size.
 */
final class EmojiSearch {
    private EmojiSearch() {}

    private static final int TAG_FOLLOW = 0x6c6b0050;

    static boolean is(View v) {
        return ".expression-search-box".equals(v.getTag());
    }

    /**
     * Same height and centre line as the round buttons beside it (back arrow, categories): the
     * "Search" word's view fills the box's full height, so the hug came out taller than them and
     * sat high. The category row's height is the buttons' size.
     */
    static void fit(View box, RectF r) {
        float h = buttonSize(box);
        if (!HonorGlass.available()) {
            float dp = box.getResources().getDisplayMetrics().density;
            float roomy = Math.max(h, 40f * dp);
            h = Math.min(box.getHeight() - 2f * dp, roomy);
        }
        if (h <= 0 || h >= box.getHeight()) h = box.getHeight() * (HonorGlass.available() ? 0.77f : 0.90f);
        float cy = box.getHeight() / 2f;
        r.top = cy - h / 2f;
        r.bottom = cy + h / 2f;
    }

    private static int rowId;                                            // looked up once (this runs before every frame)

    private static float buttonSize(View box) {
        View header = box;
        for (int i = 0; i < 5 && header.getParent() instanceof View; i++) header = (View) header.getParent();
        if (rowId == 0) rowId = header.getResources().getIdentifier("keyboard_expression_header_middle_element_container", "id", header.getContext().getPackageName());
        if (rowId == 0) rowId = -1;                                       // not found: fixed ratio from here on
        View row = rowId > 0 ? header.findViewById(rowId) : null;
        if (row == null || row.getHeight() == 0) return -1;
        // a category chip itself when laid out, else the row
        if (row instanceof android.view.ViewGroup && ((android.view.ViewGroup) row).getChildCount() > 0) {
            View chip = ((android.view.ViewGroup) row).getChildAt(0);
            if (chip.getHeight() > 0) return Math.min(chip.getWidth(), chip.getHeight());
        }
        return row.getHeight();
    }

    static void follow(final View box) {
        if (box.getTag(TAG_FOLLOW) != null) return;
        box.setTag(TAG_FOLLOW, Boolean.TRUE);
        L.d("emoji search box: glass follows its size");
        // checked before every frame while it is on screen: the word fades in after the box widens
        // (no layout change then), and pillRect skips nearly invisible text
        box.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                try {
                    if (box.isShown() && Prefs.b(box.getContext(), Prefs.GLASS_ON))
                        GlassHeader.rehugPill(box, Glass.dark(box.getContext()), box.getResources().getDisplayMetrics().density);
                } catch (Throwable e) {
                    L.e("emoji search glass", e);
                }
                return true;
            }
        });
    }
}
