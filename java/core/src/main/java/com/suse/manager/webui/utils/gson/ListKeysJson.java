/*
 * Copyright (c) 2024--2026 SUSE LLC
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
package com.suse.manager.webui.utils.gson;

import java.util.List;

/**
 * Json result of MinionAPI.listKeys
 * @param editable if the minion keys can accepted, rejected or deleted.
 * @param minions the list of minion keys
 */
public record ListKeysJson(boolean editable, List<SaltMinionJson> minions) {
}
