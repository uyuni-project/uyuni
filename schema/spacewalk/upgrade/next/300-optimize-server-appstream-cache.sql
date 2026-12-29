-- SPDX-FileCopyrightText: 2026 SUSE LLC
--
-- SPDX-License-Identifier: GPL-2.0-only

CREATE OR REPLACE FUNCTION rhn_server.update_needed_cache(
        server_id_in in numeric
	) returns void as $$
    begin
      delete from rhnServerNeededCache
        where server_id = server_id_in;
      create temp table if not exists tmp_hidden_packages on commit drop as
        select pid from suseServerAppStreamHiddenPackagesView where sid = server_id_in
        with no data;
      insert into tmp_hidden_packages (pid)
        WITH subscribed_channels AS MATERIALIZED (
            SELECT channel_id
            FROM rhnServerChannel
            WHERE server_id = server_id_in
        ), server_streams AS MATERIALIZED (
            SELECT name, stream, arch, context
            FROM suseServerAppStream
            WHERE server_id = server_id_in
        ), api_package_names AS MATERIALIZED (
            -- Historical versions can expose the same RPM name many times.
            SELECT DISTINCT pn.id AS name_id
            FROM server_streams s
            JOIN suseAppStream m
              ON m.name = s.name AND m.stream = s.stream AND m.arch = s.arch
            JOIN suseAppStreamApi api ON api.module_id = m.id
            JOIN rhnPackageName pn ON pn.name = api.rpm
        ), enabled_packages AS MATERIALIZED (
            SELECT DISTINCT package_id
            FROM suseServerAppStreamPackageView
            WHERE server_id = server_id_in
        ), hidden_packages AS MATERIALIZED (
            SELECT mp.package_id AS pid
            FROM subscribed_channels ch
            JOIN suseAppStream m ON m.channel_id = ch.channel_id
            JOIN suseAppStreamPackage mp ON mp.module_id = m.id
            WHERE NOT EXISTS (
                SELECT 1
                FROM server_streams s
                WHERE s.name = m.name AND s.stream = m.stream
                  AND s.arch = m.arch AND s.context = m.context
            )
            UNION
            SELECT pkg.id AS pid
            FROM api_package_names n
            JOIN rhnPackage pkg ON pkg.name_id = n.name_id
            WHERE EXISTS (
                SELECT 1
                FROM rhnChannelPackage cp
                JOIN subscribed_channels ch ON ch.channel_id = cp.channel_id
                WHERE cp.package_id = pkg.id
            )
            AND NOT EXISTS (
                SELECT 1
                FROM enabled_packages ep
                WHERE ep.package_id = pkg.id
            )
        )
        select pid from hidden_packages;
      analyze tmp_hidden_packages;
      create index on tmp_hidden_packages(pid);

      insert into rhnServerNeededCache
             (server_id, errata_id, package_id, channel_id)
      select distinct sp.server_id, x.errata_id, p.id, x.channel_id
        FROM (SELECT sp_sp.server_id, sp_sp.name_id,
                     sp_sp.package_arch_id, max(sp_pe.evr) AS max_evr
                FROM rhnServerPackage sp_sp
                join rhnPackageEvr sp_pe ON sp_pe.id = sp_sp.evr_id
               GROUP BY sp_sp.server_id, sp_sp.name_id, sp_sp.package_arch_id) sp
        join susePackageExcludingPartOfPtf p ON p.name_id = sp.name_id
        join rhnPackageEvr pe ON pe.id = p.evr_id AND (sp.max_evr).type = (pe.evr).type AND sp.max_evr < pe.evr
        join rhnPackageUpgradeArchCompat puac
             ON puac.package_arch_id = sp.package_arch_id
            AND puac.package_upgrade_arch_id = p.package_arch_id
        join rhnServerChannel sc ON sc.server_id = sp.server_id
        join rhnChannelPackage cp ON cp.package_id = p.id
                 AND cp.channel_id = sc.channel_id
        left join (SELECT ep.errata_id, ce.channel_id, ep.package_id
                     FROM rhnChannelErrata ce
                     join rhnErrataPackage ep
                      ON ep.errata_id = ce.errata_id
                     join rhnServerChannel sc_sc
                      ON sc_sc.channel_id = ce.channel_id
                    WHERE sc_sc.server_id = server_id_in) x
          ON x.channel_id = sc.channel_id AND x.package_id = cp.package_id
        left join rhnErrata e on x.errata_id = e.id
        where sp.server_id = server_id_in
          and (x.errata_id IS NULL or e.advisory_status != 'retracted')
          and NOT EXISTS (SELECT 1 FROM tmp_hidden_packages WHERE pid = p.id);
      drop table tmp_hidden_packages;
	end$$ language plpgsql;
