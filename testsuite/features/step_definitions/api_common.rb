# Copyright (c) 2015-2026 SUSE LLC
# SPDX-License-Identifier: MIT

### This file contains the definitions for all steps concerning the API.

require 'json'
require 'socket'

# system namespace

When(/^I delete all the imported terminals$/) do
  terminals = read_terminals_from_yaml
  short_names_to_process =
    terminals.reject do |terminal_name|
      terminal_name.include?('minion') || terminal_name.include?('client')
    end
  log "Terminals identified for deletion (short names): #{short_names_to_process.join(', ')}"
  current_systems = $api_test.system.list_systems
  full_names_to_delete = []
  short_names_to_process.each do |short_name|
    match =
      current_systems.find do |s|
        s['name'].split('.').include?(short_name)
      end
    if match
      full_names_to_delete << match['name']
    else
      log "Warning: Could not find a registered system matching short name '#{short_name}'"
    end
  end
  if full_names_to_delete.any?
    $api_test.system.delete_systems_by_name(full_names_to_delete)
  else
    log 'No matching systems found to delete.'
  end
end

When(/^I delete "([^"]*)" system using the api(?: from "([^"]*)")?$/) do |host, mgr_server|
  system_name = get_system_name(host)
  (mgr_server ? api_client_for(mgr_server) : $api_test).system.delete_systems_by_name([system_name])
end

Given(/^I want to operate on this "([^"]*)"$/) do |host|
  system_name = get_system_name(host)
  first_match = $api_test.system.search_by_name(system_name).first
  $client_id = first_match['id'] unless first_match.nil?
  refute_nil($client_id, "Could not find system with hostname #{system_name}")
end

When(/^I call system\.bootstrap\(\) on host "([^"]*)" and salt-ssh "([^"]*)"$/) do |host, salt_ssh_enabled|
  system_name = get_system_name(host)
  salt_ssh = (salt_ssh_enabled == 'enabled')
  akey = salt_ssh ? '1-SUSE-SSH-KEY-x86_64' : '1-SUSE-KEY-x86_64'
  result = $api_test.system.bootstrap_system(system_name, akey, salt_ssh)
  assert(result == 1, 'Bootstrap return code not equal to 1.')
end

When(/^I call system\.bootstrap\(\) on unknown host, I should get an API fault$/) do
  exception_thrown = false
  begin
    $api_test.system.bootstrap_system('imprettysureidontexist', '', false)
  rescue SystemCallError
    exception_thrown = true
  end
  assert(exception_thrown, 'Exception must be thrown for non-existing host.')
end

When(/^I call system\.bootstrap\(\) on a Salt minion with saltSSH = true, but with activation key with default contact method, I should get an API fault$/) do
  exception_thrown = false
  begin
    $api_test.system.bootstrap_system(get_target('sle_minion').full_hostname, '1-SUSE-KEY-x86_64', true)
  rescue SystemCallError
    exception_thrown = true
  end
  assert(exception_thrown, 'Exception must be thrown for non-compatible activation keys.')
end

When(/^I schedule a highstate for "([^"]*)" via API$/) do |host|
  system_name = get_system_name(host)
  node_id = $api_test.system.retrieve_server_id(system_name)
  date_high = $api_test.date_now
  $api_test.system.schedule_apply_highstate(node_id, date_high, false)
end

When(/^I schedule the script "([^"]*)" labeled "([^"]*)" with transactional update for "([^"]*)" via API$/) do |script, label, host|
  node_id = $api_test.system.retrieve_server_id(get_system_name(host))
  $api_test.system.schedule_script_run_with_transactional_update(node_id, label, 'root', 'root', 600, script.gsub('\n', "\n"), $api_test.date_now)
end

When(/^I schedule the states "([^"]*)" with transactional update for "([^"]*)" via API$/) do |states, host|
  node_id = $api_test.system.retrieve_server_id(get_system_name(host))
  $api_test.system.schedule_apply_states_with_transactional_update(node_id, states.split(','), $api_test.date_now, false)
end

When(/^I wait until the latest "([^"]*)" event of "([^"]*)" is (waiting|not waiting) for a reboot via API$/) do |summary, host, waiting|
  node_id = $api_test.system.retrieve_server_id(get_system_name(host))
  expected = waiting == 'waiting'
  repeat_until_timeout(message: "The latest '#{summary}' event of #{host} is not #{waiting} for a reboot") do
    events = $api_test.system.get_event_history(node_id, 0, 20)
    latest = events.select { |event| event['summary'].include?(summary) }.max_by { |event| event['id'] }
    if latest
      details = $api_test.system.get_event_details(node_id, latest['id'])
      break if latest['pending_reboot'] == expected && details['pending_reboot'] == expected
    end

    sleep 5
  end
end

When(/^I create the recurring action "([^"]*)" applying the states "([^"]*)" to "([^"]*)" in 1 minute via API$/) do |name, states, host|
  node_id = $api_test.system.retrieve_server_id(get_system_name(host))
  output, _code = get_target('server').run('date -d "+1 minute" +"%-S %-M %-H"')
  second, minute, hour = output.split
  $api_test.recurring.create_custom_state(node_id, name, "#{second} #{minute} #{hour} ? * *", states.split(','))
