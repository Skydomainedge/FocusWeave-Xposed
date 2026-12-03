# FocusWeave User Guide & Troubleshooting

[简体中文](../zh/USER_GUIDE.md) · **English**

> This guide is written for end users and covers installation, LSPosed scope setup, practical rule recipes, switch semantics, and troubleshooting.  
> For dual-hook architecture details, see [AUDIO_FOCUS_DESIGN.md](AUDIO_FOCUS_DESIGN.md). For OS compatibility and device-testing boundaries, see [COMPATIBILITY.md](COMPATIBILITY.md).

---

## 1. Installation & First-Time Setup (Four Steps)

### 1.1 Choose the Right Standalone APK

Download a single APK matching your device's supported app ABI from [GitHub Releases](https://github.com/Skydomainedge/FocusWeave-Xposed/releases):

| APK Suffix | Supported Devices | Notes |
| --- | --- | --- |
| `FocusWeave-v2.0.0-arm64-v8a.apk` | Android devices supporting 64-bit ARM apps | Recommended for most modern Android phones and tablets |
| `FocusWeave-v2.0.0-armeabi-v7a.apk` | Devices supporting or running 32-bit ARM apps | Choose by supported app ABI, not CPU architecture alone |

> [!IMPORTANT]
> Both APKs share the exact same package name (`io.github.skydomainedge.focusweave`), version, and signing certificate. **Install only one, never both**—they are standalone builds, not split-install bundles. No `x86` / `x86_64` APK is provided.

### 1.2 Enable the Module & Configure Scope

1. **Install & enable the module**: After installing the APK, open an LSPosed manager that supports **Modern Xposed API 102** and enable **FocusWeave** ("焦点织控").
2. **Select the right scope**: Check **`system` (System Framework / `system_server`)** in the module's scope list.
   - **Do NOT check only `android`**: `android` maps to processes such as `system:ui`, not `system_server` where audio focus runs. If misconfigured, FocusWeave's Overview → Technical parameters section explicitly reports `Error: only android is selected; change it to system (system_server)`.
   - **Do NOT check individual music/video apps**: FocusWeave operates strictly inside the system audio focus service and does not inject into media apps.
   - **Do NOT run legacy DisableAudioFocus alongside FocusWeave**: Legacy DisableAudioFocus globally short-circuits `requestAudioFocus`, conflicting with FocusWeave's real focus-stack arbitration.
3. **Reboot manually**: Save the scope and reboot your device manually. FocusWeave never requests scope automatically and never restarts the system or audio services.
4. **Configure rules & verify real playback**:
   - Open FocusWeave → **Apps** → choose a target app, configure its options, and enable **Enable this app's rule**;
   - Return to **Overview** → enable **Local rule control** → verify that **Framework and submission** shows the latest `revision` submitted;
   - Verify behavior with actual playback transitions (**changes affect subsequent focus events only and never forcibly resume already paused or faded audio**).

---

## 2. Complete Rule Semantics

Each app's rule is split into two independent directions: **When interrupted (Incoming)** and **When requesting focus (Outgoing)**. Every option defaults to off and remains subordinate to Android's safety gates.

### 2.1 When Interrupted (Protect a Currently Playing App)

| Option | Target Focus Event | Behavior |
| --- | --- | --- |
| **Ignore permanent focus loss** | Another ordinary media app requests `AUDIOFOCUS_GAIN` | Prevents permanent focus loss from pausing the protected app |
| **Ignore transient interruptions** | Another ordinary media or notification-usage app requests `AUDIOFOCUS_GAIN_TRANSIENT` | Prevents transient ordinary media/notification interruptions; calls, alarms, navigation, and speech remain system-controlled |
| **Ducking: System handling (`SYSTEM`)** | Another app requests `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` | Keeps Android's default automatic ducking / fading behavior |
| **Ducking: Ignore ducking (`IGNORE`)** | Same as above | Ignores eligible ordinary media/notification ducking requests so playback continues at normal volume |
| **Ducking: Let the app handle the callback (`APP_CALLBACK`)** | Same as above | Skips framework auto-ducking and lets Android dispatch the normal `AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK` callback to the player. **Note**: some players pause on that callback or ignore it; custom ducking percentages are **not** offered |
| **Trigger source restriction (`sources`)** | Limits Incoming options above only | Restricts protection to interruptions from specific package names (up to 32). **An empty list does NOT mean "none"**—it means **all eligible ordinary-media and notification-usage sources** |

