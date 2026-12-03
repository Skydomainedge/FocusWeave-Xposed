#!/usr/bin/env python3
"""Offline P0 telemetry analyzer and reference policy oracle (Python 3 stdlib only).

Reads a session directory created by tools/collect_p0_log.py (or a raw events.jsonl / logcat file),
verifies stream continuity (seq gaps, dropped==0), cross-checks every FOCUS_EVAL and CALLBACK_INNER
event against FocusPolicy safety invariants, and outputs a Markdown P0-01..P0-10 verdict report
designed for direct review by maintainers and AI Agents.
"""
import argparse
import collections
import json
import sys
from pathlib import Path

FW_PREFIX = 'FW_P0_V1 '
EXPECTED_BACKOFF_DELAYS = {1000, 2000, 4000, 8000, 16000}


def load_session(target: Path) -> tuple[dict | None, list[dict], int]:
    """Load (env, events, malformed_lines) from a session directory or jsonl/logcat file."""
    env = None
    if target.is_dir():
        env_path = target / 'env.json'
        if env_path.is_file():
            env = json.loads(env_path.read_text(encoding='utf-8'))
        events_path = target / 'events.jsonl'
        if not events_path.is_file():
            raise FileNotFoundError(f'Missing events.jsonl in session directory: {target}')
    else:
        events_path = target

    events = []
    malformed = 0
    for raw_line in events_path.read_text(encoding='utf-8', errors='replace').splitlines():
        line = raw_line.strip()
        if not line:
            continue
        if FW_PREFIX in line:
            line = line[line.index(FW_PREFIX) + len(FW_PREFIX):].strip()
        if not line.startswith('{'):
            continue
        try:
            obj = json.loads(line)
        except json.JSONDecodeError:
            malformed += 1
            continue
        if not isinstance(obj, dict) or obj.get('v') != 1 or not isinstance(obj.get('event'), str):
            malformed += 1
            continue
        events.append(obj)
    return env, events, malformed


def check_stream_health(events: list[dict], malformed: int) -> dict:
    seq_gaps = []
    reboots = 0
    max_dropped = 0
    prev_seq = None
    prev_mono = None
    for idx, ev in enumerate(events):
        seq = ev.get('seq')
        mono = ev.get('monoMs')
        dropped = ev.get('dropped', 0)
        if isinstance(dropped, int) and dropped > max_dropped:
            max_dropped = dropped
        if isinstance(seq, int):
            if prev_seq is not None:
                if seq == 1 and (prev_seq > 1 or (isinstance(mono, int) and isinstance(prev_mono, int) and mono < prev_mono)):
                    reboots += 1
                elif seq != prev_seq + 1:
                    seq_gaps.append({'index': idx, 'prevSeq': prev_seq, 'seq': seq})
            prev_seq = seq
        if isinstance(mono, int):
            prev_mono = mono
    disarms = [ev for ev in events if ev.get('event') == 'DISARM']
    return {
        'totalEvents': len(events),
        'malformedLines': malformed,
        'maxDropped': max_dropped,
        'seqGaps': seq_gaps,
        'rebootsDetected': reboots,
        'disarms': disarms,
        'healthy': malformed == 0 and max_dropped == 0 and len(seq_gaps) == 0 and len(disarms) == 0,
    }


def _valid_uid(uid: int) -> bool:
    return isinstance(uid, int) and uid >= 0 and 10000 <= (uid % 100000) <= 19999


def _media_usage(usage: int) -> bool:
    return usage in (1, 14)


def _safe_request(req: dict | None) -> bool:
    if not isinstance(req, dict):
        return False
    uid = req.get('uid', -1)
    gain = req.get('gain', 0)
    flags = req.get('flags', 0)
    a_flags = req.get('aFlags', 0)
    ct = req.get('ct', -1)
    return (
        _valid_uid(uid)
        and 1 <= gain <= 3
        and (flags & ~3) == 0
        and a_flags == 0
        and 0 <= ct <= 4
        and ct != 1
    )


