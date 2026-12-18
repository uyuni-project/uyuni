<%--
SPDX-FileCopyrightText: Red Hat, Inc.
SPDX-FileCopyrightText: SUSE LLC

SPDX-License-Identifier: GPL-2.0-only
--%>

<%@ taglib uri="jakarta.tags.core" prefix="c" %>
<%@ taglib uri="http://rhn.redhat.com/rhn" prefix="rhn" %>
<%@ taglib uri="http://struts.apache.org/tags-bean" prefix="bean" %>
<%@ taglib uri="http://struts.apache.org/tags-html" prefix="html" %>

<html>
<body>
<%@ include
    file="/WEB-INF/pages/common/fragments/configuration/channel/details-header.jspf"%>
<%@ include
    file="/WEB-INF/pages/common/fragments/configuration/files/unsaved_changes_banner.jspf"%>

    <div class="createfragment">
        <!-- create file to channel  -->
        <div class="panel panel-default">
            <div class="panel-heading">
                <h4><bean:message key="addfiles.jsp.create.jspf.title" /> </h4>
            </div>
            <div class="panel-body">
                <html:form
                    styleClass="form-horizontal js-config-unsaved-form"
                    action="/configuration/ChannelCreateFiles.do?ccid=${ccid}">
                    <rhn:csrf />
                    <rhn:submitted />
                    <rhn:require acl="config_channel_type(state)" mixins="com.redhat.rhn.common.security.acl.ConfigAclHandler">
                        <%@ include file="/WEB-INF/pages/common/fragments/configuration/channel/create-defaultperms.jspf" %>
                    </rhn:require>
                    <rhn:require acl="not config_channel_type(state)" mixins="com.redhat.rhn.common.security.acl.ConfigAclHandler">
                        <%@ include file="/WEB-INF/pages/common/fragments/configuration/channel/create.jspf" %>
                    </rhn:require>
                </html:form>
            </div>
        </div>
    </div>
</body>
</html>
