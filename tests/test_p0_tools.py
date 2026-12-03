#!/usr/bin/env python3
"""Unit tests for host-side P0 telemetry collector and analyzer (Python 3 stdlib only)."""
import json
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'tools'))

import analyze_p0_session as analyzer  # noqa: E402
import collect_p0_log as collector  # noqa: E402

checks = 0


def check(cond, msg):
    global checks
    if not cond:
        raise AssertionError(msg)
    checks += 1


def test_collector_helpers():
    # Secret pattern detection & scrubbing
    check(collector.contains_secret_pattern('Bearer abcdefghijklmnopqrstuvwx'), 'detect Bearer token')
    check(collector.contains_secret_pattern('-----BEGIN PRIVATE KEY-----'), 'detect PEM header')
    check(collector.contains_secret_pattern('ghp_1234567890abcdefghij123456'), 'detect GitHub token')
    check(not collector.contains_secret_pattern('FW_P0_V1 {"v":1,"event":"DISARM"}'), 'normal telemetry clean')
    check('[REDACTED_SECRET]' in collector.scrub_text('token=AIzaSyDummyKeyValue1234567890'), 'scrubs API key')

    # Event extraction from logcat line
    line = '123.456 1000 1001 D FocusWeaveP0: FW_P0_V1 {"v":1,"seq":1,"monoMs":100,"sdk":36,"event":"HOOK_INSTALL","dropped":0,"ok":true}'
    ev = collector.extract_fw_event(line)
    check(ev is not None and ev['event'] == 'HOOK_INSTALL' and ev['seq'] == 1, 'extracts valid FW_P0_V1')
    bad_secret = '123.456 D FocusWeaveP0: FW_P0_V1 {"v":1,"event":"X","x":"Bearer 1234567890abcdef1234"}'
    check(collector.extract_fw_event(bad_secret) is None, 'rejects event containing secret pattern')
    check(collector.extract_fw_event('D FocusWeave: Hooks installed') is None, 'ignores non-FW_P0_V1 lines')

    # dumpsys audio focus section extraction strips unrelated sections and MAC addresses
    dumpsys = """AudioService dump:
Audio Focus stack entries (last is top of stack):
  source:android.os.BinderProxy@abc -- pack: com.example.music -- gain: GAIN
  bt_addr: AA:BB:CC:DD:EE:FF

Volume Groups:
  MUSIC volume=10
  notification title=Private message content
"""
    extracted = collector.extract_audio_focus_summary(dumpsys)
    check('com.example.music' in extracted, 'retains Audio Focus stack section')
    check('[MAC_REDACTED]' in extracted and 'AA:BB:CC:DD:EE:FF' not in extracted, 'redacts MAC address')
    check('Private message content' not in extracted, 'strips unrelated dumpsys sections')

    # dumpsys package parser
    pkg_dump = """Packages:
  Package [io.github.skydomainedge.focusweave] (1234):
    versionCode=20008 minSdk=32 targetSdk=37
    versionName=2.0.0
    pkgFlags=[ DEBUGGABLE HAS_CODE ALLOW_CLEAR_USER_DATA ]
    requested permissions:
      android.permission.QUERY_ALL_PACKAGES
    install permissions:
      android.permission.QUERY_ALL_PACKAGES: granted=true
"""
    parsed = collector.parse_package_dump(pkg_dump)
    check(parsed['versionCode'] == 20008 and parsed['versionName'] == '2.0.0', 'parses version')
    check(parsed['debuggable'] is True, 'detects DEBUGGABLE flag')
    check(parsed['requestedPermissions'] == ['android.permission.QUERY_ALL_PACKAGES'], 'parses requested permissions')


def _ev(seq, mono, etype, **fields):
    base = {'v': 1, 'seq': seq, 'monoMs': mono, 'sdk': 36, 'event': etype, 'dropped': 0}
    base.update(fields)
    return base


def _req(pkg, uid, usage=1, ct=2, gain=1, flags=0, a_flags=0, loss=None, limbo=None):
    obj = {'pkg': pkg, 'uid': uid, 'usage': usage, 'ct': ct, 'gain': gain, 'flags': flags, 'aFlags': a_flags}
    if loss is not None:
        obj['loss'] = loss
    if limbo is not None:
        obj['limbo'] = limbo
    return obj


