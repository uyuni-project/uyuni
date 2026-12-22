# Copyright (c) 2013-2026 SUSE LLC.
# SPDX-License-Identifier: MIT

require 'erb'
require 'json'
require 'tempfile'
require 'yaml'
require 'nokogiri'
require 'timeout'
require 'rubygems'
require_relative 'kubernetes'
require_relative 'constants'
require_relative 'api_test'

# Persistently switch the active Capybara session and app_host to a different
# server. Unlike using_server, this does NOT revert automatically - it stays in
# effect until the next switch_to_server/using_server call, or until a new feature
# file begins (see the feature-scope Before hook in env.rb, which resets it back to
# the hub). Capybara caches named sessions internally, so switching back to a host
# that was already logged into reuses the same browser session (cookies, login
# state) for free.
def switch_to_server(host)
  effective_host = host.nil? || host == 'hub' ? 'server' : host
  Capybara.session_name = effective_host == 'server' ? :default : effective_host
  Capybara.app_host = "https://#{get_target(effective_host).full_hostname}"
  $current_ui_host = effective_host
end

# Switch the active Capybara session and app_host to a different server for the
# duration of the block, then restore the previous session, app_host, and host
# tracking. Each server gets its own isolated browser session (separate
# cookies, history), so two servers can be logged into simultaneously.
#
# Usage:
#   using_server('server2') do
#     visit('/rhn/YourRhn.do')
#   end
#   # previously-active session/app_host is restored after the block
def using_server(host)
  previous_session_name = Capybara.session_name
  previous_app_host = Capybara.app_host
  previous_ui_host = $current_ui_host
  switch_to_server(host)
  yield
ensure
  Capybara.session_name = previous_session_name
  Capybara.app_host = previous_app_host
  $current_ui_host = previous_ui_host
end

# Returns the current URL of the driver.
#
# @return [String] The current URL.
def current_url
  driver.current_url
end

# Counts the number of items in a table.
#
# @return [String] The number of items in the table.
# @raise [ScriptError] If there is an error counting the items.
def count_table_items
  items_label_xpath = '//button[contains(text(), \'Items \')]'
  raise ScriptError, 'Error counting items' unless (items_label = find(:xpath, items_label_xpath).text)

  items_label.split('of ')[1].strip
end

# Tells whether the run happens before the server has been deployed.
#
# @return [Boolean] True if the UYUNI_NOT_INSTALLED environment variable is set to 'true'.
def uyuni_not_installed?
  ENV['UYUNI_NOT_INSTALLED'] == 'true'
end

# Returns the protocol prefix used to reach the servers ('http://' in debug mode).
def server_protocol
  $debug_mode ? 'http://' : 'https://'
end

# Determines the product type (Uyuni or SUSE Manager), caching it in a file so that parallel runs against
# the same server do not each open an SSH connection to detect it.
#
# @return [String, nil] The product name, or nil when UYUNI_NOT_INSTALLED is set.
def product
  return $product unless $product.nil?
  return if uyuni_not_installed?

  cache_file = "/tmp/product_#{get_target('server').full_hostname}"
  cached = File.read(cache_file).strip if File.exist?(cache_file)
  return $product = cached if ['Uyuni', 'SUSE Manager'].include?(cached)

  $product = detect_product
  # Write to a temp file and rename, so a concurrent process never reads a partial file
  File.write("#{cache_file}.#{Process.pid}", $product)
  File.rename("#{cache_file}.#{Process.pid}", cache_file)
  $product
end

# Determines the product type (Uyuni or SUSE Manager) based on installed patterns, raises error if undetermined.
#
# @return [String] The product name.
def detect_product
  patterns = { 'patterns-uyuni_server' => 'Uyuni', 'patterns-suma_server' => 'SUSE Manager' }
  server = get_target('server')

  # If running RKE2, first check inside the pod
  if running_rke2?
    pod = get_pod_name('server', 'server')
    patterns.each do |pattern, name|
      _out, code = server.run_local("kubectl exec -n uyuni #{pod} -- rpm -q #{pattern}", check_errors: false)
      return name if code.zero?
    end
  end

  # Check on the host or using traditional containerization (mgrctl)
  patterns.each do |pattern, name|
    _out, code = server.run("rpm -q #{pattern}", check_errors: false)
    return name if code.zero?
  end

  raise NotImplementedError, 'Could not determine product'
end

# Retrieves the full product version using the 'venv-salt-call' command.
#
# @return [String, nil] The full product version if the command execution was successful and
#   the output is not empty, otherwise nil.
def product_version_full
  cmd = 'venv-salt-call --local grains.get product_version | tail -n 1'
  out, code = get_target('server').run(cmd, runs_in_container: false)
  out.strip if code.zero? && !out.nil?
end

# WARN: It's working for /24 mask, but couldn't work properly with others
# Returns the reverse DNS lookup address for a given network address.
#
# @param net [String] The network address in the format "x.x.x.x".
# @return [String] The reverse DNS lookup address in the format "x.x.x.in-addr.arpa".
def get_reverse_net(net)
  a = net.split('.')
  "#{a[2]}.#{a[1]}.#{a[0]}.in-addr.arpa"
end

# Returns true if a RepoMDError line timestamped at or after start_time (a "YYYY-MM-DD HH:MM:SS"
# string from the target node's own clock) exists in the taskomatic log. The log lines carry
# only an "HH:MM:SS" prefix (an optional leading date is ignored), so only the time of day is compared.
# A line time more than 12 hours before the start time of day is taken as past midnight, which is
# fine as long as the wait is much shorter than 12 hours. Comparing against a recorded start time
# -- rather than tailing a fixed number of lines or lines after a line-count marker -- avoids
# both stale matches from earlier in the log and missed matches if the log grows faster than a
# fixed window can capture.
def recent_taskomatic_repomd_error?(node, start_time)
  to_seconds = ->(time) { time.split(':').map(&:to_i).then { |h, m, s| (h * 3600) + (m * 60) + s } }
  start_seconds = to_seconds.call(start_time[/\d{2}:\d{2}:\d{2}\z/])
  output, _code = node.run("grep RepoMDError #{TASKOMATIC_LOG_PATH} | tail -5", check_errors: false, exec_option: '--')
  output.lines.any? do |line|
    time = line[/\A(?:\d{4}-\d{2}-\d{2}[ T])?(\d{2}:\d{2}:\d{2})/, 1]
    time && (diff = to_seconds.call(time) - start_seconds) && (diff >= 0 || diff < -43_200)
  end
end

# Repeatedly executes a block raising an exception in case it is not finished within timeout seconds
# or retries attempts, whichever comes first.
# Exception will optionally contain the specified message and the result from the last block execution, if any, in case
# report_result is set to true
#
# Implementation works around https://bugs.ruby-lang.org/issues/15886
def repeat_until_timeout(timeout: DEFAULT_TIMEOUT, retries: nil, message: nil, report_result: false, dont_raise: false)
  begin
    last_result = nil
    # When we run the code coverage tracking tool together with our server, its performance decreases.
    timeout *= 2 if $code_coverage_mode
    # Do not wait past the whole-run deadline: the run has to fail by itself, with its report, before it is killed
    timeout = [run_time_left, 1].max.clamp(..timeout) if defined?(RUN_HARD_LIMIT) && RUN_HARD_LIMIT.positive?
    Timeout.timeout(timeout) do
      # HACK: Timeout.timeout might not raise Timeout::Error depending on the yielded code block
      # Pitfalls with this method have been long known according to the following articles:
      # https://rnubel.svbtle.com/ruby-timeouts
      # https://vaneyckt.io/posts/the_disaster_that_is_rubys_timeout_method
      # At the time of writing some of the problems described have been addressed.
      # However, at least https://bugs.ruby-lang.org/issues/15886 remains reproducible and code below
      # works around it by adding an additional check between loops
      deadline = Process.clock_gettime(Process::CLOCK_MONOTONIC) + timeout
      attempts = 0
      while Process.clock_gettime(Process::CLOCK_MONOTONIC) <= deadline && (retries.nil? || attempts < retries)
        last_result = yield
        attempts += 1
      end

      detail = format_detail(message, last_result, report_result)
      raise ScriptError, "Giving up after #{attempts} attempts#{detail}" if attempts == retries

      raise Timeout::Error, "Timeout after #{timeout} seconds (repeat_until_timeout)#{detail}"
    end
  rescue Timeout::Error => e
    $stdout.puts "Timeout after #{timeout} seconds (Timeout.timeout)#{format_detail(message, last_result, report_result)}"
    raise e unless dont_raise
  rescue StandardError => e
    raise e unless dont_raise
  end
end

#
# Checks if the specified text is visible on the page.
#
# @param text1 [String] The first text to check for visibility.
# @param text2 [String, nil] The second text to check for visibility (optional).
# @param stopper [String, nil] Text that aborts the wait and makes the check fail if it shows up first (optional).
# @param timeout [Integer] The maximum time to wait for the text to become visible (default: Capybara.default_max_wait_time).
# @return [Boolean] Returns true if the text is visible, false otherwise.
def check_text?(text1, text2: nil, stopper: nil, timeout: Capybara.default_max_wait_time)
  # Rely on Capybara's (Playwright-backed) native auto-waiting instead of a hand-rolled
  # polling loop: has_text? already polls the page until the text appears or `wait` elapses.
  # When two candidates are given, OR them into a single Regexp so the whole `timeout` budget
  # is shared across both instead of being spent sequentially on each one (the old loop waited
  # 1s on text1 before ever looking at text2). Capybara.default_normalize_ws collapses
  # whitespace for us. Regexp.union escapes both strings, so regex metacharacters stay literal.
  wanted = text2.nil? ? text1 : Regexp.union(text1, text2)
  return has_text?(wanted, wait: timeout) if stopper.nil?

  # A stopper is the opposite of text2: it must NOT appear. Race it against the wanted text in a
  # single Regexp so the timeout stays a shared budget and we give up as soon as the stopper shows
  # up, instead of burning the whole timeout waiting for a text that will never come.
  return false unless has_text?(Regexp.union(wanted, stopper), wait: timeout)

  # Both may be on the page by now; the wanted text wins, as in the pre-Playwright loop.
  has_text?(wanted, wait: 0)
rescue Capybara::ElementNotFound, NoMethodError
  # Page was mid-navigation / driver transiently unusable: treat as "not found".
  false
end

# Formats the detail message with optional last result and report result.
#
# @param message [String, nil] The detail message to be formatted.
# @param last_result [String, nil] The last result to be included in the formatted message.
# @param report_result [Boolean] Whether to include the last result in the formatted message.
# @return [String] The formatted detail message.
def format_detail(message, last_result, report_result)
  formatted_message = "#{': ' unless message.nil?}#{message}"
  formatted_result = "#{', last result was: ' unless last_result.nil?}#{last_result}" if report_result
  "#{formatted_message}#{formatted_result}"
