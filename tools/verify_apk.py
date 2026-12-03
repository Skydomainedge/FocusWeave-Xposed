#!/usr/bin/env python3
"""Static APK contract checks. Does not claim ART, framework or audio validation."""
import argparse
import collections
import hashlib
import json
import struct
import sys
import zipfile
from pathlib import Path

if sys.flags.optimize:
    raise RuntimeError('APK contract verification requires Python assertions enabled')

ENTRY = 'Lio/github/skydomainedge/focusweave/hook/FocusModule;'

LEGACY_REMOVED_DESCRIPTORS = (
    'Lio/github/skydomainedge/focusweave/hook/TemporaryProbe',
    'Lio/github/skydomainedge/focusweave/hook/ProbeGuard',
)
LEGACY_REMOVED_TOKENS = (
    b'FocusWeaveProbe',
    b'probe_enabled',
    b'KEEP_COMMITTED',
    b'APP_CALLBACK_COMMITTED',
)

DEBUG_TELEMETRY_DESCRIPTORS = (
    'Lio/github/skydomainedge/focusweave/hook/FocusTelemetry',
    'Lio/github/skydomainedge/focusweave/ui/debug/',
)
DEBUG_TELEMETRY_TOKENS = (
    b'FocusWeaveP0',
    b'FW_P0_V1',
    b'FocusWeave-p0log',
    b'p0-client-snapshot/v1',
    b'collect_p0_log.py',
)
FORBIDDEN_MANIFEST_PERMISSIONS = (
    'android.permission.READ_LOGS',
    'android.permission.INTERNET',
    'android.permission.WRITE_EXTERNAL_STORAGE',
    'android.permission.READ_EXTERNAL_STORAGE',
    'android.permission.MANAGE_EXTERNAL_STORAGE',
    'android.permission.RECORD_AUDIO',
    'android.permission.MODIFY_AUDIO_SETTINGS',
)


def uleb(b, off):
    value = shift = 0
    for _ in range(5):
        c = b[off]
        off += 1
        value |= (c & 127) << shift
        if not c & 128:
            return value, off
        shift += 7
    raise ValueError('invalid ULEB')


def dex_classes(b):
    assert b[:4] == b'dex\n' and b[7] == 0, 'unsupported DEX'
    assert struct.unpack_from('<I', b, 40)[0] == 0x12345678

    def table(off):
        return struct.unpack_from('<II', b, off)

    ns, so = table(56)
    nt, to = table(64)
    np, po = table(72)
    nm, mo = table(88)
    nc, co = table(96)
    strings = []
    for i in range(ns):
        off = struct.unpack_from('<I', b, so + 4 * i)[0]
        _, off = uleb(b, off)
        end = b.index(0, off)
        # Descriptors/method names used here are ASCII; unrelated MUTF-8 may use replacement.
        strings.append(b[off:end].decode('utf-8', errors='replace'))
    types = [strings[struct.unpack_from('<I', b, to + 4 * i)[0]] for i in range(nt)]
    methods = [struct.unpack_from('<HHI', b, mo + 8 * i) for i in range(nm)]
    result = []
    for i in range(nc):
        ci, flags, superi, interfaces, source, annotations, data, values = struct.unpack_from(
            '<8I', b, co + 32 * i
        )
        ctors = []
        if data:
            counts = []
            for _ in range(4):
                v, data = uleb(b, data)
                counts.append(v)
            for _ in range(counts[0] + counts[1]):
                _, data = uleb(b, data)
                _, data = uleb(b, data)
            for count in counts[2:]:
                idx = 0
                for _ in range(count):
                    delta, data = uleb(b, data)
                    idx += delta
                    af, data = uleb(b, data)
                    _, data = uleb(b, data)
                    owner, proto, name = methods[idx]
                    if strings[name] == '<init>':
                        params = struct.unpack_from('<I', b, po + 12 * proto + 8)[0]
                        nparams = struct.unpack_from('<I', b, params)[0] if params else 0
                        ctors.append({'public': bool(af & 1), 'parameter_count': nparams})
        result.append((types[ci], types[superi] if superi != 0xffffffff else None, flags, ctors))
    return result


def verify_manifest_permissions(manifest_bytes):
    # Compiled Android binary XML stores permission names in either UTF-8 or UTF-16LE string pools.
    for perm in FORBIDDEN_MANIFEST_PERMISSIONS:
        assert perm.encode('utf-8') not in manifest_bytes, ('forbidden permission in manifest', perm)
        assert perm.encode('utf-16le') not in manifest_bytes, ('forbidden permission in manifest (utf16)', perm)
    required = 'android.permission.QUERY_ALL_PACKAGES'
    assert required.encode('utf-8') in manifest_bytes or required.encode('utf-16le') in manifest_bytes, (
        'expected QUERY_ALL_PACKAGES permission missing from compiled manifest'
    )