def test_analyzer_healthy_full_matrix():
    events = [
        _ev(1, 1000, 'HOOK_INSTALL', ok=True, profile='API35_36_RETAINS_TOP_FGS_ELIGIBILITY', stage='INSTALLED', errClass='', rootCause=''),
        _ev(2, 1100, 'BOOT_READINESS', ready=False, retryIdx=0, delayMs=1000, prefsKept=True, stage='CONTEXT', errClass=''),
        _ev(3, 2100, 'BOOT_READINESS', ready=True, retryIdx=1, delayMs=0, prefsKept=True, stage='RECEIVER', errClass=''),
        _ev(4, 2120, 'RULE_ISOLATED', rev=5, activeRules=2, skippedRules=1),
        _ev(5, 2125, 'POLICY_REFRESH', trigger='BOOT_RETRY', status='READY', rev=5, enabled=True, exp37=False, identities=80, activeRules=2, skippedRules=1, durationMs=25, liveKept=False),
        _ev(6, 32125, 'POLICY_REFRESH', trigger='PERIODIC', status='READY', rev=5, enabled=True, exp37=False, identities=80, activeRules=2, skippedRules=1, durationMs=12, liveKept=True),
        _ev(7, 62125, 'POLICY_REFRESH', trigger='PERIODIC', status='READY', rev=5, enabled=True, exp37=False, identities=80, activeRules=2, skippedRules=1, durationMs=11, liveKept=True),
        # P0-04 Gain 1 keep + control
        _ev(8, 63000, 'FOCUS_EVAL', rev=5, sdkAllowed=True, incomingGain=1, forceDuck=False, externalPolicy=False,
            loser=_req('com.music', 10101, gain=1, loss=0, limbo=0), winner=_req('com.video', 10102, gain=1),
            action='KEEP_LOSER', reason='INCOMING_KEEP', outcome='KEEP_FALSE'),
        _ev(9, 63500, 'FOCUS_EVAL', rev=5, sdkAllowed=True, incomingGain=1, forceDuck=False, externalPolicy=False,
            loser=_req('com.other', 10103, gain=1, loss=0, limbo=0), winner=_req('com.video', 10102, gain=1),
            action='SYSTEM', reason='RULE_NOT_ENABLED', outcome='PROCEED'),
        # P0-05 Gain 2 keep + control
        _ev(10, 64000, 'FOCUS_EVAL', rev=5, sdkAllowed=True, incomingGain=2, forceDuck=False, externalPolicy=False,
            loser=_req('com.music', 10101, gain=1, loss=0, limbo=0), winner=_req('com.short', 10104, gain=2),
            action='KEEP_LOSER', reason='INCOMING_KEEP', outcome='KEEP_FALSE'),
        _ev(11, 64500, 'FOCUS_EVAL', rev=5, sdkAllowed=True, incomingGain=2, forceDuck=False, externalPolicy=False,
            loser=_req('com.other', 10103, gain=1, loss=0, limbo=0), winner=_req('com.short', 10104, gain=2),
            action='SYSTEM', reason='RULE_NOT_ENABLED', outcome='PROCEED'),
        # P0-06 Gain 3 matrix: SYSTEM, IGNORE, APP_CALLBACK + CALLBACK_INNER
        _ev(12, 65000, 'FOCUS_EVAL', rev=5, sdkAllowed=True, incomingGain=3, forceDuck=False, externalPolicy=False,
            loser=_req('com.other', 10103, gain=1, loss=0, limbo=0), winner=_req('com.nav', 10105, gain=3),
            action='SYSTEM', reason='POLICY_DEFAULT', outcome='PROCEED'),
        _ev(13, 65100, 'FOCUS_EVAL', rev=5, sdkAllowed=True, incomingGain=3, forceDuck=False, externalPolicy=False,
            loser=_req('com.music', 10101, gain=1, loss=0, limbo=0), winner=_req('com.nav', 10105, gain=3),
            action='KEEP_LOSER', reason='INCOMING_KEEP', outcome='KEEP_FALSE'),
        _ev(14, 65200, 'FOCUS_EVAL', rev=5, sdkAllowed=True, incomingGain=3, forceDuck=False, externalPolicy=False,
            loser=_req('com.cbapp', 10106, gain=1, loss=0, limbo=0), winner=_req('com.nav', 10105, gain=3),
            action='APP_CALLBACK', reason='APP_CALLBACK', outcome='CALLBACK_TICKET'),
        _ev(15, 65201, 'CALLBACK_INNER', ticketMatched=True, focusLoss=-3, forceDuck=False, loserLoss=-3, external=False, outcome='BYPASS_DUCK_FALSE'),
        _ev(16, 65300, 'CALLBACK_INNER', ticketMatched=False, focusLoss=-3, forceDuck=False, loserLoss=0, external=False, outcome='PROCEED'),
        # P0-07 Gain 4 exclusive
        _ev(17, 66000, 'FOCUS_EVAL', rev=5, sdkAllowed=True, incomingGain=4, forceDuck=False, externalPolicy=False,
            loser=_req('com.music', 10101, gain=1, loss=0, limbo=0), winner=_req('com.rec', 10107, gain=4),
            action='SYSTEM', reason='INVALID_GAIN_EXCLUSIVE', outcome='PROCEED'),
        # P0-08 Safety gates
        _ev(18, 67000, 'FOCUS_EVAL', rev=5, sdkAllowed=True, incomingGain=2, forceDuck=True, externalPolicy=False,
            loser=_req('com.music', 10101, gain=1, loss=0, limbo=0), winner=_req('com.alarm', 10108, usage=4, ct=1, gain=2),
            action='SYSTEM', reason='FORCE_DUCK', outcome='PROCEED'),
        _ev(19, 67100, 'FOCUS_EVAL', rev=5, sdkAllowed=True, incomingGain=1, forceDuck=False, externalPolicy=False,
            loser=_req('com.music', 10101, gain=1, loss=0, limbo=0), winner=_req('com.music', 10101, gain=1),
            action='SYSTEM', reason='SAME_UID', outcome='PROCEED'),
    ]

    with tempfile.TemporaryDirectory() as tmp:
        d = Path(tmp)
        (d / 'env.json').write_text(json.dumps({
            'schema': 'p0-env/v1',
            'scenario': 'P0-FULL',
            'label': '',
            'device': {'manufacturer': 'TestOEM', 'model': 'TestPhone', 'androidRelease': '16', 'sdkInt': 36, 'abilist': ['arm64-v8a']},
            'module': {'versionName': '2.0.0', 'versionCode': 20008, 'debuggable': True, 'requestedPermissions': ['android.permission.QUERY_ALL_PACKAGES']},
        }), encoding='utf-8')
        (d / 'events.jsonl').write_text('\n'.join(json.dumps(e) for e in events) + '\n', encoding='utf-8')

        rc = analyzer.main([str(d), '--strict'])
        check(rc == 0, 'strict analyzer passes healthy full-matrix session')
        report = (d / 'p0-regression-report.md').read_text(encoding='utf-8')
        for sid in ('P0-01', 'P0-02', 'P0-03', 'P0-04', 'P0-05', 'P0-06', 'P0-07', 'P0-08'):
            check(f'| **{sid}** |' in report and '`PASS`' in report.split(f'| **{sid}** |')[1].splitlines()[0],
                  f'{sid} verdict should be PASS')


