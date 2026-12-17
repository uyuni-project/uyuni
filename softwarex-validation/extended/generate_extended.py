#!/usr/bin/env python3
"""Generate the extended Uyuni-VEX validation battery (120 cases, X001-X120).

Expected results are derived from the documented decision rules of the
VEX-aware audit, not from running the implementation:
  * NOT_AFFECTED  if an installed package is annotated known_not_affected and no
                  installed package carries an actionable statement, or if no
                  annotated package is installed on the system's platform;
  * AFFECTED_PATCH_UNAVAILABLE if an installed package is annotated
                  under_investigation, or known_affected/fixed without a single
                  unambiguous fix version, or with a fix version newer than the
                  installed version;
  * PATCHED       otherwise (all actionable statements have a fix version that is
                  equal to or older than the installed version).
Run from this directory: python3 generate_extended.py
"""
import json
from datetime import datetime, timezone
from pathlib import Path

HERE = Path(__file__).resolve().parent
INSTALLED = "8.14.1-150600.4.40.1"
P156 = ("Test Leap 15.6", "cpe:/o:opensuse:leap:15.6")
P155 = ("Test Leap 15.5", "cpe:/o:opensuse:leap:15.5")
ABSENT = "uyuni-vex-ext-absent"
ABSENT_EVR = "1.0-1.1"
OLDER_REL, NEWER_REL = "8.14.1-150600.4.39.1", "8.14.1-150600.4.41.1"
OLDER_VER, NEWER_VER = "8.14.0-150600.4.40.1", "8.14.2-150600.4.40.1"
CSAF = {"NA": "known_not_affected", "KA": "known_affected", "FX": "fixed", "UI": "under_investigation"}
DB = {"NA": "NOT_AFFECTED", "KA": "AFFECTED", "FX": "PATCHED", "UI": "UNDER_INVESTIGATION"}
NA, APU, PT = "NOT_AFFECTED", "AFFECTED_PATCH_UNAVAILABLE", "PATCHED"

REL = {  # name: (fix EVR list, outcome for known_affected/fixed on the installed curl)
    "no fix":           ([], APU),
    "older version":    ([OLDER_VER], PT),
    "older release":    ([OLDER_REL], PT),
    "equal":            ([INSTALLED], PT),
    "newer release":    ([NEWER_REL], APU),
    "newer version":    ([NEWER_VER], APU),
}


def installed_combos():
    """The 16 statements about the installed curl package on the system's platform."""
    out = []
    for st in ("KA", "FX"):
        for rel, (fixes, outcome) in REL.items():
            out.append(("{} curl, {}".format(CSAF[st], rel), (P156, st, "curl", fixes), outcome))
    out.append(("known_not_affected curl", (P156, "NA", "curl", []), NA))
    out.append(("known_not_affected curl, vendor fix listed", (P156, "NA", "curl", [NEWER_VER]), NA))
    out.append(("under_investigation curl", (P156, "UI", "curl", []), APU))
    out.append(("under_investigation curl, vendor fix listed", (P156, "UI", "curl", [NEWER_VER]), APU))
    return out


def build_cases():
    cases = []
    inst = installed_combos()
    # A. single statement about the installed package (16)
    for desc, ann, outcome in inst:
        cases.append(("A", desc, [ann], outcome))
    # B/C. single statement that does not apply to the system (6 + 6)
    others = [("KA", []), ("KA", [NEWER_VER]), ("FX", [NEWER_VER]), ("FX", [OLDER_VER]), ("NA", []), ("UI", [])]
    for st, fixes in others:
        cases.append(("B", "{} for a package not installed{}".format(CSAF[st], ", vendor fix listed" if fixes else ""),
                      [(P156, st, ABSENT, fixes)], NA))
    for st, fixes in others:
        cases.append(("C", "{} for curl on another platform{}".format(CSAF[st], ", vendor fix listed" if fixes else ""),
                      [(P155, st, "curl", fixes)], NA))
    # D. installed statement + statement for a package not installed (32)
    for desc, ann, outcome in inst:
        for st in ("KA", "NA"):
            cases.append(("D", "{} + {} for a package not installed".format(desc, CSAF[st]),
                          [ann, (P156, st, ABSENT, [])], outcome))
    # E. installed statement + statement for curl on another platform (32)
    for desc, ann, outcome in inst:
        for st in ("KA", "NA"):
            cases.append(("E", "{} + {} for curl on another platform".format(desc, CSAF[st]),
                          [ann, (P155, st, "curl", [])], outcome))
    # F. installed statement + both non-applicable statements (16)
    for desc, ann, outcome in inst:
        cases.append(("F", "{} + known_affected for a package not installed and for curl on another platform".format(desc),
                      [ann, (P156, "KA", ABSENT, []), (P155, "KA", "curl", [])], outcome))
    # G. ambiguous remediation: two different fix versions (8)
    for st, pair in (("KA", (OLDER_VER, NEWER_VER)), ("KA", (INSTALLED, NEWER_REL)), ("KA", (OLDER_REL, OLDER_VER)),
                     ("FX", (OLDER_VER, NEWER_VER)), ("FX", (INSTALLED, NEWER_REL)), ("FX", (OLDER_REL, OLDER_VER))):
        cases.append(("G", "{} curl with two different vendor fixes".format(CSAF[st]), [(P156, st, "curl", list(pair))], APU))
    cases.append(("G", "known_not_affected curl with two different vendor fixes", [(P156, "NA", "curl", [OLDER_VER, NEWER_VER])], NA))
    cases.append(("G", "under_investigation curl with two different vendor fixes", [(P156, "UI", "curl", [OLDER_VER, NEWER_VER])], APU))
    # H. the same fix version listed twice (unambiguous) (4)
    for st, fix, outcome in (("KA", INSTALLED, PT), ("KA", OLDER_VER, PT), ("FX", NEWER_VER, APU), ("FX", OLDER_REL, PT)):
        cases.append(("H", "{} curl with the same vendor fix listed twice".format(CSAF[st]), [(P156, st, "curl", [fix, fix])], outcome))
    return cases