end

When(/^I delete the recurring action "([^"]*)" of "([^"]*)" via API$/) do |name, host|
  node_id = $api_test.system.retrieve_server_id(get_system_name(host))
  action = $api_test.recurring.list_by_minion(node_id).find { |recurring| recurring['name'] == name }
  raise ScriptError, "No recurring action '#{name}' for #{host}" if action.nil?

  $api_test.recurring.delete(action['id'])
end

When(/^I unsubscribe "([^"]*)" from configuration channel "([^"]*)"$/) do |host1, channel|
  system_name1 = get_system_name(host1)
  node_id1 = $api_test.system.retrieve_server_id(system_name1)
  $api_test.system.config.remove_channels([node_id1], [channel])
end

When(/^I create a system record$/) do
  dev = { 'name' => 'eth0', 'ip' => '1.1.1.1', 'mac' => '00:22:22:77:EE:CC', 'dnsname' => 'testserver.example.com' }
  $api_test.system.create_system_record('testserver', 'fedora_kickstart_profile_upload', '', 'my test server', [dev])
end

When(/^I create a system record with name "([^"]*)" and kickstart label "([^"]*)"$/) do |name, label|
  dev = { 'name' => 'eth0', 'ip' => '1.1.1.2', 'mac' => '00:22:22:77:EE:DD', 'dnsname' => 'testserver.example.com' }
  $api_test.system.create_system_record(name, label, '', 'my test server', [dev])
end

When(/^I wait for the OpenSCAP audit to finish$/) do
  @sle_id = $api_test.system.retrieve_server_id(get_target('sle_minion').full_hostname)

  repeat_until_timeout(message: 'Process did not complete') do
    scans = $api_test.system.scap.list_xccdf_scans(@sle_id)
    # in the openscap test, we schedule 2 scans
    break if scans.length > 1
  end
end

When(/^I retrieve the relevant errata for (.+)$/) do |raw_hosts|
  hosts = raw_hosts.split(',').map(&:strip)
  sids = []

  hosts.each do |host|
    node = get_target(host)
    sids << get_system_id(node)
  end
  # system.getErrata is an overloaded API method accepting either a single sid or a list of them
  sids.size == 1 ? $api_test.system.get_system_errata(sids[0]) : $api_test.system.get_systems_errata(sids)
end

# user namespace

When(/^I call user\.list_users\(\)$/) do
  @users = $api_test.user.list_users
end

Then(/^I should get at least user "([^"]*)"$/) do |user|
  assert_includes(@users.map { |u| u['login'] }, user)
end

Then(/^the user "([^"]*)" should not be present$/) do |user|
  raise ScriptError, "The user #{user} is present" if $api_test.user.exists?(user)
end

When(/^I call user\.list_roles\(\) on user "([^"]*)"$/) do |user|
  @roles = $api_test.user.list_roles(user)
end

Then(/^I should get at least one role that matches "([^"]*)" suffix$/) do |suffix|
  refute(@roles.find_all { |el| el.match?(/#{suffix}/) }.empty?)
end

Then(/^I should get role "([^"]*)"$/) do |rolename|
  assert_includes(@roles, rolename)
end

Then(/^I should not get role "([^"]*)"$/) do |rolename|
  refute_includes(@roles, rolename)
end

When(/^I call user\.create\(\) with login "([^"]*)"$/) do |user|
  refute($api_test.user.create(user, 'JamesBond007', 'Hans', 'Mustermann', 'hans.mustermann@suse.com') != 1)
end

When(/^I call user\.add_role\(\) on "([^"]*)" with the role "([^"]*)"$/) do |user, role|
  refute($api_test.user.add_role(user, role) != 1)
end

When(/^I delete user "([^"]*)"$/) do |user|
  $api_test.user.delete(user)
end

# admin.gpg namespace

# Return a canonical fingerprint string for comparisons and API calls.
def normalized_gpg_fingerprint(fingerprint)
  fingerprint.delete(' ').upcase
end

# Find an uploaded GPG key by fingerprint, ignoring spaces and case.
def find_gpg_key(fingerprint)
  expected = normalized_gpg_fingerprint(fingerprint)
  $api_test.admin.gpg.list_keys.find do |key|
    normalized_gpg_fingerprint(key['fingerprint']).casecmp(expected).zero?
  end
end

When(/^I upload the GPG key "([^"]*)" via API$/) do |filename|
  key_path = File.expand_path("../upload_files/#{filename}", __dir__)
  assert_equal(1, $api_test.admin.gpg.upload_key(File.read(key_path)))
