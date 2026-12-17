SELECT 'synthetic_cves' AS check_name, count(*) AS remaining
FROM rhnCve WHERE name LIKE 'CVE-2099-01%'
UNION ALL
SELECT 'synthetic_annotations', count(*)
FROM suseVEXAnnotations a JOIN rhnCve c ON c.id = a.cve_id
WHERE c.name LIKE 'CVE-2099-01%'
UNION ALL
SELECT 'control_package_names', count(*)
FROM rhnPackageName WHERE name = 'uyuni-vex-control-absent';

SELECT s.id, s.name, s.cpe, pn.id AS package_id,
       pe.epoch, pe.version, pe.release, pe.type
FROM rhnServer s
JOIN rhnServerPackage sp ON sp.server_id = s.id
JOIN rhnPackageName pn ON pn.id = sp.name_id
JOIN rhnPackageEvr pe ON pe.id = sp.evr_id
WHERE s.id = 1000010002 AND pn.name = 'curl';

SELECT id, cpe FROM suseOVALPlatform
WHERE id IN (16, 108) ORDER BY id;
