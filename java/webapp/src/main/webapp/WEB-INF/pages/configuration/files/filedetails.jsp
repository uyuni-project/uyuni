<%--
SPDX-FileCopyrightText: Red Hat, Inc.
SPDX-FileCopyrightText: SUSE LLC

SPDX-License-Identifier: GPL-2.0-only
--%>

<%@ taglib uri="jakarta.tags.core" prefix="c"%>
<%@ taglib uri="http://rhn.redhat.com/rhn" prefix="rhn"%>
<%@ taglib uri="http://struts.apache.org/tags-bean"
        prefix="bean"%>
<%@ taglib uri="http://struts.apache.org/tags-html"
        prefix="html"%>


<html>
<head>
</head>
<body>
<%@ include file="/WEB-INF/pages/common/fragments/configuration/files/header.jspf"%>
<%@ include file="/WEB-INF/pages/common/fragments/configuration/files/unsaved_changes_banner.jspf"%>

<html:form styleClass="js-config-unsaved-form" action="/configuration/file/FileDetails.do?cfid=${file.id}&amp;crid=${revision.id}">
    <rhn:csrf />
        <html:hidden property="submitted" value="true"/>

        <div class="row">
            <div class="col-md-auto details-column-left">
              <%@ include file="/WEB-INF/pages/common/fragments/configuration/files/details.jspf"%>
            </div>

            <div class="col-md-auto details-column-right">
                <rhn:require acl="is_in_state_channel()" mixins="com.redhat.rhn.common.security.acl.ConfigAclHandler">
                    <%@ include file="/WEB-INF/pages/common/fragments/configuration/files/properties-defaultperms.jspf"%>
                </rhn:require>
                <rhn:require acl="not is_in_state_channel()" mixins="com.redhat.rhn.common.security.acl.ConfigAclHandler">
                    <%@ include file="/WEB-INF/pages/common/fragments/configuration/files/properties.jspf"%>
                </rhn:require>
            </div>
        </div>
        <c:if test="${revision.file || revision.sls}">
          <div class="row">
              <div class="col-md-12">
                <%@ include file="/WEB-INF/pages/common/fragments/configuration/files/add_details.jspf"%>
              </div>
          </div>

          <div class="row">
              <div class="col-md-12">
                <%@ include file="/WEB-INF/pages/common/fragments/configuration/files/contents.jspf"%>
              </div>
          </div>
        </c:if>

        <rhn:require acl="config_channel_editable()"
             mixins="com.redhat.rhn.common.security.acl.ConfigAclHandler">
        <div>
            <html:submit styleClass="btn btn-primary"><bean:message key="filedetails.jsp.update" /></html:submit>
        </div>
        </rhn:require>
</html:form>
<hr/>
<rhn:require acl="is_file();config_channel_editable()"
             mixins="com.redhat.rhn.common.security.acl.ConfigAclHandler">
        <%@ include file="/WEB-INF/pages/common/fragments/configuration/files/upload.jspf" %>
</rhn:require>
</body>
</html>
