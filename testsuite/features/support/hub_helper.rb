# Copyright (c) 2026 SUSE LLC
# SPDX-License-Identifier: MIT

### This file contains the helpers used by the Hub steps (features/step_definitions/hub_steps.rb).

require 'tempfile'

# Logs into the web UI of the given server as its known user, after pointing the browser at it.
# The hub is always logged into as admin: its recorded user may be a per-feature one without the Admin menu.
#
# @param host [String] The server to log into ('server' or its alias 'hub', 'peripheral1', ...).
def login_to_server_as_admin(host)
  switch_to_server(host)
  user, password = $current_ui_host == 'server' ? %w[admin admin] : Credentials.for(host)
  login_as_user(user, password)
end

# Clicks the "Apply Changes" button on the Peripheral Sync Channels page, confirms the
# resulting "Confirm Channel Synchronization Changes" modal, and waits for the success toast.
# The button starts disabled until a checkbox change is registered by the React state.
def click_apply_channels_button
  find_button('Apply Changes', disabled: false, wait: DEFAULT_TIMEOUT).click
  step %(I click on "Confirm" in "Confirm Channel Synchronization Changes" modal)
  step %(I wait until I see "Channels synced correctly to peripheral!" text)
end

# Sets the checkbox at the given xpath to the expected checked state, retrying on "not
# attached to the DOM" errors caused by the peripheral channel table re-rendering on
# expand/filter. Compares against the checkbox's own current state first: if it already
# matches, does nothing. Otherwise clicks it and re-reads it to confirm it actually landed
# on the expected state -- the table's re-render sometimes shifts rows under a stale xpath,
# so a click can silently toggle a different channel's checkbox instead of this one, which a
# blind ".check" would never catch. Returns whether a change was made.
def set_channel_checkbox_state(xpath, expected_checked)
  attempts = 0
  begin
    checkbox = find(:xpath, xpath)
    return false if checkbox.checked? == expected_checked

    checkbox.click
    actual_checked = find(:xpath, xpath).checked?
    unless actual_checked == expected_checked
      raise "Checkbox at #{xpath} is #{actual_checked ? 'checked' : 'unchecked'} after " \
            "clicking, expected #{expected_checked ? 'checked' : 'unchecked'}"
    end

    true
  rescue Playwright::Error => e
    raise unless e.message.include?('not attached to the DOM')

    attempts += 1
    retry if attempts < 3
    raise
  end
end

# Fetches the PEM-encoded root CA certificate that actually signed the
# certificate a peripheral node is currently serving on port 443.
#
# This used to just try known cert file paths on disk (mgradm's default
# self-signed CA location, the container-internal uyuni CA) and return
# whichever was found first. That breaks for a hub-signed peripheral: mgradm
# always writes its own "LOCAL-RHN-ORG-TRUSTED-SSL-CERT" CA to
# /etc/pki/trust/anchors/#{fqdn}.crt on install regardless of any custom
# --ssl-server-cert/--ssl-ca-root flags, so the old first fallback matched and
# returned that CA -- not the hub's CA that actually signed the served
# certificate, causing the hub to trust the wrong CA at registration and later
# fail outbound XMLRPC calls with "x509: certificate signed by unknown
# authority". Instead, read the issuer hash off the certificate actually being
# served and return whichever candidate CA file matches it.
def peripheral_root_ca(node)
  fqdn = node.full_hostname
  issuer_hash, code = node.run(
    "echo | openssl s_client -connect localhost:443 -servername #{fqdn} 2>/dev/null | openssl x509 -noout -issuer_hash",
    check_errors: false,
    runs_in_container: false
  )
  return '' unless code.zero?

  issuer_hash = issuer_hash.strip
  candidate_cas = [
    "#{HUB_SSL_BUILD_DIR}/RHN-ORG-TRUSTED-SSL-CERT",
    "/etc/pki/trust/anchors/#{fqdn}.crt",
    '/etc/uyuni/ca.crt'
  ]
  candidate_cas.each do |ca_path|
    subject_hash, ca_code = node.run("openssl x509 -in #{ca_path} -noout -subject_hash 2>/dev/null",
                                     check_errors: false,
runs_in_container: false)
    next unless ca_code.zero? && subject_hash.strip == issuer_hash

    ca_content, = node.run("openssl x509 -in #{ca_path} -outform PEM", check_errors: false, runs_in_container: false)
    return ca_content.strip
  end
  ''
