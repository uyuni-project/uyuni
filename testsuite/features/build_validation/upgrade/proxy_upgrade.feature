# Copyright (c) 2026 SUSE LLC.
# SPDX-License-Identifier: MIT

# The target registry and tag come from the controller environment (UPGRADE_PROXY_REGISTRY, UPGRADE_PROXY_TAG).

# The documentation names only the tag parameter ('mgrpxy upgrade podman' in 5.1, 'mgrpxy upgrade' in 5.2);
# --registry is not documented, so the help output is logged to confirm it.

@containerized_server
@scope_containerized_proxy
@proxy
Feature: Upgrade the containerized proxy
  In order to get the latest patches
  As the system administrator
  I want to upgrade the proxy containers with mgrpxy

  Scenario: Log the upgrade parameters of mgrpxy
    When I log the help output of "mgrpxy upgrade podman -h" on "proxy"

  Scenario: Record the images of the proxy containers before the upgrade
    When I record the image IDs of the containers of the "proxy" as the baseline

  Scenario: Upgrade the proxy containers
    When I upgrade the containers of the "proxy" to the upgrade registry

  Scenario: Wait until the upgraded proxy services are active
    When I wait until "uyuni-proxy-pod" service is active on "proxy"
    And I wait until "uyuni-proxy-httpd" service is active on "proxy"
    And I wait until "uyuni-proxy-salt-broker" service is active on "proxy"
    And I wait until "uyuni-proxy-squid" service is active on "proxy"
    And I wait until "uyuni-proxy-ssh" service is active on "proxy"
    And I wait until "uyuni-proxy-tftpd" service is active on "proxy"
    And I check that "proxy" host is listening on TCP port "8022"
    And I check that "proxy" host is listening on TCP port "80"
    And I check that "proxy" host is listening on TCP port "443"
    And I visit "Proxy" endpoint of this "proxy"

  Scenario: Podman containers of the proxy are running
    Then podman container "uyuni-proxy-httpd" should be running on "proxy"
    And podman container "uyuni-proxy-salt-broker" should be running on "proxy"
    And podman container "uyuni-proxy-squid" should be running on "proxy"
    And podman container "uyuni-proxy-ssh" should be running on "proxy"
    And podman container "uyuni-proxy-tftpd" should be running on "proxy"

  Scenario: All the proxy containers run the upgraded images
    Then all the containers of the "proxy" should run the upgraded images

  Scenario: Log in as admin user
    Given I am authorized for the "Admin" section

  Scenario: The proxy is still registered on the server
    When I follow the left menu "Systems"
    And I wait until I see the name of "proxy", refreshing the page
