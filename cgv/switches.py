#!/usr/bin/env python3
"""Writes switches.txt as the Java file that the app starts with. Usage: switches.py FILE"""
import pathlib, sys

lists = {"on": [], "off": [], "off-page": []}
for line in (pathlib.Path(__file__).resolve().parent / "switches.txt").read_text().splitlines():
    if line.strip() and not line.startswith("#"):
        kind, name, _ = line.split()
        lists[kind].append(name)
text = """package org.chromium.content_shell_apk;

import org.chromium.base.CommandLine;

/** Made from cgv/switches.txt by switches.py. */
final class CgvSwitches {
    private CgvSwitches() {}

    static void add(CommandLine line) {
"""
for flag, kind in (("enable-features", "on"), ("disable-features", "off"), ("disable-blink-features", "off-page")):
    text += f'        line.appendSwitchWithValue("{flag}", String.join(",", new String[] {{\n'
    text += "".join(f'            "{name}",\n' for name in lists[kind]) + "        }));\n"
text += "    }\n}\n"
file = pathlib.Path(sys.argv[1])
if not file.exists() or file.read_text() != text:  # an untouched file is not built again
    file.write_text(text)
