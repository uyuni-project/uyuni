# Copyright (c) 2010-2026 SUSE LLC
# SPDX-License-Identifier: MIT

require 'English'
require 'fileutils'
require 'rubygems'
require 'tmpdir'
require 'base64'
require 'capybara'
require 'capybara/cucumber'
require 'cucumber'
# require 'simplecov'
require 'minitest'
require 'minitest/assertions'
require 'securerandom'
require 'capybara/playwright'
require 'multi_test'
require 'set'
require 'timeout'
require_relative 'code_coverage'
require_relative 'quality_intelligence'
require_relative 'remote_nodes_env'
require_relative 'commonlib'
require_relative 'navigation_step_helper'

$stdout.puts("Using Ruby version: #{RUBY_VERSION}")

# code coverage analysis
# SimpleCov.start

if ENV['DEBUG']
  $debug_mode = true
  $stdout.puts('DEBUG MODE ENABLED.')
end
if ENV['REDIS_HOST'] && ENV.fetch('CODE_COVERAGE', false)
  $code_coverage_mode = true
  $stdout.puts('CODE COVERAGE MODE ENABLED.')
end
if ENV.fetch('QUALITY_INTELLIGENCE', false)
  $quality_intelligence_mode = true
  $stdout.puts('QUALITY INTELLIGENCE MODE ENABLED.')
end

# Context per feature
$context = {}

# Other global variables
$pxeboot_image = ENV.fetch('PXEBOOT_IMAGE', nil) || 'sles15sp7o'
$sles15sp6_terminal_mac = ENV.fetch('SLES15SP6_TERMINAL_MAC', nil)
$sles15sp7_terminal_mac = ENV.fetch('SLES15SP7_TERMINAL_MAC', nil)
# Build validation deploys the PXE boot minion as the SLES 15 SP7 terminal and does not set PXEBOOT_MAC
$pxeboot_mac = ENV.fetch('PXEBOOT_MAC', nil) || $sles15sp7_terminal_mac
$private_net = ENV.fetch('PRIVATENET', nil) if ENV['PRIVATENET']
$mirror = ENV.fetch('MIRROR', nil)
$server_http_proxy = ENV.fetch('SERVER_HTTP_PROXY', nil) if ENV['SERVER_HTTP_PROXY']
$custom_download_endpoint = ENV.fetch('CUSTOM_DOWNLOAD_ENDPOINT', nil) if ENV['CUSTOM_DOWNLOAD_ENDPOINT']
$build_sources = ENV.fetch('BUILD_SOURCES', nil) if ENV['BUILD_SOURCES']
$no_auth_registry = ENV.fetch('NO_AUTH_REGISTRY', nil) if ENV['NO_AUTH_REGISTRY']
$auth_registry = ENV.fetch('AUTH_REGISTRY', nil) if ENV['AUTH_REGISTRY']
$use_salt_bundle = ENV.fetch('USE_SALT_BUNDLE', true)
$is_external_cluster = ENV.fetch('IS_EXTERNAL_CLUSTER', false) if ENV['IS_EXTERNAL_CLUSTER']
$create_spacewalk_pv = ENV.fetch('CREATE_VAR_SPACEWALK_PV', true) if ENV['CREATE_VAR_SPACEWALK_PV']
$create_pgsql_pv = ENV.fetch('CREATE_VAR_PGSQL_PV', true) if ENV['CREATE_VAR_PGSQL_PV']
$default_local_storage_class = ENV.fetch('LOCAL_PATH_DEFAULT_CLASS', true) if ENV['LOCAL_PATH_DEFAULT_CLASS']

# maximal wait before giving up
# the tests return much before that delay in case of success
$stdout.sync = true
STARTTIME = Time.now.to_i
Capybara.default_max_wait_time = ENV['CAPYBARA_TIMEOUT'] ? ENV['CAPYBARA_TIMEOUT'].to_i : 10
# Seconds a page reload waits for a "leave page" dialog that usually never appears.
# Independent of CAPYBARA_TIMEOUT, otherwise every refresh would last that long.
REFRESH_DIALOG_WAIT = 3
# Layer 3 per-scenario watchdog ceiling (see the Around hook below). Backstop against hangs that
# Ruby's Timeout.timeout cannot interrupt (e.g. a blocked Playwright pipe call).
# Regular scenarios are expected to finish well under 30 min; default the ceiling to 40 min.
SCENARIO_HARD_LIMIT = ENV['SCENARIO_HARD_LIMIT'] ? ENV['SCENARIO_HARD_LIMIT'].to_i : 2400
# Scenarios tagged @long_running (e.g. "Synchronize products" in the Setup Wizard: ~40 min in CI,
# up to ~13 h in BV) use this instead. It is 0 (watchdog disabled, rely on the external Layer 4
# job timeout) unless explicitly set, so set it per pipeline: e.g. 3600 in CI, 50400 in BV.
LONG_SCENARIO_HARD_LIMIT = ENV.fetch('LONG_SCENARIO_HARD_LIMIT', '9000').to_i
# Whole-run deadline in seconds since this process started, 0 (default) disables it. Unlike the per-scenario
# limits above it bounds the entire cucumber run, so that it fails on its own, report included, before an
# external wall-clock limit (e.g. the `timeout` wrapping the run in the Jenkins pipeline) kills it without any.
RUN_HARD_LIMIT = ENV.fetch('RUN_HARD_LIMIT', '0').to_i

# Seconds left until the whole-run deadline (only meaningful when RUN_HARD_LIMIT is positive)
def run_time_left
  RUN_HARD_LIMIT - (Time.now.to_i - STARTTIME)
