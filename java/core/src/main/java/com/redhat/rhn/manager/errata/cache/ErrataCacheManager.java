/*
 * Copyright (c) 2009--2015 Red Hat, Inc.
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
package com.redhat.rhn.manager.errata.cache;

import com.redhat.rhn.common.db.datasource.CallableMode;
import com.redhat.rhn.common.db.datasource.DataResult;
import com.redhat.rhn.common.db.datasource.ModeFactory;
import com.redhat.rhn.common.db.datasource.Row;
import com.redhat.rhn.common.db.datasource.WriteMode;
import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.common.messaging.MessageQueue;
import com.redhat.rhn.domain.channel.Channel;
import com.redhat.rhn.domain.channel.ChannelFactory;
import com.redhat.rhn.domain.errata.AdvisoryStatus;
import com.redhat.rhn.domain.errata.Errata;
import com.redhat.rhn.domain.errata.ErrataFactory;
import com.redhat.rhn.domain.org.Org;
import com.redhat.rhn.frontend.dto.ErrataCacheDto;
import com.redhat.rhn.frontend.events.UpdateErrataCacheEvent;
import com.redhat.rhn.manager.errata.ErrataManager;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Date;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * ErrataCacheFactory
 */
public class ErrataCacheManager extends HibernateFactory {

    private static Logger log = LogManager.getLogger(ErrataCacheManager.class);

