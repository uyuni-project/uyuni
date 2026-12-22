# Copyright (c) 2026 SUSE LLC.
# SPDX-License-Identifier: MIT

# Helpers of the Build Validation upgrade features (features/build_validation/upgrade).

require 'shellwords'

# Target of the upgrade, recorded on the controller by the pipeline:
# UPGRADE_<SERVER|PROXY>_REGISTRY  registry host and path prefix, e.g. registry.suse.de/suse/maintenance/1234/project
# UPGRADE_<SERVER|PROXY>_TAG       image tag
# UPGRADE_IMAGE_SUBPATH            path of the images below the registry prefix, e.g. suse/multi-linux-manager/5.2/x86_64
# UPGRADE_<SERVER|PROXY>_TOOLS_REPO URL of the repository with the new mgradm or mgrpxy package
def upgrade_setting(name)
  ENV.fetch(name, '').strip.tap { |value| raise ScriptError, "Environment variable #{name} is not set" if value.empty? }
end

# Registry host, and the function returning the image path (relative to the host) of a given image name
def upgrade_registry(host)
  registry_host, prefix = upgrade_setting("UPGRADE_#{host.upcase}_REGISTRY").split('/', 2)
  image_path = ->(name) { [prefix, upgrade_setting('UPGRADE_IMAGE_SUBPATH'), name].compact.join('/') }
  [registry_host, image_path]
end

# Component containers per host and the image each one runs
UPGRADE_COMPONENT_IMAGES = {
  'server' => {
    'uyuni-server' => 'server',
    'uyuni-db' => 'server-postgresql',
    'uyuni-server-attestation-0' => 'server-attestation',
    'uyuni-hub-xmlrpc-0' => 'server-hub-xmlrpc-api',
    'uyuni-saline-0' => 'server-saline',
    'uyuni-tftpd' => 'proxy-tftpd'
  },
  'proxy' => {
    'uyuni-proxy-httpd' => 'proxy-httpd',
    'uyuni-proxy-salt-broker' => 'proxy-salt-broker',
    'uyuni-proxy-squid' => 'proxy-squid',
    'uyuni-proxy-ssh' => 'proxy-ssh',
    'uyuni-proxy-tftpd' => 'proxy-tftpd'
  }
}.freeze

# Image flag of the upgrade command of each tool, and the image it takes
UPGRADE_IMAGE_FLAGS = {
  'server' => {
    'image' => 'server',
    'pgsql-image' => 'server-postgresql',
    'coco-image' => 'server-attestation',
    'hubxmlrpc-image' => 'server-hub-xmlrpc-api',
    'saline-image' => 'server-saline',
    'tftpd-image' => 'proxy-tftpd'
  },
  'proxy' => {
    'httpd-image' => 'proxy-httpd',
    'saltbroker-image' => 'proxy-salt-broker',
    'squid-image' => 'proxy-squid',
    'ssh-image' => 'proxy-ssh',
    'tftpd-image' => 'proxy-tftpd'
  }
}.freeze

# The containers of the host that exist, which must all be running: the server containers other than server and db are optional
def running_upgrade_components(host)
  node = get_target(host)
  existing =
    UPGRADE_COMPONENT_IMAGES[host].keys.select do |container|
      _out, code = node.run("podman container exists #{container}", runs_in_container: false, check_errors: false)
      code.zero?
    end
  existing.each do |container|
    state, _code = node.run("podman inspect --format '{{.State.Running}}' #{container}", runs_in_container: false, check_errors: false)
    raise ScriptError, "Container #{container} of #{host} is not running" unless state.strip == 'true'
  end
  existing
end

# The baseline lives on the controller, because the features of an upgrade run are separate cucumber runs
def upgrade_baseline_file(host)
  File.join(Dir.tmpdir, "upgrade_baseline_#{host}.json")
end

# ID of the image a container is running
def container_image_id(host, container)
  out, _code = get_target(host).run("podman inspect --format '{{.Image}}' #{container}", runs_in_container: false)
  out.strip
end