end

When(/^I make sure the GPG key with fingerprint "([^"]*)" is not present via API$/) do |fingerprint|
  key = find_gpg_key(fingerprint)
  assert_equal(1, $api_test.admin.gpg.remove_key(normalized_gpg_fingerprint(fingerprint))) unless key.nil?
end

When(/^I remove the GPG key with fingerprint "([^"]*)" via API$/) do |fingerprint|
  assert_equal(1, $api_test.admin.gpg.remove_key(normalized_gpg_fingerprint(fingerprint)))
end

Then(/^I should see GPG key fingerprint "([^"]*)" via API$/) do |fingerprint|
  @gpg_key = find_gpg_key(fingerprint)
  refute_nil(@gpg_key)
end

Then(/^I should not see GPG key fingerprint "([^"]*)" via API$/) do |fingerprint|
  assert_nil(find_gpg_key(fingerprint))
end

Then(/^the GPG key fingerprint "([^"]*)" should have user name "([^"]*)" via API$/) do |fingerprint, name|
  key = find_gpg_key(fingerprint)
  refute_nil(key)
  assert_includes(key['names'], name)
end

Given(/^the user "([^"]*)" does not exist$/) do |user|
  $api_test.user.remove_if_present(user)
end

When(/^I call user\.remove_role\(\) on "([^"]*)" with the role "([^"]*)"$/) do |luser, rolename|
  refute($api_test.user.remove_role(luser, rolename) != 1)
end

Given(/^I create a user with name "([^"]*)" and password "([^"]*)"(?: with roles "([^"]*)")?/) do |user, password, roles_string|
  Credentials.login_as(user, password)
  next if $api_test.user.exists?(user)

  begin
    $api_test.user.create(user, password, user, user, 'galaxy-noise@localhost')
    default_roles = %w[org_admin channel_admin config_admin system_group_admin activation_key_admin image_admin]
    roles_to_assign =
      if roles_string
        roles_string.split(',').map(&:strip).reject(&:empty?)
      else
        default_roles
      end

    roles_to_assign.each do |role|
      $api_test.user.add_role(user, role)
    end

    add_context('user', user)
    add_context('password', password)
    add_context('user_creation_status', 'success')
    log "New user #{user} created with roles: #{roles_to_assign.join(', ')}"
  rescue StandardError => e
    add_context('user_creation_status', 'error')
    add_context('user_creation_error', e.message)
    log "Failed to create user #{user}: #{e.message}"
  end
end

# access namespace

# access.* calls authenticate as the last identity logged into the web UI: log in as admin first.
Given(/^the access group "([^"]*)" does not exist$/) do |label|
  $api_test.access.remove_role_if_present(label)
end

When(/^I delete the access group "([^"]*)"$/) do |label|
  raise ScriptError, "The access group #{label} could not be deleted" unless $api_test.access.delete_role(label) == 1
end

Then(/^the access group "([^"]*)" should be present$/) do |label|
  raise ScriptError, "The access group #{label} is not present" unless $api_test.access.role_present?(label)
end

Then(/^the access group "([^"]*)" should not be present$/) do |label|
  raise ScriptError, "The access group #{label} is present" if $api_test.access.role_present?(label)
end

When(/^I call access\.create_role\(\) with label "([^"]*)"(?: copying the permissions of ((?:"[^"]*"(?: and )?)+))?$/) do |label, sources|
  role = $api_test.access.create_role(label, "QE RBAC #{label}", sources.to_s.scan(/"([^"]*)"/).flatten)
  raise ScriptError, "The access group #{label} was created as #{role['label']}" unless role['label'] == label
end

When(/^I call access\.list_namespaces\(\)$/) do
  @permissions = $api_test.access.list_namespaces
end

When(/^I call access\.list_permissions\(\) on "([^"]*)"$/) do |label|
  @permissions = $api_test.access.list_permissions(label)
end

When(/^I call user\.list_permissions\(\) on user "([^"]*)"$/) do |user|
  @permissions = $api_test.user.list_permissions(user)
end

When(/^I call access\.grant_access\(\) on "([^"]*)" with namespace "([^"]*)" and mode "([RW])"$/) do |label, namespace, mode|
  raise ScriptError, "Access to #{namespace} (#{mode}) was not granted to #{label}" unless $api_test.access.grant_access(label, [namespace], [mode]) == 1
end

When(/^I call access\.revoke_access\(\) on "([^"]*)" with namespace "([^"]*)" and mode "([RW])"$/) do |label, namespace, mode|
  raise ScriptError, "Access to #{namespace} (#{mode}) was not revoked from #{label}" unless $api_test.access.revoke_access(label, [namespace], [mode]) == 1
end

Then(/^I should get permission "([^"]*)" with mode "([RW])"$/) do |namespace, mode|
  raise ScriptError, "Permission #{namespace} (#{mode}) not found" unless $api_test.access.permission_listed?(@permissions, namespace, mode)
