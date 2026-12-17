\set ON_ERROR_STOP on
BEGIN;

-- Preflight captured zero pre-existing CVEs in this reserved range. Abort if
-- the experiment's exact footprint has changed before removing anything.
DO $$
BEGIN
    IF (SELECT count(*) FROM rhnCve WHERE name IN
        ('CVE-2099-0101', 'CVE-2099-0102', 'CVE-2099-0103',
         'CVE-2099-0104', 'CVE-2099-0105', 'CVE-2099-0106',
         'CVE-2099-0108', 'CVE-2099-0109')) <> 8 THEN
        RAISE EXCEPTION 'Unexpected synthetic CVE count; refusing cleanup';
    END IF;
    IF (SELECT count(*) FROM suseVEXAnnotations a JOIN rhnCve c ON c.id = a.cve_id
        WHERE c.name IN
        ('CVE-2099-0101', 'CVE-2099-0102', 'CVE-2099-0103',
         'CVE-2099-0104', 'CVE-2099-0105', 'CVE-2099-0106',
         'CVE-2099-0108', 'CVE-2099-0109')) <> 8 THEN
        RAISE EXCEPTION 'Unexpected synthetic annotation count; refusing cleanup';
    END IF;
    IF (SELECT count(*) FROM rhnPackageName
        WHERE id = 140019 AND name = 'uyuni-vex-control-absent') <> 1 THEN
        RAISE EXCEPTION 'Control package identity changed; refusing cleanup';
    END IF;
END $$;

DELETE FROM suseVEXAnnotations
WHERE cve_id IN (SELECT id FROM rhnCve WHERE name IN
    ('CVE-2099-0101', 'CVE-2099-0102', 'CVE-2099-0103',
     'CVE-2099-0104', 'CVE-2099-0105', 'CVE-2099-0106',
     'CVE-2099-0108', 'CVE-2099-0109'));

DELETE FROM rhnCve WHERE name IN
    ('CVE-2099-0101', 'CVE-2099-0102', 'CVE-2099-0103',
     'CVE-2099-0104', 'CVE-2099-0105', 'CVE-2099-0106',
     'CVE-2099-0108', 'CVE-2099-0109');

DELETE FROM rhnPackageName
WHERE id = 140019 AND name = 'uyuni-vex-control-absent';

COMMIT;
