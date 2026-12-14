# Copyright (c) 2026 SUSE LLC
# SPDX-License-Identifier: MIT

@containerized_server
@skip_if_github_validation
@skip_if_rke2
Feature: Preserve Postfix hostname across server restarts
  In order to avoid overwriting custom mail settings or causing a mail loop
  with a host relay
  As an administrator
  I want server restarts to preserve the Postfix myhostname setting

  Scenario: Server restart preserves custom and unset Postfix myhostname
    When I run "postconf -n myhostname > /tmp/orig_myhostname" on "server"
    And I run "postconf -e myhostname=custom.example.test" on "server"
    And I restart the uyuni server
    Then I check the uyuni server has started
    And I run "postconf -n myhostname | grep -qx 'myhostname = custom.example.test'" on "server"
    When I run "postconf -X myhostname" on "server"
    And I restart the uyuni server
    Then I check the uyuni server has started
    And I run "! postconf -n myhostname | grep -q ." on "server"
    And I run "if [ -s /tmp/orig_myhostname ]; then postconf -e $(tr -d ' ' < /tmp/orig_myhostname); else postconf -X myhostname; fi && rm -f /tmp/orig_myhostname" on "server"
