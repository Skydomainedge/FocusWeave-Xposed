// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.ui;

import java.util.Objects;

/** Pure route topology; animation and business state remain in Compose/root respectively. */
public final class RouteMotion {
    public static final int NONE = 0;
    public static final int TAB = 1;
    public static final int FORWARD = 2;
    public static final int BACK = 3;
    public static final int REPLACE = 4;
    private RouteMotion() {}

    public static int classify(int fromDepth, int fromTab, String fromPackage,
                               int toDepth, int toTab, String toPackage) {
        if (fromDepth == toDepth && fromTab == toTab && Objects.equals(fromPackage, toPackage)) return NONE;
        // A different application is a replacement, never a child of the previous application.
        if (fromPackage != null && toPackage != null && !fromPackage.equals(toPackage)) return REPLACE;
        if (fromDepth == 0 && toDepth == 0) return TAB;
        if (toDepth > fromDepth) return FORWARD;
        if (toDepth < fromDepth) return BACK;
        return REPLACE;
    }

    /** Sibling destinations follow their visual order, mirrored for an RTL layout. */
    public static int tabSign(int fromTab, int toTab, boolean rtl) {
        return Integer.compare(toTab, fromTab) * endSign(rtl);
    }

    /** Positive is physical right; logical end mirrors with actual layout direction. */
    public static int endSign(boolean rtl) { return rtl ? -1 : 1; }
}
