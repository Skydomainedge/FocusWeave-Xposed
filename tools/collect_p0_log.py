#!/usr/bin/env python3
"""Host-side P0 on-device telemetry collector (Python 3 stdlib only, zero third-party deps).

Captures sanitized device/module metadata, AudioFocus-only dumpsys snapshots, and structured
FocusWeaveP0 (FW_P0_V1) JSONL events via adb for offline analysis by tools/analyze_p0_session.py.
"""
import argparse
import datetime
import json
import re
import signal
import subprocess
import sys
import time
from pathlib import Path

FW_PREFIX = 'FW_P0_V1 '

# Defense-in-depth scrubbing against accidental secret/token patterns in host logs.
SECRET_PATTERNS = (
    re.compile(r'-----BEGIN (?:[A-Z0-9 ]+ )?PRIVATE KEY-----'),
    re.compile(r'\bBearer\s+[A-Za-z0-9._\-]{16,}'),
    re.compile(r'\b(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{20,}'),
    re.compile(r'\bAIza[0-9A-Za-z\-_]{20,}'),
    re.compile(r'\beyJ[A-Za-z0-9_\-]{10,}\.[A-Za-z0-9_\-]{10,}\.[A-Za-z0-9_\-]{10,}'),
)

AUDIO_FOCUS_SECTION_HEADERS = (
    'Audio Focus stack entries',
    'Audio Focus ducking',
    'Multi Audio Focus',
    'Audio Focus',
    'Focus stack',
    'Focus events',
    'Events log: focus commands',
)


def contains_secret_pattern(text: str) -> bool:
    return any(p.search(text) for p in SECRET_PATTERNS)


def scrub_text(text: str) -> str:
    cleaned = text
    for pattern in SECRET_PATTERNS:
        cleaned = pattern.sub('[REDACTED_SECRET]', cleaned)
    return cleaned


def extract_audio_focus_summary(dumpsys_text: str, max_lines: int = 400) -> str:
    """Keep only AudioFocus stack/duck/event sections from `dumpsys audio`, stripping unrelated info."""
    lines = dumpsys_text.splitlines()
    selected = []
    capturing = False
    for line in lines:
        stripped = line.strip()
        if any(stripped.startswith(hdr) for hdr in AUDIO_FOCUS_SECTION_HEADERS):
            capturing = True
            selected.append(scrub_text(line))
            continue
        if capturing:
            # Stop capturing when another top-level non-indented dumpsys section starts.
            if stripped and not line.startswith((' ', '\t')) and stripped.endswith(':'):
                if not any(stripped.startswith(hdr) for hdr in AUDIO_FOCUS_SECTION_HEADERS):
                    capturing = False
                    continue
            # Strip potential Bluetooth MAC addresses or user-facing device names if present.
            sanitized = re.sub(r'\b([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}\b', '[MAC_REDACTED]', line)
            selected.append(scrub_text(sanitized))
            if len(selected) >= max_lines:
                selected.append('... [truncated to max_lines]')
                break
    if not selected:
        return '# No Audio Focus section matched in dumpsys audio output.\n'
    return '\n'.join(selected) + '\n'


def extract_fw_event(line: str):
    """Extract and validate a single FW_P0_V1 JSON record from a logcat line, or return None."""
    idx = line.find(FW_PREFIX)
    if idx < 0:
        return None
    raw_json = line[idx + len(FW_PREFIX):].strip()
    if not raw_json or contains_secret_pattern(raw_json):
        return None
    try:
        obj = json.loads(raw_json)
    except json.JSONDecodeError:
        return None
    if not isinstance(obj, dict) or obj.get('v') != 1 or not isinstance(obj.get('event'), str):
        return None
    return obj


def parse_package_dump(dump_text: str) -> dict:
    """Parse minimal non-PII module version and permission metadata from `dumpsys package`."""
    version_name = None
    version_code = None
    debuggable = False
    perms = []
    in_requested = False

    for line in dump_text.splitlines():
        stripped = line.strip()
        if version_code is None:
            m = re.search(r'\bversionCode=(\d+)\b', stripped)
            if m:
                version_code = int(m.group(1))
        if version_name is None:
            m = re.search(r'\bversionName=([^\s]+)', stripped)
            if m:
                version_name = m.group(1)
        if 'pkgFlags=[' in stripped or 'flags=[' in stripped:
            if 'DEBUGGABLE' in stripped:
                debuggable = True
        if stripped.startswith('requested permissions:'):
            in_requested = True
            continue
        if in_requested:
            if not line.startswith(('      ', '\t')) or ':' in stripped and not stripped.startswith('android.permission.'):
                if stripped and not stripped.startswith('android.permission.'):
                    in_requested = False
                    continue
            perm = stripped.split(':', 1)[0].strip()
            if perm and '.' in perm:
                perms.append(perm)

    return {
        'package': 'io.github.skydomainedge.focusweave',
        'versionName': version_name,
        'versionCode': version_code,
        'debuggable': debuggable,
        'requestedPermissions': sorted(set(perms)),
    }


