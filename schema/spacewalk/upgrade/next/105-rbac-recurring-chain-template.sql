--
-- Copyright (c) 2026 SUSE LLC
--
-- This software is licensed to you under the GNU General Public License,
-- version 2 (GPLv2). There is NO WARRANTY for this software, express or
-- implied, including the implied warranties of MERCHANTABILITY or FITNESS
-- FOR A PARTICULAR PURPOSE. You should have received a copy of GPLv2
-- along with this software; if not, see
-- http://www.gnu.org/licenses/old-licenses/gpl-2.0.txt.
--
-- SPDX-License-Identifier: GPL-2.0-only
--

INSERT INTO access.namespace (namespace, access_mode, description)
    VALUES ('api.recurring.actionchaintemplate.create', 'W', 'Create a new recurring run of an action chain template.')
    ON CONFLICT (namespace, access_mode) DO NOTHING;
INSERT INTO access.namespace (namespace, access_mode, description)
    VALUES ('api.recurring.actionchaintemplate.update', 'W', 'Update the properties of a recurring run of an action chain template.')
    ON CONFLICT (namespace, access_mode) DO NOTHING;

INSERT INTO access.endpoint (class_method, endpoint, http_method, scope, auth_required)
    VALUES ('com.redhat.rhn.frontend.xmlrpc.recurringaction.RecurringChainTemplateHandler.create', '/manager/api/recurring/actionchaintemplate/create', 'POST', 'A', True)
    ON CONFLICT (endpoint, http_method) DO NOTHING;
INSERT INTO access.endpoint (class_method, endpoint, http_method, scope, auth_required)
    VALUES ('com.redhat.rhn.frontend.xmlrpc.recurringaction.RecurringChainTemplateHandler.update', '/manager/api/recurring/actionchaintemplate/update', 'POST', 'A', True)
    ON CONFLICT (endpoint, http_method) DO NOTHING;

INSERT INTO access.endpointNamespace (namespace_id, endpoint_id)
    SELECT ns.id, ep.id FROM access.namespace ns, access.endpoint ep
    WHERE ns.namespace = 'api.recurring.actionchaintemplate.create' AND ns.access_mode = 'W'
    AND ep.endpoint = '/manager/api/recurring/actionchaintemplate/create' AND ep.http_method = 'POST'
    ON CONFLICT DO NOTHING;
INSERT INTO access.endpointNamespace (namespace_id, endpoint_id)
    SELECT ns.id, ep.id FROM access.namespace ns, access.endpoint ep
    WHERE ns.namespace = 'api.recurring.actionchaintemplate.update' AND ns.access_mode = 'W'
    AND ep.endpoint = '/manager/api/recurring/actionchaintemplate/update' AND ep.http_method = 'POST'
    ON CONFLICT DO NOTHING;

INSERT INTO access.accessGroupNamespace
    SELECT ag.id, ns.id
    FROM access.accessGroup ag, access.namespace ns
    WHERE ns.namespace IN (
        'api.recurring.actionchaintemplate.create',
        'api.recurring.actionchaintemplate.update'
    )
    ON CONFLICT DO NOTHING;
