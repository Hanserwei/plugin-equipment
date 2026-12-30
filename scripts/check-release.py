#!/usr/bin/env python3
"""Check a GitHub release tag and the source manifests before running Gradle."""

import os
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[1]
NUMERIC = r"(?:0|[1-9][0-9]*)"
IDENTIFIER = rf"(?:{NUMERIC}|[0-9]*[A-Za-z-][0-9A-Za-z-]*)"
SEMVER = re.compile(
    rf"{NUMERIC}\.{NUMERIC}\.{NUMERIC}"
    rf"(?:-{IDENTIFIER}(?:\.{IDENTIFIER})*)?"
    r"(?:\+[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*)?"
)


def single(values: list[str], key: str) -> str:
    if len(values) != 1:
        raise ValueError(f"{key} is missing or duplicated")
    return values[0]


def manifest_value(manifest: str, section: str, key: str) -> str:
    # Only accept the repository's simple two-space scalars. Gradle parses the full packaged YAML.
    blocks = re.findall(rf"^{section}:[ \t]*\n((?:^  .*(?:\n|$))*)", manifest, re.M)
    block = single(blocks, section)
    field = f"{section}.{key}"
    values = re.findall(rf"^  {key}:[ \t]*(.*)$", block, re.M)
    scalar = single(values, field).strip()
    match = re.fullmatch(r"""(["']?)([^\s"']+)\1""", scalar)
    if not match:
        raise ValueError(f"Malformed {field}")
    return match[2]


def check_release(tag: str, properties: str, manifest: str) -> str:
    version = tag.removeprefix("v")
    if not SEMVER.fullmatch(version):
        raise ValueError("Expected a SemVer tag such as v2.1.0 or v2.1.0-rc.1")
    versions = re.findall(r"^[ \t]*version[ \t]*=[ \t]*(.*)$", properties, re.M)
    gradle_version = single(versions, "gradle.properties version").strip()
    plugin_version = manifest_value(manifest, "spec", "version")
    if not version == gradle_version == plugin_version:
        raise ValueError("Release tag, gradle.properties and plugin.yaml must use the same version")
    if manifest_value(manifest, "metadata", "name") != "han-equipment":
        raise ValueError("Plugin metadata.name must be han-equipment")
    if manifest_value(manifest, "spec", "requires") != ">=2.28.0":
        raise ValueError("Plugin spec.requires must be >=2.28.0")
    return version


if __name__ == "__main__":
    try:
        version = check_release(
            os.environ.get("RELEASE_TAG", ""),
            (ROOT / "gradle.properties").read_text(encoding="utf-8"),
            (ROOT / "src/main/resources/plugin.yaml").read_text(encoding="utf-8"),
        )
    except (OSError, ValueError) as error:
        print(f"Release validation failed: {error}", file=sys.stderr)
        sys.exit(1)
    print(f"Release version verified: {version}")
