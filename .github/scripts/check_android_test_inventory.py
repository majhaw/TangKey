#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Fail early on inconsistent static test inventory; runtime proof still required."""
import argparse
from pathlib import Path
import re

PREFIX = 'io.github.majhaw.tangkey.'
SOURCE = 'android-app/src/androidTest/java/io/github/majhaw/tangkey'


def check(root):
    runner = (root / 'tang-core/native/test-android.sh').read_text()
    selections = re.findall(r"(?m)^  classes='([^']+)'\n(?:  #[^\n]*\n)*  expected=(\d+)\s*$", runner)
    if len(selections) != 2:
        raise ValueError('Expected exactly two explicit instrumentation selections')
    inventories = []
    for api, (raw, expected) in zip((29, 36), selections):
        classes = raw.split(',')
        if len(classes) != len(set(classes)):
            raise ValueError(f'API {api}: duplicate class selection')
        count = 0
        for name in classes:
            if not name.startswith(PREFIX) or not re.fullmatch(r'[A-Za-z][A-Za-z0-9_]*', name[len(PREFIX):]):
                raise ValueError(f'API {api}: unsupported class name {name}')
            source = (root / SOURCE / (name[len(PREFIX):] + '.kt')).read_text()
            if re.search(r'@(?:Ignore|RunWith|SdkSuppress|RequiresDevice)\b', source):
                raise ValueError(f'API {api}: {name} has conditional/custom test discovery; review inventory policy')
            methods = re.findall(r'(?m)^\s*@Test\s+fun\s+(\w+)\s*\(', source)
            if not methods or len(methods) != len(set(methods)) or len(methods) != len(re.findall(r'@Test\b', source)):
                raise ValueError(f'API {api}: {name} has ambiguous test inventory')
            count += len(methods)
        if count != int(expected):
            raise ValueError(f'API {api}: expected {expected}, source declares {count} tests')
        inventories.append((api, len(classes), count))
    return inventories


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--root', type=Path, default=Path(__file__).resolve().parents[2])
    for api, classes, tests in check(parser.parse_args().root):
        print(f'API {api} static inventory: {classes} classes, {tests} methods (not execution evidence)')
