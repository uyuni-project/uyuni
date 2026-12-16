"""Render saved real-run evidence for a concise paper screenshot."""

import html
import json
import sys
from pathlib import Path


ROOT = Path(__file__).resolve().parent.parent
case = sys.argv[1] if len(sys.argv) > 1 else "T1"
as_html = "--html" in sys.argv[2:]
expected = json.loads((ROOT / "expected-results.json").read_text())
actual = {row["case"]: row for row in json.loads((ROOT / "actual-results.json").read_text())["cases"]}
if case not in actual:
    raise SystemExit("No captured real-run result for " + case)
row = actual[case]
db = row["persisted_rows"][0] if row["persisted_rows"] else {}
status = row["observed_xmlrpc_status"]
if status is None and row["observed_xmlrpc_fault"]:
    status = "FAULT " + str(row["observed_xmlrpc_fault"]["code"])
expected_status = expected["cases"][case].get("expected_xmlrpc_status")
if expected_status is None:
    expected_status = "FAULT " + str(expected["cases"][case]["expected_xmlrpc_fault_code"])

lines = [
    "UYUNI-VEX  |  CONTROLLED END-TO-END EVIDENCE",
    "source: synthetic CSAF → PostgreSQL → scanner → XML-RPC",
    "",
    "Case:                 " + case,
    "CVE:                  " + row["cve"],
    "System:               {} (ID {})".format(row["system_profile"], row["system_id"]),
    "CPE:                  " + row["system_cpe"],
    "Package:              " + row["annotation_package"],
    "Installed EVR:        " + row["installed_evr"],
    "CSAF status:          " + str(row["csaf_status"]),
    "Persisted VEX status: " + str(db.get("vex_status", "<none>")),
    "Fix version:          " + ("{}-{}".format(db["fix_version"], db["fix_release"])
                               if db.get("fix_version") else "NULL"),
    "Expected XML-RPC:     " + expected_status,
    "XML-RPC result:       " + str(status),
    "Result:               " + row["result"],
    "",
    "Method: audit.listSystemsByPatchStatusVEX(session_key, " + row["cve"] + ")",
    "Evidence: evidence/postgres/{}-row.json; evidence/xmlrpc/{}-request.xml; evidence/xmlrpc/{}-response.xml".format(
        case, case, case),
    "Authentication token redacted in saved request.",
]
text = "\n".join(lines) + "\n"
if as_html:
    print("<!doctype html><meta charset='utf-8'><title>Uyuni-VEX {} evidence</title>".format(case))
    print("<style>body{background:#121820;color:#eaf1f5;margin:0;padding:40px;}"
          "pre{font:20px/1.53 'DejaVu Sans Mono',monospace;white-space:pre-wrap;}"
          "</style>")
    print("<pre>" + html.escape(text) + "</pre>")
else:
    print(text, end="")