end

Then(/^I should not get permission "([^"]*)" with mode "([RW])"$/) do |namespace, mode|
  raise ScriptError, "Permission #{namespace} (#{mode}) found" if $api_test.access.permission_listed?(@permissions, namespace, mode)
end

Then(/^I should get no permissions$/) do
  raise ScriptError, "Unexpected permissions: #{@permissions.map { |perm| perm['namespace'] }.join(', ')}" unless @permissions.empty?
end

Then(/^I should get an API fault with "([^"]*)" when I call access\.list_roles\(\)$/) do |message|
  expect_api_fault(message, http_status: 403) { $api_test.access.list_roles }
end

Then(/^I should get an API fault with "([^"]*)" when I call access\.create_role\(\) with label "([^"]*)"$/) do |message, label|
  expect_api_fault(message, http_status: 403) { $api_test.access.create_role(label, "QE RBAC #{label}") }
end

Then(/^I should get an API fault with "([^"]*)" when I call access\.delete_role\(\) on "([^"]*)"$/) do |message, label|
  expect_api_fault(message) { $api_test.access.delete_role(label) }
end

Then(/^I should get an API fault with "([^"]*)" when I call access\.grant_access\(\) on "([^"]*)" with namespace "([^"]*)" and mode "([RW])"$/) do |message, label, namespace, mode|
  expect_api_fault(message) { $api_test.access.grant_access(label, [namespace], [mode]) }
end

# channel namespace

When(/^I call channel\.list_software_channels\(\)$/) do
  @software_channels = $api_test.channel.list_software_channels
end

Then(/^I should get at least one software channel$/) do
  raise ScriptError, 'No software channel listed' if @software_channels.empty?
end

When(/^I create a repo with label "([^"]*)" and url$/) do |label|
  url = "http://#{get_target('server').full_hostname}/pub/AnotherRepo/"
  assert($api_test.channel.software.create_repo(label, url))
end

When(/^I create a repo with label "([^"]*)" and a source URL of "([^"]*)" characters on the hub$/) do |label, length|
  url = padded_repo_url("http://#{get_target('server').full_hostname}/pub/AnotherRepo/", length.to_i)
  result = api_client_for('server').channel.software.create_repo(label, url)
  raise StandardError, "Repo #{label} with a #{url.length}-character URL was not created, API returned #{result}" unless result
end

When(/^I associate repo "([^"]*)" with channel "([^"]*)"$/) do |repo_label, channel_label|
  assert($api_test.channel.software.associate_repo(channel_label, repo_label))
end

When(/^I create the following channels:$/) do |table|
  channels = table.hashes
  channels.each do |ch|
    assert_equal(1, $api_test.channel.software.create(ch['LABEL'], ch['NAME'], ch['SUMMARY'], ch['ARCH'], ch['PARENT']))
  end
end

When(/^I delete the software channel with label "([^"]*)"$/) do |label|
  assert_equal(1, $api_test.channel.software.delete(label))
end

When(/^I delete the repo with label "([^"]*)"$/) do |label|
  assert_equal(1, $api_test.channel.software.remove_repo(label))
end

Then(/^something should get listed with a call of listSoftwareChannels$/) do
  assert_equal(false, $api_test.channel.get_software_channels_count < 1)
end

Then(/^"([^"]*)" should get listed with a call of listSoftwareChannels$/) do |label|
  assert($api_test.channel.channel_verified?(label))
end

Then(/^"([^"]*)" should not get listed with a call of listSoftwareChannels$/) do |label|
  assert_equal(false, $api_test.channel.channel_verified?(label))
end

Then(/^"([^"]*)" should be the parent channel of "([^"]*)"$/) do |parent, child|
  assert($api_test.channel.software.parent_channel?(child, parent))
end

Then(/^channel "([^"]*)" should have attribute "([^"]*)" that is a date$/) do |label, attr|
  ret = $api_test.channel.software.get_details(label)
  assert(ret)
  assert $api_test.date?(ret[attr])
end

Then(/^channel "([^"]*)" should not have attribute "([^"]*)"$/) do |label, attr|
  ret = $api_test.channel.software.get_details(label)
  assert(ret)
  assert_equal(false, ret.key?(attr))
end

Then(/^channel "([^"]*)" should be (enabled|disabled) on "([^"]*)"$/) do |channel, state, host|
  node = get_target(host)
  system_id = get_system_id(node)

  channels = $api_test.channel.software.list_system_channels(system_id)

  assert_equal(state == 'enabled', channels.include?(channel))
end

Then(/^"(\d+)" channels should be enabled on "([^"]*)"$/) do |count, host|
  node = get_target(host)
  system_id = get_system_id(node)

  channels = $api_test.channel.software.list_system_channels(system_id)

  assert_equal(count, channels.size)
end