> [!TIP]
> **Broadening-guard confirmation**: Whenever a rule already has a non-empty source allowlist, tapping **Clear restriction** or attempting to deselect the **final remaining source** opens a confirmation dialog so you cannot accidentally clear the list and broaden the rule to all eligible sources. Canceling writes nothing.

### 2.2 When Requesting Focus (Yield to Other Playing Media)

| Option | Target Role | Behavior |
| --- | --- | --- |
| **Courtesy toward other media (`polite`)** | This app as the requester (`winner`) | When **this app** requests ordinary media or notification focus, it avoids taking focus away from other playing media/game apps. **Takes precedence over** incoming rules on the affected app and is **not restricted by `sources`** |

### 2.3 Always-Enforced Safety Boundaries (Cannot Be Bypassed)

Even when the master switch and all rule options are enabled, these paths **always pass through to Android unmodified**:
- **High-priority safety audio**: Phone calls, VoIP calls, alarms, navigation, usages outside ordinary media/game/ordinary notification, and `CONTENT_TYPE_SPEECH` (voice messages, TTS/audiobooks, navigation prompts, voice calls).
- **Exclusive & forced policies**: `AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE` (on either loser or winner), `forceDuck`, focus locks, nonzero `AudioAttributes` flags, and external `AudioPolicy` / AAOS policies.
- **Identity isolation**: Same-UID requests, cross-user requests, system or non-ordinary UIDs (only `appId 10000–19999` allowed), and shared-UID packages.
- **Android 15+ eligibility enforcement**: Preserves upstream foreground / foreground-service (FGS) eligibility checks for `targetSdk >= 35` apps; never fakes `AUDIOFOCUS_REQUEST_GRANTED`.
- **Zero low-level audio intrusion**: Never alters media stream volume, never changes audio routing, never creates `AudioEffect` instances, and never restarts `audioserver`.

---

## 3. Practical Configuration Recipes

### Recipe A: Keep Music Playing While Watching Short Videos / Bilibili / Gaming

**Recommended setup (protect the player with a source allowlist)**:
1. Open the music player's rule screen (e.g., Spotify, NetEase Cloud Music):
   - Enable **Enable this app's rule**;
   - Enable **Ignore permanent focus loss**;
   - Optionally enable **Ignore transient interruptions**;
   - Choose **Ignore ducking** or **System handling** for ducking;
   - Open **Trigger source restriction** and check the specific video or game apps you want to allow co-playback with.
2. Return to **Overview** and enable **Local rule control**.

> **Result**: Only ordinary media focus requests from the checked apps keep the music player from losing focus; calls, alarms, navigation voice prompts, and unchecked apps retain normal system interruption behavior.

### Recipe B: Stop One Noisy Game or Utility From Interrupting Any Background Music

**Recommended setup (enable outgoing courtesy on the interrupting app)**:
1. Open that game or utility app's rule screen:
   - Enable **Enable this app's rule**;
   - Scroll to **When requesting focus** and enable **Courtesy toward other media** (no incoming switches or source list required).
2. Return to **Overview** and ensure **Local rule control** is enabled.

> **Result**: Whenever that app requests ordinary media focus, it yields to other playing media/game apps while still respecting all safety gates (calls, speech, exclusive focus, etc.).

### Recipe C: Let Your Music Player Decide How to Handle Notification Ducking

**Recommended setup**:
1. Open the music player's rule screen and enable **Enable this app's rule**;
2. Set ducking policy to **Let the app handle the callback (`APP_CALLBACK`)**;
3. Optionally restrict trigger sources (or leave the list empty for all eligible ordinary-media and notification-usage sources).

> **Note**: Notifications are matched by `AudioAttributes.USAGE_NOTIFICATION`, not Android notification channels/categories, and not every notification requests audio focus.

---

## 4. Frequently Asked Questions & Troubleshooting (FAQ)

### Q1: Overview says "Submitted to the framework · revision N", so why isn't my rule taking effect?

