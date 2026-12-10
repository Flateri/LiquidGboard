package com.liquidglass.kb;

import static com.liquidglass.kb.GlassHeader.inHeader;
import static com.liquidglass.kb.GlassLabels.firstText;

import android.view.View;

final class GlassCandidates {
    private GlassCandidates() {}

    /** Suggestion-strip cell inside Gboard's candidates holder or header keyboard. */
    static boolean isCandidate(View v) {
        for (Object p = v.getParent(); p instanceof View; p = ((View) p).getParent()) {
            String n = p.getClass().getName();
            if (n.contains("ReadingText")) return false;   // number-pad operator column: real keys
            if (n.contains("CandidatesHolder")) return true;
        }
        // Gboard can also put anonymous text keys in the header keyboard.
        return v.getId() == View.NO_ID && v.getClass().getName().endsWith("SoftKeyView")
                && inHeader(v) && firstText(v) != null;
    }

    static final int TAG_WORD = 0x6c6b001c;
}
