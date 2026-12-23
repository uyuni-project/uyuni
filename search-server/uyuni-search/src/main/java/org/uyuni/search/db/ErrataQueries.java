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

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * The predefined queries of {@code db.search}. A query is written {@code queryName:(param0, param1, ...)}.
 * Both queries only return errata in channels available to the organization of the session user.
 */
public class ErrataQueries {

    private static final String BY_CVE = """
            SELECT DISTINCT ecve.errata_id AS id
              FROM rhnErrataCVE ecve, rhnCVE cve, rhnErrata e, rhnChannelErrata ce, rhnAvailableChannels ac,
                   pxtsessions ps, web_contact wc
             WHERE cve.id = ecve.cve_id
               AND e.id = ce.errata_id
               AND e.id = ecve.errata_id
               AND ce.channel_id = ac.channel_id
               AND ac.org_id = wc.org_id
               AND ps.web_user_id = wc.id
               AND ps.id = ?
               AND LOWER(cve.name) LIKE ?
            """;

    private static final String BY_ISSUE_DATE_RANGE = """
            SELECT e.id AS id
              FROM rhnErrata e, rhnChannelErrata ce, rhnAvailableChannels ac, pxtsessions ps, web_contact wc
             WHERE e.id = ce.errata_id
               AND ce.channel_id = ac.channel_id
               AND ac.org_id = wc.org_id
               AND ps.web_user_id = wc.id
               AND ps.id = ?
               AND e.issue_date >= TO_TIMESTAMP(?, 'YYYY-MM-DD HH24:MI:SS')
               AND e.issue_date <= TO_TIMESTAMP(?, 'YYYY-MM-DD HH24:MI:SS')
             ORDER BY e.issue_date ASC
            """;

    private static final String DELIMITER = ":(";

    private final Database db;

    /**
     * @param dbIn the database
     */
    public ErrataQueries(Database dbIn) {
        this.db = dbIn;
    }

    /**
     * @param sessionId id of the web session of the user
     * @param query the query in the form {@code queryName:(param0, param1)}
     * @return the matching errata, only with the id set
     * @throws SearchException for a malformed query (code 100) or a database error (code 300)
     */
    public List<Hit> run(long sessionId, String query) throws SearchException {
        String trimmed = query.trim();
        int open = trimmed.indexOf(DELIMITER);
        int close = open < 0 ? -1 : trimmed.indexOf(')', open);
        if (open < 0 || close < 0) {
            throw new SearchException(Kind.QUERY, "Could not parse query: '" + trimmed + "'");
        }
        String queryName = trimmed.substring(0, open);
        String[] params = trimmed.substring(open + DELIMITER.length(), close).split(",");
        for (int i = 0; i < params.length; i++) {
            params[i] = params[i].trim();
        }
        String sql = switch (queryName) {
            case "listErrataByCVE" -> BY_CVE;
            case "listErrataByIssueDateRange" -> BY_ISSUE_DATE_RANGE;
            default -> throw new SearchException(Kind.QUERY, "Unknown query: '" + queryName + "'");
        };
        int expected = sql == BY_CVE ? 1 : 2;
        if (params.length < expected) {
            throw new SearchException(Kind.QUERY, "Query " + queryName + " needs " + expected + " parameters");
        }
        try {
            List<Hit> hits = new ArrayList<>();
            for (Row row : db.query(sql, ps -> {
                ps.setLong(1, sessionId);
                for (int i = 0; i < expected; i++) {
                    ps.setString(i + 2, params[i]);
                }
            })) {
                Hit hit = new Hit(row.string("id"), "");
                hit.setRank(hits.size());
                hits.add(hit);
            }
            return hits;
        }
        catch (SQLException e) {
            throw new SearchException(Kind.DATABASE, e.getMessage(), e);
        }
    }
}
