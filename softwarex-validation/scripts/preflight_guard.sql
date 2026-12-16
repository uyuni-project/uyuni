\set ON_ERROR_STOP on
DO $$
BEGIN
    IF (SELECT count(*) FROM rhnCve WHERE name LIKE 'CVE-2099-01%') <> 0 THEN
        RAISE EXCEPTION 'Synthetic CVEs already exist; refusing validation';
    END IF;
    IF (SELECT count(*) FROM rhnPackageName
        WHERE name = 'uyuni-vex-control-absent') <> 0 THEN
        RAISE EXCEPTION 'Control package already exists; refusing validation';
    END IF;
    IF (SELECT count(*) FROM rhnServer s
        JOIN rhnServerPackage sp ON sp.server_id = s.id
        JOIN rhnPackageName pn ON pn.id = sp.name_id
        JOIN rhnPackageEvr pe ON pe.id = sp.evr_id
        WHERE s.id = 1000010002 AND s.name = 'leap156-eval'
          AND s.cpe = 'cpe:/o:opensuse:leap:15.6'
          AND pn.name = 'curl' AND pe.epoch IS NULL
          AND pe.version = '8.14.1' AND pe.release = '150600.4.40.1'
          AND pe.type = 'rpm') <> 1 THEN
        RAISE EXCEPTION 'Registered target or curl EVR differs from recorded run';
    END IF;
END $$;
