-- SPDX-FileCopyrightText: 2026 SUSE LLC
--
-- SPDX-License-Identifier: GPL-2.0-only

-- SCAP content (suseScapContent) is a global object shared across all
-- organizations, unlike SCAP tailoring files and policies, which are
-- org-scoped. Creating, editing, or deleting it must therefore be
-- restricted to the uyuni admin; otherwise a user from any
-- organization could tamper with or delete content used by other
-- organizations' policies. Move the content create/update/delete
-- endpoints off the broadly-granted 'audit.scap.management' namespace
-- onto a new 'audit.scap.content' namespace that is not granted to any
-- access group, matching the 'admin.access' pattern: only the uyuni
-- admin can reach it, via the AuthorizationFilter bypass for that role.
-- Tailoring files and policies stay on 'audit.scap.management', since
-- their write endpoints are already correctly org-scoped.

INSERT INTO access.namespace (namespace, access_mode, description)
    VALUES ('audit.scap.content', 'W',
            'Create, edit, or delete shared SCAP content (uyuni admin only)')
ON CONFLICT (namespace, access_mode) DO NOTHING;

DELETE FROM access.endpointNamespace
    WHERE namespace_id = (
        SELECT id FROM access.namespace
        WHERE namespace = 'audit.scap.management' AND access_mode = 'W'
      )
      AND endpoint_id IN (
        SELECT id FROM access.endpoint
        WHERE (endpoint, http_method) IN (
            ('/manager/audit/scap/content/create', 'GET'),
            ('/manager/audit/scap/content/edit/:id', 'GET'),
            ('/manager/api/audit/scap/content/create', 'POST'),
            ('/manager/api/audit/scap/content/update', 'POST'),
            ('/manager/api/audit/scap/content/delete', 'POST')
          )
      );

INSERT INTO access.endpointNamespace (namespace_id, endpoint_id)
    SELECT ns.id, ep.id FROM access.namespace ns, access.endpoint ep
    WHERE ns.namespace = 'audit.scap.content' AND ns.access_mode = 'W'
      AND (ep.endpoint, ep.http_method) IN (
        ('/manager/audit/scap/content/create', 'GET'),
        ('/manager/audit/scap/content/edit/:id', 'GET'),
        ('/manager/api/audit/scap/content/create', 'POST'),
        ('/manager/api/audit/scap/content/update', 'POST'),
        ('/manager/api/audit/scap/content/delete', 'POST')
      )
ON CONFLICT (endpoint_id, namespace_id) DO NOTHING;

-- Intentionally no access.accessGroupNamespace grant: the uyuni admin
-- reaches 'audit.scap.content' through the AuthorizationFilter bypass,
-- not through a group grant.