Then(/^"(\d+)" channels with prefix "([^"]*)" should be enabled on "([^"]*)"$/) do |count, prefix, host|
  node = get_target(host)
  system_id = get_system_id(node)

  channels = $api_test.channel.software.list_system_channels(system_id)

  assert_equal(count, channels.select { |channel| channel.start_with?(prefix) }.size)
end

# activationkey namespace

Then(/^I should get some activation keys$/) do
  raise ScriptError if $api_test.activationkey.get_activation_keys_count < 1
end

When(/^I create an activation key with id "([^"]*)", description "([^"]*)"(?:, base channel "([^"]*)")?(?:, limit of (\d+))?(?: and contact method "([^"]*)")?$/) do |id, description, base_channel_label, usage_limit_str, contact_method|
  base_channel_label ||= ''
  contact_method     ||= 'default'
  usage_limit        = usage_limit_str.nil? ? 10 : usage_limit_str.to_i

  activation_key = $api_test.activationkey.create(
    id,
    description,
    base_channel_label,
    usage_limit
  )

  raise ScriptError, 'Key creation failed' if activation_key.nil?
  raise ScriptError, 'Bad key name' unless activation_key == "1-#{id}"

  success = $api_test.activationkey.details_set?(
    activation_key,
    description,
    base_channel_label,
    usage_limit,
    contact_method
  )

  raise 'Failed to set activation key details' unless success
end

When(/^I set the entitlements of the activation key "([^"]*)" to "([^"]*)"$/) do |activation_key, entitlements|
  entitlements_array = entitlements.split(',').map(&:strip).reject(&:empty?)
  $api_test.activationkey.set_entitlement(activation_key, entitlements_array)
end

Then(/^I should get the new activation key "([^"]*)"$/) do |activation_key|
  raise ScriptError unless $api_test.activationkey.verified?(activation_key)
end

Then(/^the activation key "([^"]*)" should not exist$/) do |activation_key|
  raise ScriptError, "Activation key #{activation_key} still exists" if $api_test.activationkey.verified?(activation_key)
end

When(/^I delete the activation key "([^"]*)"$/) do |activation_key|
  raise ScriptError unless $api_test.activationkey.delete(activation_key)
  raise ScriptError if $api_test.activationkey.verified?(activation_key)
end

When(/^I set the description of the activation key "([^"]*)" to "([^"]*)"$/) do |activation_key, description|
  raise RuntimeError unless $api_test.activationkey.details_set?(activation_key, description, '', 10, 'default')
end

Then(/^I get the description "([^"]*)" for the activation key "([^"]*)"$/) do |description, activation_key|
  details = $api_test.activationkey.get_details(activation_key)
  log 'Key details:'
  details.each_pair do |k, v|
    log "  #{k}: #{v}"
  end
  log
  raise ScriptError unless details['description'] == description
end

When(/^I create an activation key including custom channels for "([^"]*)" via API(?: on (server|server2|server3|hub|peripheral1|peripheral2))?$/) do |client, host|
  host ||= 'server'
  api_test = api_client_for(host)

  # Create a key with the base channel for this client
  id = description = "#{client}_key"
  if client == 'proxy'
    # In hub BV topologies peripheral1/peripheral2 use proxy2/proxy3, not the generic 'proxy' host.
    proxy_host = { 'peripheral1' => 'proxy2', 'peripheral2' => 'proxy3' }.fetch(host, 'proxy')
    client = 'proxy_nontransactional' unless host_transactional?(proxy_host)
  end
  client = 'server_nontransactional' if client == 'server' && !host_transactional?(host)
  base_channel_label = LABEL_BY_BASE_CHANNEL[product][BASE_CHANNEL_BY_CLIENT[product][BOOTSTRAP_CLIENT_BY_CLIENT.fetch(client, client)]]

  key = api_test.activationkey.create(id, description, base_channel_label, 100)
  raise StandardError, 'Error creating activation key via the API' if key.nil?

  $stdout.puts "Activation key #{key} created"
  contact_method = client.include?('sshminion') ? 'ssh-push' : 'default'
  success = api_test.activationkey.details_set?(key, description, base_channel_label, 100, contact_method)
  raise 'Failed to set activation key details' unless success

  api_test.activationkey.set_entitlement(key, ['osimage_build_host']) if client.include?('buildhost')

  # Attach the child channels appropriate for this client's role
  child_channels = child_channels_for_activation_key(client, base_channel_label, api_test)
  $stdout.puts "Child_channels for #{key}: <#{child_channels}>"
  api_test.activationkey.add_child_channels(key, child_channels)
end

# actionchain namespace

When(/^I create an action chain with label "(.*?)" via API$/) do |label|
  action_id = $api_test.actionchain.create_chain(label)
  refute(action_id < 1)
  $chain_label = label
end

When(/^I see label "(.*?)" when I list action chains via API$/) do |label|
  assert_includes($api_test.actionchain.list_chains, label)
end

