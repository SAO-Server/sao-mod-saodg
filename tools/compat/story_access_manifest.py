"""Inspect and verify the story-access contract in an immutable SAODG release."""
from __future__ import annotations
import argparse
import hashlib
import json
from pathlib import Path
import re
import zipfile

PREFIX = 'sao_oath_open_floor_v1:'
TARGET = 'local.sao.gameplay.WeaponAccess'
BASE = 'cn/saodg/integration/sao/'
KNOWN_OWNERS = ('00592ad7fdcb2396add188db54bd5b77f92e304d4847571a7fb0e10d9b76b815',
                '22b42251fd82cd527d6b9705ff829839d87f5d472325714f2632e42ece1123c1')


def inspect_bridge(archive):
    required = [BASE + 'StoryFloorAccess.class', BASE + 'SaoHookStatus.class',
                BASE + 'mixin/SaoStoryFloorAccessMixin.class', BASE+'SaoProviders.class']
    if not set(required) <= set(archive.namelist()):
        raise ValueError('Missing story floor access classes')
    config = json.loads(archive.read('saodg.sao.mixins.json'))
    if 'SaoStoryFloorAccessMixin' not in config.get('mixins', []):
        raise ValueError('Story floor access Mixin is not registered')
    api, mixin = archive.read(required[0]), archive.read(required[2])
    if PREFIX.encode() not in api or TARGET.encode() not in api or b'HOOKS_OBSERVED' not in mixin or b'unlocked' not in mixin or b'story-floor-access' not in archive.read(required[3]):
        raise ValueError('Missing story access interface/runtime marker')
    owners = sorted({value.decode() for value in re.findall(rb'(?<![0-9a-f])[0-9a-f]{64}(?![0-9a-f])', api)})
    if not set(KNOWN_OWNERS) <= set(owners):
        raise ValueError('Missing pinned story access owners')
    return {'schema': 1, 'storyFloorAccess': {'version': 1, 'tag_prefix': PREFIX,
            'hook_target': TARGET, 'runtime_marker': 'HOOKS_OBSERVED',
            'supported_owner_sha256': owners, 'status_command': 'saodg admin status',
            'status_key': 'story-floor-access', 'runtime_verified': False}}


def verify(jar, report, expected_source=None, expected_owner=None, allow_dirty=False, expected_digest=None):
    if not re.fullmatch(r'[0-9a-f]{40}', report.get('source_commit', '')):
        raise ValueError('Missing immutable source commit')
    if not allow_dirty and report.get('source_dirty') is not False:
        raise ValueError('Uncommitted source cannot satisfy a release deployment contract')
    if expected_source and report['source_commit'] != expected_source:
        raise ValueError('Source commit mismatch')
    if expected_digest and report.get('sha256') != expected_digest:
        raise ValueError('Pinned artifact digest mismatch')
    if report.get('minecraft') != '1.20.1' or report.get('neoforge') != '47.1.106':
        raise ValueError('Unsupported story access loader target')
    if report.get('sha256') != hashlib.sha256(jar.read_bytes()).hexdigest() or report.get('bytes') != jar.stat().st_size:
        raise ValueError('Artifact digest/size mismatch')
    with zipfile.ZipFile(jar) as archive:
        actual = inspect_bridge(archive)
        if f'version="{report.get("version")}"' not in archive.read('META-INF/mods.toml').decode():
            raise ValueError('Packaged version mismatch')
    supplied = report.get('compatibility', {})
    if supplied.get('schema') != actual['schema'] or supplied.get('storyFloorAccess') != actual['storyFloorAccess']:
        raise ValueError('Story access manifest does not match the artifact')
    if expected_owner and expected_owner not in actual['storyFloorAccess']['supported_owner_sha256']:
        raise ValueError('Installed native owner is not supported')
    return actual


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jar', type=Path, required=True)
    parser.add_argument('--manifest', type=Path, required=True)
    parser.add_argument('--expected-source')
    parser.add_argument('--expected-sha256')
    parser.add_argument('--expected-owner-sha256')
    parser.add_argument('--allow-dirty', action='store_true', help='Internal local review only; never use for deployment')
    args = parser.parse_args()
    try:
        report = json.loads(args.manifest.read_text(encoding='utf-8'))
        result = verify(args.jar, report, args.expected_source, args.expected_owner_sha256, args.allow_dirty, args.expected_sha256)
    except (OSError, ValueError, KeyError, zipfile.BadZipFile) as error:
        parser.exit(2, f'error: {error}\n')
    print(json.dumps({'verified': True, 'compatibility': result}, ensure_ascii=False))


if __name__ == '__main__':
    main()