CATEGORIES = {
    "A": "Single statement about the installed package",
    "B": "Single statement for a package that is not installed",
    "C": "Single statement for another platform",
    "D": "Installed-package statement plus a statement for a package that is not installed",
    "E": "Installed-package statement plus a statement for another platform",
    "F": "Installed-package statement plus both non-applicable statements",
    "G": "Ambiguous remediation (two different fix versions)",
    "H": "Same fix version listed twice",
}


def pid(platform, pkg, evr):
    return "{}:{}-{}".format(platform[0], pkg, evr)


def csaf_document(case, cve, title, annotations):
    platforms, products = [], {}
    for plat, status, pkg, fixes in annotations:
        if plat not in platforms:
            platforms.append(plat)
        evr = ABSENT_EVR if pkg == ABSENT else INSTALLED
        products.setdefault(plat, []).append((pkg, evr))
        for f in fixes:
            products[plat].append((pkg, f))
    branches = []
    for plat in platforms:
        items = [{"category": "product_version", "name": plat[0].split(" ", 1)[1].split(" ")[-1],
                  "product": {"name": plat[0], "product_id": plat[0],
                              "product_identification_helper": {"cpe": plat[1]}}}]
        seen = set()
        for pkg, evr in products[plat]:
            if (pkg, evr) in seen:
                continue
            seen.add((pkg, evr))
            items.append({"category": "product_version", "name": "{} {}".format(pkg, evr),
                          "product": {"name": "{} {}".format(pkg, evr), "product_id": pid(plat, pkg, evr)}})
        branches.append({"category": "product_name", "name": plat[0], "branches": items})
    status_map, remediations = {}, []
    for plat, status, pkg, fixes in annotations:
        evr = ABSENT_EVR if pkg == ABSENT else INSTALLED
        status_map.setdefault(CSAF[status], []).append(pid(plat, pkg, evr))
        for f in fixes:
            remediations.append({"category": "vendor_fix",
                                 "details": "Controlled fix EVR for functional validation",
                                 "product_ids": [pid(plat, pkg, f)]})
    vuln = {"cve": cve, "product_status": status_map}
    if remediations:
        vuln["remediations"] = remediations
    date = "2026-12-17T00:00:00Z"
    return {
        "document": {
            "category": "csaf_vex", "csaf_version": "2.0",
            "title": "Uyuni-VEX extended functional validation {}".format(case),
            "publisher": {"category": "vendor", "name": "Uyuni-VEX test fixture",
                          "namespace": "https://example.invalid/uyuni-vex"},
            "tracking": {"id": "UYUNI-VEX-TEST-" + cve, "status": "final", "version": "1",
                         "initial_release_date": date, "current_release_date": date,
                         "revision_history": [{"number": "1", "date": date,
                                               "summary": "Initial controlled fixture"}]}},
        "product_tree": {"branches": [{"category": "vendor", "name": "Example", "branches": branches}]},
        "vulnerabilities": [vuln],
    }


def expected_rows(annotations):
    rows = []
    for plat, status, pkg, fixes in annotations:
        fix = fixes[0] if status in ("KA", "FX") and len(set(fixes)) == 1 else None
        rows.append({"cpe": plat[1], "package": pkg, "vex_status": DB[status], "fix": fix})
    return sorted(rows, key=lambda r: (r["cpe"], r["package"]))


def main():
    cases = {}
    for n, (cat, title, annotations, expected) in enumerate(build_cases(), start=1):
        case = "X{:03d}".format(n)
        cve = "CVE-2099-{:04d}".format(1000 + n)
        folder = HERE / "fixtures" / case
        folder.mkdir(parents=True, exist_ok=True)
        (folder / "csaf.json").write_text(json.dumps(csaf_document(case, cve, title, annotations), indent=2) + "\n")
        explicit_na = any(a[0] == P156 and a[2] == "curl" and a[1] == "NA" for a in annotations)
        cases[case] = {"cve": cve, "category": cat, "description": title,
                       "expected_rows": expected_rows(annotations),
                       "expected_xmlrpc_status": expected,
                       "status_only": expected == NA and not explicit_na}
    assert len(cases) == 120, len(cases)
    spec = {"defined_at_utc": datetime.now(timezone.utc).isoformat(),
            "system_id": 1000010002, "system_profile": "leap156-eval",
            "cpe": P156[1], "installed_package": "curl", "installed_evr": INSTALLED,
            "categories": CATEGORIES, "cases": cases}
    (HERE / "expected-results.json").write_text(json.dumps(spec, indent=2) + "\n")
    print("Generated {} cases".format(len(cases)))


if __name__ == "__main__":
    main()