When(/^I delete the action chain via API$/) do
  $api_test.actionchain.delete_chain($chain_label)
end

When(/^I delete an action chain, labeled "(.*?)", via API$/) do |label|
  $api_test.actionchain.delete_chain(label)
end

When(/^I delete all action chains via API$/) do
  $api_test.actionchain.list_chains.each do |label|
    log "Delete chain: #{label}"
    $api_test.actionchain.delete_chain(label)
  end
end

# Renaming chain
Then(/^I rename the action chain with label "(.*?)" to "(.*?)" via API$/) do |old_label, new_label|
  $api_test.actionchain.rename_chain(old_label, new_label)
end

Then(/^there should be a new action chain with the label "(.*?)" listed via API$/) do |label|
  assert_includes($api_test.actionchain.list_chains, label)
end

Then(/^there should be no action chain with the label "(.*?)" listed via API$/) do |label|
  refute_includes($api_test.actionchain.list_chains, label)
end

# Schedule scenario
When(/^I add the script "(.*?)" to the action chain via API$/) do |script|
  refute($api_test.actionchain.add_script_run($client_id, $chain_label, 'root', 'root', 300, "#!/bin/bash\n#{script}") < 1)
end

Then(/^I should be able to see all these actions in the action chain via API$/) do
  actions = $api_test.actionchain.list_chain_actions($chain_label)
  refute_nil(actions)
  log 'Running actions:'
  actions.each do |action|
    log "\t- #{action['label']}"
  end
end

# Reboot
When(/^I add a system reboot to the action chain via API$/) do
  refute($api_test.actionchain.add_system_reboot($client_id, $chain_label) < 1)
end

# Packages operations
When(/^I add a package install to the action chain via API$/) do
  pkgs = $api_test.system.list_all_installable_packages($client_id)
  refute_nil(pkgs)
  refute_empty(pkgs)
  refute($api_test.actionchain.add_package_install($client_id, [pkgs[0]['id']], $chain_label) < 1)
end

When(/^I add a package removal to the action chain via API$/) do
  pkgs = $api_test.system.list_all_installable_packages($client_id)
  refute($api_test.actionchain.add_package_removal($client_id, [pkgs[0]['id']], $chain_label) < 1)
end

When(/^I add a package upgrade to the action chain via API$/) do
  pkgs = $api_test.system.list_latest_upgradable_packages($client_id)
  refute_nil(pkgs)
  refute_empty(pkgs)
  refute($api_test.actionchain.add_package_upgrade($client_id, [pkgs[0]['to_package_id']], $chain_label) < 1)
end

When(/^I add a package verification to the action chain via API$/) do
  pkgs = $api_test.system.list_all_installable_packages($client_id)
  refute_nil(pkgs)
  refute_empty(pkgs)
  refute($api_test.actionchain.add_package_verify($client_id, [pkgs[0]['id']], $chain_label) < 1)
end

# Manage actions within the action chain
When(/^I remove each action within the chain via API$/) do
  actions = $api_test.actionchain.list_chain_actions($chain_label)
  refute_nil(actions)
  actions.each do |action|
    refute($api_test.actionchain.remove_action($chain_label, action['id']).negative?)
    log "\t- Removed \"#{action['label']}\" action"
  end
end

Then(/^the current action chain should be empty$/) do
  assert_empty($api_test.actionchain.list_chain_actions($chain_label))
end

# Scheduling the action chain
When(/^I schedule the action chain via API$/) do
  refute($api_test.actionchain.schedule_chain($chain_label, DateTime.now).negative?)
end

When(/^I wait until there are no more action chains listed via API$/) do
  repeat_until_timeout(message: 'Action Chains still present') do
    break if $api_test.actionchain.list_chains.empty?

    $api_test.actionchain.list_chains.each do |label|
      log "Chain still present: #{label}"
    end
    log
    sleep 2
  end
end

# schedule API

Then(/^I should see scheduled action, called "(.*?)", listed via API$/) do |label|
  assert_includes($api_test.schedule.list_in_progress_actions.map { |a| a['name'] }, label)
end

Then(/^I cancel all scheduled actions via API$/) do
  actions =
    $api_test.schedule.list_in_progress_actions.reject do |action|
      action['prerequisite']
    end

  actions.each do |action|
    log "\t- Try to cancel \"#{action['name']}\" action"
    begin
      $api_test.schedule.cancel_actions([action['id']])
    rescue StandardError
      $api_test.schedule.list_in_progress_systems(action['id']).each do |system|
        $api_test.schedule.fail_system_action(system['server_id'], action['id'])
      end
    end
    log "\t- Removed \"#{action['name']}\" action"
  end
end

Then(/^I wait until there are no more scheduled actions listed via API$/) do
  repeat_until_timeout(message: 'Scheduled actions still present') do
    break if $api_test.schedule.list_in_progress_actions.empty?

    $api_test.schedule.list_in_progress_actions.each do |action|
      log "Action still in progress: #{action}"
    end
    log
    sleep 2
  end
