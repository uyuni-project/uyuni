# Copyright (c) 2014-2026 SUSE LLC.
# SPDX-License-Identifier: MIT

### This file contains the definitions for all steps concerning the execution of commands on a system.

require 'timeout'
require 'nokogiri'
require 'pg'
require 'set'
require 'date'
require 'openssl'

# Sanity checks

Then(/^"([^"]*)" should have a FQDN$/) do |host|
  node = get_target(host)
  result, return_code = node.run('date +%s; hostname -f; date +%s', runs_in_container: false, check_errors: false)
  lines = result.split("\n")
  initial_time = lines[0]
  result = lines[1]
  end_time = lines[2]
  resolution_time = end_time.to_i - initial_time.to_i
  raise ScriptError, 'cannot determine hostname' unless return_code.zero?
  raise ScriptError, "name resolution for #{node.full_hostname} took too long (#{resolution_time} seconds)" unless resolution_time <= 2

  # Uyuni and MLM require "hostname -f" to return a FQDN on the host.
  # The podman-based CI uses short names inside the container,
  # so we only check that when the target is itself a FQDN (includes at least a dot).
  # We also don't check in the case of an IP address.
  next unless node.target.include?('.') && !node.target.match?(/\A[\d.]+\z/)

  raise ScriptError, "hostname is not fully qualified: #{result}" unless result.include?('.')
  raise ScriptError, "hostname -f returns #{result} instead of #{node.target}" unless result == node.target
end

Then(/^reverse resolution should work for "([^"]*)"$/) do |host|
  node = get_target(host)
  result, return_code = node.run("date +%s; getent hosts #{node.full_hostname}; date +%s", check_errors: false)
  lines = result.split("\n")
  initial_time = lines[0]
  result = lines[1]
  end_time = lines[2]
  resolution_time = end_time.to_i - initial_time.to_i
  raise ScriptError, 'cannot do reverse resolution' unless return_code.zero?
  raise ScriptError, "reverse resolution for #{node.full_hostname} took too long (#{resolution_time} seconds)" unless resolution_time <= 2
  raise ScriptError, "reverse resolution for #{node.full_hostname} returned #{result}, expected to see #{node.full_hostname}" unless result.include? node.full_hostname
end

Then(/^I turn off disable_local_repos for all clients/) do
  get_target('server').run('echo "mgr_disable_local_repos: False" > /srv/pillar/disable_local_repos_off.sls')
  step 'I install a salt pillar top file for "salt_bundle_config, disable_local_repos_off" with target "*" on the server'
end

Then(/^the clock from "([^"]*)" should be exact$/) do |host|
  node = get_target(host)
  clock_node, _rc = node.run('date +\'%s\'')
  clock_controller = `date +'%s'`
  difference = clock_node.to_i - clock_controller.to_i
  raise StandardError, "clocks differ by #{difference} seconds" unless difference.abs < 2
end

Then(/^it should be possible to reach the test packages$/) do
  url = test_packages_base_url('Updates/rpm/x86_64/orion-dummy-1.1-1.1.x86_64.rpm')
  get_target('server').run("curl --insecure --location #{url} --output /dev/null")
end

# Base URL of the test package repositories: the CI mirror host (BUILD_SOURCES, as $mirror is only a flag) if configured, otherwise download.opensuse.org.
def test_packages_base_url(path)
  "http://#{($mirror && $build_sources) || 'download.opensuse.org'}/repositories/systemsmanagement:/Uyuni:/Test-Packages:/#{path}"
end

# Downloads the given hrefs (relative to base_url) into dir on the server, in a single command.
def download_hrefs(server, base_url, dir, hrefs)
  list = hrefs.map { |href| "'#{href}'" }.join(' ')
  server.run("cd #{dir} && printf '%s\\n' #{list} | xargs -P4 -I{} sh -c 'mkdir -p $(dirname {}) && curl -sLf --retry 3 #{base_url}/{} -o {}'", timeout: 1800)
end

# Downloads all RPM packages and repodata from base_url into dest on the server.
# Everything lands in a temporary directory that is moved to dest only when complete,
# so an interrupted run never leaves a partial repository behind.
def mirror_repo_locally(server, base_url, dest)
  _out, rc = server.run("test -f #{dest}/repodata/repomd.xml", check_errors: false)
  return if rc.zero?

  tmp = "#{dest}.tmp"
  server.run("rm -rf #{tmp} && mkdir -p #{tmp}/repodata")
  download_hrefs(server, base_url, tmp, ['repodata/repomd.xml'])
  repomd_xml, = server.run("cat #{tmp}/repodata/repomd.xml")
  download_hrefs(server, base_url, tmp, repomd_xml.scan(/href="([^"]+)"/).flatten)
  primary_href = repomd_xml.match(/href="(repodata\/[^"]*primary[^"]*\.xml\.gz)"/)[1]
  rpm_hrefs, = server.run("gzip -dc #{tmp}/#{primary_href} | grep -o 'href=\"[^\"]*\\.rpm\"' | sed 's/href=\"//;s/\"//'")
  download_hrefs(server, base_url, tmp, rpm_hrefs.split("\n"))
  server.run("rm -rf #{dest} && mv #{tmp} #{dest}")
end

# Mirrors the RPM test repository and points AnotherRepo at it.
def mirror_rpm_test_packages
  server = get_target('server')
  mirror_repo_locally(server, test_packages_base_url('Updates/rpm'), '/srv/www/htdocs/pub/TestRepoRpmUpdates')
  # -T: fail instead of nesting the link when AnotherRepo is a real directory
  server.run('ln -sfnT /srv/www/htdocs/pub/TestRepoRpmUpdates /srv/www/htdocs/pub/AnotherRepo')
end

Given(/^I mirror the RPM test packages locally$/) do
  mirror_rpm_test_packages
end

Given(/^I mirror the AppStream test packages locally$/) do
  mirror_repo_locally(get_target('server'), test_packages_base_url('Appstream/rhlike'), '/srv/www/htdocs/pub/TestRepoAppStream')
end

DEB_TEST_REPO_DIR = '/srv/www/htdocs/pub/TestRepoDebUpdates'.freeze

# Lists the package files (relative paths) of the flat Debian repository in dir on the server.
def deb_repo_package_files(server, dir)
  files, = server.run("sed -n 's/^Filename: //p' #{dir}/Packages | sed 's#^\\./##'")
  files.split("\n")
end

# Downloads all Debian packages and index files from base_url into dest on the server.
# Same approach as mirror_repo_locally, for a flat Debian repository: the package list comes from Packages.
def mirror_deb_repo_locally(server, base_url, dest)
  _out, rc = server.run("test -f #{dest}/Packages", check_errors: false)
  return if rc.zero?

  tmp = "#{dest}.tmp"
  server.run("rm -rf #{tmp} && mkdir -p #{tmp}")
  download_hrefs(server, base_url, tmp, %w[Release Release.gpg Release.key Packages Packages.gz])
  download_hrefs(server, base_url, tmp, deb_repo_package_files(server, tmp))
  server.run("rm -rf #{dest} && mv #{tmp} #{dest}")
end

# On podman, sumaform puts the Debian test repository on the server; on RKE2 the testsuite installs the server, so it must do it.
Given(/^I mirror the Debian test packages locally$/) do
  mirror_deb_repo_locally(get_target('server'), test_packages_base_url('Updates/deb'), DEB_TEST_REPO_DIR)
end

# Fails early if the Debian test repository is missing or empty:
# a reposync against it would otherwise report "Sync completed" with 0 packages.
Then(/^the Debian test packages should be available on the server$/) do
  server = get_target('server')
  server.run('curl -sf -o /dev/null http://localhost/pub/TestRepoDebUpdates/Release')
  files = deb_repo_package_files(server, DEB_TEST_REPO_DIR)
  raise ScriptError, "No package listed in #{DEB_TEST_REPO_DIR}/Packages" if files.empty?

  list = files.map { |file| "'#{file}'" }.join(' ')
  missing, = server.run("cd #{DEB_TEST_REPO_DIR} && for f in #{list}; do test -f \"$f\" || echo \"$f\"; done")
  raise ScriptError, "Missing Debian test packages in #{DEB_TEST_REPO_DIR}: #{missing.split.join(', ')}" unless missing.strip.empty?
end

Then(/^it should be possible to use the HTTP proxy$/) do
  url = 'https://www.suse.com'
  # Proxy Password: P4$$w/ord With%and&
  # we must escape it before passing it to curl
  proxy = "suma3:P4$$w%2Ford%20With%and&@#{$server_http_proxy}"
  get_target('server').run("curl --insecure --proxy '#{proxy}' --proxy-anyauth --location '#{url}' --output /dev/null")
end

Then(/^it should be possible to use the custom download endpoint$/) do
  url = "#{$custom_download_endpoint}/rhn/manager/download/fake-rpm-suse-channel/repodata/repomd.xml"
  get_target('server').run("curl --ipv4 --location #{url} --output /dev/null")
end

Then(/^it should be possible to reach the build sources$/) do
  example_product =
    if product == 'Uyuni'
      'distribution/leap-micro/5.5/product/repo/Leap-Micro-5.5-x86_64-Media1/media.1/products'
    else
      'ibs/SUSE/Products/SLE-Product-SLES/15-SP6/x86_64/product/media.1/products'
    end
  get_target('server').run("curl --insecure --location http://#{$build_sources}/#{example_product} --output /dev/null")
end

Then(/^it should be possible to reach the Docker profiles$/) do
  git_profiles = ENV.fetch('GITPROFILES', nil)
  url = git_profiles.sub(/github\.com/, 'raw.githubusercontent.com')
                    .sub(/\.git#:/, '/master/')
                    .sub(/$/, '/Docker/Dockerfile')
  get_target('server').run("curl --insecure --location #{url} --output /dev/null")
end

Then(/^it should be possible to reach the authenticated registry$/) do
  unless $auth_registry.nil? || $auth_registry.empty?
    url = "https://#{$auth_registry}"
    get_target('server').run("curl --insecure --location #{url} --output /dev/null")
  end
end

Then(/^it should be possible to reach the not authenticated registry$/) do
  unless $no_auth_registry.nil? || $no_auth_registry.empty?
    url = "https://#{$no_auth_registry}"
    get_target('server').run("curl --insecure --location #{url} --output /dev/null")
  end
end

# Channels
When(/^I prepare a channel clone for strict mode testing$/) do
  mirror_rpm_test_packages
  get_target('server').run('cp -r /srv/www/htdocs/pub/TestRepoRpmUpdates /srv/www/htdocs/pub/TestRepoRpmUpdates_STRICT_TEST')
  get_target('server').run('rm -rf /srv/www/htdocs/pub/TestRepoRpmUpdates_STRICT_TEST/repodata')
  %w[i586 src x86_64].each do |folder|
    get_target('server').run("rm -f /srv/www/htdocs/pub/TestRepoRpmUpdates_STRICT_TEST/#{folder}/rute-dummy-2.0-1.2.*.rpm")
  end
  get_target('server').run('createrepo_c /srv/www/htdocs/pub/TestRepoRpmUpdates_STRICT_TEST')
  get_target('server').run('gzip -dc /srv/www/htdocs/pub/TestRepoRpmUpdates/repodata/*-updateinfo.xml.gz > /tmp/updateinfo.xml')
  get_target('server').run('modifyrepo_c --verbose --mdtype updateinfo /tmp/updateinfo.xml /srv/www/htdocs/pub/TestRepoRpmUpdates_STRICT_TEST/repodata')
end

Given(/^I am logged into the API$/) do
  server_node = get_target('server')
  api_url = "https://#{server_node.public_ip}/rhn/manager/api/auth/login"
  response = get_target('server').run("curl -H 'Content-Type: application/json' -d '{'login': 'admin', 'password': 'admin'}' -i #{api_url}")
  raise 'Failed to login to the API' unless response.code == 200
end

When(/^I store the amount of packages in channel "([^"]*)"$/) do |channel_label|
  add_context('channels', $api_test.channel.list_all_channels)
  if get_context('channels').key?(channel_label)
    add_context('package_amount', get_context('channels')[channel_label]['packages'])
    puts "Package amount for 'test-strict': #{get_context('package_amount')}"
  else
    puts "#{channel_label} channel not found."
  end
end

Then(/^The amount of packages in channel "([^"]*)" should be the same as before$/) do |channel_label|
  add_context('channels', $api_test.channel.list_all_channels)
  raise 'Package counts do not match' if get_context('channels').key?(channel_label) && (get_context('package_amount') != get_context('channels')[channel_label]['packages'])
end

Then(/^the channel "([^"]*)" should not be empty$/) do |channel_label|
  channels = $api_test.channel.list_all_channels
  raise ScriptError, "Channel #{channel_label} does not exist" unless channels.key?(channel_label)

  packages = channels[channel_label]['packages'].to_i
  raise ScriptError, "Channel #{channel_label} is empty, its synchronization stored no package" if packages.zero?

  log "Channel #{channel_label} contains #{packages} packages"
end

Then(/^The amount of packages in channel "([^"]*)" should be fewer than before$/) do |channel_label|
  add_context('channels', $api_test.channel.list_all_channels)
  raise 'Package count is not fewer than before' if get_context('channels').key?(channel_label) && get_context('channels')[channel_label]['packages'] >= get_context('package_amount')
end

When(/^I delete these channels with spacewalk-remove-channel:$/) do |table|
  channels_cmd = 'spacewalk-remove-channel --username admin --password admin'
  table.raw.each { |x| channels_cmd = "#{channels_cmd} -c #{x[0]}" }
  $command_output, _return_code = get_target('server').run(channels_cmd, check_errors: false)
end

When(/^I list channels with spacewalk-remove-channel$/) do
  $command_output, return_code = get_target('server').run('spacewalk-remove-channel -l')
  raise SystemCallError, 'Unable to run spacewalk-remove-channel -l command on server' unless return_code.zero?
end

When(/^I add "([^"]*)" channel$/) do |channel|
  get_target('server').run("echo -e \"admin\nadmin\n\" | mgr-sync add channel #{channel}", buffer_size: 1_000_000)
end