def adb_cmd(serial: str | None, *args: str) -> list[str]:
    cmd = ['adb']
    if serial:
        cmd.extend(['-s', serial])
    cmd.extend(args)
    return cmd


def adb_shell(serial: str | None, *args: str, timeout: int = 15) -> str:
    out = subprocess.check_output(
        adb_cmd(serial, 'shell', *args),
        stderr=subprocess.STDOUT,
        text=True,
        encoding='utf-8',
        errors='replace',
        timeout=timeout,
    )
    return out.strip()


def collect_env(serial: str | None, scenario: str, label: str) -> dict:
    props = {
        'manufacturer': 'ro.product.manufacturer',
        'brand': 'ro.product.brand',
        'model': 'ro.product.model',
        'device': 'ro.product.device',
        'androidRelease': 'ro.build.version.release',
        'sdkInt': 'ro.build.version.sdk',
        'securityPatch': 'ro.build.version.security_patch',
        'abilist': 'ro.product.cpu.abilist',
        'buildType': 'ro.build.type',
        'buildDisplay': 'ro.build.display.id',
    }
    device = {}
    for key, prop in props.items():
        try:
            val = adb_shell(serial, 'getprop', prop)
        except Exception:
            val = ''
        if key == 'sdkInt':
            device[key] = int(val) if val.isdigit() else None
        elif key == 'abilist':
            device[key] = [x for x in val.split(',') if x]
        else:
            device[key] = scrub_text(val)

    try:
        pkg_dump = adb_shell(serial, 'dumpsys', 'package', 'io.github.skydomainedge.focusweave', timeout=20)
        module = parse_package_dump(pkg_dump)
    except Exception:
        module = {'package': 'io.github.skydomainedge.focusweave', 'error': 'dumpsys_package_unavailable'}

    return {
        'schema': 'p0-env/v1',
        'capturedAtUtc': datetime.datetime.now(datetime.timezone.utc).strftime('%Y-%m-%dT%H:%M:%SZ'),
        'scenario': scenario,
        'label': label,
        'device': device,
        'module': module,
    }


