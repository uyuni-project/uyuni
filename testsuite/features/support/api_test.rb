# Copyright (c) 2022-2026 SUSE LLC.
# SPDX-License-Identifier: MIT

require_relative 'namespaces/access'
require_relative 'namespaces/actionchain'
require_relative 'namespaces/activationkey'
require_relative 'namespaces/admin'
require_relative 'namespaces/api'
require_relative 'namespaces/audit'
require_relative 'namespaces/channel'
require_relative 'namespaces/configchannel'
require_relative 'namespaces/hub'
require_relative 'namespaces/image'
require_relative 'namespaces/kickstart'
require_relative 'namespaces/recurring'
require_relative 'namespaces/schedule'
require_relative 'namespaces/sync_hub'
require_relative 'namespaces/system'
require_relative 'namespaces/user'
require_relative 'xmlrpc_client'
require_relative 'http_client'
require 'date'
require 'logger'
require 'timeout'

# Abstract parent class describing an API test
class ApiTest
  # Wall-clock limit of one API call is this factor times DEFAULT_TIMEOUT.
  # The XML-RPC client only bounds each read (DEFAULT_TIMEOUT), and ApiRetry may repeat a read-only call
  # twice, so the factor leaves room for three attempts plus the login and logout round trips.
  API_CALL_TIMEOUT_FACTOR = 4
  private_constant :API_CALL_TIMEOUT_FACTOR

  # Seconds to let a killed API thread run its ensure block (logout, unlock) before giving up on it.
  API_THREAD_KILL_GRACE = 10
  private_constant :API_THREAD_KILL_GRACE

  # Seconds to let the logout of an API call run, so a stalled logout cannot keep the worker holding the semaphore.
  API_LOGOUT_TIMEOUT = 10
  private_constant :API_LOGOUT_TIMEOUT

  # Creates objects that are used to interact with the API.
  #
  # @param host [String] The target host ('server', 'server2', 'server3', ...).
  def initialize(host)
    @access = NamespaceAccess.new(self)
    @actionchain = NamespaceActionchain.new(self)
    @activationkey = NamespaceActivationkey.new(self)
    @admin = NamespaceAdmin.new(self)
    @api = NamespaceApi.new(self)
    @audit = NamespaceAudit.new(self)
    @channel = NamespaceChannel.new(self)
    @configchannel = NamespaceConfigchannel.new(self)
    @image = NamespaceImage.new(self)
    @kickstart = NamespaceKickstart.new(self)
    @recurring = NamespaceRecurring.new(self)
    @schedule = NamespaceSchedule.new(self)
    @sync_hub = NamespaceSyncHub.new(self)
    @system = NamespaceSystem.new(self)
    @user = NamespaceUser.new(self)
    @connection = nil
    @token = nil
    @semaphore = Mutex.new
    @host = host

    File.open('api.log', 'a') do |file|
      file.sync = true
      @logger = Logger.new(file)
      @logger.level = Logger::INFO

      @logger.formatter =
        proc do |severity, datetime, _progname, msg|
          "#{datetime.strftime('%H:%M:%S')} [#{severity}] #{msg}\n"
        end
    end
  end

  attr_reader :access
  attr_reader :actionchain
  attr_reader :activationkey
  attr_reader :admin
  attr_reader :api
  attr_reader :audit
  attr_reader :channel
  attr_reader :configchannel
  attr_reader :image
  attr_reader :kickstart
  attr_reader :recurring
  attr_reader :schedule
  attr_reader :sync_hub
  attr_reader :system
  attr_reader :user
  attr_accessor :token
  attr_reader :logger

  # Calls a function with the given name and parameters, and returns its response.
  #
  # @param name [String] The name of the method you want to call.
  # @param params [Array] The parameters to pass to the API call.
  # @return [Object] The response from the API call.
  # @raise [Timeout::Error] If the call does not finish within DEFAULT_TIMEOUT * API_CALL_TIMEOUT_FACTOR seconds.
  def call(name, *params)
    thread =
      Thread.new do
        # thread.value re-raises to the caller, which may handle it (e.g. 'no such user'): no stderr trace
        Thread.current.report_on_exception = false
        @semaphore.synchronize do
          begin
            manage_api_lock(name)
            response = make_api_call(name, *params)
          ensure
            begin
              Timeout.timeout(API_LOGOUT_TIMEOUT) { @connection.call('auth.logout', sessionKey: @token) } if @token
            ensure
              api_unlock if name.include?('user.')
            end
          end
          response
        end
      end
    limit = DEFAULT_TIMEOUT * API_CALL_TIMEOUT_FACTOR
    begin
      return thread.value if thread.join(limit)
    ensure
      # An outer deadline interrupting the join must not leave the worker holding the semaphore
      thread.kill if thread.alive?
    end

    # Killing the thread runs its ensure blocks: the mutex is released, the session closed and the lock freed.
    thread.kill
    begin
      thread.join(API_THREAD_KILL_GRACE)
    rescue StandardError, ScriptError => e
      # join re-raises an error from the thread's ensure block (e.g. a failing logout, which the HTTP client
      # reports as ScriptError); keep the timeout as the failure
      @logger.warn("Cleanup of API call '#{name}' failed after the timeout: #{e.class}: #{e.message}")
    end
    raise Timeout::Error,
          "API call '#{name}' to #{@host} did not finish within #{limit} seconds " \
          '(it may also have been waiting for an earlier hung call on the same client)'
  end

  private

  # Handles API lock management
  def manage_api_lock(name)
    if name.include?('user.') || name.start_with?('admin.')
      repeat_until_timeout(timeout: DEFAULT_TIMEOUT, message: 'We couldn\'t get access to the API') do
        break unless api_lock?

        sleep 1
      end
      @token = @connection.call('auth.login', login: 'admin', password: 'admin')
    else
      user, password = Credentials.for(@host)
      @token = @connection.call('auth.login', login: user, password: password)
    end
  end

  # Makes the actual API call
  def make_api_call(name, *params)
    params[0][:sessionKey] = @token
    @connection.call(name, *params)
  end
