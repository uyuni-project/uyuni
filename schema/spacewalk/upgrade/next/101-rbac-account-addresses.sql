-- SPDX-FileCopyrightText: 2026 SUSE LLC
--
-- SPDX-License-Identifier: GPL-2.0-only

-- Replace the Struts endpoint of the addresses page with the Spark one
INSERT INTO access.endpoint (class_method, endpoint, http_method, scope, auth_required)
    SELECT '', '/manager/account/addresses', 'GET', 'W', True
    WHERE NOT EXISTS (SELECT 1 FROM access.endpoint WHERE endpoint = '/manager/account/addresses' AND http_method = 'GET');

INSERT INTO access.endpointNamespace (namespace_id, endpoint_id)
    SELECT ns.id, ep.id FROM access.namespace ns, access.endpoint ep
    WHERE ns.namespace = 'home.account.address' AND ns.access_mode = 'R'
    AND ep.endpoint = '/manager/account/addresses' AND ep.http_method = 'GET'
    ON CONFLICT DO NOTHING;

DELETE FROM access.endpoint
    WHERE endpoint = '/account/Addresses.do'
    AND scope = 'W';
