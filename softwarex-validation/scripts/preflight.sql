\echo 'Existing synthetic CVE rows (must be zero before ingestion):'
SELECT count(*) AS existing_cves
FROM rhnCve
WHERE name IN ('CVE-2099-0101', 'CVE-2099-0102', 'CVE-2099-0103',
               'CVE-2099-0104', 'CVE-2099-0105', 'CVE-2099-0106',
               'CVE-2099-0107', 'CVE-2099-0108', 'CVE-2099-0109');

\echo 'Existing annotations on those CVEs (must be zero before ingestion):'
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
                 'CVE-2099-0107', 'CVE-2099-0108', 'CVE-2099-0109')
ORDER BY c.name;

\echo 'Registered system and installed curl EVR:'
SELECT s.id, s.name, s.cpe, pn.name AS package_name,
       pe.epoch, pe.version, pe.release, pe.type
FROM rhnServer s
JOIN rhnServerPackage sp ON sp.server_id = s.id
JOIN rhnPackageName pn ON pn.id = sp.name_id
JOIN rhnPackageEvr pe ON pe.id = sp.evr_id
WHERE s.id = 1000010002 AND pn.name = 'curl';

\echo 'Existing wrong-package name count (must be zero before ingestion):'
SELECT count(*) AS existing_control_package_names
FROM rhnPackageName WHERE name = 'uyuni-vex-control-absent';

\echo 'Existing reference rows touched by parser lookups/upsert:'
SELECT 'platform' AS kind, id, cpe AS value FROM suseOVALPlatform
WHERE cpe IN ('cpe:/o:opensuse:leap:15.5', 'cpe:/o:opensuse:leap:15.6')
UNION ALL
SELECT 'package', id, name FROM rhnPackageName WHERE name = 'curl'
ORDER BY kind, value;