def safe_slug(value: str) -> str:
    slug = re.sub(r'[^A-Za-z0-9._-]+', '-', value.strip()).strip('-')
    return slug or 'unknown'


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(
        description='Collect FocusWeave Debug P0 structured telemetry (FW_P0_V1) via adb.'
    )
    parser.add_argument('--scenario', default='SESSION', help='Scenario label (e.g. P0-01 .. P0-10).')
    parser.add_argument('--label', default='', help='Optional extra tag (e.g. dsp-baseline, dsp-coexist).')
    parser.add_argument('-s', '--serial', default=None, help='Target adb device serial.')
    parser.add_argument('--out-dir', default='p0-artifacts', help='Base output directory (default: p0-artifacts).')
    parser.add_argument('--duration', type=float, default=0.0, help='Auto-stop after N seconds (0 = until Ctrl+C).')
    parser.add_argument('--clear-logcat', action='store_true', help='Clear logcat buffer before capture (do NOT use for P0-01 boot logs).')
    parser.add_argument('--no-dumpsys', action='store_true', help='Skip before/after dumpsys audio focus snapshots.')
    args = parser.parse_args(argv)

    try:
        state = subprocess.check_output(adb_cmd(args.serial, 'get-state'), text=True, stderr=subprocess.STDOUT, timeout=10).strip()
        if state != 'device':
            print(f'ERROR: adb device state is {state!r}, expected "device".', file=sys.stderr)
            return 2
    except Exception as exc:
        print(f'ERROR: unable to reach adb device: {exc}', file=sys.stderr)
        return 2

    env = collect_env(args.serial, args.scenario, args.label)
    device_name = safe_slug(env['device'].get('device') or env['device'].get('model') or 'device')
    stamp = datetime.datetime.now(datetime.timezone.utc).strftime('%Y%m%dT%H%M%SZ')
    dir_parts = [stamp, device_name, safe_slug(args.scenario)]
    if args.label:
        dir_parts.append(safe_slug(args.label))
    session_dir = Path(args.out_dir) / '-'.join(dir_parts)
    session_dir.mkdir(parents=True, exist_ok=True)

    (session_dir / 'env.json').write_text(json.dumps(env, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    if env.get('module', {}).get('debuggable') is False:
        print('WARNING: Installed FocusWeave does not report DEBUGGABLE flag; Release APK emits zero FW_P0_V1 events.', file=sys.stderr)

    if not args.no_dumpsys:
        try:
            raw_before = adb_shell(args.serial, 'dumpsys', 'audio', timeout=20)
            (session_dir / 'audio_focus_before.txt').write_text(
                extract_audio_focus_summary(raw_before), encoding='utf-8'
            )
        except Exception as exc:
            (session_dir / 'audio_focus_before.txt').write_text(f'# dumpsys audio failed: {exc}\n', encoding='utf-8')

    if args.clear_logcat:
        subprocess.run(adb_cmd(args.serial, 'logcat', '-c'), check=False, timeout=10)

    logcat_cmd = adb_cmd(args.serial, 'logcat', '-v', 'monotonic', '-s', 'FocusWeaveP0:D', 'FocusWeave:I', 'FocusWeave:W')
    print(f'Collecting P0 telemetry into: {session_dir}')
    print(f'Command: {" ".join(logcat_cmd)}')
    print('Press Ctrl+C to stop capture...' if args.duration <= 0 else f'Capturing for {args.duration:.1f}s...')

    events_path = session_dir / 'events.jsonl'
    raw_log_path = session_dir / 'raw_focusweave.log'
    event_count = 0
    max_dropped = 0
    last_seq = None
    seq_gaps = 0
    stop_requested = False

    def handle_sigint(_sig, _frame):
        nonlocal stop_requested
        stop_requested = True

    old_handler = signal.signal(signal.SIGINT, handle_sigint)
    proc = subprocess.Popen(
        logcat_cmd,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        encoding='utf-8',
        errors='replace',
    )
    deadline = time.monotonic() + args.duration if args.duration > 0 else None

    try:
        with events_path.open('w', encoding='utf-8', newline='\n') as ev_out, raw_log_path.open(
            'w', encoding='utf-8', newline='\n'
        ) as raw_out:
            assert proc.stdout is not None
            while not stop_requested:
                if deadline is not None and time.monotonic() >= deadline:
                    break
                line = proc.stdout.readline()
                if not line:
                    if proc.poll() is not None:
                        break
                    continue
                if contains_secret_pattern(line):
                    raw_out.write('[REDACTED_LINE_SECRET_PATTERN]\n')
                    continue
                ev = extract_fw_event(line)
                if ev is not None:
                    ev_out.write(json.dumps(ev, ensure_ascii=False, separators=(',', ':')) + '\n')
                    ev_out.flush()
                    event_count += 1
                    seq = ev.get('seq')
                    dropped = ev.get('dropped', 0)
                    if isinstance(dropped, int) and dropped > max_dropped:
                        max_dropped = dropped
                    if isinstance(seq, int):
                        if last_seq is not None and seq > last_seq + 1:
                            seq_gaps += seq - last_seq - 1
                        last_seq = seq
                elif 'FocusWeave' in line:
                    raw_out.write(scrub_text(line))
                    raw_out.flush()
    finally:
        signal.signal(signal.SIGINT, old_handler)
        if proc.poll() is None:
            proc.terminate()
            try:
                proc.wait(timeout=3)
            except subprocess.TimeoutExpired:
                proc.kill()

    if not args.no_dumpsys:
        try:
            raw_after = adb_shell(args.serial, 'dumpsys', 'audio', timeout=20)
            (session_dir / 'audio_focus_after.txt').write_text(
                extract_audio_focus_summary(raw_after), encoding='utf-8'
            )
        except Exception as exc:
            (session_dir / 'audio_focus_after.txt').write_text(f'# dumpsys audio failed: {exc}\n', encoding='utf-8')

    print(f'Capture finished: events={event_count}, max_dropped={max_dropped}, seq_gaps={seq_gaps}')
    print(f'Next step: python3 tools/analyze_p0_session.py "{session_dir}"')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