end

# Returns the hub XMLRPC API connection opened by "I am connected to the hub XMLRPC API".
def hub_api
  get_context('hub_api') || raise(StandardError, 'Not connected; run "I am connected to the hub XMLRPC API" first')
end

# Returns the ID of a registered peripheral, as listed by hub.listServerIds.
def hub_server_id_of(host)
  api_client_for('server').system.retrieve_server_id(get_system_name(host))
end

# The gateway reuses the hub credentials on every peripheral, so the per-feature user, which only
# exists on the hub, cannot be used: the peripheral login fails and the forwarded call has no session.
# No identity is recorded for this pseudo host, so Credentials returns its admin default.
def hub_gateway_credentials
  Credentials.for('hub_gateway')
end

# Returns the ids of the systems a server lists, sorted to compare responses from different calls.
def system_ids(systems)
  systems.to_a.map { |system| system['id'] }.sort
end

# Fails when the web UI is not pointed at the given server. Steps acting on a server page do not
# switch themselves: the scenario names the server with 'I am authorized for the "Admin" section on <host>'.
#
# @param host [String] The server the step needs ('hub', 'server', 'peripheral1', ...).
def ensure_web_ui_on(host)
  current = $current_ui_host || 'server'
  expected = host == 'hub' ? 'server' : host
  return if current == expected

  raise ScriptError, "The web UI is on #{current}, not on #{host}: add 'I am authorized for the \"Admin\" section on #{host}' to the scenario"
end

# Opens a hub configuration page. The scenario must have logged into the hub as admin first.
def follow_hub_menu(entry)
  ensure_web_ui_on('hub')
  step %(I follow the left menu "Admin > Hub Configuration > #{entry}")
end

# Returns a value stored with add_context, raising when it is missing or empty.
def stored_context!(key)
  value = get_context(key)
  raise StandardError, "Nothing stored for #{key}" if value.to_s.empty?

  value
end

# Selects the root CA mode of the "Add peripheral" form and fills in the certificate.
#
# @param mode [Symbol] :none, :paste or :upload
# @param ca_content [String, nil] The PEM certificate, for :paste and :upload
def fill_peripheral_root_ca(mode, ca_content)
  case mode
  when :none
    step %(I check radio button "Not needed")
  when :paste
    step %(I check radio button "Paste the data")
    find("textarea[name='rootCA_pastedData']").set(ca_content)
  when :upload
    step %(I check radio button "Upload a file")
    Tempfile.create(%w[hub_root_ca .pem]) do |file|
      file.write(ca_content)
      file.flush
      attach_file('rootCA_uploadedFile', file.path)
    end
  end
end

# Fills and submits the hub "Add peripheral" form.
#
# @param host [String] The peripheral host.
# @param credentials [Array<String>, nil] Administrator user and password; nil to register with a token.
# @param token [String, nil] The access token, when registering with a token.
# @param root_ca [Symbol] :auto (the CA the peripheral serves, if found), :none, :paste or :upload.
# @param ca_content [String, nil] The certificate for :paste and :upload.
def register_peripheral(host, credentials: nil, token: nil, root_ca: :auto, ca_content: nil)
  node = get_target(host)
  if root_ca == :auto
    ca_content = peripheral_root_ca(node)
    root_ca = ca_content.empty? ? :none : :paste
  end
  follow_hub_menu('Peripherals Configuration')
  step %(I click on "addPeripheral")
  step %(I enter "#{node.full_hostname}" as "serverFqdn")
  if token
    step %(I check radio button "Existing token")
    step %(I enter "#{token}" as "token")
  else
    step %(I check radio button "Administrator User/Password")
    step %(I enter "#{credentials.first}" as "username")
    step %(I enter "#{credentials.last}" as "password")
  end
  fill_peripheral_root_ca(root_ca, ca_content)
  step %(I click on "Register")
