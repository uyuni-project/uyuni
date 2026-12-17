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
package com.redhat.rhn.taskomatic.task;

import com.redhat.rhn.common.conf.Config;
import com.redhat.rhn.common.db.datasource.DataResult;
import com.redhat.rhn.common.db.datasource.ModeFactory;
import com.redhat.rhn.common.db.datasource.Row;
import com.redhat.rhn.common.db.datasource.SelectMode;
import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.domain.rhnpackage.Package;
import com.redhat.rhn.manager.rhnpackage.PackageManager;

import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;

import java.util.List;
import java.util.Map;

/**
 * Removes orphan packages that do not belong to any channel.
 */
public class OrphanPackageCleanup extends RhnJavaJob {

    static final String CONFIG_MIN_AGE_HOURS = "taskomatic.orphan_package_cleanup_min_age_hours";
    static final int DEFAULT_MIN_AGE_HOURS = 48;
    static final int BATCH_SIZE = 500;

    @Override
    public String getConfigNamespace() {
        return "orphan_package_cleanup";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void execute(JobExecutionContext ctx) throws JobExecutionException {
        int minAgeHours = Math.max(0, Config.get().getInt(CONFIG_MIN_AGE_HOURS, DEFAULT_MIN_AGE_HOURS));
        int deletedCount = 0;
        long lastId = 0L;

        try {
            SelectMode findIds = ModeFactory.getMode(
                    TaskConstants.MODE_NAME,
                    TaskConstants.TASK_QUERY_ORPHAN_PKG_CLEANUP_FIND_IDS);

            while (true) {
                DataResult<Row> batch = findIds.execute(Map.of(
                        "last_id", lastId,
                        "cutoff_hours", minAgeHours,
                        "batch_size", BATCH_SIZE));
                if (batch == null || batch.isEmpty()) {
                    break;
                }

                List<Long> ids = batch.stream()
                        .map(row -> ((Number) row.get("id")).longValue())
                        .toList();
                lastId = ids.get(ids.size() - 1);

                for (Long id : ids) {
                    Package pkg = HibernateFactory.getSession().get(Package.class, id);
                    if (pkg != null) {
                        PackageManager.deletePackage(pkg);
                        deletedCount++;
                    }
                }

                HibernateFactory.getSession().flush();
                HibernateFactory.getSession().clear();

                if (ids.size() < BATCH_SIZE) {
                    break;
                }
            }

            if (deletedCount > 0) {
                log.info("Removed {} orphan package(s).", deletedCount);
            }
            else if (log.isDebugEnabled()) {
                log.debug("No orphan packages found to remove.");
            }
        }
        catch (Exception e) {
            log.error(e.getMessage(), e);
            throw new JobExecutionException(e);
        }
    }
}
