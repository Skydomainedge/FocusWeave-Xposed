package io.github.skydomainedge.focusweave.ui;

/** Pure Java topology tests: deliberately no Android, Compose, clock, or business effects. */
public final class RouteMotionTest {
    private static int assertions;
    private static void check(boolean value, String name) {
        assertions++;
        if (!value) throw new AssertionError(name);
    }
    private static int route(int fromDepth, int fromTab, String fromPackage,
                             int toDepth, int toTab, String toPackage) {
        return RouteMotion.classify(fromDepth, fromTab, fromPackage, toDepth, toTab, toPackage);
    }
    public static void main(String[] args) {
        for (int tab = 0; tab < 3; tab++) {
            check(route(0, tab, null, 0, tab, null) == RouteMotion.NONE, "repeat tab " + tab);
        }
        check(route(1, 1, "app.a", 1, 1, "app.a") == RouteMotion.NONE, "same detail");
        check(route(2, 1, "app.a", 2, 1, "app.a") == RouteMotion.NONE, "same sources");
        check(route(0, 0, null, 0, 1, null) == RouteMotion.TAB, "sibling tab forward is not push");
        check(route(0, 2, null, 0, 0, null) == RouteMotion.TAB, "sibling tab reverse is not pop");
        check(route(0, 1, null, 1, 1, "app.a") == RouteMotion.FORWARD, "enter detail");
        check(route(1, 1, "app.a", 2, 1, "app.a") == RouteMotion.FORWARD, "enter sources");
        check(route(2, 1, "app.a", 1, 1, "app.a") == RouteMotion.BACK, "sources back to detail");
        check(route(1, 1, "app.a", 0, 1, null) == RouteMotion.BACK, "detail back to apps");
        check(route(2, 1, "app.a", 0, 1, null) == RouteMotion.BACK, "return two levels");
        check(route(0, 1, null, 2, 1, "app.a") == RouteMotion.FORWARD, "enter two levels");
        check(route(1, 1, "app.a", 1, 1, "app.b") == RouteMotion.REPLACE, "different app detail replace");
        check(route(1, 1, "app.a", 2, 1, "app.b") == RouteMotion.REPLACE, "different app is not forward");
        check(route(2, 1, "app.a", 1, 1, "app.b") == RouteMotion.REPLACE, "different app is not back");
        check(RouteMotion.endSign(false) == 1, "LTR end is right");
        check(RouteMotion.endSign(true) == -1, "RTL end is left");
        check(RouteMotion.endSign(false) == -RouteMotion.endSign(true), "RTL mirrors enter/exit offsets");
        for (int from = 0; from < 3; from++) {
            for (int to = 0; to < 3; to++) {
                check(RouteMotion.tabSign(from, to, false) == Integer.compare(to, from), "LTR tab order " + from + to);
                check(RouteMotion.tabSign(from, to, true) == -Integer.compare(to, from), "RTL tab order " + from + to);
            }
        }
        check(RouteMotion.tabSign(0, 2, false) == 1, "skip tab still enters from right, not two viewports");
        check(RouteMotion.tabSign(2, 0, false) == -1, "reverse skip enters from left");
        System.out.println("PASS RouteMotionTest: " + assertions + " assertions; pure topology, no Android rendering");
    }
}