end
# Small positive wait for "is it there right now" existence gates. capybara-playwright-driver does
# NOT support wait: 0 / wait: false: it requires wait > 0, and a 0 maps to Playwright's "disable
# timeout" which means wait forever. Never use wait: 0 with the Playwright driver - use this instead.
IMMEDIATE_WAIT = ENV['IMMEDIATE_WAIT'] ? ENV['IMMEDIATE_WAIT'].to_i : 1
$is_cloud_provider = ENV['PROVIDER'].match?(/aws|azure/)
$is_gh_validation = ENV['PROVIDER'].include? 'podman'
$is_containerized_server = %w[k3s podman rke2].include? ENV.fetch('CONTAINER_RUNTIME', '')
# Reference environment job (a plain, long-lived deployment, not a test run)
$is_reference = ENV.fetch('REFERENCE_ENV', '') == 'true'
$is_rke2 = ENV.fetch('CONTAINER_RUNTIME', '').include? 'rke2'
$is_transactional_server = host_transactional?('server')
$is_using_build_image = ENV.fetch('IS_USING_BUILD_IMAGE', false)
$is_using_scc_repositories = (ENV.fetch('IS_USING_SCC_REPOSITORIES', 'False') != 'False')
$beta_enabled = (ENV.fetch('BETA_ENABLED', 'False') == 'True')
$api_protocol = ENV.fetch('API_PROTOCOL', nil) if ENV['API_PROTOCOL'] # force the API protocol to be used. You can use 'http' or 'xmlrpc'

# QAM and Build Validation pipelines will provide a json file including all custom (MI) repositories
custom_repos_path = "#{File.dirname(__FILE__)}/../upload_files/custom_repositories.json"
if File.exist?(custom_repos_path)
  custom_repos_file = File.read(custom_repos_path)
  $custom_repositories = JSON.parse(custom_repos_file)
  $build_validation = true
end

# Fix a problem with minitest and cucumber options passed through rake
MultiTest.disable_autorun

# register the Playwright driver (Chromium, headless unless debug)
def capybara_register_driver
  Capybara.register_driver :playwright do |app|
    Capybara::Playwright::Driver.new(
      app,
      browser_type: :chromium,
      headless: !$debug_mode,
      playwright_cli_executable_path: ENV.fetch('PLAYWRIGHT_CLI_EXECUTABLE_PATH', '/usr/local/bin/playwright'),
      args: %w[
        --disable-dev-shm-usage
        --ignore-certificate-errors
        --no-sandbox
        --no-zygote
        --disable-gpu
        --disable-notifications
        --window-size=2048,2048
        --js-flags=--max-old-space-size=2048
        --log-level=3
      ],
      ignoreHTTPSErrors: true,
      acceptDownloads: true,
      viewport: { width: 2048, height: 2048 },
      # Hard browser-context bounds so a wedged action/navigation can never hang the run
      # indefinitely (the old Selenium driver enforced this via Http::Default read_timeout: 240).
      # NOTE: capybara-playwright-driver expects these in SECONDS and multiplies by 1000 internally.
      default_timeout: Capybara.default_max_wait_time,
      default_navigation_timeout: 240
    )
  end
end

# register the Playwright driver
$capybara_driver = capybara_register_driver
Capybara.default_driver = :playwright

# When the watchdog kills the Playwright Node process, the gem's own teardown calls browser.close
# through the dead connection, which crashes with NoMethodError (nil.value!). Silence it: there is
# nothing left to close and the run should continue to the next scenario.
module PlaywrightQuitGuard
  # Quits the driver, ignoring the NoMethodError raised when the Playwright connection is already dead.
  def quit
    super
  rescue NoMethodError
    nil
  end
end
Capybara::Playwright::Driver.prepend(PlaywrightQuitGuard)
Capybara.javascript_driver = :playwright
Capybara.default_normalize_ws = true
Capybara.enable_aria_label = true
Capybara.automatic_label_click = true
# capybara-playwright-driver registers a mandatory on('download') handler that does
# FileUtils.mkdir_p(Capybara.save_path) on EVERY download. If save_path is nil this raises a
# TypeError inside the Playwright dispatch thread, breaking the connection so the run hangs forever
# on the first download. Setting it both fixes that and gives the driver a directory to auto-save to.
Capybara.save_path = ENV.fetch('DOWNLOAD_DIR', '/tmp/downloads')
Capybara.app_host = "https://#{ENV.fetch('SERVER', nil)}"
# CAPYBARA_PORT_OFFSET keeps concurrent parallel_cucumber runs (one per secondary family) on distinct ports.
Capybara.server_port = 8888 + ENV.fetch('CAPYBARA_PORT_OFFSET', 0).to_i + ENV['TEST_ENV_NUMBER'].to_i
$stdout.puts "Capybara APP Host: #{Capybara.app_host}:#{Capybara.server_port}"

# Set by skip_this_scenario below. AfterStep still runs for the steps of a skipped scenario.
$scenario_skipped = false

# enable minitest assertions in steps
World(Minitest::Assertions)
World(Module.new do
  # Marks the scenario as skipped before cucumber raises it, so AfterStep can leave the browser alone
  def skip_this_scenario(message = 'Scenario skipped')
    $scenario_skipped = true
    super
  end
end)

# Initialize the API client
$api_test = new_api_client unless uyuni_not_installed?

# Init CodeCoverage Handler
$code_coverage = CodeCoverage.new if $code_coverage_mode

