"""Inspect and verify the optional SAO Core bridge in an immutable SAODG release."""
from __future__ import annotations
import argparse
import hashlib
import json
from pathlib import Path
import re
import zipfile

BASE = 'cn/saodg/integration/sao/'


def inspect_bridge(archive):
    names = set(archive.namelist())
    required = {BASE + 'SaoCoreApiBridge.class', BASE + 'SaoCoreApiBridge$CoreRuntime.class'}
    if not required <= names:
        raise ValueError('Missing SAO Core API bridge classes')
    if 'saodg.sao.mixins.json' in names or any(name.startswith(BASE + 'mixin/') for name in names):
        raise ValueError('Retired cross-SAO Mixin content entered the JAR')
    return {'schema': 2, 'saoCore': {'mod_id': 'sao_core', 'optional': True, 'runtime_verified': False}}


def verify(jar, report, expected_source=None, allow_dirty=False, expected_digest=None):
    if not re.fullmatch(r'[0-9a-f]{40}', report.get('source_commit', '')):
        raise ValueError('Missing immutable source commit')
    if not allow_dirty and report.get('source_dirty') is not False:
        raise ValueError('Uncommitted source cannot satisfy a release deployment contract')
    if expected_source and report['source_commit'] != expected_source:
        raise ValueError('Source commit mismatch')
    if expected_digest and report.get('sha256') != expected_digest:
        raise ValueError('Pinned artifact digest mismatch')
    if report.get('minecraft') != '1.20.1' or report.get('neoforge') != '47.1.106':
        raise ValueError('Unsupported SAODG loader target')
    if report.get('sha256') != hashlib.sha256(jar.read_bytes()).hexdigest() or report.get('bytes') != jar.stat().st_size:
        raise ValueError('Artifact digest/size mismatch')
    with zipfile.ZipFile(jar) as archive:
        actual = inspect_bridge(archive)
        if f'version="{report.get("version")}"' not in archive.read('META-INF/mods.toml').decode():
            raise ValueError('Packaged version mismatch')
    supplied = report.get('compatibility', {})
    if supplied != actual:
        raise ValueError('Core bridge manifest does not match the artifact')
    return actual


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jar', type=Path, required=True)
    parser.add_argument('--manifest', type=Path, required=True)
    parser.add_argument('--expected-source')
    parser.add_argument('--expected-sha256')
    parser.add_argument('--allow-dirty', action='store_true', help='Internal local review only; never use for deployment')
    args = parser.parse_args()
    try:
        report = json.loads(args.manifest.read_text(encoding='utf-8'))
        result = verify(args.jar, report, args.expected_source, args.allow_dirty, args.expected_sha256)
    except (OSError, ValueError, KeyError, zipfile.BadZipFile) as error:
        parser.exit(2, f'error: {error}\n')
    print(json.dumps({'verified': True, 'compatibility': result}, ensure_ascii=False))


if __name__ == '__main__':
    main()