end

# peripheral1 is signed by the hub's own CA, so the form's "Root CA certificate = Not needed"
# path applies; peripheral2 has its own CA, which the hub needs to be given.
def same_ca_root_ca(host)
  host == 'peripheral1' ? :none : :auto
end

# Issues an access token on a server for the given FQDN and returns it.
def issue_access_token(host, fqdn)
  using_server(host) do
    visit('/rhn/manager/admin/hub/access-tokens')
    step %(I click on "Add token")
    step %(I click on "Issue a new token")
    step %(I enter "#{fqdn}" as "fqdn")
    step %(I click on "Issue")
    token = find('#generated-token', wait: DEFAULT_TIMEOUT).value.strip
    raise StandardError, "Empty token returned from #{host}" if token.empty?

    token
  end
end

# Chooses the peripheral organization of a checked channel row. The org select only renders
# for a checked row, so this must run before the changes are applied.
def select_target_organization(org, channel)
  # The org select's data-testid is keyed by the channel's internal numeric ID
  # (e.g. "org-select-125"), which isn't known ahead of time -- scope the lookup
  # to the table row matching the channel name instead.
  row_xpath = "//tr[contains(., '#{channel}')]"
  find(:xpath, "#{row_xpath}//div[contains(@class, 'org-select') and contains(@class, '__control')]").click
  find(:xpath, "//div[contains(@class, 'org-select') and contains(@class, '__option') and contains(., '#{org}')]", match: :first).click
end

# Returns the start time recorded by "I initiate channel sync from peripheral", failing when it is
# missing: an empty time would match every old RepoMDError line in the taskomatic log.
def taskomatic_check_start_time(host)
  get_context("#{host}_taskomatic_check_start_time") ||
    raise(ScriptError, "No sync start time for #{host}: run 'I initiate channel sync from peripheral' first")
end

# Tells whether a spacewalk-repo-sync process runs on the node. pgrep exits 1 when nothing matches;
# any other failure (mgrctl or ssh error, missing pgrep) must not be mistaken for an idle node.
def repo_sync_running?(node)
  _output, code = node.run('pgrep -f "[s]pacewalk-repo-sync"', check_errors: false, exec_option: '--')
  raise StandardError, "Could not check for running repo-sync processes (exit code #{code})" unless [0, 1].include?(code)

  code.zero?
end

# Waits until the repo-sync processes of a scheduled synchronization are over: 3 consecutive idle polls,
# since taskomatic starts one process per channel with short gaps in between. Idle polls only count once a
# sync has been seen or the 2-minute grace period for taskomatic to pick up the schedule has passed.
#
# @param host [String] The node running the synchronization.
# @param timeout [Integer] The maximum wait in seconds.
# @param on_poll [Proc, nil] Called on each poll, e.g. to fail early.
def wait_for_repo_syncs_to_finish(host, timeout, on_poll: nil)
  node = get_target(host)
  idle_polls = 0
  sync_seen = false
  started_at = Time.now
  repeat_until_timeout(timeout: timeout, message: "Channel syncs still running on #{host}") do
    on_poll&.call(node)
    running = repo_sync_running?(node)
    sync_seen ||= running
    idle_polls = running ? 0 : idle_polls + 1
    break if idle_polls >= 3 && (sync_seen || Time.now - started_at >= 120)

    sleep 5
  end
end

# Raises when taskomatic logged a RepoMDError on the host since the recorded start time.
def raise_on_repomd_error(host, node)
  start_time = taskomatic_check_start_time(host)
  raise StandardError, "RepoMDError present in taskomatic log on #{host} since #{start_time}" if recent_taskomatic_repomd_error?(node, start_time)
end