"Submitted to the framework" only confirms that the client committed the snapshot to `XposedService` and verified its interface-local cache—it is **not** a receipt from `system_server` or proof that a playback event matched. Check in order:
1. **Verify both switches**: **Local rule control** on Overview AND **Enable this app's rule** on the target app must **both** be enabled.
2. **Verify scope and reboot**: Open Overview → expand **Technical parameters and experiments** → confirm scope reports `system (system_server) is selected`, and make sure you **rebooted manually** after selecting it.
3. **Inspect LSPosed logs**: Open LSPosed Manager and check FocusWeave's module log:
   - A clean load logs `INFO FocusWeave: Hooks installed` once;
   - `WARN FocusWeave: stage=ACCESS ...` or `stage=HOOK_...` indicates a non-standard OEM modification to `FocusRequester`, so the module safely rolled back to full passthrough.
4. **Check trigger sources and safety gates**:
   - Apps with identical display names (e.g., regional variants) have different package names—confirm the exact running package is selected in `sources`;
   - Requests with `CONTENT_TYPE_SPEECH` (voice notes, audiobooks/TTS, turn-by-turn voice), `GAIN_TRANSIENT_EXCLUSIVE`, or `forceDuck` are always handed back to Android.
5. **Check Android version**: On Android 17 (API 37), FocusWeave defaults to observation-only passthrough unless **API 37 experimental policy** is explicitly enabled under Overview → Technical parameters (API 37 compatibility is unverified).

### Q2: Why does an app say its rule cannot be enabled?

An app must satisfy all three identity requirements to enable a rule:
- Ordinary application UID (`appId` in `10000–19999`; system, isolated, and SDK sandbox UIDs are ineligible);
- **Unique (non-shared) UID**: Packages sharing a `sharedUserId` cannot be distinguished reliably by UID, so independent enabling is blocked (expand **View identity and safety details** on the rule detail screen to see all packages sharing that UID);
- Currently enabled in Android (disabled/frozen apps cannot have rules newly enabled).

> [!NOTE]
> **Shared UIDs are also blocked in Trigger sources**: In the Trigger sources screen, shared-UID apps are disabled with an explanation and cannot be newly added. Any legacy saved shared-UID entries can still be unchecked and removed.

### Q3: If I uninstall or reinstall an app that had an enabled rule, do other apps' rules stop working?

No. The backend (`FocusPolicy.Verified`) enforces **single-rule safe isolation**: if one enabled rule's app is uninstalled, reinstalled under a new UID, or becomes a shared UID, the backend strictly skips and isolates only that invalid rule (emitting a throttled `stage=RULE_ISOLATED` warning in LSPosed logs) so no newly installed app reusing the old UID can inherit it—while all other valid rules in the snapshot remain active. Opening FocusWeave (or tapping refresh) cleans up stale entries automatically.

### Q4: How quickly does the module become ready after a cold boot?

When `system_server` starts, `PolicyRuntime` checks whether core `activity` and `package` system services are published via `ServiceManager` before registering package/user broadcast receivers. If the device is still booting, it retries using bounded exponential backoff (`1s → 2s → 4s → 8s → 16s`) without tearing down the remote preferences listener—replacing the ~30-second boot recovery delay observed on `v2.0.0`. If rules still do not activate after boot, inspect LSPosed logs for `Hooks installed` or `stage=ACCESS`.

### Q5: Rules are active, so why didn't already paused music resume automatically?

- FocusWeave **only affects focus events occurring after configuration takes effect**; it never forcibly resumes paused or faded-out playback sessions.
- If Android itself denies focus or stops a background player (for example, Android 15+ `targetSdk >= 35` background focus restrictions without an FGS, or OEM battery optimization), FocusWeave deliberately does not bypass those platform controls.

### Q6: Are Work Profiles or secondary users supported?

The client app currently **scans and manages only the current Android user** and does not cross into work profiles or other users. Cloud backup and device-to-device data transfer are disabled (`allowBackup=false`) so UID-bound rules are never restored onto another device with different UIDs.

### Q7: How do I disable or cleanly uninstall FocusWeave?

1. **Temporarily pause**: Turn off **Local rule control** on Overview. All subsequent focus events immediately revert to Android defaults while preserving your saved rules.
2. **Completely remove**: Uncheck the module in LSPosed (or uninstall the app) and reboot. FocusWeave modifies no system partitions or audio configuration files and leaves zero persistent audio residue.
