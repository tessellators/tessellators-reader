"""Looks up every library of the release app in the public vulnerability database osv.dev.

Reads the output of `./gradlew :app:dependencies --configuration releaseRuntimeClasspath`.
Works without GitHub's own scanners, which a private repository may not have.
Only the names and versions of public libraries are sent.
"""
import json
import re
import sys
import urllib.request

LINE = re.compile(r"--- ([\w.-]+):([\w.-]+):(?:\{[^}]*\}|[\w.+-]+)?(?: -> ([\w.+-]+))?")


def libraries(report):
    found = set()
    for line in report.splitlines():
        match = LINE.search(line)
        if match:
            version = match[3] or line[match.end(2) + 1:].split()[0]
            found.add((f"{match[1]}:{match[2]}", version))
    return sorted(found)


def main():
    with open(sys.argv[1], encoding="utf-8") as file:
        found = libraries(file.read())
    # An empty or changed report must not look like a clean result.
    if len(found) < 50:
        sys.exit(f"Only {len(found)} libraries found, the report looks wrong")
    queries = [{"package": {"ecosystem": "Maven", "name": name}, "version": version} for name, version in found]
    request = urllib.request.Request(
        "https://api.osv.dev/v1/querybatch",
        json.dumps({"queries": queries}).encode(),
        {"Content-Type": "application/json"},
    )
    with urllib.request.urlopen(request, timeout=60) as answer:
        results = json.load(answer)["results"]
    if len(results) != len(found):
        sys.exit("Incomplete answer from osv.dev")
    bad = [(library, result["vulns"]) for library, result in zip(found, results) if result.get("vulns")]
    for (name, version), vulns in bad:
        print(f"{name}:{version}: " + ", ".join(f"https://osv.dev/{v['id']}" for v in vulns))
    print(f"{len(found)} libraries checked, {len(bad)} with known vulnerabilities")
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
