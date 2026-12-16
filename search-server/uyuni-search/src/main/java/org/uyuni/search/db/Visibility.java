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
 */
package org.uyuni.search.db;

import org.uyuni.search.Hit;
import org.uyuni.search.SearchException;
import org.uyuni.search.SearchException.Kind;
import org.uyuni.search.index.IndexDefinitions;

import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Keeps only the hits the user of a web session may see. The check runs against the live database for every
 * search, so permission changes need no reindexing. It fails closed: if the check cannot run, the search
 * fails, unfiltered results are never returned.
 */
public class Visibility {

    /** Channel rules shared by packages and errata, with the session id as the first three parameters. */
    private static final String VISIBLE_CHANNELS = """
            ((c.channel_access = 'public'
                AND c.id IN (SELECT c2.id
                               FROM rhnChannel c2, rhnTrustedOrgs rto, web_contact wc, pxtsessions ps
                              WHERE c2.org_id = rto.org_id
                                AND rto.org_trust_id = wc.org_id
                                AND wc.id = ps.web_user_id
                                AND ps.id = ?))
             OR (c.channel_access = 'protected'
                AND c.id IN (SELECT ct.channel_id
                               FROM rhnChannelTrust ct, web_contact wc, pxtsessions ps
                              WHERE ct.org_trust_id = wc.org_id
                                AND wc.id = ps.web_user_id
                                AND ps.id = ?))
             OR c.id IN (SELECT cfm.channel_id
                           FROM rhnChannelFamilyMembers cfm, rhnUserChannelFamilyPerms ucfp, pxtsessions ps
                          WHERE ps.id = ?
                            AND ucfp.user_id = ps.web_user_id
                            AND cfm.channel_family_id = ucfp.channel_family_id))
            """;

    private static final String PACKAGES = """
            SELECT cp.package_id AS id
              FROM rhnChannelPackage cp, rhnChannel c
             WHERE c.id = cp.channel_id
               AND
            """ + VISIBLE_CHANNELS + " AND cp.package_id = ANY (?)";

    private static final String ERRATA = """
            SELECT ce.errata_id AS id
              FROM rhnChannelErrata ce, rhnChannel c
             WHERE c.id = ce.channel_id
               AND
            """ + VISIBLE_CHANNELS + " AND ce.errata_id = ANY (?)";

    private static final String SERVERS = """
            SELECT usp.server_id AS id
              FROM rhnUserServerPerms usp
                   INNER JOIN pxtsessions ps ON ps.web_user_id = usp.user_id
             WHERE ps.id = ?
               AND usp.server_id = ANY (?)
            """;

    /** A visibility query: the session id is bound to the first parameters, then the array of object ids. */
    private record VisibilityQuery(String sql, int sessionParameters) { }

    private static final int CHANNEL_RULE_SESSION_PARAMETERS = 3;

    private static final Map<String, VisibilityQuery> QUERIES = Map.of(
            IndexDefinitions.PACKAGE, new VisibilityQuery(PACKAGES, CHANNEL_RULE_SESSION_PARAMETERS),
            IndexDefinitions.ERRATA, new VisibilityQuery(ERRATA, CHANNEL_RULE_SESSION_PARAMETERS),
            IndexDefinitions.SERVER, new VisibilityQuery(SERVERS, 1));

    private final Database db;

    /**
     * @param dbIn the database
     */
    public Visibility(Database dbIn) {
        this.db = dbIn;
    }

    /**
     * @param indexName an index name
     * @return true if hits of the index are filtered by the server
     */
    public static boolean isFiltered(String indexName) {
        return QUERIES.containsKey(indexName);
    }

    /**
     * @param sessionId id of the web session of the user, see {@code pxtsessions}
     * @param indexName the index the hits are from
     * @param hits the hits, best first
     * @return the visible hits, in the same order. Empty for an unknown or expired session.
     * @throws SearchException if the check cannot run
     */
    public List<Hit> filter(long sessionId, String indexName, List<Hit> hits) throws SearchException {
        VisibilityQuery query = QUERIES.get(indexName);
        if (query == null || hits.isEmpty()) {
            return hits;
        }
        Long[] ids = new Long[hits.size()];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = Long.valueOf(hits.get(i).getId());
        }
        try {
            Set<String> visible = new HashSet<>();
            for (Row row : db.query(query.sql(), ps -> {
                for (int i = 1; i <= query.sessionParameters(); i++) {
                    ps.setLong(i, sessionId);
                }
                ps.setArray(query.sessionParameters() + 1, ps.getConnection().createArrayOf("bigint", ids));
            })) {
                visible.add(row.string("id"));
            }
            return hits.stream().filter(hit -> visible.contains(hit.getId())).toList();
        }
        catch (SQLException e) {
            throw new SearchException(Kind.DATABASE, e.getMessage(), e);
        }
    }
}
