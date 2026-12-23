/*
 * Copyright (c) 2015 SUSE LLC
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
package com.suse.manager.reactor;

import static java.util.stream.Stream.empty;
import static java.util.stream.Stream.of;

import com.redhat.rhn.common.messaging.EventMessage;
import com.redhat.rhn.common.messaging.MessageQueue;
import com.redhat.rhn.domain.server.AnsibleFactory;
import com.redhat.rhn.domain.server.MinionServer;
import com.redhat.rhn.domain.server.MinionServerFactory;
import com.redhat.rhn.frontend.events.TransactionHelper;
import com.redhat.rhn.manager.action.ActionManager;
import com.redhat.rhn.manager.system.SystemManager;
import com.redhat.rhn.taskomatic.TaskomaticApi;
import com.redhat.rhn.taskomatic.TaskomaticApiException;

import com.suse.cloud.CloudPaygManager;
import com.suse.manager.attestation.AttestationManager;
import com.suse.manager.reactor.messaging.ApplyStatesEventMessage;
import com.suse.manager.reactor.messaging.BatchStartedEventMessage;
import com.suse.manager.reactor.messaging.BatchStartedEventMessageAction;
import com.suse.manager.reactor.messaging.ImageDeployedEventMessage;
import com.suse.manager.reactor.messaging.ImageDeployedEventMessageAction;
import com.suse.manager.reactor.messaging.ImageSyncedEventMessage;
import com.suse.manager.reactor.messaging.ImageSyncedEventMessageAction;
import com.suse.manager.reactor.messaging.JobReturnEventMessage;
import com.suse.manager.reactor.messaging.JobReturnEventMessageAction;
import com.suse.manager.reactor.messaging.RefreshGeneratedSaltFilesEventMessage;
import com.suse.manager.reactor.messaging.RefreshGeneratedSaltFilesEventMessageAction;
import com.suse.manager.reactor.messaging.RegisterMinionEventMessage;
import com.suse.manager.reactor.messaging.RegisterMinionEventMessageAction;
import com.suse.manager.reactor.messaging.ResumeTransactionalActionEventMessage;
import com.suse.manager.reactor.messaging.ResumeTransactionalActionEventMessageAction;
import com.suse.manager.reactor.messaging.RunnableEventMessage;
import com.suse.manager.reactor.messaging.RunnableEventMessageAction;
import com.suse.manager.reactor.messaging.SystemIdGenerateEventMessage;
import com.suse.manager.reactor.messaging.SystemIdGenerateEventMessageAction;
import com.suse.manager.reactor.mqtt.MqttEventAction;
import com.suse.manager.reactor.mqtt.MqttPublisherService;
import com.suse.manager.saltboot.PXEEvent;
import com.suse.manager.saltboot.PXEEventMessage;
import com.suse.manager.saltboot.PXEEventMessageAction;
import com.suse.manager.utils.SaltUtils;
import com.suse.manager.webui.services.SaltServerActionService;
import com.suse.manager.webui.services.iface.SaltApi;
import com.suse.manager.webui.services.iface.SystemQuery;
import com.suse.manager.webui.utils.salt.custom.ImageDeployedEvent;
import com.suse.manager.webui.utils.salt.custom.ImageSyncedEvent;
import com.suse.manager.webui.utils.salt.custom.MinionStartupGrains;
import com.suse.manager.webui.utils.salt.custom.SystemIdGenerateEvent;
import com.suse.proxy.event.ProxyBackupEvent;
import com.suse.proxy.event.ProxyBackupEventAction;
import com.suse.proxy.event.ProxyBackupEventMessage;
import com.suse.salt.netapi.datatypes.Event;
import com.suse.salt.netapi.event.BatchStartedEvent;
import com.suse.salt.netapi.event.BeaconEvent;
import com.suse.salt.netapi.event.EventStream;
import com.suse.salt.netapi.event.JobReturnEvent;
import com.suse.salt.netapi.event.MinionStartEvent;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.util.Date;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Salt event reactor.
 */
public class SaltReactor {

    // Logger for this class
    private static final Logger LOG = LogManager.getLogger(SaltReactor.class);

    // Reference to the SaltService instance
    private final SaltApi saltApi;
    private final SystemQuery systemQuery;
    private final SaltServerActionService saltServerActionService;
    private final SaltUtils saltUtils;
    private final CloudPaygManager paygMgr;
    private final AttestationManager attestationMgr;