def verify(path, allow_debug_telemetry=False):
    p = Path(path)
    with zipfile.ZipFile(p) as z:
        names = z.namelist()
        assert len(names) == len(set(names)), 'duplicate ZIP member'
        assert z.testzip() is None, 'ZIP CRC error'
        assert not any(n.startswith('/') or '..' in Path(n).parts for n in names)
        verify_manifest_permissions(z.read('AndroidManifest.xml'))
        expected = {
            'META-INF/xposed/java_init.list': 'io.github.skydomainedge.focusweave.hook.FocusModule',
            'META-INF/xposed/scope.list': 'system',
        }
        for n, value in expected.items():
            assert z.read(n).decode().strip() == value, (n, 'mismatch')
        props = {}
        for line in z.read('META-INF/xposed/module.prop').decode().splitlines():
            if line.strip() and not line.startswith('#'):
                k, v = line.split('=', 1)
                assert k.strip() not in props
                props[k.strip()] = v.strip()
        assert props == {
            'minApiVersion': '102',
            'targetApiVersion': '102',
            'staticScope': 'true',
            'autoHotReload': 'false',
        }
        assert 'assets/xposed_init' not in names
        rows = []
        dexes = sorted(n for n in names if n.startswith('classes') and n.endswith('.dex'))
        assert dexes
        dex_blobs = [(n, z.read(n)) for n in dexes]
        for _, blob in dex_blobs:
            rows += dex_classes(blob)
        counts = collections.Counter(x[0] for x in rows)
        assert max(counts.values()) == 1, 'duplicate DEX class'
        assert not any(x[0].startswith('Lio/github/libxposed/api/') for x in rows), 'framework API bundled'
        assert not any(x[0].startswith('Lde/robv/android/xposed/') for x in rows), 'legacy API bundled'
        assert not any(x[0].startswith(LEGACY_REMOVED_DESCRIPTORS) for x in rows), 'temporary diagnostic class remains'
        for _, blob in dex_blobs:
            for token in LEGACY_REMOVED_TOKENS:
                assert token not in blob, ('temporary diagnostic string remains', token)
        for n in names:
            assert not any(token in n for token in ('TemporaryProbe', 'ProbeGuard')), 'temporary file remains'

        if allow_debug_telemetry:
            assert any(x[0] == 'Lio/github/skydomainedge/focusweave/hook/FocusTelemetry;' for x in rows), (
                'expected Debug FocusTelemetry class missing'
            )
            assert any(x[0] == 'Lio/github/skydomainedge/focusweave/ui/debug/DebugClientLog;' for x in rows), (
                'expected DebugClientLog class missing'
            )
            all_dex = b''.join(blob for _, blob in dex_blobs)
            for token in (b'FocusWeaveP0', b'FW_P0_V1', b'FocusWeave-p0log'):
                assert token in all_dex, ('expected Debug telemetry token missing', token)
            telemetry_state = 'present_debug_only'
        else:
            leaked_classes = [x[0] for x in rows if x[0].startswith(DEBUG_TELEMETRY_DESCRIPTORS)]
            assert not leaked_classes, ('debug telemetry class leaked into release APK', leaked_classes)
            for dex_name, blob in dex_blobs:
                for token in DEBUG_TELEMETRY_TOKENS:
                    assert token not in blob, ('debug telemetry string leaked into release APK', dex_name, token)
            telemetry_state = 'absent_verified'

        entries = [x for x in rows if x[0] == ENTRY]
        assert len(entries) == 1
        _, parent, flags, ctors = entries[0]
        assert parent == 'Lio/github/libxposed/api/XposedModule;'
        assert flags & 1 and not flags & 0x400
        assert any(c['public'] and c['parameter_count'] == 0 for c in ctors)
        native = sorted(n for n in names if n.startswith('lib/') and n.endswith('.so'))
        assert all(Path(n).name == 'libandroidx.graphics.path.so' for n in native), 'unexpected native component'
        return {
            'apk': p.name,
            'sha256': hashlib.sha256(p.read_bytes()).hexdigest(),
            'bytes': p.stat().st_size,
            'zip_crc': 'pass',
            'modern_metadata': 'pass',
            'entry_in_dex': 'pass',
            'public_no_arg_constructor': 'pass',
            'framework_api_not_bundled': 'pass',
            'legacy_api_not_bundled': 'pass',
            'debug_telemetry': telemetry_state,
            'dex_count': len(dexes),
            'class_count': len(rows),
            'native_ui_libraries': native,
            'runtime_audio_validation': 'not_run',
        }


def main(argv=None):
    parser = argparse.ArgumentParser(
        description='Verify FocusWeave APK static DEX/metadata/permission contracts.'
    )
    parser.add_argument(
        '--allow-debug-telemetry',
        action='store_true',
        help='Validate a Debug P0 telemetry APK instead of enforcing strict Release zero-telemetry isolation.',
    )
    parser.add_argument('apks', nargs='+', help='One or more APK paths to inspect.')
    args = parser.parse_args(argv)
    print(
        json.dumps(
            [verify(p, allow_debug_telemetry=args.allow_debug_telemetry) for p in args.apks],
            ensure_ascii=False,
            indent=2,
        )
    )


if __name__ == '__main__':
    main()