    private ErrataCacheManager() {
        super();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected Logger getLogger() {
        return log;
    }

    /**
     * Returns the server count that are in the queue for the given org.
     * @param org Org whose server count is sought.
     * @return the server count that are in the queue for the given org.
     */
    public static int countServersInQueue(Org org) {
        if (org == null) {
            return 0;
        }
        HashMap<String, Object> params = new HashMap<>();
        params.put("org_id", org.getId());
        DataResult<Row> dr = executeSelectMode("ErrataCache_queries",
                "count_servers_in_errata_cache_queue", params);
        if (dr.isEmpty()) {
            return 0;
        }
        Long cnt = (Long) dr.get(0).get("num_items");
        return (cnt != null) ? cnt.intValue() : 0;
    }

    /**
     * Deletes all the ErrataCache items for the given org.
     * @param org Org whose errata cache queue should be emptied.
     * @return number of rows affected.
     */
    public static int deleteErrataCacheQueue(Org org) {
        WriteMode m = ModeFactory.getWriteMode("ErrataCache_queries",
                "delete_errata_cache_queue");
        Map<String, Object> params = new HashMap<>();
        params.put("org_id", org.getId());
        return m.executeUpdate(params);
    }

    /**
     * Returns all Server ids for the given org.
     * @param org Org
     * @return all Server ids for the given org.
     */
    public static DataResult<Row> allServerIdsForOrg(Org org) {
        HashMap<String, Object> params = new HashMap<>();
        params.put("org_id", org.getId());
        return executeSelectMode("ErrataCache_queries",
                "all_serverids_for_org", params);
    }

    /**
     * Returns packages needing updates for the given server id.
     * @param sid Server Id.
     * @return packages needing updates for the given server id.
     */
    public static DataResult<ErrataCacheDto> packagesNeedingUpdates(Long sid) {
        return executeSelectMode("ErrataCache_queries", "packages_needing_updates", Map.of("server_id", sid));
    }

    /**
     * Deletes a record from rhnServerNeededCache.
     * @param sid Server Id
     * @param errataId Errata Id
     * @param packageId Package Id
     * @return number of rows affected.
     */
    public static int deleteNeededCache(Long sid, Long errataId,
            Long packageId) {
        if (errataId != null) {
            WriteMode m = ModeFactory.getWriteMode("ErrataCache_queries",
                    "delete_needed_cache");
            Map<String, Object> params = new HashMap<>();
            params.put("server_id", sid);
            params.put("errata_id", errataId);
            params.put("package_id", packageId);
            return m.executeUpdate(params);
        }
        WriteMode m = ModeFactory.getWriteMode("ErrataCache_queries",
                "delete_needed_cache_null_errata");
        Map<String, Object> params = new HashMap<>();
        params.put("server_id", sid);
        params.put("package_id", packageId);
        return m.executeUpdate(params);
    }

    /**
     * Delete all records from rhnServerNeededCache for the server provided.
     * @param sid Server Id
     * @return number of rows affected.
     */
    public static int deleteNeededCache(Long sid) {
        WriteMode m = ModeFactory.getWriteMode("ErrataCache_queries",
                "delete_needed_cache_all");
        Map<String, Object> params = new HashMap<>();
        params.put("server_id", sid);
        return m.executeUpdate(params);
    }

    /**
     * Inserts record into NeededErrata cache table
     * @param sid Server Id
     * @param eid Errata Id
     * @param pid Package Id
     * @return number of rows affected.
     */
    public static int insertNeededErrataCache(Long sid, Long eid, Long pid) {
        WriteMode m = ModeFactory.getWriteMode("ErrataCache_queries",
                "insert_needed_errata_cache");
        Map<String, Object> params = new HashMap<>();
        params.put("server_id", sid);
        params.put("errata_id", eid);
        params.put("package_id", pid);
        return m.executeUpdate(params);
    }

    /**
     * Deletes record from NeededErrata cache table. If the Errata Id is null,
     * all errata cache for the server will be deleted.
     * @param sid Server Id
     * @param eid Errata Id
     * @return number of rows affected.
     */
    public static int deleteNeededErrataCache(Long sid, Long eid) {
        if (eid != null) {
            WriteMode m = ModeFactory.getWriteMode("ErrataCache_queries",
                    "delete_needed_errata_cache");
            Map<String, Object> params = new HashMap<>();
            params.put("server_id", sid);
            params.put("errata_id", eid);
            return m.executeUpdate(params);
        }
        WriteMode m = ModeFactory.getWriteMode("ErrataCache_queries",
                "delete_needed_errata_cache_null_errata");
        Map<String, Object> params = new HashMap<>();
        params.put("server_id", sid);
        return m.executeUpdate(params);
    }

    /**
     * Delete all records from NeededErrata cache for the server provided.
     * errata cache for the server will be deleted.
     * @param sid Server Id
     * @return number of rows affected.
     */
    public static int deleteNeededErrataCache(Long sid) {
        WriteMode m = ModeFactory.getWriteMode("ErrataCache_queries",
                "delete_needed_errata_cache_all");
        Map<String, Object> params = new HashMap<>();
        params.put("server_id", sid);
        return m.executeUpdate(params);
    }

    /**
     * Asynchronusly updates the errata caches for the channels passed in.
     * Deletes the entire cache for All servers in the channel VERY INEFFICIENT
     * @param channelIdsToUpdate - channel IDs (Long) that need their errata
     * caches updated
     */
    public static void updateCacheForChannelsAsync(List<Long> channelIdsToUpdate) {
        UpdateErrataCacheEvent uece = new UpdateErrataCacheEvent(
                UpdateErrataCacheEvent.TYPE_CHANNEL);
        uece.setChannels(channelIdsToUpdate);
        MessageQueue.publish(uece);
    }

    /**
     * Asynchronusly updates the errata caches for the channels passed in.
     * Deletes the entire cache for All servers in the channel VERY INEFFICIENT
     * @param channelsToUpdate - Channels that need their errata caches updated
     */
    public static void updateCacheForChannelsAsync(Set<Channel> channelsToUpdate) {
        log.debug("updateErrataCacheForChannelsAsync");
        List<Long> channels = new LinkedList<>();
        for (Channel c : channelsToUpdate) {
            channels.add(c.getId());
        }
        updateCacheForChannelsAsync(channels);
    }

    /**
     * Asynchronusly updates the errata caches for the channels passed in.
     *
     * @param channelIdsToUpdate - channel IDs (Long) that need their errata
     * caches updated
     * @param errata the errata to update the cache for
     */
    public static void insertCacheForChannelErrataAsync(List<Long> channelIdsToUpdate,
            Errata errata) {
        insertCacheForChannelErrataAsync(channelIdsToUpdate, errata.getId());
    }

    /**
     * Asynchronusly updates the errata caches for the channels passed in.
     *
     * @param channelIdsToUpdate - channel IDs (Long) that need their errata
     * caches updated
     * @param errataId the errata to update the cache for
     */
    public static void insertCacheForChannelErrataAsync(List<Long> channelIdsToUpdate,
            Long errataId) {
        UpdateErrataCacheEvent uece = new UpdateErrataCacheEvent(
                UpdateErrataCacheEvent.TYPE_CHANNEL_ERRATA);
        uece.setChannels(channelIdsToUpdate);
        uece.setErrataId(errataId);
        MessageQueue.publish(uece);
    }

    /**
     * Adds specified errata to a set of channels, inserting appropriate cache entries and replacing channel
     * notifications.
     * @param channelsToUpdate - channel that need their errata
     * caches updated
     * @param errata the errata to update the cache for. Assumes the errata is published
     */
    public static void addErrataRefreshing(Set<Channel> channelsToUpdate, Errata errata) {
        Long errataId = errata.getId();
        for (Channel channel : channelsToUpdate) {
            Long channelId = channel.getId();

            // Using native query to avoid loading the whole Channel.erratas collection
            ChannelFactory.addErrataToChannel(Set.of(errataId), channelId);
            refreshErrataCache(channelId, errataId);
        }
    }

    /**
     * Inserts the cache entries and replaces the channel notifications for an errata which is already part of a
     * channel
     * @param channelId the channel the errata was added to
     * @param errataId ID of the errata to update the cache for. Assumes the errata is published
     */
    public static void refreshErrataCache(Long channelId, Long errataId) {
        insertCacheForChannelErrata(channelId, errataId);
        ErrataManager.replaceChannelNotifications(errataId, channelId, new Date());
    }

    /**
     * Inserts the cache entries for an errata which is already part of a channel, without touching the
     * notifications of the errata
     * @param channelId the channel the errata was added to
     * @param errataId ID of the errata to insert the cache for. Assumes the errata is published
     */
    public static void insertCacheForChannelErrata(Long channelId, Long errataId) {
        List<Long> pids = ErrataFactory.listErrataChannelPackages(channelId, errataId);
        ErrataCacheManager.insertCacheForChannelPackages(channelId, errataId, pids);
    }


    /**
     * Asynchronusly updates the errata caches for the channels passed in.
     *
     * @param channelIdsToUpdate - channel IDs (Long) that need their errata
     * caches updated
     * @param packageIds list of package ids to insert cache entries for
     */
    public static void insertCacheForChannelPackagesAsync(
            List<Long> channelIdsToUpdate, List<Long> packageIds) {
        if (packageIds.isEmpty()) {
            return;
        }
        UpdateErrataCacheEvent uece = new UpdateErrataCacheEvent(
                UpdateErrataCacheEvent.TYPE_CHANNEL_ERRATA);
        uece.setChannels(channelIdsToUpdate);
        uece.setErrataId(null);
        uece.setPackageIds(packageIds);
        MessageQueue.publish(uece);
    }

    /**
     * Insert the new cache entries for a list of packages
     * @param cid the channel where packages were added to
     * @param eid the errata that 'pushed' these packages (can be null
     * @param pids the list of pids that were pushed.
     */
    public static void insertCacheForChannelPackages(Long cid, Long eid,
            List<Long> pids) {
        if (pids.isEmpty()) {
            return;
        }
        int count = 0;
        Map<String, Object> params = new HashMap<>();
        params.put("channel_id", cid);
        if (eid != null) {
            Errata errata = ErrataFactory.lookupById(eid);
            if (errata.getAdvisoryStatus().equals(AdvisoryStatus.RETRACTED)) {
                log.debug("updateCacheForChannelErrata skip adding retracted errata: {}", eid);
                return;
            }
            params.put("errata_id", eid);
            WriteMode m = ModeFactory.getWriteMode("ErrataCache_queries",
                    "insert_new_cache_entries_by_errata");
            count = m.executeUpdate(params, pids);
        }
        else {
            WriteMode m = ModeFactory.getWriteMode("ErrataCache_queries",
            "insert_new_cache_entries_by_packages");
            count = m.executeUpdate(params, pids);
        }
        if (log.isDebugEnabled()) {
            log.debug("updateCacheForChannelErrata : cache entries inserted: {}", count);
        }

    }



    /**
     * Delete errata cache entries for systems belonging to a certain channel
     * @param cid the channel that the systems belong to
     * @param eids the errata to remove
     */
    public static void deleteCacheEntriesForChannelErrata(Long cid,
            List<Long> eids) {
        if (eids.isEmpty()) {
            return;
        }
        int count = 0;
        WriteMode m = ModeFactory.getWriteMode("ErrataCache_queries",
                "delete_needed_cache_for_channel_errata");
        Map<String, Object> params = new HashMap<>();
        params.put("channel_id", cid);
        count = m.executeUpdate(params, eids);
        if (log.isDebugEnabled()) {
            log.debug("updateCacheForChannelErrata : cache entries deleted: {}", count);
        }
    }

    /**
     * Delete errata cache entries for systems belonging to a certain channel
     * @param eid the errata to remove
     * @param pids the packages to remove
     */
    public static void deleteCacheEntriesForErrataPackages(Long eid,
            List<Long> pids) {
        if (pids.isEmpty()) {
            return;
        }
        int count = 0;
        WriteMode m = ModeFactory.getWriteMode("ErrataCache_queries",
                "delete_needed_cache_for_errata_packages");
        Map<String, Object> params = new HashMap<>();
        params.put("errata_id", eid);
        count = m.executeUpdate(params, pids);
        if (log.isDebugEnabled()) {
            log.debug("updateCacheForChannelErrata : cache entries deleted: {}", count);
        }
    }


    /**
     * Clear out and re-generate the entries in rhnServerNeededErrataCache
     * tables by channel. Useful if the set of errata or packages gets changed
     * with a Channel
     *
     * @param cid - channel to update caches for.
     */
    public static void updateErrataAndPackageCacheForChannel(Long cid) {
        // Clear em out

        CallableMode m = ModeFactory.getCallableMode("ErrataCache_queries",
                "update_needed_cache_for_channel");
        Map<String, Object> params = new HashMap<>();
        params.put("channel_id", cid);
        m.execute(params, new HashMap<>());
    }

    /**
     * Remove the cache entries for particular packages for all the systems subscribed to a channel, whichever
     * channel the entries belong to. This is needed when the packages must not be offered to the systems at all,
     * like for retracted packages. When the packages are only removed from a channel use
     * {@link #deleteCacheEntriesForChannelPackages}.
     * @param cid the channel that the systems are subscribed to
     * @param pids the package ids
     */
    public static void deleteCacheEntriesForSystemsOfChannelPackages(Long cid, List<Long> pids) {
        if (pids.isEmpty()) {
            return;
        }
        WriteMode m = ModeFactory.getWriteMode("ErrataCache_queries",
                "delete_needed_cache_for_systems_of_channel_packages");
        Map<String, Object> params = new HashMap<>();
        params.put("channel_id", cid);
        int count = m.executeUpdate(params, pids);
        if (log.isDebugEnabled()) {
            log.debug("delete_needed_cache_for_systems_of_channel_packages : package_cache deleted: {}", count);
        }
    }

    /**
     * Remove cache entries for particular packages usefull if you are removing
     * packages from a channel
     * @param cid the channel id
     * @param pids the package ids
     */
    public static void deleteCacheEntriesForChannelPackages(Long cid, List<Long> pids) {
        if (pids.isEmpty()) {
            return;
        }
        WriteMode m = ModeFactory.getWriteMode("ErrataCache_queries",
                "delete_needed_cache_for_channel_packages");
        Map<String, Object> params = new HashMap<>();
        params.put("channel_id", cid);
        int count = m.executeUpdate(params, pids);
        if (log.isDebugEnabled()) {
            log.debug("delete_needed_cache_for_channel_packages : package_cache deleted: {}", count);
        }

    }

    /**
     * Inserts record into ImageNeededErrata cache table
     * @param iid image Id
     * @param eid Errata Id
     * @param pid Package Id
     * @return number of rows affected.
     */
    public static int insertImageNeededErrataCache(Long iid, Long eid, Long pid) {
        WriteMode m = ModeFactory.getWriteMode("ErrataCache_queries",
                "insert_image_needed_errata_cache");
        Map<String, Object> params = new HashMap<>();
        params.put("image_id", iid);
        params.put("errata_id", eid);
        params.put("package_id", pid);
        return m.executeUpdate(params);
    }
}
