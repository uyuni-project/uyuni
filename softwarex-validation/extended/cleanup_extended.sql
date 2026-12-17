\set ON_ERROR_STOP on
BEGIN;
-- Remove only the synthetic rows of the extended battery (CVE-2099-1001 .. CVE-2099-1120).
DELETE FROM suseVEXAnnotations
WHERE cve_id IN (SELECT id FROM rhnCve WHERE name LIKE 'CVE-2099-1%');
DELETE FROM rhnCve WHERE name LIKE 'CVE-2099-1%';
DELETE FROM rhnPackageName pn
WHERE pn.name = 'uyuni-vex-ext-absent'
  AND NOT EXISTS (SELECT 1 FROM suseVEXAnnotations a WHERE a.package_name = pn.id);
COMMIT;

SELECT 'extended_cves' AS check_name, count(*) AS remaining
FROM rhnCve WHERE name LIKE 'CVE-2099-1%'
UNION ALL
SELECT 'extended_annotations', count(*)
FROM suseVEXAnnotations a JOIN rhnCve c ON c.id = a.cve_id WHERE c.name LIKE 'CVE-2099-1%'
UNION ALL
SELECT 'extended_control_package', count(*)
FROM rhnPackageName WHERE name = 'uyuni-vex-ext-absent';