def verify_oracle_invariants(events: list[dict]) -> list[dict]:
    """Cross-check every FOCUS_EVAL and CALLBACK_INNER against FocusPolicy safety invariants."""
    violations = []
    for idx, ev in enumerate(events):
        etype = ev.get('event')
        if etype == 'FOCUS_EVAL':
            seq = ev.get('seq')
            outcome = ev.get('outcome')
            action = ev.get('action')
            reason = ev.get('reason')
            sdk_allowed = bool(ev.get('sdkAllowed'))
            gain = ev.get('incomingGain')
            force_duck = bool(ev.get('forceDuck'))
            external = bool(ev.get('externalPolicy'))
            loser = ev.get('loser') if isinstance(ev.get('loser'), dict) else None
            winner = ev.get('winner') if isinstance(ev.get('winner'), dict) else None

            def add(msg: str):
                violations.append({'index': idx, 'seq': seq, 'event': etype, 'message': msg})

            # Outcome consistency with action & outer gates (sdkAllowed, loss==0, limbo==0)
            loss = loser.get('loss', 0) if loser else 0
            limbo = loser.get('limbo', 0) if loser else 0
            if (not sdk_allowed or loss != 0 or limbo != 0) and outcome != 'PROCEED':
                add(f'outer gate violated: sdkAllowed={sdk_allowed} loss={loss} limbo={limbo} produced outcome={outcome}')
            if action == 'SYSTEM' and outcome != 'PROCEED':
                add(f'Action.SYSTEM produced non-PROCEED outcome={outcome}')
            if action == 'APP_CALLBACK' and outcome == 'KEEP_FALSE':
                add('Action.APP_CALLBACK must never return KEEP_FALSE')

            # Safety gates must NEVER yield non-SYSTEM / non-PROCEED
            if force_duck and (action != 'SYSTEM' or outcome != 'PROCEED'):
                add(f'forceDuck=true must force SYSTEM/PROCEED, got {action}/{outcome}')
            if external and (action != 'SYSTEM' or outcome != 'PROCEED'):
                add(f'externalPolicy=true must force SYSTEM/PROCEED, got {action}/{outcome}')
            if gain == 4 or (loser and loser.get('gain') == 4) or (winner and winner.get('gain') == 4):
                if action != 'SYSTEM' or outcome != 'PROCEED':
                    add(f'gain=4 exclusive must force SYSTEM/PROCEED, got {action}/{reason}/{outcome}')
                if reason not in ('DISABLED_EMPTY', 'IDENTITY_UNKNOWN', 'FORCE_DUCK', 'EXTERNAL_POLICY', 'INVALID_GAIN_EXCLUSIVE'):
                    add(f'gain=4 unexpected reason={reason}')
            if loser and winner:
                l_uid, w_uid = loser.get('uid'), winner.get('uid')
                if isinstance(l_uid, int) and isinstance(w_uid, int):
                    if l_uid == w_uid and (action != 'SYSTEM' or outcome != 'PROCEED'):
                        add(f'same UID ({l_uid}) must force SYSTEM/PROCEED, got {action}/{outcome}')
                    if l_uid // 100000 != w_uid // 100000 and (action != 'SYSTEM' or outcome != 'PROCEED'):
                        add(f'cross-user ({l_uid} vs {w_uid}) must force SYSTEM/PROCEED, got {action}/{outcome}')
                if (
                    not _safe_request(loser)
                    or not _safe_request(winner)
                    or not _media_usage(loser.get('usage', -1))
                    or not (_media_usage(winner.get('usage', -1)) or winner.get('usage') == 5)
                ):
                    if action != 'SYSTEM' or outcome != 'PROCEED':
                        add(f'unsafe usage/contentType/flags must force SYSTEM/PROCEED, got {action}/{reason}/{outcome}')

        elif etype == 'CALLBACK_INNER':
            seq = ev.get('seq')
            matched = bool(ev.get('ticketMatched'))
            outcome = ev.get('outcome')
            focus_loss = ev.get('focusLoss')
            force_duck = bool(ev.get('forceDuck'))
            external = bool(ev.get('external'))
            if not matched and outcome != 'PROCEED':
                violations.append({
                    'index': idx,
                    'seq': seq,
                    'event': etype,
                    'message': f'unpaired CALLBACK_INNER (ticketMatched=false) produced {outcome}',
                })
            if outcome == 'BYPASS_DUCK_FALSE' and (focus_loss != -3 or force_duck or external):
                violations.append({
                    'index': idx,
                    'seq': seq,
                    'event': etype,
                    'message': f'invalid BYPASS_DUCK_FALSE: focusLoss={focus_loss}, forceDuck={force_duck}, external={external}',
                })
    return violations


