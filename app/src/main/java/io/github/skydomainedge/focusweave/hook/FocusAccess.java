// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.hook;

import android.content.Context;
import android.media.AudioAttributes;
import io.github.skydomainedge.focusweave.policy.FocusPolicy;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Exact AOSP 32–36 structural contract, never a method-name/overload scan. */
final class FocusAccess {
    final Method fromGain, frameworkLoss, systemUsage, allAttributeFlags;
    final Field packageName, uid, attributes, gain, flags, client, controller, loss, limbo, external, notifyDuck, lossWasNotified;
    final String profile;

    FocusAccess(ClassLoader loader, int sdk) throws ReflectiveOperationException {
        if (sdk < 32 || sdk > 37) throw new NoSuchMethodException("unsupported API");
        profile = sdk == 37 ? "API37_EXPERIMENTAL_UNVERIFIED" : sdk >= 35
                ? "API35_36_RETAINS_TOP_FGS_ELIGIBILITY" : "API32_34_STABLE_LOSS";
        Class<?> fr = Class.forName("com.android.server.audio.FocusRequester", false, loader);
        Class<?> mfc = Class.forName("com.android.server.audio.MediaFocusControl", false, loader);
        Class<?> callback = Class.forName("android.media.audiopolicy.IAudioPolicyCallback", false, loader);
        fromGain = exactMethod(fr, "handleFocusLossFromGain", false, int.class, fr, boolean.class);
        frameworkLoss = exactMethod(fr, "frameworkHandleFocusLoss", true, int.class, fr, boolean.class);
        systemUsage = intGetter("getSystemUsage");
        allAttributeFlags = intGetter("getAllFlags");
        packageName = field(fr, "mPackageName", String.class, true, true);
        uid = field(fr, "mCallingUid", int.class, true, true);
        attributes = field(fr, "mAttributes", AudioAttributes.class, true, true);
        gain = field(fr, "mFocusGainRequest", int.class, true, true);
        flags = field(fr, "mGrantFlags", int.class, true, true);
        client = field(fr, "mClientId", String.class, true, true);
        controller = field(fr, "mFocusController", mfc, true, true);
        loss = field(fr, "mFocusLossReceived", int.class, true, false);
        lossWasNotified = field(fr, "mFocusLossWasNotified", boolean.class, true, false);
        limbo = field(fr, "mFocusLossFadeLimbo", boolean.class, false, false);
        external = field(mfc, "mFocusPolicy", callback, true, false);
        notifyDuck = field(mfc, "mNotifyFocusOwnerOnDuck", boolean.class, true, false);
        // Structural contract check only: verify MediaFocusControl retains private final Context mContext.
        field(mfc, "mContext", Context.class, true, true);
    }

    private static Method exactMethod(Class<?> owner, String name, boolean isPrivate, Class<?>... args)
            throws ReflectiveOperationException {
        Method m = owner.getDeclaredMethod(name, args);
        int flags = m.getModifiers();
        if (m.getReturnType() != boolean.class || Modifier.isStatic(flags)
                || Modifier.isAbstract(flags) || Modifier.isPrivate(flags) != isPrivate
                || (!isPrivate && (Modifier.isPublic(flags) || Modifier.isProtected(flags))))
            throw new NoSuchMethodException("method contract: " + name);
        m.setAccessible(true);
        return m;
    }
    private static Field field(Class<?> owner, String name, Class<?> type, boolean isPrivate, boolean isFinal)
            throws ReflectiveOperationException {
        Field f = owner.getDeclaredField(name);
        int flags = f.getModifiers();
        if (f.getType() != type || Modifier.isStatic(flags) || Modifier.isPrivate(flags) != isPrivate
                || Modifier.isFinal(flags) != isFinal) throw new NoSuchFieldException("field contract: " + name);
        f.setAccessible(true);
        return f;
    }
    private static Method intGetter(String name) throws ReflectiveOperationException {
        Method m = AudioAttributes.class.getDeclaredMethod(name);
        if (m.getReturnType() != int.class || !Modifier.isPublic(m.getModifiers())
                || Modifier.isStatic(m.getModifiers())) throw new NoSuchMethodException(name);
        m.setAccessible(true);
        return m;
    }
    FocusPolicy.Request read(Object requester) throws ReflectiveOperationException {
        AudioAttributes aa = (AudioAttributes) attributes.get(requester);
        if (aa == null) return null;
        return new FocusPolicy.Request((String) packageName.get(requester), uid.getInt(requester),
                (String) client.get(requester), (Integer) systemUsage.invoke(aa), aa.getContentType(), gain.getInt(requester),
                flags.getInt(requester), (Integer) allAttributeFlags.invoke(aa));
    }
    boolean externalOrMismatched(Object loser, Object winner) throws IllegalAccessException {
        Object lc = controller.get(loser), wc = controller.get(winner);
        return lc == null || lc != wc || external.get(lc) != null || !notifyDuck.getBoolean(lc);
    }
}