def test_analyzer_catches_gaps_drops_and_oracle_violations():
    bad_events = [
        _ev(1, 1000, 'FOCUS_EVAL', rev=1, sdkAllowed=True, incomingGain=4, forceDuck=False, externalPolicy=False,
            loser=_req('com.music', 10101, gain=1, loss=0, limbo=0), winner=_req('com.rec', 10102, gain=4),
            action='KEEP_LOSER', reason='INCOMING_KEEP', outcome='KEEP_FALSE'),  # violation: gain=4 kept!
        _ev(3, 1200, 'CALLBACK_INNER', ticketMatched=False, focusLoss=-3, forceDuck=False, loserLoss=0, external=False,
            outcome='BYPASS_DUCK_FALSE'),  # violation: unpaired bypass + seq gap 1->3!
        {**_ev(4, 1300, 'DISARM', stage='FIELD_WRITE', errClass='java.lang.IllegalAccessException', rootCause='java.lang.IllegalAccessException'), 'dropped': 2},
    ]
    health = analyzer.check_stream_health(bad_events, malformed=0)
    check(not health['healthy'], 'unhealthy stream detected')
    check(len(health['seqGaps']) == 1, 'detects seq gap 1->3')
    check(health['maxDropped'] == 2, 'detects dropped > 0')
    check(len(health['disarms']) == 1, 'detects DISARM')

    violations = analyzer.verify_oracle_invariants(bad_events)
    check(len(violations) >= 2, f'detects oracle violations on gain=4 & unpaired callback, got {violations}')

    # Reboot seq reset to 1 is NOT counted as a seq gap
    reboot_events = [
        _ev(1, 5000, 'HOOK_INSTALL', ok=True, profile='API35_36', stage='INSTALLED', errClass='', rootCause=''),
        _ev(2, 6000, 'POLICY_REFRESH', trigger='INVALIDATE', status='READY', rev=1, enabled=True, exp37=False, identities=10, activeRules=1, skippedRules=0, durationMs=5, liveKept=False),
        _ev(1, 1000, 'HOOK_INSTALL', ok=True, profile='API35_36', stage='INSTALLED', errClass='', rootCause=''),
    ]
    rb_health = analyzer.check_stream_health(reboot_events, malformed=0)
    check(rb_health['rebootsDetected'] == 1 and len(rb_health['seqGaps']) == 0, 'reboot seq reset handled cleanly')


if __name__ == '__main__':
    test_collector_helpers()
    test_analyzer_healthy_full_matrix()
    test_analyzer_catches_gaps_drops_and_oracle_violations()
    print(f'PASS test_p0_tools: {checks} assertions; collector scrubbing & P0 analyzer oracle verified')
