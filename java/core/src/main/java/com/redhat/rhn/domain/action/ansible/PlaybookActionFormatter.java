/*
 * Copyright (c) 2025 SUSE LLC
 *
 * This software is licensed to you under the GNU General Public License,
 * version 2 (GPLv2). There is NO WARRANTY for this software, express or
 * implied, including the implied warranties of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. You should have received a copy of GPLv2
 * along with this software; if not, see
 * http://www.gnu.org/licenses/old-licenses/gpl-2.0.txt.
 *
 * SPDX-License-Identifier: GPL-2.0-only
 *
 * Red Hat trademarks are not licensed under GPLv2. No permission is
 * granted to use or replicate Red Hat trademarks that are incorporated
 * in this software or its documentation.
 */
package com.redhat.rhn.domain.action.ansible;

import com.redhat.rhn.common.localization.LocalizationService;
import com.redhat.rhn.common.util.StringUtil;
import com.redhat.rhn.domain.action.Action;
import com.redhat.rhn.domain.action.ActionFormatter;
import com.redhat.rhn.domain.action.server.ServerAction;
import com.redhat.rhn.domain.server.AnsibleFactory;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.server.ServerFactory;
import com.redhat.rhn.domain.server.ansible.InventoryPath;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.manager.system.SystemManager;

import com.suse.manager.webui.utils.YamlHelper;

import org.apache.commons.text.StringEscapeUtils;
import org.yaml.snakeyaml.error.YAMLException;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * Formatter for PlaybookActions.
 */
public class PlaybookActionFormatter extends ActionFormatter {

    /**
     * Standard constructor.
     * @param actionIn the action
     */
    public PlaybookActionFormatter(Action actionIn) {
        super(actionIn);
    }

    /**
     * Get a formatted list of inventory systems accessible to the user
     *
     * @param serverAction the server action
     * @param user the current user
     * @return string containing systems
     */
    public String getTargetedSystems(ServerAction serverAction, User user) {
        String inventoryPath = ((PlaybookAction) this.getAction()).getDetails().getInventoryPath();
        boolean hasInventoryPath = inventoryPath != null && !inventoryPath.isEmpty();

        Optional<Map<String, Object>> playbookResult = parsePlaybookResult(serverAction.getResultMsg());
        if (playbookResult.isPresent()) {
            Map<String, Object> result = playbookResult.get();
            Map<?, ?> stats = getNestedMap(result, "changes", "ret", "stats");
            if (stats != null && !stats.isEmpty()) {
                return formatStatsTable(inventoryPath, stats, user);
            }

            Set<String> hostnames = getHostnamesFromPlays(result);
            if (!hostnames.isEmpty()) {
                List<String> hostDisplays = hostnames.stream()
                        .sorted()
                        .map(host -> formatHostDisplay(host, user))
                        .toList();
                return formatHostList(inventoryPath, hostDisplays);
            }
        }

        if (!hasInventoryPath) {
            return "";
        }
        Optional<InventoryPath> inventory = AnsibleFactory.lookupAnsibleInventoryPath(
                serverAction.getServer().getId(), inventoryPath);
        if (inventory.isEmpty()) {
            return "";
        }

        List<String> serverLinks = inventory.get().getInventoryServers().stream()
                .sorted(Comparator.comparing(Server::getName))
                .filter(s -> SystemManager.isAvailableToUser(user, s.getId()))
                .map(this::formatServerLink)
                .toList();
        return formatHostList(inventoryPath, serverLinks);
    }

