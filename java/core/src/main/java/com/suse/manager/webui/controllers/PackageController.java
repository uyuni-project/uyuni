/*
 * Copyright (c) 2023 SUSE LLC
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
package com.suse.manager.webui.controllers;

import static com.suse.manager.webui.utils.SparkApplicationHelper.asJson;
import static com.suse.manager.webui.utils.SparkApplicationHelper.forbidden;
import static com.suse.manager.webui.utils.SparkApplicationHelper.internalServerError;
import static com.suse.manager.webui.utils.SparkApplicationHelper.json;
import static com.suse.manager.webui.utils.SparkApplicationHelper.withCsrfToken;
import static com.suse.manager.webui.utils.SparkApplicationHelper.withDocsLocale;
import static com.suse.manager.webui.utils.SparkApplicationHelper.withUser;
import static com.suse.manager.webui.utils.SparkApplicationHelper.withUserPreferences;
import static spark.Spark.get;
import static spark.Spark.post;

import com.redhat.rhn.common.RhnRuntimeException;
import com.redhat.rhn.common.db.datasource.DataResult;
import com.redhat.rhn.common.security.PermissionException;
import com.redhat.rhn.domain.rhnset.RhnSet;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.frontend.dto.PackageOverview;
import com.redhat.rhn.frontend.listview.PageControl;
import com.redhat.rhn.manager.rhnpackage.PackageManager;
import com.redhat.rhn.manager.rhnset.RhnSetDecl;
import com.redhat.rhn.manager.rhnset.RhnSetManager;

import com.suse.manager.utils.PagedSqlQueryBuilder;
import com.suse.manager.webui.utils.PageControlHelper;
import com.suse.manager.webui.utils.gson.PagedDataResultJson;
import com.suse.utils.Json;

import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import org.apache.http.HttpStatus;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import spark.ModelAndView;
import spark.Request;
import spark.Response;
import spark.Spark;
import spark.template.jade.JadeTemplateEngine;

/**
 * Provides backend for the packages pages
 */
public class PackageController {

    private PackageController() {
    }

    /**
     * Initialize the spark routes
     *
     * @param jade the jade template
     */
    public static void initRoutes(JadeTemplateEngine jade) {
        get("/manager/packages/list",
                withUserPreferences(withCsrfToken(withDocsLocale(withUser(PackageController::listPage)))), jade);
        get("/manager/api/packages/list/:binary/:kind", asJson(withUser(PackageController::data)));
        get("/manager/api/packages/list/:binary/channel/:cid", asJson(withUser(PackageController::channelPackages)));
        post("/manager/api/packages/delete", asJson(withUser(PackageController::delete)));
    }

    private static ModelAndView listPage(Request request, Response response, User user) {
        RhnSet set =  RhnSetDecl.DELETABLE_PACKAGE_LIST.get(user);
        Map<String, Object> data = new HashMap<>();
        data.put("selectedChannel", request.queryParams("selected_channel"));

        String selected = "[]";
        if (request.queryParams("forwarded") != null && !set.isEmpty()) {
            selected = Json.GSON.toJson(set.getElementValues());
        }
        data.put("selected", selected);
        set.clear();
        RhnSetManager.store(set);
        return new ModelAndView(data, "templates/packages/list.jade");
    }

    private static Object data(Request request, Response response, User user) {
        PageControlHelper pageHelper = new PageControlHelper(request, "nvrea");

        boolean source = request.params(":binary").equals("source");
        String kind = request.params(":kind");

        if ("all".equals(kind)) {
            return allPackages(pageHelper, response, user, source);
        }
        else if ("orphans".equals(kind)) {
            return orphanedPackages(pageHelper, response, user, source);
        }
        throw Spark.halt(HttpStatus.SC_NOT_FOUND, "Invalid request");
    }

    private static Object allPackages(PageControlHelper pch, Response response, User user, boolean source) {
        PageControl pc = pch.getPageControl();

        if ("id".equals(pch.getFunction())) {
            return packageIds(response, pc, source, false, "", Map.of("org_id", user.getOrg().getId()));
        }

        DataResult<PackageOverview> packages = PackageManager.listCustomPackages(user.getOrg().getId(), source, pc);

        return json(response, new PagedDataResultJson<>(packages, packages.getTotalSize(), null),
                new TypeToken<>() { });
    }

