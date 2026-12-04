package com.clue.ui;

/**
 * CLUE: where a {@link StepOut} panel goes, as plain math so it can be unit tested.
 *
 * The panel hangs under its anchor, flush with the anchor's right edge when it grows left (or its
 * left edge when it grows right). When that would run past the bottom of the screen (a tall tile
 * low on the screen, or a long menu), it steps out beside the anchor instead, lifted just enough
 * to end a margin above the bottom edge. If there is no room beside either, it stays under, as it
 * always did.
 */
final class StepOutPlacement {
    /** True when the panel sits beside the anchor rather than under it. */
    final boolean side;
    /** True when the panel extends to the left (of the anchor's right edge, or beside its left edge). */
    final boolean extendLeft;
    final float left, top;

    private StepOutPlacement(boolean side, boolean extendLeft, float left, float top) {
        this.side = side;
        this.extendLeft = extendLeft;
        this.left = left;
        this.top = top;
    }

    static StepOutPlacement place(float anchorLeft, float anchorTop, float anchorRight, float anchorBottom,
                                  float panelWidth, float panelHeight, float hostWidth, float hostHeight,
                                  float pull, float margin, boolean preferLeft) {
        float below = anchorBottom + pull;
        if (below + panelHeight > hostHeight) {
            boolean leftFits = anchorLeft - panelWidth >= 0, rightFits = anchorRight + panelWidth <= hostWidth;
            if (leftFits || rightFits) {
                boolean extendLeft = preferLeft ? leftFits : !rightFits;
                float left = extendLeft ? anchorLeft - panelWidth : anchorRight;
                float top = Math.max(margin, hostHeight - margin - panelHeight);
                return new StepOutPlacement(true, extendLeft, left, top);
            }
        }
        // Under the anchor; grow toward the preferred side, unless only the other side has room
        boolean leftFits = anchorRight - panelWidth >= 0, rightFits = anchorLeft + panelWidth <= hostWidth;
        boolean extendLeft = preferLeft ? (leftFits || !rightFits) : (!rightFits && leftFits);
        float left = extendLeft ? Math.max(0, anchorRight - panelWidth) : anchorLeft;
        return new StepOutPlacement(false, extendLeft, left, below);
    }
}