# Init Quality Intelligence Handler
$quality_intelligence = QualityIntelligence.new if $quality_intelligence_mode

# Define the current feature scope. Also resets the active webUI session back to the
# hub whenever the incoming scenario belongs to a different feature file than the
# previous one. Scenarios within the same feature may intentionally carry over an
# active peripheral session (e.g. log in on server2, then later scenarios in the same
# feature keep acting on server2); crossing into a new feature always starts fresh from
# the hub. Named sessions for other hosts (server2, server3, ...) are intentionally NOT
# quit here - Capybara keeps them cached so a later scenario that switches back reuses
# the still-logged-in browser instead of re-authenticating.
Before do |scenario|
  $scenario_skipped = false
  current_feature_file = scenario.location.file
  if $feature_scope_file && $feature_scope_file != current_feature_file
    Capybara.session_name = :default
    Capybara.app_host = "https://#{get_target('server').full_hostname}"
    $current_ui_host = 'server'
  end
  $feature_scope_file = current_feature_file
  $feature_scope = current_feature_file.split(%r{(\.feature|/)})[-2]
end

# Embed a screenshot after each failed scenario
After do |scenario|
  current_epoch = Time.now.to_i
  log "This scenario took: #{current_epoch - @scenario_start_time} seconds"
  if scenario.failed?
    begin
      # web_session_is_active? can raise or hang if the Playwright pipe was corrupted mid-call
      # (e.g. by Timeout.timeout firing inside repeat_until_timeout). The 10s backstop ensures
      # the After hook doesn't wait 36+ minutes for the watchdog when the connection is already dead.
      session_active =
        begin
          Timeout.timeout(10) { web_session_is_active? }
        rescue Timeout::Error
          warn 'After: Playwright connection hung during session check — triggering emergency browser kill'
          unblock_wedged_browser
          discard_browser_session
          false
        rescue StandardError => e
          log "Web session went stale when checking for active session: #{e.message}"
          false
        end
      if session_active
        handle_screenshot_and_relog(scenario, current_epoch)
      else
        warn 'There is no active web session; unable to take a screenshot or relog.'
      end
    ensure
      print_server_logs
    end
  end
  page.instance_variable_set(:@touched, false) if capybara_session_created?
end

# Test if capybara session instance was created
def capybara_session_created?
  return false if Capybara::Session.nil?

  Capybara::Session.instance_created?
end

# Test if web session is open
def web_session_is_active?
  return false unless capybara_session_created?

  page.has_selector?('header', wait: IMMEDIATE_WAIT) || page.has_selector?('#username-field', wait: IMMEDIATE_WAIT)
rescue Capybara::ElementNotFound, NoMethodError
  # the page is mid-navigation and not in a usable state
  false
end

# Take a screenshot and try to log back at suse manager server
def handle_screenshot_and_relog(scenario, current_epoch)
  screenshot_dir = ENV.fetch('SCREENSHOT_DIR', 'screenshots')
  FileUtils.mkdir_p(screenshot_dir)
  path = "#{screenshot_dir}/#{scenario.name.tr(' ./', '_')}.png"
  begin
    click_details_if_present
    page.driver.with_playwright_page { |pw_page| pw_page.screenshot(path: path) }
    attach path, 'image/png'
    # Attach additional information
    attach "#{Time.at(@scenario_start_time).strftime('%H:%M:%S:%L')} - #{Time.at(current_epoch).strftime('%H:%M:%S:%L')} | Current URL: #{current_url}", 'text/plain'
  rescue StandardError => e
    warn "Error message: #{e.message}"
  ensure
    relog_and_visit_previous_url
  end
end

# Try to get the minion details when on minion page
def click_details_if_present
  return unless page.has_content?('Bootstrap Minions', wait: IMMEDIATE_WAIT) && page.has_content?('Details', wait: IMMEDIATE_WAIT)

  begin
    click_button('Details')
  rescue Capybara::ElementNotFound
    log "Button 'Details' not found on the page."
  rescue Capybara::ElementNotInteractable
    log "Button 'Details' found but not interactable."
  end
end

# Relog and visit the previous URL
def relog_and_visit_previous_url
  begin
    Timeout.timeout(DEFAULT_TIMEOUT) do
      previous_url = current_url
      user, password = Credentials.current
      step %(I am authorized as "#{user}" with password "#{password}")
      visit previous_url
    end
  rescue Timeout::Error
    warn "Timed out while attempting to relog and visit the previous URL: #{current_url}"
  rescue StandardError => e
    warn "An error occurred while relogging and visiting the previous URL: #{e.message}"
  end
end

# Process the code coverage for each feature when it ends
def process_code_coverage
  return if $feature_path.nil?

  feature_filename = $feature_path.split(%r{(\.feature|/)})[-2]
  $code_coverage.jacoco_dump(feature_filename)
  $code_coverage.push_feature_coverage(feature_filename)
end

# Dump feature code coverage into a Redis DB before we run next feature
Before do |scenario|
  next unless $code_coverage_mode

  # Initialize $feature_path if that's the first feature
  $feature_path ||= scenario.location.file

  # Skip if still in the same feature file
  next if $feature_path == scenario.location.file

  # Runs only if a new feature file starts
  process_code_coverage
  $feature_path = scenario.location.file
end

# Dump feature code coverage into a Redis DB, for the last feature
AfterAll do
  next unless $code_coverage_mode

  process_code_coverage
end

After('@install_mlm_on_rke2') do |scenario|
  next unless scenario.passed?

  bashrc_file = '/root/.bashrc'
  localhost = get_target('localhost')
  localhost.run("sed -i '/^export UYUNI_NOT_INSTALLED=/d' #{bashrc_file}")
  localhost.run("echo 'export UYUNI_NOT_INSTALLED=false' >> #{bashrc_file}")
