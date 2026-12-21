<%--
SPDX-FileCopyrightText: Red Hat, Inc.
SPDX-FileCopyrightText: SUSE LLC

SPDX-License-Identifier: GPL-2.0-only
--%>

<%@ taglib uri="http://struts.apache.org/tags-html" prefix="html" %>
<%@ taglib uri="http://struts.apache.org/tags-bean" prefix="bean" %>
<%@ taglib uri="http://rhn.redhat.com/rhn" prefix="rhn" %>
<%@ taglib uri="http://rhn.redhat.com/tags/list" prefix="rl" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>

        <rl:listset name="systemGroupsSet">
        <rhn:csrf />
                <rl:list dataset="systemGroupList"
                 width="100%"
                 name="systemsGroupList"
                 title="${rhn:localize('yourrhn.jsp.systemgroups.header')}"
                 styleclass="list list-doubleheader"
                 hidepagenums="true"
                 emptykey="yourrhn.jsp.systemgroups.none">

                <rl:column headerkey="grouplist.jsp.status">
                <c:choose>
                        <c:when test="${current.mostSevereErrata == 'Outdated Packages'}">
                        <c:set var="statusUrl" value="/rhn/groups/ListRemoveSystems.do?sgid=${current.id}" />
                        </c:when>
                        <c:otherwise>
                        <c:set var="statusUrl" value="/rhn/groups/ListErrata.do?sgid=${current.id}" />
                        </c:otherwise>
                </c:choose>
                <a class="js-spa" href="${statusUrl}">
                                <c:choose>
                                        <c:when test="${current.mostSevereErrata == 'Security Advisory'}">
                                        <rhn:icon type="system-crit" title="grouplist.jsp.security" />
                                        </c:when>
                                        <c:when test="${current.mostSevereErrata == 'Bug Fix Advisory' or current.mostSevereErrata == 'Product Enhancement Advisory' or current.mostSevereErrata == 'Outdated Packages'}">
                                        <rhn:icon type="system-warn" title="grouplist.jsp.updates" />
                                </c:when>
                                        <c:otherwise>
                                        <rhn:icon type="system-ok" title="grouplist.jsp.noerrata" />
                                        </c:otherwise>
                                        </c:choose>
                                </a>
                </rl:column>

                        <rl:column headerkey="yourrhn.jsp.systemgroups">
                <a class="js-spa" href="/rhn/groups/GroupDetail.do?sgid=${current.id}">
                <c:out value="${current.name}"/></a>
            </rl:column>

                <rl:column headerkey="grouplist.jsp.systems">
                <a class="js-spa" href="/rhn/groups/GroupDetail.do?sgid=${current.id}">
                <c:out value="${current.serverCount}"/></a>
                </rl:column>

                </rl:list>

                  <a class="js-spa" href="/rhn/systems/SystemGroupList.do">
                        <div class="btn btn-default spacewalk-btn-margin-vertical"><rhn:icon type="header-system-groups" /><bean:message key="yourrhn.jsp.allgroups" /></div>
                </a>

        </rl:listset>
