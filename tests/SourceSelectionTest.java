package io.github.skydomainedge.focusweave.ui;

import java.util.ArrayList;
import java.util.List;

/** Executes the exact UI transform queued by source rows, not a rendering test. */
public final class SourceSelectionTest {
    private static int assertions;
    private static void check(boolean value, String name) {
        assertions++;
        if (!value) throw new AssertionError(name);
    }
    public static void main(String[] args) {
        List<String> original = new ArrayList<>();
        for (int i = 0; i < 31; i++) original.add("app.source" + i);
        List<String> selected = SourceSelection.update(original, "app.last", true, false, false);
        check(selected.size() == 32 && selected.contains("app.last"), "last slot");
        check(original.size() == 31 && !original.contains("app.last"), "no input mutation");
        check(SourceSelection.update(selected, "app.last", true, false, false).equals(selected), "duplicate selected is idempotent at cap");
        check(SourceSelection.update(selected, "app.extra", true, false, false).equals(selected), "over cap cannot cancel");
        check(SourceSelection.update(selected, "app.last", false, false, false).equals(original), "explicit deselect");
        check(SourceSelection.update(List.of("app.only"), "app.only", false, false, false).equals(List.of("app.only")), "last removal requires confirmation");
        check(SourceSelection.update(List.of(), "app.x", true, true, false).isEmpty(), "same UID cannot add");
        check(SourceSelection.update(List.of("app.a"), "app.a", true, true, false).equals(List.of("app.a")), "existing same-UID choice never inverted");
        check(SourceSelection.update(List.of(), "app.shared", true, false, true).isEmpty(), "shared UID cannot add");
        check(SourceSelection.update(List.of("app.shared"), "app.shared", true, false, true).equals(List.of("app.shared")), "existing shared-UID choice never inverted");
        check(SourceSelection.update(List.of("app.shared", "app.b"), "app.shared", false, false, true).equals(List.of("app.b")), "legacy saved shared-UID source remains removable");
        check(SourceSelection.update(List.of("app.shared"), "app.shared", false, false, true).equals(List.of("app.shared")), "removing last shared-UID source still requires confirmation");
        List<String> two = List.of("app.a", "app.b");
        List<String> first = SourceSelection.update(two, "app.a", false, false, false);
        check(first.equals(List.of("app.b")), "first queued removal");
        check(SourceSelection.update(first, "app.b", false, false, false).equals(first), "queued last removal remains safe");
        check(SourceSelection.update(two, "app.absent", false, false, false).equals(two), "unknown deselection no-op");
        check(SourceSelection.update(List.of(), "app.first", true, false, false).equals(List.of("app.first")), "empty whitelist can become restricted");
        System.out.println("PASS SourceSelectionTest: " + assertions + " assertions; exact UI transition, no Android rendering");
    }
}