    // The event stream object
    private EventStream eventStream;

    private PGEventListener listener;

    // Indicate that the reactor has been stopped
    private volatile boolean isStopped = false;

    // The thread that initializes the event stream connection asynchronously
    private Thread initializerThread;

    private TaskomaticApi taskomaticApi = new TaskomaticApi();

    /**
     * Processing salt events
     * @param saltApiIn instance to talk to salt
     * @param systemQueryIn instance to get system information.
     * @param saltServerActionServiceIn the salt server action sevice
     * @param saltUtilsIn the salt utils
     * @param paygMgrIn the payg manager
     * @param attestationMgrIn the attestation manager
     */
    public SaltReactor(SaltApi saltApiIn, SystemQuery systemQueryIn, SaltServerActionService saltServerActionServiceIn,
                       SaltUtils saltUtilsIn, CloudPaygManager paygMgrIn, AttestationManager attestationMgrIn) {
        this.saltApi = saltApiIn;
        this.systemQuery = systemQueryIn;
        this.saltServerActionService = saltServerActionServiceIn;
        this.saltUtils = saltUtilsIn;
        this.paygMgr = paygMgrIn;
        this.attestationMgr = attestationMgrIn;
    }

    /**
     * Start the salt reactor.
     */
    public void start() {
        // Configure message queue to handle minion registrations
        MessageQueue.registerAction(new RegisterMinionEventMessageAction(systemQuery, saltApi, paygMgr, attestationMgr),
                RegisterMinionEventMessage.class);
        MessageQueue.registerAction(new JobReturnEventMessageAction(saltServerActionService, saltUtils),
                JobReturnEventMessage.class);
        MessageQueue.registerAction(
                new ResumeTransactionalActionEventMessageAction(saltServerActionService),
                ResumeTransactionalActionEventMessage.class);
        MessageQueue.registerAction(new RefreshGeneratedSaltFilesEventMessageAction(),
                RefreshGeneratedSaltFilesEventMessage.class);
        MessageQueue.registerAction(new RunnableEventMessageAction(),
                RunnableEventMessage.class);
        MessageQueue.registerAction(new SystemIdGenerateEventMessageAction(systemQuery),
                SystemIdGenerateEventMessage.class);
        MessageQueue.registerAction(new ImageDeployedEventMessageAction(systemQuery),
                ImageDeployedEventMessage.class);
        MessageQueue.registerAction(new BatchStartedEventMessageAction(),
                BatchStartedEventMessage.class);
        MessageQueue.registerAction(new ImageSyncedEventMessageAction(),
                ImageSyncedEventMessage.class);
        MessageQueue.registerAction(new PXEEventMessageAction(),
                PXEEventMessage.class);
        MessageQueue.registerAction(new ProxyBackupEventAction(saltApi), ProxyBackupEventMessage.class);

        /*
         * ApplyStatesEventMessage => ApplyStatesEventMessageAction() is registered in
         * MessageQueue.configureDefaultActions as it is also used in taskomatic.
         */

        // Registered last on purpose. ActionExecutor runs the handlers for a
        // message in registration order, each inside its own transaction, so
        // registering this first would announce an event before the handler
        // that actually persists the change had run. Running last means the
        // preceding handler has finished. ActionExecutor logs a handler failure
        // and carries on, so the event is still sent if that handler failed.
        // For ApplyStatesEventMessage the persisting handler is registered in
        // MessageQueue.configureDefaultActions, which RhnServletListener calls
        // before saltReactor.start(), so it still precedes this one.
        MqttPublisherService mqttPublisherService = MqttPublisherService.getInstance();
        if (mqttPublisherService != null) {
            MqttEventAction mqttEventAction = new MqttEventAction(mqttPublisherService);

            MessageQueue.registerAction(mqttEventAction, RegisterMinionEventMessage.class);
            MessageQueue.registerAction(mqttEventAction, ApplyStatesEventMessage.class);
            MessageQueue.registerAction(mqttEventAction, JobReturnEventMessage.class);
            MessageQueue.registerAction(mqttEventAction, ImageDeployedEventMessage.class);
            MessageQueue.registerAction(mqttEventAction, BatchStartedEventMessage.class);
        }

        MessageQueue.publish(new RefreshGeneratedSaltFilesEventMessage());

        startEventStreamAsynchronously();
    }