def evaluate_scenarios(events: list[dict], env: dict | None, health: dict, violations: list[dict]) -> list[dict]:
    by_type = collections.defaultdict(list)
    for ev in events:
        by_type[ev['event']].append(ev)

    installs = by_type['HOOK_INSTALL']
    boots = by_type['BOOT_READINESS']
    refreshes = by_type['POLICY_REFRESH']
    isolated = by_type['RULE_ISOLATED']
    evals = by_type['FOCUS_EVAL']
    callbacks = by_type['CALLBACK_INNER']

    results = []

    # P0-01: Cold boot & RECEIVER backoff recovery
    if installs or boots:
        ok_install = any(e.get('ok') is True for e in installs)
        bad_install = [e for e in installs if e.get('ok') is False]
        not_ready = [e for e in boots if e.get('ready') is False]
        ready_after = any(e.get('ready') is True for e in boots)
        ready_refresh = any(e.get('status') == 'READY' for e in refreshes)
        prefs_dropped = any(e.get('prefsKept') is False for e in not_ready)
        bad_delays = [e.get('delayMs') for e in not_ready if e.get('delayMs', 0) not in (0, *EXPECTED_BACKOFF_DELAYS)]
        if bad_install or prefs_dropped or bad_delays or (not_ready and not (ready_after or ready_refresh)):
            status = 'FAIL'
            detail = (
                f'install_fail={len(bad_install)}, not_ready={len(not_ready)}, '
                f'prefs_dropped={prefs_dropped}, bad_delays={bad_delays}, recovered={ready_after or ready_refresh}'
            )
        elif ok_install or ready_after:
            status = 'PASS'
            delays = [e.get('delayMs') for e in not_ready]
            detail = f'install_ok={ok_install}, boot_retries={len(not_ready)} (delays={delays}), ready_refresh={ready_refresh}'
        else:
            status = 'NOT_OBSERVED'
            detail = 'No HOOK_INSTALL or BOOT_READINESS recovery captured'
    else:
        status = 'NOT_OBSERVED'
        detail = 'No HOOK_INSTALL or BOOT_READINESS events in this session'
    results.append({'id': 'P0-01', 'name': 'Cold boot & RECEIVER backoff recovery', 'status': status, 'detail': detail})

    # P0-02: 30s periodic refresh zero flicker
    periodic = [e for e in refreshes if e.get('trigger') == 'PERIODIC']
    if len(periodic) >= 2:
        all_ready_kept = all(e.get('status') == 'READY' and e.get('liveKept') is True for e in periodic)
        flicker_evals = [
            e for e in evals if e.get('reason') == 'DISABLED_EMPTY' and e.get('rev', -1) > 0
        ]
        if all_ready_kept and not flicker_evals:
            status = 'PASS'
            detail = f'{len(periodic)} PERIODIC refreshes all READY with liveKept=true, 0 flicker evals'
        else:
            status = 'FAIL'
            detail = f'periodic={len(periodic)}, all_ready_kept={all_ready_kept}, flicker_evals={len(flicker_evals)}'
    else:
        status = 'NOT_OBSERVED'
        detail = f'Observed {len(periodic)} PERIODIC refreshes (need >= 2 for P0-02)'
    results.append({'id': 'P0-02', 'name': '30s periodic refresh zero flicker', 'status': status, 'detail': detail})

    # P0-03: Single rule isolation
    partial_refreshes = [
        e for e in refreshes if e.get('status') == 'READY' and e.get('skippedRules', 0) >= 1 and e.get('activeRules', 0) >= 1
    ]
    if isolated or partial_refreshes:
        kept_other = any(e.get('outcome') in ('KEEP_FALSE', 'CALLBACK_TICKET') for e in evals)
        if partial_refreshes and kept_other:
            status = 'PASS'
            detail = f'RULE_ISOLATED={len(isolated)}, partial READY refreshes={len(partial_refreshes)}, other rule kept working'
        elif partial_refreshes:
            status = 'MANUAL_CHECK_NEEDED'
            detail = f'RULE_ISOLATED={len(isolated)}, partial READY refreshes={len(partial_refreshes)}; trigger valid rule B to complete P0-03'
        else:
            status = 'FAIL'
            detail = f'RULE_ISOLATED={len(isolated)} without READY partial refresh'
    else:
        status = 'NOT_OBSERVED'
        detail = 'No RULE_ISOLATED or partial-skip READY refresh in this session'
    results.append({'id': 'P0-03', 'name': 'Single rule failure isolation', 'status': status, 'detail': detail})

    # P0-04: Gain 1 (permanent loss + polite)
    g1 = [e for e in evals if e.get('incomingGain') == 1]
    if g1:
        g1_keep = [e for e in g1 if e.get('outcome') == 'KEEP_FALSE' and e.get('reason') in ('INCOMING_KEEP', 'OUTGOING_KEEP')]
        g1_ctrl = [e for e in g1 if e.get('outcome') == 'PROCEED']
        g1_bad = [v for v in violations if events[v['index']].get('incomingGain') == 1]
        if g1_bad:
            status = 'FAIL'
            detail = f'{len(g1_bad)} oracle violations on gain=1'
        elif g1_keep and g1_ctrl:
            status = 'PASS'
            detail = f'gain=1 total={len(g1)}, KEEP_FALSE={len(g1_keep)}, control PROCEED={len(g1_ctrl)}'
        else:
            status = 'MANUAL_CHECK_NEEDED'
            detail = f'gain=1 total={len(g1)}, KEEP_FALSE={len(g1_keep)}, control PROCEED={len(g1_ctrl)} (need both keep & control)'
    else:
        status = 'NOT_OBSERVED'
        detail = 'No incomingGain=1 FOCUS_EVAL events'
    results.append({'id': 'P0-04', 'name': 'Gain 1 permanent loss & polite', 'status': status, 'detail': detail})

    # P0-05: Gain 2 (transient)
    g2 = [e for e in evals if e.get('incomingGain') == 2]
    if g2:
        g2_keep = [e for e in g2 if e.get('outcome') == 'KEEP_FALSE']
        g2_ctrl = [e for e in g2 if e.get('outcome') == 'PROCEED']
        g2_bad = [v for v in violations if events[v['index']].get('incomingGain') == 2]
        if g2_bad:
            status = 'FAIL'
            detail = f'{len(g2_bad)} oracle violations on gain=2'
        elif g2_keep and g2_ctrl:
            status = 'PASS'
            detail = f'gain=2 total={len(g2)}, KEEP_FALSE={len(g2_keep)}, control PROCEED={len(g2_ctrl)}'
        else:
            status = 'MANUAL_CHECK_NEEDED'
            detail = f'gain=2 total={len(g2)}, KEEP_FALSE={len(g2_keep)}, PROCEED={len(g2_ctrl)}'
    else:
        status = 'NOT_OBSERVED'
        detail = 'No incomingGain=2 FOCUS_EVAL events'
    results.append({'id': 'P0-05', 'name': 'Gain 2 transient focus loss', 'status': status, 'detail': detail})

    # P0-06: Gain 3 duck matrix (SYSTEM / IGNORE / APP_CALLBACK)
    g3 = [e for e in evals if e.get('incomingGain') == 3]
    if g3 or callbacks:
        g3_sys = [e for e in g3 if e.get('action') == 'SYSTEM' and e.get('outcome') == 'PROCEED']
        g3_ign = [e for e in g3 if e.get('outcome') == 'KEEP_FALSE']
        g3_cb_outer = [e for e in g3 if e.get('outcome') == 'CALLBACK_TICKET']
        cb_bypass = [e for e in callbacks if e.get('ticketMatched') is True and e.get('outcome') == 'BYPASS_DUCK_FALSE']
        cb_unpaired_bad = [e for e in callbacks if e.get('ticketMatched') is False and e.get('outcome') != 'PROCEED']
        if cb_unpaired_bad or any(v['event'] == 'CALLBACK_INNER' for v in violations):
            status = 'FAIL'
            detail = f'CALLBACK_INNER invariant violation (unpaired_bad={len(cb_unpaired_bad)})'
        elif g3_sys and g3_ign and g3_cb_outer and cb_bypass:
            status = 'PASS'
            detail = f'SYSTEM={len(g3_sys)}, IGNORE={len(g3_ign)}, CALLBACK_TICKET={len(g3_cb_outer)}, BYPASS_DUCK_FALSE={len(cb_bypass)}'
        else:
            status = 'MANUAL_CHECK_NEEDED'
            detail = f'Partial gain=3 matrix: SYSTEM={len(g3_sys)}, IGNORE={len(g3_ign)}, CALLBACK_TICKET={len(g3_cb_outer)}, BYPASS_DUCK_FALSE={len(cb_bypass)}'
    else:
        status = 'NOT_OBSERVED'
        detail = 'No incomingGain=3 or CALLBACK_INNER events'
    results.append({'id': 'P0-06', 'name': 'Gain 3 duck matrix (SYSTEM/IGNORE/APP_CALLBACK)', 'status': status, 'detail': detail})

    # P0-07: Gain 4 exclusive passthrough
    g4 = [
        e for e in evals
        if e.get('incomingGain') == 4
        or (isinstance(e.get('loser'), dict) and e['loser'].get('gain') == 4)
        or (isinstance(e.get('winner'), dict) and e['winner'].get('gain') == 4)
    ]
    if g4:
        g4_ok = all(e.get('action') == 'SYSTEM' and e.get('outcome') == 'PROCEED' for e in g4)
        g4_exact = any(e.get('reason') == 'INVALID_GAIN_EXCLUSIVE' for e in g4)
        if not g4_ok:
            status = 'FAIL'
            detail = f'gain=4 was NOT passed through to SYSTEM/PROCEED ({len(g4)} events)'
        elif g4_exact:
            status = 'PASS'
            detail = f'All {len(g4)} gain=4 events passed through (INVALID_GAIN_EXCLUSIVE verified)'
        else:
            status = 'MANUAL_CHECK_NEEDED'
            detail = f'All {len(g4)} gain=4 events PROCEED via earlier gate; test with enabled rule for INVALID_GAIN_EXCLUSIVE'
    else:
        status = 'NOT_OBSERVED'
        detail = 'No gain=4 FOCUS_EVAL events'
    results.append({'id': 'P0-07', 'name': 'Gain 4 exclusive passthrough', 'status': status, 'detail': detail})

    # P0-08: Safety gates
    safety_reasons = {'FORCE_DUCK', 'EXTERNAL_POLICY', 'UNSAFE_SPEECH_USAGE_FLAGS', 'SAME_UID', 'CROSS_USER'}
    safety_events = [e for e in evals if e.get('reason') in safety_reasons]
    if safety_events:
        counts = collections.Counter(e['reason'] for e in safety_events)
        all_proceed = all(e.get('action') == 'SYSTEM' and e.get('outcome') == 'PROCEED' for e in safety_events)
        status = 'PASS' if all_proceed else 'FAIL'
        detail = 'Safety gate hits (all PROCEED=' + str(all_proceed) + '): ' + ', '.join(
            f'{k}={v}' for k, v in sorted(counts.items())
        )
    else:
        status = 'NOT_OBSERVED'
        detail = 'No safety-gate FOCUS_EVAL hits (speech/alarm/nav/call/forceDuck/sameUid)'
    results.append({'id': 'P0-08', 'name': 'Safety gates (call/alarm/nav/speech/forceDuck/sameUid)', 'status': status, 'detail': detail})

    # P0-09: Android 15-16 FGS eligibility
    sdk = (env or {}).get('device', {}).get('sdkInt') or (events[0].get('sdk') if events else None)
    if sdk in (35, 36):
        status = 'MANUAL_CHECK_NEEDED' if (env or {}).get('scenario') == 'P0-09' else 'NOT_OBSERVED'
        detail = f'SDK {sdk} detected; verify background targetSdk>=35 denial in audio_focus_*.txt (module never hooks requestAudioFocus)'
    else:
        status = 'NOT_OBSERVED'
        detail = f'Session SDK={sdk} (P0-09 targets API 35-36)'
    results.append({'id': 'P0-09', 'name': 'Android 15-16 background FGS eligibility', 'status': status, 'detail': detail})

    # P0-10: DSP coexistence 4-group comparison
    scenario = (env or {}).get('scenario', '')
    label = (env or {}).get('label', '')
    if scenario == 'P0-10' or 'dsp' in label.lower():
        status = 'FAIL' if health['disarms'] else 'MANUAL_CHECK_NEEDED'
        detail = f'label={label or "none"}, disarms={len(health["disarms"])}; combine 4-group runs & audible check for final sign-off'
    else:
        status = 'NOT_OBSERVED'
        detail = 'Run collect_p0_log.py --scenario P0-10 --label <baseline|fw-only|dsp-only|coexist>'
    results.append({'id': 'P0-10', 'name': 'DSP coexistence 4-group matrix', 'status': status, 'detail': detail})

    return results