end

# get the Cobbler log output when it fails
After('@scope_cobbler') do |scenario|
  if scenario.failed?
    $stdout.puts '=> /var/log/cobbler/cobbler.log'
    out, _code = get_target('server').run('tail -n20 /var/log/cobbler/cobbler.log')
    out.each_line do |line|
      $stdout.puts line.to_s
    end
    $stdout.puts
  end
end

# A feature tagged @oval_fixture replaces the package-owned OVAL sources of the server and syncs a fixture. Put the
# sources back and remove the OVAL rows as soon as one of its scenarios fails, in case its cleanup scenarios do not run
# (for example when the watchdog skips the rest of the run). A sync still running at that moment is not waited for.
# A scenario tagged @bsc1291585 is expected to fail until the product fix: the scenarios after it still need the data.
After('@oval_fixture') do |scenario|
  next unless scenario.failed?
  next if scenario.source_tag_names.include?('@bsc1291585')

  # Each step on its own: a failed file restore must not prevent the database cleanup. Failed remote commands raise
  # ScriptError, which is not a StandardError.
  {
    'put back the CPE of the systems' => -> { oval_restore_cpes },
    'enable the use of OVAL data by the CVE audit' => -> { oval_set_metadata_audit(true) },
    'restore the OVAL sources' => -> { oval_restore_sources },
    'delete the OVAL data' => -> { oval_delete_all_data }
  }.each do |action, helper|
    helper.call
  rescue StandardError, ScriptError => e
    warn "Failed to #{action} of the server: #{e.message}"
  end
end

# Remove the files extracted from remote hosts to be attached in the browser
After do
  @attach_dirs&.each { |dir| FileUtils.rm_rf(dir) }
end

AfterStep do
  next unless capybara_session_created?
  # Steps of a skipped scenario never touch the browser, but the check below would still run on the previous
  # scenario's browser, which can be wedged. Skip it for them.
  next if $scenario_skipped

  # has_no_css? returns immediately when the spinner is absent (the common case) and otherwise polls
  # until it disappears, so this both replaces the old wait: 0 gate and adds ~no per-step overhead.
  log 'Timeout: Waiting AJAX transition' unless has_no_css?('.senna-loading', wait: 30)
rescue NoMethodError
  # Playwright connection gone (browser crashed or closed mid-scenario)
end

Before do
  current_time = Time.now
  @scenario_start_time = current_time.to_i
  log "This scenario ran at: #{current_time}\n"
end

# Recursively SIGKILL every descendant process of the given PID (the Playwright Node server and the
# whole Chromium process tree). Scoped to our own descendants so parallel workers - which run in
# separate Ruby processes - are never affected. Killed depth-first so we enumerate grandchildren
# before their parent can reparent them.
def kill_descendant_processes(root_pid)
  children = `pgrep -P #{root_pid} 2>/dev/null`.split.map(&:to_i)
  children.each do |child_pid|
    kill_descendant_processes(child_pid)
    begin
      Process.kill('KILL', child_pid)
    rescue Errno::ESRCH, Errno::EPERM
      # already gone, or not ours to kill
    end
  end
end

# Unblock a wedged scenario by SIGKILLing our browser subprocess tree (the Playwright Node server
# and Chromium). This is the ONLY reliable unblock: a thread blocked inside the Playwright pipe never
# returns to the Ruby interpreter, and a graceful driver.quit issued from here would itself block on
# the gem's connection mutex that the wedged main thread still holds (observed: the watchdog parked
# in futex_wait, the browser never died, the run hung past its deadline). Severing the pipe makes the
# reader hit EOF, so the main thread's pending call raises, the scenario fails, and Capybara rebuilds
# a fresh browser for the next scenario. We deliberately do NOT call driver.quit - it can re-wedge.
def unblock_wedged_browser
  kill_descendant_processes(Process.pid)
end

# Drops the browser session whose Playwright connection was killed, so the next scenario starts a fresh browser
def discard_browser_session
  Capybara.session_pool.clear
  Capybara.session_name = :default
end

# Saves the page into SCREENSHOT_DIR, which Jenkins copies into the build results. JPEG keeps the 2048px
# viewport small enough to take one on every wait.
def save_evidence_screenshot(label)
  dir = ENV.fetch('SCREENSHOT_DIR', 'screenshots')
  FileUtils.mkdir_p(dir)
  path = "#{dir}/#{Time.now.strftime('%Y%m%d-%H%M%S')}_#{label.gsub(/[^\w-]/, '_')}.jpg"
  page.driver.with_playwright_page { |pw_page| pw_page.screenshot(path: path, type: 'jpeg', quality: 60) }
  log "Evidence screenshot: #{path} (#{current_url})"
rescue StandardError => e
  log "Evidence screenshot failed (#{label}): #{e.message}"
end