# Remove the repository with the new uyuni-tools package. Without the repository there is nothing to remove.
#
# @param host [String] "server" or "proxy"
def remove_upgrade_tools_repository(host)
  node = get_target(host)
  _out, code = node.run('zypper --non-interactive repos upgrade_tools_repo', runs_in_container: false, check_errors: false)
  return unless code.zero?

  node.run('zypper --non-interactive removerepo upgrade_tools_repo', runs_in_container: false)
end

# Package of the uyuni-tools on the host
def uyuni_tools_package(host)
  host == 'server' ? 'mgradm' : 'mgrpxy'
end

# Installed version and release of the uyuni-tools package
def installed_uyuni_tools_version(host)
  out, _code = get_target(host).run("rpm -q --qf '%{VERSION}-%{RELEASE}' #{uyuni_tools_package(host)}", runs_in_container: false)
  out.strip
end

# Version offered by the upgrade tools repository, which must be readable
def upgrade_repository_version(host)
  node = get_target(host)
  node.run('zypper --non-interactive refresh upgrade_tools_repo', runs_in_container: false)
  out, _code = node.run("zypper --non-interactive info --repo upgrade_tools_repo #{uyuni_tools_package(host)}", runs_in_container: false)
  version = out[/^Version\s*:\s*(\S+)/, 1]
  raise ScriptError, "The upgrade tools repository of #{host} has no #{uyuni_tools_package(host)} package:\n#{out}" if version.nil?

  version
end

# The versions are stored on the controller, because on a transactional host the new package is only installed after a reboot
def upgrade_tools_versions_file(host)
  File.join(Dir.tmpdir, "upgrade_tools_#{host}.json")
end

# Update mgradm or mgrpxy from the repository in UPGRADE_<HOST>_TOOLS_REPO. The repository, added without GPG check,
# is always removed again, also when the update fails. The versions before the update and in the repository are stored
# for check_uyuni_tools_upgraded.
#
# @param host [String] "server" or "proxy"
def update_uyuni_tools_from_upgrade_repository(host)
  node = get_target(host)
  package = uyuni_tools_package(host)
  repository = upgrade_setting("UPGRADE_#{host.upcase}_TOOLS_REPO")
  update_cmd = host_transactional?(host) ? "transactional-update --non-interactive pkg update #{package}" : "zypper --non-interactive update #{package}"
  versions = { 'before' => installed_uyuni_tools_version(host) }
  remove_upgrade_tools_repository(host)
  begin
    node.run("zypper --non-interactive addrepo --no-gpgcheck #{Shellwords.escape(repository)} upgrade_tools_repo", runs_in_container: false)
    versions['repository'] = upgrade_repository_version(host)
    # transactional-update refuses to start while another instance holds its lock (seen on the proxy after a reboot)
    attempts = 0
    begin
      node.run(update_cmd, runs_in_container: false, timeout: 900, verbose: true)
    rescue ScriptError => e
      attempts += 1
      raise unless e.message.include?("Couldn't get lock") && attempts < 10

      log "#{host}: transactional-update lock is held, retry #{attempts} of 9 in 30 s"
      sleep 30
      retry
    end
  ensure
    remove_upgrade_tools_repository(host)
  end
  File.write(upgrade_tools_versions_file(host), JSON.generate(versions))
  log "#{package} before the update: #{versions['before']}, in the upgrade tools repository: #{versions['repository']}"
end

# Check that the installed uyuni-tools package changed since update_uyuni_tools_from_upgrade_repository. Run it after the
# reboot on transactional hosts. The same version is fine when the repository offers nothing else.
#
# @param host [String] "server" or "proxy"
def check_uyuni_tools_upgraded(host)
  versions_file = upgrade_tools_versions_file(host)
  raise ScriptError, "No versions recorded for #{host} (#{versions_file}): run the tools update step first" unless File.exist?(versions_file)

  versions = JSON.parse(File.read(versions_file))
  installed = installed_uyuni_tools_version(host)
  package = uyuni_tools_package(host)
  if installed != versions['before']
    log "#{package} upgraded from #{versions['before']} to #{installed}"
  elsif installed == versions['repository']
    log "WARNING: #{package} #{installed} was already the version of the upgrade tools repository, nothing to upgrade"
  else
    raise ScriptError, "Tools were not upgraded: #{package} is still #{installed} but the upgrade tools repository has #{versions['repository']}"
  end
