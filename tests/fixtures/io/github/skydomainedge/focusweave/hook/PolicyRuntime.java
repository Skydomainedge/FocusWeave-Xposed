package io.github.skydomainedge.focusweave.hook;
import android.content.SharedPreferences;
import io.github.skydomainedge.focusweave.policy.FocusPolicy;
/** TEST DOUBLE ONLY: chain tests do NOT validate production worker/PM/remote-preference lifecycle. */
final class PolicyRuntime {
    interface Preferences { SharedPreferences open(); }
    static FocusPolicy.Verified state = FocusPolicy.Verified.EMPTY;
    PolicyRuntime(ClassLoader cl, Preferences p, FinalDiagnostics diagnostic) {}
    enum Status { READY }
    Status status() { return Status.READY; }
    FocusPolicy.Verified current() { return state; }
}
