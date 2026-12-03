#!/usr/bin/env python3
"""Static APK contract checks. Does not claim ART, framework or audio validation."""
import collections
import hashlib
import json
import struct
import sys

if sys.flags.optimize:
    raise RuntimeError('APK contract verification requires Python assertions enabled')
import zipfile
from pathlib import Path

ENTRY = 'Lio/github/focusweave/hook/FocusModule;'

def uleb(b, off):
    value = shift = 0
    for _ in range(5):
        c = b[off]; off += 1
        value |= (c & 127) << shift
        if not c & 128:
            return value, off
        shift += 7
    raise ValueError('invalid ULEB')

def dex_classes(b):
    assert b[:4] == b'dex\n' and b[7] == 0, 'unsupported DEX'
    assert struct.unpack_from('<I', b, 40)[0] == 0x12345678
    def table(off): return struct.unpack_from('<II', b, off)
    ns, so = table(56); nt, to = table(64); np, po = table(72)
    nm, mo = table(88); nc, co = table(96)
    strings = []
    for i in range(ns):
        off = struct.unpack_from('<I', b, so + 4*i)[0]
        _, off = uleb(b, off)
        end = b.index(0, off)
        # Descriptors/method names used here are ASCII; unrelated MUTF-8 may use replacement.
        strings.append(b[off:end].decode('utf-8', errors='replace'))
    types = [strings[struct.unpack_from('<I', b, to+4*i)[0]] for i in range(nt)]
    methods = [struct.unpack_from('<HHI', b, mo+8*i) for i in range(nm)]
    result = []
    for i in range(nc):
        ci, flags, superi, interfaces, source, annotations, data, values = struct.unpack_from('<8I', b, co+32*i)
        ctors = []
        if data:
            counts = []
            for _ in range(4):
                v, data = uleb(b, data); counts.append(v)
            for _ in range(counts[0]+counts[1]):
                _, data = uleb(b, data); _, data = uleb(b, data)
            for count in counts[2:]:
                idx = 0
                for _ in range(count):
                    delta, data = uleb(b, data); idx += delta
                    af, data = uleb(b, data); _, data = uleb(b, data)
                    owner, proto, name = methods[idx]
                    if strings[name] == '<init>':
                        params = struct.unpack_from('<I', b, po+12*proto+8)[0]
                        nparams = struct.unpack_from('<I', b, params)[0] if params else 0
                        ctors.append({'public': bool(af & 1), 'parameter_count': nparams})
        result.append((types[ci], types[superi] if superi != 0xffffffff else None, flags, ctors))
    return result

def verify(path):
    p = Path(path)
    with zipfile.ZipFile(p) as z:
        names = z.namelist()
        assert len(names) == len(set(names)), 'duplicate ZIP member'
        assert z.testzip() is None, 'ZIP CRC error'
        assert not any(n.startswith('/') or '..' in Path(n).parts for n in names)
        expected = {
            'META-INF/xposed/java_init.list': 'io.github.focusweave.hook.FocusModule',
            'META-INF/xposed/scope.list': 'system',
        }
        for n, value in expected.items():
            assert z.read(n).decode().strip() == value, (n, 'mismatch')
        props = {}
        for line in z.read('META-INF/xposed/module.prop').decode().splitlines():
            if line.strip() and not line.startswith('#'):
                k,v = line.split('=',1); assert k.strip() not in props; props[k.strip()] = v.strip()
        assert props == {'minApiVersion':'102','targetApiVersion':'102','staticScope':'true','autoHotReload':'false'}
        assert 'assets/xposed_init' not in names
        rows = []
        dexes = sorted(n for n in names if n.startswith('classes') and n.endswith('.dex'))
        assert dexes
        for n in dexes: rows += dex_classes(z.read(n))
        counts = collections.Counter(x[0] for x in rows)
        assert max(counts.values()) == 1, 'duplicate DEX class'
        assert not any(x[0].startswith('Lio/github/libxposed/api/') for x in rows), 'framework API bundled'
        assert not any(x[0].startswith('Lde/robv/android/xposed/') for x in rows), 'legacy API bundled'
        removed_descriptors = ('Lio/github/focusweave/hook/TemporaryProbe', 'Lio/github/focusweave/hook/ProbeGuard')
        assert not any(x[0].startswith(removed_descriptors) for x in rows), 'temporary diagnostic class remains'
        for n in dexes:
            for token in (b'FocusWeaveProbe', b'probe_enabled', b'KEEP_COMMITTED', b'APP_CALLBACK_COMMITTED'):
                assert token not in z.read(n), ('temporary diagnostic string remains', token)
        for n in names:
            assert not any(token in n for token in ('TemporaryProbe', 'ProbeGuard')), 'temporary file remains'
        entries = [x for x in rows if x[0] == ENTRY]
        assert len(entries) == 1
        _, parent, flags, ctors = entries[0]
        assert parent == 'Lio/github/libxposed/api/XposedModule;'
        assert flags & 1 and not flags & 0x400
        assert any(c['public'] and c['parameter_count'] == 0 for c in ctors)
        native = sorted(n for n in names if n.startswith('lib/') and n.endswith('.so'))
        assert all(Path(n).name == 'libandroidx.graphics.path.so' for n in native), 'unexpected native component'
        return {'apk':p.name, 'sha256':hashlib.sha256(p.read_bytes()).hexdigest(), 'bytes':p.stat().st_size,
            'zip_crc':'pass','modern_metadata':'pass','entry_in_dex':'pass','public_no_arg_constructor':'pass',
            'framework_api_not_bundled':'pass','legacy_api_not_bundled':'pass','dex_count':len(dexes),
            'class_count':len(rows),'native_ui_libraries':native,
            'runtime_audio_validation':'not_run'}

if __name__ == '__main__':
    print(json.dumps([verify(p) for p in sys.argv[1:]], ensure_ascii=False, indent=2))