    /**
     * Set the taskomatic api instance.
     * @param taskomaticApiIn the taskomatic api
     */
    public void setTaskomaticApi(TaskomaticApi taskomaticApiIn) {
        this.taskomaticApi = taskomaticApiIn;
    }

    /**
     * Start the salt reactor connection asynchronously, waiting for Taskomatic to be responsive first.
     */
    private void startEventStreamAsynchronously() {
        if (initializerThread != null && initializerThread.isAlive()) {
            return;
        }
        initializerThread = new Thread(() -> {
            int retries = 0;
            while (!isStopped && !taskomaticApi.isRunning()) {
                if (retries == 24) {
                    LOG.error("Taskomatic API is not online after 2 minutes. Still waiting...");
                }
                else {
                    LOG.info("Waiting for Taskomatic API to become online before connecting to the Salt event bus...");
                }
                try {
                    Thread.sleep(5000L);
                }
                catch (InterruptedException e) {
                    LOG.error("Interrupted while waiting for Taskomatic API to start", e);
                    Thread.currentThread().interrupt();
                    return;
                }
                retries++;
            }
            if (!isStopped) {
                LOG.info("Taskomatic API is online. Connecting to the Salt event bus...");
                // this thread has its own Hibernate session, which must be committed and closed
                TransactionHelper.handlingTransaction(this::connectToEventStream,
                        e -> LOG.error("Unable to connect to the Salt event bus", e));
            }
        }, "salt-event-stream-initializer");
        initializerThread.start();
    }

    /**
     * Stop the salt reactor.
     */
    public void stop() {
        isStopped = true;
        if (initializerThread != null) {
            initializerThread.interrupt();
        }
        if (eventStream != null) {
            eventStream.removeEventListener(listener);
            try {
                eventStream.close();
            }
            catch (IOException e) {
                LOG.error("Error closing event stream", e);
            }
        }
    }

    /**
     * Attempts reconnection to the event stream should it be closed for unexpected reasons.
     */
    public void eventStreamClosed() {
        if (!isStopped) {
            LOG.warn("Reconnecting to the Salt event bus...");
            TransactionHelper.handlingTransaction(this::connectToEventStream,
                    e -> LOG.error("Unable to connect to the Salt event bus", e));
        }
    }

    /**
     * Connect to Salt Event stream; if not connected, retry connections with
     * timeout.
     */
    public void connectToEventStream() {
        listener = new PGEventListener(this::eventStreamClosed, this::eventToMessages);
        eventStream = saltApi.getEventStream();
        eventStream.addEventListener(listener);
    }

    private Stream<EventMessage> eventToMessages(Event event) {
        // Setup handlers for different event types
        return MinionStartEvent.parse(event).map(this::eventToMessages).orElseGet(() ->
               JobReturnEvent.parse(event).map(this::eventToMessages).orElseGet(() ->
               BatchStartedEvent.parse(event).map(this::eventToMessages).orElseGet(() ->
               SystemIdGenerateEvent.parse(event).map(this::eventToMessages).orElseGet(() ->
               ImageDeployedEvent.parse(event).map(this::eventToMessages).orElseGet(() ->
               ImageSyncedEvent.parse(event).map(this::eventToMessages).orElseGet(() ->
               PXEEvent.parse(event).map(this::eventToMessages).orElseGet(() ->
               BeaconEvent.parse(event).map(this::eventToMessages).orElseGet(() ->
               ProxyBackupEvent.parse(event).map(this::eventToMessages).orElse(
               empty()
        )))))))));
    }

    /**
     * Trigger handling of batch started events.
     *
     * @param batchStartedEvent the batch started event as we get it from salt
     * @return event handler runnable
     */
    private Stream<EventMessage> eventToMessages(BatchStartedEvent batchStartedEvent) {
        return of(new BatchStartedEventMessage(batchStartedEvent));
    }

    /**
     * Trigger handling of systemid generate event.
     *
     * @param systemIdGenerateEvent the suse/systemid/generate event as we get it from salt
     * @return event handler runnable
     */
    private Stream<EventMessage> eventToMessages(SystemIdGenerateEvent systemIdGenerateEvent) {
        if (LOG.isDebugEnabled()) {
            LOG.debug("Generate systemid file for minion: {}", systemIdGenerateEvent.getData().get("id"));
        }
        return of(new SystemIdGenerateEventMessage((String) systemIdGenerateEvent.getData().get("id")));
    }