When(/^I use spacewalk-common-channel to add channel "([^"]*)" with arch "([^"]*)"$/) do |child_channel, arch|
  command = "spacewalk-common-channels -u admin -p admin -a #{arch} #{child_channel}"
  $command_output, _code = get_target('server').run(command)
  if product_version_full == 'uyuni-main' && bypass_channel_repo_if_needed("#{child_channel}-#{arch}")
    # The URL of the repo has been bypassed. We must kill running reposync and trigger it again
    channel_label = "#{child_channel}-#{arch}"
    kill_reposync_for_channel(channel_label)
    get_target('server').run("spacecmd -u admin -p admin softwarechannel_syncrepos #{channel_label}", check_errors: false, verbose: true)
  end
end

When(/^I use spacewalk-common-channel to add all "([^"]*)" channels with arch "([^"]*)"$/) do |channel, architecture|
  channels_to_synchronize = CHANNEL_TO_SYNC_BY_OS_PRODUCT_VERSION.dig(product, channel).clone ||
                            CHANNEL_TO_SYNC_BY_OS_PRODUCT_VERSION.dig(product, "#{channel}-#{architecture}").clone
  channels_to_synchronize = filter_channels(channels_to_synchronize, ['beta']) unless $beta_enabled
  raise ScriptError, "Synchronization error, channel #{channel} or #{channel}-#{architecture} in #{product} product not found" if channels_to_synchronize.nil? || channels_to_synchronize.empty?

  channels_to_synchronize.each do |os_product_version_channel|
    command = "spacewalk-common-channels -u admin -p admin -a #{architecture} #{os_product_version_channel.gsub("-#{architecture}", '')}"
    get_target('server').run(command, verbose: true)
    log "Channel #{os_product_version_channel} added"
    next unless product_version_full == 'uyuni-main' && bypass_channel_repo_if_needed(os_product_version_channel)
    # The URL of the repo has been bypassed. We must kill running reposync and trigger it again
    kill_reposync_for_channel(os_product_version_channel)
    get_target('server').run("spacecmd -u admin -p admin softwarechannel_syncrepos #{os_product_version_channel}", check_errors: false, verbose: true)
  end
end

When(/^I use spacewalk-repo-sync to sync channel "([^"]*)"$/) do |channel|
  $command_output, _code = get_target('server').run("spacewalk-repo-sync -c #{channel}", check_errors: false, verbose: true)
end

When(/^I use spacewalk-repo-sync to sync channel "([^"]*)" including "([^"]*)" packages?$/) do |channel, packages|
  $command_output = sync_channel_including_packages(channel, packages.split)
end

When(/^I use spacewalk-repo-sync to sync channel "([^"]*)" including only client tools dependencies$/) do |channel|
  $command_output = sync_channel_including_packages(channel, CLIENT_TOOLS_DEPENDENCIES_BY_BASE_CHANNEL[channel])
end

Then(/^I should get "([^"]*)"$/) do |value|
  raise ScriptError, "'#{value}' not found in output '#{$command_output}'" unless $command_output.include? value
end

Then(/^I shouldn't get "([^"]*)"$/) do |value|
  raise ScriptError, "'#{value}' found in output '#{$command_output}'" if $command_output.include? value
end

# Packages

Then(/^"([^"]*)" should be installed on "([^"]*)"$/) do |package, host|
  node = get_target(host)
  node.run("rpm -q #{package}")
end

Then(/^Deb package "([^"]*)" with version "([^"]*)" should be installed on "([^"]*)"$/) do |package, version, host|
  node = get_target(host)
  node.run("test $(dpkg-query -W -f='${Version}' #{package}) = \"#{version}\"")
end

Then(/^"([^"]*)" should not be installed on "([^"]*)"$/) do |package, host|
  node = get_target(host)
  node.run("rpm -q #{package}; test $? -ne 0")
end

When(/^I wait for "([^"]*)" to be (uninstalled|installed) on "([^"]*)"$/) do |package, status, host|
  package.gsub! 'suma', 'uyuni' if package.include?('suma') && product == 'Uyuni'
  node = get_target(host)
  if deb_host?(host)
    pkg_version = package.split('-')[-1]
    pkg_name = package.delete_suffix("-#{pkg_version}")
    pkg_version_regexp = pkg_version.gsub('.', '\\.')
    if status == 'installed'
      node.run_until_ok("dpkg -l | grep -E '^ii +#{pkg_name} +#{pkg_version_regexp} +'")
    else
      node.run_until_fail("dpkg -l | grep -E '^ii +#{pkg_name} +#{pkg_version_regexp} +'")
    end
    node.wait_while_process_running('apt-get')
  else
    node.wait_while_process_running('zypper')
    if status == 'installed'
      node.run_until_ok("rpm -q #{package}")
    else
      node.run_until_fail("rpm -q #{package}")
    end
  end
end

When(/^I query latest Salt changes on "(.*?)"$/) do |host|
  node = get_target(host)
  salt = $use_salt_bundle ? 'venv-salt-minion' : 'salt'
  salt = 'salt' if host == 'server'
  result, _return_code = node.run("LANG=en_US.UTF-8 rpm -q --changelog #{salt}")
  result.split("\n")[0, 15].each do |line|
    line.force_encoding('UTF-8')
    log line
  end
end

When(/^I query latest Salt changes on Debian-like system "(.*?)"$/) do |host|
  node = get_target(host)
  salt =
    if $use_salt_bundle
      'venv-salt-minion'
    else
      'salt'
    end
  changelog_file = $use_salt_bundle ? 'changelog.gz' : 'changelog.Debian.gz'
  result, _return_code = node.run("zcat /usr/share/doc/#{salt}/#{changelog_file}")
  result.split("\n")[0, 15].each do |line|
    line.force_encoding('UTF-8')
    log line
  end
end

When(/^vendor change should be enabled for [^"]* on "([^"]*)"$/) do |host|
  node = get_target(host)
  pattern = '--allow-vendor-change'
  current_log = '/var/log/zypper.log'
  current_time = Time.now.localtime
  rotated_log = "#{current_log}-#{current_time.strftime('%Y%m%d')}.xz"
  day_after = (current_time.to_date + 1).strftime('%Y%m%d')
  next_day_rotated_log = "#{current_log}-#{day_after}.xz"
  begin
    _, return_code = node.run("xzdec #{next_day_rotated_log} | grep -- #{pattern}")
  rescue ScriptError
    _, return_code = node.run("grep -- #{pattern} #{current_log} || xzdec #{rotated_log} | grep -- #{pattern}")
  end
  raise ScriptError, 'Vendor change option not found in logs' unless return_code.zero?
end

When(/^I (start|stop|restart|reload|enable|disable) the "([^"]*)" container$/) do |action, service|
  node = get_target('server')
  node.run_local("systemctl #{action} #{service}.service", check_errors: true, verbose: true)
end

When(/^I wait until "([^"]*)" container is active$/) do |service|
  node = get_target('server')
  cmd = "systemctl is-active #{service}"
  node.run_until_ok(cmd, runs_in_container: false)
end

When(/^I wait until "([^"]*)" service is active on "([^"]*)"$/) do |service, host|
  node = get_target(host)
  cmd = "systemctl is-active #{service}"
  node.run_until_ok(cmd)
end

When(/^I wait until "([^"]*)" service is inactive on "([^"]*)"$/) do |service, host|
  node = get_target(host)
  cmd = "systemctl is-active #{service}"
  node.run_until_fail(cmd)
end

When(/^I wait until "([^"]*)" exporter service is active on "([^"]*)"$/) do |service, host|
  node = get_target(host)
  # necessary since Debian-like OSes use different names for the services
  separator = deb_host?(host) ? '-' : '_'
  cmd = "systemctl is-active prometheus-#{service}#{separator}exporter"
  node.run_until_ok(cmd)
end

When(/^I execute mgr-sync "([^"]*)" with user "([^"]*)" and password "([^"]*)"$/) do |arg1, u, p|
  get_target('server').run("echo -e 'mgrsync.user = \"#{u}\"\nmgrsync.password = \"#{p}\"\n' > ~/.mgr-sync")
  $command_output, _code = get_target('server').run("echo -e '#{u}\n#{p}\n' | mgr-sync #{arg1}", check_errors: false, buffer_size: 1_000_000)
end

When(/^I execute mgr-sync "([^"]*)"$/) do |arg1|
  $command_output, _code = get_target('server').run("mgr-sync #{arg1}", buffer_size: 1_000_000)
end

When(/^I remove the mgr-sync cache file$/) do
  $command_output, _code = get_target('server').run('rm -f ~/.mgr-sync')
end

When(/^I refresh SCC$/) do
  refresh_scc
end

When(/^I execute mgr-sync refresh$/) do
  $command_output, _code = get_target('server').run('mgr-sync refresh', check_errors: false)
end

# This function kills spacewalk-repo-sync processes for a particular OS product version.
# It waits for all the reposyncs in the allow-list to complete, and kills all others.
When(/^I kill running spacewalk-repo-sync for "([^"]*)"$/) do |os_product_version|
  next if CHANNEL_TO_SYNC_BY_OS_PRODUCT_VERSION.dig(product, os_product_version).nil?

  channels_to_kill = CHANNEL_TO_SYNC_BY_OS_PRODUCT_VERSION.dig(product, os_product_version).clone
  channels_to_kill = filter_channels(channels_to_kill, ['beta']) unless $beta_enabled
  log "Killing channels:\n#{channels_to_kill}"
  time_spent = 0
  checking_rate = 10
  repeat_until_timeout(timeout: 900, message: 'Some reposync processes were not killed properly', dont_raise: true) do
    # Kill a reposync process if it is running for a channel that is in the list to kill
    command_output, _code = get_target('server').run('ps axo pid,cmd | grep spacewalk-repo-sync | grep -v grep', check_errors: false)
    process = command_output.split("\n")[0]
    if process.nil?
      log "#{time_spent / 60} minutes waiting for '#{os_product_version}' remaining channels to start their repo-sync processes:\n#{channels_to_kill}" if ((time_spent += checking_rate) % 60).zero?
      sleep checking_rate
      next
    end
    channel = process.split[5].strip
    log "Repo-sync process for channel '#{channel}' running." if Time.now.sec % 5
    next unless CHANNEL_TO_SYNC_BY_OS_PRODUCT_VERSION[product][os_product_version].include? channel

    channels_to_kill.delete(channel)
    pid = process.split[0]
    get_target('server').run("kill #{pid}", check_errors: false)
    log "Reposync of channel #{channel} killed"

    # Remove from the list to kill those channels that are already synced
    channels_to_kill.each do |remaining_channel|
      if channel_sync_completed?(remaining_channel)
        log "Channel '#{remaining_channel}' is already synced, so there is no need to kill repo-sync process."
        channels_to_kill.delete(remaining_channel)
      end
    end
    break if channels_to_kill.empty?
  end
end

When(/^I kill running spacewalk-repo-sync for "([^"]*)" channel$/) do |channel|
  kill_reposync_for_channel(channel)
end

Then(/^the reposync logs should not report errors$/) do
  result, code = get_target('server').run('grep -i "ERROR:" /var/log/rhn/reposync/*.log', check_errors: false)
  raise ScriptError, "Errors during reposync:\n#{result}" if code.zero?
end

Then(/^the "([^"]*)" reposync logs should not report errors$/) do |list|
  logfiles = list.split(',')
  logfiles.each do |logs|
    _result, code = get_target('server').run("test -f /var/log/rhn/reposync/#{logs}.log", check_errors: false)
    if code.zero?
      result, code = get_target('server').run("grep -i 'ERROR:' /var/log/rhn/reposync/#{logs}.log", check_errors: false)
      raise ScriptError, "Errors during #{logs} reposync:\n#{result}" if code.zero?
    end
  end
end

Then(/^"([^"]*)" package should have been stored$/) do |pkg|
  get_target('server').run("find /var/spacewalk/packages -name #{pkg}", verbose: true)
end

Then(/^solver file for "([^"]*)" should reference "([^"]*)"$/) do |channel, pkg|
  repeat_until_timeout(timeout: 600, message: "Reference #{pkg} not found in file.") do
    _result, code = get_target('server').run("dumpsolv /var/cache/rhn/repodata/#{channel}/solv | grep #{pkg}", verbose: false, check_errors: false)
    break if code.zero?
  end
end

When(/^I wait until the channel "([^"]*)" has been synced(?: on (server|server2|server3|hub|peripheral1|peripheral2))?$/) do |channel, host|
  margin = channel.include?('custom_channel') || channel.include?('ptf') ? 0 : 900
  wait_for_channels([channel], "channel '#{channel}'", host: host || 'server', margin: margin)
end

When(/^I wait until all synchronized channels for "([^"]*)" have finished(?: on (server|server2|server3|hub|peripheral1|peripheral2))?$/) do |os_product_version, host|
  host ||= 'server'
  channels_to_sync = CHANNEL_TO_SYNC_BY_OS_PRODUCT_VERSION.dig(product, os_product_version)&.clone
  raise ScriptError, "Sync error: #{os_product_version} not found" if channels_to_sync.nil?

  channels_to_sync = filter_channels(channels_to_sync, ['beta']) unless $beta_enabled
  wait_for_channels(channels_to_sync, "product '#{os_product_version}'", host: host)
end

When(/^I wait until all synchronized channels have solved their dependencies(?: on (server|server2|server3|hub|peripheral1|peripheral2))?$/) do |host|
  host ||= 'server'
  add_context('channels_failed_without_solv_file', [])
  # The context is unset when the preceding sync step failed before registering any channel
  channels_to_wait_solv_file = (get_context('channels_to_wait_solv_file') || []).uniq
  accumulated_timeout = get_context('channels_timeout')
  checking_rate = 10

  if channels_to_wait_solv_file.empty?
    log 'No channels pending dependency solving, skipping wait'
    next
  end

  remaining_channels_timeout = calculate_remaining_channels_timeout(channels_to_wait_solv_file)
  optimized_timeout = [accumulated_timeout, remaining_channels_timeout].min

  log "Waiting for #{channels_to_wait_solv_file.count} channel(s) to solve dependencies (timeout: #{optimized_timeout}s)"

  begin
    start = Time.now
    deadline_elapsed = optimized_timeout
    repeat_until_timeout(timeout: optimized_timeout, message: 'Product not fully initialized') do
      prev_count = channels_to_wait_solv_file.count
      channels_to_wait_solv_file.reject! { |channel| channel_is_synced?(channel, host: host) }
      break if channels_to_wait_solv_file.empty?

      if channels_to_wait_solv_file.count < prev_count
        elapsed = Time.now - start
        recalc_timeout = calculate_remaining_channels_timeout(channels_to_wait_solv_file)
        deadline_elapsed = [deadline_elapsed, elapsed + recalc_timeout].min
      end

      if Time.now - start >= deadline_elapsed
        raise Timeout::Error,
              "Metadata generation timed out for: #{channels_to_wait_solv_file.join(', ')}"
      end

      sleep checking_rate
    end
  rescue StandardError => e
    log "These channels were not initialized: #{channels_to_wait_solv_file}. #{e.message}"
    add_context('channels_failed_without_solv_file', get_context('channels_failed_without_solv_file') + channels_to_wait_solv_file)
    # It might be that the MU repository is wrong, but on BV we want to continue in any case
    raise unless $build_validation
  end
