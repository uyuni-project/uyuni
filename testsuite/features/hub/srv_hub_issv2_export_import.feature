# Copyright (c) 2026 SUSE LLC
# SPDX-License-Identifier: MIT
#
# Prerequisites: srv_hub_setup_registration.feature must have completed successfully
# (peripheral1 host must be accessible for SSH-based ISS v2 file transfer).
# This feature creates its own channel on hub — it does not depend on channels previously
# synced to the peripheral.

@scope_hub
@hub_server_to_server
@peripheral1
Feature: Hub ISSv2 CLI channel export and import
  In order to distribute content offline between hub and peripheral servers
  As an authorized user
  I want to export a channel from the hub and import it on a peripheral (plan A-09)

  Scenario: Log in as admin user on hub
    Given I am authorized for the "Admin" section on hub

  Scenario: Pre-requisite: org names match on hub and peripheral1 for ISS v2 import
    Given the default organization name on hub and "peripheral1" match

  Scenario: Pre-requisite: inter-server-sync is installed on hub and peripheral1
    Given "inter-server-sync" is installed on both hub and "peripheral1"
    And hub and "peripheral1" have the same MLM version

  Scenario: Pre-requisite: create a custom channel on hub for ISS v2 export
    When I follow the left menu "Software > Manage > Channels"
    And I follow "Create Channel"
    And I enter "ISS v2 Test Channel" as "Channel Name"
    And I enter "iss-v2-test-channel" as "Channel Label"
    And I select "x86_64" from "Architecture"
    And I enter "ISS v2 Test Channel" as "Channel Summary"
    And I click on "Create Channel"
    Then I should see a "Channel ISS v2 Test Channel created" text

  Scenario: Export the test channel from hub using ISS v2
    When I export channel "iss-v2-test-channel" with ISS v2 to "/var/spacewalk/iss-export-hub-test" on hub
    Then "/var/spacewalk/iss-export-hub-test" folder on hub should be ISS v2 export directory

  Scenario: Transfer ISS v2 export from hub to peripheral1
    When I transfer ISS v2 export from hub to "peripheral1"
    Then "/var/spacewalk/iss-export-hub-test" folder on peripheral1 should be ISS v2 export directory

  Scenario: Import ISS v2 data on peripheral1
    When I import data with ISS v2 from "/var/spacewalk/iss-export-hub-test" on peripheral1
    Then channel "iss-v2-test-channel" should exist on peripheral1

  Scenario: Cleanup: delete ISS v2 test channel from hub
    When I follow the left menu "Software > Manage > Channels"
    And I follow "ISS v2 Test Channel"
    And I follow "Delete Channel"
    And I check "unsubscribeSystems"
    And I click on "Delete Channel"
    Then I should see a "ISS v2 Test Channel" text

  Scenario: Cleanup: remove ISS v2 export directory from hub
    When I run "rm -rf /var/spacewalk/iss-export-hub-test" on "hub"
    Then file "/var/spacewalk/iss-export-hub-test" should not exist on "hub"
