package com.android.server.audio;
import android.media.AudioAttributes;
public final class FocusRequester {
    private final String mPackageName;
    private final int mCallingUid;
    private final AudioAttributes mAttributes = new AudioAttributes();
    private final int mFocusGainRequest;
    private final int mGrantFlags = 0;
    private final String mClientId = "fixture";
    private final MediaFocusControl mFocusController;
    private int mFocusLossReceived;
    private boolean mFocusLossWasNotified = true;
    boolean mFocusLossFadeLimbo;
    public int dispatchedLosses, dispatchedGains, restores;
    public FocusRequester(String name, int uid, int gain, MediaFocusControl ctl) {
        mPackageName = name; mCallingUid = uid; mFocusGainRequest = gain; mFocusController = ctl;
    }
    boolean handleFocusLossFromGain(int gain, FocusRequester winner, boolean force) { return false; }
    private boolean frameworkHandleFocusLoss(int loss, FocusRequester winner, boolean force) { return true; }
    // Minimal AOSP state/callback fixture, not a complete focus-stack implementation.
    public void dispatchLoss(int loss) {
        if (loss != mFocusLossReceived) {
            mFocusLossReceived = loss;
            mFocusLossWasNotified = false;
            mFocusLossWasNotified = true;
            dispatchedLosses++;
        }
    }
    public void handleFocusGain(int gain) {
        mFocusLossReceived = 0;
        mFocusLossFadeLimbo = false;
        if (mFocusLossWasNotified) dispatchedGains++;
        restores++;
    }
    public boolean lossWasNotified() { return mFocusLossWasNotified; }
    public void loss(int loss) { mFocusLossReceived = loss; }
    public void limbo(boolean value) { mFocusLossFadeLimbo = value; }
}