end

Then(/^all channels have been synced without errors$/) do
  channels_failed_downloading = get_context('channels_failed_downloading') || []
  channels_failed_without_solv_file = get_context('channels_failed_without_solv_file') || []
  next if channels_failed_downloading.empty? && channels_failed_without_solv_file.empty?

  error_details = []
  error_details << "Download failed for: #{channels_failed_downloading.join(', ')}" if channels_failed_downloading.any?
  error_details << "Metadata generation failed for: #{channels_failed_without_solv_file.join(', ')}" if channels_failed_without_solv_file.any?

  raise ScriptError, "Synchronization encountered errors:\n* #{error_details.join("\n* ")}"
end

When(/^I execute mgr-bootstrap "([^"]*)"$/) do |arg1|
  $command_output, _code = get_target('server').run("mgr-bootstrap #{arg1}")
end

When(/^I fetch "([^"]*)" to "([^"]*)"$/) do |file, host|
  node = get_target(host)
  node.run("curl -s -O http://#{get_target('server').full_hostname}/#{file}")
end

When(/^I wait until file "([^"]*)" contains "([^"]*)" on server$/) do |file, content|
  repeat_until_timeout(message: "#{content} not found in file #{file}", report_result: true) do
    output, _code = get_target('server').run("grep #{content} #{file}", check_errors: false)
    break if output.match?(/#{content}/)

    sleep 2
    "\n-----\n#{output}\n-----\n"
  end
end

Then(/^file "([^"]*)" should contain "([^"]*)" on server$/) do |file, content|
  output, _code = get_target('server').run("grep -F '#{content}' #{file}", check_errors: false)
  raise ScriptError, "'#{content}' not found in file #{file}" if output !~ /#{content}/

  "\n-----\n#{output}\n-----\n"
end

Then(/^the tomcat logs should not contain errors$/) do
  output, _code = get_target('server').run('cat /var/log/tomcat/*')
  msgs = %w[ERROR NullPointer]
  msgs.each do |msg|
    raise ScriptError, "-#{msg}-  msg found on tomcat logs" if output.include? msg
  end
end

Then(/^the taskomatic logs should not contain errors$/) do
  output, _code = get_target('server').run('cat /var/log/rhn/rhn_taskomatic_daemon.log')
  msgs = %w[NullPointer]
  msgs.each do |msg|
    raise ScriptError, "-#{msg}-  msg found on taskomatic logs" if output.include? msg
  end
end

Then(/^OVAL vulnerability data should( not)? exist for the OS of "([^"]*)"$/) do |negated, host|
  cpe, count = oval_coverage(get_system_id(get_target(host)))
  raise ScriptError, "#{host} has no CPE in the server database, so no OVAL data can match it" if cpe.empty?
  raise ScriptError, "#{count} OVAL vulnerability rows on the server still match the CPE #{cpe} of #{host}" if negated && count.positive?
  raise ScriptError, "No OVAL vulnerability data on the server matches the CPE #{cpe} of #{host}" if !negated && count.zero?
end

# The table has one row per OVAL definition, with the columns "CVE", "package" and "fixed version": the CVE affects every
# installed version of the package older than the fixed version.
# The CVE audit only treats a CVE as known to OVAL while the server stores a vulnerability row for it.
Then(/^the OVAL data of the server should declare "([^"]*)"$/) do |cve|
  query = 'SELECT c.name, count(*) FROM suseOVALPlatformVulnerable v JOIN rhncve c ON c.id = v.cve_id GROUP BY c.name'
  output, _code = get_target('server').run("echo \"#{query}\" | spacewalk-sql --select-mode -")
  log "CVEs of the OVAL data:\n#{output}"
  raise ScriptError, "The OVAL data of the server has no vulnerability row for #{cve}:\n#{output}" unless output.match?(/^\s*#{Regexp.escape(cve)}\s*\|/)
end

When(/^I point the OVAL sources of the server to a fixture for the OS of "([^"]*)" declaring:$/) do |host, table|
  oval_use_fixture(table.hashes, host)
end

When(/^I (enable|disable) the use of OVAL data by the CVE audit$/) do |action|
  oval_set_metadata_audit(action == 'enable')
end

# Removes the CPE the way a system registered before the CPE collection has none. The "Update Packages List" action
# collects it again.
When(/^I remove the CPE of "([^"]*)" from the server database$/) do |host|
  oval_remove_cpe(get_system_id(get_target(host)))
end

Then(/^the CPE of "([^"]*)" should( not)? be set in the server database$/) do |host, negated|
  cpe, _count = oval_coverage(get_system_id(get_target(host)))
  raise ScriptError, "#{host} has the CPE '#{cpe}' in the server database" if negated && !cpe.empty?
  raise ScriptError, "#{host} has no CPE in the server database" if !negated && cpe.empty?
end

When(/^I clear the OVAL sources of the server$/) do
  oval_write_sources
end

When(/^I restore the OVAL sources of the server$/) do
  oval_restore_sources
end

# The product never deletes OVAL platforms: without this, the minion stays "covered by OVAL" for later features
When(/^I delete the OVAL platforms of the server that have no vulnerability data$/) do
  oval_delete_platforms_without_data
end

Then(/^the logs messages should not contain SELinux denials$/) do
  server = get_target('server')
  # Without a terminal, ausearch reads stdin instead of the audit logs and never returns: --input-logs forces the logs.
  # Query ausearch alone, as the exit code of a pipe into audit2why is always 0, even without matches
  _output, error, code = server.run('ausearch --input-logs -m AVC,USER_AVC', runs_in_container: false, check_errors: false, separated_results: true)
  next if code == 1 && error.strip == '<no matches>'
  raise ScriptError, "SELinux audit query failed on server host (status #{code}):\n#{error}" unless code.zero?

  explanation, _code = server.run('ausearch --input-logs -m AVC,USER_AVC | audit2why', runs_in_container: false, check_errors: false)
  raise ScriptError, "SELinux errors on server host:\n#{explanation}"
end

Then(/^the log messages should not contain out of memory errors$/) do
  output, code = get_target('server').run('grep -i "Out of memory: Killed process" /var/log/messages', check_errors: false)
  raise ScriptError, "Out of memory errors in /var/log/messages:\n#{output}" if code.zero?
end

Then(/^the server log should not contain "([^"]*)" errors$/) do |component|
  log_file = '/var/log/rhn/rhn_web_ui.log'
  output, _code = get_target('server').run("cat #{log_file}")

  records = []
  output.each_line do |line|
    if records.empty? || line.match?(/\A\d{4}-\d{2}-\d{2}[ T]\d{2}:\d{2}:\d{2}/)
      records << line
    else
      records.last << line
    end
  end

  errors =
    records.select do |record|
      # While the database container stops and restarts, the salt-event-notification-poller thread in the server container
      # is interrupted mid-query or while waiting on the JDBC connection pool, and new connections fail
      # while the "db" host is unresolvable
      # The SQL Error WARN line that precedes it and the event thread failing on its closed session are part of the same restart
      is_transient_db_restart = record.include?('An SQLException was provoked by the following failure: java.lang.InterruptedException') ||
                                record.include?('SqlExceptionHelper - SQL Error: 0, SQLState: null') ||
                                (record.include?('[salt-event-thread-') && record.include?('Session/EntityManager is closed')) ||
                                (record.include?('Connections could not be acquired from the underlying database') && record.include?('UnknownHostException: db'))

      !is_transient_db_restart &&
        record.match?(/exception/i) &&
        record.match?(/#{Regexp.escape(component)}/i)
    end

  unless errors.empty?
    details = errors.take(5)
    details << "... and #{errors.size - details.size} more" if errors.size > details.size
    raise ScriptError, "#{errors.size} error(s) related to \"#{component}\" found in #{log_file}!\n#{details.join("\n")}"
  end
end

When(/^I restart the spacewalk service$/) do
  get_target('server').run('spacewalk-service restart')
end

When(/^I shutdown the spacewalk service$/) do
  get_target('server').run('spacewalk-service stop')
end

When(/^I execute spacewalk-debug on the server$/) do
  get_target('server').run('spacewalk-debug')
  success = file_extract(get_target('server'), '/tmp/spacewalk-debug.tar.bz2', 'spacewalk-debug.tar.bz2')
  raise ScriptError, 'Download debug file failed' unless success
end

When(/^I extract the log files from all our active nodes$/) do
  # Only the declared hosts, one alias per machine (e.g. hub is server, peripheral1 is server2)
  hosts = ENV_VAR_BY_HOST.keys - %w[localhost salt_migration_minion]
  hosts = hosts.select { |host| ENV.key?(ENV_VAR_BY_HOST[host]) }.uniq { |host| ENV.fetch(ENV_VAR_BY_HOST[host]) }
  hosts.each do |host|
    node = get_target(host)
    $stdout.puts "Host: #{host}"
    $stdout.puts "Node: #{node.full_hostname}"
    extract_logs_from_node(node, host)
  rescue StandardError, ScriptError => e
    $stdout.puts "⚠️ WARN: Skipping log extraction for host #{host}: #{e.message}"
  end
end

Then(/^the susemanager repo file should exist on the "([^"]*)"$/) do |host|
  step %(file "/etc/zypp/repos.d/susemanager:channels.repo" should exist on "#{host}")
end

Then(/^the repo file should contain the (custom|normal) download endpoint on the "([^"]*)"$/) do |type, target|
  node = get_target(target)
  base_url, _code = node.run('grep "baseurl" /etc/zypp/repos.d/susemanager\:channels.repo')
  base_url = base_url.strip.split('=')[1].delete '"'
  real_uri = URI.parse(base_url)
  log "Real protocol: #{real_uri.scheme}  host: #{real_uri.host}  port: #{real_uri.port}"
  normal_download_endpoint = "https://#{get_target('proxy').full_hostname}:443"
  expected_uri = URI.parse(type == 'custom' ? $custom_download_endpoint : normal_download_endpoint)
  log "Expected protocol: #{expected_uri.scheme}  host: #{expected_uri.host}  port: #{expected_uri.port}"
  raise ScriptError, 'Some parameters are not as expected' unless real_uri.scheme == expected_uri.scheme && real_uri.host == expected_uri.host && real_uri.port == expected_uri.port
end

When(/^I copy "([^"]*)" to "([^"]*)"$/) do |file, host|
  node = get_target(host)
  success = file_inject(node, file, File.basename(file))
  raise ScriptError, 'File injection failed' unless success
end

When(/^I copy "([^"]*)" file from "([^"]*)" to "([^"]*)"$/) do |file_path, from_host, to_host|
  from_node = get_target(from_host)
  to_node = get_target(to_host)
  success = file_extract(from_node, file_path, file_path)
  raise ScriptError, 'File extraction failed' unless success

  success = file_inject(to_node, file_path, file_path)
  raise ScriptError, 'File injection failed' unless success
end

Then(/^the PXE default profile should be enabled$/) do
  step 'I wait until file "/srv/tftpboot/pxelinux.cfg/default" contains "ONTIMEOUT pxe-default-profile" on server'
end

Then(/^the PXE default profile should be disabled$/) do
  step 'I wait until file "/srv/tftpboot/pxelinux.cfg/default" contains "ONTIMEOUT local" on server'
end

When(/^the server starts mocking an IPMI host$/) do
  server = get_target('server')
  if $is_rke2
    manifest = File.read(File.join(__dir__, '..', 'upload_files', 'fakeipmi.yaml'))
    server.run_local("kubectl apply -n uyuni -f - <<'MANIFEST_EOF'\n#{manifest}\nMANIFEST_EOF", verbose: true, check_errors: true)
    wait_for_deployment('server', 'fakeipmi', 'uyuni', 5)
  else
    server.run_local('podman run -d --rm --network uyuni -p [::]:623:623/udp -p [::]:9002:9002 --name fakeipmi ghcr.io/uyuni-project/uyuni/ci-fakeipmi:master', verbose: true, check_errors: true)
  end
end

When(/^the server stops mocking an IPMI host$/) do
  server = get_target('server')
  if $is_rke2
    server.run_local('kubectl delete -n uyuni deployment/fakeipmi service/fakeipmi --ignore-not-found')
  else
    server.run_local('podman kill fakeipmi')
  end
end

When(/^the controller starts mocking a Redfish host$/) do
  # We need the controller hostname to generate its SSL certificate
  hostname = `hostname -f`.strip

  if running_k3s? || running_rke2?
    # On kubernetes, the server has no clue about certificates
    crt_path, key_path, _ca_path = generate_certificate('controller', hostname)
    # generate_certificate leaves the files on the server host, so download them from there, not from a container
    server_fqdn = get_target('server').full_hostname
    scp_download_command(key_path, '/root/controller.key', server_fqdn, port: HOST_SSH_PORT)
    scp_download_command(crt_path, '/root/controller.crt', server_fqdn, port: HOST_SSH_PORT)
    # scp_download_command swallows connection errors, so check that the files arrived
    %w[/root/controller.key /root/controller.crt].each do |file|
      raise ScriptError, "Failed to download #{file} from the server host #{server_fqdn}" unless File.file?(file)
    end
  else
    get_target('server').run("mgr-ssl-tool --gen-server -d /root/ssl-build -p spacewalk --set-hostname #{hostname} --server-cert=controller.crt --server-key=controller.key")
    key_path, _err = get_target('server').run('ls /root/ssl-build/*/controller.key')
    crt_path, _err = get_target('server').run('ls /root/ssl-build/*/controller.crt')
    file_extract(get_target('server'), key_path.strip, '/root/controller.key')
    file_extract(get_target('server'), crt_path.strip, '/root/controller.crt')
  end

  data_dir = "#{File.dirname(__FILE__)}/../upload_files/Redfish-Mockup-Server/data/public-catfish"
  log_file = '/tmp/redfish_mockup_server.log'
  cmd = "/usr/bin/python3 #{File.dirname(__FILE__)}/../upload_files/Redfish-Mockup-Server/redfishMockupServer.py " \
        "-H #{hostname} -p 8443 " \
        "-S -D #{data_dir} " \
        '--ssl --cert /root/controller.crt --key /root/controller.key ' \
        "< /dev/null > #{log_file} 2>&1 &"
  `#{cmd}`
  begin
    repeat_until_timeout(timeout: 30, message: 'Redfish mock server did not start on port 8443') do
      result = `curl -sk --connect-timeout 2 --max-time 3 https://#{hostname}:8443/redfish/v1 2>/dev/null`
      break unless result.empty?
      sleep 1
    end
  rescue Timeout::Error
    raise ScriptError, "Redfish mock server did not start on port 8443:\n#{`tail -n 20 #{log_file} 2>&1`}"
  end