    private static Object orphanedPackages(PageControlHelper pch, Response response, User user, boolean source) {
        PageControl pc = pch.getPageControl();

        if ("id".equals(pch.getFunction())) {
            return packageIds(response, pc, source, true, " AND CP.package_id is null",
                    Map.of("org_id", user.getOrg().getId()));
        }

        DataResult<PackageOverview> packages = PackageManager.listOrphanPackages(user.getOrg().getId(), source, pc);

        return json(response, new PagedDataResultJson<>(packages, packages.getTotalSize(), null),
                new TypeToken<>() { });
    }

    private static Object channelPackages(Request request, Response response, User user) {
        PageControlHelper pageHelper = new PageControlHelper(request, "server_name");
        PageControl pc = pageHelper.getPageControl();

        boolean source = request.params(":binary").equals("source");

        try {
            Long cid = Long.parseLong(request.params(":cid"));

            if ("id".equals(pageHelper.getFunction())) {
                return packageIds(response, pc, source, true, " AND CP.channel_id = :cid",
                        Map.of("org_id", user.getOrg().getId(), "cid", cid));
            }

            DataResult<PackageOverview> packages = PackageManager.listCustomPackageForChannel(
                    cid, user.getOrg().getId(), source, pc);

            return json(response, new PagedDataResultJson<>(packages, packages.getTotalSize(), null),
                    new TypeToken<>() { });
        }
        catch (NumberFormatException e) {
            throw Spark.halt(HttpStatus.SC_NOT_FOUND, "Invalid channel id: " + request.params("id"));
        }
    }

    /**
     * Get the IDs of all the packages matching the filter, without paging, for the "select all" function.
     *
     * @param response the response
     * @param pc the page control holding the filter
     * @param source whether to list source packages instead of binary ones
     * @param joinChannels whether the CP alias for rhnChannelPackage is needed by the condition
     * @param condition additional SQL condition, starting with AND
     * @param params the query parameters, including org_id
     * @return the JSON list of package IDs
     */
    private static Object packageIds(Response response, PageControl pc, boolean source, boolean joinChannels,
                                     String condition, Map<String, Object> params) {
        pc.setStart(1);
        pc.setPageSize(0); // Setting to zero means getting them all
        // The select all request has no filter column: filter on the package name like the listed rows
        pc.setFilterColumn(source ? "SRPM.name" : "PN.name");

        String from = source ?
                "rhnPackageSource PS inner join rhnSourceRPM SRPM on PS.source_rpm_id = SRPM.id" :
                "rhnPackage P inner join rhnPackageName PN on P.name_id = PN.id";
        if (joinChannels) {
            from += (source ? " left join rhnPackage P on SRPM.id = P.source_rpm_id" : "") +
                    " left join rhnChannelPackage CP on CP.package_id = P.id";
        }
        String table = source ? "PS" : "P";

        DataResult<PackageOverview> packages = new PagedSqlQueryBuilder(table + ".id")
                .select(table + ".id AS id")
                .from(from)
                .where(table + ".org_id = :org_id" + condition)
                .run(params, pc, PagedSqlQueryBuilder::parseFilterAsText, PackageOverview.class);

        return json(response, packages.stream()
                .map(PackageOverview::getId)
                .collect(Collectors.toList()), new TypeToken<>() { });
    }

    private static Object delete(Request request, Response response, User user) {
        Set<Long> ids = new GsonBuilder().create().fromJson(request.body(), new TypeToken<Set<Long>>() { }.getType());

        try {
            PackageManager.deletePackages(ids, user);
        }
        catch (PermissionException e) {
            return forbidden(response, e.getLocalizedMessage());
        }
        catch (RhnRuntimeException e) {
            return internalServerError(response, e.getLocalizedMessage());
        }

        return json(response, "success");
    }
}
