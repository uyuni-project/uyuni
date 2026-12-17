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
package org.uyuni.search;

import java.util.LinkedHashMap;
import java.util.Map;

/** One search result, the {@code Result} struct of the protocol. */
public class Hit {

    private int rank = -1;
    private String id = "";
    private String name = "";
    private String uuid = "";
    private float score;
    private String matchingField = "";
    private String matchingFieldValue = "";
    private final Map<String, String> extras = new LinkedHashMap<>();

    /**
     * @param idIn the object id
     * @param nameIn the display name
     */
    public Hit(String idIn, String nameIn) {
        this.id = idIn;
        this.name = nameIn;
    }

    /** @return position in the result list */
    public int getRank() {
        return rank;
    }

    /** @param rankIn position in the result list */
    public void setRank(int rankIn) {
        this.rank = rankIn;
    }

    /** @return the object id as string */
    public String getId() {
        return id;
    }

    /** @return the display name */
    public String getName() {
        return name;
    }

    /** @return uuid, only set for systems */
    public String getUuid() {
        return uuid;
    }

    /** @param uuidIn the uuid */
    public void setUuid(String uuidIn) {
        this.uuid = uuidIn;
    }

    /** @return the relevance score */
    public float getScore() {
        return score;
    }

    /** @param scoreIn the relevance score */
    public void setScore(float scoreIn) {
        this.score = scoreIn;
    }

    /** @return field the first query term matched on */
    public String getMatchingField() {
        return matchingField;
    }

    /** @param matchingFieldIn field the first query term matched on */
    public void setMatchingField(String matchingFieldIn) {
        this.matchingField = matchingFieldIn;
    }

    /** @return stored value of the matching field */
    public String getMatchingFieldValue() {
        return matchingFieldValue;
    }

    /** @param matchingFieldValueIn stored value of the matching field */
    public void setMatchingFieldValue(String matchingFieldValueIn) {
        this.matchingFieldValue = matchingFieldValueIn;
    }

    /**
     * Index specific additional members, such as {@code serverId}.
     * @return the mutable map of extra members
     */
    public Map<String, String> getExtras() {
        return extras;
    }

    @Override
    public String toString() {
        return "Hit[id=" + id + ", name=" + name + ", score=" + score + ", rank=" + rank + "]";
    }
}
