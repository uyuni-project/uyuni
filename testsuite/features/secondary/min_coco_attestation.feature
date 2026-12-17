# Copyright (c) 2026 SUSE LLC
# SPDX-License-Identifier: MIT

# Needs a SLES minion on an AMD EPYC Milan (or newer) KVM host and the server attestation container
# (mgradm scale uyuni-server-attestation --replicas 1).
# The minion is expected to be a plain guest (no SEV-SNP), so the attestation must end as Failed.
# Positive case (Successful, SEV-SNP and Secure boot tabs): needs a real SEV-SNP guest, not covered yet.
@skip_if_github_validation
@sle_minion
Feature: Confidential Computing attestation of a SLES minion
  As an administrator
  I want to attest a confidential virtual machine
  So that I can verify that its trusted execution environment is trustworthy

  Scenario: Log in as admin user
    Given I am authorized for the "Admin" section

  Scenario: Enable attestation for the minion
    Given I am on the Systems overview page of this "sle_minion"
    When I follow "Audit" in the content area
    And I follow "Confidential Computing"
    And I follow "Settings"
    And I enable the "Enable attestation" toggle
    And I click on "Save"
    Then I should see a "has been updated successfully" text

  Scenario: Schedule an attestation and check that it fails on a non-confidential minion
    Given I am on the Systems overview page of this "sle_minion"
    When I follow "Audit" in the content area
    And I follow "Confidential Computing"
    And I follow "List Attestations"
    And I remember the newest attestation
    And I click on "Schedule Attestation"
    And I click on "Schedule"
    Then I should see a "The action has been scheduled" text
    When I follow "List Attestations"
    Then a new attestation should end with the status "Failed"

  Scenario: Cleanup: disable attestation for the minion
    Given I am on the Systems overview page of this "sle_minion"
    When I follow "Audit" in the content area
    And I follow "Confidential Computing"
    And I follow "Settings"
    And I disable the "Enable attestation" toggle
    And I click on "Save"
    Then I should see a "has been updated successfully" text
