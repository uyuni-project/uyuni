-- Run before cleanup to inspect the eight rows written by the real parser.
SELECT c.name AS cve, p.cpe, pn.name AS package_name, a.vex_status,
       (a.fix_version).epoch AS fix_epoch,
       (a.fix_version).version AS fix_version,
       (a.fix_version).release AS fix_release,
       (a.fix_version).type AS fix_type
FROM suseVEXAnnotations a
JOIN rhnCve c ON c.id = a.cve_id
JOIN suseOVALPlatform p ON p.id = a.platform_id
JOIN rhnPackageName pn ON pn.id = a.package_name
WHERE c.name IN ('CVE-2099-0101', 'CVE-2099-0102', 'CVE-2099-0103',
                 'CVE-2099-0104', 'CVE-2099-0105', 'CVE-2099-0106',
                 'CVE-2099-0108', 'CVE-2099-0109')
ORDER BY c.name;
