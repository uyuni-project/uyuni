# Copyright (c) 2026 SUSE LLC.
# SPDX-License-Identifier: MIT
#
# The live OVAL feeds are too slow to sync (over 15 minutes for SLES 15) and their data drifts, so this feature
# points the package-owned OVAL sources of the server to a small fixture. It only uses packages and patches of the
# testsuite repositories, so no result depends on a vendor feed:
#
#   CVE            OVAL fixture                    Channel patch (fake channels)   Expected audit of the SLE minion
#   CVE-1999-9990  milkyway-dummy < 2.0-1.1        none                            AFFECTED_PATCH_UNAVAILABLE_IN_UYUNI
#   CVE-1999-9998  virgo-dummy < 2.0-1.1           virgo-dummy-3456                AFFECTED_FULL_PATCH_APPLICABLE
#   CVE-1999-9999  not declared (bsc#1291585)      milkyway-dummy-2345             AFFECTED_FULL_PATCH_APPLICABLE
#   CVE-1999-9980  orion-dummy < 2.0-1.1           none (orion-dummy not installed) NOT_AFFECTED
#   CVE-1999-9970  not declared                    none                            unknown CVE: the audit fails
#
# See https://documentation.suse.com/multi-linux-manager/5.2/en/docs/administration/auditing.html#_oval
# OVAL data is global server state: keep this feature in sequential run sets, after min_cve_audit.feature
# (see the comment in run_sets/secondary.yml). @oval_fixture restores the sources and the OVAL setting when a scenario
# fails.
# Uyuni CI's sle_minion runs an OS without OVAL support, and the fixture only covers SLES, hence @susemanager.

