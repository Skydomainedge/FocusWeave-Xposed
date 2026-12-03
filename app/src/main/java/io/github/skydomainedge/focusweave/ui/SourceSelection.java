// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.ui;

import java.util.ArrayList;
import java.util.List;

/** UI-only, idempotent source-selection transition. The repository still validates every save. */
public final class SourceSelection {
    private SourceSelection() {}
    public static List<String> update(List<String> current, String packageName, boolean selected, boolean sameUid) {
        return update(current, packageName, selected, sameUid, false);
    }
    public static List<String> update(List<String> current, String packageName, boolean selected,
                                      boolean sameUid, boolean sharedUid) {
        if (selected) {
            if (current.contains(packageName) || sameUid || sharedUid || current.size() >= 32) return current;
            List<String> next = new ArrayList<>(current);
            next.add(packageName);
            return next;
        }
        List<String> next = new ArrayList<>(current);
        next.remove(packageName);
        // Empty means every eligible source. Only an explicitly confirmed clear action may broaden.
        return next.isEmpty() ? current : next;
    }
}
