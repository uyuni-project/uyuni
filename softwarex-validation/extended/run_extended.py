"""Run the extended battery (X001-X120) inside the lab server: CSAF -> PostgreSQL -> Uyuni XML-RPC.

Run with PYTHONPATH pointing at a copy of the repository's vex package. The
credentials file is temporary and is never copied into the evidence directory.
"""

import json
import gzip
import logging
import ssl
import xmlrpc.client
from pathlib import Path

# The production database manager logs db_password at INFO during __init__.
# Disable logging before importing and instantiating it; no secret is printed.
logging.disable(logging.CRITICAL)

from vex.parser.csaf_parser import CSAFParser
from vex.persistence.vex_persistence import VEXDatabaseManager


ROOT = Path("/tmp/ext")
EVIDENCE = ROOT / "evidence"
EXPECTED = json.loads((ROOT / "expected-results.json").read_text())
AUTH = json.loads(Path("/tmp/.xmlrpc-auth.json").read_text())
(EVIDENCE / "xmlrpc").mkdir(parents=True, exist_ok=True)
(EVIDENCE / "sql").mkdir(parents=True, exist_ok=True)


class CaptureTransport(xmlrpc.client.SafeTransport):
    def __init__(self):
        super().__init__(context=ssl._create_unverified_context())
        self.last_request = b""
        self.last_response = b""

    def request(self, host, handler, request_body, verbose=False):
        self.last_request = request_body
        self.last_response = b""
        return super().request(host, handler, request_body, verbose)

    def parse_response(self, response):
        raw = response.read()
        self.last_response = gzip.decompress(raw) if response.getheader("Content-Encoding") == "gzip" else raw
        values, _ = xmlrpc.client.loads(self.last_response)
        return values


def persisted_rows(cve):
    manager = VEXDatabaseManager()
    manager.connect()
    try:
        with manager.conn.cursor() as cursor:
            cursor.execute("""
                SELECT c.name, p.cpe, pn.name, a.vex_status,
                       (a.fix_version).epoch, (a.fix_version).version,
                       (a.fix_version).release, (a.fix_version).type
                FROM suseVEXAnnotations a
                JOIN rhnCve c ON c.id = a.cve_id
                JOIN suseOVALPlatform p ON p.id = a.platform_id
                JOIN rhnPackageName pn ON pn.id = a.package_name
                WHERE c.name = %s
                ORDER BY p.cpe, pn.name
            """, (cve,))
            return [dict(zip(("cve", "cpe", "package", "vex_status",
                              "fix_epoch", "fix_version", "fix_release", "fix_type"), row))
                    for row in cursor.fetchall()]
    finally:
        manager.close()


def fix_label(row):
    if row["fix_version"] is None:
        return None
    label = "{}-{}".format(row["fix_version"], row["fix_release"])
    return "{}:{}".format(row["fix_epoch"], label) if row["fix_epoch"] else label


def expected_persistence(spec, rows):
    observed = sorted(({"cpe": r["cpe"], "package": r["package"], "vex_status": r["vex_status"],
                        "fix": fix_label(r)} for r in rows), key=lambda r: (r["cpe"], r["package"]))
    return observed == spec["expected_rows"]


def preflight():
    manager = VEXDatabaseManager()
    manager.connect()
    try:
        with manager.conn.cursor() as cursor:
            cursor.execute("SELECT count(*) FROM rhnCve WHERE name LIKE 'CVE-2099-1%'")
            if cursor.fetchone()[0] != 0:
                raise SystemExit("Extended-battery CVEs already present; run cleanup_extended.sh first.")
    finally:
        manager.close()


def write_json(path, value):
    path.write_text(json.dumps(value, indent=2, sort_keys=True, default=str) + "\n")


transport = CaptureTransport()
api = xmlrpc.client.ServerProxy("https://localhost/rpc/api", transport=transport, allow_none=True)
session = api.auth.login(AUTH["user"], AUTH["password"])
results = []
preflight()
try:
    for case, spec in EXPECTED["cases"].items():
        cve = spec["cve"]
        parser = CSAFParser()
        parser.parse(str(ROOT / "fixtures" / case / "csaf.json"))
        parser_statuses = sorted(s.value for s in parser.get_vulnerabilities()[0].get_statuses())
        parser.persist_data()

        rows = persisted_rows(cve)
        write_json(EVIDENCE / "sql" / (case + "-row.json"), rows)
        persistence_ok = expected_persistence(spec, rows)

        response = None
        fault = None
        try:
            response = api.audit.listSystemsByPatchStatusVEX(session, cve)
        except xmlrpc.client.Fault as exc:
            fault = {"code": exc.faultCode, "text": exc.faultString}

        token = session.encode("utf-8")
        (EVIDENCE / "xmlrpc" / (case + "-request.xml")).write_bytes(
            transport.last_request.replace(token, b"REDACTED_SESSION_KEY"))
        (EVIDENCE / "xmlrpc" / (case + "-response.xml")).write_bytes(
            transport.last_response.replace(token, b"REDACTED_SESSION_KEY"))
        write_json(EVIDENCE / "xmlrpc" / (case + "-response.json"),
                   {"response": response, "fault": fault})

        target = [item for item in (response or [])
                  if item.get("system_id") == EXPECTED["system_id"]]
        observed_status = target[0].get("patch_status") if len(target) == 1 else None
        status_ok = fault is None and observed_status == spec["expected_xmlrpc_status"]
        result = "FAIL"
        if persistence_ok and status_ok:
            result = "PARTIAL" if spec["status_only"] else "PASS"
        record = {
            "case": case,
            "cve": cve,
            "system_id": EXPECTED["system_id"],
            "system_profile": EXPECTED["system_profile"],
            "system_cpe": EXPECTED["cpe"],
            "category": spec["category"],
            "description": spec["description"],
            "installed_package": EXPECTED["installed_package"],
            "installed_evr": EXPECTED["installed_evr"],
            "parser_statuses": parser_statuses,
            "persisted_rows": rows,
            "persistence_ok": persistence_ok,
            "expected_rows": spec["expected_rows"],
            "expected_xmlrpc_status": spec["expected_xmlrpc_status"],
            "observed_xmlrpc_status": observed_status,
            "observed_xmlrpc_fault": fault,
            "target_system_response": target,
            "result": result,
        }
        results.append(record)
        write_json(EVIDENCE / "actual-results.json", {"cases": results})
        print("{} {} {} persistence={} result={}".format(
            case, cve, observed_status if fault is None else "FAULT " + str(fault["code"]),
            persistence_ok, result))
finally:
    api.auth.logout(session)