@skip_if_github_validation
@scope_cve_audit
@sle_minion
@susemanager
@oval_fixture
Feature: CVE audit with OVAL data
  In order to get accurate CVE audit results
  As an authorized user
  I want the OVAL data of my clients' OS to be synchronized and used by the CVE audit

  Scenario: Log in as admin user
    Given I am authorized for the "Admin" section

  Scenario: Pre-requisite: vulnerable packages and channel CVE data
    When I enable repository "test_repo_rpm_pool" on this "sle_minion"
    And I install old package "milkyway-dummy-1.0" on this "sle_minion"
    And I install old package "virgo-dummy-1.0" on this "sle_minion"
    And I refresh the metadata for "sle_minion"
    And I follow the left menu "Admin > Task Schedules"
    And I follow "errata-cache-default"
    And I follow "errata-cache-bunch"
    And I click on "Single Run Schedule"
    Then I should see a "bunch was scheduled" text
    And I wait until the table contains "FINISHED" or "SKIPPED" followed by "FINISHED" in its first rows
    When I follow the left menu "Admin > Task Schedules"
    And I follow "cve-server-channels-default"
    And I follow "cve-server-channels-bunch"
    And I click on "Single Run Schedule"
    Then I should see a "bunch was scheduled" text
    And I wait until the table contains "FINISHED" or "SKIPPED" followed by "FINISHED" in its first rows

  # A sync that refreshes nothing deletes the OVAL vulnerability data. A live sync (23:00) may have run before this feature.
  Scenario: Start without OVAL data
    When I clear the OVAL sources of the server
    And I follow the left menu "Admin > Task Schedules"
    And I follow "oval-data-sync-default"
    And I follow "oval-data-sync-bunch"
    And I click on "Single Run Schedule"
    Then I should see a "bunch was scheduled" text
    And I wait until the table contains "FINISHED" or "SKIPPED" followed by "FINISHED" in its first rows
    And OVAL vulnerability data should not exist for the OS of "sle_minion"
    When I delete the OVAL platforms of the server that have no vulnerability data

  # Documentation: "CVE audits can be conducted using only channels data". These also check that the fake patches
  # of the channels exist, which the OVAL scenarios rely on.
  Scenario: Without OVAL data the CVE audit uses the channels
    When I call audit.list_systems_by_patch_status() with CVE identifier "CVE-1999-9999"
    Then I should get status "AFFECTED_FULL_PATCH_APPLICABLE" for "sle_minion"
    And I should get the "fake-rpm-suse-channel" channel label
    And I should get the "milkyway-dummy-2345" patch
    When I call audit.list_systems_by_patch_status() with CVE identifier "CVE-1999-9998"
    Then I should get status "AFFECTED_FULL_PATCH_APPLICABLE" for "sle_minion"
    And I should get the "virgo-dummy-3456" patch

  Scenario: Without OVAL data the CVE audit warns that the data is out of sync
    When I follow the left menu "Audit > CVE Audit"
    And I select "1999" from "cveIdentifierYear"
    And I enter "9998" as "cveIdentifierId"
    And I click on "Audit Servers"
    Then I should see "sle_minion" as link
    And the CVE audit row for "sle_minion" should show the "OVAL data out of sync. Potential missed vulnerabilities" warning

  # Negative: no OVAL data and no channel patch, so the server cannot audit the CVE
  Scenario: Without OVAL data a CVE declared only by OVAL is unknown
    Then the call audit.list_systems_by_patch_status() with CVE identifier "CVE-1999-9990" should fail

  # Every OS keeps its OVAL entry without URL, so the sync downloads only the fixture and takes seconds
  Scenario: Synchronize OVAL data from a fixture
    When I point the OVAL sources of the server to a fixture for the OS of "sle_minion" declaring:
      | CVE           | package        | fixed version |
      | CVE-1999-9990 | milkyway-dummy | 2.0-1.1       |
      | CVE-1999-9998 | virgo-dummy    | 2.0-1.1       |
      | CVE-1999-9980 | orion-dummy    | 2.0-1.1       |
    And I follow the left menu "Admin > Task Schedules"
    And I follow "oval-data-sync-default"
    And I follow "oval-data-sync-bunch"
    And I click on "Single Run Schedule"
    Then I should see a "bunch was scheduled" text
    And I wait until the table contains "FINISHED" or "SKIPPED" followed by "FINISHED" in its first rows

  # The bunch finishes even when a product fails to sync, so check the stored data
  Scenario: OVAL data is stored for the OS of the SLE minion
    Then OVAL vulnerability data should exist for the OS of "sle_minion"

  Scenario: CVE audit reports an OVAL vulnerability without patch in the channels
    When I call audit.list_systems_by_patch_status() with CVE identifier "CVE-1999-9990"
    Then I should get status "AFFECTED_PATCH_UNAVAILABLE_IN_UYUNI" for "sle_minion"

  Scenario: CVE audit combines the OVAL vulnerability and the patch of the channels
    When I call audit.list_systems_by_patch_status() with CVE identifier "CVE-1999-9998"
    Then I should get status "AFFECTED_FULL_PATCH_APPLICABLE" for "sle_minion"
    And I should get the "virgo-dummy-3456" patch

  Scenario: CVE audit reports not affected when OVAL knows the CVE but the package is not installed
    When I call audit.list_systems_by_patch_status() with CVE identifier "CVE-1999-9980"
    Then I should get status "NOT_AFFECTED" for "sle_minion"

  # bsc#1291585: OVAL knows nothing about CVE-1999-9999, which only the channel patch references.
  # The channel result must win over the NOT_AFFECTED of the OVAL audit.
  @bsc1291585
  Scenario: CVE audit keeps the channel result for a CVE unknown to OVAL
    When I call audit.list_systems_by_patch_status() with CVE identifier "CVE-1999-9999"
    Then I should get status "AFFECTED_FULL_PATCH_APPLICABLE" for "sle_minion"
    And I should get the "fake-rpm-suse-channel" channel label
    And I should get the "milkyway-dummy-2345" patch

  Scenario: CVE audit uses the OVAL data of the SLE minion
    When I follow the left menu "Audit > CVE Audit"
    And I select "1999" from "cveIdentifierYear"
    And I enter "9990" as "cveIdentifierId"
    And I click on "Audit Servers"
    Then I should see "sle_minion" as link
    And the CVE audit row for "sle_minion" should not show the "OVAL data out of sync. Potential missed vulnerabilities" warning

  Scenario: CVE audit uses OVAL data and channels together
    When I follow the left menu "Audit > CVE Audit"
    And I select "1999" from "cveIdentifierYear"
    And I enter "9998" as "cveIdentifierId"
    And I click on "Audit Servers"
    Then I should see "sle_minion" as link
    And the CVE audit row for "sle_minion" should not show the "OVAL data out of sync. Potential missed vulnerabilities" warning
    And the CVE audit row for "sle_minion" should not show the "Server product channels out of sync; no patch information available" warning

  # Negative: a CVE that neither OVAL nor the channels declare is unknown, whatever the OVAL data
  Scenario: CVE audit rejects a CVE unknown to OVAL and to the channels
    Then the call audit.list_systems_by_patch_status() with CVE identifier "CVE-1999-9970" should fail
    When I follow the left menu "Audit > CVE Audit"
    And I select "1999" from "cveIdentifierYear"
    And I enter "9970" as "cveIdentifierId"
    And I click on "Audit Servers"
    Then I should see a "The specified CVE number was not found" text

  Scenario: CVE audit rejects a malformed CVE identifier
    Then the call audit.list_systems_by_patch_status() with CVE identifier "CVE-1999" should fail
    And the call audit.list_systems_by_patch_status() with CVE identifier "not-a-cve" should fail

