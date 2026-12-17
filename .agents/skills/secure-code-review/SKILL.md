---
name: secure-code-review
description: Review code for security vulnerabilities - understand what it does, its data flow and its trust boundaries first, then check the vulnerability classes that apply and report each one with severity, exploit, impact and fix. Read-only. Use when asked for a "security review", a "secure code review", to "check this for vulnerabilities" or whether a change is safe.
---

# Security review

Understand the code and its context first, then look only for the
vulnerabilities that apply: report real risks, not false positives. Do not
change files, and do not try exploits against real systems.

## 1. Understand the code

Write down:

1. **Purpose**: what the code does (utility, API, business logic...).
2. **Data flow**: how data enters, is processed and leaves.
3. **External interactions**: APIs, database, files, user input, libraries.
4. **Security context**: the assets to protect, and the impact of a
   compromise.
5. **Trust boundaries**: where untrusted data enters trusted code.

In Uyuni, untrusted data comes from the web UI and the HTTP and XML-RPC APIs
(`java/`), from the client systems through Salt and the client tools
(`susemanager-utils/susemanager-sls/`, `python/`), and from the repositories
and packages that are synchronized. The server runs commands on many client
systems, as root through Salt: command injection, privilege escalation and the
isolation between organizations matter most.

## 2. Check what applies

1. **Input validation**: missing validation or sanitization of input.
2. **Injection**: SQL, command, code, template or Salt state injection.
3. **Authentication and authorization**: missing access checks for sensitive
   operations, data of another organization.
4. **Data protection**: hardcoded secrets, secrets in logs, unencrypted
   transport.
5. **Cryptography**: weak algorithms, key management, certificate checks.
6. **File operations**: path traversal, unrestricted access, resource
   exhaustion.
7. **External dependencies**: vulnerable libraries, SSRF, XXE.
8. **Business logic**: race conditions, workflow bypasses, privilege
   escalation.
9. **Error handling**: information disclosure in error messages or debug
   output.
10. **Code quality**: null pointers, concurrency, memory issues.

## 3. Report

### Code understanding summary

- **Purpose**: what the code does and its type.
- **Data flow**: input sources, processing, outputs.
- **External dependencies**: libraries, APIs, files, database.
- **Risk profile**: the attack surface and the impact of a compromise.

### Security vulnerabilities

All findings, in one table:

| # | Location | Vulnerability type | Severity | Attack/exploit | Impact | Fix |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | `path/File.java:42` | SQL injection | Critical | union-based extraction | data breach | parameterized query |

Severity:

- **Critical**: remote code execution, complete compromise.
- **High**: data breach, privilege escalation, significant impact.
- **Medium**: information disclosure, partial access.
- **Low**: security hygiene, defense in depth.

After the table: a secure fix for each finding, the critical and high ones to
fix first, and general recommendations. Without findings, write: "No security
vulnerabilities detected. Code follows secure practices for its intended
purpose."

### Additional analysis

- Security strengths already in place.
- Business logic: are the workflows and the state handled safely?
- Risks specific to the domain.
- Improvements: defensive programming, monitoring.
