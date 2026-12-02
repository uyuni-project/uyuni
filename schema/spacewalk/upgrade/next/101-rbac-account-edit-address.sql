-- SPDX-FileCopyrightText: 2026 SUSE LLC
--
-- SPDX-License-Identifier: GPL-2.0-only

-- Replace the Struts endpoints of the edit address page with the Spark ones
INSERT INTO access.endpoint (class_method, endpoint, http_method, scope, auth_required)
    SELECT '', '/manager/account/edit-address', 'GET', 'W', True
    WHERE NOT EXISTS (SELECT 1 FROM access.endpoint WHERE endpoint = '/manager/account/edit-address' AND http_method = 'GET');
INSERT INTO access.endpoint (class_method, endpoint, http_method, scope, auth_required)
    SELECT '', '/manager/api/account/edit-address', 'POST', 'W', True
    WHERE NOT EXISTS (SELECT 1 FROM access.endpoint WHERE endpoint = '/manager/api/account/edit-address' AND http_method = 'POST');

INSERT INTO access.endpointNamespace (namespace_id, endpoint_id)
    SELECT ns.id, ep.id FROM access.namespace ns, access.endpoint ep
    WHERE ns.namespace = 'home.account.address' AND ns.access_mode = 'W'
    AND ep.endpoint = '/manager/account/edit-address' AND ep.http_method = 'GET'
    ON CONFLICT DO NOTHING;
INSERT INTO access.endpointNamespace (namespace_id, endpoint_id)
    SELECT ns.id, ep.id FROM access.namespace ns, access.endpoint ep
    WHERE ns.namespace = 'home.account.address' AND ns.access_mode = 'W'
    AND ep.endpoint = '/manager/api/account/edit-address' AND ep.http_method = 'POST'
    ON CONFLICT DO NOTHING;

DELETE FROM access.endpoint
    WHERE endpoint = '/account/EditAddress.do'
    AND scope = 'W';

DELETE FROM access.endpoint
    WHERE endpoint = '/account/EditAddressSubmit.do'
    AND scope = 'W';
