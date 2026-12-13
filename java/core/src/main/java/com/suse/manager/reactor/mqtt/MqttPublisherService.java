/*
 * Copyright (c) 2026 SUSE LLC
 *
 * This software is licensed to you under the GNU General Public License,
 * version 2 (GPLv2). There is NO WARRANTY for this software, express or
 * implied, including the implied warranties of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. You should have received a copy of GPLv2
 * along with this software; if not, see
 * http://www.gnu.org/licenses/old-licenses/gpl-2.0.txt.
 *
 * SPDX-License-Identifier: GPL-2.0-only
 *
 * Red Hat trademarks are not licensed under GPLv2. No permission is
 * granted to use or replicate Red Hat trademarks that are incorporated
 * in this software or its documentation.
 */
package com.suse.manager.reactor.mqtt;

import com.redhat.rhn.common.conf.ConfigDefaults;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.paho.client.mqttv3.DisconnectedBufferOptions;
import org.eclipse.paho.client.mqttv3.IMqttToken;
import org.eclipse.paho.client.mqttv3.MqttAsyncClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Asynchronous MQTT Publisher Service for broadcasting Uyuni events.
 *
 * Uses Eclipse Paho's {@link MqttAsyncClient} to publish structured JSON
 * event payloads to a Mosquitto MQTT broker without blocking the reactor
 * event pipeline.
 */
public class MqttPublisherService {

    private static final Logger LOG = LogManager.getLogger(MqttPublisherService.class);

    private static final String DEFAULT_BROKER_URL = "tcp://mosquitto:1883";
    private static final String DEFAULT_TOPIC_PREFIX = "uyuni/localhost";
    private static final String CLIENT_ID_PREFIX = "uyuni-publisher-";
    private static final int CONNECTION_TIMEOUT_SECONDS = 15;
    private static final int KEEP_ALIVE_INTERVAL_SECONDS = 60;
    private static final int CONNECT_WAIT_MS = 10000;
    private static final int DISCONNECT_WAIT_MS = 5000;
    private static final int DEFAULT_QUEUE_LIMIT = 10000;

    private static final DateTimeFormatter UTC_TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    private static final AtomicReference<MqttPublisherService> INSTANCE = new AtomicReference<>();

    private final String brokerUrl;
    private final String clientId;
    private final String topicPrefix;
    private final String username;
    private final String password;
    private final Set<String> enabledEvents;
    private final Gson gson;
    private final ExecutorService executorService;
    private final int qos;
    private final int queueLimit;

    // Created once on the publisher thread and reused, also for reconnecting:
    // a second client with the same ID would keep disconnecting the first.
    private volatile MqttAsyncClient client;
    private boolean isConnecting = false;

    /**
     * Returns the global instance of the publisher service.
     * @return the active MqttPublisherService instance, or null if not initialized
     */
    public static MqttPublisherService getInstance() {
        return INSTANCE.get();
    }

    /**
     * Sets the global instance of the publisher service.
     * @param instanceIn the instance to set
     */
    public static void setInstance(MqttPublisherService instanceIn) {
        INSTANCE.set(instanceIn);
    }

    /**
     * Whether MQTT publishing has been turned on by the administrator.
     *
     * <p>Publishing is off unless {@code uyuni.mqtt.enabled} is set to {@code true}.
     * Constructing the service opens a connection and starts a background executor,
     * so a server that does not use MQTT should not pay for either.</p>
     *
     * @return true when the feature is explicitly enabled
     */
    public static boolean isEnabled() {
        return Boolean.parseBoolean(System.getProperty("uyuni.mqtt.enabled", "false"));
    }

    /**
     * Default constructor using standard broker URL from system property
     * {@code uyuni.mqtt.broker.url} or {@code tcp://mosquitto:1883}.
     */
    public MqttPublisherService() {
        this(System.getProperty("uyuni.mqtt.broker.url", DEFAULT_BROKER_URL));
    }

