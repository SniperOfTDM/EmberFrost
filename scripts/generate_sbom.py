#!/usr/bin/env python3
"""Generates a CycloneDX 1.5 SBOM from gradle/libs.versions.toml for EmberFrost releases."""
import json
import pathlib
import re
import sys
from datetime import datetime, timezone

ROOT = pathlib.Path(__file__).resolve().parent.parent
TOML = ROOT / "gradle" / "libs.versions.toml"
OUT = ROOT / "sbom-cyclonedx-1.5.json"

def main() -> int:
    text = TOML.read_text(encoding="utf-8")
    versions: dict[str, str] = {}
    components = []
    section = ""
    for line in text.splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        if line.startswith("["):
            section = line
            continue
        if section == "[versions]":
            m = re.match(r'^([A-Za-z0-9_-]+)\s*=\s*"([^"]+)"', line)
            if m:
                versions[m.group(1)] = m.group(2)
        elif section == "[libraries]":
            m = re.match(r'^([A-Za-z0-9_-]+)\s*=\s*\{(.+)\}', line)
            if m:
                body = m.group(2)
                grp = re.search(r'group\s*=\s*"([^"]+)"', body)
                name = re.search(r'name\s*=\s*"([^"]+)"', body)
                vref = re.search(r'version\.ref\s*=\s*"([^"]+)"', body)
                if grp and name:
                    ver = versions.get(vref.group(1), "bom-managed") if vref else "bom-managed"
                    components.append({
                        "type": "library",
                        "group": grp.group(1),
                        "name": name.group(1),
                        "version": ver,
                        "purl": f"pkg:maven/{grp.group(1)}/{name.group(1)}@{ver}",
                    })

    sbom = {
        "bomFormat": "CycloneDX",
        "specVersion": "1.5",
        "version": 1,
        "metadata": {
            "timestamp": datetime.now(timezone.utc).isoformat(),
            "component": {
                "type": "application",
                "name": "EmberFrost Dual-App Photography Suite",
                "licenses": [{"license": {"id": "GPL-3.0-only"}}],
            },
        },
        "components": components,
    }
    OUT.write_text(json.dumps(sbom, indent=2) + "\n", encoding="utf-8")
    print(f"Wrote CycloneDX 1.5 SBOM with {len(components)} pinned components to {OUT}")
    return 0

if __name__ == "__main__":
    sys.exit(main())
