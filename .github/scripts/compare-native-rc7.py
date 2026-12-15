#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Compare native-only diagnostic evidence; never fabricate APK provenance."""
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / '.github/scripts'))
from native_build_evidence import ABIS, FIELDS, DIGEST_FIELDS, require_reviewed_flags

BASE = ROOT / 'docs/evidence'
OUT = ROOT / 'android-app/build/generated/tangkey-native'
SECTIONS = {'.text', '.rodata', '.data', '.data.rel.ro', '.note.android.ident', '.comment'}


def digest(raw):
    return hashlib.sha256(raw).hexdigest()


def load(path, expected=None):
    raw = path.read_bytes()
    if expected is not None and digest(raw) != expected:
        raise ValueError(f'Baseline digest mismatch: {path.name}')
    return json.loads(raw)


def index(records):
    if len(records) != len(ABIS) or {r['abi'] for r in records} != set(ABIS):
        raise ValueError('Missing or duplicate ABI')
    return {r['abi']: r for r in records}


def validate(record, abi):
    target, width = ABIS[abi]
    if (set(record) != FIELDS or record['abi'] != abi or record['target'] != target
            or type(record['pointerBytes']) is not int or record['pointerBytes'] != width):
        raise ValueError('Invalid native record')
    require_reviewed_flags(record['configurationFlags'])
    if any(not isinstance(record[k], str) or not re.fullmatch(r'[0-9a-f]{64}', record[k])
           for k in DIGEST_FIELDS):
        raise ValueError('Invalid native digest')


def sections(path, raw):
    result = {}
    for line in subprocess.check_output(['readelf', '-SW', str(path)], text=True).splitlines():
        m = re.match(r'^\s*\[\s*\d+\]\s+(\S+)\s+(\S+)\s+[0-9a-fA-F]+\s+([0-9a-fA-F]+)\s+([0-9a-fA-F]+)\s', line)
        if m and m[1] in SECTIONS:
            name, kind, offset, size = m.groups()
            offset, size = int(offset, 16), int(size, 16)
            if name in result or kind == 'NOBITS' or size <= 0 or offset + size > len(raw):
                raise ValueError('Invalid ELF section')
            result[name] = {'sha256': digest(raw[offset:offset+size]), 'size': size}
    if set(result) != SECTIONS:
        raise ValueError('Missing ELF section')
    return result


def main():
    baseline = load(BASE / 'rc7-1061-native-build-evidence.json', 'a2c97b243b24828c505776e2344ed9071c27af000be90442c4c701ef8ba3b23f')
    elf_base = load(BASE / 'rc7-1061-elf-section-baseline.json', 'f1a58e1935a38a9c2212c9c71c7aa9e21a2e23d4cb2b81a416a8491dcca71398')
    if (elf_base['run'] != 49658470374 or elf_base['tree'] != '547ae5349fa9c6f147b83bd7399396575c04980e'
            or elf_base['releaseApkSha256'] != baseline['releaseApkSha256']):
        raise ValueError('Unbound section baseline')
    prior, prior_elf = index(baseline['abis']), index(elf_base['abis'])
    if {p.name for p in (OUT / 'evidence').iterdir()} != {abi + '.json' for abi in ABIS}:
        raise ValueError('Unexpected evidence inventory')
    jni = digest((ROOT / 'tang-core/native/ecmr_jni.c').read_bytes())
    rows = []
    for abi in ABIS:
        record = load(OUT / 'evidence' / (abi + '.json'))
        old, old_elf = prior[abi], prior_elf[abi]
        validate(record, abi)
        validate(old, abi)
        path = OUT / 'productJniLibs' / abi / 'libtangkey_ecmr.so'
        raw = path.read_bytes()
        if (record['jniSourceSha256'] != jni or old['jniSourceSha256'] != jni
                or digest(raw) != record['cryptoElfSha256']
                or (OUT / 'jniLibs' / abi / path.name).read_bytes() != raw
                or old_elf['elfSha256'] != old['cryptoElfSha256']):
            raise ValueError('Unbound native evidence')
        current_sections = sections(path, raw)
        if set(old_elf['sections']) != SECTIONS:
            raise ValueError('Invalid section baseline')
        fields = sorted(k for k in FIELDS if old[k] != record[k])
        changed_sections = sorted(k for k in SECTIONS if old_elf['sections'][k] != current_sections[k])
        rows.append({'abi': abi, 'changedFields': fields, 'changedSections': changed_sections,
                     'baseline': old, 'candidate': record, 'candidateSections': current_sections,
                     'buildDates': sorted({x.decode('ascii') for x in re.findall(rb'built on: [ -~]{1,100}', raw)})})
    provenance = load(OUT / 'assets/tangkey/build-info.json')
    report = {'format': 1, 'scope': 'Independent native build only, not APK qualification or constant-time proof',
              'baselineRun': 49658470374, 'baselineTree': elf_base['tree'],
              'diagnosticProvenance': provenance, 'abis': rows,
              'allRecordedFieldsAndSectionsMatch': all(not r['changedFields'] and not r['changedSections'] for r in rows)}
    print(json.dumps(report, sort_keys=True, indent=2))


if __name__ == '__main__':
    main()
