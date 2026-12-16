# Final-run chronology

- Tested source commit: `9027c0c3a59995aaf2154dea66e4b17829c076d0`.
- Execution date: 2026-12-14 UTC.
- Preflight: zero existing synthetic CVEs and annotations; the specified
  system, CPE, and installed curl EVR were present.
- The old webapp lacked the VEX method and query manifest. Classes and
  datasource XML from the tested source were deployed to a disposable server.
- Final run: 9 cases, 7 PASS, 0 FAIL, 2 PARTIAL. The real parser, PostgreSQL,
  audit implementation, and XML-RPC endpoint were used.
- Requests in `evidence/xmlrpc/` have session keys redacted. Responses and
  PostgreSQL rows retain the observed validation data.
- The recorded run then cleaned its synthetic rows. This bundle retains the
  final-run evidence; earlier failed deployment diagnostics are excluded.
