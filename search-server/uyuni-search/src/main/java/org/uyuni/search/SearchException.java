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

/** A failure of a search request. The code is the XML-RPC fault code of the old protocol. */
public class SearchException extends Exception {

    /** Kind of failure. */
    public enum Kind {
        /** The query could not be parsed. */
        QUERY(100),
        /** Index or engine error. */
        INDEX(200),
        /** Database error. */
        DATABASE(300);

        private final int code;

        Kind(int codeIn) {
            this.code = codeIn;
        }

        /** @return the numeric fault code */
        public int code() {
            return code;
        }
    }

    private final Kind kind;

    /**
     * @param kindIn the kind of failure
     * @param message the message
     */
    public SearchException(Kind kindIn, String message) {
        super(message);
        this.kind = kindIn;
    }

    /**
     * @param kindIn the kind of failure
     * @param message the message
     * @param cause the cause
     */
    public SearchException(Kind kindIn, String message, Throwable cause) {
        super(message, cause);
        this.kind = kindIn;
    }

    /** @return the kind of failure */
    public Kind getKind() {
        return kind;
    }
}
