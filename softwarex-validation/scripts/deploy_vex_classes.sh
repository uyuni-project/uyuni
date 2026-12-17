#!/usr/bin/env bash
# Overlay classes/resources compiled from this checkout in the disposable lab container.
set -euo pipefail

docker exec uyuni-vex-e2e-server sh -lc '
set -e
mkdir -p /tmp/vexclasses
classpath="/usr/share/rhn/lib/*:/usr/share/susemanager/www/tomcat/webapps/rhn/WEB-INF/lib/*"
src=/java/core/src/main/java
javac -proc:none -cp "$classpath" -d /tmp/vexclasses \
  "$src/com/redhat/rhn/manager/audit/ScanDataSource.java" \
  "$src/com/suse/vex/VEXStatus.java" \
  "$src/com/suse/vex/VEXAuditDecision.java" \
  "$src/com/suse/vex/VEXCachingFactory.java" \
  "$src/com/suse/oval/vulnerablepkgextractor/VulnerablePackage.java" \
  "$src/com/redhat/rhn/manager/audit/CVEAuditManagerVEX.java" \
  "$src/com/redhat/rhn/frontend/xmlrpc/audit/CVEAuditHandler.java"
classes=/usr/share/susemanager/www/tomcat/webapps/rhn/WEB-INF/classes
cp -a /tmp/vexclasses/. "$classes/"
resource=/java/core/src/main/resources/com/redhat/rhn/common/db/datasource/xml
install -D -m 0644 "$resource/vex_queries.xml" \
  "$classes/com/redhat/rhn/common/db/datasource/xml/vex_queries.xml"
install -D -m 0644 "$resource/file-list.xml" \
  "$classes/com/redhat/rhn/common/db/datasource/xml/file-list.xml"
systemctl restart tomcat
'
