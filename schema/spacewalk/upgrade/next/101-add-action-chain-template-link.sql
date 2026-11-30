--
-- Copyright (c) 2026 SUSE LLC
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

ALTER TABLE rhnActionChain
    ADD COLUMN IF NOT EXISTS template_id BIGINT
        CONSTRAINT rhn_actionchain_tid_fk
            REFERENCES suseActionChainTemplate (id)
            ON DELETE SET NULL;

CREATE INDEX IF NOT EXISTS rhn_actionchain_tid_idx
    ON rhnActionChain (template_id);
