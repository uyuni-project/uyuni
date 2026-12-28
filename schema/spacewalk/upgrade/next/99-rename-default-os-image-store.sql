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

-- The default OS image store used to carry a product specific label. Rename it to the project
-- agnostic label used by create_new_org. Custom labels contain no spaces, so this only matches the
-- default store. The NOT EXISTS guard keeps the update safe if a renamed store already exists.
UPDATE suseImageStore s
SET label = 'Default OS Image Store'
WHERE s.label = 'SUSE Manager OS Image Store'
  AND s.store_type_id = (SELECT id FROM suseImageStoreType WHERE label = 'os_image')
  AND NOT EXISTS (
    SELECT 1 FROM suseImageStore d
    WHERE d.org_id = s.org_id
      AND d.label = 'Default OS Image Store'
  );