end

When(/^the controller stops mocking a Redfish host$/) do
  `pkill -e -f #{File.dirname(__FILE__)}/../upload_files/Redfish-Mockup-Server/redfishMockupServer.py`
end

When(/^I install a user-defined state for "([^"]*)" on the server$/) do |host|
  system_name = get_system_name(host)
  # copy state file to server
  file = 'user_defined_state.sls'
  source = "#{File.dirname(__FILE__)}/../upload_files/#{file}"
  dest = "/srv/salt/#{file}"
  success = file_inject(get_target('server'), source, dest)
  raise ScriptError, 'File injection failed' unless success

  # generate top file and copy it to server
  script = "base:\n" \
           "  '#{system_name}':\n" \
           "    - user_defined_state\n"
  temp_file = generate_temp_file('top.sls', script)
  success = file_inject(get_target('server'), temp_file.path, '/srv/salt/top.sls')
  temp_file.close
  temp_file.unlink
  raise ScriptError, 'File injection failed' unless success

  # make both files readeable by salt
  get_target('server').run('chgrp salt /srv/salt/*')
  get_target('server').run('chmod 644 /srv/salt/*')
end

When(/^I uninstall the user-defined state from the server$/) do
  get_target('server').run('rm /srv/salt/{user_defined_state.sls,top.sls}')
end

When(/^I uninstall the managed file from "([^"]*)"$/) do |host|
  node = get_target(host)
  node.run('rm /tmp/test_user_defined_state')
end

When(/^I set the default PXE menu entry to the (target profile|local boot) on the "([^"]*)"$/) do |entry, host|
  raise ScriptError, "This step doesn't support #{host}" unless %w[server proxy].include? host

  node = get_target(host)
  target = '/srv/tftpboot/pxelinux.cfg/default'
  case entry
  when 'local boot'
    script = '-e "s/^TIMEOUT .*/TIMEOUT 2/" -e "s/ONTIMEOUT .*/ONTIMEOUT local/"'
  when 'target profile'
    script = '-e "s/^TIMEOUT .*/TIMEOUT 2/" -e "s/ONTIMEOUT .*/ONTIMEOUT 15-sp7-cobbler:1:SUSETest/"'
  else
    log "Entry #{entry} not supported"
  end
  node.run("sed -i #{script} #{target}")
end

When(/^I clean the search index on the server$/) do
  output, _code = get_target('server').run('/usr/sbin/rhn-search cleanindex', check_errors: false)
  log 'Search reindex finished.' if output.include?('Index files have been deleted and database has been cleaned up, ready to reindex')
  raise ScriptError, 'The output includes an error log' if output.include?('ERROR')

  step 'I wait until rhn-search is responding'
end

When(/^I wait until rhn-search is responding$/) do
  step 'I wait until "rhn-search" service is active on "server"'
  repeat_until_timeout(timeout: 60, message: 'rhn-search is not responding properly.') do
    log "Search by hostname: #{get_target('sle_minion').hostname}"
    result = $api_test.system.search_by_name(get_target('sle_minion').hostname)
    log result
    break if get_target('sle_minion').full_hostname.include? result.first['name']
  rescue StandardError => e
    log "rhn-search still not responding.\nError message: #{e.message}"
    sleep 3
  end
end

When(/^I wait until mgr-sync refresh is finished$/) do
  # mgr-sync refresh is a slow operation, we don't use the default timeout
  cmd = 'spacecmd -u admin -p admin api sync.content.listProducts | grep SLES'
  repeat_until_timeout(timeout: 3600, message: '\'mgr-sync refresh\' did not finish') do
    # If the error code is different than 0 (grep matches) or 1 (no grep matches), the command failed.
    result, _code = get_target('server').run(cmd, successcodes: [0, 1], check_errors: true)
    break if result.include? 'SLES'

    sleep 5
  end
end

Then(/^I should see "(.*?)" in the output$/) do |arg1|
  raise ScriptError, "Command Output #{@command_output} don't include #{arg1}" unless @command_output.include? arg1
end

When(/^I (start|stop|restart|reload|enable|disable) the "([^"]*)" service on "([^"]*)"$/) do |action, service, host|
  node = get_target(host)
  node.run("systemctl #{action} #{service}", check_errors: true, verbose: true)
end

Then(/^service "([^"]*)" is enabled on "([^"]*)"$/) do |service, host|
  node = get_target(host)
  output, _code = node.run("systemctl is-enabled '#{service}'", check_errors: false)
  output = output.split(/\n+/)[-1]
  raise ScriptError, "Service #{service} not enabled" if output != 'enabled'
end

Then(/^service "([^"]*)" is active on "([^"]*)"$/) do |service, host|
  node = get_target(host)
  output, _code = node.run("systemctl is-active '#{service}'", check_errors: false)
  output = output.split(/\n+/)[-1]
  raise ScriptError, "Service #{service} not active" if output != 'active'
end

Then(/^socket "([^"]*)" is enabled on "([^"]*)"$/) do |service, host|
  node = get_target(host)
  output, _code = node.run("systemctl is-enabled '#{service}.socket'", check_errors: false)
  output = output.split(/\n+/)[-1]
  raise ScriptError, "Service #{service} not enabled" if output != 'enabled'
end

Then(/^socket "([^"]*)" is active on "([^"]*)"$/) do |service, host|
  node = get_target(host)
  output, _code = node.run("systemctl is-active '#{service}.socket'", check_errors: false)
  output = output.split(/\n+/)[-1]
  raise ScriptError, "Service #{service} not active" if output != 'active'
end

Then(/^files on container volumes should all have the proper SELinux label$/) do
  node = get_target('server')
  # Check SELinux is enabled
  sestatus, = node.run_local('sestatus | head -n 1', check_errors: false)
  raise ScriptError, "SELinux is NOT enabled on the server host." unless sestatus.include?('enabled')

  volume_path = '/var/lib/containers/storage/volumes/*/_data'
  expected_context = ':object_r:container_file_t:s0'
  # Get containers' labels
  output, = node.run_local("find #{volume_path} -exec ls -Zd {} +", check_errors: false)
  # Filter out files with the expected label
  invalid_files = output.split("\n").reject { |line| line.include?(expected_context) }
  # If any file with an unexpected label remains, log it and fail
  if invalid_files.any?
    log "Found files with incorrect SELinux labels:"
    invalid_files.each { |f| log "  #{f}" }
    raise ScriptError, "SELinux Label Validation Failed: #{invalid_files.size} files incorrectly labeled."
  end
end

When(/^I run "([^"]*)" on "([^"]*)"$/) do |cmd, host|
  node = get_target(host)
  node.run(cmd)
end

When(/^I install RKE2 on "([^"]*)"$/) do |host|
  node = get_target(host)
  node.run('set -o pipefail; curl -sfL https://get.rke2.io | sudo INSTALL_RKE2_VERSION=$RKE2_VERSION INSTALL_RKE2_METHOD=$RKE2_INSTALL_METHOD sh -')
end

When(/^I run "([^"]*)" on "([^"]*)" outside the container$/) do |cmd, host|
  node = get_target(host)
  node.run(cmd, runs_in_container: false)
end

When(/^I run "([^"]*)" on "([^"]*)" outside the container with logging$/) do |cmd, host|
  output, _code = get_target(host).run(cmd, runs_in_container: false)
  log "OUT: #{output}"
end

When(/^I run "([^"]*)" on "([^"]*)" with logging$/) do |cmd, host|
  node = get_target(host)
  output, _code = node.run(cmd)
  log "OUT: #{output}"
end

When(/^I run "([^"]*)" on "([^"]*)" without error control$/) do |cmd, host|
  node = get_target(host)
  _out, $fail_code = node.run(cmd, check_errors: false)
end

Then(/^the command should fail$/) do
  raise ScriptError, 'Previous command must fail, but has NOT failed!' if $fail_code.zero?
end

When(/^I wait until file "([^"]*)" exists on "([^"]*)"$/) do |file, host|
  step %(I wait at most #{DEFAULT_TIMEOUT} seconds until file "#{file}" exists on "#{host}")
end

When(/^I wait at most (\d+) seconds until file "([^"]*)" exists on "([^"]*)"$/) do |seconds, file, host|
  node = get_target(host)
  repeat_until_timeout(timeout: seconds.to_i) do
    break if file_exists?(node, file)

    sleep(1)
  end
end

When(/^I create a symlink between "([^"]*)" and "([^"]*)" on "([^"]*)"(?: with parameters "([^"]*)")?$/) do |first_file, second_file, host, entry_parameter|
  node = get_target(host)
  node.run("ln #{entry_parameter} #{first_file} #{second_file}")
end

When(/^I wait until file "(.*)" exists on server$/) do |file|
  repeat_until_timeout do
    break if file_exists?(get_target('server'), file)

    sleep(1)
  end
end

Then(/^I wait and check that "([^"]*)" has rebooted$/) do |host|
  reboot_timeout = 800
  system_name = get_system_name(host)
  check_shutdown(system_name, reboot_timeout)
  check_restart(system_name, get_target(host), reboot_timeout)
end

When(/^I call spacewalk-repo-sync for channel "(.*?)" with a custom url "(.*?)"$/) do |arg1, arg2|
  # Notice that we are calling it until ok because we might collide with other running process of spacewalk-repo-sync,
  # and it can only run one process at a time.
  @command_output, _code = get_target('server').run_until_ok("spacewalk-repo-sync -c #{arg1} -u #{arg2}")
end

When(/^I call spacewalk-repo-sync to sync the channel "(.*?)"$/) do |channel|
  @command_output, _code = get_target('server').run_until_ok("spacewalk-repo-sync -c #{channel}")
end

When(/^I call spacewalk-repo-sync to sync the parent channel "(.*?)"$/) do |channel|
  @command_output, _code = get_target('server').run_until_ok("spacewalk-repo-sync -p #{channel}")
end

When(/^I get "(.*?)" file details for channel "(.*?)" via spacecmd$/) do |arg1, arg2|
  @command_output, _code = get_target('server').run("spacecmd -u admin -p admin -q -- configchannel_filedetails #{arg2} '#{arg1}'", check_errors: false)
end

# Repositories and packages management
When(/^I migrate the non-SUMA repositories on "([^"]*)"$/) do |host|
  node = get_target(host)
  salt_call = $use_salt_bundle ? 'venv-salt-call' : 'salt-call'
  # use sumaform states to migrate to latest SP the system repositories:
  node.run("#{salt_call} --local --file-root /root/salt/ state.apply repos")
  # disable again the non-SUMA repositories:
  node.run('for repo in $(zypper lr | awk \'NR>7 && !/susemanager:/ {print $3}\'); do zypper mr -d $repo; done')
  # node.run('salt-call state.apply channels.disablelocalrepos') does not work
end

When(/^I (enable|disable) Debian-like "([^"]*)" repository on "([^"]*)"$/) do |action, repo, host|
  node = get_target(host)

  # add-apt-repository does not work with new deb822 format
  file = 'edit-deb822.awk'
  source = "#{File.dirname(__FILE__)}/../upload_files/#{file}"
  dest = "/tmp/#{file}"
  success = file_inject(node, source, dest)
  raise ScriptError, 'File injection failed' unless success

  # edit ubuntu.sources with downloaded utility
  sources = '/etc/apt/sources.list.d/ubuntu.sources'
  tmp = '/tmp/ubuntu.sources'
  node.run("awk -f #{dest} -v action=#{action} -v distro=$(lsb_release -sc) -v repo=#{repo} #{sources} > #{tmp} && mv #{tmp} #{sources}")
end

When(/^I add repository "([^"]*)" with url "([^"]*)" on "([^"]*)"((?: without error control)?)$/) do |repo, url, host, error_control|
  node = get_target(host)
  os_family = node.os_family
  cmd = ''
  # Pending to be added: cases for rhlike and a deblike minions
  case os_family
  when /^opensuse/, /^sles/, /^suse/
    cmd = "zypper addrepo #{url} #{repo}"
  end
  node.run(cmd, verbose: true, check_errors: error_control.empty?)
end

