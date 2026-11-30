#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Generate a runtime CycloneDX 1.6 inventory from resolved graph and packaged native evidence.

This is not a build-tool SBOM, a signature, or a vulnerability disposition.
"""
import argparse
import json
import re
from pathlib import Path
from urllib.parse import quote

SHA256 = re.compile(r"[0-9a-f]{64}\Z")


def require(condition, reason):
    if not condition:
        raise ValueError(reason)


def digest(value):
    require(isinstance(value, str) and SHA256.fullmatch(value), "Invalid SHA-256")
    return [{"alg": "SHA-256", "content": value}]


def generate(inventory, packaged):
    require(inventory.get("format") == "tangkey-runtime-inventory-v2", "Missing resolved graph")
    root = inventory["root"]
    source = inventory["nativeSourceCandidate"]
    nodes = {}
    edges = {}
    for node in inventory["components"]:
        ref = node["ref"]
        require(ref not in nodes, "Duplicate component reference")
        kind = node["kind"]
        component = {"type": "application" if ref == root else "library",
                     "bom-ref": ref, "name": node["name"]}
        if kind == "maven":
            group, version = node["group"], node["version"]
            component.update(group=group, version=version,
                             purl="pkg:maven/" + quote(group, safe="") + "/" +
                                  quote(node["name"], safe="") + "@" + quote(version, safe=""))
        else:
            require(kind == "project", "Unknown component kind")
        nodes[ref] = component
        edges[ref] = set(node["dependsOn"])
    require(root in nodes, "Missing root component")
    require(all(d in nodes for deps in edges.values() for d in deps), "Dangling graph edge")
    files = set()
    for entry in inventory["artifacts"]:
        ref = entry["ref"]
        require(ref in nodes and ref != root, "Artifact without resolved dependency")
        key = (ref, entry["file"], entry["sha256"])
        require(key not in files, "Duplicate artifact")
        files.add(key)
        digest(entry["sha256"])
        nodes[ref].setdefault("properties", []).append({
            "name": "tangkey:resolved-artifact-sha256",
            "value": entry["file"] + ":" + entry["sha256"]})
    require(files, "Empty runtime artifact inventory")
    native_ref = "source:openssl:" + source["version"]
    require(native_ref not in nodes and source["name"] == "OpenSSL", "Invalid native source identity")
    nodes[native_ref] = {"type": "library", "bom-ref": native_ref, "name": "OpenSSL",
                         "version": source["version"], "purl": "pkg:generic/openssl@" + quote(source["version"], safe=""),
                         "hashes": digest(source["sourceSha256"]),
                         "licenses": [{"license": {"id": source["license"]}}],
                         "externalReferences": [{"type": "distribution", "url": source["source"]}]}
    edges[native_ref] = set()
    seen = set()
    expected = {f"lib/{abi}/{name}" for abi in ("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
                for name in ("libtangkey_ecmr.so", "libtangkey_ingress_probe.so")}
    for item in packaged["libraries"]:
        path = item["path"]
        require(path.startswith("lib/") and path.endswith(".so") and path not in seen, "Invalid native entry")
        seen.add(path)
        ref = "apk:" + path
        require(ref not in nodes, "Native reference collision")
        nodes[ref] = {"type": "file", "bom-ref": ref, "name": path, "hashes": digest(item["sha256"])}
        edges[ref] = {native_ref} if path in expected and path.endswith("/libtangkey_ecmr.so") else set()
        edges[root].add(ref)
    require(expected <= seen, "Incomplete native evidence")
    app = nodes.pop(root)
    app["hashes"] = digest(packaged["apkSha256"])
    return {"bomFormat": "CycloneDX", "specVersion": "1.6", "version": 1,
            "metadata": {"component": app, "properties": [{"name": "tangkey:scope",
                "value": "resolved Android release runtime graph and packaged native files; not proof every Maven byte is packaged; excludes build tools"}]},
            "components": [nodes[ref] for ref in sorted(nodes)],
            "dependencies": [{"ref": ref, "dependsOn": sorted(edges[ref])} for ref in sorted(edges)]}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("inventory", type=Path)
    parser.add_argument("packaged", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    bom = generate(json.loads(args.inventory.read_text()), json.loads(args.packaged.read_text()))
    args.output.write_text(json.dumps(bom, indent=2, sort_keys=True) + "\n")


if __name__ == "__main__":
    main()
