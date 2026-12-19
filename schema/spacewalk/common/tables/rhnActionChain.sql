--
-- Copyright (c) 2014 SUSE
--
-- This software is licensed to you under the GNU General Public License,
-- version 2 (GPLv2). There is NO WARRANTY for this software, express or
-- implied, including the implied warranties of MERCHANTABILITY or FITNESS
-- FOR A PARTICULAR PURPOSE. You should have received a copy of GPLv2
-- along with this software; if not, see
-- http://www.gnu.org/licenses/old-licenses/gpl-2.0.txt.
--
-- SPDX-License-Identifier: GPL-2.0-only
--
--

CREATE TABLE rhnActionChain
(
    id          NUMERIC        NOT NULL
                    CONSTRAINT rhn_action_chain_id_pk PRIMARY KEY,
    label       VARCHAR(256) NOT NULL,
    dispatched  CHAR(1)
                   DEFAULT ('N') NOT NULL
                   CONSTRAINT rhn_actionchain_dispatched_ck
                       CHECK (dispatched in ('Y','N')),
    user_id     NUMERIC        NOT NULL
                    CONSTRAINT rhn_actionchain_uid_fk
                        REFERENCES web_contact (id)
                        ON DELETE CASCADE,
    template_id BIGINT
                    CONSTRAINT rhn_actionchain_tid_fk
                        REFERENCES suseActionChainTemplate (id)
                        ON DELETE SET NULL,
    created     TIMESTAMPTZ          DEFAULT(CURRENT_TIMESTAMP) NOT NULL,
    modified    TIMESTAMPTZ          DEFAULT(CURRENT_TIMESTAMP) NOT NULL
)

;

CREATE INDEX rhn_actionchain_tid_idx
    ON rhnActionChain (template_id);

CREATE SEQUENCE rhn_actionchain_id_seq;
