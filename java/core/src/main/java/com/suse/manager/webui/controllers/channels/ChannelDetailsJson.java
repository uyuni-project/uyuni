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
package com.suse.manager.webui.controllers.channels;

/**
 * The data shown on the channel details page
 *
 * @param cid the channel id
 * @param name the channel name
 * @param label the channel label
 * @param parentChannel the parent channel, null for a base channel
 * @param checksumType the checksum type, null if not set
 * @param archName the name of the channel architecture
 * @param summary the channel summary
 * @param description the channel description
 * @param channelFamily the name of the channel family
 * @param lastModified the localized date of the last modification
 * @param repoLastBuild the date of the last repository metadata build, null if unknown
 * @param autoSync true if the repository is synchronized automatically
 * @param repoStatus the description of the repository data status
 * @param packageCount the number of packages in the channel
 * @param systemsSubscribed the number of systems subscribed to the channel
 * @param globallySubscribable true if every user of the organization may subscribe
 * @param maintainerName the maintainer name
 * @param maintainerEmail the maintainer email address
 * @param maintainerPhone the maintainer phone number
 * @param supportPolicy the support policy
 * @param gpgKeyUrl the GPG key URL, null if not set
 * @param gpgKeyId the GPG key id, null if not set
 * @param gpgKeyFingerprint the GPG key fingerprint, null if not set
 * @param gpgCheck true if the GPG check is enabled
 * @param hasAccess true if the user may change the settings of the channel
 */
public record ChannelDetailsJson(
        long cid,
        String name,
        String label,
        ParentChannel parentChannel,
        String checksumType,
        String archName,
        String summary,
        String description,
        String channelFamily,
        String lastModified,
        String repoLastBuild,
        boolean autoSync,
        String repoStatus,
        int packageCount,
        long systemsSubscribed,
        boolean globallySubscribable,
        String maintainerName,
        String maintainerEmail,
        String maintainerPhone,
        String supportPolicy,
        String gpgKeyUrl,
        String gpgKeyId,
        String gpgKeyFingerprint,
        boolean gpgCheck,
        boolean hasAccess) {

    /**
     * The parent of a child channel
     * @param id the channel id
     * @param name the channel name
     */
    public record ParentChannel(long id, String name) { }
}