def render_markdown(target: Path, env: dict | None, health: dict, violations: list[dict], scenarios: list[dict], events: list[dict]) -> str:
    counts = collections.Counter(e['event'] for e in events)
    lines = [
        '# FocusWeave P0 On-Device Telemetry Regression Report',
        '',
        f'- **Source**: `{target}`',
    ]
    if env:
        dev = env.get('device', {})
        mod = env.get('module', {})
        lines.append(
            f'- **Device**: `{dev.get("manufacturer", "")} {dev.get("model", "")}` '
            f'(Android `{dev.get("androidRelease", "")}` / API `{dev.get("sdkInt", "")}`, ABIs `{",".join(dev.get("abilist", []))}`)'
        )
        lines.append(
            f'- **Module**: `versionName={mod.get("versionName")}`, `versionCode={mod.get("versionCode")}`, '
            f'`debuggable={mod.get("debuggable")}`, `perms={mod.get("requestedPermissions")}`'
        )
        lines.append(f'- **Scenario / Label**: `{env.get("scenario", "")}` / `{env.get("label", "")}`')
    lines.extend([
        '',
        '## 1. Stream Health & Oracle Integrity',
        '',
        '| Metric | Value | Status |',
        '| --- | --- | --- |',
        f'| Total `FW_P0_V1` events | {health["totalEvents"]} | {"OK" if health["totalEvents"] > 0 else "EMPTY"} |',
        f'| Malformed JSONL lines | {health["malformedLines"]} | {"PASS" if health["malformedLines"] == 0 else "FAIL"} |',
        f'| Max queue `dropped` | {health["maxDropped"]} | {"PASS" if health["maxDropped"] == 0 else "FAIL"} |',
        f'| Sequence gaps (`seq`) | {len(health["seqGaps"])} (reboots={health["rebootsDetected"]}) | {"PASS" if not health["seqGaps"] else "FAIL"} |',
        f'| Runtime `DISARM` events | {len(health["disarms"])} | {"PASS" if not health["disarms"] else "FAIL"} |',
        f'| Policy oracle violations | {len(violations)} | {"PASS" if not violations else "FAIL"} |',
        '',
        '### Event Breakdown',
        '',
        ', '.join(f'`{k}`={v}' for k, v in sorted(counts.items())) if counts else '_No events recorded._',
        '',
        '## 2. P0-01 ~ P0-10 Scenario Matrix',
        '',
        '| ID | Scenario | Verdict | Evidence Summary |',
        '| --- | --- | --- | --- |',
    ])
    for row in scenarios:
        lines.append(f'| **{row["id"]}** | {row["name"]} | `{row["status"]}` | {row["detail"]} |')

    if violations:
        lines.extend(['', '## 3. Critical Oracle Violations', ''])
        for v in violations[:50]:
            lines.append(f'- `[seq={v["seq"]} idx={v["index"]} {v["event"]}]` {v["message"]}')
    if health['disarms']:
        lines.extend(['', '## 4. Runtime DISARM Events', ''])
        for d in health['disarms']:
            lines.append(
                f'- `monoMs={d.get("monoMs")}` `stage={d.get("stage")}` `errClass={d.get("errClass")}` `rootCause={d.get("rootCause")}`'
            )
    if health['seqGaps']:
        lines.extend(['', '## 5. Sequence Gaps', ''])
        for g in health['seqGaps'][:20]:
            lines.append(f'- index `{g["index"]}`: `seq` jumped from `{g["prevSeq"]}` to `{g["seq"]}`')
    lines.append('')
    return '\n'.join(lines)


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(
        description='Analyze FocusWeave Debug P0 telemetry session and emit Markdown/JSON verdicts.'
    )
    parser.add_argument('target', help='Session directory (containing events.jsonl) or direct JSONL/logcat file.')
    parser.add_argument('--out', default=None, help='Write Markdown report to this path (default: stdout or <dir>/p0-regression-report.md).')
    parser.add_argument('--json-out', default=None, help='Optional structured JSON summary output path.')
    parser.add_argument('--strict', action='store_true', help='Exit non-zero if stream is unhealthy, any oracle violation occurs, or any scenario is FAIL.')
    args = parser.parse_args(argv)

    target = Path(args.target)
    env, events, malformed = load_session(target)
    health = check_stream_health(events, malformed)
    violations = verify_oracle_invariants(events)
    scenarios = evaluate_scenarios(events, env, health, violations)
    report_md = render_markdown(target, env, health, violations, scenarios, events)

    out_path = Path(args.out) if args.out else (target / 'p0-regression-report.md' if target.is_dir() else None)
    if out_path is not None:
        out_path.write_text(report_md, encoding='utf-8')
        print(f'Wrote report: {out_path}')
    else:
        print(report_md)

    if args.json_out:
        summary = {
            'schema': 'p0-analysis/v1',
            'env': env,
            'health': health,
            'violations': violations,
            'scenarios': scenarios,
        }
        Path(args.json_out).write_text(json.dumps(summary, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')

    has_fail = (not health['healthy']) or bool(violations) or any(s['status'] == 'FAIL' for s in scenarios)
    if args.strict and has_fail:
        return 1
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
