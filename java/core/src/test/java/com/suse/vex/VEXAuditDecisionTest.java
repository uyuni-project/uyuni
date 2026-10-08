/*
 * Copyright (c) 2026 SUSE LLC
 *
 * This software is licensed to you under the GNU General Public License,
 * version 2 (GPLv2). There is NO WARRANTY for this software, express or
 * implied, including the implied warranties of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE.
 */
package com.suse.vex;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.redhat.rhn.domain.rhnpackage.PackageEvr;
import com.redhat.rhn.manager.audit.PatchStatus;
import com.suse.oval.ShallowSystemPackage;
import com.suse.oval.vulnerablepkgextractor.VulnerablePackage;

import org.junit.jupiter.api.Test;

import java.util.List;

class VEXAuditDecisionTest {
    private static ShallowSystemPackage installed(String name, String evr) {
        ShallowSystemPackage pkg = new ShallowSystemPackage();
        pkg.setName(name);
        PackageEvr parsed = PackageEvr.parseRpm(evr);
        pkg.setEpoch(parsed.getEpoch());
        pkg.setVersion(parsed.getVersion());
        pkg.setRelease(parsed.getRelease());
        pkg.setType("rpm");
        return pkg;
    }

    private static VulnerablePackage annotation(String name, VEXStatus status, String fix) {
        VulnerablePackage pkg = new VulnerablePackage();
        pkg.setName(name);
        pkg.setVexStatus(status);
        if (fix != null) {
            pkg.setFixVersion(PackageEvr.parseRpm(fix));
        }
        return pkg;
    }

    @Test
    void explicitNotAffectedMatchingPackageIsNotActionable() {
        assertEquals(VEXAuditDecision.Evidence.EXPLICIT_NOT_AFFECTED,
                VEXAuditDecision.evaluate(
                List.of(annotation("curl", VEXStatus.NOT_AFFECTED, null)),
                List.of(installed("curl", "8.0-1"))).getEvidence());
    }

    @Test
    void affectedWithoutFixIsConservative() {
        assertEquals(PatchStatus.AFFECTED_PATCH_UNAVAILABLE, VEXAuditDecision.decide(
                List.of(annotation("curl", VEXStatus.AFFECTED, null)),
                List.of(installed("curl", "8.0-1"))));
    }

    @Test
    void affectedOlderThanFixRemainsAffected() {
        assertEquals(PatchStatus.AFFECTED_PATCH_UNAVAILABLE, VEXAuditDecision.decide(
                List.of(annotation("curl", VEXStatus.AFFECTED, "8.1-2")),
                List.of(installed("curl", "8.0-1"))));
    }

    @Test
    void fixedAtOrAboveFixIsPatched() {
        assertEquals(PatchStatus.PATCHED, VEXAuditDecision.decide(
                List.of(annotation("curl", VEXStatus.PATCHED, "8.1-2")),
                List.of(installed("curl", "8.1-2"))));
    }

    @Test
    void underInvestigationIsNeverSuppressed() {
        assertEquals(PatchStatus.AFFECTED_PATCH_UNAVAILABLE, VEXAuditDecision.decide(
                List.of(annotation("curl", VEXStatus.UNDER_INVESTIGATION, "8.1-2")),
                List.of(installed("curl", "8.1-2"))));
    }

    @Test
    void absentPackageIsHandledSeparatelyFromExplicitNotAffected() {
        assertEquals(VEXAuditDecision.Evidence.NO_INSTALLED_PACKAGE_MATCH,
                VEXAuditDecision.evaluate(
                List.of(annotation("curl", VEXStatus.AFFECTED, null)), List.of()).getEvidence());
        assertEquals(PatchStatus.NOT_AFFECTED, VEXAuditDecision.decide(
                List.of(annotation("curl", VEXStatus.NOT_AFFECTED, null)),
                List.of(installed("curl", "8.0-1"))));
    }

    @Test
    void databaseStatusIsRepresentedByTheJavaModel() {
        VulnerablePackage pkg = new VulnerablePackage();
        pkg.setVexStatus(VEXStatus.fromDatabase("NOT_AFFECTED"));
        assertEquals(VEXStatus.NOT_AFFECTED, pkg.getVexStatus());
    }
}