When(/^I remove repository "([^"]*)" on "([^"]*)"((?: without error control)?)$/) do |repo, host, error_control|
  node = get_target(host)
  os_family = node.os_family
  cmd = ''
  # Pending to be added: cases for rhlike and a deblike minions
  case os_family
  when /^opensuse/, /^sles/, /^suse/
    cmd = "zypper removerepo #{repo}"
  end
  node.run(cmd, verbose: true, check_errors: error_control.empty?)
end

When(/^I (enable|disable) (the repositories|repository) "([^"]*)" on this "([^"]*)"((?: without error control)?)$/) do |action, _optional, repos, host, error_control|
  node = get_target(host)
  os_family = node.os_family
  cmd = ''
  case os_family
  when /^opensuse/, /^sles/, /^suse/
    mand_repos = ''
    repos.split.map do |repo|
      mand_repos = "#{mand_repos} #{repo}"
    end
    cmd = "zypper mr --#{action} #{mand_repos}" unless mand_repos.empty?
  when /^centos/, /^rocky/
    repos.split.each do |repo|
      cmd = "#{cmd} && " unless cmd.empty?
      cmd =
        if action == 'enable'
          "#{cmd}grep -q '^\\[#{repo}\\]' /etc/yum.repos.d/*.repo && sed -i '/^\\[#{repo}\\]/,/^\\[/ s/enabled=.*/enabled=1/g' /etc/yum.repos.d/*.repo"
        else
          "#{cmd}grep -q '^\\[#{repo}\\]' /etc/yum.repos.d/*.repo && sed -i '/^\\[#{repo}\\]/,/^\\[/ s/enabled=.*/enabled=0/g' /etc/yum.repos.d/*.repo"
        end
    end
  when /^ubuntu/, /^debian/
    repos.split.each do |repo|
      cmd = "#{cmd} && " unless cmd.empty?
      cmd =
        if action == 'enable'
          "#{cmd}sed -i '/^#\\s*deb.*/ s/^#\\s*deb /deb /' /etc/apt/sources.list.d/#{repo}.list"
        else
          "#{cmd}sed -i '/^deb.*/ s/^deb /# deb /' /etc/apt/sources.list.d/#{repo}.list"
        end
    end
  end
  node.run(cmd, verbose: true, check_errors: error_control.empty?)
end

# Recent reposync reads SYNC_SOURCE_PACKAGES from the rhnConfiguration table
When(/^I (enable|disable) source package syncing$/) do |action|
  value = action == 'enable' ? '1' : '0'
  set_db_config_value(get_target('server'), 'SYNC_SOURCE_PACKAGES', value)
end

When(/^I install pattern "([^"]*)" on this "([^"]*)"$/) do |pattern, host|
  pattern.gsub! 'suma', 'uyuni' if pattern.include?('suma') && product == 'Uyuni'
  node = get_target(host)
  node.run('zypper ref')
  cmd = "zypper --non-interactive install -t pattern #{pattern}"
  node.run(cmd, successcodes: [0, 100, 101, 102, 103, 106])
end

When(/^I remove pattern "([^"]*)" from this "([^"]*)"$/) do |pattern, host|
  pattern.gsub! 'suma', 'uyuni' if pattern.include?('suma') && product == 'Uyuni'
  node = get_target(host)
  node.run('zypper ref')
  cmd = "zypper --non-interactive remove -t pattern #{pattern}"
  node.run(cmd, successcodes: [0, 100, 101, 102, 103, 104, 106])
end

When(/^I (install|remove) OpenSCAP dependencies (on|from) "([^"]*)"$/) do |action, where, host|
  node = get_target(host)
  os_family = node.os_family
  case os_family
  when /^opensuse/, /^sles/
    pkgs = 'openscap-utils openscap-content scap-security-guide'
  when /^centos/, /^rocky/
    pkgs = 'openscap-utils scap-security-guide-redhat'
  when /^ubuntu/
    pkgs = 'openscap-utils openscap-scanner openscap-common ssg-debderived'
  else
    raise ScriptError, "The node #{node.hostname} has not a supported OS Family (#{os_family})"
  end
  step %(I #{action} packages "#{pkgs}" #{where} this "#{host}")
end

When(/^I install packages? "([^"]*)" on this "([^"]*)"((?: without error control)?)$/) do |package, host, error_control|
  node = get_target(host)
  if rh_host?(host)
    cmd = "yum -y install #{package}"
    successcodes = [0]
    not_found_msg = 'No package'
  elsif deb_host?(host)
    cmd = "apt-get --assume-yes install #{package}"
    successcodes = [0]
    not_found_msg = 'Unable to locate package'
  elsif transactional_system?(host)
    cmd = "transactional-update pkg install -y #{package}"
    successcodes = [0, 100, 101, 102, 103, 106]
    not_found_msg = 'not found in package names'
  else
    cmd = "zypper --non-interactive install -y #{package}"
    successcodes = [0, 100, 101, 102, 103, 106]
    not_found_msg = 'not found in package names'
  end
  output, _code = node.run(cmd, check_errors: error_control.empty?, successcodes: successcodes)
  raise ScriptError, "A package was not found. Output:\n #{output}" if output.include? not_found_msg
end

When(/^I install old packages? "([^"]*)" on this "([^"]*)"((?: without error control)?)$/) do |package, host, error_control|
  node = get_target(host)
  if rh_host?(host)
    cmd = "yum -y downgrade #{package}"
    successcodes = [0]
    not_found_msg = 'No package'
  elsif deb_host?(host)
    cmd = "apt-get --assume-yes install #{package} --allow-downgrades"
    successcodes = [0]
    not_found_msg = 'Unable to locate package'
  else
    cmd = "zypper --non-interactive install --oldpackage -y #{package}"
    successcodes = [0, 100, 101, 102, 103, 106]
    not_found_msg = 'not found in package names'
  end
  output, _code = node.run(cmd, check_errors: error_control.empty?, successcodes: successcodes)
  raise ScriptError, "A package was not found. Output:\n #{output}" if output.include? not_found_msg
end

When(/^I remove packages? "([^"]*)" from this "([^"]*)"((?: without error control)?)$/) do |package, host, error_control|
  node = get_target(host)
  # Split the input string into an array to handle multiple packages
  package_list = package.split

  if rh_host?(host)
    cmd = "yum -y remove #{package}"
    successcodes = [0]
  elsif deb_host?(host)
    cmd = "dpkg --remove #{package}"
    successcodes = [0]
  elsif transactional_system?(host)
    # Pre-filter: transactional-update fails and rolls back the whole snapshot if a package isn't found (exit code 104).
    # By only passing installed packages, we ensure a 0 exit code and prevent automatic rollback of the transaction.
    check_cmd = "rpm -q --qf '%{NAME}\\n' #{package_list.join(' ')} 2>/dev/null"
    raw_output, = node.run(check_cmd, check_errors: false)
    # To avoid using | grep -v 'not installed' in command, use select to verify lane match the packages to remove
    packages_to_remove = raw_output.split("\n").select { |line| package_list.include?(line.strip) }
    if packages_to_remove.empty?
      puts "None of the packages (#{package}) are installed on #{host}. Skipping."
      next
    end
    # Use --continue to ensure we build upon the existing pending snapshot if one exists
    cmd = "transactional-update --continue pkg rm -y #{packages_to_remove.join(' ')}"
    successcodes = [0, 100, 101, 102, 103, 106]
  else
    cmd = "zypper --non-interactive remove -y #{package}"
    # Zypper is fine with 104 (package not found), but transactional-update is not
    successcodes = [0, 100, 101, 102, 103, 104, 106]
  end
  node.run(cmd, check_errors: error_control.empty?, successcodes: successcodes)
end

When(/I copy "([^"]*)" from "([^"]*)" to "([^"]*)" via scp in the path "([^"]*)"$/) do |file, origin, dest, dest_folder|
  node_origin = get_target(origin)
  node_dest = get_target(dest)
  dest_hostname = node_dest.full_hostname
  _command_output, return_code = node_origin.run("/usr/bin/scp -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null -r #{file} root@#{dest_hostname}:#{dest_folder}")
  raise StandardError, "File could not be sent from #{origin} to #{dest}" unless return_code.zero?
end

When(/I copy "([^"]*)" from "([^"]*)" outside the container to "([^"]*)" via scp in the path "([^"]*)"$/) do |file, origin, dest, dest_folder|
  node_origin = get_target(origin)
  node_dest = get_target(dest)
  dest_hostname = node_dest.full_hostname
  _command_output, return_code = node_origin.run("/usr/bin/scp -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null -r #{file} root@#{dest_hostname}:#{dest_folder}", runs_in_container: false)
  raise StandardError, "File could not be sent from #{origin} to #{dest}" unless return_code.zero?
end

When(/I copy the distribution inside the container on the server$/) do
  node = get_target('server')
  node.run('mgradm distro copy /tmp/tftpboot-installation/SLE-15-SP7-x86_64 SLE-15-SP7-TFTP', runs_in_container: false)
end

When(/I generate a supportconfig for the server$/) do
  node = get_target('server')
  node.run('mgradm support config', timeout: 600, runs_in_container: false)
  node.run('mv /root/scc_*.tar.gz /root/server-supportconfig.tar.gz', runs_in_container: false)
end

When(/I obtain and extract the supportconfig from the server$/) do
  supportconfig_path = '/root/server-supportconfig.tar.gz'
  test_runner_file = '/root/server-supportconfig.tar.gz'
  localhost = get_target('localhost')
  get_target('server').scp_download(supportconfig_path, test_runner_file)
  localhost.run('rm -rf /root/server-supportconfig')
  localhost.run('mkdir /root/server-supportconfig && tar xzvf /root/server-supportconfig.tar.gz -C /root/server-supportconfig')
  localhost.run('mv /root/server-supportconfig/scc_*/uyuni-server-container-*/ /root/server-supportconfig/uyuni-server-supportconfig')
  file_count, _code = localhost.run('ls /root/server-supportconfig/uyuni-server-supportconfig/ | wc -l', check_errors: false)
  raise 'Extracted supportconfig is empty or inaccessible' unless file_count.strip.to_i.positive?

  add_context(:supportconfig_path, '/root/server-supportconfig/uyuni-server-supportconfig')
end

When(/I remove the autoinstallation files from the server$/) do
  node = get_target('server')
  node.run('rm -r /tmp/tftpboot-installation', runs_in_container: false)
  node.run('rm -r /srv/www/distributions/SLE-15-SP7-TFTP')
end

When(/^I reset tftp defaults on the proxy$/) do
  get_target('proxy').run("echo 'TFTP_USER=\"tftp\"\nTFTP_OPTIONS=\"\"\nTFTP_DIRECTORY=\"/srv/tftpboot\"\n' > /etc/sysconfig/tftp")
end

When(/^I wait until the package "(.*?)" has been cached on this "(.*?)"$/) do |pkg_name, host|
  node = get_target(host)
  if suse_host?(host)
    cmd = "ls /var/cache/zypp/packages/susemanager:fake-rpm-suse-channel/getPackage/*/*/#{pkg_name}*.rpm"
  elsif deb_host?(host)
    cmd = "ls /var/cache/apt/archives/#{pkg_name}*.deb"
  end
  repeat_until_timeout(message: "Package #{pkg_name} was not cached") do
    _result, return_code = node.run(cmd, check_errors: false)
    break if return_code.zero?
  end
end

When(/^I create the bootstrap repository for "([^"]*)" on (?:the server|(server2|server3|hub|peripheral1|peripheral2))((?: without flushing)?)$/) do |host, target, without_flushing|
  target ||= 'server'
  # proxy, proxy2 and proxy3 share the 'proxy' channel entries; the proxy's base channel follows
  # the proxy's own OS, not the server's.
  host = host_transactional?(host) ? 'proxy' : 'proxy_nontransactional' if host.match?(/^proxy\d*$/)
  base_channel = BASE_CHANNEL_BY_CLIENT[product][BOOTSTRAP_CLIENT_BY_CLIENT.fetch(host, host)]
  channel = CHANNEL_LABEL_TO_SYNC_BY_BASE_CHANNEL[product][base_channel]
  parent_channel = PARENT_CHANNEL_LABEL_TO_SYNC_BY_BASE_CHANNEL[product][base_channel]
  get_target(target).wait_while_process_running('mgr-create-bootstrap-repo')

  log "base_channel: #{base_channel}"
  log "channel: #{channel}"
  log "parent_channel: #{parent_channel}"

  cmd =
    if parent_channel.nil?
      "mgr-create-bootstrap-repo --create #{channel} --with-custom-channels"
    else
      "mgr-create-bootstrap-repo --create #{channel} --with-parent-channel #{parent_channel} --with-custom-channels"
    end

  cmd += ' --flush' unless without_flushing

  log "Creating the bootstrap repository on #{target}:"
  log "  #{cmd}"
  get_target(target).run(cmd, exec_option: '-it')
end

When(/^I create the bootstrap repositories including custom channels$/) do
  get_target('server').wait_while_process_running('mgr-create-bootstrap-repo')
  get_target('server').run('mgr-create-bootstrap-repo --auto --force --with-custom-channels', check_errors: false, verbose: true)
end

When(/^I install "([^"]*)" product on the proxy$/) do |product|
  out, = get_target('proxy').run("zypper ref && zypper --non-interactive install --auto-agree-with-licenses --force-resolution -t product #{product}")
  log "Installed #{product} product: #{out}"
end

When(/^I install proxy pattern on the proxy$/) do
  pattern = product == 'Uyuni' ? 'uyuni_proxy' : 'suma_proxy'
  cmd = "zypper --non-interactive install -t pattern #{pattern}"
  get_target('proxy').run(cmd, timeout: 600, successcodes: [0, 100, 101, 102, 103, 106])
end

When(/^I let squid use avahi on the proxy$/) do
  file = '/usr/share/rhn/proxy-template/squid.conf'
  key = 'dns_multicast_local'
  val = 'on'
  get_target('proxy').run("grep '^#{key}' #{file} && sed -i -e 's/^#{key}.*$/#{key} #{val}/' #{file} || echo '#{key} #{val}' >> #{file}")
  key = 'ignore_unknown_nameservers'
  val = 'off'
  get_target('proxy').run("grep '^#{key}' #{file} && sed -i -e 's/^#{key}.*$/#{key} #{val}/' #{file} || echo '#{key} #{val}' >> #{file}")
end

When(/^I open avahi port on the proxy$/) do
  get_target('proxy').run('firewall-offline-cmd --zone=public --add-service=mdns')
end

