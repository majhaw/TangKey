#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Compare resolved release Maven bytes with official repository downloads.

This post-build check is not pre-execution Gradle verification or independent
publisher authentication. Module metadata maps noncanonical local filenames.
"""
import argparse
import hashlib
import json
import re
import urllib.request
import urllib.error
import time
from datetime import datetime, timezone
from email.utils import parsedate_to_datetime
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

GOOGLE = "https://dl.google.com/dl/android/maven2/"
CENTRAL = "https://repo.maven.apache.org/maven2/"
TOKEN = re.compile(r"[A-Za-z0-9_+-][A-Za-z0-9_.+-]{0,255}\Z")
DIGEST = re.compile(r"[a-f0-9]{64}\Z")


def require(condition, reason):
    if not condition:
        raise ValueError(reason)


def token(value):
    require(isinstance(value, str) and TOKEN.fullmatch(value) and ".." not in value,
            "Unsafe coordinate or filename")
    return value


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise ValueError("Unexpected Maven repository redirect")


TRANSIENT_HTTP = frozenset({408, 429, 500, 502, 503, 504})
MAX_ATTEMPTS = 4
MAX_RETRY_DELAY = 30


def retry_delay(header, attempt):
    """Bounded server-directed delay. Invalid or excessive delays fail closed."""
    delay = 2 ** (attempt + 1)
    if header is None:
        return delay
    try:
        if re.fullmatch(r"[0-9]{1,9}", header):
            requested = int(header)
        else:
            date = parsedate_to_datetime(header)
            require(date.tzinfo is not None, "Invalid Retry-After timezone")
            requested = max(0, (date - datetime.now(timezone.utc)).total_seconds())
    except (TypeError, ValueError, OverflowError):
        raise ValueError("Invalid Maven Retry-After") from None
    require(requested <= MAX_RETRY_DELAY, "Maven Retry-After exceeds bounded retry budget")
    return max(delay, requested)


def download(url, limit, *, sleep=time.sleep):
    require(url.startswith((GOOGLE, CENTRAL)), "Unreviewed repository")
    opener = urllib.request.build_opener(NoRedirect())
    request = urllib.request.Request(url, headers={"User-Agent": "TangKey-release-audit/1"})
    for attempt in range(MAX_ATTEMPTS):
        try:
            with opener.open(request, timeout=30) as response:
                require(response.status == 200, "Maven download failed")
                data = response.read(limit + 1)
                require(0 < len(data) <= limit, "Invalid Maven download size")
                return data
        except urllib.error.HTTPError as error:
            status = error.code
            header = error.headers.get("Retry-After") if error.headers is not None else None
            error.close()
            if status not in TRANSIENT_HTTP or attempt == MAX_ATTEMPTS - 1:
                raise ValueError(f"Maven HTTP {status} after {attempt + 1} attempt(s)") from None
            delay = retry_delay(header, attempt)
            # No URLs, response bodies or headers are logged.
            print(f"Transient Maven HTTP {status}; retry {attempt + 2}/{MAX_ATTEMPTS}", flush=True)
            sleep(delay)
    raise AssertionError("Unreachable download retry state")


def verify_metadata_owner(metadata, group, name, version, fetch, graph_refs):
    """Gradle variant modules may point back to their root component.
    Only the same-group/version AndroidX -android publication and its exact
    reciprocal available-at reference are accepted. Never follow a raw URL.
    """
    identity = metadata["component"]
    actual = (identity["group"], identity["module"], identity["version"])
    expected = (group, name, version)
    if actual == expected and "url" not in identity:
        return None
    ref = f"maven:{group}:{name}:{version}"
    require(group.startswith("androidx.") and name.endswith("-android"),
            "Unexpected metadata owner: " + ref)
    parent = token(name[:-len("-android")])
    parent_ref = f"maven:{group}:{parent}:{version}"
    require(actual == (group, parent, version) and parent_ref in graph_refs,
            "Unexpected metadata owner identity: " + ref)
    parent_file = parent + "-" + version + ".module"
    require(identity.get("url") == f"../../{parent}/{version}/{parent_file}",
            "Unexpected metadata owner path: " + ref)
    root_url = GOOGLE + group.replace(".", "/") + f"/{parent}/{version}/{parent_file}"
    raw = fetch(root_url, 4 * 1024 * 1024)
    root = json.loads(raw)
    root_identity = root["component"]
    require((root_identity["group"], root_identity["module"], root_identity["version"]) ==
            (group, parent, version) and "url" not in root_identity,
            "Root metadata identity mismatch: " + ref)
    target = {"group": group, "module": name, "version": version,
              "url": f"../../{name}/{version}/{name}-{version}.module"}
    require(any(variant.get("available-at") == target for variant in root["variants"]),
            "Root does not reference exact Android variant: " + ref)
    return {"ref": parent_ref, "sha256": hashlib.sha256(raw).hexdigest()}


def artifact_origin(entry, fetch=download, graph_refs=frozenset()):
    group, name, version, filename = (token(entry[key]) for key in ("group", "name", "version", "file"))
    ref = entry["ref"]
    require(ref == f"maven:{group}:{name}:{version}", "Inconsistent Maven identity")
    expected = entry["sha256"]
    require(isinstance(expected, str) and DIGEST.fullmatch(expected), "Invalid resolved digest")
    require(filename.endswith((".jar", ".aar")), "Unreviewed artifact format")
    origin = GOOGLE if group.startswith("androidx.") else CENTRAL
    directory = origin + group.replace(".", "/") + f"/{name}/{version}/"
    canonical = name + "-" + version
    metadata_hash = None
    owner = None
    if filename in (canonical + ".jar", canonical + ".aar"):
        published = filename
    else:
        raw = fetch(directory + canonical + ".module", 4 * 1024 * 1024)
        metadata = json.loads(raw)
        owner = verify_metadata_owner(metadata, group, name, version, fetch, graph_refs)
        matches = [file for variant in metadata["variants"] for file in variant.get("files", [])
                   if file.get("name") == filename]
        candidates = {(token(file["url"]), file.get("sha256")) for file in matches}
        require(len(candidates) == 1, "No unique published artifact mapping: " + ref)
        published, declared = next(iter(candidates))
        require(published.endswith(Path(filename).suffix), "Unexpected published artifact format")
        require(declared is None or declared == expected, "Published metadata digest mismatch: " + ref)
        metadata_hash = hashlib.sha256(raw).hexdigest()
    url = directory + published
    content = fetch(url, 64 * 1024 * 1024)
    actual = hashlib.sha256(content).hexdigest()
    require(actual == expected, "Official repository byte mismatch: " + ref)
    return {"ref": ref, "file": filename, "source": url, "sha256": actual,
            "bytes": len(content), "moduleMetadataSha256": metadata_hash,
            "moduleMetadataOwner": owner}


def verify(inventory, fetch=download):
    require(inventory.get("format") == "tangkey-runtime-inventory-v2", "Expected runtime inventory v2")
    nodes = {node["ref"]: node for node in inventory["components"]}
    require(len(nodes) == len(inventory["components"]), "Duplicate graph node")
    seen = set()
    binaries = []
    for entry in inventory["artifacts"]:
        ref = entry["ref"]
        key = (ref, entry["file"])
        require(ref in nodes and key not in seen, "Missing or duplicate artifact identity")
        seen.add(key)
        kind = entry["kind"]
        require(kind == nodes[ref]["kind"], "Artifact kind mismatch")
        if kind == "project":
            continue
        require(kind == "maven", "Unknown artifact kind")
        require(all(entry[k] == nodes[ref][k] for k in ("group", "name", "version")),
                "Artifact graph coordinate mismatch")
        binaries.append(entry)
    require(binaries, "Empty Maven artifact inventory")
    binaries.sort(key=lambda e: (e["ref"], e["file"]))
    with ThreadPoolExecutor(max_workers=4) as pool:
        def checked(entry):
            try:
                return artifact_origin(entry, fetch, frozenset(nodes))
            except Exception as error:
                # Identify the public Maven component, not a temporary URL,
                # local filesystem path or HTTP response body.
                raise ValueError("Origin verification failed for " + entry["ref"] +
                                 " (" + type(error).__name__ + "): " +
                                 (str(error) if isinstance(error, ValueError) and
                                  not isinstance(error, json.JSONDecodeError) else
                                  "repository response or metadata invalid")) from None
        records = list(pool.map(checked, binaries))
    represented = {r["ref"] for r in records}
    graph_only = sorted(ref for ref, node in nodes.items() if node["kind"] == "maven" and ref not in represented)
    return {"format": "tangkey-runtime-origins-v1", "artifacts": records,
            "graphOnlyMavenComponents": graph_only,
            "scope": "post-build byte comparison to official repository HTTPS endpoints; "
                     "not independent publisher authentication, pre-build integrity enforcement, "
                     "metadata/plugin verification or vulnerability review"}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("inventory", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    raw = args.inventory.read_bytes()
    result = verify(json.loads(raw))
    result["inventorySha256"] = hashlib.sha256(raw).hexdigest()
    args.output.write_text(json.dumps(result, indent=2, sort_keys=True) + "\n")
    print(f"Verified {len(result['artifacts'])} Maven artifact origins; "
          f"{len(result['graphOnlyMavenComponents'])} graph-only components separately recorded")


if __name__ == "__main__":
    main()
