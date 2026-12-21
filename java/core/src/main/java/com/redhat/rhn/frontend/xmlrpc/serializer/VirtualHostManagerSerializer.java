/*
 * Copyright (c) 2015 SUSE LLC
 *
 * This software is licensed to you under the GNU General Public License,
 * version 2 (GPLv2). There is NO WARRANTY for this software, express or
 * implied, including the implied warranties of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. You should have received a copy of GPLv2
 * along with this software; if not, see
 * http://www.gnu.org/licenses/old-licenses/gpl-2.0.txt.
 *
 * SPDX-License-Identifier: GPL-2.0-only
 *
 * Red Hat trademarks are not licensed under GPLv2. No permission is
 * granted to use or replicate Red Hat trademarks that are incorporated
 * in this software or its documentation.
 */

package com.redhat.rhn.frontend.xmlrpc.serializer;

import com.redhat.rhn.domain.server.virtualhostmanager.VirtualHostManager;
import com.redhat.rhn.domain.server.virtualhostmanager.VirtualHostManagerFactory;

import com.suse.manager.api.ApiResponseSerializer;
import com.suse.manager.api.SerializationBuilder;
import com.suse.manager.api.SerializedApiResponse;

import org.apache.commons.lang3.StringUtils;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Serializer for VirtualHostManager class.
 * The content of the "config" struct is dynamic.
 *
 * @apidoc.doc
 *  #struct_begin("virtual host manager")
 *      #prop("string", "label")
 *      #prop("int", "org_id")
 *      #prop("string", "gatherer_module")
 *      #prop("struct", "configs")
 *  #struct_end()
 */
public class VirtualHostManagerSerializer extends ApiResponseSerializer<VirtualHostManager> {

    private static final String SECRET_CONFIG_MASK = "********";
    private static final Set<String> SECRET_CONFIG_PARAMETERS = Set.of(
            "secret_access_key",   // AmazonEC2
            "secret_key",          // Azure
            "password",            // Fallback if a module stores password in config
            "passphrase",          // SSH / key-based modules
            "token",               // STS / Kubernetes / bearer token modules
            "private_key",         // Inline PEM/JSON key modules
            "client_key",          // Legacy Kubernetes module (< 1.0.17)
            "kubeconfig",          // Kubernetes internal server file path / embedded certs
            // Common credential parameter names, kept as a precaution
            "client_secret",       // OAuth2 client credentials
            "api_key",             // API key authentication
            "api_secret",          // API key/secret pairs
            "api_token",           // API token authentication
            "auth_token",          // Generic authentication token
            "access_token",        // OAuth2 access token
            "refresh_token",       // OAuth2 refresh token
            "bearer_token",        // HTTP bearer authentication
            "signing_key",         // Request signing key
            "sas_token",           // Azure Shared Access Signature
            "keystore_password",   // Java keystore
            "truststore_password"  // Java truststore
    );

    @Override
    public Class<VirtualHostManager> getSupportedClass() {
        return VirtualHostManager.class;
    }

    @Override
    public SerializedApiResponse serialize(VirtualHostManager src) {
        return new SerializationBuilder()
                .add("label", src.getLabel())
                .add("org_id", src.getOrg().getId())
                .add("gatherer_module", src.getGathererModule())
                .add("configs", generateConfigs(src))
                .build();
    }

    /**
     * Returns a map containing with Virtual Host Manager's configs and
     * username (if managers credentials exists).
     * @param manager - Virtual Host Manager
     */
    private Map<String, String> generateConfigs(VirtualHostManager manager) {
        Map<String, String> result = new HashMap<>();

        // fill user name if manager has credentials
        if (manager.getCredentials() != null &&
                !StringUtils.isEmpty(manager.getCredentials().getUsername())) {
            result.put(VirtualHostManagerFactory.CONFIG_USER,
                    manager.getCredentials().getUsername());
        }

        // fill configs map
        if (manager.getConfigs() != null) {
            manager.getConfigs().forEach(
                config -> result.put(
                        config.getParameter(),
                        isSecretConfig(config.getParameter()) ? SECRET_CONFIG_MASK : config.getValue()
                )
            );
        }

        return result;
    }

    private static boolean isSecretConfig(String parameter) {
        return SECRET_CONFIG_PARAMETERS.contains(parameter.toLowerCase(Locale.ROOT));
    }
}
