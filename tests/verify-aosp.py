#!/usr/bin/env python3
"""Offline assertions against downloaded, source-URL-labelled AOSP release snapshots."""
from pathlib import Path
import re
root = Path(__file__).resolve().parent
for api in range(32, 37):
    fr = (root / 'aosp' / f'api{api}-FocusRequester.java.txt').read_text(encoding='utf-8')
    mfc = (root / 'aosp' / f'api{api}-MediaFocusControl.java.txt').read_text(encoding='utf-8')
    patterns = [
        r'boolean handleFocusLossFromGain\(int focusGain, final FocusRequester frWinner, boolean forceDuck\)',
        r'private boolean frameworkHandleFocusLoss\(int focusLoss, @NonNull final FocusRequester frWinner,\s*boolean forceDuck\)',
        r'final int focusLoss = focusLossForGainRequest\(focusGain\);\s*handleFocusLoss\(focusLoss, frWinner, forceDuck\);\s*return \(focusLoss == AudioManager.AUDIOFOCUS_LOSS\);',
    ]
    for pattern in patterns:
        assert re.search(pattern, fr), (api, pattern)
    for name, kind in [('mPackageName', 'String'), ('mCallingUid', 'int'), ('mAttributes', 'AudioAttributes'),
                       ('mFocusGainRequest', 'int'), ('mGrantFlags', 'int'), ('mClientId', 'String'),
                       ('mFocusController', 'MediaFocusControl')]:
        assert re.search(r'private final (?:@NonNull )?' + kind + r' ' + name + r';', fr), (api, name)
    assert 'private int mFocusLossReceived;' in fr
    assert 'private boolean mFocusLossWasNotified;' in fr
    assert 'mFocusLossWasNotified = true;' in fr
    gain_body = fr[fr.index('void handleFocusGain(int focusGain)'):fr.index('void handleFocusGainFromRequest')]
    assert 'mFocusLossWasNotified' in gain_body
    assert 'fd.dispatchAudioFocusChange(focusGain, mClientId);' in gain_body
    assert 'mFocusController.restoreVShapedPlayers(this);' in gain_body
    loss_body = fr[fr.index('void handleFocusLoss(int focusLoss'):fr.index('private boolean frameworkHandleFocusLoss')]
    assert 'mFocusLossWasNotified = false;' in loss_body
    assert 'mFocusLossWasNotified = true;' in loss_body
    assert 'boolean mFocusLossFadeLimbo;' in fr
    assert 'private final Context mContext;' in mfc
    assert 'private IAudioPolicyCallback mFocusPolicy = null;' in mfc
    assert 'private boolean mNotifyFocusOwnerOnDuck = true;' in mfc
    assert re.search(r'handleFocusLossFromGain\(focusGain, fr, forceDuck\);\s*if \(isDefinitiveLoss\) \{\s*clientsToRemove.add', mfc)
    assert 'removeFocusStackEntry(clientToRemove, false' in mfc
    assert 'handled = frameworkHandleFocusLoss(focusLoss, frWinner, forceDuck);' in fr
    assert 'fd.dispatchAudioFocusChange(mFocusLossReceived, mClientId);' in fr
    attributes = (root / 'aosp' / f'api{api}-AudioAttributes-excerpts.txt').read_text(encoding='utf-8')
    assert 'public int getSystemUsage()' in attributes
    assert 'public int getAllFlags()' in attributes
    print(f'PASS AOSP API {api}: exact methods/fields/attribute getters, definitive-loss removal, callback delegation')
for api in (35, 36):
    service = (root / 'aosp' / f'api{api}-AudioService-excerpts.txt').read_text(encoding='utf-8')
    hardening = (root / 'aosp' / f'api{api}-HardeningEnforcer.java.txt').read_text(encoding='utf-8')
    assert 'mHardeningEnforcer.blockFocusMethod' in service
    assert 'AUDIOFOCUS_REQUEST_FAILED' in service
    assert 'return mMediaFocusControl.requestAudioFocus' in service
    assert 'AppOpsManager.OP_TAKE_AUDIO_FOCUS' in hardening
    assert 'Build.VERSION_CODES.VANILLA_ICE_CREAM' in hardening
    print(f'PASS AOSP API {api}: request eligibility remains upstream in AudioService/HardeningEnforcer/AppOps')
print('NOTE: release-source verification is not OEM/runtime verification. API37 has NO source/runtime validation.')