# Confirms hub-side peripheral deregistration, tolerating the "Error deregistering server"
# cleanup-timeout modal (BUG-039): the hub's cleanup call to the peripheral can time out, in
# which case the UI offers a "Deregister without cleanup" fallback that removes the
# registration anyway. Without this, the step would sit waiting the full DEFAULT_TIMEOUT for
# a success text that never appears once the timeout modal has taken over.
def confirm_hub_deregistration(fqdn)
  step %(I click on "Deregister" in "Confirm deregistration" modal)
  success_text = "#{fqdn} has been successfully deregistered"
  cleanup_timeout_text = 'Cleanup timed out. Please check if the machine is reachable.'
  raise StandardError, "Neither deregistration success nor the cleanup-timeout modal appeared for #{fqdn}" unless
    check_text?(success_text, text2: cleanup_timeout_text, timeout: DEFAULT_TIMEOUT)

  return unless has_content?(cleanup_timeout_text, wait: 0)

  log "WARN: deregistering #{fqdn} hit the cleanup-timeout modal (BUG-039) - falling back to 'Deregister without cleanup'"
  step %(I click on "Deregister without cleanup" in "Error deregistering server" modal)
  step %(I wait until I see "#{success_text}" text)
end

# Fills and submits the bootstrapping form of the current server for a host.
def bootstrap_from_ui(host, activation_key = nil)
  follow_left_menu('Systems > Bootstrapping')
  step %(I enter the hostname of "#{host}" as "hostname")
  step %(I enter "22" as "port")
  step %(I enter "root" as "user")
  step %(I enter "linux" as "password")
  step %(I select "#{activation_key}" from "activationKeys") if activation_key
  step %(I click on "Bootstrap")
  raise StandardError, "Bootstrap of #{host} did not initiate" unless page.has_content?('Bootstrap process initiated.', wait: DEFAULT_TIMEOUT)
end

# Returns the systems registered on a server whose name is the system name of a host.
def systems_registered_as(host, on:)
  system_name = get_system_name(host)
  api_client_for(on).system.search_by_name(Regexp.escape(system_name)).select { |system| system['name'] == system_name }
end

# Returns the directory name rhn-ssl-tool uses under HUB_SSL_BUILD_DIR for an FQDN:
# it strips the last two labels (xxx.yyy.zzz.com -> xxx.yyy), see sslToolLib.getMachineName.
def ssl_tool_machine_name(fqdn)
  labels = fqdn.split('.')
  labels.length < 3 ? fqdn : labels[0..-3].join('.')
end

# Returns the paths of the hub-signed CA, server certificate and server key
# as laid out on the peripheral host for the given FQDN.
def hub_signed_cert_paths(fqdn)
  {
    ca: "#{HUB_SSL_BUILD_DIR}/RHN-ORG-TRUSTED-SSL-CERT",
    cert: "#{HUB_SSL_BUILD_DIR}/peripheral-#{fqdn}-server.crt",
    key: "#{HUB_SSL_BUILD_DIR}/peripheral-#{fqdn}-server.key"
  }
end

# A "podman ps" hit only proves *a* server is running on the peripheral, not that
# it is serving the hub-signed certificate this scenario expects. A server
# installed before this scenario runs (e.g. sumaform not honoring
# skip_server_install) used to skip installation here silently, leaving a
# self-signed peripheral cert in place - the mismatch only surfaced much later,
# and confusingly, as an "x509: certificate signed by unknown authority" error on
# an unrelated hub XMLRPC unicast/multicast call. Fail fast here instead.
def verify_hub_signed_cert_is_served!(peripheral, node, fqdn, paths)
  hub_ca_subject, = node.run("openssl x509 -in #{paths[:ca]} -noout -subject", runs_in_container: false, check_errors: false)
  served_issuer, = node.run(
    "echo | openssl s_client -connect localhost:443 -servername #{fqdn} 2>/dev/null | openssl x509 -noout -issuer",
    runs_in_container: false,
    check_errors: false
  )
  hub_ca_dn = hub_ca_subject.strip.sub(/^subject=/, '')
  served_dn = served_issuer.strip.sub(/^issuer=/, '')
  unless hub_ca_dn == served_dn
    raise StandardError,
          "Server container already running on #{peripheral} but serving a certificate issued by " \
          "'#{served_dn}', not the hub-signed CA ('#{hub_ca_dn}'). The peripheral must not have a server " \
          'pre-installed before this scenario runs - uninstall the existing server and rerun.'
  end

  log "Server container already running on #{peripheral} and already serving the hub-signed certificate, skipping installation"
end
