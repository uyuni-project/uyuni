-- SPDX-FileCopyrightText: 2026 SUSE LLC
--
-- SPDX-License-Identifier: GPL-2.0-only

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_catalog.pg_constraint
        WHERE conrelid = 'web_user_personal_info'::regclass
          AND conname = 'wupi_user_id_pk'
          AND contype = 'p'
    ) THEN
        ALTER TABLE web_user_personal_info
            ADD CONSTRAINT wupi_user_id_pk PRIMARY KEY (web_user_id);
    END IF;
END $$;

DROP INDEX IF EXISTS wupi_user_id_idx;
