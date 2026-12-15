# Copyright (c) 2026 SUSE LLC
# SPDX-License-Identifier: MIT
#
# This feature can cause failures in:
# If the hub-peripheral registration fails:
# - features/hub/srv_hub_channel_synchronization.feature
# - features/hub/srv_hub_token_registration.feature
# - features/hub/srv_hub_token_lifecycle.feature
# - features/hub/srv_hub_xmlrpc_operations.feature
# - features/hub/srv_hub_reporting.feature
# - features/hub/srv_hub_grafana_setup.feature
# - features/hub/srv_hub_issv2_export_import.feature
# - features/hub/srv_hub_peripheral_as_minion.feature
# - features/hub/srv_hub_minion_on_peripheral.feature
# - features/hub/srv_hub_outage_resilience.feature
# - features/hub/srv_hub_verification_cleanup.feature

@scope_hub
@hub_server_to_server
@peripheral1
Feature: Hub setup and peripheral registration via administrator credentials
  In order to connect peripherals to a hub server
  As an authorized user
  I want to register a peripheral using administrator username and password

  @hub_reference
  Scenario: Generate hub-signed SSL certificates for the peripheral
    When I generate hub-signed SSL certificates for "peripheral1" on hub

  @hub_reference
  Scenario: Transfer the hub-signed SSL certificates to the peripheral
    When I copy the hub-signed SSL certificates for "peripheral1" from hub
    And I trust the hub CA certificate on peripheral1

  @hub_reference
  Scenario: Install the peripheral server with hub-signed certificates
    When I install the peripheral server on peripheral1 using the hub-signed certificates
    And I wait until the server on peripheral1 is ready

  @hub_reference
  Scenario: Apply testsuite configuration to the peripheral server
    When I apply the testsuite configuration on the peripheral server peripheral1
    And I wait until the server on peripheral1 is ready

  @hub_reference
  Scenario: Log in as admin user on hub
    Given I am authorized for the "Admin" section on hub

  @hub_reference
  Scenario: Verify Hub XMLRPC API is accessible on hub
    When I wait until hub.conf exists in the hub xmlrpc container on hub
    Then the Hub XMLRPC API should be running on hub

  @hub_reference
  Scenario: Navigate to Peripherals Configuration on hub
    When I follow the left menu "Admin > Hub Configuration > Peripherals Configuration"
    Then I should see a "Add Peripheral" text

  @hub_reference
  Scenario: Extend hub deployment check - verify container and config
    Then podman container "uyuni-hub-xmlrpc-0" should be running on "hub"
    And the hub.conf on hub should contain the required configuration keys

  @hub_reference
  Scenario: Negative - registration with wrong password is rejected
    When I attempt to register "peripheral1" as peripheral with wrong password
    Then I should see a registration failure error
    And I should not see "peripheral1" in peripherals list

  @hub_reference
  Scenario: Negative - registration with non-admin credentials is rejected
    When I create a non-admin user "hub-test-readonly" with password "TestPass123!" on peripheral1
    And I am authorized for the "Admin" section on hub
    And I attempt to register "peripheral1" as peripheral with username "hub-test-readonly" and password "TestPass123!"
    Then I should see a registration failure error
    And I should not see "peripheral1" in peripherals list

  @hub_reference
  Scenario: Cleanup: delete non-admin test user from peripheral1
    When I delete non-admin user "hub-test-readonly" from peripheral1

  @hub_reference
  Scenario: Register peripheral1 as a peripheral with administrator credentials
    Given I am authorized for the "Admin" section on hub
    When I add "peripheral1" as peripheral using administrator credentials
    And I wait until I see "is currently registered as peripheral of this hub" text
    Then I should see "peripheral1" in peripherals list

  @hub_reference
  Scenario: Verify peripheral appears in system list as a Foreign system
    When I follow the left menu "Systems > System List > All"
    Then I should see "peripheral1" in the system list with "Foreign" system type

  @hub_reference
  Scenario: Verify access token was created on hub after registration
    When I follow the left menu "Admin > Hub Configuration > Access Tokens"
    Then I should see a "Consumed" text
    And I should see "peripheral1" hostname

  @hub_reference
  Scenario: Verify Hub Details are populated on the peripheral
    Given I am authorized for the "Admin" section on peripheral1
    When I follow the left menu "Admin > Hub Configuration > Hub Details"
    Then the Hub Details page on peripheral1 should show the hub FQDN

  @hub_reference
  Scenario: Verify Setup Wizard on peripheral shows managed-by-hub notice
    Given I am authorized for the "Admin" section on peripheral1
    When I follow the left menu "Admin > Setup Wizard > Products"
    And I wait until I see "This server is configured as a Peripheral server in a Hub configuration" text, refreshing the page
    Then I should see a "This server is configured as a Peripheral server in a Hub configuration" text

  @hub_reference
  Scenario: Change page size to 100 per page in admin user
    When I follow the left menu "Home > My Preferences"
    And I select "100" from "pagesize"
    And I click on "Save Preferences"
    Then I should see a "Preferences modified" text

  @hub_reference
  Scenario: Negative - re-registering an already-registered peripheral is rejected
    Given I am authorized for the "Admin" section on hub
    When I add "peripheral1" as peripheral using administrator credentials
    Then I should see a duplicate peripheral registration error
    And I should see "peripheral1" in peripherals list

  Scenario: Cleanup: deregister peripheral1 from hub
    When I unregister "peripheral1" from hub
    Then I should not see "peripheral1" hostname