# Layer 3 watchdog: a hard per-scenario ceiling that survives hangs which neither Ruby's
# Timeout.timeout nor a graceful driver.quit can interrupt. A thread blocked inside the Playwright
# pipe never returns to the Ruby interpreter, so it cannot be interrupted in-process; the only
# reliable unblock is killing the browser process at the OS level (see unblock_wedged_browser). A
# monitor thread enforces the deadline and SIGKILLs the browser subtree, so the scenario fails and
# the run continues instead of hanging for hours. NOTE: this is best-effort - the guaranteed backstop
# is an external job-level activity timeout (Jenkins `timeout(activity: true)`), because no in-process
# mechanism can fully guarantee interrupting a native pipe wait.
Around do |scenario, block|
  limit =
    if scenario.source_tag_names.include?('@long_running')
      LONG_SCENARIO_HARD_LIMIT
    else
      SCENARIO_HARD_LIMIT
    end

  # The whole-run deadline caps the limit, so the watchdog also fires for a scenario that would end after it
  if RUN_HARD_LIMIT.positive?
    limit = limit.positive? ? [limit, run_time_left].min : run_time_left
    limit = [limit, 1].max
  end

  # limit <= 0 disables the watchdog (e.g. @long_running with no LONG_SCENARIO_HARD_LIMIT set, such
  # as a 13 h product sync in BV); the external job wall-clock remains the backstop in that case.
  if limit <= 0
    block.call
    next
  end

  finished = false
  watchdog =
    Thread.new do
      sleep limit
      next if finished

      warn "WATCHDOG: scenario '#{scenario.name}' exceeded its hard limit of #{limit}s - " \
           'tearing down the browser session to unblock the run'
      # Bounded: a wedged pipe never returns from this call, so give up after 15 s and kill anyway
      Thread.new { save_evidence_screenshot("watchdog-trip_#{scenario.name}") }.join(15)
      unblock_wedged_browser
      # The scenario fails once its pending call raises; the next scenario starts a fresh browser
      discard_browser_session
    end

  begin
    block.call
  ensure
    finished = true
    watchdog.kill
  end
end

Before('@skip') do
  skip_this_scenario
end

Before('@skip_known_issue') do
  raise Core::Test::Result::Failed, 'This scenario is known to fail, skipping it'
end

# Smoke tests: a client whose scenarios fail slowly twice in a row (a step wait of ~500 s expired each time) is
# dead. Skip the rest of that feature instead of spending a full wait on every remaining scenario.
SMOKE_SLOW_FAILURE_SECONDS = 300
SMOKE_SLOW_FAILURES_BEFORE_SKIP = 2
$smoke_slow_failures = Hash.new(0)

After do |scenario|
  feature_file = scenario.location.file
  next unless feature_file.include?('/smoke_tests/')

  if scenario.failed?
    elapsed = Time.now.to_i - (@scenario_start_time || Time.now.to_i)
    $smoke_slow_failures[feature_file] += 1 if elapsed >= SMOKE_SLOW_FAILURE_SECONDS
  elsif scenario.passed?
    $smoke_slow_failures[feature_file] = 0
  end
end

Before do |scenario|
  feature_file = scenario.location.file
  next unless $smoke_slow_failures[feature_file] >= SMOKE_SLOW_FAILURES_BEFORE_SKIP

  log "Skipping: #{SMOKE_SLOW_FAILURES_BEFORE_SKIP} scenarios of this feature already failed after a long wait"
  skip_this_scenario
end

# Create a user for each feature
Before('not @no_user_creation') do |scenario|
  feature_path = scenario.location.file
  $feature_filename = feature_path.split(%r{(\.feature|/)})[-2]
  next if get_context('user_created') == true

  # Create own user based on feature filename. Exclude core, reposync, finishing and build_validation features.
  unless feature_path.match?(/core|reposync|finishing|build_validation/)
    step %(I create a user with name "#{$feature_filename}" and password "linux")
    add_context('user_created', true)
  end
end

Before('@skip_if_external_cluster') do
  skip_this_scenario if $is_external_cluster
end

Before('@is_external_cluster') do
  skip_this_scenario unless $is_external_cluster
end

Before('@create_spacewalk_pv') do
  skip_this_scenario unless $create_spacewalk_pv
end

Before('@create_pgsql_pv') do
  skip_this_scenario unless $create_pgsql_pv
end

Before('@default_local_path_class') do
  skip_this_scenario unless $default_local_storage_class
end

# do some tests only if the corresponding node exists
Before('@proxy') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['proxy']
end

Before('@proxy2') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['proxy2']
end

Before('@proxy3') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['proxy3']
end

Before('@server2') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['server2']
end

Before('@server3') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['server3']
end

Before('@peripheral1') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['peripheral1']
end

Before('@peripheral2') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['peripheral2']
end

Before('@server4') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['server4']
end

Before('@run_if_proxy_transactional_or_slmicro62_minion') do
  skip_this_scenario unless suse_proxy_transactional? || ENV.key?(ENV_VAR_BY_HOST['slmicro62_minion'])
end

Before('@run_if_proxy_not_transactional_or_sles15sp7_minion_or_monitoring_server') do
  skip_this_scenario unless suse_proxy_non_transactional? || ENV.key?(ENV_VAR_BY_HOST['sles15sp7_minion']) || ENV.key?(ENV_VAR_BY_HOST['monitoring_server'])
end

# A product can be shared by several minion families, and the Setup Wizard refuses to add it
# twice, so such a scenario is tagged @<family>_or_<family>_minion with every family that needs
# the product, and runs as soon as one of those minions takes part in the run
Before do |scenario|
  scenario.source_tag_names.each do |tag|
    families = tag[/\A@([a-z0-9]+(?:_or_[a-z0-9]+)+)_minion\z/, 1]
    next if families.nil?

    hosts = families.split('_or_').map { |family| "#{family}_minion" }
    skip_this_scenario unless any_host_configured?(hosts)
  end
end

Before('@sle_minion') do
  env_var_name = get_env_var_with_fallback('sle_minion')
  skip_this_scenario unless ENV.key?(env_var_name)
end

