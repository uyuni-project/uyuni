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
package org.uyuni.search.index;

import static org.uyuni.search.index.IndexDefinition.Param.LAST_ID;
import static org.uyuni.search.index.IndexDefinition.Param.LAST_MODIFIED;

import org.apache.lucene.document.DateTools;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;
import org.uyuni.search.Hit;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The seven searchable object types. The SQL is carried over from the mappers of the old server
 * ({@code src/config/com/redhat/satellite/search/db/*.xml}). Differences are the fixes D1 to D9 of the
 * specification, section 11.1.
 */
public final class IndexDefinitions {

    /** Index name of the packages, {@code admin.updateIndex} calls it {@code packages}. */
    public static final String PACKAGE = "package";
    /** Index name of the errata. */
    public static final String ERRATA = "errata";
    /** Index name of the systems. */
    public static final String SERVER = "server";

    /**
     * Prefix of the {@code object_type} of the checkpoints in {@code rhnIndexerWork}. The old server keeps its
     * checkpoints there as {@code package}, {@code errata} and so on. With the same names, two servers on one database
     * would skip what the other has indexed, and one would reset the checkpoint of the other.
     */
    static final String CHECKPOINT_PREFIX = "uyuni-search/";

    private static final String ID = "id";
    private static final String NOT_AVAILABLE = "N/A";

    private IndexDefinitions() {
    }

    /** The column {@code object_type} has 40 characters, the longest name here has 31. */
    private static String checkpoint(String name) {
        return CHECKPOINT_PREFIX + name;
    }

    /** @return all definitions, in the order the jobs are started */
    public static List<IndexDefinition> all() {
        return List.of(packages(), errata(), server(), hardwareDevice(), snapshotTag(), serverCustomInfo(),
                xccdfIdent());
    }

    /** @return the packages index (D2: changes and deletions are tracked, D9: epoch is indexed) */
    static IndexDefinition packages() {
        return new IndexDefinition(PACKAGE, "packages", checkpoint("package"), ID,
                a -> Analyzers.perField(a.ngram(), keywords(a, ID, "arch", "epoch", "version", "release", "filename")),
                """
                SELECT p.id AS id, pn.name AS name, pe.epoch AS epoch, pe.version AS version,
                       pe.release AS release, pa.label AS arch, p.description AS description, p.summary AS summary
                  FROM rhnPackage p, rhnPackageName pn, rhnPackageEVR pe, rhnPackageArch pa
                 WHERE p.evr_id = pe.id
                   AND p.name_id = pn.id
                   AND p.package_arch_id = pa.id
                   AND (p.id > ? OR p.modified >= ?)
                 ORDER BY p.id ASC
                """,
                List.of(LAST_ID, LAST_MODIFIED), true,
                "SELECT id FROM rhnPackage",
                row -> row.string(ID),
                row -> {
                    Doc doc = new Doc().keyword(ID, row.string(ID));
                    doc.ngramText("name", row.string("name"), true);
                    doc.ngramText("description", row.string("description"), true);
                    doc.ngramText("summary", row.string("summary"), true);
                    doc.keyword("arch", row.string("arch"));
                    doc.keyword("epoch", row.string("epoch"));
                    doc.keyword("version", row.string("version"));
                    doc.keyword("release", row.string("release"));
                    doc.keyword("filename", row.string("name") + "-" + row.string("version") + "-" +
                            row.string("release") + "." + row.string("arch"));
                    return doc.build();
                },
                doc -> new Hit(doc.get(ID), doc.get("name")));
    }

    /** @return the errata index (D1: notes and product are indexed, D3: changes and deletions are tracked) */
    static IndexDefinition errata() {
        return new IndexDefinition(ERRATA, "errata", checkpoint("errata"), ID,
                a -> {
                    Map<String, org.apache.lucene.analysis.Analyzer> fields = keywords(a, ID, "advisoryName");
                    for (String field : List.of("synopsis", "description", "topic", "solution", "notes", "product")) {
                        fields.put(field, a.standard());
                    }
                    return Analyzers.perField(a.ngram(), fields);
                },
                """
                SELECT e.id, e.advisory, e.advisory_name AS advisoryName, e.product, e.description, e.synopsis,
                       e.topic, e.solution, e.notes
                  FROM rhnErrata e
                 WHERE e.id > ? OR e.modified >= ? OR e.last_modified >= ?
                 ORDER BY e.id ASC
                """,
                List.of(LAST_ID, LAST_MODIFIED, LAST_MODIFIED), true,
                "SELECT id FROM rhnErrata",
                row -> row.string(ID),
                row -> {
                    Doc doc = new Doc().keyword(ID, row.string(ID));
                    doc.ngramText("name", row.string("advisory"), true);
                    doc.keyword("advisoryName", row.string("advisoryName"));
                    doc.wordText("synopsis", row.string("synopsis"));
                    doc.wordText("description", row.string("description"));
                    doc.wordText("topic", row.string("topic"));
                    doc.wordText("solution", row.string("solution"));
                    doc.wordText("notes", row.string("notes"));
                    doc.wordText("product", row.string("product"));
                    return doc.build();
                },
                doc -> new Hit(doc.get(ID), doc.get("name")));
    }

    private static final List<String> SERVER_TEXT_FIELDS = List.of("description", "info", "runningKernel",
            "machine", "rack", "room", "building", "address1", "address2", "city", "state", "country", "ipaddr",
            "ip6addr", "dmiVendor", "dmiSystem", "dmiProduct", "dmiBiosVendor", "dmiBiosVersion", "dmiBiosRelease",
            "dmiAsset", "dmiBoard", "cpuCache", "cpuFamily", "cpuStepping", "cpuFlags", "cpuModel", "cpuVersion",
            "cpuVendor", "cpuAcpiVersion", "cpuApic", "cpuApmVersion", "cpuChipset", "uuid");

    /** @return the systems index */
    static IndexDefinition server() {
        return new IndexDefinition(SERVER, "server", checkpoint("server"), ID,
                a -> {
                    Map<String, org.apache.lucene.analysis.Analyzer> fields = keywords(a, ID, "checkin",
                            "registered", "ram", "swap", "cpuMHz", "cpuNumberOfCpus");
                    fields.put("name", a.serverName());
                    fields.put("hostname", a.serverName());
                    fields.put("name" + Analyzers.WORD_SUFFIX, a.serverNameWords());
                    fields.put("hostname" + Analyzers.WORD_SUFFIX, a.serverNameWords());
                    return Analyzers.perField(a.ngram(), fields);
                },
                """
                SELECT s.id AS id, s.name AS name, s.description AS description, s.info AS info,
                       s.created AS registered, s.running_kernel AS runningKernel,
                       sl.machine AS machine, sl.rack AS rack, sl.room AS room, sl.building AS building,
                       sl.address1 AS address1, sl.address2 AS address2, sl.city AS city, sl.state AS state,
                       sl.country AS country, s.hostname AS hostname,
                       addresses.ipaddr AS ipaddr, addresses.ip6addr AS ip6addr,
                       dmi.vendor AS dmiVendor, dmi.system AS dmiSystem, dmi.product AS dmiProduct,
                       dmi.bios_vendor AS dmiBiosVendor, dmi.bios_version AS dmiBiosVersion,
                       dmi.bios_release AS dmiBiosRelease, dmi.asset AS dmiAsset, dmi.board AS dmiBoard,
                       cpu.bogomips AS cpuBogoMIPS, cpu.cache AS cpuCache, cpu.family AS cpuFamily,
                       cpu.mhz AS cpuMHz, cpu.stepping AS cpuStepping, cpu.flags AS cpuFlags,
                       cpu.model AS cpuModel, cpu.version AS cpuVersion, cpu.vendor AS cpuVendor,
                       cpu.nrcpu AS cpuNumberOfCpus, cpu.acpiversion AS cpuAcpiVersion, cpu.apic AS cpuApic,
                       cpu.apmversion AS cpuApmVersion, cpu.chipset AS cpuChipset,
                       si.checkin AS checkin, rr.ram AS ram, rr.swap AS swap, vi.uuid AS uuid
                  FROM rhnServer s
                       LEFT OUTER JOIN rhnServerInfo si ON s.id = si.server_id
                       LEFT OUTER JOIN rhnRam rr ON s.id = rr.server_id
                       LEFT OUTER JOIN rhnServerLocation sl ON s.id = sl.server_id
                       LEFT OUTER JOIN rhnServerDmi dmi ON s.id = dmi.server_id
                       LEFT OUTER JOIN rhnCPU cpu ON s.id = cpu.server_id
                       LEFT OUTER JOIN rhnVirtualInstance vi ON s.id = vi.virtual_system_id
                       LEFT OUTER JOIN (SELECT rsni.server_id, rsni.modified, rsna4.address AS ipaddr,
                                               rsna6.address AS ip6addr
                                          FROM rhnservernetinterface rsni
                                               LEFT OUTER JOIN rhnservernetaddress4 rsna4
                                                    ON rsni.id = rsna4.interface_id
                                               LEFT OUTER JOIN rhnservernetaddress6 rsna6
                                                    ON rsni.id = rsna6.interface_id
                                         WHERE is_primary = 'Y') AS addresses ON addresses.server_id = s.id
                 WHERE (s.modified >= ?
                        OR addresses.modified >= ?
                        OR si.checkin >= ?
                        OR rr.modified >= ?
                        OR sl.modified >= ?
                        OR dmi.modified >= ?
                        OR cpu.modified >= ?
                        OR s.id > ?)
                 ORDER BY s.id ASC
                """,
                List.of(LAST_MODIFIED, LAST_MODIFIED, LAST_MODIFIED, LAST_MODIFIED, LAST_MODIFIED, LAST_MODIFIED,
                        LAST_MODIFIED, LAST_ID),
                true,
                "SELECT id FROM rhnServer",
                row -> row.string(ID),
                row -> {
                    Doc doc = new Doc().keyword(ID, row.string(ID));
                    doc.ngramText("system_id", row.string(ID), true);
                    doc.ngramText("name", row.string("name"), true);
                    doc.ngramText("hostname", row.string("hostname"), true);
                    SERVER_TEXT_FIELDS.forEach(field -> doc.ngramText(field, row.string(field), true));
                    doc.ngramText("cpuBogoMIPs", Optional.ofNullable(row.truncated("cpuBogoMIPS"))
                            .map(String::valueOf).orElse(null), true);
                    doc.keyword("checkin", minute(row.instant("checkin")));
                    doc.keyword("registered", minute(row.instant("registered")));
                    doc.keyword("ram", encoded(row.truncated("ram")));
                    doc.keyword("swap", encoded(row.truncated("swap")));
                    doc.keyword("cpuMHz", encoded(row.rounded("cpuMHz")));
                    doc.keyword("cpuNumberOfCpus", encoded(row.truncated("cpuNumberOfCpus")));
                    return doc.build();
                },
                doc -> {
                    Hit hit = new Hit(doc.get(ID), doc.get("name"));
                    hit.setUuid(Optional.ofNullable(doc.get("uuid")).orElse(""));
                    return hit;
                });
    }

    /** @return the hardware devices index */
    static IndexDefinition hardwareDevice() {
        return new IndexDefinition("hwdevice", "hwdevice", checkpoint("hwdevice"), ID,
                a -> Analyzers.perField(a.ngram(), keywords(a, ID, "serverId", "pciType")),
                """
                SELECT rd.id AS id, rd.server_id AS serverId, rd.class AS classInfo, rd.bus AS bus,
                       rd.detached AS detached, rd.device AS device, rd.driver AS driver,
                       rd.description AS description, rd.prop1 AS vendorId, rd.prop2 AS deviceId,
                       rd.prop3 AS subVendorId, rd.prop4 AS subDeviceId, rd.pcitype AS pciType
                  FROM rhnDevice rd
                 WHERE rd.id > ?
                 ORDER BY rd.id ASC
                """,
                List.of(LAST_ID), true,
                "SELECT id FROM rhnDevice",
                row -> row.string(ID),
                row -> {
                    Doc doc = new Doc().keyword(ID, row.string(ID));
                    doc.keyword("serverId", row.string("serverId"));
                    doc.keyword("pciType", row.string("pciType"));
                    for (String field : List.of("classInfo", "bus", "detached", "device", "driver", "description",
                            "vendorId", "deviceId", "subVendorId", "subDeviceId")) {
                        doc.ngramText(field, row.string(field), true);
                    }
                    return doc.build();
                },
                doc -> {
                    Hit hit = new Hit(doc.get(ID), Optional.ofNullable(doc.get("description")).orElse(""));
                    hit.getExtras().put("serverId", Optional.ofNullable(doc.get("serverId")).orElse(NOT_AVAILABLE));
                    return hit;
                });
    }

    /** @return the snapshot tags index (D6: driven by the modification time only) */
    static IndexDefinition snapshotTag() {
        String uniqueField = "uniqId";
        return new IndexDefinition("snapshotTag", "snapshotTag", checkpoint("snapshot_tag"), uniqueField,
                a -> Analyzers.perField(a.ngram(), keywords(a, ID, uniqueField, "snapshotId", "tagNameId",
                        "serverId", "orgId", "created", "modified")),
                """
                SELECT rt.id AS id, rst.snapshot_id AS snapshotId, rtn.id AS tagNameId, rst.server_id AS serverId,
                       rt.org_id AS orgId, rtn.name AS name,
                       TO_CHAR(rst.created, 'YYYY-MM-DD HH24-MI-SS') AS created,
                       TO_CHAR(rst.modified, 'YYYY-MM-DD HH24-MI-SS') AS modified
                  FROM rhnSnapshotTag rst
                       INNER JOIN rhnTag rt ON rst.tag_id = rt.id
                       INNER JOIN rhnTagName rtn ON rt.name_id = rtn.id
                 WHERE rst.modified >= ?
                 ORDER BY rst.snapshot_id ASC
                """,
                List.of(LAST_MODIFIED), false,
                "SELECT server_id AS serverId, snapshot_id AS snapshotId FROM rhnSnapshotTag",
                row -> row.string("serverId") + "-" + row.string("snapshotId"),
                row -> {
                    Doc doc = new Doc().keyword(ID, row.string(ID));
                    doc.keyword(uniqueField, row.string("serverId") + "-" + row.string("snapshotId"));
                    for (String field : List.of("snapshotId", "tagNameId", "serverId", "orgId", "created",
                            "modified")) {
                        doc.keyword(field, row.string(field));
                    }
                    doc.ngramText("name", row.string("name"), true);
                    return doc.build();
                },
                doc -> {
                    Hit hit = new Hit(doc.get(ID), Optional.ofNullable(doc.get("name")).orElse(""));
                    hit.getExtras().put("serverId", Optional.ofNullable(doc.get("serverId")).orElse(NOT_AVAILABLE));
                    hit.getExtras().put("snapshotId",
                            Optional.ofNullable(doc.get("snapshotId")).orElse(NOT_AVAILABLE));
                    return hit;
                });
    }

    /** @return the custom system info index (D7: driven by the modification time only) */
    static IndexDefinition serverCustomInfo() {
        return new IndexDefinition("serverCustomInfo", "serverCustomInfo", checkpoint("server_custom_info"), ID,
                a -> Analyzers.perField(a.ngram(), keywords(a, ID, "serverId", "created", "modified", "createdBy",
                        "lastModifiedBy")),
                """
                SELECT rscdv.key_id AS keyId, rscdv.server_id AS serverId, rscdv.value AS value,
                       rscdv.created_by AS createdBy, rscdv.last_modified_by AS lastModifiedBy,
                       rcdk.label AS label,
                       TO_CHAR(rscdv.created, 'YYYY-MM-DD HH24-MI-SS') AS created,
                       TO_CHAR(rscdv.modified, 'YYYY-MM-DD HH24-MI-SS') AS modified
                  FROM rhnServerCustomDataValue rscdv
                       INNER JOIN rhnCustomDataKey rcdk ON rcdk.id = rscdv.key_id
                 WHERE rscdv.modified >= ?
                 ORDER BY rscdv.key_id ASC
                """,
                List.of(LAST_MODIFIED), false,
                "SELECT server_id AS serverId, key_id AS keyId FROM rhnServerCustomDataValue",
                row -> row.string("serverId") + "-" + row.string("keyId"),
                row -> {
                    Doc doc = new Doc().keyword(ID, row.string("serverId") + "-" + row.string("keyId"));
                    for (String field : List.of("serverId", "createdBy", "lastModifiedBy", "created", "modified")) {
                        doc.keyword(field, row.string(field));
                    }
                    doc.ngramText("value", row.string("value"), true);
                    doc.ngramText("label", row.string("label"), true);
                    return doc.build();
                },
                doc -> {
                    Hit hit = new Hit(doc.get(ID), "");
                    hit.getExtras().put("serverId", Optional.ofNullable(doc.get("serverId")).orElse(NOT_AVAILABLE));
                    hit.getExtras().put("value", Optional.ofNullable(doc.get("value")).orElse(NOT_AVAILABLE));
                    return hit;
                });
    }

    /** @return the XCCDF identifiers index */
    static IndexDefinition xccdfIdent() {
        return new IndexDefinition("xccdfIdent", "xccdfIdent", checkpoint("xccdf_ident"), ID,
                a -> Analyzers.perField(a.ngram(), keywords(a, ID)),
                "SELECT id, identifier FROM rhnXccdfIdent WHERE id > ? ORDER BY id ASC",
                List.of(LAST_ID), true,
                "SELECT id FROM rhnXccdfIdent",
                row -> row.string(ID),
                row -> {
                    Doc doc = new Doc().keyword(ID, row.string(ID));
                    doc.ngramText("identifier", row.string("identifier"), true);
                    return doc.build();
                },
                doc -> new Hit(doc.get(ID), Optional.ofNullable(doc.get("identifier")).orElse("")));
    }

    private static Map<String, org.apache.lucene.analysis.Analyzer> keywords(Analyzers analyzers,
            String... fields) {
        Map<String, org.apache.lucene.analysis.Analyzer> map = new LinkedHashMap<>();
        for (String field : fields) {
            map.put(field, analyzers.keyword());
        }
        return map;
    }

    private static String minute(Instant instant) {
        return instant == null ? null : DateTools.timeToString(instant.toEpochMilli(), DateTools.Resolution.MINUTE);
    }

    private static String encoded(Long number) {
        return number == null ? null : NumberCodec.encode(number);
    }

    /** Builds a document, leaving out null and empty values. */
    private static final class Doc {
        private final Document document = new Document();

        Doc keyword(String field, String value) {
            if (value != null && !value.isEmpty()) {
                document.add(new StringField(field, value, Field.Store.YES));
            }
            return this;
        }

        /** A text field that is expanded into n-grams, with a companion field of its whole words. */
        Doc ngramText(String field, String value, boolean stored) {
            if (value != null && !value.isEmpty()) {
                document.add(new TextField(field, value, stored ? Field.Store.YES : Field.Store.NO));
                document.add(new TextField(field + Analyzers.WORD_SUFFIX, value, Field.Store.NO));
            }
            return this;
        }

        /** A text field that is searched as words, not stored. */
        Doc wordText(String field, String value) {
            if (value != null && !value.isEmpty()) {
                document.add(new TextField(field, value, Field.Store.NO));
            }
            return this;
        }

        Document build() {
            return document;
        }
    }

    /**
     * @param definitions the definitions
     * @param name an index name
     * @return the definition of the index
     */
    public static Optional<IndexDefinition> byName(List<IndexDefinition> definitions, String name) {
        return definitions.stream().filter(d -> d.name().equals(name)).findFirst();
    }

    /**
     * @param definitions the definitions
     * @param taskName a task name of {@code admin.updateIndex}
     * @return the definition of the job
     */
    public static Optional<IndexDefinition> byTaskName(List<IndexDefinition> definitions, String taskName) {
        return definitions.stream().filter(d -> d.taskName().equals(taskName)).findFirst();
    }
}
