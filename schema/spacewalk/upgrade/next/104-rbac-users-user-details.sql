-- SPDX-FileCopyrightText: 2026 SUSE LLC
--
-- SPDX-License-Identifier: GPL-2.0-only

-- Replace the Struts endpoints of the user administration details page with the Spark ones
INSERT INTO access.endpoint (class_method, endpoint, http_method, scope, auth_required)
    SELECT '', '/manager/users/user-details', 'GET', 'W', True
    WHERE NOT EXISTS (SELECT 1 FROM access.endpoint WHERE endpoint = '/manager/users/user-details' AND http_method = 'GET');
INSERT INTO access.endpoint (class_method, endpoint, http_method, scope, auth_required)
    SELECT '', '/manager/api/users/user-details', 'POST', 'W', True
    WHERE NOT EXISTS (SELECT 1 FROM access.endpoint WHERE endpoint = '/manager/api/users/user-details' AND http_method = 'POST');

INSERT INTO access.endpointNamespace (namespace_id, endpoint_id)
    SELECT ns.id, ep.id FROM access.namespace ns, access.endpoint ep
    WHERE ns.namespace = 'users.details' AND ns.access_mode = 'R'
    AND ep.endpoint = '/manager/users/user-details' AND ep.http_method = 'GET'
    ON CONFLICT DO NOTHING;
INSERT INTO access.endpointNamespace (namespace_id, endpoint_id)
    SELECT ns.id, ep.id FROM access.namespace ns, access.endpoint ep
    WHERE ns.namespace = 'users.details' AND ns.access_mode = 'W'
    AND ep.endpoint = '/manager/api/users/user-details' AND ep.http_method = 'POST'
    ON CONFLICT DO NOTHING;

DELETE FROM access.endpoint
    WHERE endpoint IN ('/users/UserDetails.do', '/users/UserDetailsSubmit.do')
    AND scope = 'W';
