<%--
SPDX-FileCopyrightText: Red Hat, Inc.
SPDX-FileCopyrightText: SUSE LLC

SPDX-License-Identifier: GPL-2.0-only
--%>

<%@ taglib uri="http://rhn.redhat.com/rhn" prefix="rhn" %>
<%@ taglib uri="jakarta.tags.core" prefix="c" %>
<%@ taglib uri="http://struts.apache.org/tags-html" prefix="html" %>
<%@ taglib uri="http://struts.apache.org/tags-bean" prefix="bean" %>


<html>
<head>
    <meta name="name" value="sdc.config.jsp.header" />
</head>
<body>
<%@ include file="/WEB-INF/pages/common/fragments/systems/system-header.jspf" %>

<rhn:toolbar base="h2" icon="header-configuration">
  <bean:message key="sdccreatefile.jsp.header"/>
</rhn:toolbar>

  <div class="page-summary">
    <p>
    <bean:message key="sdccreatefile.jsp.summary"/>
    </p>
  </div>

<%@ include file="/WEB-INF/pages/common/fragments/configuration/files/unsaved_changes_banner.jspf"%>

  <div class="createfragment">
    <html:form styleClass="form-horizontal js-config-unsaved-form" action="/systems/details/configuration/addfiles/CreateFile.do?sid=${system.id}">
      <rhn:csrf />
      <rhn:submitted />
      <%@ include file="/WEB-INF/pages/common/fragments/configuration/channel/create.jspf" %>
    </html:form>
  </div>
</body>
</html>