end

# This Ruby function refreshes the current page and handles any modal not found errors.
def refresh_page
  # A bare reload usually fires no JS prompt, so bound the wait: the Playwright driver passes
  # this straight to the modal future and value!(nil) would otherwise block forever.
  accept_prompt(wait: REFRESH_DIALOG_WAIT) do
    execute_script 'window.location.reload()'
  end
rescue Capybara::ModalNotFound
  # no beforeunload dialog appeared - page reloaded normally
end

#
# Waits for any page transition triggered by a preceding click to complete.
# Handles both Senna SPA transitions (.senna-loading) and hard navigations.
#
def wait_for_page_transition
  # Grace period: both the Senna loading class and a hard navigation are set up
  # asynchronously after the click (e.g. React fires an API call before bouncing
  # window.location). Without this, both checks below pass vacuously against the
  # old, already-loaded page.
  sleep 0.3
  begin
    warn 'Timeout: Waiting AJAX transition' unless has_no_css?('.senna-loading', wait: 20)
  rescue StandardError => e
    $stdout.puts e.message # context may be destroyed mid-check by a hard navigation
  end
  begin
    page.driver.with_playwright_page { |pw_page| pw_page.wait_for_load_state(state: 'load', timeout: 30_000) }
  rescue Playwright::Error
    # No navigation occurred, or the page is already loaded -- acceptable
  end
end

#
# Clicks a button and waits for any AJAX transition to complete.
#
# @param locator [String] (optional) The locator for the button element.
# @param options [Hash] (optional) Additional options for the click_button method.
def click_button_and_wait(locator = nil, **options)
  begin
    click_button(locator, **options)
  rescue Playwright::Error => e
    raise unless e.message.include?('Timeout') && locator

    warn "click_button_and_wait: Playwright action timeout for '#{locator}' -- waiting for page load to complete"
    page.driver.with_playwright_page { |pw_page| pw_page.wait_for_load_state(state: 'load', timeout: 60_000) }
  end
  wait_for_page_transition
end

#
# Clicks on a link and waits for any AJAX transition to complete.
#
# @param locator [String, nil] The locator for the link to click.
# @param force [Boolean] When true, uses Playwright force-click (bypasses overlay/actionability
#   checks). Useful for <a> elements styled as buttons where the standard click is intercepted.
# @param options [Hash] Additional options for the click action.
def click_link_and_wait(locator = nil, force: false, **options)
  if force && locator
    page.driver.with_playwright_page do |pw_page|
      pw_page.get_by_role('link', name: locator, exact: false).first.click(force: true)
    end
  else
    begin
      click_link(locator, **options)
    rescue Playwright::Error => e
      # The element was re-rendered (e.g. a React tab) between lookup and click: look it up again, once
      raise unless e.message.include?('not attached to the DOM')

      click_link(locator, **options)
    end
  end
  wait_for_page_transition
end

#
# Clicks on a link or button and waits for any AJAX transition to complete.
#
# @param locator [String] (optional) The locator for the link or button to click.
# @param options [Hash] (optional) Additional options for the click operation.
def click_link_or_button_and_wait(locator = nil, **options)
  click_link_or_button(locator, **options)
  begin
    warn 'Timeout: Waiting AJAX transition (click link)' unless has_no_css?('.senna-loading', wait: 20)
  rescue StandardError => e
    $stdout.puts e.message # Skip errors related to .senna-loading element
  end
end

# Capybara Node Element extension to override click method,
# clicking and then waiting for the Senna SPA transition to complete
module CapybaraNodeElementExtension
  def click
    super
    # Senna adds .senna-loading asynchronously after the click.
    # Wait a short moment for it to appear (it may legitimately never
    # appear for non-navigating clicks), then wait for it to be gone.
    has_css?('.senna-loading', wait: 1)
    begin
      warn 'Timeout: Waiting AJAX transition (click link)' unless has_no_css?('.senna-loading', wait: 20)
    rescue StandardError => e
      $stdout.puts e.message
    end
  end
end

# Determines the type of client based on the given name.
#
# @param name [String] the name of the client
# @return [String] the type of client ('traditional' or 'salt')
def get_client_type(name)
  if name.include? '_client'
    'traditional'
  else
    'salt'
  end
end

#
# Finds an element using the given arguments and options, waits for it to be visible,
# and then clicks on it. Returns the element after extending it with the
# CapybaraNodeElementExtension module.
#
# @param args [Array] The arguments to be passed to the `find` method.
# @param options [Hash] The options to be passed to the `find` method.
# @param optional_filter_block [Block] An optional filter block to be passed to the `find` method.
# @return [Capybara::Node::Element] The element after extending it with the CapybaraNodeElementExtension module.
def find_and_wait_click(*args, **options, &optional_filter_block)
  element = find(*args, **options, &optional_filter_block)
  element.extend(CapybaraNodeElementExtension)
end

# Determines if a host is a SUSE host based on its name.
#
# @param name [String] The name of the host.
# @return [Boolean] Returns true if the host is a SUSE host, false otherwise.
def suse_host?(name, runs_in_container: true)
  node = get_target(name)
  os_family = runs_in_container ? node.os_family : node.local_os_family
  %w[sles opensuse opensuse-tumbleweed opensuse-leap sle-micro sl-micro suse-microos opensuse-leap-micro].include? os_family
end

# Determines if the given host name is a SLE/SL Micro host.
#
# @param name [String] The host name to check.
# @return [Boolean] Returns true if the system is a SLE/SL Micro one
def slemicro_host?(name, runs_in_container: true)
  node = get_target(name)
  os_family = runs_in_container ? node.os_family : node.local_os_family
  os_family.include?('sle-micro') || os_family.include?('suse-microos') || os_family.include?('sl-micro')
end

# Determines if the given host name is a openSUSE Leap Micro host.
#
# @param name [String] The host name to check.
# @return [Boolean] Returns true if the system is a openSUSE Leap Micro one.
def leapmicro_host?(name, runs_in_container: true)
  node = get_target(name)
  os_family = runs_in_container ? node.os_family : node.local_os_family
  os_family.include?('opensuse-leap-micro')
end

# Determines if the given host name is a transactional system
# At the moment only SLE/SL Micro and openSUSE Leap Micro
#
# @param name [String] The host name to check.
# @return [Boolean] Returns true if the system is a transactional system
def transactional_system?(name, runs_in_container: true)
  slemicro_host?(name, runs_in_container: runs_in_container) || leapmicro_host?(name, runs_in_container: runs_in_container)
end

# Checks if the given host is a transactional system, guarding for hosts that
# may not be configured in the current topology.
#
# @param host [String] host role to check (e.g. 'server', 'server2', 'proxy2')
# @return [Boolean] Returns true if the host is transactional
def host_transactional?(host)
  ENV_VAR_BY_HOST.key?(host) && ENV.key?(ENV_VAR_BY_HOST[host]) && transactional_system?(host, runs_in_container: false)
end

# Checks if the 'proxy' host is a transactional system
#
# @return [Boolean] Returns true if the proxy is transactional
def suse_proxy_transactional?
  host_transactional?('proxy')
end

# Checks if the 'proxy' host is a is non-transactional
#
# @return [Boolean] Returns true if the proxy is is non-transactional
def suse_proxy_non_transactional?
  ENV.key?(ENV_VAR_BY_HOST['proxy']) && !transactional_system?('proxy', runs_in_container: false)
end

# Determines if a given host name belongs to a Red Hat-like distribution.
#
# @param name [String] the host name to check
# @return [Boolean] true if the host name belongs to a Red Hat-like distribution, false otherwise
def rh_host?(name)
  os_family = get_target(name).os_family
  %w[alma almalinux amzn centos liberty ol oracle rocky redhat rhel].include? os_family
end

# Determines if the given host name is a Debian-based host.
#
# @param name [String] The host name to check.
# @return [Boolean] Returns true if the host name is Debian-based, false otherwise.
def deb_host?(name)
  os_family = get_target(name).os_family
  %w[debian ubuntu].include? os_family
end

# Extracts a file from a host and attaches it to a file upload field of the current page.
# The temporary directory is removed in the After hook.
#
# @param remote_file [String] the path of the file on the host
# @param host [String] the host name
# @param field [String] the locator of the file upload field
def attach_remote_file(remote_file, host, field)
  attach_dir = Dir.mktmpdir('attach')
  (@attach_dirs ||= []) << attach_dir
  local_file = File.join(attach_dir, File.basename(remote_file))
  raise ScriptError, "Extraction of #{remote_file} from #{host} failed" unless file_extract(get_target(host), remote_file, local_file)

  attach_file(field, local_file)
end

# Determines the major version of the operating system of a given host name.
#
# @param name [String] the host name to check
# @return [Integer] the major version, for example 10 for Rocky Linux 10.0
# @raise [ScriptError] if the OS version of the host is unknown
def os_major_version(name)
  major = get_target(name).os_version.to_s[/\A\d+/]
  raise ScriptError, "Cannot determine the OS major version of #{name}" if major.nil?

  major.to_i
end

# Determines if the Red Hat-like minion is deployed and runs the given major version or a newer one.
#
# @param ver [Integer] the minimum major version, for example 10 for Rocky Linux 10
# @return [Boolean] true if the Red Hat-like minion runs that major version or a newer one
def rhlike_minion_version_equals_or_higher?(ver = 10)
  ENV.key?(get_env_var_with_fallback('rhlike_minion')) && os_major_version('rhlike_minion') >= ver.to_i
end

# Checks if a repository exists.
#
# @param repo [String] The name of the repository to check.
# @return [Boolean] Returns true if the repository exists, false otherwise.
def repository_exist?(repo)
  repo_list = $api_test.channel.software.list_user_repos
  repo_list.include? repo
end