    private Optional<Map<String, Object>> parsePlaybookResult(String resultMsg) {
        if (resultMsg == null || resultMsg.isEmpty()) {
            return Optional.empty();
        }
        try {
            Object loaded = YamlHelper.loadAs(resultMsg, HashMap.class);
            if (!(loaded instanceof Map<?, ?> yaml)) {
                return Optional.empty();
            }
            for (Map.Entry<?, ?> entry : yaml.entrySet()) {
                if (entry.getKey() instanceof String key && key.contains("ansible.playbooks")
                        && entry.getValue() instanceof Map<?, ?> value) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> result = (Map<String, Object>) value;
                    return Optional.of(result);
                }
            }
        }
        catch (YAMLException ignored) {
            return Optional.empty();
        }
        return Optional.empty();
    }

    private String formatStatsTable(String inventoryPath, Map<?, ?> stats, User user) {
        LocalizationService ls = LocalizationService.getInstance();
        StringBuilder sb = new StringBuilder();
        if (inventoryPath != null && !inventoryPath.isEmpty()) {
            sb.append(formatInventoryHeader(inventoryPath)).append("<br/>");
        }
        sb.append("<table class=\"table table-condensed table-bordered\">");
        sb.append("<thead><tr>");
        sb.append("<th>").append(ls.getMessage("playbook.host")).append("</th>");
        sb.append("<th>").append(ls.getMessage("playbook.ok")).append("</th>");
        sb.append("<th>").append(ls.getMessage("playbook.changed")).append("</th>");
        sb.append("<th>").append(ls.getMessage("playbook.failed")).append("</th>");
        sb.append("<th>").append(ls.getMessage("playbook.unreachable")).append("</th>");
        sb.append("</tr></thead>");
        sb.append("<tbody>");

        Map<String, Object> sortedStats = new TreeMap<>();
        for (Map.Entry<?, ?> entry : stats.entrySet()) {
            if (entry.getKey() instanceof String host) {
                sortedStats.put(host, entry.getValue());
            }
        }
        for (Map.Entry<String, Object> entry : sortedStats.entrySet()) {
            String host = entry.getKey();
            Map<?, ?> hostStats = entry.getValue() instanceof Map<?, ?> map ? map : Map.of();
            sb.append("<tr>");
            sb.append("<td>").append(formatHostDisplay(host, user)).append("</td>");
            sb.append("<td>").append(getIntStat(hostStats, "ok")).append("</td>");
            sb.append("<td>").append(getIntStat(hostStats, "changed")).append("</td>");
            sb.append("<td>").append(getIntStat(hostStats, "failures")).append("</td>");
            sb.append("<td>").append(getIntStat(hostStats, "unreachable")).append("</td>");
            sb.append("</tr>");
        }
        sb.append("</tbody></table>");
        return sb.toString();
    }

    private String formatHostList(String inventoryPath, List<String> hostDisplays) {
        List<String> lines = new LinkedList<>();
        if (inventoryPath != null && !inventoryPath.isEmpty()) {
            lines.add(formatInventoryHeader(inventoryPath));
        }
        lines.addAll(hostDisplays);
        return StringUtil.join("<br/>", lines);
    }

    private String formatInventoryHeader(String inventoryPath) {
        return "<b>" + StringEscapeUtils.escapeHtml4(inventoryPath) + ":</b>";
    }

    private String formatHostDisplay(String host, User user) {
        Optional<Server> server = ServerFactory.findByFqdn(host);
        if (server.isPresent() && SystemManager.isAvailableToUser(user, server.get().getId())) {
            return formatServerLink(server.get());
        }
        return StringEscapeUtils.escapeHtml4(host);
    }

    private String formatServerLink(Server server) {
        return "<a href=\"/rhn/systems/details/Overview.do?sid=" + server.getId() + "\">"
                + StringEscapeUtils.escapeHtml4(server.getName()) + "</a>";
    }

    private int getIntStat(Map<?, ?> stats, String key) {
        Object value = stats.get(key);
        if (value instanceof Number num) {
            return num.intValue();
        }
        return 0;
    }

    private Set<String> getHostnamesFromPlays(Map<String, Object> result) {
        Set<String> hosts = new HashSet<>();
        Object playsObj = getNestedValue(result, "changes", "ret", "plays");
        if (!(playsObj instanceof List<?> plays)) {
            return hosts;
        }
        for (Object playObj : plays) {
            if (!(playObj instanceof Map<?, ?> play)) {
                continue;
            }
            Object tasksObj = play.get("tasks");
            if (!(tasksObj instanceof List<?> tasks)) {
                continue;
            }
            for (Object taskObj : tasks) {
                if (!(taskObj instanceof Map<?, ?> task)) {
                    continue;
                }
                Object hostsObj = task.get("hosts");
                if (hostsObj instanceof Map<?, ?> hostsMap) {
                    for (Object hostKey : hostsMap.keySet()) {
                        if (hostKey instanceof String hostName) {
                            hosts.add(hostName);
                        }
                    }
                }
            }
        }
        return hosts;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> getNestedMap(Map<String, Object> map, String... keys) {
        Object value = getNestedValue(map, keys);
        if (value instanceof Map<?, ?> nested) {
            return (Map<String, Object>) nested;
        }
        return null;
    }

    private Object getNestedValue(Map<String, Object> map, String... keys) {
        Object value = map;
        for (String key : keys) {
            if (!(value instanceof Map<?, ?> current)) {
                return null;
            }
            value = current.get(key);
        }
        return value;
    }
}