When(/^I copy server's keys to the proxy$/) do
  if running_k3s?
    # Server running in Kubernetes doesn't know anything about SSL CA
    generate_certificate('proxy', get_target('proxy').full_hostname)

    %w[proxy.crt proxy.key ca.crt].each do |file|
      success, = file_extract(get_target('server'), "/tmp/#{file}", "/tmp/#{file}")
      raise ScriptError, 'File extraction failed' unless success

      success = file_inject(get_target('proxy'), "/tmp/#{file}", "/tmp/#{file}")
      raise ScriptError, 'File injection failed' unless success
    end
  else
    %w[RHN-ORG-PRIVATE-SSL-KEY RHN-ORG-TRUSTED-SSL-CERT rhn-ca-openssl.cnf].each do |file|
      success = file_extract(get_target('server'), "/root/ssl-build/#{file}", "/tmp/#{file}")
      raise ScriptError, 'File extraction failed' unless success

      get_target('proxy').run('mkdir -p /root/ssl-build')
      success = file_inject(get_target('proxy'), "/tmp/#{file}", "/root/ssl-build/#{file}")
      raise ScriptError, 'File injection failed' unless success
    end
  end
end

When(/^I configure the proxy$/) do
  # prepare the settings file
  settings = "RHN_PARENT=#{get_target('server').full_hostname}\n" \
             "HTTP_PROXY=''\n" \
             "VERSION=''\n" \
             "TRACEBACK_EMAIL=galaxy-noise@suse.de\n" \
             "INSTALL_MONITORING=n\n" \
             "POPULATE_CONFIG_CHANNEL=y\n" \
             "RHN_USER=admin\n"
  settings +=
    if running_k3s?
      "USE_EXISTING_CERTS=y\n" \
      "CA_CERT=/tmp/ca.crt\n" \
      "SERVER_KEY=/tmp/proxy.key\n" \
      "SERVER_CERT=/tmp/proxy.crt\n"
    else
      "USE_EXISTING_CERTS=n\n" \
      "INSTALL_MONITORING=n\n" \
      "SSL_PASSWORD=spacewalk\n" \
      "SSL_ORG=SUSE\n" \
      "SSL_ORGUNIT=SUSE\n" \
      "SSL_COMMON=#{get_target('proxy').full_hostname}\n" \
      "SSL_CITY=Nuremberg\n" \
      "SSL_STATE=Bayern\n" \
      "SSL_COUNTRY=DE\n" \
      "SSL_EMAIL=galaxy-noise@suse.de\n" \
      "SSL_CNAME_ASK=proxy.example.org\n"
    end
  temp_file = generate_temp_file('config-answers.txt', settings)
  step "I copy \"#{temp_file.path}\" to \"proxy\""
  filename = File.basename(temp_file.path)
  temp_file.close
  temp_file.unlink

  # perform the configuration
  cmd = "configure-proxy.sh --non-interactive --rhn-user=admin --rhn-password=admin --answer-file=#{filename}"
  proxy_timeout = 600
  get_target('proxy').run(cmd, timeout: proxy_timeout, verbose: true)
end

When(/^I allow all SSL protocols on the proxy's apache$/) do
  file = '/etc/apache2/ssl-global.conf'
  key = 'SSLProtocol'
  val = 'all -SSLv2 -SSLv3'
  get_target('proxy').run("grep '#{key}' #{file} && sed -i -e 's/#{key}.*$/#{key} #{val}/' #{file}")
  get_target('proxy').run('systemctl reload apache2.service', verbose: true)
end

When(/^I restart squid service on the proxy$/) do
  # We need to restart squid when we add a CNAME to the certificate
  get_target('proxy').run('systemctl restart squid.service')
end

When(/^I create channel "([^"]*)" from spacecmd of type "([^"]*)"$/) do |name, type|
  command = "spacecmd -u admin -p admin -- configchannel_create -n #{name} -t  #{type}"
  get_target('server').run(command)
end

When(/^I update init.sls from spacecmd with content "([^"]*)" for channel "([^"]*)"$/) do |content, label|
  filepath = "/tmp/#{label}"
  get_target('server').run("echo -e \"#{content}\" > #{filepath}", timeout: 600)
  command = "spacecmd -u admin -p admin -- configchannel_updateinitsls -c #{label} -f  #{filepath} -y"
  get_target('server').run(command)
  file_delete(get_target('server'), filepath)
end

When(/^I update init.sls from spacecmd with content "([^"]*)" for channel "([^"]*)" and revision "([^"]*)"$/) do |content, label, revision|
  filepath = "/tmp/#{label}"
  get_target('server').run("echo -e \"#{content}\" > #{filepath}", timeout: 600)
  command = "spacecmd -u admin -p admin -- configchannel_updateinitsls -c #{label} -f #{filepath} -r #{revision} -y"
  get_target('server').run(command)
  file_delete(get_target('server'), filepath)
end

When(/^I schedule apply configchannels for "([^"]*)"$/) do |host|
  system_name = get_system_name(host)
  get_target('server').run('spacecmd -u admin -p admin clear_caches')
  command = "spacecmd -y -u admin -p admin -- system_scheduleapplyconfigchannels  #{system_name}"
  get_target('server').run(command)
end

When(/^I refresh packages list via spacecmd on "([^"]*)"$/) do |client|
  node = get_system_name(client)
  get_target('server').run('spacecmd -u admin -p admin clear_caches')
  # Event history leaves out queued actions, so also take the in-progress ones: any new action has a higher id than all of them
  queued_ids = api_client_for('server').schedule.list_in_progress_actions.map { |a| a['id'] }
  add_context(:"package_refresh_baseline_#{client}", (queued_ids + get_last_events(client, 10).map { |e| e['id'] }).max || 0)
  command = "spacecmd -u admin -p admin system_schedulepackagerefresh #{node}"
  get_target('server').run(command)
end

When(/^I refresh the packages list via package manager on "([^"]*)"$/) do |host|
  node = get_target(host)
  next unless rh_host?(host)

  node.run('yum -y clean all')
  node.run('yum -y makecache')
end

Then(/^I wait until refresh package list on "(.*?)" is finished$/) do |client|
  baseline = get_context(:"package_refresh_baseline_#{client}")
  raise "No baseline stored for #{client} - run 'I refresh packages list via spacecmd on \"#{client}\"' first" if baseline.nil?

  event = nil
  begin
    repeat_until_timeout(timeout: 600) do
      event = get_last_events(client, 50).find { |e| e['id'] > baseline && e['summary'].include?('Package List Refresh') }
      break if event

      sleep 2
    end
  rescue Timeout::Error
    details = with_diagnostic_deadline('diagnostics unavailable') { "last events: #{recent_events_summary(client)}; #{queued_actions_summary(client, 'Package List Refresh')}" }
    raise "No new 'Package List Refresh' event for #{client} after action #{baseline}; #{details}"
  end
  wait_action_complete(event['id'], timeout: 600)
end

When(/^spacecmd should show packages "([^"]*)" installed on "([^"]*)"$/) do |packages, client|
  node = get_system_name(client)
  get_target('server').run('spacecmd -u admin -p admin clear_caches')
  command = "spacecmd -u admin -p admin system_listinstalledpackages #{node}"
  result, _code = get_target('server').run(command, check_errors: false)
  packages.split.each do |package|
    pkg = package.strip
    raise ScriptError, "package #{pkg} is not installed" unless result.include? pkg
  end
end

When(/^I wait until package "([^"]*)" is installed on "([^"]*)" via spacecmd$/) do |pkg, client|
  node = get_system_name(client)
  get_target('server').run('spacecmd -u admin -p admin clear_caches')
  command = "spacecmd -u admin -p admin system_listinstalledpackages #{node}"
  repeat_until_timeout(timeout: 600, message: "package #{pkg} is not installed yet") do
    result, _code = get_target('server').run(command, check_errors: false)
    break if result.include? pkg

    sleep 1
  end
end

When(/^I wait until package "([^"]*)" is removed from "([^"]*)" via spacecmd$/) do |pkg, client|
  node = get_system_name(client)
  get_target('server').run('spacecmd -u admin -p admin clear_caches')
  command = "spacecmd -u admin -p admin system_listinstalledpackages #{node}"
  repeat_until_timeout(timeout: 600, message: "package #{pkg} is still present") do
    result, _code = get_target('server').run(command, check_errors: false)
    sleep 1
    break unless result.include? pkg
  end
end

When(/^I apply "([^"]*)" local salt state on "([^"]*)"$/) do |state, host|
  node = get_target(host)
  salt_call = $use_salt_bundle ? 'venv-salt-call' : 'salt-call'
  salt_call = 'salt-call' if host == 'server'
  source = "#{File.dirname(__FILE__)}/../upload_files/salt/#{state}.sls"
  remote_file = "/usr/share/susemanager/salt/#{state}.sls"
  success = file_inject(node, source, remote_file)
  raise ScriptError, 'File injection failed' unless success

  node.run("#{salt_call} --local --file-root=/usr/share/susemanager/salt --module-dirs=/usr/share/susemanager/salt/ --log-level=info --retcode-passthrough state.apply " + state)
end

When(/^I copy unset package file on "(.*?)"$/) do |minion|
  base_dir = "#{File.dirname(__FILE__)}/../upload_files/unset_package/"
  success = file_inject(get_target(minion), "#{base_dir}subscription-tools-1.0-0.noarch.rpm", '/root/subscription-tools-1.0-0.noarch.rpm')
  raise ScriptError, 'File injection failed' unless success
end

When(/^I copy vCenter configuration file on server$/) do
  base_dir = "#{File.dirname(__FILE__)}/../upload_files/virtualization/"
  success = file_inject(get_target('server'), "#{base_dir}vCenter.json", '/var/tmp/vCenter.json')
  raise ScriptError, 'File injection failed' unless success
end

When(/^I export software channels "([^"]*)" with ISS v2 to "([^"]*)"$/) do |channel, path|
  get_target('server').run("inter-server-sync export --channels=#{channel} --outputDir=#{path}", verbose: true)
end

When(/^I export config channels "([^"]*)" with ISS v2 to "([^"]*)"$/) do |channel, path|
  get_target('server').run("inter-server-sync export --configChannels=#{channel} --outputDir=#{path}", verbose: true)
end

When(/^I import data with ISS v2 from "([^"]*)"(?: on (server|hub|server2|server3|peripheral1|peripheral2))?$/) do |path, host|
  # WORKAROUND for bsc#1249127
  # Remove "echo admin |" when the product issue is solved
  get_target(host || 'server').run("echo admin | inter-server-sync import --importDir=#{path}", verbose: true)
end

Then(/^"(.*?)" folder on (server|hub|server2|server3|peripheral1|peripheral2) should be ISS v2 export directory$/) do |folder, host|
  raise ScriptError, "Folder #{folder} not found" unless file_exists?(get_target(host), "#{folder}/sql_statements.sql.gz")
end

When(/^I ensure folder "(.*?)" doesn't exist on "(.*?)"$/) do |folder, host|
  node = get_target(host)
  if folder_exists?(node, folder)
    return_code = folder_delete(node, folder)
    raise ScriptError, "Folder '#{folder}' exists and cannot be removed" unless return_code.zero?
  end
end

# ReportDB

Then(/^I should be able to connect to the ReportDB on the server$/) do
  # connect and quit database
  _result, return_code = get_target('server').run(reportdb_server_query('\\q'))
  raise SystemCallError, 'Couldn\'t connect to the ReportDB on the server' unless return_code.zero?
end

Then(/^there should be a user allowed to create roles on the ReportDB$/) do
  users_and_permissions, return_code = get_target('server').run(reportdb_server_query('\\du'))
  raise SystemCallError, 'Couldn\'t connect to the ReportDB on the server' unless return_code.zero?

  # extract only the line for the ReportDB admin user
  # (pythia_susemanager on podman, pythia on RKE2: read it from the configuration)
  reportdb_admin_user = get_variable_from_conf_file('server', '/etc/rhn/rhn.conf', 'report_db_user')
  admin_permissions = users_and_permissions[/^\s*#{Regexp.escape(reportdb_admin_user)}\s*\|(.*)$/, 1]
  raise ScriptError, "ReportDB admin user #{reportdb_admin_user} not found in the role list" if admin_permissions.nil?
  raise ScriptError, "ReportDB admin user #{reportdb_admin_user} doesn't have the required permissions" unless
    admin_permissions.include?('Create role')
end

When(/^I create a read-only user for the ReportDB$/) do
  $reportdb_ro_user = 'test_user'
  $reportdb_ro_password = 'linux'
  # run the tool non-interactively inside the server container:
  # no expect needed on the host, which is not available on SL Micro (e.g. RKE2 hosts)
  get_target('server').run("uyuni-setup-reportdb-user --non-interactive --add --dbuser=#{$reportdb_ro_user} --dbpassword=#{$reportdb_ro_password}")
end

Then(/^I should see the read-only user listed on the ReportDB user accounts$/) do
  users_and_permissions, _code = get_target('server').run(reportdb_server_query('\\du'))
  raise ScriptError, 'Couldn\'t find the newly created user on the ReportDB' unless users_and_permissions.include? $reportdb_ro_user
end

When(/^I delete the read-only user for the ReportDB$/) do
  # the non-interactive mode requires a password even for --delete, where it is not used
  get_target('server').run("uyuni-setup-reportdb-user --non-interactive --delete --dbuser=#{$reportdb_ro_user} --dbpassword=unused")
end

Then(/^I shouldn't see the read-only user listed on the ReportDB user accounts$/) do
  users_and_permissions, _code = get_target('server').run(reportdb_server_query('\\du'))
  raise ScriptError, 'Created read-only user on the ReportDB remains listed' if users_and_permissions.include? $reportdb_ro_user
end

When(/^I connect to the ReportDB with read-only user from external machine$/) do
  node = get_target('server')

  # connection from the controller to the reportdb in the server
  $reportdb_ro_conn = PG.connect(host: node.public_ip, port: reportdb_external_port, dbname: 'reportdb', user: $reportdb_ro_user, password: $reportdb_ro_password)
end

Then(/^I should be able to query the ReportDB$/) do
  query_result = $reportdb_ro_conn.exec('select * from system;')
  # raises exception if the query wasn't successful
  query_result.check
  raise SystemCallError, 'ReportDB System table is unexpectedly empty after query' unless query_result.ntuples.positive?
end

Then(/^I should find the systems from the UI in the ReportDB$/) do
  reportdb_listed_systems = $reportdb_ro_conn.exec('select hostname from system;').values.flatten
  match = $systems_list.all? { |ui_system| reportdb_listed_systems.include? ui_system }
  raise ScriptError, "Listed systems from the UI #{$systems_list} don't match the ones from the ReportDB System table #{reportdb_listed_systems}" unless match
end

Then(/^I should not be able to "([^"]*)" data in a ReportDB "([^"]*)" as a read-only user$/) do |db_action, table_type|
  table_and_views = { 'table' => 'system', 'view' => 'systeminactivityreport' }
  assert_raises PG::InsufficientPrivilege do
    case db_action
    when 'insert'
      $reportdb_ro_conn.exec("insert into #{table_and_views[table_type]} (mgm_id, system_id, synced_date) values (1, 1010101, current_timestamp);")
    when 'update'
      $reportdb_ro_conn.exec("update #{table_and_views[table_type]} set mgm_id = 2 where mgm_id = 1")
    when 'delete'
      $reportdb_ro_conn.exec("delete from #{table_and_views[table_type]} where mgm_id = 1")
    else
      raise ScriptError, 'Couldn\'t find command to manipulate the database'
    end
  end
end

Given(/^I know the ReportDB admin user credentials$/) do
  $reportdb_admin_user = get_variable_from_conf_file('server', '/etc/rhn/rhn.conf', 'report_db_user')
  $reportdb_admin_password = get_variable_from_conf_file('server', '/etc/rhn/rhn.conf', 'report_db_password')
end

Then(/^I should be able to connect to the ReportDB with the ReportDB admin user$/) do
  node = get_target('server')

  # connection from the controller to the reportdb in the server
  reportdb_admin_conn = nil
  begin
    reportdb_admin_conn = PG.connect(host: node.public_ip, port: reportdb_external_port, dbname: 'reportdb', user: $reportdb_admin_user, password: $reportdb_admin_password)
    raise SystemCallError, 'Couldn\'t connect to ReportDB with admin from external machine' unless reportdb_admin_conn.status.zero?
  ensure
    # Close the communication
    reportdb_admin_conn&.close if reportdb_admin_conn && !reportdb_admin_conn.finished?
  end
end

Then(/^I should not be able to connect to product database with the ReportDB admin user$/) do
  node = get_target('server')

  dbname = 'susemanager'
  reportdb_admin_conn = nil
  begin
    assert_raises(PG::ConnectionBad, PG::InsufficientPrivilege, PG::InvalidAuthorizationSpecification) do
      reportdb_admin_conn = PG.connect(host: node.public_ip, port: reportdb_external_port, dbname: dbname, user: $reportdb_admin_user, password: $reportdb_admin_password)
      reportdb_admin_conn.exec('select * from rhnserver;')
    end
  ensure
    # Close the communication even when assert_raises itself fails.
    reportdb_admin_conn&.close if reportdb_admin_conn && !reportdb_admin_conn.finished?
  end
end

Given(/^I know the current synced_date for "([^"]*)"$/) do |host|
  system_hostname = $node_by_host[host].full_hostname
  query_result = $reportdb_ro_conn.exec("select synced_date from system where hostname = '#{system_hostname}'")
  $initial_synced_date = Time.parse(query_result.tuple(0)[0])
end

Then(/^I should find the updated "([^"]*)" property as "([^"]*)" on the "([^"]*)", on ReportDB$/) do |property_name, property_value, host|
  system_hostname = $node_by_host[host].full_hostname
  property = property_name.split('/')[0].delete(' ').downcase
  query_result = $reportdb_ro_conn.exec("select #{property}, synced_date from system where hostname = '#{system_hostname}'")

  reportdb_property_value = query_result.tuple(0)[0]
  raise ScriptError, "#{property_name}'s value not updated - database still presents #{reportdb_property_value} instead of #{property_value}" unless reportdb_property_value == property_value

  final_synced_date = Time.parse(query_result.tuple(0)[1])
  raise ScriptError, "Column synced_date not updated. Inital synced_date was #{$initial_synced_date} while current synced_date is #{final_synced_date}" unless final_synced_date > $initial_synced_date
end

Given(/^I block connections from "([^"]*)" on "([^"]*)"$/) do |blockhost, target|
  blkhost = get_target(blockhost)
  node = get_target(target)
  node.run("iptables -A INPUT -s #{blkhost.public_ip} -j LOG")
  node.run("iptables -A INPUT -s #{blkhost.public_ip} -j DROP")
end

Then(/^I flush firewall on "([^"]*)"$/) do |target|
  node = get_target(target)
  node.run('iptables -F INPUT')
