-- SPDX-FileCopyrightText: 2026 Jamal Raza Ansari <asjamalraza@gmail.com>
--
-- SPDX-License-Identifier: GPL-2.0-only

INSERT INTO access.endpoint (class_method, endpoint, http_method, scope, auth_required)
    VALUES ('', '/manager/systems/details/snapshots/create/:sid', 'POST', 'W', True)
    ON CONFLICT (endpoint, http_method) DO NOTHING;

INSERT INTO access.endpoint (class_method, endpoint, http_method, scope, auth_required)
    VALUES ('', '/manager/systems/details/snapshots/delete/:sid', 'POST', 'W', True)
    ON CONFLICT (endpoint, http_method) DO NOTHING;

INSERT INTO access.endpointNamespace (namespace_id, endpoint_id)
    SELECT ns.id, ep.id FROM access.namespace ns, access.endpoint ep
    WHERE ns.namespace = 'systems.snapshots' AND ns.access_mode = 'W'
    AND ep.endpoint = '/manager/systems/details/snapshots/create/:sid' AND ep.http_method = 'POST'
    ON CONFLICT DO NOTHING;

INSERT INTO access.endpointNamespace (namespace_id, endpoint_id)
    SELECT ns.id, ep.id FROM access.namespace ns, access.endpoint ep
    WHERE ns.namespace = 'systems.snapshots' AND ns.access_mode = 'W'
    AND ep.endpoint = '/manager/systems/details/snapshots/delete/:sid' AND ep.http_method = 'POST'
    ON CONFLICT DO NOTHING;
