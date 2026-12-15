# Copyright (c) 2026 SUSE LLC
# SPDX-License-Identifier: MIT
#
# This feature should run last in the hub suite — it deregisters peripherals and
# clears hub state, so it will break any subsequent feature that expects the
# peripheral to still be registered.

@scope_hub
@hub_server_to_server
@peripheral1
Feature: Hub peripheral deregistration and state cleanup
  In order to restore a clean state after hub testing
  As an authorized user
  I want to deregister a peripheral from both sides and verify side effects are correct (plan A-10)

  Scenario: Log in as admin user for cleanup
    Given I am authorized for the "Admin" section on hub

  Scenario: Pre-requisite: peripheral1 is registered, sync a channel for deregistration tests
    When I follow the left menu "Admin > Hub Configuration > Peripherals Configuration"
    Then I should see "peripheral1" hostname
    And I configure hub to sync channel "SLE-Product-SLES15-SP7-Pool for x86_64" to peripheral1
    And I am authorized for the "Admin" section on peripheral1
    When I initiate channel sync from peripheral1
    Then I should see a "Successfully scheduled a channels synchronization." text
    And I wait until the channel "sle-product-sles15-sp7-pool-x86_64" has been synced on peripheral1
    Then channel "sle-product-sles15-sp7-pool-x86_64" should exist on peripheral1

  Scenario: Log in as admin user on peripheral1 for deregistration test
    Given I am authorized for the "Admin" section on peripheral1

  Scenario: Deregister peripheral1 from hub initiated on the peripheral side
    When I deregister from hub on peripheral1
    Then the Hub Details page on peripheral1 should be empty

  Scenario: Verify peripheral1 no longer appears in hub peripherals list after peripheral-side deregistration
    Given I am authorized for the "Admin" section on hub
    Then I should not see "peripheral1" in peripherals list on hub

  Scenario: Verify previously synced channels still exist on peripheral1 after deregistration
    Then channel "sle-product-sles15-sp7-pool-x86_64" should exist on peripheral1

  Scenario: Re-register peripheral1 to hub successfully after peripheral-side deregistration
    Given I am authorized for the "Admin" section on hub
    When I add "peripheral1" as peripheral using administrator credentials
    And I wait until I see "is currently registered as peripheral of this hub" text
    Then I should see "peripheral1" in peripherals list

  Scenario: Deregister peripheral1 from hub side to verify hub-initiated path
    When I unregister "peripheral1" from hub
    Then I should not see "peripheral1" hostname

  Scenario: Verify peripheral1 no longer appears in peripherals list after hub-side deregistration
    When I follow the left menu "Admin > Hub Configuration > Peripherals Configuration"
    Then I should not see "peripheral1" hostname

  # sle_minion was moved to peripheral1 by srv_hub_minion_on_peripheral.feature and removed by srv_hub_reporting.feature
  @sle_minion
  Scenario: Move sle_minion back to the hub
    Given I am authorized for the "Admin" section on hub
    When I bootstrap "sle_minion" as a Salt minion of hub using activation key "1-SUSE-KEY-x86_64"
    And I wait until onboarding is completed for "sle_minion"
    Then I should see "sle_minion" registered on server
