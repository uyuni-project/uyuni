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

-- suseImageFileType is unreleased and keyed by org_id in earlier builds.
-- It carries no custom data, so it is safe to drop and recreate it.
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'suseimagefiletype' AND column_name = 'org_id'
    ) THEN
        DROP TABLE suseImageFileType;
    END IF;
END;
$$;

CREATE TABLE IF NOT EXISTS suseImageFileType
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
CREATE UNIQUE INDEX IF NOT EXISTS suse_img_type_files_tmpl_ext_uq
    ON suseImageFileType (extension)
    WHERE store_id IS NULL;

INSERT INTO suseImageFileType (extension, filetype, comment, enabled) VALUES
        ('.gce', 'image', 'Google Compute Engine image', TRUE),
        ('.qcow2', 'image', 'QEMU Copy-On-Write disk image', TRUE),
        ('.vmdk', 'image', 'Virtual Machine Disk format', TRUE),
        ('.ova', 'image', 'Open Virtual Appliance format', TRUE),
        ('.vmx', 'image', 'VMware configuration file', TRUE),
        ('.vhd', 'image', 'Virtual Hard Disk format', TRUE),
        ('.vhdx', 'image', 'Virtual Hard Disk v2 format', TRUE),
        ('.vhdfixed', 'image', 'Fixed Virtual Hard Disk format', TRUE),
        ('.vdi', 'image', 'VirtualBox Disk Image format', TRUE),
        ('.vagrant.libvirt.box', 'image', 'Vagrant box for libvirt', TRUE),
        ('.vagrant.virtualbox.box', 'image', 'Vagrant box for VirtualBox', TRUE),
        ('.gz', 'image', 'Gzip compressed file', TRUE),
        ('.bz', 'image', 'Bzip compressed file', TRUE),
        ('.xz', 'image', 'XZ compressed file', TRUE),
        ('.tar.xz', 'image', 'XZ compressed tarball', TRUE),
        ('.install.iso', 'image', 'Installable ISO 9660 CD-ROM disk image', TRUE),
        ('.iso', 'image', 'ISO 9660 CD-ROM disk image', TRUE),
        ('.raw', 'image', 'Raw disk image', FALSE),
        ('.squashfs', 'image', 'SquashFS file system image', TRUE),
        ('.kernel', 'kernel', 'PXE boot kernel', TRUE),
        ('.initrd', 'initrd', 'PXE boot initial ramdisk', TRUE),
        ('.spdx.json', 'sbom', 'SPDX Software Bill of Materials (SBOM)', TRUE)
ON CONFLICT (extension) WHERE store_id IS NULL DO NOTHING;

-- Seed every existing default OS image store from the template rows. The default store is the OS
-- image store whose uri is exactly the organization id followed by a slash.
INSERT INTO suseImageFileType (store_id, extension, filetype, comment, enabled)
    SELECT s.id, t.extension, t.filetype, t.comment, t.enabled
    FROM suseImageStore s CROSS JOIN suseImageFileType t
    WHERE s.store_type_id = (SELECT id FROM suseImageStoreType WHERE label = 'os_image')
    AND s.uri = s.org_id::text || '/'
    AND t.store_id IS NULL
    ON CONFLICT (store_id, extension) DO NOTHING;

COMMENT ON TABLE suseImageFileType IS 'Recognized file types per OS image store. A NULL store_id marks the read-only template row used to seed an org''s default store.';
