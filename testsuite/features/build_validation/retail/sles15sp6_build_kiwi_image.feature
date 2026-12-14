# Copyright (c) 2025 SUSE LLC
# SPDX-License-Identifier: MIT
#
# This feature depends on:
#   features/build_validation/retail/init_sles15sp6_buildhost.feature

@proxy
@sles15sp6_terminal
Feature: Build OS image for SLES 15 SP6

  Scenario: Log in as admin user
    Given I am authorized for the "Admin" section

  Scenario: Prepare activation key for SLES 15 SP6 terminal
    When I create an activation key including custom channels for "sles15sp6_terminal" via API

@sles15sp6_buildhost
  Scenario: Create an OS image profile for SLES 15 SP6 with activation key
    When I follow the left menu "Images > Profiles"
    And I follow "Create"
    And I enter "suse_os_image_15_sp6" as "label"
    And I select "Kiwi" from "imageType"
    And I select "1-sles15sp6_terminal_key" from "activationKey"
    And I enter the image filename for "sles15sp6_terminal" relative to profiles as "path"
    And I click on "create-btn"
    And I wait until no Salt job is running on "sles15sp6_buildhost"

  @sles15sp6_buildhost
  Scenario: Build Kiwi image for SLES 15 SP6
    When I follow the left menu "Images > Build"
    And I select "suse_os_image_15_sp6" from "profileId"
    And I select the hostname of "sles15sp6_buildhost" from "buildHostId"
    And I click on "submit-btn"
    Then I should be redirected to the Image List page

  @sles15sp6_buildhost
  Scenario: Wait for the built SLES 15 SP6 OS image
    Given I am on the Systems overview page of this "sles15sp6_buildhost"
    When I wait until I see "[OS Image Build Host]" text
    And I wait until the image build "suse_os_image_15_sp6" is completed
    And I wait until the image inspection for "sles15sp6_terminal" is completed
    And I wait until no Salt job is running on "sles15sp6_buildhost"
    And I follow the left menu "Images > Image List"
    Then I should see the image for "sles15sp6_terminal" is built

  Scenario: Check the built SLES 15 SP6 OS image
    When I follow the left menu "Images > Image List"
    And I open the details page of the image for "sles15sp6_terminal"
    Then I should see a link to download the image for "sles15sp6_terminal"
