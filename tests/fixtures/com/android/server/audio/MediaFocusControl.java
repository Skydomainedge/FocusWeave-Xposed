package com.android.server.audio;
import android.content.Context;
import android.media.audiopolicy.IAudioPolicyCallback;
public final class MediaFocusControl {
    private final Context mContext = null;
    private IAudioPolicyCallback mFocusPolicy;
    private boolean mNotifyFocusOwnerOnDuck = true;
    public void external(boolean active) { mFocusPolicy = active ? new IAudioPolicyCallback() {} : null; }
    public void externalDuck(boolean active) { mNotifyFocusOwnerOnDuck = !active; }
}