    /**
     * Parameterized constructor.
     * @param brokerUrlIn the MQTT broker URL (e.g. tcp://hostname:1883)
     */
    public MqttPublisherService(String brokerUrlIn) {
        this.brokerUrl = brokerUrlIn;
        this.clientId = CLIENT_ID_PREFIX + UUID.randomUUID().toString().substring(0, 8);
        this.topicPrefix = resolveFqdn();
        this.username = System.getProperty("uyuni.mqtt.broker.username", System.getenv("UYUNI_MQTT_BROKER_USERNAME"));
        this.password = System.getProperty("uyuni.mqtt.broker.password", System.getenv("UYUNI_MQTT_BROKER_PASSWORD"));

        String enabledEventsProp = System.getProperty("uyuni.mqtt.events.enabled");
        if (enabledEventsProp != null && !enabledEventsProp.trim().isEmpty()) {
            this.enabledEvents = new HashSet<>();
            for (String event : enabledEventsProp.split(",")) {
                this.enabledEvents.add(event.trim().toLowerCase());
            }
        }
        else {
            this.enabledEvents = null;
        }

        // The trailing 'Z' in the pattern is a literal, so the value has to be
        // formatted in UTC explicitly. GsonBuilder.setDateFormat(String) would
        // use the JVM default zone and label the result as UTC regardless.
        this.gson = new GsonBuilder()
                .registerTypeAdapter(Date.class, (JsonSerializer<Date>) (src, type, context) ->
                        new JsonPrimitive(UTC_TIMESTAMP.format(src.toInstant())))
                .create();

        int qosVal = 1;
        try {
            qosVal = Integer.parseInt(System.getProperty("uyuni.mqtt.qos", "1"));
            if (qosVal < 0 || qosVal > 2) {
                LOG.warn("Invalid QoS value configured: {}. Defaulting to 1.", qosVal);
                qosVal = 1;
            }
        }
        catch (NumberFormatException e) {
            LOG.warn("Invalid QoS format. Defaulting to 1.");
        }
        this.qos = qosVal;

        int limit = DEFAULT_QUEUE_LIMIT;
        try {
            limit = Integer.parseInt(System.getProperty("uyuni.mqtt.queue.limit",
                    String.valueOf(DEFAULT_QUEUE_LIMIT)));
            if (limit < 1) {
                LOG.warn("Invalid queue limit configured: {}. Defaulting to {}.", limit, DEFAULT_QUEUE_LIMIT);
                limit = DEFAULT_QUEUE_LIMIT;
            }
        }
        catch (NumberFormatException e) {
            LOG.warn("Invalid queue limit format. Defaulting to {}.", DEFAULT_QUEUE_LIMIT);
        }
        this.queueLimit = limit;

        final int finalQueueLimit = queueLimit;
        this.executorService = new ThreadPoolExecutor(
                1, 1, 0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(finalQueueLimit),
                r -> {
                    Thread t = new Thread(r, "mqtt-publisher-thread");
                    t.setDaemon(true);
                    return t;
                },
                new ThreadPoolExecutor.DiscardOldestPolicy() {
                    @Override
                    public void rejectedExecution(Runnable r, ThreadPoolExecutor e) {
                        if (e.isShutdown()) {
                            LOG.debug("MQTT publisher is shut down. Dropping publication task.");
                            return;
                        }
                        LOG.warn("MQTT publication queue is full (limit: {}). " +
                                "Dropping oldest publication task.", finalQueueLimit);
                        super.rejectedExecution(r, e);
                    }
                }
        );

        LOG.info("Initializing MqttPublisherService with broker: {}, " +
                "client ID: {}, topic prefix: {}",
                this.brokerUrl, this.clientId, this.topicPrefix);
        connectAsync();
        setInstance(this);
    }

    /**
     * Resolve the server FQDN for use in topic naming.
     * Falls back to {@code DEFAULT_TOPIC_PREFIX} on failure.
     * @return the topic prefix in the form "uyuni/fqdn"
     */
    private static String resolveFqdn() {
        // The configured hostname is the server's real FQDN and is what consumers
        // expect in the topic. Asking the network stack instead returns the
        // container-internal name on a containerised install, which is the only
        // supported deployment, so every server would answer
        // "uyuni-server.mgr.internal" and collide on a shared broker.
        String configured = ConfigDefaults.get().getHostname();
        if (configured != null && !configured.trim().isEmpty() && !"localhost".equals(configured)) {
            LOG.info("Using configured server FQDN for MQTT topics: {}", configured);
            return "uyuni/" + configured;
        }

        try {
            String fqdn = InetAddress.getLocalHost().getCanonicalHostName();
            LOG.info("Resolved server FQDN for MQTT topics: {}", fqdn);
            return "uyuni/" + fqdn;
        }
        catch (UnknownHostException e) {
            LOG.warn("Unable to resolve server FQDN, using default " +
                    "topic prefix: {}", DEFAULT_TOPIC_PREFIX, e);
            return DEFAULT_TOPIC_PREFIX;
        }
    }

    /**
     * Returns the FQDN-based topic prefix (e.g. "uyuni/uyuni.example.com").
     * @return the topic prefix string
     */
    public String getTopicPrefix() {
        return topicPrefix;
    }

    /**
     * Returns the MQTT broker username. Package private: the credentials are
     * only read by this class and its tests.
     * @return the username
     */
    String getUsername() {
        return username;
    }

    /**
     * Returns the MQTT broker password. Package private so the credential is
     * not exposed outside this package.
     * @return the password
     */
    String getPassword() {
        return password;
    }

    /**
     * Checks if a given topic is enabled for publishing.
     * @param topic the target topic string
     * @return true if the event is enabled (or no config filter is set), false otherwise
     */
    public boolean isEventEnabled(String topic) {
        if (enabledEvents == null) {
            return true;
        }
        String suffix = topic;
        if (topic.startsWith(topicPrefix + "/")) {
            suffix = topic.substring(topicPrefix.length());
        }
        if (suffix.startsWith("/")) {
            suffix = suffix.substring(1);
        }
        String dotFormat = suffix.replace('/', '.').toLowerCase();
        String slashFormat = suffix.toLowerCase();
        return enabledEvents.contains(dotFormat) || enabledEvents.contains(slashFormat);
    }

