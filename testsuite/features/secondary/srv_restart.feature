# Copyright (c) 2022 SUSE LLC
# SPDX-License-Identifier: MIT
# After clicking the button we wait until we dont see the text. This normally
# means that the page was refreshed, but in case of a timeout or other error,
# we included a manual refresh and a simple navigation step to make sure the UI
# is indeed up and running after the restart.
#
# This feature can cause failures in the following features:
# All features following this one if the server fails to restart.
#
# Workaround: @skip_if_rke2 because on RKE2 the pod only restarts about 5 minutes after the UI restart
# (liveness probe) and the scenario does not wait for the new container.
# https://github.com/SUSE/spacewalk/issues/33196 Remove the tag once the feature supports RKE2.

@skip_if_github_validation
@skip_if_rke2
Feature: Restart the spacewalk services via UI

  Scenario: Restart the SUSE Multi-Linux Manager through the WebUI Admin option
    Given I am authorized for the "Admin" section
    When I follow the left menu "Admin > Manager Configuration > Restart"
    And I check "restart"
    And I click on "Restart"
    And I wait until I see "restarting. If this page" text
    And I wait at most "300" seconds until I do not see "restarting. If this page" text
    And I refresh the page
    Then I follow the left menu "Admin > Manager Configuration > Restart"
