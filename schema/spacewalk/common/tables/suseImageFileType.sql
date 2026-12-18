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

CREATE TABLE suseImageFileType
(
    id        INT GENERATED ALWAYS AS IDENTITY,
    store_id  NUMERIC NULL
                CONSTRAINT suse_img_type_files_sid_fk
                  REFERENCES suseImageStore (id)
                  ON DELETE CASCADE,
    extension VARCHAR(64) NOT NULL,
    filetype  VARCHAR(16) DEFAULT 'image' NOT NULL,
    comment   TEXT,
    enabled   BOOLEAN DEFAULT TRUE NOT NULL,
    CONSTRAINT suse_img_type_files_pk PRIMARY KEY (id),
    CONSTRAINT suse_img_type_files_sid_ext_uq UNIQUE (store_id, extension)
);

-- NULL store_id rows are the template defaults of the instance, UNIQUE does not treat NULLs as equal
CREATE UNIQUE INDEX suse_img_type_files_tmpl_ext_uq
    ON suseImageFileType (extension)
    WHERE store_id IS NULL;

COMMENT ON TABLE suseImageFileType IS 'Recognized file types per OS image store. A NULL store_id marks the read-only template row used to seed an org''s default store.';