    /**
     * Establish connection to the MQTT broker asynchronously.
     */
    // The client is deliberately not closed here: it is kept for the lifetime of
    // the service and closed in shutdown(). A try-with-resources would close it
    // as soon as the connection was established.
    @SuppressWarnings("java:S2093")
    private synchronized void connectAsync() {
        if (isConnecting || executorService.isShutdown() || (client != null && client.isConnected())) {
            return;
        }

        isConnecting = true;
        executorService.submit(() -> {
            try {
                LOG.info("Connecting to MQTT broker at {}...", brokerUrl);
                if (client == null) {
                    client = new MqttAsyncClient(brokerUrl, clientId, new MemoryPersistence());
                    // Keeps events published while Paho reconnects after a lost connection
                    DisconnectedBufferOptions buffer = new DisconnectedBufferOptions();
                    buffer.setBufferEnabled(true);
                    buffer.setBufferSize(queueLimit);
                    buffer.setDeleteOldestMessages(true);
                    client.setBufferOpts(buffer);
                }

                MqttConnectOptions options = new MqttConnectOptions();
                options.setCleanSession(true);
                options.setAutomaticReconnect(true);
                options.setConnectionTimeout(CONNECTION_TIMEOUT_SECONDS);
                options.setKeepAliveInterval(KEEP_ALIVE_INTERVAL_SECONDS);

                if (username != null && !username.trim().isEmpty()) {
                    options.setUserName(username);
                    if (password != null) {
                        options.setPassword(password.toCharArray());
                    }
                }

                IMqttToken token = client.connect(options);
                token.waitForCompletion(CONNECT_WAIT_MS);
                LOG.info("Successfully connected to MQTT broker: {}", brokerUrl);
            }
            catch (MqttException e) {
                LOG.error("Failed to connect to MQTT broker: {}",
                        e.getMessage(), e);
            }
            finally {
                synchronized (MqttPublisherService.this) {
                    isConnecting = false;
                }
            }
        });
    }

    /**
     * Publish an event payload to a topic asynchronously.
     * @param topic target MQTT topic
     * @param payload the structured Java object to serialize and send
     */
    public void publish(final String topic, final Object payload) {
        if (!isEventEnabled(topic)) {
            LOG.debug("MQTT event publication skipped because it is not enabled: {}", topic);
            return;
        }
        executorService.submit(() -> {
            try {
                if (client == null) {
                    LOG.warn("MQTT client not created yet. Attempting to connect " +
                            "and skipping publish to: {}", topic);
                    connectAsync();
                    return;
                }

                // Wrap payload with standard envelope metadata
                Map<String, Object> envelope = new HashMap<>();
                envelope.put("eventId", UUID.randomUUID().toString());
                envelope.put("timestamp", new Date());
                envelope.put("topic", topic);
                envelope.put("data", payload);

                String jsonPayload = gson.toJson(envelope);
                MqttMessage message = new MqttMessage(
                        jsonPayload.getBytes(StandardCharsets.UTF_8));
                message.setQos(this.qos);

                try {
                    // While Paho reconnects after a lost connection the message is buffered
                    client.publish(topic, message);
                }
                catch (MqttException e) {
                    if (e.getReasonCode() != MqttException.REASON_CODE_CLIENT_NOT_CONNECTED) {
                        throw e;
                    }
                    // Paho only reconnects by itself once a connection has succeeded
                    LOG.warn("MQTT client not connected. Attempting to connect " +
                            "and skipping publish to: {}", topic);
                    connectAsync();
                    return;
                }
                // Payloads can carry minion IDs and management keys, so they stay at debug.
                LOG.debug("MQTT message published to {}: {}",
                        topic, jsonPayload);
            }
            catch (Exception e) {
                LOG.error("Error publishing MQTT message to topic {}: {}",
                        topic, e.getMessage(), e);
            }
        });
    }

    /**
     * Clean shutdown of the executor service and MQTT client.
     */
    public void shutdown() {
        LOG.info("Shutting down MqttPublisherService...");
        INSTANCE.compareAndSet(this, null);
        executorService.shutdown();
        try {
            // A connect attempt in progress must finish before the client is closed,
            // otherwise it could create a client after this method has returned.
            if (!executorService.awaitTermination(CONNECT_WAIT_MS + DISCONNECT_WAIT_MS, TimeUnit.MILLISECONDS)) {
                executorService.shutdownNow();
            }
        }
        catch (InterruptedException e) {
            executorService.shutdownNow();
            Thread.currentThread().interrupt();
        }
        if (client != null) {
            try {
                if (client.isConnected()) {
                    IMqttToken token = client.disconnect();
                    token.waitForCompletion(DISCONNECT_WAIT_MS);
                }
                client.close();
            }
            catch (MqttException e) {
                LOG.error("Error during MQTT client shutdown: {}",
                        e.getMessage(), e);
            }
        }
    }
}
