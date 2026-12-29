#!/usr/bin/env python3
"""Compare T3 server RPC names and settings patch keys to production Kotlin literals.

Run with a local T3 Code checkout. This is a discovery aid. A literal can be
read-only, a capability check, or an unrelated use. Dynamically assembled
method names and alternative APIs need manual verification.
"""
import argparse
import re
from pathlib import Path


def contract_keys(path, start, end, pattern):
    source = path.read_text(encoding="utf-8")
    if start not in source or end not in source.split(start, 1)[1]:
        raise ValueError(f"Unexpected contract in {path}, check declaration boundaries")
    declaration = source.split(start, 1)[1].split(end, 1)[0]
    keys = set(re.findall(pattern, declaration, re.MULTILINE))
    if not keys:
        raise ValueError(f"Empty declaration in {path}")
    return keys


def kotlin_literals(android):
    literals = set()
    for root in (android / "app", android / "desktop", *sorted((android / "core").iterdir())):
        for path in (root / "src/main/kotlin").rglob("*.kt"):
            # The sparse settings snapshot includes defaults for unimplemented features.
            if path.name.startswith("._") or path.name == "ServerSettingsDefaults.kt":
                continue
            source = path.read_text(encoding="utf-8")
            source = re.sub(r"/\*.*?\*/", "", source, flags=re.DOTALL)
            source = re.sub(r"^\s*//.*$", "", source, flags=re.MULTILINE)
            literals.update(re.findall(r'"([\w.-]+)"', source))
    return literals


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("checkout", type=Path, help="Path to pingdotgg/t3code")
    args = parser.parse_args()
    contracts = args.checkout / "packages/contracts/src"
    methods = contract_keys(contracts / "rpc.ts", "export const WS_METHODS = {", "} as const;",
                            r'^  \w+: "(server\.[^"]+)"')
    settings = contract_keys(contracts / "settings.ts", "export const ServerSettingsPatch = Schema.Struct({",
                             "\n});", r"^  (\w+):")
    excluded = contract_keys(contracts / "settings.ts", "export const ClientServerSettingsPatch = ServerSettingsPatch.mapFields(",
                             "]),", r'^    "(\w+)",')
    if not excluded <= settings:
        raise ValueError("Unexpected client exclusions")
    literals = kotlin_literals(Path(__file__).resolve().parents[1] / "android")
    for name, keys in [("server.*", methods), ("ServerSettingsPatch", settings),
                       ("ClientServerSettingsPatch", settings - excluded)]:
        missing = sorted(keys - literals)
        print(f"{name} | {len(keys)} declared | {len(keys & literals)} literals | {len(missing)} unmatched")
        for key in missing:
            print(f"  {key}")
    print("Excluded from client patches:", ", ".join(sorted(excluded)))


if __name__ == "__main__":
    main()