end

# Derived class for an XML-RPC test
class ApiTestXmlrpc < ApiTest
  # Creates a new instance of the XmlrpcClient class, and assigns it to the @connection instance variable.
  #
  # @param host [String] The target host ('server', 'server2', 'server3', ...).
  # @param ssl_verify [Boolean] Whether to verify SSL certificates or not.
  def initialize(host, ssl_verify = true)
    super(host)
    @connection = XmlrpcClient.new(get_target(host).full_hostname, ssl_verify: ssl_verify)
  end

  # Returns a boolean on whether the given attribute is an XMLRPC::DateTime object or not
  #
  # @param attribute [Object] The attribute to check.
  # @return [Boolean] Whether the attribute is an XMLRPC::DateTime object or not.
  def date?(attribute)
    attribute.instance_of?(XMLRPC::DateTime)
  end

  # Returns the current date and time as an XMLRPC::DateTime object.
  #
  # @return [XMLRPC::DateTime] The current date and time as an XMLRPC::DateTime object.
  def date_now
    now = Time.now
    XMLRPC::DateTime.new(now.year, now.month, now.day, now.hour, now.min, now.sec)
  end
end

# Derived class for an HTTP test
class ApiTestHttp < ApiTest
  # It creates a new instance of the HttpClient class.
  #
  # @param host [String] The target host ('server', 'server2', 'server3', ...).
  # @param ssl_verify [Boolean] Whether to verify SSL certificates or not.
  def initialize(host, ssl_verify = true)
    super(host)
    @connection = HttpClient.new(get_target(host).full_hostname, ssl_verify)
  end

  # Attempts to parse a given string as a Date object, to validate it.
  # Returns a boolean on whether it's a string containing a valid Date or not.
  #
  # @param attribute [String] The date object to be parsed.
  # @return [Boolean] Whether the attribute is a valid Date or not.
  def date?(attribute)
    begin
      Date.parse(attribute)
      true
    rescue ArgumentError
      false
    end
  end

  # It returns a string with the current date and time in the format `YYYY-MM-DDTHH:MM:SS.LLL+HHMM`
  #
  # @return [String] The current date and time in the specified format.
  def date_now
    now = Time.now
    now.strftime('%Y-%m-%dT%H:%M:%S.%L%z')
  end
end