end

# Pull the server image of the upgrade target.
def pull_upgrade_server_image
  registry_host, image_path = upgrade_registry('server')
  image = "#{registry_host}/#{image_path.call('server')}:#{upgrade_setting('UPGRADE_SERVER_TAG')}"
  get_target('server').run("podman pull #{Shellwords.escape(image)}", runs_in_container: false, timeout: 1800, verbose: true)
end

# Command to upgrade the containers of the server or the proxy to the images of the upgrade target. The flags depend on the
# installed tool, read from its help: 5.2 has --registry-host with image paths relative to it and one flag per container,
# 5.1 has --registry with the full registry path (the 5.1 flags come from the Manager-5.1-RC sources, not tested live).
#
# @param host [String] "server" or "proxy"
# @return [String] the command
def upgrade_containers_command(host)
  tool = host == 'server' ? 'mgradm' : 'mgrpxy'
  help, _code = get_target(host).run("#{tool} upgrade podman -h", runs_in_container: false)
  registry_host, image_path = upgrade_registry(host)
  base = "#{tool} upgrade podman --tag #{Shellwords.escape(upgrade_setting("UPGRADE_#{host.upcase}_TAG"))}"
  unless help.include?('--registry-host')
    registry = [registry_host, image_path.call('')].join('/').chomp('/')
    return "#{base} --registry #{Shellwords.escape(registry)}"
  end

  images = UPGRADE_IMAGE_FLAGS[host]
  flags = images.select { |flag, _name| help.include?("--#{flag}") }.map { |flag, name| "--#{flag} #{Shellwords.escape(image_path.call(name))}" }
  "#{base} --registry-host #{Shellwords.escape(registry_host)} #{flags.join(' ')}"
end

# Upgrade the containers of the server or the proxy to the images of the upgrade target.
#
# @param host [String] "server" or "proxy"
def upgrade_containers(host)
  get_target(host).run(upgrade_containers_command(host), runs_in_container: false, timeout: 1800, verbose: true)
end

# Store the image ID of every component container of the host, before the upgrade.
#
# @param host [String] "server" or "proxy"
def record_upgrade_baseline(host)
  baseline = running_upgrade_components(host).to_h { |container| [container, container_image_id(host, container)] }
  File.write(upgrade_baseline_file(host), JSON.generate(baseline))
  log "Baseline images of #{host}: #{baseline}"
end

# Check that every component container runs the image of the upgrade target, and not the baseline one.
#
# @param host [String] "server" or "proxy"
def check_upgraded_images(host)
  baseline_file = upgrade_baseline_file(host)
  raise ScriptError, "No baseline recorded for #{host} (#{baseline_file}): run the baseline step before the upgrade" unless File.exist?(baseline_file)

  baseline = JSON.parse(File.read(baseline_file))
  registry_host, image_path = upgrade_registry(host)
  tag = upgrade_setting("UPGRADE_#{host.upcase}_TAG")
  running = running_upgrade_components(host)
  missing = UPGRADE_COMPONENT_IMAGES[host].keys.select { |container| baseline.key?(container) } - running
  raise ScriptError, "Containers of #{host} not running after the upgrade: #{missing.join(', ')}" unless missing.empty?

  changed = []
  problems =
    running.filter_map do |container|
      reference = "#{registry_host}/#{image_path.call(UPGRADE_COMPONENT_IMAGES[host][container])}:#{tag}"
      target_id, code = get_target(host).run("podman image inspect --format '{{.Id}}' #{Shellwords.escape(reference)}", runs_in_container: false, check_errors: false)
      next "#{container}: target image #{reference} is not available" unless code.zero?

      current_id = container_image_id(host, container)
      next "#{container}: runs image #{current_id}, the target #{reference} is #{target_id.strip}" if current_id != target_id.strip

      if baseline[container] == current_id
        log "#{container}: unchanged in target, the image #{current_id} is the baseline one"
      else
        changed << container
      end
      nil
    end
  problems << "none of the containers of #{host} runs a new image, nothing was upgraded" if changed.empty? && problems.empty?
  raise ScriptError, "Upgrade not applied:\n#{problems.join("\n")}" unless problems.empty?
end