end

When(/^I generate the configuration "([^"]*)" of containerized (proxy\d*) on the (?:server|(server|server2|server3|hub|peripheral1|peripheral2))$/) do |file_path, proxy, mgr_server|
  mgr_server ||= 'server'
  if running_k3s?
    # A server container on kubernetes has no clue about SSL certificates
    # We need to generate them using `cert-manager` and use the files as 3rd party certificate
    generate_certificate(proxy, get_target(proxy).full_hostname)

    # Copy the cert files in the container to use them with spacecmd
    %w[proxy.crt proxy.key ca.crt].each do |file|
      get_target(mgr_server).inject("/tmp/#{file}", "/tmp/#{file}")
    end

    command = 'spacecmd -u admin -p admin ' \
              "proxy_container_config -- -o #{file_path} -p 8022 " \
              "#{get_target(proxy).full_hostname} #{get_target(mgr_server).full_hostname} 2048 galaxy-noise@suse.de " \
              '/tmp/ca.crt /tmp/proxy.crt /tmp/proxy.key'
  else
    # A peripheral holds only the hub CA certificate, not its private key, which spacecmd needs to sign the
    # proxy certificate. Run spacecmd on the hub (the CA owner) against the peripheral's API instead.
    peripheral = %w[server2 server3 peripheral1 peripheral2].include?(mgr_server)
    runner = peripheral ? 'server' : mgr_server
    server_option = peripheral ? "-s #{get_target(mgr_server).full_hostname}" : '--nossl'
    command = 'echo spacewalk > ca_pass && ' \
              "spacecmd #{server_option} -u admin -p admin " \
              "proxy_container_config_generate_cert -- -o #{file_path} " \
              "#{get_target(proxy).full_hostname} #{get_target(mgr_server).full_hostname} 2048 galaxy-noise@suse.de " \
              '--ssl-cname proxy.example.org --ca-pass ca_pass && ' \
              'rm ca_pass'
  end
  runner ||= mgr_server
  get_target(runner).run(command)
  next if runner == mgr_server

  # The following copy step reads the configuration from the peripheral
  get_target(runner).extract(file_path, file_path)
  get_target(mgr_server).inject(file_path, file_path)
end

When(/^I copy the configuration "([^"]*)" of containerized proxy from the (?:server|(server|server2|server3|hub|peripheral1|peripheral2)) to the (proxy\d*)$/) do |file_path, mgr_server, proxy|
  get_target(mgr_server || 'server').extract(file_path, file_path)
  get_target(proxy).inject(file_path, file_path)
end

When(/^I add avahi hosts in containerized (proxy\d*) configuration$/) do |proxy|
  if get_target('server').full_hostname.include? 'tf.local'
    hosts_list = ''
    $host_by_node.each do |node, _host|
      hosts_list += "--add-host=#{node.full_hostname}:#{node.public_ip} "
    end
    hosts_list = escape_regex(hosts_list)
    get_target(proxy).run("echo 'export UYUNI_PODMAN_ARGS=\"#{hosts_list}\"' >> ~/.bashrc && source ~/.bashrc", runs_in_container: false)
    log "Avahi hosts added: #{hosts_list}"
    log 'The Development team has not been working to support avahi in containerized proxy, yet. This is best effort.'
  else
    log 'Record not added - avahi domain was not detected'
  end
end

When(/^I remove offending SSH key of "([^"]*)" at port "([^"]*)" for "([^"]*)" on "([^"]*)"$/) do |key_host, key_port, known_hosts_path, host|
  system_name = get_system_name(key_host)
  node = get_target(host)
  node.run("ssh-keygen -R [#{system_name}]:#{key_port} -f #{known_hosts_path}")
end

When(/^I wait until port "([^"]*)" is listening on "([^"]*)" (host|container)$/) do |port, host, location|
  node = get_target(host)
  node.run_until_ok("lsof  -i:#{port}", runs_in_container: location == 'container')
end

When(/^I check that "([^"]*)" (host|container) is listening on TCP port "([^"]*)"$/) do |host, location, port|
  node = get_target(host)
  node.run_until_ok("timeout 2 bash -c 'cat < /dev/null > /dev/tcp/$(hostname -f)/#{port}'", runs_in_container: location == 'container')
end

Then(/^port "([^"]*)" should be (open|closed)$/) do |port, selection|
  _output, code = get_target('server').run("ss --listening --numeric | grep :#{port}", check_errors: false, verbose: true)
  port_opened = code.zero?
  if selection == 'closed'
    raise ScriptError, "Port '#{port}' open although it should not be!" if port_opened
  else
    raise ScriptError, "Port '#{port}' not open although it should be!" unless port_opened
  end
end

# rebooting via SSH
When(/^I reboot the server through SSH$/) do
  temp_server = RemoteNode.new('server')
  temp_server.run('reboot > /dev/null 2> /dev/null &')
  default_timeout = 300

  check_shutdown(get_target('server').public_ip, default_timeout)
  check_restart(get_target('server').public_ip, temp_server, default_timeout)

  repeat_until_timeout(timeout: default_timeout, message: 'Spacewalk didn\'t come up') do
    out, _code = temp_server.run('spacewalk-service status', check_errors: false, timeout: 10)
    # mgr-check-payg.service will be inactive (dead) for Uyuni, so we cannot check that all services are running
    # we look for the status displayed by apache2.service, the webserver, when it is ready
    if out.to_s.include? 'Processing requests...'
      log 'Server spacewalk service is up'
      break
    end
    sleep 1
  end
end

When(/^I reboot the "([^"]*)" host through SSH, waiting until it comes back$/) do |host|
  node = get_target(host)
  node.run('reboot', check_errors: false, verbose: true, runs_in_container: false)
  node.wait_until_offline
  node.wait_until_online
  if host == 'server'
    # the containerized server needs more time after SSH is back: wait for the web server, same check as above
    repeat_until_timeout(timeout: 300, message: 'Spacewalk didn\'t come up') do
      out, _code = node.run('spacewalk-service status', check_errors: false, timeout: 10)
      break if out.to_s.include? 'Processing requests...'

      sleep 1
    end
  end
end

When(/^I reboot the "([^"]*)" minion through the web UI(?: on (server|server2|server3|hub|peripheral1|peripheral2))?$/) do |host, server|
  using_server(server) do
    steps %(
      Given I am on the Systems overview page of this "#{host}"#{" on #{server}" if server}
      When I follow first "Schedule System Reboot"
      Then I should see a "System Reboot Confirmation" text
      And I should see a "Reboot system" button
      When I click on "Reboot system"
      Then I should see a "Reboot scheduled for system" text
      And I wait at most 600 seconds until event "System reboot scheduled by #{Credentials.current.first}" is completed
      Then I should see a "This action's status is: Completed" text
    )
  end
end

When(/^I reboot the "([^"]*)" if it is a transactional system$/) do |host|
  if transactional_system?(host)
    step %(I reboot the "#{host}" minion through the web UI)
    step %(I should not see a "There is a pending transaction for this system, please reboot it to activate the changes." text)
  end
end

# changing hostname
When(/^I change the server's short hostname from hosts and hostname files$/) do
  server_node = get_target('server')
  old_hostname = server_node.hostname
  new_hostname = "#{old_hostname}-renamed"
  log "Old hostname: #{old_hostname} - New hostname: #{new_hostname}"
  server_node.run("sed -i 's/#{old_hostname}/#{new_hostname}/g' /etc/hostname &&
                   hostname #{new_hostname} &&
                   echo '#{server_node.public_ip} #{server_node.full_hostname} #{old_hostname}' >> /etc/hosts &&
                   echo '#{server_node.public_ip} #{new_hostname}#{server_node.full_hostname.delete_prefix(server_node.hostname)} #{new_hostname}' >> /etc/hosts")
  # This will refresh the attributes of this node
  get_target('server', refresh: true)
  hostname, _result = get_target('server').run('hostname')
  hostname.strip!

  raise ScriptError, "Wrong hostname after changing it. Is: #{hostname}, should be: #{new_hostname}" unless hostname == new_hostname

  # Add the new hostname on controller's /etc/hosts to resolve in smoke tests
  `echo '#{server_node.public_ip} #{new_hostname}#{server_node.full_hostname.delete_prefix(server_node.hostname)} #{new_hostname}' >> /etc/hosts`
end

When(/^I run spacewalk-hostname-rename command on the server$/) do
  server_node = get_target('server')
  command = 'spacecmd --nossl -q api api.getVersion -u admin -p admin; ' \
            "spacewalk-hostname-rename #{server_node.public_ip} " \
            '--ssl-country=DE --ssl-state=Bayern --ssl-city=Nuremberg ' \
            '--ssl-org=SUSE --ssl-orgunit=SUSE --ssl-email=galaxy-noise@suse.de ' \
            '--ssl-ca-password=spacewalk --overwrite_report_db_host=y'
  out_spacewalk, result_code = server_node.run(command, check_errors: false)
  log out_spacewalk.to_s

  server_node = get_target('server', refresh: true) # This will refresh the attributes of this node

  default_timeout = 300
  repeat_until_timeout(timeout: default_timeout, message: 'Spacewalk didn\'t come up') do
    out, _code = server_node.run('spacewalk-service status', check_errors: false, timeout: 10)
    # mgr-check-payg.service will be inactive (dead) for Uyuni, so we cannot check that all services are running
    # we look for the status displayed by apache2.service, the webserver, when it is ready
    if out.to_s.include? 'Processing requests...'
      log 'Server: spacewalk service is up'
      break
    end
    sleep 1
  end

  # Update the server CA certificate since it changed, otherwise all API and browser uses will fail
  log 'Update controller CA certificates'
  update_controller_ca

  # Reset the API client to take the new CA into account
  log 'Resetting the API client'
  $api_test = new_api_client unless uyuni_not_installed?
  $api_test_by_host = nil

  raise SystemCallError, 'Error while running spacewalk-hostname-rename command - see logs above' unless result_code.zero?
  raise ScriptError, 'Error in the output logs - see logs above' if out_spacewalk.include? 'No such file or directory'
end

When(/^I check all certificates after renaming the server hostname$/) do
  # get server certificate serial to compare it with the other minions
  command_server = "openssl x509 -noout -text -in /etc/pki/trust/anchors/LOCAL-RHN-ORG-TRUSTED-SSL-CERT | grep -A1 'Serial' | grep -v 'Serial'"
  server_cert_serial, result_code = get_target('server').run(command_server)
  server_cert_serial.strip!
  log "Server certificate serial: #{server_cert_serial}"

  raise SystemCallError, 'Error getting server certificate serial!' unless result_code.zero?

  targets = %w[proxy sle_minion sshminion rhlike_minion deblike_minion build_host]
  targets.each do |target|
    os_family = get_target(target).os_family
    # get all defined minions from the environment variables and check their certificate serial
    next unless ENV.key? ENV_VAR_BY_HOST[target]

    # Red Hat-like and Debian-like minions store their certificates in a different location
    certificate =
      case os_family
      when /^centos/, /^rocky/
        '/etc/pki/ca-trust/source/anchors/RHN-ORG-TRUSTED-SSL-CERT'
      when /^ubuntu/, /^debian/
        '/usr/local/share/ca-certificates/susemanager/RHN-ORG-TRUSTED-SSL-CERT.crt'
      else
        '/etc/pki/trust/anchors/RHN-ORG-TRUSTED-SSL-CERT'
      end
    get_target(target).run("test -s #{certificate}", successcodes: [0], check_errors: true)

    command_minion = "openssl x509 -noout -text -in #{certificate} | grep -A1 'Serial' | grep -v 'Serial'"
    minion_cert_serial, result_code = get_target(target).run(command_minion)

    raise ScriptError, "#{target}: Error getting server certificate serial!" unless result_code.zero?

    minion_cert_serial.strip!
    log "#{target} certificate serial: #{minion_cert_serial}"

    raise ScriptError, "#{target}: Error, certificate does not match with server one" unless minion_cert_serial == server_cert_serial
  end
end

When(/^I change back the server's hostname$/) do
  server_node = get_target('server')
  old_hostname = server_node.hostname
  new_hostname = old_hostname.delete_suffix('-renamed')
  log "Old hostname: #{old_hostname} - New hostname: #{new_hostname}"
  server_node.run("sed -i 's/#{old_hostname}/#{new_hostname}/g' /etc/hostname &&
                   hostname #{new_hostname} &&
                   sed -i '$d' /etc/hosts &&
                   sed -i '$d' /etc/hosts")
  get_target('server', refresh: true) # This will refresh the attributes of this node
  hostname, _result = get_target('server').run('hostname')
  hostname.strip!

  raise ScriptError, "Wrong hostname after changing it. Is: #{hostname}, should be: #{new_hostname}" unless hostname == new_hostname

  # Cleanup the temporary entry in /etc/hosts on the controller
  `sed -i \'$d\' /etc/hosts`
end

When(/^I enable firewall ports for monitoring on this "([^"]*)"$/) do |host|
  add_ports = ''
  [9100, 9117, 9187].each do |port|
    add_ports += "firewall-cmd --add-port=#{port}/tcp --permanent && "
  end
  cmd = "#{add_ports.rstrip!} firewall-cmd --reload"
  node = get_target(host)
  node.run(cmd)
  output, _code = node.run('firewall-cmd --list-ports')
  raise StandardError, "Couldn't successfully enable all ports needed for monitoring. Opened ports: #{output}" unless
    output.include? '9100/tcp 9117/tcp 9187/tcp'
end

When(/^I delete the system "([^"]*)" via spacecmd$/) do |minion|
  node = get_system_name(minion)
  command = "spacecmd -u admin -p admin -y system_delete #{node}"
  get_target('server').run(command, check_errors: true, verbose: true)
end

When(/^I execute "([^"]*)" on the "([^"]*)"$/) do |command, host|
  node = get_target(host)
  node.run(command, check_errors: true, verbose: true)
end

When(/^I check the cloud-init status on "([^"]*)"$/) do |host|
  node = get_target(host)
  node.run('cloud-init status --wait', check_errors: true, verbose: false)

  repeat_until_timeout(report_result: true) do
    command_output, code = node.run('cloud-init status --wait', check_errors: true, verbose: false)
    break if command_output.include?('done')

    sleep 2
    raise StandardError 'Error during cloud-init.' if code == 1
  end
end

When(/^I wait until I see "([^"]*)" in file "([^"]*)" on "([^"]*)"$/) do |text, file, host|
  node = get_target(host)
  repeat_until_timeout(message: "Entry #{text} in file #{file} on #{host} not found") do
    _output, code = node.run("tail -n 10 #{file} | grep '#{text}' ", check_errors: false)
    break if code.zero?
  end