Before('@rhlike_minion') do
  env_var_name = get_env_var_with_fallback('rhlike_minion')
  skip_this_scenario unless ENV.key?(env_var_name)
end

Before('@deblike_minion') do
  env_var_name = get_env_var_with_fallback('deblike_minion')
  skip_this_scenario unless ENV.key?(env_var_name)
end

Before('@pxeboot_minion') do
  skip_this_scenario unless $pxeboot_mac
end

# Each PXE boot feature has one @pxeboot_bootstrap scenario that registers the PXE boot minion.
# If it fails, the @pxeboot_needs_minion scenarios are skipped instead of each waiting for a minion that never came.
After('@pxeboot_bootstrap') do |scenario|
  add_context(:pxeboot_minion_failed, true) if scenario.failed?
end

# A PXE boot feature can first check its OS image (@pxeboot_image_check). If the image is missing,
# the @pxeboot_bootstrap and @pxeboot_needs_minion scenarios are skipped: no reboot, no wait for the minion.
After('@pxeboot_image_check') do |scenario|
  add_context(:pxeboot_minion_failed, true) if scenario.failed?
end

Before('@pxeboot_bootstrap') do
  skip_this_scenario if get_context(:pxeboot_minion_failed)
end

Before('@pxeboot_needs_minion') do
  skip_this_scenario if get_context(:pxeboot_minion_failed)
end

Before('@sshminion') do
  env_var_name = get_env_var_with_fallback('sshminion')
  skip_this_scenario unless ENV.key?(env_var_name)
end

Before('@build_host') do
  env_var_name = get_env_var_with_fallback('build_host')
  skip_this_scenario unless ENV.key?(env_var_name)
end

