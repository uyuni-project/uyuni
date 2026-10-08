/*
 * Copyright (c) 2026 SUSE LLC
 *
 * This software is licensed to you under the GNU General Public License,
 * version 2 (GPLv2). There is NO WARRANTY for this software, express or
 * implied, including the implied warranties of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE.
 */
package com.suse.vex;

import com.redhat.rhn.domain.rhnpackage.PackageEvr;
import com.redhat.rhn.manager.audit.PatchStatus;
import com.suse.oval.ShallowSystemPackage;
import com.suse.oval.vulnerablepkgextractor.VulnerablePackage;

import java.util.List;

/** Pure VEX package decision logic used by the XML-RPC audit manager. */
public final class VEXAuditDecision {
    public enum Evidence {
        EXPLICIT_NOT_AFFECTED,
        NO_INSTALLED_PACKAGE_MATCH,
        ACTIONABLE
    }

    public static final class Result {
        private final PatchStatus patchStatus;
        private final Evidence evidence;

        private Result(PatchStatus patchStatusIn, Evidence evidenceIn) {
            patchStatus = patchStatusIn;
            evidence = evidenceIn;
        }

        public PatchStatus getPatchStatus() {
            return patchStatus;
        }

        public Evidence getEvidence() {
            return evidence;
        }
    }

    private VEXAuditDecision() {
    }

    public static PatchStatus decide(List<VulnerablePackage> annotations,
            List<ShallowSystemPackage> installed) {
        return evaluate(annotations, installed).getPatchStatus();
    }

    public static Result evaluate(List<VulnerablePackage> annotations,
            List<ShallowSystemPackage> installed) {
        boolean explicitNotAffected = false;
        boolean actionable = false;
        for (VulnerablePackage annotation : annotations) {
            List<ShallowSystemPackage> matches = installed.stream()
                    .filter(pkg -> annotation.getName().equals(pkg.getName())).toList();
            if (matches.isEmpty()) {
                continue;
            }
            if (annotation.getVexStatus() == VEXStatus.NOT_AFFECTED) {
                explicitNotAffected = true;
                continue;
            }
            actionable = true;
            if (annotation.getVexStatus() == VEXStatus.UNDER_INVESTIGATION
                    || annotation.getVexStatus() == VEXStatus.UNKNOWN) {
                return new Result(PatchStatus.AFFECTED_PATCH_UNAVAILABLE, Evidence.ACTIONABLE);
            }
            if (annotation.getFixVersion().isEmpty()) {
                return new Result(PatchStatus.AFFECTED_PATCH_UNAVAILABLE, Evidence.ACTIONABLE);
            }
            PackageEvr fix = annotation.getFixVersion().get();
            if (matches.stream().anyMatch(pkg -> pkg.getPackageEVR().compareTo(fix) < 0)) {
                return new Result(PatchStatus.AFFECTED_PATCH_UNAVAILABLE, Evidence.ACTIONABLE);
            }
        }
        if (actionable) {
            return new Result(PatchStatus.PATCHED, Evidence.ACTIONABLE);
        }
        return explicitNotAffected
                ? new Result(PatchStatus.NOT_AFFECTED, Evidence.EXPLICIT_NOT_AFFECTED)
                : new Result(PatchStatus.NOT_AFFECTED, Evidence.NO_INSTALLED_PACKAGE_MATCH);
    }
}