# Generates a repository name based on the provided repo URL.
#
# @param repo_url [String] The URL of the repository.
# @return [String] The generated repository name.
def generate_repository_name(repo_url)
  repo_name = repo_url.strip
  repo_name.sub!(%r{http://(download.suse.de|download.opensuse.org|minima-mirror-ci-bv.mgr.*|.*compute.internal|\d+\.\d+\.\d+\.\d+)/ibs/SUSE:/Maintenance:/}, '')
  repo_name.sub!(%r{http://(download.suse.de|download.opensuse.org|minima-mirror-ci-bv.mgr.*|.*compute.internal|\d+\.\d+\.\d+\.\d+)/download/ibs/SUSE:/Maintenance:/}, '')
  repo_name.sub!(%r{http://(download.suse.de|download.opensuse.org|minima-mirror-ci-bv.mgr.*|.*compute.internal|\d+\.\d+\.\d+\.\d+)/download/ibs/SUSE:/}, '')
  repo_name.sub!(%r{http://(download.suse.de|download.opensuse.org|minima-mirror-ci-bv.mgr.*|.*compute.internal|\d+\.\d+\.\d+\.\d+)/repositories/systemsmanagement:/}, '')
  repo_name.sub!(%r{http://(download.suse.de|download.opensuse.org|minima-mirror-ci-bv.mgr.*|.*compute.internal|\d+\.\d+\.\d+\.\d+)/SUSE:/}, '')
  repo_name.sub!(%r{http://(download.suse.de|download.opensuse.org|minima-mirror-ci-bv.mgr.*|.*compute.internal|\d+\.\d+\.\d+\.\d+)/ibs/Devel:/Galaxy:/Manager:/}, '')
  repo_name.sub!(%r{http://(download.suse.de|download.opensuse.org|minima-mirror-ci-bv.mgr.*|.*compute.internal|\d+\.\d+\.\d+\.\d+)/SUSE:/Maintenance:/}, '')
  repo_name.sub!(%r{http://(download.suse.de|download.opensuse.org|minima-mirror-ci-bv.mgr.*|.*compute.internal|\d+\.\d+\.\d+\.\d+)/ibs/SUSE:/SLE-15:/Update:/Products:/MultiLinuxManagerTools/images/repo/}, '')
  repo_name.sub!(%r{http://(download.suse.de|download.opensuse.org|minima-mirror-ci-bv.mgr.*|.*compute.internal|\d+\.\d+\.\d+\.\d+)/ibs/SUSE:/SLFO:/Products:/MultiLinuxManagerTools:/PullRequest:/}, 'PR')
  repo_name.sub!(%r{http://(download.suse.de|download.opensuse.org|minima-mirror-ci-bv.mgr.*|.*compute.internal|\d+\.\d+\.\d+\.\d+)/ibs/SUSE:/SLFO:/Products:/MultiLinuxManagerTools:/}, '')
  repo_name.sub!(%r{http://(download.suse.de|download.opensuse.org|minima-mirror-ci-bv.mgr.*|.*compute.internal|\d+\.\d+\.\d+\.\d+)/ibs/SUSE:/}, '')
  repo_name.gsub!('/', '_')
  repo_name.gsub!(':', '_')
  repo_name[0...64] # HACK: Due to the 64 characters size limit of a repository label
end

# Get the channel a spacewalk-repo-sync process is synchronizing
#
# @param process [String] A line of the output of "ps axo pid,cmd"
# @return [String, nil] The label of the channel, or nil if the line synchronizes no channel
def reposync_channel(process)
  process[/\s(?:--channel|-c)[ =](\S+)/, 1]
end

# Kill spacewalk-repo-sync execution for a given channel
#
# @param channel [String] The channel label of the channel to kill reposync execution
def kill_reposync_for_channel(channel)
  time_spent = 0
  checking_rate = 5
  node = get_target('server')
  killed_pid = nil
  repeat_until_timeout(timeout: 60, message: 'Some reposync processes were not killed properly', dont_raise: true) do
    command_output, _code = node.run('ps axo pid,cmd | grep spacewalk-repo-sync | grep -v grep', verbose: true, check_errors: false)
    processes = command_output.split("\n").reject { |line| line.strip.empty? }
    process = processes.find { |line| reposync_channel(line) == channel }
    if process.nil?
      other_channels = processes.map { |line| reposync_channel(line) }.compact
      log "Warning: Repo-sync processes running for the channels #{other_channels.join(', ')}." unless other_channels.empty?
      log "#{time_spent / 60} minutes waiting for '#{channel}' channel to start its repo-sync processes." if ((time_spent += checking_rate) % 60).zero?
      sleep checking_rate
      next
    end

    killed_pid = process.split[0]
    node.run("kill #{killed_pid}", verbose: true, check_errors: false)
    break
  end
  return if killed_pid.nil?

  # The wait is done outside of the loop above on purpose: that loop swallows any error,
  # while a zypp lock that is never released has to fail the scenario
  wait_for_reposync_termination(node, killed_pid)
  log "Reposync of channel #{channel} killed"
end

# Wait until a killed spacewalk-repo-sync and the zypper it spawned are really gone
#
# Killing spacewalk-repo-sync only signals the Python process: the zypper it spawned to
# refresh the metadata keeps running for some moments and keeps the zypp lock. A new
# spacewalk-repo-sync started while that lock is held dies immediately with
# "RepoMDError: Cannot access repository", which leaves the channel empty.
#
# @param node [RemoteNode] The server node
# @param pid [String] The PID of the spacewalk-repo-sync process that was killed
def wait_for_reposync_termination(node, pid)
  repeat_until_timeout(timeout: 120, message: "The spacewalk-repo-sync process #{pid} is still running after being killed") do
    _output, code = node.run("kill -0 #{pid}", check_errors: false)
    break if code.nonzero?

    sleep 2
  end
  wait_for_zypp_lock_release(node)
end

# Wait until no zypper is running on a node and the zypp lock is free
#
# The zypper spawned by a reposync can still be starting up when we look, so the node has
# to come back idle several times in a row before we conclude the lock is free.
#
# @param node [RemoteNode] The node to check
def wait_for_zypp_lock_release(node)
  settled_checks = 0
  repeat_until_timeout(timeout: 300, message: 'The zypp lock is still held, a new reposync would fail immediately') do
    settled_checks = zypp_locked?(node) ? 0 : settled_checks + 1
    break if settled_checks >= 3

    sleep 2
  end
end

# Check whether zypper is running on a node, or the zypp lock is held by a process still alive
#
# The reposync uses its own zypper root, so its lock file is not the system one.
#
# @param node [RemoteNode] The node to check
# @return [Boolean] Whether the zypp lock is taken
def zypp_locked?(node)
  _output, code = node.run('pgrep -x zypper > /dev/null', check_errors: false)
  return true if code.zero?

  ZYPP_LOCK_FILES.any? { |lock_file| zypp_lock_file_held?(node, lock_file) }
end

# Check whether a zypp lock file holds the PID of a process that is still alive
#
# A lock file left behind holds a PID that is already gone, and its first line is not
# necessarily a PID at all, so its content is validated before being used. Zero is rejected
# along with the rest: "kill -0 0" signals our own process group and would always succeed.
#
# @param node [RemoteNode] The node to check
# @param lock_file [String] The path of the zypp lock file
# @return [Boolean] Whether the lock file is held
def zypp_lock_file_held?(node, lock_file)
  content, code = node.run("head -n 1 #{lock_file}", check_errors: false)
  pid = content.to_s.strip
  return false unless code.zero? && pid.match?(/\A[1-9]\d*\z/)

  _output, alive = node.run("kill -0 #{pid}", check_errors: false)
  alive.zero?
end

# Check whether a failed synchronization was blocked by the zypp lock
#
# The lock is the reason to retry, so the lock state is what decides. The output is only
# looked at as well to cover the window where the lock is released between the failure and
# the check.
#
# @param node [RemoteNode] The node the synchronization ran on
# @param output [String] The output of the failed synchronization
# @return [Boolean] Whether the synchronization is worth retrying
def blocked_by_zypp_lock?(node, output)
  zypp_locked?(node) || ZYPP_LOCK_FAILURE_MARKERS.any? { |marker| output.to_s.include?(marker) }
end

# Synchronize a channel with spacewalk-repo-sync, restricted to a list of packages
#
# A synchronization blocked by the zypp lock fails in no time, so it is worth retrying.
# Any other failure is raised: a channel that stays empty makes every scenario using its
# packages fail much later, with a symptom that says nothing about the synchronization.
#
# @param channel [String] The label of the channel to synchronize
# @param packages [Array<String>] The packages to include in the synchronization
# @return [String] The output of the synchronization
def sync_channel_including_packages(channel, packages)
  raise ScriptError, "No package to include in the synchronization of channel #{channel}" if packages.nil? || packages.empty?

  node = get_target('server')
  append_includes = packages.map { |pkg| "--include #{pkg}" }.join(' ')
  output = nil
  3.times do |attempt|
    output, code = node.run("spacewalk-repo-sync -c #{channel} #{append_includes}", check_errors: false, verbose: true)
    return output if code.zero?

    raise ScriptError, "Synchronization of channel #{channel} failed:\n#{output}" unless blocked_by_zypp_lock?(node, output)

    log "Attempt #{attempt + 1} to synchronize #{channel} found the zypp lock held, waiting for it to be released"
    wait_for_zypp_lock_release(node)
  end
  raise ScriptError, "Synchronization of channel #{channel} lost the race for the zypp lock on every attempt:\n#{output}"
end

# Update the URL for a given repository
#
# @param repo [String] The name of the repository to update
# @param url [String] The new URL to set for this repository
def update_repository_url(repo, url)
  get_target('server').run("spacecmd -u admin -p admin repo_updateurl \"#{repo}\" #{url}", check_errors: false)
end

# Check whether a bypass of the repository URL is needed for the given channel
# in case of running tests for uyuni-main
#
# @param channel_label [String] The label of the channel to check
# @return [Boolean, nil] Return true if repo has been updated
def bypass_channel_repo_if_needed(channel_label)
  return unless UYUNI_MAIN_REPO_URL_BYPASS.key?(channel_label)
  return unless product_version_full == 'uyuni-main'

  log "The repo URL for channel #{channel_label} must be bypassed for Uyuni:Main"
  repo, _code = get_target('server').run("spacecmd -q -u admin -p admin softwarechannel_listrepos #{channel_label}", check_errors: true)
  bypass_url = UYUNI_MAIN_REPO_URL_BYPASS[channel_label]
  update_repository_url(repo.strip, bypass_url)
  log "Bypassed repo URL for channel #{channel_label} to #{bypass_url}"
  true
end

#
# Extracts logs from a given node.
#
# @param [Node] node - The node from which to extract the logs.
# @param [Host] host - The host from which to extract the logs.
# @raise [ScriptError] if the download of the log archive fails.
def extract_logs_from_node(node, host)
  begin
    os_family = node.os_family.to_s
    transactional = !os_family.empty? && transactional_system?(host)
    if os_family.match?(/^opensuse/) && !$is_gh_validation && !transactional
      node.run('zypper --non-interactive install tar')
    elsif transactional
      node.run('transactional-update --continue -n pkg install tar')
    end
    node.run('journalctl > /var/log/messages', check_errors: false)
    node.run('venv-salt-call --local grains.items | tee -a /var/log/salt_grains', verbose: true, check_errors: false) unless $host_by_node[node] == 'server'
    node.run("tar cfvJP /tmp/#{node.full_hostname}-logs.tar.xz /var/log/ || [[ $? -eq 1 ]]")
    `mkdir logs` unless Dir.exist?('logs')
    success = file_extract(node, "/tmp/#{node.full_hostname}-logs.tar.xz", "logs/#{node.full_hostname}-logs.tar.xz")
    raise ScriptError, 'Download log archive failed' unless success
  rescue Errno::ECONNRESET
    $stdout.puts "⚠️ WARN: Skipping log extraction for node #{host} due to connection reset."
  rescue StandardError, ScriptError => e
    $stdout.puts "⚠️ WARN: Log extraction failed for node #{host}: #{e.message}"
  end
end

# Executes a SQL query on the server.
#
# @param query [String] The SQL query to execute.
# @return [String] The result from the SQL query.
def reportdb_server_query(query)
  "echo \"#{query}\" | spacewalk-sql --reportdb --select-mode -"
end

# Sets the value of a server setting which is stored in the rhnConfiguration table.
# The settings moved there from rhn.conf are read from the database, so the file is not used.
#
# @param node [RemoteNode] The server to change the setting on.
# @param key [String] The key of the setting, for example 'SYNC_SOURCE_PACKAGES'.
# @param value [String, nil] The new value. nil removes the value, so the default value is used.
def set_db_config_value(node, key, value)
  sql_value = value.nil? ? 'NULL' : "'#{value}'"
  node.run("echo \"UPDATE rhnConfiguration SET value = #{sql_value} WHERE key = '#{key}';\" | spacewalk-sql -")
end

# Returns the CPE of a system and the number of OVAL vulnerability rows whose platform CPE matches it.
# The match mirrors CVEAuditManagerOVAL#isCpeCoveredByOval: either CPE is a prefix of the other.
#
# @param system_id [Integer] The system ID in the server database.
# @return [Array<String, Integer>] The CPE ('' when the system has none) and the row count.
def oval_coverage(system_id)
  query = 'SELECT s.cpe, count(v.id) FROM rhnServer s ' \
          'LEFT JOIN suseOVALPlatform p ON starts_with(s.cpe, p.cpe) OR starts_with(p.cpe, s.cpe) ' \
          'LEFT JOIN suseOVALPlatformVulnerable v ON v.platform_id = p.id ' \
          "WHERE s.id = #{system_id.to_i} GROUP BY s.cpe"
  output, _code = get_target('server').run("echo \"#{query}\" | spacewalk-sql --select-mode -")
  lines = output.lines.map(&:strip)
  separator = lines.index { |line| line.match?(/^[-+]+$/) }
  row = separator && lines[separator + 1]
  raise ScriptError, "System #{system_id} not found in the server database:\n#{output}" unless row&.include?('|')

  cpe, count = row.split('|', 2).map(&:strip)
  [cpe, count.to_i]
end

# Rewrites the OVAL sources of the server with empty URLs: every product stays supported, but the OVAL sync downloads
# nothing for it, and then deletes the OVAL data it did not refresh. The first call backs up the packaged file.
#
# @yield [Hash] The 'sources' section, to point one product at a fixture before the file is written.
def oval_write_sources
  server = get_target('server')
  server.run("test -f #{OVAL_CONFIG_BACKUP} || cp -p #{OVAL_CONFIG_PATH} #{OVAL_CONFIG_BACKUP}")
  output, _err, _code = server.run("cat #{OVAL_CONFIG_BACKUP}", separated_results: true)
  config = JSON.parse(output)
  config['sources'].each_value { |family| family['content'].each_value { |urls| urls.replace('vulnerability' => '', 'patch' => '') } }
  yield config['sources'] if block_given?
  oval_inject(JSON.pretty_generate(config), OVAL_CONFIG_PATH)
end

# Serves an OVAL fixture and points the OVAL sources of the server at it. Each definition declares a CVE for a package
# older than a fixed version, on the product of the host's CPE. The server fetches the fixture from localhost, which
# never goes through the proxy (HttpClientAdapter#useProxyFor).
#
# @param definitions [Array<Hash>] One hash per definition, with the keys 'CVE', 'package' and 'fixed version'.
# @param host [String] The SLES host whose rhnServer.cpe the fixture targets.
def oval_use_fixture(definitions, host)
  definitions.each do |definition|
    missing = ['CVE', 'package', 'fixed version'] - definition.keys
    raise ScriptError, "OVAL fixture definition #{definition} lacks #{missing.join(', ')}" unless missing.empty?
  end
  cpe, _count = oval_coverage(get_system_id(get_target(host)))
  _cpe, _part, _vendor, product, version, update = cpe.split(':')
  raise ScriptError, "#{host} has the CPE '#{cpe}', but the OVAL fixture only covers SLES" unless product == 'sles'

  # The product derives the platform CPE from the 'sles-release is ==15.7' test of the fixture: 15.7 -> sles:15:sp7
  release = update ? "#{version}.#{update.delete_prefix('sp')}" : version
  template = File.read(File.join(File.dirname(__FILE__), '..', 'upload_files', 'oval-fixture.xml.erb'))
  oval_inject(ERB.new(template).result_with_hash(definitions: definitions, cpe: cpe, release: release), OVAL_FIXTURE_PATH)
  url = "http://localhost/pub/#{File.basename(OVAL_FIXTURE_PATH)}"
  oval_write_sources { |sources| sources['SUSE_LINUX_ENTERPRISE_SERVER']['content'][version]['vulnerability'] = url }
end

# Enables or disables the use of OVAL data by the CVE audit, as documented: java.cve_audit.enable_oval_metadata in
# /etc/rhn/rhn.conf, then a restart of Tomcat and Taskomatic. The default is enabled, so enabling removes the override.
# Does nothing when the setting already has the requested value.
#
# @param enabled [Boolean] Whether the CVE audit must use OVAL data.
def oval_set_metadata_audit(enabled)
  server = get_target('server')
  key = 'java.cve_audit.enable_oval_metadata'
  disabled, _code = server.run("grep -c '^#{key}[[:space:]]*=[[:space:]]*false' /etc/rhn/rhn.conf", check_errors: false)
  return if enabled == disabled.to_i.zero?

  server.run("sed -i '/^#{key}/d' /etc/rhn/rhn.conf")
  server.run("echo '#{key} = false' >> /etc/rhn/rhn.conf") unless enabled
  server.run('systemctl restart tomcat taskomatic')
  # Tomcat answers the login page once the web application and the API are up
  repeat_until_timeout(timeout: 300, message: 'Tomcat did not come back after the restart') do
    # Apache answers 502 or 503 until Tomcat is up, and redirects the login page once it is
    code, = server.run("curl -ks -o /dev/null -w '%{http_code}' https://localhost/rhn/manager/login", check_errors: false)
    break if code.strip.match?(/\A[23]\d\d\z/)

    sleep 5
  end
end

# Puts the packaged OVAL sources back and removes the fixture and its downloaded copy. Safe to call more than once.
def oval_restore_sources
  server = get_target('server')
  server.run("test ! -f #{OVAL_CONFIG_BACKUP} || mv -f #{OVAL_CONFIG_BACKUP} #{OVAL_CONFIG_PATH}")
  server.run("rm -f #{OVAL_FIXTURE_PATH} /var/cache/rhn/ovals/#{File.basename(OVAL_FIXTURE_PATH)}")
end

# Deletes the OVAL platforms no vulnerability row refers to. A sync deletes old vulnerability rows but never the
# platforms, and a platform matching the CPE of a system makes the CVE audit consider that system covered by OVAL.
def oval_delete_platforms_without_data
  query = 'DELETE FROM suseOVALPlatform p WHERE NOT EXISTS (SELECT 1 FROM suseOVALPlatformVulnerable v WHERE v.platform_id = p.id)'
  get_target('server').run("echo \"#{query}\" | spacewalk-sql -")
end

# Deletes every OVAL vulnerable package, vulnerability and platform row, children first. Used when a scenario of the
# fixture feature fails, so that the clients are not left covered by OVAL data for the features that run next.
def oval_delete_all_data
  query = 'DELETE FROM suseOVALVulnerablePackage; DELETE FROM suseOVALPlatformVulnerable; DELETE FROM suseOVALPlatform'
  get_target('server').run("echo \"#{query}\" | spacewalk-sql -")
end

# CPEs removed by oval_remove_cpe, by system ID, until oval_restore_cpes puts them back.
$oval_removed_cpes = {}

# Empties the CPE of a system, like a client registered before the CPE collection, and remembers it so that a failing
# scenario cannot leave the system without CPE: no OVAL data matches such a system.
#
# @param system_id [Integer] The system ID in the server database.
def oval_remove_cpe(system_id)
  cpe, _count = oval_coverage(system_id)
  $oval_removed_cpes[system_id.to_i] = cpe unless cpe.empty?
  get_target('server').run("echo \"UPDATE rhnServer SET cpe = NULL WHERE id = #{system_id.to_i}\" | spacewalk-sql -")
end

# Puts back the CPEs removed by oval_remove_cpe that nothing collected again. Safe to call more than once.
def oval_restore_cpes
  $oval_removed_cpes.delete_if do |system_id, cpe|
    query = "UPDATE rhnServer SET cpe = '#{cpe}' WHERE id = #{system_id} AND cpe IS NULL"
    get_target('server').run("echo \"#{query}\" | spacewalk-sql -")
    true
  end
end

# Writes content into a world-readable file on the server: tomcat reads the OVAL sources too.
#
# @param content [String] The file content.
# @param remote_file [String] The path of the file on the server.
def oval_inject(content, remote_file)
  file = generate_temp_file(File.basename(remote_file), content)
  raise ScriptError, "Failed to copy #{remote_file} from the controller to the server" unless file_inject(get_target('server'), file.path, remote_file)

  get_target('server').run("chmod 644 #{remote_file}")
ensure
  file&.close!
end

# Runs a single-value query (no double quotes in it) against the reportdb of a server.
#
# @param query [String] The SQL query, returning one row with one column.
# @param host [String] The server to query.
# @return [String] The value, stripped ('' when the query returned no row).
def reportdb_value(query, host: 'server')
  output, _code = get_target(host).run("#{reportdb_server_query(query)} 2>/dev/null", check_errors: false)
  lines = output.lines.map(&:strip)
  separator = lines.index { |line| line.match?(/^-+$/) }
  value = separator && lines[separator + 1]
  value.nil? || value.match?(/^\(\d+ rows?\)$/) ? '' : value
end

# Checks that a port is listening inside a podman container. It runs the host's ss in the container network
# namespace, so it needs no tool in the image and covers UDP (TFTP) too.
#
# @param host [String] The host running the container ('server', 'proxy', ...).
# @param container [String] The name of the podman container.
# @param port [String] The port number.
# @raise [ScriptError] If the sockets cannot be listed or nothing listens on the port.
def check_container_port_listening(host, container, port)
  cmd = "nsenter --target \"$(podman inspect --format '{{.State.Pid}}' #{container})\" --net ss -H -lntu 'sport = :#{port}'"
  # Only stdout tells whether a socket matched: a harmless diagnostic on stderr must not turn into a pass
  output, error, code = get_target(host).run(cmd, runs_in_container: false, separated_results: true, check_errors: false)
  raise ScriptError, "Cannot list the sockets of container \"#{container}\" on #{host}: #{output}#{error}" unless code.zero?
  raise ScriptError, "Port #{port} is not listening in container \"#{container}\" on #{host}: #{error}" if output.strip.empty?
end

# Retrieves the uptime of a given host.
#
# @param [String] host The hostname or IP address of the target host.
# @return [Hash] A hash containing the uptime in seconds, minutes, hours, and days.
def get_uptime_from_host(host)
  node = get_target(host)
  uptime, _return_code = node.run('cat /proc/uptime') # run code on node only once, to get uptime
  seconds = Float(uptime.split[0]) # return only the uptime in seconds, as a float
  minutes = (seconds / 60.0) # 60 seconds; the .0 forces a float division
  hours = (minutes / 60.0) # 60 minutes
  days = (hours / 24.0) # 24 hours
  { seconds: seconds, minutes: minutes, hours: hours, days: days }
end

# Escapes special characters in a given text to be treated as literal characters in a regular expression.
#
# @param text [String] The text to escape.
# @return [String] The escaped text.
def escape_regex(text)
  text.gsub(%r{([$.*\[/^])}) { |match| "\\#{match}" }
end

# Returns the system ID of the given node.
#
# @param [Node] node The node object representing the system.
# @param [String] mgr_server The SUSE Manager server to query ('server', 'server2', 'server3'). Defaults to 'server'.
# @return [String] The system ID.
def get_system_id(node, mgr_server: 'server')
  result = api_client_for(mgr_server).system.search_by_name(node.full_hostname)
  raise "No system found for hostname: #{node.full_hostname}" unless result.any?

  result.first['id']
end

# Checks if a host has shut down within a specified timeout period.
#
# @param host [String] The hostname or IP address of the host to check.
# @param time_out [Integer] The timeout period in seconds.
def check_shutdown(host, time_out)
  cmd = "ping -c1 #{host}"
  repeat_until_timeout(timeout: time_out, message: 'machine didn\'t reboot') do
    _out = `#{cmd}`
    if $CHILD_STATUS.exitstatus.nonzero?
      $stdout.puts "machine: #{host} went down"
      break
    else
      sleep 1
    end
  end
end

#
# Checks if a machine has restarted successfully by pinging the host and checking SSH connectivity.
#
# @param host [String] The IP address or hostname of the machine to check.
# @param node [Object] The node object representing the machine.
# @param time_out [Integer] The maximum time in seconds to wait for the machine to come up.
def check_restart(host, node, time_out)
  cmd = "ping -c1 #{host}"
  repeat_until_timeout(timeout: time_out, message: 'machine didn\'t come up') do
    _out = `#{cmd}`
    if $CHILD_STATUS.exitstatus.zero?
      $stdout.puts "machine: #{host} network is up"
      break
    else
      sleep 1
    end
  end
  repeat_until_timeout(timeout: time_out, message: 'machine didn\'t come up') do
    _out, code = node.run('ls', check_errors: false, timeout: 10)
    if code.zero?
      $stdout.puts "machine: #{host} ssh is up"
      break
    else
      sleep 1
    end
  end
end

#
# Retrieves the GPG keys for a given node and target.
#
# @param node [String] The node for which to retrieve the GPG keys.
# @param target [String] The target server to execute the command on.
#   Defaults to the server obtained from the `get_target` method.
# @return [Array<String>] An array of GPG keys.
def get_gpg_keys(node, target = get_target('server'))
  os_version = node.os_version
  os_family = node.os_family
  case os_family
  when /^sles/
    # HACK: SLE 15 uses SLE 12 GPG key
    if os_version.start_with?('15')
      os_version = 12
    elsif os_version.start_with?('12')
      # SLE12 GPG keys don't contain service pack strings
      os_version = os_version.slice(0, 2)
    end
    gpg_keys, _code = target.run("cd /srv/www/htdocs/pub/ && ls -1 sle#{os_version}*", check_errors: false)
  when /^centos/
    gpg_keys, _code = target.run("cd /srv/www/htdocs/pub/ && ls -1 #{os_family}#{os_version}* res*", check_errors: false)
  else
    gpg_keys, _code = target.run("cd /srv/www/htdocs/pub/ && ls -1 #{os_family}*", check_errors: false)
  end
  gpg_keys.lines.map(&:strip)
end

# Retrieves the value associated within the current feature scope context.
#
# @param key [Symbol] The key to retrieve the value for.
# @return [Object, nil] The value associated with the key, or nil if the key is not found.
def get_context(key)
  return unless $context.key?($feature_scope)

  $context[$feature_scope][key]
end

# Define or replace a key-value in the current feature scope context
#
# @param key [Object] The key to be added to the context hash.
# @param value [Object] The value to be associated with the key in the context hash.
def add_context(key, value)
  $context[$feature_scope] = {} unless $context.key?($feature_scope)
  $context[$feature_scope].merge!({ key => value })
end

# This function gets the system name, as displayed in systems list
# * for the usual clients, it is the full hostname, e.g. suma-41-min-sle15.tf.local
# * for the PXE booted clients, it is derived from the branch name, the hardware type,
#   and a fingerprint, e.g. example.Intel-Genuine-None-d6df84cca6f478cdafe824e35bbb6e3b
# TODO: don't hardcode anymore the names in the private network once we have them in .bashrc
#
# @param host [String] The name of the host.
# @param mgr_server [String] The SUSE Manager server managing this host ('server', 'server2', 'server3'). Defaults to 'server'.
# @return [String] The system name.
def get_system_name(host, mgr_server: 'server')
  case host
  # The PXE boot minion and the terminals are not directly accessible on the network,
  # therefore, they are not represented by a RemoteNode
  when 'pxeboot_minion'
    output, _code = get_target(mgr_server).run('salt-key')
    system_name =
      output.split.find do |word|
        word.match?(/example.Intel-Genuine-None-/) || word.match?(/example.pxeboot-/) || word.match?(/example.Intel/) || word.match?(/pxeboot-/)
      end
    system_name = 'pxeboot.example.org' if system_name.nil?
  when 'sles15sp6_terminal'
    output, _code = get_target(mgr_server).run('salt-key')
    system_name =
      output.split.find do |word|
        word.match?(/example.sles15sp6terminal-/) || word.match?(/example.HP-ProLiantDL360Gen9-/)
      end
    system_name = 'sles15sp6terminal.example.org' if system_name.nil?
  when 'sles15sp7_terminal'
    output, _code = get_target(mgr_server).run('salt-key')
    system_name =
      output.split.find do |word|
        word.match?(/example.sles15sp7terminal-/) || word.match?(/example.HP-ProLiantDL580Gen9-/)
      end
    system_name = 'sles15sp7terminal.example.org' if system_name.nil?
  else
    begin
      node = get_target(host)
      system_name = node.full_hostname
    rescue NotImplementedError => e
      # If the node for that host is not defined, just return the host parameter as system_name
      warn e.message
      system_name = host
    end
  end
  system_name
end

# Retrieves the MAC address of a given host.
#
# @param host [String] The name of the host.
# @return [String] The MAC address of the host.
def get_mac_address(host)
  if host == 'pxeboot_minion'
    mac = $pxeboot_mac
  else
    node = get_target(host)
    output, _code = node.run('ip link show dev eth1')
    mac = output.split("\n")[1].split[1]
  end
  mac
end

# This function returns the net prefix, caching it
def net_prefix
  $net_prefix = $private_net.sub(%r{\.0+/24$}, '.') if $net_prefix.nil? && !$private_net.nil?
  $net_prefix
end

# This function updates the server certificate on the controller node by
# - deleting the old one from the nss database
# - importing the new one from the server
def update_controller_ca
  server_ip = get_target('server').public_ip
  server_name = get_target('server').full_hostname

  puts `certutil -d sql:/root/.pki/nssdb -t TC -n "susemanager" -D;
  rm /etc/pki/trust/anchors/*;
  curl http://#{server_ip}/pub/RHN-ORG-TRUSTED-SSL-CERT -o /etc/pki/trust/anchors/#{server_name}.cert &&
  update-ca-certificates &&
  certutil -d sql:/root/.pki/nssdb -A -t TC -n "susemanager" -i  /etc/pki/trust/anchors/#{server_name}.cert`
end

# This method returns the timeout, in seconds, for syncing the given channel
#
# @param channel [String] the channel to check
# @return [Integer] number of seconds representing the timeout
def channel_timeout(channel)
  if channel.include?('custom_channel') || channel.include?('ptf')
    $stdout.puts "#{channel} is a custom or PTF channel - timeout set to 10 minutes"
    return 600
  elsif TIMEOUT_BY_CHANNEL_NAME[channel].nil?
    $stdout.puts "Unknown timeout for channel #{channel}, assuming one minute"
    return 60
  end

  timeout = TIMEOUT_BY_CHANNEL_NAME[channel]
  timeout *= 2 if $code_coverage_mode
  timeout *= 2 if $is_cloud_provider
  timeout
end

# This method calculates the timeout needed for channels still waiting to solve dependencies
#
# @param channels [Array<String>] List of channel names that still need solving
# @return [Integer] Total timeout in seconds for these channels
def calculate_remaining_channels_timeout(channels)
  channels.reduce(0) { |acc, elem| acc + channel_timeout(elem) }
end

# @param channel_label [String] the label of the channel to check
# @return [Boolean] true if the synchronization is completed, false otherwise
def channel_sync_completed?(channel_label)
  channel_details = $api_test.channel.software.get_details(channel_label)
  # 'C' for new created, 'S' for syncing and 'R' for ready
  channel_details['sync_status'] == 'R'
end

# Verifies that a list of channels has downloaded all delivered packages,
# blocking until completion or until the global timeout budget is exhausted.
#
# This method handles the lifecycle of channel synchronization by:
# 1 Initializing shared context variables (idempotent).
# 2 Calculating a cumulative timeout: Sum of (channel_timeouts) + 900s flat margin.
# 3 Polling the system until packages are downloaded and the channel metadata exists, or the timeout expires.
# 4 Updating a global 'channels_timeout' budget used by the step solving packages dependencies for each channel
#
# @param channels [String, Array<String>] A single channel name or an array of channel names.
# @param label [String] A descriptive name (e.g., parent channel name) for logging.
# @param host [String] The target node running the reposync (defaults to the SUMA server; pass a
#   peripheral role, e.g. 'server2', to verify an ISS-synced channel there instead).
# @param margin [Integer] The time buffer in seconds to add to the timeout (e.g., 900 for a standard, 0 for custom/PTF).
#
# @return [void]
def wait_for_channels(channels, label, host: 'server', margin: 900)
  channels = Array(channels).clone
  # --- Context Initialization ---
  add_context('channels_timeout', 0) if get_context('channels_timeout').nil?
  add_context('channels_to_wait_solv_file', []) if get_context('channels_to_wait_solv_file').nil?
  add_context('channels_failed_downloading', []) if get_context('channels_failed_downloading').nil?

  # Register these channels for the later step solving packages dependencies for each channel
  add_context('channels_to_wait_solv_file', get_context('channels_to_wait_solv_file') + channels)
  # --- Timeout Calculation ---
  total_channel_timeouts = channels.reduce(0) { |acc, elem| acc + channel_timeout(elem) }
  timeout = total_channel_timeouts + margin
  time_spent = 0
  checking_rate = 10

  # --- Execution Loop ---
  begin
    repeat_until_timeout(timeout: timeout, message: "Sync failed for #{label}", report_result: true) do
      # Remove channels from the local tracking list as they complete
      channels.reject! { |c| channel_packages_are_downloaded?(c, host) }
      break if channels.empty?

      if ((time_spent += checking_rate) % 60).zero?
        log "#{time_spent / 60}m / #{timeout / 60}m waiting for #{label} synchronization"
      end
      sleep checking_rate
      "channels #{channels.join(', ')} not synced: packages not downloaded or metadata missing on #{host}"
    end
  rescue StandardError => e
    log "Failed channels for #{label}: #{channels}. #{e.message}"
    missing = channels.select { |c| c.include?('custom_channel') && !channel_metadata_present?(c, host) }
    unless missing.empty?
      paths = missing.map { |c| "/var/cache/rhn/repodata/#{c}/#{channel_metadata_file(c)}" }
      e = e.class.new("#{e.message} (missing on #{host}: #{paths.join(', ')})")
    end
    # Cleanup: Remove failed channels from the solving queue
    add_context('channels_to_wait_solv_file', get_context('channels_to_wait_solv_file') - channels)
    add_context('channels_failed_downloading', get_context('channels_failed_downloading') + channels)
    # Credit the remaining time budget to the global channels timeout
    add_context('channels_timeout', get_context('channels_timeout') + (timeout - time_spent))
    raise e unless $build_validation
  else
    # Success: Add the "saved" time from this run to the global channels timeout
    add_context('channels_timeout', get_context('channels_timeout') + (timeout - time_spent))
  end
end

# Check that the repository metadata of a channel has been generated on the given host
#
# @param channel_name [String] the label of the channel
# @param host [String] the target node
# @return [Boolean] true if the metadata file of the channel exists and is not empty
def channel_metadata_present?(channel_name, host)
  repodata = "/var/cache/rhn/repodata/#{channel_name}"
  check = channel_metadata_file(channel_name) == 'Release' ? "test -s #{repodata}/Release && test -e #{repodata}/Packages" : "test -f #{repodata}/repomd.xml"
  _out, code = get_target(host).run(check, check_errors: false)
  code.zero?
end

# Name of the file proving the repository metadata of a channel was generated
#
# @param channel_name [String] the label of the channel
# @return [String] 'Release' for the custom channel of a Debian-based client, 'repomd.xml' otherwise
def channel_metadata_file(channel_name)
  client = channel_name.delete_prefix('custom_channel_')
  channel_name.start_with?('custom_channel_') && ENV_VAR_BY_HOST.key?(client) && ENV.key?(ENV_VAR_BY_HOST[client]) && deb_host?(client) ? 'Release' : 'repomd.xml'
end

# This method checks if the channel with the given label has been fully synced
#
# @param channel_name [String] the label of the channel to check
# @param host [String] the target node whose reposync log is inspected
# @return [Boolean] true if the synchronization is completed, false otherwise
def channel_packages_are_downloaded?(channel_name, host = 'server')
  if channel_name.include?('custom_channel')
    client = channel_name.delete_prefix('custom_channel_')
    if client == 'monitoring_server'
      # Monitoring server doesn't have an entry in the custom repository JSON file.
      # Its custom channel uses MU repositories from minions sharing the same base channel.
      # Skip the sync wait only when none of those minions have custom repos configured.
      monitoring_base_channel = BASE_CHANNEL_BY_CLIENT[product][client]
      matching_minions = BASE_CHANNEL_BY_CLIENT[product].select { |k, v| k.end_with?('_minion') && v == monitoring_base_channel }.keys
      return true if matching_minions.none? { |c| $custom_repositories[c] }
    elsif custom_repositories_for(client).nil?
      return true
    end
  end
  log_tmp_file = '/tmp/reposync.log'
  # Copy reposync logs to /tmp/ to prevent race condition and error when calling .extract()
  # if the reposync log file is being updated during the underlying "mgrctl cp" call:
  #
  # https://github.com/uyuni-project/uyuni-tools/issues/772
  #
  # INF Starting mgrctl cp server:/var/log/rhn/reposync.log /tmp/reposync.log
  # INF Error: 1 error occurred:
  #  * copying from container: copier: get: "/var/log/rhn/reposync.log": copying /var/log/rhn/reposync.log: archive/tar: write too long
  # (ScriptError)
  #
  temporal_file_log = '/var/log/rhn/testsuite_reposync_check.log'
  # check_errors: false because reposync.log may not exist yet early in a sync;
  # that's a "not downloaded yet" poll result, not a fatal error worth aborting the wait for.
  _out, code = get_target(host).run("cp /var/log/rhn/reposync.log #{temporal_file_log}", check_errors: false)
  unless code.zero?
    log "DEBUG: reposync.log not yet available on #{host} (cp exit code #{code})."
    return false
  end
  get_target(host).extract(temporal_file_log, log_tmp_file)
  unless File.exist?(log_tmp_file) && !File.empty?(log_tmp_file)
    log "DEBUG: Log file #{log_tmp_file} is missing or empty."
    return false
  end
  log_content = File.readlines(log_tmp_file)
  target_index = log_content.rindex { |line| line.include?("Channel: #{channel_name}") }
  if target_index.nil?
    log "DEBUG: Channel '#{channel_name}' not found in reposync.log"
    return false
  end
  log "DEBUG: Found channel '#{channel_name}' at line #{target_index + 1}. Checking for completion..."
  (target_index...log_content.length).each do |i|
    line = log_content[i]
    if line.include?('Channel: ') && !line.include?(channel_name)
      log "DEBUG: Found a different channel header before completion for #{channel_name} at line #{i + 1}."
      break
    end

    # spacewalk-repo-sync logs the completion message whatever the outcome of the
    # synchronization, so an error here still counts as completed
    log "WARN: Error while synchronizing #{channel_name} at line #{i + 1}: #{line.strip}" if line.include?('ERROR') || line.include?('RepoMDError')

    next unless line.include?('Sync of channel completed.')

    log "DEBUG: Found 'Sync of channel completed.' for #{channel_name} at line #{i + 1}."
    # Only custom channels are checked: that is the case that failed (metadata generated after the sync,
    # clients got a 403/404 on repomd.xml); vendor channels are not verified to always have repodata.
    if channel_name.include?('custom_channel') && !channel_metadata_present?(channel_name, host)
      log "DEBUG: #{channel_name} is synced but its #{channel_metadata_file(channel_name)} is missing on #{host}."
      return false
    end
    log "SUCCESS: #{channel_name} is fully synchronized."
    return true
  end
  log "DEBUG: Sync for #{channel_name} still in progress (no completion message found)."
  false
end

# Return the child channels an activation key should carry for the given client,
# excluding the proxy/server channels that don't belong to the client's role.
def child_channels_for_activation_key(client, base_channel_label, api_test = $api_test)
  child_channels = api_test.channel.software.list_child_channels(base_channel_label)

  role = ACTIVATION_KEY_ROLE_BY_CLIENT.fetch(client, :minion)
  excluded_tokens =
    ACTIVATION_KEY_EXCLUDED_CATEGORIES_BY_ROLE[role]
    .flat_map { |category| ACTIVATION_KEY_CHANNEL_CATEGORIES[category] }
  child_channels.reject! { |channel| excluded_tokens.any? { |token| channel.include?(token) } }

  # A non-transactional proxy/server (5.1 and 5.2) shares the SLES15 SP7 HostOS, so the
  # other MLM version's channels show up too - drop them.
  if client.include?('nontransactional')
    version = product_version_full
    version_to_exclude =
      if version&.include?('5.1')
        '5.2'
      elsif version&.include?('5.2') || version&.include?('head')
        '5.1'
      end
    child_channels.reject! { |channel| channel.include?(version_to_exclude) } if version_to_exclude
  end

  child_channels
end

# Determines whether a channel is synchronized on the server.
#
# @param channel [String] The name of the channel to check.
# @param host [String] The target host to check ('server', 'server2', 'server3').
# @return [Boolean] Returns true if the channel is synchronized, false otherwise.
def channel_is_synced?(channel, host: 'server')
  sync_status = false
  repo_path = "/var/cache/rhn/repodata/#{channel}"
  server = get_target(host)
  # Using a temporary dump file to avoid timeout with huge dumpsolv output
  tmp_file = "/srv/#{channel}_solv_dump"

  _, new_file_check_code = server.run("test -f #{repo_path}/solv.new", check_errors: false)
  if new_file_check_code.zero?
    log "INFO: Found #{repo_path}/solv.new - metadata regeneration still in progress."
    return false
  end
  deb_code = nil

  # Try RPM-based solv check
  _, rpm_code = server.run("dumpsolv #{repo_path}/solv > #{tmp_file}", verbose: false, check_errors: false)
  # Try Debian-based check
  _, deb_code = server.run("test -s #{repo_path}/Release && test -e #{repo_path}/Packages", verbose: false, check_errors: false) unless rpm_code.zero?
  if rpm_code.zero?
    size_check, = server.run("grep 'repo size:' #{tmp_file}", verbose: false, check_errors: false)
    if size_check.include?('repo size: 0')
      if EMPTY_CHANNELS.include?(channel)
        log "INFO: Channel #{channel} is verified empty as expected."
      else
        # Confirm package count in XML for channels not explicitly marked as empty
        primary_result, = server.run("zcat #{repo_path}/*primary.xml.gz", verbose: false, check_errors: false)
        log "WARN: #{channel} metadata exists but contains 0 packages." if primary_result.include?('packages="0")')
      end
    else
      log "SUCCESS: Channel #{channel} initialized. No '.new' files and repo size > 0."
    end
    sync_status = true
    server.run("rm #{tmp_file}", verbose: false, check_errors: false)
  elsif deb_code&.zero?
    log "SUCCESS: Debian-like channel #{channel} initialized (Release/Packages exist)."
    sync_status = true
  else
    sync_status = false
  end

  # Log duration if synchronization is confirmed
  if sync_status
    begin
      duration = channel_synchronization_duration(channel)
      log "INFO: Channel #{channel} synchronization took #{duration} seconds."
    rescue ScriptError => e
      log "ERROR: Failed to retrieve sync duration for #{channel}: #{e.message}"
      # We don't necessarily set sync_status to false here if the files actually exist
    end
  end

  sync_status
end

# This function initializes the API client
#
# The API client is determined based on the `$debug_mode` and `product` variables.
# If `$debug_mode` is true or the `product` is 'SUSE Manager', an `ApiTestXmlrpc` client is created,
# with SSL verification disabled for any host other than the hub itself (peripherals use
# hub-signed certificates that aren't in the default trust store).
# Otherwise, an `ApiTestHttp` client is created with the `ssl_verify` parameter set to the negation of `$is_gh_validation`.
#
# @param host [String] The target host to build the API client for ('server', 'server2', 'server3').
# @return [ApiTestXmlrpc, ApiTestHttp] The created API client.
def new_api_client(host: 'server')
  ssl_verify = !$is_gh_validation

  case $api_protocol
  when 'xmlrpc'
    ApiTestXmlrpc.new(host, host == 'server')
  when 'http'
    # We use API_PROTOCOL env. variable only for debugging purposes from our local machine, so we can skip the SSL verification
    ApiTestHttp.new(host, false)
  else
    if product == 'SUSE Manager'
      # Peripherals (server2, server3, ...) serve a hub-signed certificate that isn't in the
      # default trust store, same reasoning as peripheral_xmlrpc_client in hub_steps.rb.
      ApiTestXmlrpc.new(host, host == 'server')
    else
      ApiTestHttp.new(host, ssl_verify)
    end
  end
end

# Returns a memoized API client for the given host, creating it on first use.
#
# @param host [String] The target host ('server', 'server2', 'server3').
# @return [ApiTestXmlrpc, ApiTestHttp] The cached (or newly created) API client for that host.
def api_client_for(host = 'server')
  $api_test_by_host ||= {}
  $api_test_by_host[host] ||= new_api_client(host: host)
end

# Build a well-formed repository URL of an exact length by padding a query string onto it
#
# @param base_url [String] The URL to pad, without query string.
# @param length [Integer] The exact length of the returned URL, longer than base_url plus '?p='.
# @return [String] The padded URL.
def padded_repo_url(base_url, length)
  prefix = "#{base_url}?p="
  raise ArgumentError, "Cannot build a #{length}-character URL from #{base_url}" if length <= prefix.length

  prefix + ('a' * (length - prefix.length))
end

# Get a time in the future, adding the minutes passed as parameter
#
# @param minutes_to_add [Integer] The number of minutes to add to the current time.
# @return [String] The future time in the format "HH:MM".
# @raise [TypeError] If minutes_to_add is not an Integer.
def get_future_time(minutes_to_add)
  raise TypeError, 'minutes_to_add should be an Integer' unless minutes_to_add.is_a?(Integer)

  now = Time.now
  future_time = now + (60 * minutes_to_add)
  future_time.strftime('%H:%M').to_s.strip
end

# Get a token for the given secret and claims
# Valid claims:
#   - org
#   - onlyChannels
#
# @param secret [String] The secret key used to generate the token.
# @param claims [Hash] (optional) Additional claims to include in the token.
def token(secret, claims = {})
  payload = {}
  payload.merge!(claims)
  log secret
  JWT.encode payload, [secret].pack('H*').bytes.to_a.pack('c*'), 'HS256'
end

# Get the server secret key
#
# This method reads the contents of the rhn.conf file located at /etc/rhn/rhn.conf
# and extracts the server secret key using a regular expression. The server secret key
# is then returned as a string.
#
# @return [String] The server secret key.
def server_secret
  rhnconf, _code = get_target('server').run('cat /etc/rhn/rhn.conf', check_errors: false)
  data = /server.secret_key\s*=\s*(\h+)$/.match(rhnconf)
  data[1].strip
end

# Get a Salt pillar value passing the key and the minion name
#
# @param key [String] The key of the pillar to retrieve.
# @param minion [String] The name of the minion.
# @return [String] The value of the specified pillar key.
# @raise [RuntimeError] If an invalid minion target is provided.
def pillar_get(key, minion)
  system_name = get_system_name(minion)
  if minion == 'sle_minion'
    cmd = 'salt'
  elsif %w[sshminion rhlike_minion deblike_minion].include?(minion)
    cmd = 'mgr-salt-ssh'
  else
    raise 'Invalid target'
  end
  get_target('server').run("#{cmd} #{system_name} pillar.get #{key}")
end

# Log what the health check and the disk usage say about the uyuni server containers, to understand why the
# server did not stop. Best effort: a failing command only logs its own error, it never hides the original timeout.
#
# @param node [RemoteNode] The server node, the commands run on its host.
def report_uyuni_server_health(node)
  {
    'health state' => "podman inspect -f '{{json .State.Health}}' uyuni-server",
    'health check run' => 'podman healthcheck run uyuni-server 2>&1; echo "return code: $?"',
    'disk usage of the host' => 'df -h / 2>&1',
    'disk usage of the paths monitored in uyuni-server' => 'podman exec uyuni-server df -h /var/spacewalk /var/cache /srv 2>&1',
    'disk usage of the database in uyuni-db' => 'podman exec uyuni-db df -h /var/lib/pgsql/data 2>&1'
  }.each do |title, cmd|
    out, err, code = node.run(cmd, runs_in_container: false, separated_results: true, check_errors: false, timeout: 30)
    log "uyuni server diagnostics, #{title} (code #{code}): #{out.strip} #{err.strip}".strip
  rescue StandardError, ScriptError => e
    log "uyuni server diagnostics, #{title} failed: #{e.class}: #{e.message}"
  end
end

# Log why the Salt master did not serve the git pillar, to understand the nightly failures (bad packet length).
# Best effort: a failing command only logs its own error, it never hides the original failure.
def report_git_pillar_diagnostics
  ssh_opts = '-o BatchMode=yes -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null -o LogLevel=ERROR'
  {
    'Salt master log' => 'grep -i git_pillar /var/log/salt/master | tail -n 5 | cut -c1-300',
    'listening on port 22' => 'ss -ltnp | grep -E ":22\\s"',
    'sshd state' => 'systemctl is-active sshd',
    'first bytes returned by git-upload-pack over ssh' =>
      "timeout 20 ssh #{ssh_opts} -i /var/lib/salt/.ssh/mgr_ssh_id root@localhost " \
      "'git-upload-pack /tmp/test_salt_git_pillar.git' < /dev/null 2>&1 | head -c 600 | cat -v"
  }.each do |title, cmd|
    out, code = get_target('server').run(cmd, check_errors: false)
    log "git pillar diagnostics, #{title} (code #{code}): #{out.strip}"
  rescue StandardError, ScriptError => e
    log "git pillar diagnostics, #{title} failed: #{e.class}: #{e.message}"
  end
end

# Get a Salt pillar value from the master via Salt runner
#
# @param key [String] The key of the pillar to retrieve.
# @return [String] The value of the specified pillar key.
def salt_master_pillar_get(key)
  output, _code = get_target('server').run('salt-run --out=yaml salt.cmd pillar.items')
  pillars = YAML.load(output)
  pillars.key?(key) ? pillars[key] : ''
end

# Wait for an action to be completed, passing the action id and a timeout
#
# @param actionid [String] The ID of the action to wait for.
# @param timeout [Integer] The maximum time to wait for the action to complete, in seconds. Defaults to `DEFAULT_TIMEOUT`.
# @param mgr_server [String] The SUSE Manager server whose API to query for action status ('server', 'server2', 'server3'). Defaults to 'server'.
def wait_action_complete(actionid, timeout: DEFAULT_TIMEOUT, mgr_server: 'server')
  api = api_client_for(mgr_server)
  begin
    repeat_until_timeout(timeout: timeout) do
      failed = api.schedule.list_failed_actions
      if failed.any? { |a| a['id'] == actionid }
        failed_systems = api.schedule.list_failed_systems(actionid)
        details = failed_systems.map { |s| "#{s['server_name']}: #{s['message']}" }.join('; ')
        raise "Action #{actionid} failed: #{details}"
      end

      list = api.schedule.list_completed_actions
      break if list.any? { |a| a['id'] == actionid }

      sleep 2
    end
  rescue Timeout::Error
    raise "Action #{actionid} did not complete in #{timeout}s: #{with_diagnostic_deadline('state unavailable') { action_pending_state(actionid, api) }}"
  end
end

# Refresh the zypper repositories of a node until it succeeds, like run_until_ok, but give up early
# when it keeps failing with exactly the same output (e.g. a repository whose metadata cannot be found):
# retrying cannot fix that, and waiting for the whole timeout only delays the rest of the run.
# A failure that may clear by itself (no exit status from SSH, or the zypp lock held by another process)
# does not count: it keeps the normal retry window.
#
# @param node [RemoteNode] The node to refresh
# @param stuck_after [Integer] Seconds of identical failures after which to give up (default: 180, as the server
#   may still be generating the metadata after a channel change)
# @return [Array<String, Integer>] The result and exit code of the successful refresh
def refresh_zypper_metadata(node, stuck_after: 180)
  last_output = nil
  first_seen = nil
  repeat_until_timeout(report_result: true, message: "zypper refresh on #{node.full_hostname}") do
    output, code = node.run('zypper --non-interactive refresh -s', check_errors: false)
    return [output, code] if code.zero?

    if code == -1 || ZYPP_LOCK_FAILURE_MARKERS.any? { |marker| output.to_s.include?(marker) }
      last_output = nil
    elsif output.to_s.strip == last_output
      raise "zypper refresh on #{node.full_hostname} keeps failing with the same output for #{stuck_after}s: #{last_output}" if Process.clock_gettime(Process::CLOCK_MONOTONIC) - first_seen >= stuck_after
    else
      last_output = output.to_s.strip
      first_seen = Process.clock_gettime(Process::CLOCK_MONOTONIC)
    end
    sleep 2
    output
  end
end

# Run diagnostics collection under a short deadline, so a failure report is not delayed by slow API calls
#
# @param fallback [String] The text returned if the block fails or does not finish in time
# @param seconds [Integer] The deadline in seconds (default: 30)
# @return [String] The result of the block, or the fallback
def with_diagnostic_deadline(fallback, seconds = 30, &block)
  Timeout.timeout(seconds, &block)
rescue StandardError, ScriptError # the HTTP client raises ScriptError on non-200 answers
  fallback
end

# List the in-progress (queued or picked up) actions matching a name on a given system.
# Used when no event shows up in the system history: the action is then most likely still queued.
#
# @param host [String] The hostname of the requested system
# @param summary [String] Part of the action name, e.g. 'Package List Refresh'
# @return [String] The matching action ids, or a message saying none were found
def queued_actions_summary(host, summary)
  api = api_client_for('server')
  name = get_system_name(host)
  actions = api.schedule.list_in_progress_actions.select { |a| a['name'].include?(summary) }
  actions = actions.select { |a| api.schedule.list_in_progress_systems(a['id']).any? { |s| s['server_name'] == name } }
  ids = actions.map { |a| a['id'] }
  ids.empty? ? "no '#{summary}' action in progress for #{name}, so it was probably never scheduled" : "'#{summary}' action(s) #{ids.join(', ')} still queued for #{name}, not yet picked up"
rescue StandardError => e
  "queue state unavailable (#{e.message})"
end

# Describe why an action is not completed: still pending/in progress on some systems, or unknown to the server
#
# @param actionid [Integer] The ID of the action
# @param api [Object] The API client of the server
# @return [String] A human readable state
def action_pending_state(actionid, api)
  action = api.schedule.list_in_progress_actions.find { |a| a['id'] == actionid }
  return 'not in progress, completed or failed (unknown to the server?)' if action.nil?

  systems = api.schedule.list_in_progress_systems(actionid).map { |s| s['server_name'] }.join(', ')
  "'#{action['name']}' is still pending or in progress on: #{systems}"
rescue StandardError => e
  "state unavailable (#{e.message})"
end

# This function deletes channels matching one of the filters
#
# @param channels [Array<String>] The list of channels to filter.
# @param filters [Array<String>] The list of filters to apply.
def filter_channels(channels, filters = [])
  if channels.nil? || channels.empty?
    puts 'Warning: No channels to filter'
  else
    filtered_channels = channels.clone
    filters.each do |filter|
      filtered_channels.delete_if { |channel| channel.include? filter }
    end
  end
  filtered_channels
end

# Mutex for processes accessing the API of the server via admin user
def api_lock?
  File.open('server_api_call.lock', File::CREAT) do |file|
    return !file.flock(File::LOCK_EX)
  end
end

# Unlock the Mutex for processes accessing the API of the server via admin user
def api_unlock
  File.open('server_api_call.lock') do |file|
    file.flock(File::LOCK_UN)
  end
end

# Function to get the most recent events for a system
#
# @param host [String] The hostname of the requested system
# @param count [Integer] The number of recent events to return (default: 1)
# @param mgr_server [String] The SUSE Manager server to query for events ('server', 'server2', 'server3'). Defaults to 'server'.
# @return [Array<Hash>] The most recent events, newest first
def get_last_events(host, count = 1, mgr_server: 'server')
  node = get_target(host)
  system_id = get_system_id(node, mgr_server: mgr_server)
  api_client_for(mgr_server).system.get_event_history(system_id, 0, count)
end

# Function to describe the most recent events of a system, for error messages
#
# @param host [String] The hostname of the requested system
# @param count [Integer] The number of recent events to describe (default: 3)
# @return [String] The events as "id:summary:status" separated by commas
def recent_events_summary(host, count = 3)
  get_last_events(host, count).map { |e| "#{e['id']}:#{e['summary']}:#{e['status']}" }.join(', ')
rescue StandardError => e
  "unavailable (#{e.message})"
end

# Function to trigger the upgrade command
#
# @param hostname [String] The hostname of the requested system
# @param package [String] The package name where it will trigger an upgrade
# @param mgr_server [String] The SUSE Manager server to run spacecmd against ('server', 'server2', 'server3'). Defaults to 'server'.
# @param allow_up_to_date [Boolean] Return false instead of raising when the package has no available update.
# @return [Boolean] Whether an upgrade action was actually scheduled
def trigger_upgrade(hostname, package, mgr_server: 'server', allow_up_to_date: false)
  get_target(mgr_server).run('spacecmd -u admin -p admin clear_caches', check_errors: false)
  out, code = get_target(mgr_server).run("spacecmd -u admin -p admin system_upgradepackage #{hostname} #{package} -y", check_errors: false)
  return true if code.zero?
  return false if allow_up_to_date && out.include?('No packages to install')

  raise ScriptError, "FAIL: spacecmd system_upgradepackage #{hostname} #{package} returned status code = #{code}.\nOutput:\n#{out}"
end

# Function to trigger the installation command
#
# @param hostname [String] The hostname of the requested system
# @param package [String] The package name to install
# @param mgr_server [String] The SUSE Manager server to run spacecmd against ('server', 'server2', 'server3'). Defaults to 'server'.
def trigger_install(hostname, package, mgr_server: 'server')
  get_target(mgr_server).run('spacecmd -u admin -p admin clear_caches', check_errors: false)
  get_target(mgr_server).run("spacecmd -u admin -p admin system_installpackage #{hostname} #{package} -y", check_errors: true)
end

# Function to trigger the remove command
#
# @param hostname String The hostname of the requested system
# @param package String The package name to remove
def trigger_remove(hostname, package)
  get_target('server').run('spacecmd -u admin -p admin clear_caches', check_errors: false)
  get_target('server').run("spacecmd -u admin -p admin system_removepackage #{hostname} #{package} -y", check_errors: true)
end

# Function to select the latest package from a list based on version and release
#
# @param packages [Array<String>] A list of package strings in the format 'name-version-release'
# @return [String] The package string with the highest version and release
def latest_package(packages)
  packages.max_by do |package|
    # Match something like 'bison-3.8.2-3.oe2403sp1'
    if package =~ /^(.+)-(\d+(?:\.\d+)*?)-(.+)$/
      version = Regexp.last_match(2)          # => "3.8.2"
      release = Regexp.last_match(3)          # => "3.oe2403sp1"

      begin
        # extract numeric components like ["3", "2403", "1"]
        numeric_parts = release.scan(/\d+/)
        cleaned_release = numeric_parts.join('.')
        [
          Gem::Version.new(version),
          Gem::Version.new(cleaned_release)
        ]
      rescue ArgumentError => e
        puts "WARNING: Failed to parse version in package '#{package}': #{e.message}"
        [Gem::Version.new('0.0.0'), Gem::Version.new('0')]
      end
    else
      [Gem::Version.new('0.0.0'), Gem::Version.new('0')]
    end
  end
end

# Retrieves the environment variable name for a given host, with fallback support
#
# This function checks if the primary environment variable (from ENV_VAR_BY_HOST)
# is set. If not, it falls back to an alternative environment variable name.
# Useful for scenarios where a host may be aliased or mapped to a different
# environment variable when the primary one is unavailable.
#
# @param host_key [String] The key in ENV_VAR_BY_HOST (e.g., 'sle_minion')
# @param fallback_var [String] The fallback environment variable name to use if the primary variable is not set.
#   Defaults to the variable of ALTERNATIVE_HOST_BY_ROLE[host_key] on Uyuni (e.g., 'TUMBLEWEED_MINION' for 'sle_minion'),
#   otherwise of DEFAULT_HOST_BY_ROLE[host_key] (e.g., 'SLES15SP7_MINION' for 'sle_minion')
# @return [String] The environment variable name that is set, or the fallback if the primary is not set
#
# @example
#   env_var = get_env_var_with_fallback('sle_minion')
#   # Returns 'MINION' if ENV['MINION'] is set, otherwise 'SLES15SP7_MINION'
#   # (or 'TUMBLEWEED_MINION' on an Uyuni server)
#
# @raise [KeyError] If host_key has no DEFAULT_HOST_BY_ROLE entry and no fallback_var is given
#
def get_env_var_with_fallback(host_key, fallback_var = nil)
  env_var_name = ENV_VAR_BY_HOST[host_key]
  return env_var_name if ENV.key?(env_var_name)
  return fallback_var if fallback_var

  host = (product == 'Uyuni' && ALTERNATIVE_HOST_BY_ROLE[host_key]) || DEFAULT_HOST_BY_ROLE.fetch(host_key)
  ENV_VAR_BY_HOST.fetch(host)
end

# Returns the name of the environment variable holding the address of the given host,
# resolving generic client roles (e.g. 'sle_minion') through DEFAULT_HOST_BY_ROLE.
#
# @param host [String] The key in ENV_VAR_BY_HOST.
# @return [String] The environment variable name.
def env_var_for_host(host)
  DEFAULT_HOST_BY_ROLE.key?(host) ? get_env_var_with_fallback(host) : ENV_VAR_BY_HOST[host]
end

# Checks whether at least one of the given hosts takes part in the current run
#
# @param host_keys [Array<String>] The keys in ENV_VAR_BY_HOST (e.g., ['liberty9_minion', 'rhel9_minion'])
# @return [Boolean] true if any of the hosts has its environment variable set
def any_host_configured?(host_keys)
  host_keys.any? { |host_key| ENV_VAR_BY_HOST.key?(host_key) && ENV.key?(ENV_VAR_BY_HOST[host_key]) }
end

# Refreshes the SCC data of the server with mgr-sync.
def refresh_scc
  refresh_timeout = 600
  get_target('server').run('echo -e "admin\nadmin\n" | mgr-sync refresh', timeout: refresh_timeout)
end

# Checks with mgr-sync that the SLE15 product of the given service pack and its main channels are synced.
def assert_sle15_product_added(sp_version)
  output, _code = get_target('server').run('echo -e "admin\nadmin\n" | mgr-sync list channels', check_errors: false, buffer_size: 1_000_000)
  log "Products list:\n#{output}"
  match = "[I] SLE-Product-SLES15-#{sp_version}-Pool for x86_64 SUSE Linux Enterprise Server 15 #{sp_version} x86_64 [sle-product-sles15-#{sp_version.downcase}-pool-x86_64]"
  raise ScriptError, "Not included:\n #{match}" unless output.include? match

  match = "[I] SLE-Module-Basesystem15-#{sp_version}-Updates for x86_64 Basesystem Module 15 #{sp_version} x86_64 [sle-module-basesystem15-#{sp_version.downcase}-updates-x86_64]"
  raise ScriptError, "Not included:\n #{match}" unless output.include? match

  match = "[I] SLE-Module-Server-Applications15-#{sp_version}-Pool for x86_64 Server Applications Module 15 #{sp_version} x86_64 [sle-module-server-applications15-#{sp_version.downcase}-pool-x86_64]"
  raise ScriptError, "Not included:\n #{match}" unless output.include? match
end

# Counts the rows of the hub reportdb system table that belong to a system managed by a peripheral.
# The mgm_id of a peripheral is the id of its system record on the hub.
def hub_reportdb_system_rows(minion_host, peripheral_host)
  peripheral = systems_registered_as(peripheral_host, on: 'server').first
  raise StandardError, "#{peripheral_host} is not registered on hub" if peripheral.nil?

  # Integer() raises on an empty result, so a failed query is not read as zero rows
  Integer(reportdb_value("SELECT count(*) FROM system WHERE mgm_id = #{peripheral['id']} AND profile_name = '#{get_system_name(minion_host)}';"))
end