    /**
     * Trigger ImageDeployed events.
     *
     * @param imageDeployedEvent image deployed event
     * @return event handler runnable
     */
    private Stream<EventMessage> eventToMessages(ImageDeployedEvent imageDeployedEvent) {
        return of(new ImageDeployedEventMessage(imageDeployedEvent));
    }

    /**
     * Trigger ImageSynced events.
     *
     * @param imageSyncedEvent image deployed event
     * @return event handler runnable
     */
    private Stream<EventMessage> eventToMessages(ImageSyncedEvent imageSyncedEvent) {
        return of(new ImageSyncedEventMessage(imageSyncedEvent));
    }

    /**
     * Trigger registration on minion start events.
     *
     * @param minionStartEvent minion start event
     * @return event handler runnable
     */
    private Stream<EventMessage> eventToMessages(MinionStartEvent minionStartEvent) {
        String minionId = (String) minionStartEvent.getData().get("id");
        Optional<MinionStartupGrains> startupGrains = minionStartEvent.getStartUpGrains(MinionStartupGrains.class);
        if (LOG.isDebugEnabled()) {
            LOG.debug("Trigger start and registration for minion: {}", minionId);
        }
        return of(
            new RegisterMinionEventMessage(minionId, startupGrains)
        );
    }

    /**
     * Trigger handling of job return events.
     *
     * @param jobReturnEvent the job return event as we get it from salt
     * @return event handler runnable
     */
    private Stream<EventMessage> eventToMessages(JobReturnEvent jobReturnEvent) {
        return of(new JobReturnEventMessage(jobReturnEvent));
    }

    /**
     * Trigger handling of beacon events
     *
     * @param beaconEvent beacon event
     * @return event handler runnable
     * Public only for unit tests.
     */
    public Stream<EventMessage> eventToMessages(BeaconEvent beaconEvent) {
        if (beaconEvent.getBeacon().equals("pkgset") && beaconEvent.getAdditional().equals("changed")) {
            return of(
                    new RunnableEventMessage("ZypperEvent.PackageSetChanged",
                            () -> MinionServerFactory.findByMinionId(beaconEvent.getMinionId())
                                    .ifPresent(minionServer -> {
                        try {
                            ActionManager.schedulePackageRefresh(Optional.empty(), minionServer, new Date());
                        }
                        catch (TaskomaticApiException e) {
                            LOG.error("Could not schedule package refresh for minion: {}",
                                    minionServer.getMinionId(), e);
                        }
                    }))
            );
        }
        else if (beaconEvent.getBeacon().equals("reboot_info")) {
            Optional<MinionServer> minion = MinionServerFactory.findByMinionId(beaconEvent.getMinionId());
            minion.ifPresent(
                m -> {
                    Boolean rebootRequired = (Boolean) beaconEvent.getData().get("reboot_needed");
                    Date rebootRequiredAfter = Optional.ofNullable(rebootRequired)
                                                       .map(s -> Boolean.TRUE.equals(s) ? new Date() : null)
                                                       .orElse(null);
                    m.setRebootRequiredAfter(rebootRequiredAfter);
                    SystemManager.updateSystemOverview(m);
                }
            );
        }
        else if (beaconEvent.getBeacon().equals("inotify")) {
            String path = beaconEvent.getAdditional();
            if (StringUtils.isBlank(path)) {
                LOG.debug("Received inotify beacon event with empty path string for minion '{}'",
                    beaconEvent.getMinionId());
                return empty();
            }

            Optional<MinionServer> minion = MinionServerFactory.findByMinionId(beaconEvent.getMinionId());
            minion.ifPresent(m -> {
                if (AnsibleFactory.lookupAnsibleInventoryPath(m.getId(), path).isPresent()) {
                    // Schedule retrieval of minions from changed inventory
                    try {
                        ActionManager.scheduleInventoryRefresh(m, path);
                    }
                    catch (TaskomaticApiException e) {
                        LOG.error("Could not schedule Ansible inventory refresh for minion: {}",
                                m.getMinionId(), e);
                    }
                }
                else {
                    LOG.warn("Inventory path '{}' is not configured in suseAnsiblePath for minion '{}'",
                            path, m.getMinionId());
                }
            });
        }
        return empty();
    }

    private Stream<EventMessage> eventToMessages(PXEEvent pxeEvent) {
        return of(new PXEEventMessage(pxeEvent));
    }
    private Stream<EventMessage> eventToMessages(ProxyBackupEvent proxyEvent) {
        return of(new ProxyBackupEventMessage(proxyEvent));
    }
}