end

When(/^I start the health check tool with supportconfig "([^"]*)" on "([^"]*)"$/) do |supportconfig, host|
  node = get_target(host)
  node.run("mgr-health-check -v -s #{supportconfig} start", check_errors: true, verbose: true)
end

When(/^I start the health check tool with the extracted supportconfig on "([^"]*)"$/) do |host|
  supportconfig_path = get_context(:supportconfig_path)
  raise 'No supportconfig path in context - did the extraction step succeed?' if supportconfig_path.nil? || supportconfig_path.empty?

  node = get_target(host)
  node.run("mgr-health-check -v -s #{supportconfig_path} start", check_errors: true, verbose: true)
end

When(/^I stop the health check tool on "([^"]*)"$/) do |host|
  node = get_target(host)
  node.run('mgr-health-check stop', check_errors: false, verbose: true)
  node.run("podman rm -f #{HEALTH_CHECK_CONTAINERS.join(' ')}", check_errors: false)
  node.run('podman network rm -f health-check-network', check_errors: false)
end

Then(/^the word "([^']*)" does not occur more than (\d+) times in "(.*)" on "([^"]*)"$/) do |word, threshold, path, host|
  count, _ret = get_target(host).run("grep -o -i '#{word}' #{path} | wc -l")
  occurences = count.to_i
  raise "The word #{word} occured #{occurences} times, which is more more than #{threshold} times in file #{path}" if occurences > threshold
end

When(/^I store the current last event id for "([^"]*)"(?: from (server|server2|server3|hub|peripheral1|peripheral2))?$/) do |host, mgr_server|
  add_context(:last_event_baseline, get_last_events(host, mgr_server: mgr_server || 'server').first)
end

When(/^I wait until a new "([^"]*)" event is completed for "([^"]*)"$/) do |event_summary, host|
  baseline = get_context(:last_event_baseline)
  raise 'No baseline event stored - did the previous scenario run the store step?' if baseline.nil?

  target_event = nil
  repeat_until_timeout(message: "Waiting for new '#{event_summary}' event to be created for #{host}") do
    target_event =
      get_last_events(host, 10).find do |e|
        e["id"] > baseline["id"] && e["summary"].include?(event_summary)
      end
    break if target_event

    sleep 2
  end
  wait_action_complete(target_event['id'])
end

When(/^I (upgrade|install) "([^"]*)" on "([^"]*)" using the API(?: from (server|server2|server3|hub|peripheral1|peripheral2))?( if needed)?$/) do |action, package, host, mgr_server, if_needed|
  mgr_server ||= 'server'
  system_name = get_system_name(host, mgr_server: mgr_server)
  last_event_before_action = get_last_events(host, mgr_server: mgr_server).first
  last_event = last_event_before_action
  case action
  when 'upgrade'
    next unless trigger_upgrade(system_name, package, mgr_server: mgr_server, allow_up_to_date: !if_needed.nil?)
  when 'install'
    trigger_install(system_name, package, mgr_server: mgr_server)
  end
  repeat_until_timeout(timeout: DEFAULT_TIMEOUT, message: 'Waiting for the new event to be created') do
    last_event = get_last_events(host, mgr_server: mgr_server).first
    break if last_event['id'] > last_event_before_action['id'] && (last_event['summary'].include? 'Package Install/Upgrade')
  end
  wait_action_complete(last_event['id'], mgr_server: mgr_server)
end

When(/^I upgrade all packages on "([^"]*)" using the API, waiting at most (\d+) seconds$/) do |host, timeout|
  system_name = get_system_name(host)
  last_event_before_action = get_last_events(host).first
  # '*' must be quoted, otherwise the shell on the server expands it
  next unless trigger_upgrade(system_name, "'*'", allow_up_to_date: true)

  last_event = last_event_before_action
  repeat_until_timeout(timeout: DEFAULT_TIMEOUT, message: 'Waiting for the new event to be created') do
    last_event = get_last_events(host).first
    break if last_event['id'] > last_event_before_action['id'] && (last_event['summary'].include? 'Package Install/Upgrade')
  end
  wait_action_complete(last_event['id'], timeout: timeout.to_i)
end

When(/^I remove "([^"]*)" on "([^"]*)" using the API$/) do |package, host|
  system_name = get_system_name(host)
  last_event_before_action = get_last_events(host).first
  last_event = last_event_before_action
  trigger_remove(system_name, package)
  repeat_until_timeout(timeout: DEFAULT_TIMEOUT, message: 'Waiting for the new event to be created') do
    last_event = get_last_events(host).first
    break if last_event['id'] > last_event_before_action['id'] && (last_event['summary'].include? 'Package Removal')
  end
  wait_action_complete(last_event['id'])
end

Then(/^I check that the health check tool exposes metrics on "([^"]*)"$/) do |host|
  node = get_target(host)
  node.run("curl -s localhost:9000/metrics.json | python3 -c 'import sys, json; print(json.load(sys.stdin).keys())'", check_errors: true, verbose: true)
end

Then(/^the health check tool should expose the expected metrics on "([^"]*)"$/) do |host|
  node = get_target(host)
  expected_keys = %w[java_config config apache postgresql hw memory disk salt_configuration salt_keys salt_jobs misc]
  output, _code = node.run("curl -s localhost:9000/metrics.json | python3 -c 'import sys, json; [print(k) for k in json.load(sys.stdin).keys()]'", check_errors: true, verbose: true)
  actual_keys = output.strip.split("\n")
  missing_keys = expected_keys - actual_keys
  raise "Health check metrics missing expected keys: #{missing_keys.join(', ')}" unless missing_keys.empty?
end

Then(/^the health check Grafana dashboard should be accessible on "([^"]*)"$/) do |host|
  node = get_target(host)
  code = 0
  http_code = ''
  repeat_until_timeout(timeout: DEFAULT_TIMEOUT, message: 'Waiting for Grafana to be up and running') do
    http_code, code = node.run("curl -s -o /dev/null -w '%{http_code}' localhost:3000", check_errors: false)
    break if http_code.strip == '200'
  end
  raise "Grafana dashboard not accessible: curl failed with exit code #{code}" unless code.zero?
  raise "Grafana dashboard not accessible: expected HTTP 200, got #{http_code.strip}" unless http_code.strip == '200'
end

Then(/^the health check tool (should be|should not be) running on "([^"]*)"$/) do |action, host|
  node = get_target(host)
  expected = action == 'should be' ? HEALTH_CHECK_CONTAINERS : []
  running, _code = node.run('podman ps --format "{{.Names}}"', check_errors: true, verbose: true)
  running_containers = running.lines.map(&:strip).grep(/^health[-_]check/)
  missing = expected - running_containers
  unexpected = running_containers - expected
  next if missing.empty? && unexpected.empty?

  problems = []
  problems << "not running: #{missing.join(', ')}" unless missing.empty?
  problems << "unexpectedly running: #{unexpected.join(', ')}" unless unexpected.empty?
  output, _code = node.run('podman ps -a --format "{{.Names}} {{.Status}}"', check_errors: true)
  containers = output.lines.map(&:strip).grep(/^health[-_]check/)
  statuses = containers.empty? ? 'no health check containers found' : containers.join("\n")
  raise "Health check containers #{problems.join('; ')}\n#{statuses}"
end

Then(/^podman container "([^"]*)" should be (running|healthy) on "([^"]*)"$/) do |container, state, host|
  node = get_target(host)
  case state
  when 'running'
    node.run("podman inspect --format '{{.State.Running}}' #{container} | grep -x true", check_errors: true, verbose: true, runs_in_container: false)
  when 'healthy'
    node.run("podman inspect --format '{{if .State.Health}}{{.State.Health.Status}}{{end}}' #{container} | grep -x healthy", check_errors: true, verbose: true, runs_in_container: false)
  else
    raise "Unsupported container state '#{state}'"
  end
end

When(/^I log the help output of "([^"]*)" on "([^"]*)"$/) do |cmd, host|
  output, _code = get_target(host).run(cmd, runs_in_container: false, check_errors: false)
  log "OUT: #{output}"
end

When(/^I update the uyuni-tools package of the "(server|proxy)" from the upgrade tools repository$/) do |host|
  update_uyuni_tools_from_upgrade_repository(host)
end

Then(/^the uyuni-tools package of the "(server|proxy)" should be upgraded$/) do |host|
  check_uyuni_tools_upgraded(host)
end

When(/^I remove the upgrade tools repository on "(server|proxy)"$/) do |host|
  remove_upgrade_tools_repository(host)
end

When(/^I pull the upgrade image of the server$/) do
  pull_upgrade_server_image
end

When(/^I upgrade the containers of the "(server|proxy)" to the upgrade registry$/) do |host|
  upgrade_containers(host)
end

When(/^I record the image IDs of the containers of the "(server|proxy)" as the baseline$/) do |host|
  record_upgrade_baseline(host)
end

Then(/^all the containers of the "(server|proxy)" should run the upgraded images$/) do |host|
  check_upgraded_images(host)
end

When(/^I (start|restart|stop) the uyuni server$/) do |operation|
  node = get_target('server')
  res_out, res_err, code = ssh_command("mgradm #{operation}", node.full_hostname)
  raise ScriptError, "Uyuni server #{operation} failed: #{res_out}  #{res_err}" unless code.zero?
end

Then(/^I check the uyuni server (has started|is running|has stopped)$/) do |status|
  node = get_target('server')
  repeat_until_timeout(timeout: 130, report_result: true) do
    cmd = "podman inspect -f '{{.State.Running}}|{{if .State.Health}}{{.State.Health.Status}}{{end}}' uyuni-server"
    res_out, res_err, code = ssh_command(cmd, node.full_hostname)
    running, health = res_out.strip.split('|')
    if ['has started', 'is running'].include? status
      break if code.zero? && running == 'true' && health == 'healthy'
    elsif status == 'has stopped'
      db_out, db_err, db_code = ssh_command("podman inspect -f '{{.State.Running}}' uyuni-db", node.full_hostname)
      # Only a confirmed stop or a missing container counts: an SSH or inspect failure does not prove a container is down
      missing = /no such (object|container)/i
      server_stopped = (code.zero? && running == 'false') || res_err.to_s.match?(missing)
      db_stopped = (db_code.zero? && db_out.strip == 'false') || db_err.to_s.match?(missing)
      break if server_stopped || db_stopped
    end
    sleep 6
    "return code: #{code};  stdout: #{res_out};  stderr: #{res_err}"
  end
rescue Timeout::Error
  report_uyuni_server_health(node) if status == 'has stopped'
  raise
end

When(/^I trigger the healthcheck of "([^"]*)" container on "([^"]*)"( and expect it to fail)?$/) do |container, host, negative|
  node = get_target(host)
  result, code = node.run("podman healthcheck run #{container}", runs_in_container: false, check_errors: false)
  if negative
    raise ScriptError, "podman healthcheck of \"#{container}\" should have failed: #{result}" if code.zero?
  else
    raise ScriptError, "podman healthcheck of \"#{container}\" failed: #{result}" unless code.zero?
  end
end

Then(/^port "(\d+)" should be listening in the "([^"]*)" container on "([^"]*)"$/) do |port, container, host|
  check_container_port_listening(host, container, port)
end

Then(/^I wait for the "([^"]*)" container to be running for more than "(\d+)" seconds on "([^"]*)"$/) do |container, seconds, host|
  node = get_target(host)
  cmd = "START_STR=$(podman inspect --format='{{.State.StartedAt}}' #{container}) && START=$(date -d \"${START_STR% *}\" +%s) && echo $(($(date +%s) - ${START}))"
  res_out, res_err, code = ssh_command(cmd, node.full_hostname)
  raise ScriptError, "An error occurred while getting the container runtime: #{res_out}  #{res_err}" unless code.zero?
  seconds_to_wait = seconds.to_i - res_out.to_i
  sleep(seconds_to_wait) unless seconds_to_wait <= 0
end

When(/^I remove test supportconfig on "([^"]*)"$/) do |host|
  node = get_target(host)
  node.run('rm -rf /root/server-supportconfig')
  node.run('rm -rf /root/server-supportconfig.tar.gz')
end