end

# provisioning.powermanagement namespace

When(/^I fetch power management values$/) do
  @powermgmt_result = $api_test.system.provisioning.powermanagement.get_details($client_id)
end

Then(/^power management results should have "([^"]*)" for "([^"]*)"$/) do |value, hkey|
  assert_equal(value, @powermgmt_result[hkey])
end

Then(/^I set power management value "([^"]*)" for "([^"]*)"$/) do |value, hkey|
  $api_test.system.provisioning.powermanagement.set_details($client_id, { hkey => value })
end

Then(/^I turn power on$/) do
  $api_test.system.provisioning.powermanagement.power_on($client_id)
end

Then(/^I turn power off$/) do
  $api_test.system.provisioning.powermanagement.power_off($client_id)
end

Then(/^I do power management reboot$/) do
  $api_test.system.provisioning.powermanagement.reboot($client_id)
end

Then(/^the power status is "([^"]*)"$/) do |estat|
  stat = $api_test.system.provisioning.powermanagement.get_status($client_id)
  assert(stat) if estat == 'on'
  assert(!stat) if estat == 'off'
end

# audit namespace

When(/^I call audit\.list_systems_by_patch_status\(\) with CVE identifier "([^"]*)"$/) do |cve_identifier|
  @result_list = $api_test.audit.list_systems_by_patch_status(cve_identifier) || []
  log "Result list: #{@result_list}"
end

Then(/^the call audit\.list_systems_by_patch_status\(\) with CVE identifier "([^"]*)" should fail$/) do |cve_identifier|
  begin
    result = $api_test.audit.list_systems_by_patch_status(cve_identifier)
  rescue StandardError => e
    log "Expected API failure: #{e.class}: #{e.message}"
    next
  end
  raise ScriptError, "The audit of #{cve_identifier} returned #{result} instead of failing"
end

Then(/^I should get status "([^"]+)" for system "([0-9]+)"$/) do |status, system|
  @result = @result_list.select { |item| item['system_id'] == system.to_i }
  refute_empty(@result)
  @result = @result[0]
  assert_equal(status, @result['patch_status'])
end

Then(/^I should get status "([^"]+)" for "([^"]+)"$/) do |status, host|
  node = get_target(host)
  step %(I should get status "#{status}" for system "#{get_system_id(node)}")
end

Then(/^I should get the "([^"]*)" channel label$/) do |channel_label|
  assert(@result['channel_labels'].include?(channel_label))
end

Then(/^I should get the "([^"]*)" patch$/) do |patch|
  log "result: #{@result}"
  assert(@result['errata_advisories'].include?(patch))
end

# configchannel namespace

Then(/^channel "([^"]*)" should exist$/) do |channel|
  assert_equal(1, $api_test.configchannel.channel_exists(channel))
end

Then(/^channel "([^"]*)" should contain file "([^"]*)"$/) do |channel, file|
  result = $api_test.configchannel.list_files(channel)
  assert_equal(1, result.count { |item| item['path'] == file })
end

Then(/^"([^"]*)" should be subscribed to channel "([^"]*)"$/) do |host, channel|
  system_name = get_system_name(host)
  result = $api_test.configchannel.list_subscribed_systems(channel)
  assert_equal(1, result.count { |item| item['name'] == system_name })
end

Then(/^"([^"]*)" should not be subscribed to channel "([^"]*)"$/) do |host, channel|
  system_name = get_system_name(host)
  result = $api_test.configchannel.list_subscribed_systems(channel)
  assert_equal(0, result.count { |item| item['name'] == system_name })
end

When(/^I create state channel "([^"]*)" via API$/) do |channel|
  $api_test.configchannel.create(channel, channel, channel, 'state')
end

When(/^I create state channel "([^"]*)" containing "([^"]*)" via API$/) do |channel, contents|
  $api_test.configchannel.create_with_pathinfo(channel, channel, channel, 'state', { 'contents' => contents })
end

When(/^I call configchannel.get_file_revision\(\) with file "([^"]*)", revision "([^"]*)" and channel "([^"]*)" via API$/) do |file_path, revision, channel|
  @get_file_revision_result = $api_test.configchannel.get_file_revision(channel, file_path, revision.to_i)
end

Then(/^I should get file contents "([^"]*)"$/) do |contents|
  assert_equal(contents, @get_file_revision_result['contents'])
end

When(/^I add file "([^"]*)" containing "([^"]*)" to channel "([^"]*)"$/) do |file, contents, channel|
  $api_test.configchannel.create_or_update_path(channel, file, contents)
end

When(/^I deploy all systems registered to channel "([^"]*)"$/) do |channel|
  $api_test.configchannel.deploy_all_systems(channel)
end

