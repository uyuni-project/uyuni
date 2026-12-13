# Copyright (c) 2026 SUSE LLC.
# SPDX-License-Identifier: MIT

# The target registry, image and tag come from the controller environment
# (UPGRADE_SERVER_REGISTRY, UPGRADE_SERVER_IMAGE, UPGRADE_SERVER_TAG).
# The documentation names only the tag parameter ('mgradm upgrade podman' in 5.1, 'mgradm upgrade' in 5.2);
# --image with the full registry path is not documented, so the help output is logged to confirm it.

@containerized_server
Feature: Upgrade the containerized server
  In order to get the latest patches
  As the system administrator
  I want to upgrade the server container with mgradm

  Scenario: Log the upgrade parameters of mgradm
    When I log the help output of "mgradm upgrade podman -h" on "server"

  Scenario: Record the images of the server containers before the upgrade
    When I record the image IDs of the containers of the "server" as the baseline

  Scenario: Pull the new server image from the upgrade registry
    When I pull the upgrade image of the server

  Scenario: Upgrade the server containers
    When I upgrade the containers of the "server" to the upgrade registry

  Scenario: Wait until the upgraded server is running
    Then I check the uyuni server is running

  Scenario: The web UI is available after the upgrade
    Given I am authorized for the "Admin" section
    Then I should see a "Overview" text

  Scenario: All the server containers run the upgraded images
    Then all the containers of the "server" should run the upgraded images
