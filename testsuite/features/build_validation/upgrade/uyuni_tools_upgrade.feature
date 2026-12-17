# Copyright (c) 2026 SUSE LLC.
# SPDX-License-Identifier: MIT

# Upgrade the uyuni-tools before the containers, as the documentation asks.
# The new packages come from the repositories in UPGRADE_SERVER_TOOLS_REPO and UPGRADE_PROXY_TOOLS_REPO.

@containerized_server
Feature: Upgrade the uyuni-tools
  In order to upgrade the containers with the latest tools
  As the system administrator
  I want to upgrade mgradm on the server and mgrpxy on the proxy

  Scenario: Upgrade the mgradm package on the server
    When I update the uyuni-tools package of the "server" from the upgrade tools repository
    And I remove the upgrade tools repository on "server"

@transactional_server
  Scenario: Reboot the server to activate the new mgradm
    When I reboot the "server" host through SSH, waiting until it comes back

  Scenario: Check the mgradm version
    Then the uyuni-tools package of the "server" should be upgraded
    And I run "mgradm --version" on "server" outside the container with logging

@proxy
  Scenario: Upgrade the mgrpxy package on the proxy
    When I update the uyuni-tools package of the "proxy" from the upgrade tools repository
    And I remove the upgrade tools repository on "proxy"

@proxy
@transactional_proxy
  Scenario: Reboot the proxy to activate the new mgrpxy
    When I reboot the "proxy" host through SSH, waiting until it comes back

@proxy
  Scenario: Check the mgrpxy version
    Then the uyuni-tools package of the "proxy" should be upgraded
    And I run "mgrpxy --version" on "proxy" outside the container with logging
