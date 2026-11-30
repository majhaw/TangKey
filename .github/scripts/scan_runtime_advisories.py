#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Collect OSV Maven advisory evidence from an actual resolved runtime graph.

Public Maven group/artifact/version triples only; no app, filesystem, key,
or network data is sent. A successful query is not a security disposition.
Native source and build tools require separate review.
"""
import argparse
import hashlib
import json
import re
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

BASE = "https://api.osv.dev/v1/"
LIMIT = 8 * 1024 * 1024
COORD = re.compile(r"[A-Za-z0-9_.+-]{1,256}\Z")
ADVISORY = re.compile(r"[A-Za-z0-9_.-]{1,160}\Z")
BATCH = 100
MAX_PAGES = 20


def require(condition, message):
    if not condition:
        raise ValueError(message)


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise ValueError("Unexpected advisory API redirect")


def api(path, payload=None):
    require(path == "querybatch" or
            (path.startswith("vulns/") and ADVISORY.fullmatch(path[6:])),
            "Invalid advisory endpoint")
    data = None if payload is None else json.dumps(payload).encode()
    request = urllib.request.Request(BASE + path, data=data, headers={
        "Accept": "application/json",
        "Content-Type": "application/json",
        "User-Agent": "TangKey-release-audit/1"})
    opener = urllib.request.build_opener(NoRedirect())
    with opener.open(request, timeout=30) as response:
        require(response.status == 200, "Advisory API failure")
        raw = response.read(LIMIT + 1)
        require(len(raw) <= LIMIT, "Advisory API response exceeds limit")
        return json.loads(raw)


def maven_queries(inventory):
    require(inventory.get("format") == "tangkey-runtime-inventory-v2",
            "Expected actual resolved graph")
    queries = {}
    for node in inventory["components"]:
        kind = node["kind"]
        if kind == "project":
            continue
        require(kind == "maven", "Unknown dependency component kind")
        group, name, version = (node[k] for k in ("group", "name", "version"))
        require(all(isinstance(v, str) and COORD.fullmatch(v)
                    for v in (group, name, version)), "Invalid Maven coordinate")
        ref = node["ref"]
        require(ref == f"maven:{group}:{name}:{version}" and ref not in queries,
                "Invalid or duplicate Maven reference")
        queries[ref] = {"package": {"ecosystem": "Maven", "name": group + ":" + name},
                        "version": version}
    require(queries, "No Maven dependencies to review")
    return queries


def scan(inventory, request=api):
    queries = maven_queries(inventory)
    matches = {ref: {} for ref in queries}
    tokens = {ref: set() for ref in queries}
    refs = sorted(queries)
    for start in range(0, len(refs), BATCH):
        pending = [(ref, queries[ref]) for ref in refs[start:start + BATCH]]
        for _ in range(MAX_PAGES):
            if not pending:
                break
            result = request("querybatch", {"queries": [q for _, q in pending]})
            require(isinstance(result, dict) and set(result) == {"results"}
                    and isinstance(result["results"], list)
                    and len(result["results"]) == len(pending),
                    "Incomplete or malformed advisory batch")
            next_page = []
            for (ref, _), response in zip(pending, result["results"]):
                require(isinstance(response, dict) and
                        set(response) <= {"vulns", "next_page_token"}, "Malformed advisory result")
                vulns = response.get("vulns", [])
                require(isinstance(vulns, list), "Malformed vulnerability list")
                for vuln in vulns:
                    require(isinstance(vuln, dict), "Malformed vulnerability")
                    key, modified = vuln.get("id"), vuln.get("modified")
                    require(isinstance(key, str) and ADVISORY.fullmatch(key)
                            and isinstance(modified, str) and modified, "Invalid advisory identity")
                    previous = matches[ref].get(key)
                    require(previous is None or previous == modified, "Advisory changed during scan")
                    matches[ref][key] = modified
                token = response.get("next_page_token")
                if token is not None:
                    require(isinstance(token, str) and 0 < len(token) <= 8192
                            and token not in tokens[ref], "Invalid or repeated page token")
                    tokens[ref].add(token)
                    next_page.append((ref, {**queries[ref], "page_token": token}))
            pending = next_page
        require(not pending, "Incomplete advisory pagination")
    revisions = {}
    for found in matches.values():
        for key, modified in found.items():
            require(key not in revisions or revisions[key] == modified,
                    "Advisory changed between dependency queries")
            revisions[key] = modified
    details = {}
    for key, modified in sorted(revisions.items()):
        record = request("vulns/" + key)
        require(isinstance(record, dict) and record.get("id") == key
                and record.get("modified") == modified, "Missing or changed advisory detail")
        details[key] = record
    return {"format": "tangkey-runtime-advisories-v1",
            "source": BASE, "scope": "resolved Maven graph only; native/build tools separate",
            "checkedAtUtc": datetime.now(timezone.utc).isoformat(),
            "status": "review-required" if details else "no-matches-reported",
            "components": [{"ref": ref, "query": queries[ref],
                            "advisories": sorted(matches[ref])} for ref in refs],
            "advisories": details,
            "limitations": "Database matches are not reachability, severity disposition, "
                           "license review, dependency integrity, or proof of no vulnerabilities."}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("inventory", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    raw = args.inventory.read_bytes()
    result = scan(json.loads(raw))
    result["inventorySha256"] = hashlib.sha256(raw).hexdigest()
    args.output.write_text(json.dumps(result, indent=2, sort_keys=True) + "\n")
    print(f"OSV Maven scan: {len(result['components'])} components; "
          f"{len(result['advisories'])} distinct advisory IDs; {result['status']}")


if __name__ == "__main__":
    main()
