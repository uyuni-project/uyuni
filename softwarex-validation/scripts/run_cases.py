"""Run controlled CSAF -> PostgreSQL -> Uyuni XML-RPC cases inside the lab server.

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


ROOT = Path("/tmp")
EVIDENCE = ROOT / "evidence"
EXPECTED = json.loads((ROOT / "expected-results.json").read_text())
AUTH = json.loads((ROOT / ".xmlrpc-auth.json").read_text())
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


def expected_persistence(case, spec, rows):
    if case == "T6":
        return rows == []
    mapped = {
        "known_not_affected": "NOT_AFFECTED",
        "known_affected": "AFFECTED",
        "fixed": "PATCHED",
        "under_investigation": "UNDER_INVESTIGATION",
    }[spec["csaf_status"]]
    if len(rows) != 1:
        return False
    row = rows[0]
    common = (row["cpe"] == spec.get("annotation_cpe", EXPECTED["cpe"])
              and row["package"] == spec.get("annotation_package", EXPECTED["installed_package"])
              and row["vex_status"] == mapped)
    fix = spec.get("fix_version")
    if fix:
        version, release = fix.split("-", 1)
        return (common and row["fix_epoch"] is None and row["fix_version"] == version
                and row["fix_release"] == release and row["fix_type"] == "rpm")
    return common and all(row[key] is None for key in
                          ("fix_epoch", "fix_version", "fix_release", "fix_type"))


def write_json(path, value):
    path.write_text(json.dumps(value, indent=2, sort_keys=True, default=str) + "\n")


transport = CaptureTransport()
api = xmlrpc.client.ServerProxy("https://localhost/rpc/api", transport=transport, allow_none=True)
session = api.auth.login(AUTH["user"], AUTH["password"])
results = []
try:
    for case, spec in EXPECTED["cases"].items():
        cve = spec["cve"]
        parser_status = None
        if spec["csaf_status"] is not None:
            parser = CSAFParser()
            parser.parse(str(ROOT / "fixtures" / (case + ".json")))
            parser_status = parser.get_vulnerabilities()[0].get_statuses()[0].value
            parser.persist_data()

        rows = persisted_rows(cve)
        write_json(EVIDENCE / "sql" / (case + "-row.json"), rows)
        persistence_ok = expected_persistence(case, spec, rows)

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
        if "expected_xmlrpc_fault_code" in spec:
            status_ok = (fault is not None
                         and fault["code"] == spec["expected_xmlrpc_fault_code"]
                         and spec["expected_xmlrpc_fault_text"] in fault["text"])
        else:
            status_ok = observed_status == spec["expected_xmlrpc_status"]
        result = "FAIL"
        if persistence_ok and status_ok:
            result = "PARTIAL" if case in ("T7a", "T7b") else "PASS"
        record = {
            "case": case,
            "cve": cve,
            "system_id": EXPECTED["system_id"],
            "system_profile": EXPECTED["system_profile"],
            "system_cpe": EXPECTED["cpe"],
            "annotation_cpe": spec.get("annotation_cpe", EXPECTED["cpe"]),
            "annotation_package": spec.get("annotation_package", EXPECTED["installed_package"]),
            "installed_package": EXPECTED["installed_package"],
            "installed_evr": EXPECTED["installed_evr"],
            "csaf_status": spec["csaf_status"],
            "parser_status": parser_status,
            "persisted_rows": rows,
            "persistence_ok": persistence_ok,
            "expected_xmlrpc_status": spec.get("expected_xmlrpc_status"),
            "expected_xmlrpc_fault_code": spec.get("expected_xmlrpc_fault_code"),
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