When(/^I delete channel "([^"]*)" via API((?: without error control)?)$/) do |channel, error_control|
  begin
    $api_test.configchannel.delete_channels([channel])
  rescue StandardError
    raise SystemCallError, 'Error deleting channel' if error_control.empty?
  end
end

When(/^I call system.create_system_profile\(\) with name "([^"]*)" and HW address "([^"]*)"$/) do |name, hw_address|
  profile_id = $api_test.system.create_system_profile(name, 'hwAddress' => hw_address)
  refute_nil(profile_id)
end

When(/^I call system\.create_system_profile\(\) with name "([^"]*)" and hostname "([^"]*)"$/) do |name, hostname|
  profile_id = $api_test.system.create_system_profile(name, 'hostname' => hostname)
  refute_nil(profile_id)
end

When(/^I call system\.list_empty_system_profiles\(\)$/) do
  $output = $api_test.system.list_empty_system_profiles
end

Then(/^"([^"]*)" should be present in the result$/) do |profile_name|
  assert($output.one? { |p| p['name'] == profile_name })
end

When(/^I create and modify the kickstart system "([^"]*)" with kickstart label "([^"]*)" and hostname "([^"]*)" via XML-RPC$/) do |name, kslabel, hostname, values|
  # even though it should not happen during a testsuite run, it is useful to know when debugging that
  # this call will raise a SystemCallError if matching systems already exist, the Error message will include a list of the matchings system IDs
  sid = $api_test.system.create_system_profile(name, 'hostname' => hostname)
  $stdout.puts "system_id: #{sid}"

  $api_test.system.create_system_record_with_sid(sid, kslabel)
  # this works only with a 2 column table where the key is in the left column
  variables = values.rows_hash
  $api_test.system.set_variables(sid, variables)
end

When(/^I create "([^"]*)" kickstart tree via the API$/) do |distro_name|
  case distro_name
  when 'fedora_kickstart_distro_api'
    $api_test.kickstart.tree.create_distro(distro_name, '/var/autoinstall/Fedora_12_i386/', 'fake-base-channel-rh-like', 'fedora18')
  when 'testdistro'
    $api_test.kickstart.tree.create_distro(distro_name, '/var/autoinstall/SLES15-SP7-x86_64/DVD1/', 'sle-product-sles15-sp7-pool-x86_64', 'sles15generic')
  else
    # Raise an error for unrecognized value
    raise ArgumentError, "Unrecognized value: #{distro_name}"
  end
end

When(/^I create a "([^"]*)" profile via the API using import file for "([^"]*)" distribution$/) do |profile_name, distro_name|
  canonical_path = Pathname.new(File.join(File.dirname(__FILE__), '/../upload_files/autoinstall/cobbler/mock/empty.xml')).cleanpath
  $api_test.kickstart.create_profile_using_import_file(profile_name, distro_name, canonical_path)
end

When(/^I create a kickstart tree with kernel options via the API$/) do
  $api_test.kickstart.tree.create_distro_w_kernel_options('fedora_kickstart_distro_kernel_api', '/var/autoinstall/Fedora_12_i386/', 'fake-base-channel-rh-like', 'fedora18', 'self_update=0', 'self_update=1')
end

When(/^I update a kickstart tree via the API$/) do
  $api_test.kickstart.tree.update_distro('fedora_kickstart_distro_api', '/var/autoinstall/Fedora_12_i386/', 'fake-base-channel-rh-like', 'generic_rpm', 'self_update=0', 'self_update=1')
end

When(/^I delete profile and distribution using the API for "([^"]*)" kickstart tree$/) do |distro_name|
  $api_test.kickstart.tree.delete_tree_and_profiles(distro_name)
end

When(/I verify channel "([^"]*)" is( not)? modular via the API/) do |channel_label, not_modular|
  is_modular = $api_test.channel.appstreams.modular?(channel_label)
  expected = not_modular.nil?

  raise ScriptError "channel '#{channel_label}' is modular? Expected: #{expected} - got: #{is_modular}" unless is_modular == expected
end

When(/channel "([^"]*)" is( not)? present in the modular channels listed via the API/) do |channel, not_present|
  modular_channels = $api_test.channel.appstreams.list_modular_channels
  is_present = modular_channels.include?(channel)
  expected = not_present.nil?

  raise ScriptError "Expected #{modular_channels} to include '#{channel}'? #{expected} - got: #{is_present}" unless is_present == expected
end

When(/"([^"]*)" module streams "([^"]*)" are available for channel "([^"]*)" via the API/) do |module_name, streams, channel_label|
  expected_streams = streams.split(',').map(&:strip)
  available_streams = $api_test.channel.appstreams.list_module_streams(channel_label)

  expected_streams.each do |expected_stream|
    found =
      available_streams.any? do |stream|
        stream['module'] == module_name && stream['stream'] == expected_stream
      end

    raise ScriptError, "Stream '#{expected_stream}' for module '#{module_name}' not found in the available streams for channel '#{channel_label}'" unless found
  end
end
