package com.termux.x11.nightsky;

/** What the preferences say about the panel. */
public final class PanelSettings {
    public int pointerSpeed = 100, scrollSpeed = 100;
    public boolean naturalScroll = true, tapToClick = true, doubleTapRightClick = false, holdToDrag = true;
    public boolean momentum = false, haptics = true, clock24 = false;

    /** Equal keys mean the panel does not have to be rebuilt. */
    String key() {
        return pointerSpeed + "/" + scrollSpeed + "/" + naturalScroll + tapToClick + doubleTapRightClick
                + holdToDrag + momentum + haptics + clock24;
    }
}