# Rocky is not supported by OVAL; Alma, Oracle, Liberty and RHEL are, so no other Red Hat-like OS shows this warning
@rhlike_minion
@rocky8_minion
  Scenario: CVE audit shows that OVAL does not support the OS of the Rocky Linux minion
    When I follow the left menu "Audit > CVE Audit"
    And I select "1999" from "cveIdentifierYear"
    And I enter "9990" as "cveIdentifierId"
    And I click on "Audit Servers"
    Then the CVE audit row for "rhlike_minion" should show the "OVAL audit not supported for this system's OS" warning

  # Documentation, "Collect CPE": OVAL data only applies to the clients whose CPE is known to the server
  Scenario: A client without CPE is not covered by the OVAL data
    When I remove the CPE of "sle_minion" from the server database
    Then the CPE of "sle_minion" should not be set in the server database
    When I call audit.list_systems_by_patch_status() with CVE identifier "CVE-1999-9998"
    Then I should get status "AFFECTED_FULL_PATCH_APPLICABLE" for "sle_minion"
    When I follow the left menu "Audit > CVE Audit"
    And I select "1999" from "cveIdentifierYear"
    And I enter "9998" as "cveIdentifierId"
    And I click on "Audit Servers"
    Then the CVE audit row for "sle_minion" should show the "OVAL data out of sync. Potential missed vulnerabilities" warning

  Scenario: Update Packages List collects the CPE again
    Given I am on the Systems overview page of this "sle_minion"
    When I follow "Software" in the content area
    And I follow "Packages" in the content area
    And I click on "Update Package List"
    And I wait until event "Package List Refresh" is completed
    Then the CPE of "sle_minion" should be set in the server database
    When I call audit.list_systems_by_patch_status() with CVE identifier "CVE-1999-9990"
    Then I should get status "AFFECTED_PATCH_UNAVAILABLE_IN_UYUNI" for "sle_minion"

  # Documentation, "Disabling OVAL data support": the CVE audit goes back to the channels only
  Scenario: Disabling the use of OVAL data reverts to the channel audit
    When I disable the use of OVAL data by the CVE audit
    And I call audit.list_systems_by_patch_status() with CVE identifier "CVE-1999-9998"
    Then I should get status "AFFECTED_FULL_PATCH_APPLICABLE" for "sle_minion"
    When I follow the left menu "Audit > CVE Audit"
    And I select "1999" from "cveIdentifierYear"
    And I enter "9998" as "cveIdentifierId"
    And I click on "Audit Servers"
    Then the CVE audit row for "sle_minion" should show the "OVAL data out of sync. Potential missed vulnerabilities" warning

  Scenario: Enabling the use of OVAL data again restores the OVAL audit
    When I enable the use of OVAL data by the CVE audit
    And I call audit.list_systems_by_patch_status() with CVE identifier "CVE-1999-9990"
    Then I should get status "AFFECTED_PATCH_UNAVAILABLE_IN_UYUNI" for "sle_minion"

  Scenario: Upgrade the vulnerable package with a patch
    Given I am on the Systems overview page of this "sle_minion"
    When I follow "Software" in the content area
    And I follow "Patches" in the content area
    And I enter "milkyway" as the filtered synopsis
    And I click on the filter button
    And I check "milkyway-dummy-2345" in the list
    And I click on "Apply Patches"
    And I click on "Confirm"
    Then I should see a "patch update has been scheduled" text
    And I wait until event "Patch Update: milkyway-dummy-2345" is completed

  Scenario: CVE audit reports the OVAL vulnerability as patched after the upgrade
    When I call audit.list_systems_by_patch_status() with CVE identifier "CVE-1999-9990"
    Then I should get status "PATCHED" for "sle_minion"

  # bsc#1291585: the same patch also fixes the channel-only CVE, but the OVAL NOT_AFFECTED still wins
  @bsc1291585
  Scenario: CVE audit reports the channel-only CVE as patched after the upgrade
    When I call audit.list_systems_by_patch_status() with CVE identifier "CVE-1999-9999"
    Then I should get status "PATCHED" for "sle_minion"

  Scenario: CVE audit still reports the other OVAL vulnerability as affected
    When I call audit.list_systems_by_patch_status() with CVE identifier "CVE-1999-9998"
    Then I should get status "AFFECTED_FULL_PATCH_APPLICABLE" for "sle_minion"

  Scenario: Upgrade the second vulnerable package with a patch
    Given I am on the Systems overview page of this "sle_minion"
    When I follow "Software" in the content area
    And I follow "Patches" in the content area
    And I enter "virgo" as the filtered synopsis
    And I click on the filter button
    And I check "virgo-dummy-3456" in the list
    And I click on "Apply Patches"
    And I click on "Confirm"
    Then I should see a "patch update has been scheduled" text
    And I wait until event "Patch Update: virgo-dummy-3456" is completed

  Scenario: CVE audit reports the combined OVAL and channel vulnerability as patched after the upgrade
    When I call audit.list_systems_by_patch_status() with CVE identifier "CVE-1999-9998"
    Then I should get status "PATCHED" for "sle_minion"
    And OVAL vulnerability data should exist for the OS of "sle_minion"
    And the OVAL data of the server should declare "CVE-1999-9980"
    When I call audit.list_systems_by_patch_status() with CVE identifier "CVE-1999-9980"
    Then I should get status "NOT_AFFECTED" for "sle_minion"

  # A sync that refreshes nothing deletes the OVAL vulnerability data, which a sync of the live feeds would replace
  Scenario: Cleanup: remove the OVAL data of the fixture
    When I clear the OVAL sources of the server
    And I follow the left menu "Admin > Task Schedules"
    And I follow "oval-data-sync-default"
    And I follow "oval-data-sync-bunch"
    And I click on "Single Run Schedule"
    Then I should see a "bunch was scheduled" text
    And I wait until the table contains "FINISHED" or "SKIPPED" followed by "FINISHED" in its first rows
    And OVAL vulnerability data should not exist for the OS of "sle_minion"
    When I delete the OVAL platforms of the server that have no vulnerability data

  Scenario: Cleanup: restore the OVAL sources of the server
    When I restore the OVAL sources of the server

  Scenario: Cleanup: remove the vulnerable packages
    When I disable repository "test_repo_rpm_pool" on this "sle_minion" without error control
    And I remove package "milkyway-dummy" from this "sle_minion" without error control
    And I remove package "virgo-dummy" from this "sle_minion" without error control
