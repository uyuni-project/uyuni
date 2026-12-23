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

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.TreeMap;

/** One database row, columns by (case insensitive) label. */
public final class Row {

    private final Map<String, Object> columns = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

    /**
     * Copies the current row of a result set.
     * @param rs the result set
     * @return the row
     * @throws SQLException on database errors
     */
    public static Row of(ResultSet rs) throws SQLException {
        Row row = new Row();
        ResultSetMetaData meta = rs.getMetaData();
        for (int i = 1; i <= meta.getColumnCount(); i++) {
            row.columns.put(meta.getColumnLabel(i), rs.getObject(i));
        }
        return row;
    }

    /**
     * Creates a row from values, for tests.
     * @param keysAndValues alternating column label and value
     * @return the row
     */
    public static Row of(Object... keysAndValues) {
        Row row = new Row();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            row.columns.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return row;
    }

    /**
     * @param column the column
     * @return the value as string, or null for SQL NULL
     */
    public String string(String column) {
        Object value = columns.get(column);
        return value == null ? null : value.toString();
    }

    /**
     * @param column the column
     * @return the value as long (decimals are truncated), or null if the value is NULL or not a number
     */
    public Long truncated(String column) {
        BigDecimal number = decimal(column);
        return number == null ? null : number.longValue();
    }

    /**
     * @param column the column
     * @return the value as long (decimals are rounded), or null if the value is NULL or not a number
     */
    public Long rounded(String column) {
        BigDecimal number = decimal(column);
        return number == null ? null : number.setScale(0, RoundingMode.HALF_UP).longValue();
    }

    /**
     * @param column the column
     * @return the value as instant, or null
     */
    public Instant instant(String column) {
        Object value = columns.get(column);
        return value instanceof Date date ? date.toInstant() : null;
    }

    private BigDecimal decimal(String column) {
        String value = string(column);
        if (value == null) {
            return null;
        }
        try {
            return new BigDecimal(value.trim());
        }
        catch (NumberFormatException e) {
            return null;
        }
    }
}