Before('@alma8_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['alma8_minion']
end

Before('@alma8_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['alma8_sshminion']
end

Before('@alma9_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['alma9_minion']
end

Before('@alma9_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['alma9_sshminion']
end

Before('@alma10_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['alma10_minion']
end

Before('@alma10_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['alma10_sshminion']
end

Before('@amazon2023_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['amazon2023_minion']
end

Before('@amazon2023_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['amazon2023_sshminion']
end

Before('@centos7_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['centos7_minion']
end

Before('@centos7_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['centos7_sshminion']
end

Before('@liberty9_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['liberty9_minion']
end

Before('@liberty9_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['liberty9_sshminion']
end

Before('@liberty10_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['liberty10_minion']
end

Before('@liberty10_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['liberty10_sshminion']
end

Before('@oracle9_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['oracle9_minion']
end

Before('@oracle9_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['oracle9_sshminion']
end

Before('@oracle10_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['oracle10_minion']
end

Before('@oracle10_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['oracle10_sshminion']
end

Before('@rhel7_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['rhel7_minion']
end

Before('@rhel7_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['rhel7_sshminion']
end

Before('@rhel8_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['rhel8_minion']
end

Before('@rhel8_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['rhel8_sshminion']
end

Before('@rhel9_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['rhel9_minion']
end

Before('@rhel9_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['rhel9_sshminion']
end

Before('@rhel10_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['rhel10_minion']
end

Before('@rhel10_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['rhel10_sshminion']
end

Before('@rocky8_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['rocky8_minion']
end

Before('@rocky8_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['rocky8_sshminion']
end

Before('@rocky9_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['rocky9_minion']
end

Before('@rocky9_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['rocky9_sshminion']
end

Before('@rocky10_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['rocky10_minion']
end

Before('@rocky10_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['rocky10_sshminion']
end

Before('@ubuntu2204_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['ubuntu2204_minion']
end

Before('@ubuntu2204_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['ubuntu2204_sshminion']
end

Before('@ubuntu2404_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['ubuntu2404_minion']
end

Before('@ubuntu2404_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['ubuntu2404_sshminion']
end

Before('@ubuntu2604_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['ubuntu2604_minion']
end

Before('@ubuntu2604_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['ubuntu2604_sshminion']
end

Before('@debian13_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['debian13_minion']
end

Before('@debian13_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['debian13_sshminion']
end

Before('@raspios13_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['raspios13_minion']
end

Before('@raspios13_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['raspios13_sshminion']
end

Before('@sles12sp5_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['sles12sp5_minion']
end

Before('@sles12sp5_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['sles12sp5_sshminion']
end

Before('@sles15sp4_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['sles15sp4_minion']
end

Before('@sles15sp4_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['sles15sp4_sshminion']
end

Before('@sles15sp5_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['sles15sp5_minion']
end

Before('@sles15sp5_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['sles15sp5_sshminion']
end

Before('@sles15sp6_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['sles15sp6_minion']
end

Before('@sles15sp6_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['sles15sp6_sshminion']
end

Before('@sles15sp7_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['sles15sp7_minion']
end

Before('@sles15sp7_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['sles15sp7_sshminion']
end

Before('@sles160_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['sles160_minion']
end

Before('@sles160_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['sles160_sshminion']
end

Before('@sles161_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['sles161_minion']
end

Before('@sles161_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['sles161_sshminion']
end

# The SLES for SAP 15 minions are converted from a plain SLES 15 minion, so both variables are needed.
# A missing SAP variable is a legitimate skip (parallel stages unset the other minions), but the SAP
# variable set without its base one is a broken setup that would silently skip everything and pass.
def skip_unless_sap15_base_available(sap_host, base_host)
  return skip_this_scenario unless ENV.key?(ENV_VAR_BY_HOST[sap_host])

  return if ENV.key?(ENV_VAR_BY_HOST[base_host])

  raise "#{ENV_VAR_BY_HOST[sap_host]} is set but #{ENV_VAR_BY_HOST[base_host]} is not: #{sap_host} needs #{base_host} to be converted to SLES for SAP"
end

Before('@slesforsap15sp5_minion') do
  skip_unless_sap15_base_available('slesforsap15sp5_minion', 'sles15sp5_minion')
end

Before('@slesforsap15sp6_minion') do
  skip_unless_sap15_base_available('slesforsap15sp6_minion', 'sles15sp6_minion')
end

Before('@slesforsap15sp7_minion') do
  skip_unless_sap15_base_available('slesforsap15sp7_minion', 'sles15sp7_minion')
end

Before('@slesforsap160_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['slesforsap160_minion']
end

Before('@slesforsap161_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['slesforsap161_minion']
end

Before('@opensuse161arm_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['opensuse161arm_minion']
end

Before('@opensuse161arm_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['opensuse161arm_sshminion']
end

Before('@opensuse161ppc_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['opensuse161ppc_minion']
end

Before('@opensuse161ppc_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['opensuse161ppc_sshminion']
end

Before('@sles15sp5s390_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['sles15sp5s390_minion']
end

Before('@sles15sp5s390_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['sles15sp5s390_sshminion']
end

Before('@salt_migration_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['salt_migration_minion']
end

Before('@slemicro') do |scenario|
  skip_this_scenario unless scenario.location.file.include? 'slemicro'
end

Before('@slemicro53_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['slemicro53_minion']
end

Before('@slemicro53_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['slemicro53_sshminion']
end

Before('@slemicro54_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['slemicro54_minion']
end

Before('@slemicro54_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['slemicro54_sshminion']
end

Before('@slemicro55_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['slemicro55_minion']
end

Before('@slemicro55_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['slemicro55_sshminion']
end

Before('@slmicro60_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['slmicro60_minion']
end

Before('@slmicro60_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['slmicro60_sshminion']
end

Before('@slmicro61_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['slmicro61_minion']
end

Before('@slmicro61_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['slmicro61_sshminion']
end

Before('@slmicro62_minion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['slmicro62_minion']
end

Before('@slmicro62_sshminion') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['slmicro62_sshminion']
end

Before('@sles15sp6_buildhost') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['sles15sp6_buildhost']
end

Before('@sles15sp7_buildhost') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['sles15sp7_buildhost']
end

Before('@monitoring_server') do
  skip_this_scenario unless ENV.key? ENV_VAR_BY_HOST['monitoring_server']
end

Before('@sles15sp6_terminal') do
  skip_this_scenario unless $sles15sp6_terminal_mac
end

Before('@sles15sp7_terminal') do
  skip_this_scenario unless $sles15sp7_terminal_mac
end

Before('@suse_minion') do |scenario|
  filename = scenario.location.file
  skip_this_scenario unless filename.include? 'minion'
  skip_this_scenario unless (filename.include? 'sle') || (filename.include? 'suse')
end

Before('@transactional_minion') do |scenario|
  skip_this_scenario unless (scenario.location.file.include? 'slemicro') || (scenario.location.file.include? 'slmicro')
end

Before('@skip_for_debian') do |scenario|
  skip_this_scenario if scenario.location.file.include? 'debian'
end

Before('@skip_for_ubuntu') do |scenario|
  skip_this_scenario if scenario.location.file.include? 'ubuntu'
end

Before('@skip_for_raspios13') do |scenario|
  skip_this_scenario if scenario.location.file.include? 'raspios13'
end

Before('@skip_for_amazon2023') do |scenario|
  skip_this_scenario if scenario.location.file.include? 'amazon2023'
end

Before('@skip_for_minion') do |scenario|
  skip_this_scenario if scenario.location.file.include? 'minion'
end

Before('@skip_for_transactional_minion') do |scenario|
  skip_this_scenario if scenario.location.file.include?('slemicro') || scenario.location.file.include?('slmicro')
end

Before('@skip_for_rhel_container') do |scenario|
  skip_this_scenario if scenario.location.file.match?(/rhel\d+_(ssh)?minion/)
end

Before('@skip_for_rhel7') do |scenario|
  skip_this_scenario if scenario.location.file.include? 'rhel7'
end

Before('@skip_for_rhel8') do |scenario|
  skip_this_scenario if scenario.location.file.include? 'rhel8'
end

Before('@skip_for_rhel9') do |scenario|
  skip_this_scenario if scenario.location.file.include? 'rhel9'
end

Before('@skip_for_rhel10') do |scenario|
  skip_this_scenario if scenario.location.file.include? 'rhel10'
end

Before('@skip_for_opensuse161') do |scenario|
  skip_this_scenario if scenario.location.file.include? 'opensuse161'
end

Before('@skip_for_sles161') do |scenario|
  skip_this_scenario if scenario.location.file.include? 'sles161'
end

Before('@skip_for_slesforsap161') do |scenario|
  skip_this_scenario if scenario.location.file.include? 'slesforsap161'
end

Before('@skip_for_rhel10_like') do |scenario|
  rhel10_minion_tags = %w[@alma10_minion @alma10_sshminion @liberty10_minion @liberty10_sshminion @oracle10_minion @oracle10_sshminion @rhel10_minion @rhel10_sshminion @rocky10_minion @rocky10_sshminion]
  skip_this_scenario if rhel10_minion_tags.any? { |tag| scenario.source_tag_names.include?(tag) }
end

# skip tests if the Red Hat-like minion runs EL10 or newer
Before('@skip_if_rhlike_el10') do
  skip_this_scenario if rhlike_minion_version_equals_or_higher?(10)
end

# do some tests only if we have SCC credentials
Before('@scc_credentials') do
  skip_this_scenario unless $scc_credentials
end

# do some tests only if there is a private network
Before('@private_net') do
  skip_this_scenario unless $private_net
end

# do some tests only if we don't use a mirror
Before('@no_mirror') do
  skip_this_scenario if $mirror
end

# do some tests only if the server is using SUSE Manager
Before('@susemanager') do
  skip_this_scenario unless product == 'SUSE Manager'
end

# do some tests only if the server is using Uyuni
Before('@uyuni') do
  skip_this_scenario unless product == 'Uyuni'
end

# do some tests only for head product builds
Before('@head') do
  skip_this_scenario unless product_version_full == 'head'
end

# do some tests only if we are using salt bundle
Before('@salt_bundle') do
  skip_this_scenario unless $use_salt_bundle
end

# do some tests only if we are using salt bundle
Before('@skip_if_salt_bundle') do
  skip_this_scenario if $use_salt_bundle
end

# do test only if HTTP proxy for Uyuni is defined
Before('@server_http_proxy') do
  skip_this_scenario unless $server_http_proxy
end

# do test only if custom downlad endpoint for packages is defined
Before('@custom_download_endpoint') do
  skip_this_scenario unless $custom_download_endpoint
end

# do test only if the registry is available
Before('@no_auth_registry') do
  skip_this_scenario unless $no_auth_registry
end

# do test only if the registry with authentication is available
Before('@auth_registry') do
  skip_this_scenario unless $auth_registry
end

# skip tests if executed in cloud environment
Before('@skip_if_cloud') do
  skip_this_scenario if $is_cloud_provider
end

# skip tests if executed in cloud environment
Before('@cloud') do
  skip_this_scenario unless $is_cloud_provider
end

# skip tests if executed in containers for the GitHub validation
Before('@skip_if_github_validation') do
  skip_this_scenario if $is_gh_validation
end

# do test only in the reference environment job
Before('@reference') do
  skip_this_scenario unless $is_reference
end

# skip tests in the reference environment job (long-lived server: keep its scheduled tasks enabled)
Before('@skip_if_reference') do
  skip_this_scenario if $is_reference
end

# skip tests if the server runs in a container
Before('@skip_if_containerized_server') do
  skip_this_scenario if $is_containerized_server
end

# do test only if we have a containerized server
Before('@containerized_server') do
  skip_this_scenario unless $is_containerized_server
end

Before('@skip_if_rke2') do
  skip_this_scenario if $is_rke2
end

Before('@rke2') do
  skip_this_scenario unless $is_rke2
end

# skip tests if the tagged host runs on a transactional base OS.
# Add the host to this tag list (and to host_transactional?'s ENV_VAR_BY_HOST) when a new
# host needs this check. NOTE: cucumber-tag-expressions only splits tokens on whitespace/parens,
# so tags must be joined with " or ", not commas (a comma-joined string parses as one giant
# literal tag that never matches, silently turning the hook into a no-op).
Before('@skip_if_transactional_server or @skip_if_transactional_server2 or @skip_if_transactional_server3 or ' \
       '@skip_if_transactional_proxy or @skip_if_transactional_proxy2 or @skip_if_transactional_proxy3') do |scenario|
  tags = scenario.source_tag_names.select { |t| t.start_with?('@skip_if_transactional_') }
  skip_this_scenario if tags.any? { |t| host_transactional?(t.delete_prefix('@skip_if_transactional_')) }
end

# do tests only if the tagged host runs on a transactional base OS.
# Add the host to this tag list when a new host needs this check. Same " or "-joining caveat
# as above applies.
Before('@transactional_server or @transactional_server2 or @transactional_server3 or ' \
       '@transactional_proxy or @transactional_proxy2 or @transactional_proxy3') do |scenario|
  tags = scenario.source_tag_names.grep(/^@transactional_(server|proxy)\d*$/)
  skip_this_scenario unless tags.all? { |t| host_transactional?(t.delete_prefix('@transactional_')) }
end

# only test for excessive SCC accesses if SCC access is being logged
Before('@srv_scc_access_logging') do
  skip_this_scenario unless scc_access_logging_grain?
end

# do test only if we have beta channels enabled
Before('@beta') do
  skip_this_scenario unless $beta_enabled
end

# check whether the server has the scc_access_logging variable set
def scc_access_logging_grain?
  cmd = 'grep "\"scc_access_logging\": true" /etc/salt/grains'
  _out, code = get_target('server').run(cmd, check_errors: false)
  code.zero?
end

# have more infos about the errors
def print_server_logs
  $stdout.puts '=> /var/log/rhn/rhn_web_ui.log'
  out, _code = get_target('server').run('tail -n20 /var/log/rhn/rhn_web_ui.log | awk -v limit="$(date --date="5 minutes ago" "+%Y-%m-%d %H:%M:%S")" \'substr($0, 1, 19) > limit\'', timeout: 10)
  out.each_line do |line|
    $stdout.puts line.to_s
  end
  $stdout.puts
  $stdout.puts '=> /var/log/rhn/rhn_web_api.log'
  out, _code = get_target('server').run('tail -n20 /var/log/rhn/rhn_web_api.log | awk -v limit="$(date --date="5 minutes ago" "+%Y-%m-%d %H:%M:%S")" \'substr($0, 2, 19) > limit\'', timeout: 10)
  out.each_line do |line|
    $stdout.puts line.to_s
  end
  $stdout.puts
end
