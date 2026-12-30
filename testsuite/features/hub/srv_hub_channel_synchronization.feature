# Copyright (c) 2026 SUSE LLC
# SPDX-License-Identifier: MIT
#
# This feature can cause failures in:
# If channel synchronization from hub to peripheral fails:
# - features/hub/srv_hub_minion_on_peripheral.feature
# - features/hub/srv_hub_outage_resilience.feature

@scope_hub
@hub_server_to_server
@peripheral1
Feature: Hub ISSv3 channel synchronization to peripheral
  In order to distribute content from a hub to peripheral servers
  As an authorized user
  I want to synchronize channels via the hub UI and peripheral UI (plan A-06)

  Scenario: Log in as admin user for channel sync tests
    Given I am authorized for the "Admin" section on hub

  Scenario: Pre-requisite: peripheral1 is registered as peripheral for channel sync tests
    When I follow the left menu "Admin > Hub Configuration > Peripherals Configuration"
    Then I should see "peripheral1" hostname

  Scenario: Clone a channel on hub for sync testing
    When I follow the left menu "Software > Manage > Channels"
    And I follow "Clone Channel"
    And I select "Fake-RPM-SUSE-Channel" as the origin channel
    And I choose "original"
    And I click on "Clone Channel"
    And I enter "Fake-Clone-RPM-SLES15SP7-Channel" as "Channel Name"
    And I should see a "Create Software Channel" text
    And I should see a "Original state of the channel" text
    And I click on "Clone Channel"
    Then I should see a "Fake-Clone-RPM-SLES15SP7-Channel" text

  Scenario: Verify cloned channel has packages
    When I follow the left menu "Software > Manage > Channels"
    And I follow "Fake-Clone-RPM-SLES15SP7-Channel"
    And I follow "Patches" in the content area
    And I follow "List/Remove Patches"
    Then I should see a "There are no patches associated with this channel." text

  Scenario: Configure cloned channel sync from hub to peripheral1 via hub UI
    When I configure hub to sync channel "Fake-Clone-RPM-SLES15SP7-Channel" to peripheral1
    # workaround: https://bugzilla.suse.com/show_bug.cgi?id=1271703
    Then I should see a "Channels synced correctly to peripheral!" text

  Scenario: Wait for the cloned channel metadata to be generated on the hub
    When I wait until the repository metadata of channel "clone-fake-rpm-suse-channel" is generated on the hub

  Scenario: Trigger channel sync from hub to peripheral1
    Given I am authorized for the "Admin" section on peripheral1
    When I initiate channel sync from peripheral1
    Then I should see a "Successfully scheduled a channels synchronization." text

  Scenario: Wait for cloned channel to appear on peripheral1
    When I wait until the channel "clone-fake-rpm-suse-channel" has been synced on peripheral1
    Then channel "clone-fake-rpm-suse-channel" should exist on peripheral1

  Scenario: Verify cloned channel on peripheral1 has expected packages
    Then channel "clone-fake-rpm-suse-channel" on peripheral1 should have "3" packages

  Scenario: Sync the SLES 15 SP7 base channel and its modules from hub to peripheral1 for minion bootstrap
    Given I am authorized for the "Admin" section on hub
    When I configure hub to sync all "-SP7-" channels to peripheral1

  Scenario: Trigger SLES 15 SP7 channel sync from hub to peripheral1
    Given I am authorized for the "Admin" section on peripheral1
    When I initiate channel sync from peripheral1
    Then I should see a "Successfully scheduled a channels synchronization." text

  @long_running
  Scenario: Wait for SLE-Product-SLES15-SP7-Pool channel to be synchronized on peripheral1
    And I wait until all synchronized channels for "sles15-sp7" have finished on peripheral1

  Scenario: Verify all channels are solved
    When I wait until all synchronized channels have solved their dependencies on peripheral1
    Then all channels have been synced without errors

  Scenario: Verify SLE-Product-SLES15-SP7-Pool channel on peripheral1 has expected packages
    Then channel "sle-product-sles15-sp7-pool-x86_64" on peripheral1 should have "3" packages

  Scenario: Create a custom channel on hub for org-mapping test
    Given I am authorized for the "Admin" section on hub
    When I follow the left menu "Software > Manage > Channels"
    And I follow "Create Channel"
    And I enter "Test Hub Custom Channel" as "Channel Name"
    And I enter "test-hub-custom-channel" as "Channel Label"
    And I select "x86_64" from "Architecture"
    And I enter "Test Hub Custom Channel" as "Channel Summary"
    And I click on "Create Channel"
    Then I should see a "Channel Test Hub Custom Channel created" text

  Scenario: Create a second organization on peripheral1 for org-mapping test
    When I create organization "Test Default Organization" on peripheral1

  # The organization must exist on peripheral1 before the channel is synced there for the
  # first time -- per the Hub Online Synchronization docs, the target-organization
  # drop-down only offers a real choice for a custom channel that does not yet exist
  # on the peripheral. Once synced, a channel's organization stays unchanged.
  Scenario: Configure custom channel sync to peripheral1 with organization mapping
    Given I am authorized for the "Admin" section on hub
    When I configure hub to sync channel "Test Hub Custom Channel" to peripheral1 with target organization "Test Default Organization"
    Then I should see a "Channels synced correctly to peripheral!" text

  Scenario: Trigger sync for custom channel and verify it arrives on peripheral1
    Given I am authorized for the "Admin" section on peripheral1
    When I initiate channel sync from peripheral1
    And I should see a "Successfully scheduled a channels synchronization." text
    And I wait until the channel "test-hub-custom-channel" has been synced on peripheral1
    Then channel "test-hub-custom-channel" should exist on peripheral1 for the test organization admin

  # (bsc#1259230): HTTP 500 on peripheral channel sync when rhnContentSource.source_url
  # exceeded VARCHAR(2048); the column is now VARCHAR(4096). The 2100-character URL is a plain
  # URL with a padded query string: well-formed, never fetched, so no package content is asserted.
  Scenario: Create a channel with a repository URL longer than 2048 characters on hub
    When I create the following channels:
      | LABEL                     | NAME                      | SUMMARY                   | ARCH           | PARENT |
      | test-hub-long-url-channel | Test Hub Long URL Channel | Test Hub Long URL Channel | channel-x86_64 |        |
    And I create a repo with label "test-hub-long-url-repo" and a source URL of "2100" characters on the hub
    And I associate repo "test-hub-long-url-repo" with channel "test-hub-long-url-channel"

  Scenario: Sync the channel with the long repository URL from hub to peripheral1
    Given I am authorized for the "Admin" section on hub
    # The peripheral refresh finds nothing to sync until the hub has generated the channel metadata
    When I wait until the repository metadata of channel "test-hub-long-url-channel" is generated on the hub
    And I add channel "test-hub-long-url-channel" to the sync list of peripheral1 for organization "Test Default Organization" via the hub API
    And I trigger channel sync to peripheral1 via the hub API
    And I wait until the channel "test-hub-long-url-channel" has been synced on peripheral1
    Then channel "test-hub-long-url-channel" should exist on peripheral1 for the test organization admin

  Scenario: Regenerate mirror credentials for peripheral1 and verify sync still works
    Given I am authorized for the "Admin" section on hub
    When I regenerate mirror credentials for peripheral1
    And I am authorized for the "Admin" section on peripheral1
    And I initiate channel sync from peripheral1
    Then I should see a "Successfully scheduled a channels synchronization." text

  Scenario: Create a channel on hub and sync it to peripheral1 via sync.hub API
    When I create the following channels:
      | LABEL                | NAME                 | SUMMARY              | ARCH           | PARENT |
      | test-hub-api-channel | Test Hub API Channel | Test Hub API Channel | channel-x86_64 |        |
    And I add channel "test-hub-api-channel" to the sync list of peripheral1 for organization "Test Default Organization" via the hub API
    Then the hub API should list channel "test-hub-api-channel" for sync to peripheral1
    When I trigger channel sync to peripheral1 via the hub API
    Then channel "test-hub-api-channel" should exist on peripheral1 for the test organization admin

  Scenario: Cleanup: remove synced channels from peripheral1
    Given I am authorized for the "Admin" section on hub
    When I remove synced channels from peripheral1
    Then I should see a "Channels synced correctly to peripheral!" text

  Scenario: Cleanup: delete custom channel from hub
    When I follow the left menu "Software > Manage > Channels"
    And I follow "Test Hub Custom Channel"
    And I follow "Delete Channel"
    And I check "unsubscribeSystems"
    And I click on "Delete Channel"
    Then I should see a "Test Hub Custom Channel" text

  Scenario: Cleanup: delete cloned channel from hub
    When I follow the left menu "Software > Manage > Channels"
    And I follow "Fake-Clone-RPM-SLES15SP7-Channel"
    And I follow "Delete Channel"
    And I check "unsubscribeSystems"
    And I click on "Delete Channel"
    Then I should see a "Fake-Clone-RPM-SLES15SP7-Channel" text

  Scenario: Cleanup: delete API channel from hub
    When I delete the software channel with label "test-hub-api-channel"

  Scenario: Cleanup: delete long repository URL channel and repo from hub
    When I delete the software channel with label "test-hub-long-url-channel"
    And I delete the repo with label "test-hub-long-url-repo"
