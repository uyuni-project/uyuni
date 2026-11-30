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
    VALUES ('api.actionchaintemplate.create', 'W', 'Create an action chain template.')
    ON CONFLICT (namespace, access_mode) DO NOTHING;
INSERT INTO access.namespace (namespace, access_mode, description)
    VALUES ('api.actionchaintemplate.delete', 'W', 'Delete an action chain template.')
    ON CONFLICT (namespace, access_mode) DO NOTHING;
INSERT INTO access.namespace (namespace, access_mode, description)
    VALUES ('api.actionchaintemplate.get_details', 'R', 'Get an action chain template.')
    ON CONFLICT (namespace, access_mode) DO NOTHING;
INSERT INTO access.namespace (namespace, access_mode, description)
    VALUES ('api.actionchaintemplate.list_templates', 'R', 'List the action chain templates of the organization.')
    ON CONFLICT (namespace, access_mode) DO NOTHING;
INSERT INTO access.namespace (namespace, access_mode, description)
    VALUES ('api.actionchaintemplate.run', 'W', 'Run an action chain template on its target systems.')
    ON CONFLICT (namespace, access_mode) DO NOTHING;
INSERT INTO access.namespace (namespace, access_mode, description)
    VALUES ('api.actionchaintemplate.run_on_systems', 'W', 'Run an action chain template on the given systems.')
    ON CONFLICT (namespace, access_mode) DO NOTHING;
INSERT INTO access.namespace (namespace, access_mode, description)
    VALUES ('api.actionchaintemplate.update', 'W', 'Replace label, steps and targets of an action chain template.')
    ON CONFLICT (namespace, access_mode) DO NOTHING;

INSERT INTO access.endpoint (class_method, endpoint, http_method, scope, auth_required)
    VALUES ('com.redhat.rhn.frontend.xmlrpc.chaintemplate.ActionChainTemplateHandler.create', '/manager/api/actionchaintemplate/create', 'POST', 'A', True)
    ON CONFLICT (endpoint, http_method) DO NOTHING;
INSERT INTO access.endpoint (class_method, endpoint, http_method, scope, auth_required)
    VALUES ('com.redhat.rhn.frontend.xmlrpc.chaintemplate.ActionChainTemplateHandler.delete', '/manager/api/actionchaintemplate/delete', 'POST', 'A', True)
    ON CONFLICT (endpoint, http_method) DO NOTHING;
INSERT INTO access.endpoint (class_method, endpoint, http_method, scope, auth_required)
    VALUES ('com.redhat.rhn.frontend.xmlrpc.chaintemplate.ActionChainTemplateHandler.getDetails', '/manager/api/actionchaintemplate/getDetails', 'GET', 'A', True)
    ON CONFLICT (endpoint, http_method) DO NOTHING;
INSERT INTO access.endpoint (class_method, endpoint, http_method, scope, auth_required)
    VALUES ('com.redhat.rhn.frontend.xmlrpc.chaintemplate.ActionChainTemplateHandler.listTemplates', '/manager/api/actionchaintemplate/listTemplates', 'GET', 'A', True)
    ON CONFLICT (endpoint, http_method) DO NOTHING;
INSERT INTO access.endpoint (class_method, endpoint, http_method, scope, auth_required)
    VALUES ('com.redhat.rhn.frontend.xmlrpc.chaintemplate.ActionChainTemplateHandler.run', '/manager/api/actionchaintemplate/run', 'POST', 'A', True)
    ON CONFLICT (endpoint, http_method) DO NOTHING;
INSERT INTO access.endpoint (class_method, endpoint, http_method, scope, auth_required)
    VALUES ('com.redhat.rhn.frontend.xmlrpc.chaintemplate.ActionChainTemplateHandler.runOnSystems', '/manager/api/actionchaintemplate/runOnSystems', 'POST', 'A', True)
    ON CONFLICT (endpoint, http_method) DO NOTHING;
INSERT INTO access.endpoint (class_method, endpoint, http_method, scope, auth_required)
    VALUES ('com.redhat.rhn.frontend.xmlrpc.chaintemplate.ActionChainTemplateHandler.update', '/manager/api/actionchaintemplate/update', 'POST', 'A', True)
    ON CONFLICT (endpoint, http_method) DO NOTHING;

INSERT INTO access.endpointNamespace (namespace_id, endpoint_id)
    SELECT ns.id, ep.id FROM access.namespace ns, access.endpoint ep
    WHERE ns.namespace = 'api.actionchaintemplate.create' AND ns.access_mode = 'W'
    AND ep.endpoint = '/manager/api/actionchaintemplate/create' AND ep.http_method = 'POST'
    ON CONFLICT DO NOTHING;
INSERT INTO access.endpointNamespace (namespace_id, endpoint_id)
    SELECT ns.id, ep.id FROM access.namespace ns, access.endpoint ep
    WHERE ns.namespace = 'api.actionchaintemplate.delete' AND ns.access_mode = 'W'
    AND ep.endpoint = '/manager/api/actionchaintemplate/delete' AND ep.http_method = 'POST'
    ON CONFLICT DO NOTHING;
INSERT INTO access.endpointNamespace (namespace_id, endpoint_id)
    SELECT ns.id, ep.id FROM access.namespace ns, access.endpoint ep
    WHERE ns.namespace = 'api.actionchaintemplate.get_details' AND ns.access_mode = 'R'
    AND ep.endpoint = '/manager/api/actionchaintemplate/getDetails' AND ep.http_method = 'GET'
    ON CONFLICT DO NOTHING;
INSERT INTO access.endpointNamespace (namespace_id, endpoint_id)
    SELECT ns.id, ep.id FROM access.namespace ns, access.endpoint ep
    WHERE ns.namespace = 'api.actionchaintemplate.list_templates' AND ns.access_mode = 'R'
    AND ep.endpoint = '/manager/api/actionchaintemplate/listTemplates' AND ep.http_method = 'GET'
    ON CONFLICT DO NOTHING;
INSERT INTO access.endpointNamespace (namespace_id, endpoint_id)
    SELECT ns.id, ep.id FROM access.namespace ns, access.endpoint ep
    WHERE ns.namespace = 'api.actionchaintemplate.run' AND ns.access_mode = 'W'
    AND ep.endpoint = '/manager/api/actionchaintemplate/run' AND ep.http_method = 'POST'
    ON CONFLICT DO NOTHING;
INSERT INTO access.endpointNamespace (namespace_id, endpoint_id)
    SELECT ns.id, ep.id FROM access.namespace ns, access.endpoint ep
    WHERE ns.namespace = 'api.actionchaintemplate.run_on_systems' AND ns.access_mode = 'W'
    AND ep.endpoint = '/manager/api/actionchaintemplate/runOnSystems' AND ep.http_method = 'POST'
    ON CONFLICT DO NOTHING;
INSERT INTO access.endpointNamespace (namespace_id, endpoint_id)
    SELECT ns.id, ep.id FROM access.namespace ns, access.endpoint ep
    WHERE ns.namespace = 'api.actionchaintemplate.update' AND ns.access_mode = 'W'
    AND ep.endpoint = '/manager/api/actionchaintemplate/update' AND ep.http_method = 'POST'
    ON CONFLICT DO NOTHING;

-- Namespace: actionchaintemplate
-- Permit to all
INSERT INTO access.accessGroupNamespace
    SELECT ag.id, ns.id
    FROM access.accessGroup ag, access.namespace ns
    WHERE ns.namespace IN (
        'api.actionchaintemplate.create',
        'api.actionchaintemplate.delete',
        'api.actionchaintemplate.get_details',
        'api.actionchaintemplate.list_templates',
        'api.actionchaintemplate.run',
        'api.actionchaintemplate.run_on_systems',
        'api.actionchaintemplate.update'
    )
    ON CONFLICT DO NOTHING;
