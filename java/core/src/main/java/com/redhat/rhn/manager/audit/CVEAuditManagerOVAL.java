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

package com.redhat.rhn.manager.audit;


import static com.redhat.rhn.manager.audit.CVEAuditManager.SUCCESSOR_PRODUCT_RANK_BOUNDARY;

import com.redhat.rhn.common.conf.ConfigDefaults;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.server.ServerFactory;
import com.redhat.rhn.domain.user.User;

import com.suse.oval.OVALCachingFactory;
import com.suse.oval.OVALCleaner;
import com.suse.oval.OsFamily;
import com.suse.oval.config.OVALConfig;
import com.suse.oval.config.OVALConfigLoader;
import com.suse.oval.ovaldownloader.OVALDownloadResult;
import com.suse.oval.ovaldownloader.OVALDownloader;
import com.suse.oval.ovaltypes.OvalRootType;
import com.suse.oval.parser.OVALResources;
import com.suse.oval.parser.OvalParser;
import com.suse.oval.vulnerablepkgextractor.VulnerablePackage;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * This class, same as {@link CVEAuditManager}, provides the functionality of CVE auditing.It bases its evaluation on
 * OVAL data, in addition to channels data. Therefore, it provides more accurate results.
 * <p>
 * We can't get rid of {@link CVEAuditManager} yet because not all supported Linux distributions provide
 * OVAL vulnerability definitions, thus, we fall back to {@link CVEAuditManager} in that case.
 *
 */
public class CVEAuditManagerOVAL {

    private static final Logger LOG = LogManager.getLogger(CVEAuditManagerOVAL.class);

    private CVEAuditManagerOVAL() {

    }

    /**
     * List visible systems with their patch status regarding a given CVE identifier.
     *
     * @param user the calling user
     * @param cveIdentifier the CVE identifier to lookup
     * @param patchStatuses the patch statuses
     * @return list of system records with patch status
     * @throws UnknownCVEIdentifierException if the CVE number is not known
     */
    public static List<CVEAuditServer> listSystemsByPatchStatus(User user, String cveIdentifier,
                                                                Set<PatchStatus> patchStatuses)
            throws UnknownCVEIdentifierException {
        if (isCVEIdentifierUnknown(cveIdentifier)) {
            throw new UnknownCVEIdentifierException();
        }

        List<CVEAuditServer> result = new ArrayList<>();

        List<CVEAuditManager.CVEPatchStatus> results = CVEAuditManager.listSystemsByPatchStatus(user, cveIdentifier)
                .toList();

        // Group the results by system
        Map<Long, List<CVEAuditManager.CVEPatchStatus>> resultsBySystem =
                results.stream().collect(Collectors.groupingBy(CVEAuditManager.CVEPatchStatus::getSystemId));

        Set<Server> clients = user.getServers();
        boolean ovalEnabled = ConfigDefaults.get().isOvalEnabledForCveAudit() &&
                OVALCachingFactory.canAuditCVE(cveIdentifier);

        Set<String> ovalPlatformCpes = ovalEnabled ?
                OVALCachingFactory.getOVALPlatformCpes() :
                Collections.emptySet();
        Set<Long> serversWithErrata = clients.isEmpty() ?
                Collections.emptySet() :
                OVALCachingFactory.getServersWithErrata(user.getId());
        Map<String, Boolean> cpeAvailabilityCache = new HashMap<>();
        OVALConfig config = null;
        Set<Long> ovalServerIds = clients.stream()
                .filter(clientServer -> {
                    String cpe = clientServer.getCpe();
                    return ovalEnabled && cpe != null &&
                            cpeAvailabilityCache.computeIfAbsent(cpe,
                                    value -> isCpeCoveredByOval(value, ovalPlatformCpes));
                })
                .map(Server::getId)
                .collect(Collectors.toSet());
        Map<Long, List<VulnerablePackage>> vulnerablePackagesByServer =
                OVALCachingFactory.getVulnerablePackagesByProductAndCve(ovalServerIds, cveIdentifier);

        for (Server clientServer : clients) {
            CVEAuditSystemBuilder auditWithChannelsResult = null;
            CVEAuditSystemBuilder auditWithOVALResult = null;

            Optional<OVALOsProduct> productOpt = new OsReleasePair(
                    clientServer.getOs(), clientServer.getRelease()).toOVALOsProduct();
            boolean isOvalSupported = false;
            if (productOpt.isPresent()) {
                OVALOsProduct product = productOpt.get();
                if (config == null) {
                    config = OVALConfigLoader.loadDefaultConfig();
                }
                isOvalSupported = config.lookupSourceInfo(
                        product.getOsFamily(), product.getOsVersion()).isPresent();
            }

            if (ovalServerIds.contains(clientServer.getId())) {
                auditWithOVALResult = doAuditSystem(resultsBySystem.get(clientServer.getId()),
                        clientServer, vulnerablePackagesByServer.getOrDefault(clientServer.getId(),
                                Collections.emptyList()));
            }

            if (serversWithErrata.contains(clientServer.getId())) {
                auditWithChannelsResult =
                        CVEAuditManager.doAuditSystem(clientServer.getId(), resultsBySystem.get(clientServer.getId()));
            }

            CVEAuditSystemBuilder auditResult;
            if (auditWithOVALResult != null && auditWithChannelsResult != null) {
                auditWithOVALResult.setChannels(auditWithChannelsResult.getChannels());
                auditWithOVALResult.setErratas(auditWithChannelsResult.getErratas());
                auditWithOVALResult.setScanDataSources(ScanDataSource.OVAL, ScanDataSource.CHANNELS);
                auditResult = auditWithOVALResult;
            }
            else if (auditWithOVALResult != null) {
                auditWithOVALResult.setChannels(Collections.emptySet());
                auditWithOVALResult.setErratas(Collections.emptySet());
                auditWithOVALResult.setScanDataSources(ScanDataSource.OVAL);
                auditResult = auditWithOVALResult;
            }
            else if (auditWithChannelsResult != null) {
                if (isOvalSupported) {
                    auditWithChannelsResult.setScanDataSources(ScanDataSource.CHANNELS);
                }
                else {
                    auditWithChannelsResult.setScanDataSources(
                            ScanDataSource.CHANNELS, ScanDataSource.OVAL_UNSUPPORTED);
                }
                auditResult = auditWithChannelsResult;
            }
            else {
                auditResult = new CVEAuditSystemBuilder(clientServer.getId());
                auditResult.setPatchStatus(PatchStatus.UNKNOWN);
                auditResult.setSystemID(clientServer.getId());
                auditResult.setSystemName(clientServer.getName());
                if (!isOvalSupported) {
                    auditResult.setScanDataSources(ScanDataSource.OVAL_UNSUPPORTED);
                }
            }

            if (patchStatuses.contains(auditResult.getPatchStatus())) {
                result.add(new CVEAuditServer(
                        auditResult.getId(),
                        auditResult.getSystemName(),
                        auditResult.getPatchStatus(),
                        auditResult.getChannels(),
                        auditResult.getErratas(),
                        auditResult.getScanDataSources()));
            }
        }

        return result;
    }

    private static boolean isCpeCoveredByOval(String cpe, Set<String> ovalPlatformCpes) {
        return cpe != null && ovalPlatformCpes.stream()
                .anyMatch(ovalCpe -> cpe.startsWith(ovalCpe) || ovalCpe.startsWith(cpe));
    }

    /**
     * Check if we have any erratas assigned to the client's CVE channels.
     *
     * @param clientServer the server to check
     * @return {@code True}
     * */
    public static boolean checkChannelsErrataAvailability(Server clientServer) {
        return OVALCachingFactory.checkChannelsErrataAvailability(clientServer.getId());
    }

    private static boolean isCVEIdentifierUnknown(String cveIdentifier) {
        return !OVALCachingFactory.canAuditCVE(cveIdentifier) && CVEAuditManager.isCVEIdentifierUnknown(cveIdentifier);
    }

    /**
     * Audit the given {@code clientServer} regarding the given CVE identifier based on OVAL and Channels data.
     *
     * @param clientServer the server to audit
     * @param results list produced by {@link CVEAuditManager#listSystemsByPatchStatus(User, String)},
     *                helpful for determining the availability of a patch for the vulnerability in channels.
     * @param cveIdentifier the CVE identifier
     * @return a record with data about a single system containing that system's patch status regarding a certain
     * given CVE identifier as well as sets of relevant channels and erratas.
     * */
    public static CVEAuditSystemBuilder doAuditSystem(String cveIdentifier,
                                                      List<CVEAuditManager.CVEPatchStatus> results,
                                                      Server clientServer) {
        return doAuditSystem(results, clientServer,
                OVALCachingFactory.getVulnerablePackagesByProductAndCve(clientServer.getId(), cveIdentifier));
    }

    private static CVEAuditSystemBuilder doAuditSystem(List<CVEAuditManager.CVEPatchStatus> results,
                                                      Server clientServer,
                                                      List<VulnerablePackage> clientProductVulnerablePackages) {
        // It's possible to find more than one patch for a particular package in the available channels. It's NOT
        // necessary to apply all of them because they will have the same outcome i.e. patch the package
        // instead we need to choose only one. To choose the one, we rank patches based on the channel they come
        // from .e.g. assigned, successor product, etc. And for each vulnerable package we keep only the highest
        // ranking patch.
        results = keepOnlyPatchCandidates(results);

        CVEAuditSystemBuilder cveAuditServerBuilder = new CVEAuditSystemBuilder(clientServer.getId());
        cveAuditServerBuilder.setSystemName(clientServer.getName());

        LOG.debug("Client vulnerable packages: {}", clientProductVulnerablePackages);

        if (clientProductVulnerablePackages.isEmpty()) {
            cveAuditServerBuilder.setPatchStatus(PatchStatus.NOT_AFFECTED);
            return cveAuditServerBuilder;
        }

        // The list of vulnerable packages for which a patch has been released
        Set<VulnerablePackage> patchedVulnerablePackages = clientProductVulnerablePackages.stream()
                .filter(vulnerablePackage -> vulnerablePackage.getFixVersion().isPresent()).collect(
                        Collectors.toSet());

        Set<VulnerablePackage> unpatchedVulnerablePackages = clientProductVulnerablePackages.stream()
                .filter(vulnerablePackage -> vulnerablePackage.getFixVersion().isEmpty()).collect(
                        Collectors.toSet());

        boolean allPackagesUnpatched = unpatchedVulnerablePackages.size() == clientProductVulnerablePackages.size();

        if (allPackagesUnpatched) {
            cveAuditServerBuilder.setPatchStatus(PatchStatus.AFFECTED_PATCH_UNAVAILABLE);
        }
        else {
            boolean allPackagesPatched =
                    clientProductVulnerablePackages.stream().noneMatch(VulnerablePackage::getAffected);

            if (allPackagesPatched) {
                cveAuditServerBuilder.setPatchStatus(PatchStatus.PATCHED);
            }
            else {
                List<CVEAuditManager.CVEPatchStatus> patchesInAssignedChannels = results.stream()
                        .filter(CVEAuditManager.CVEPatchStatus::isChannelAssigned)
                        .toList();

                List<CVEAuditManager.CVEPatchStatus> patchesInUnassignedChannels = results.stream()
                        .filter(cvePatchStatus -> !cvePatchStatus.isChannelAssigned())
                        .toList();

                long numberOfPackagesWithPatchInAssignedChannels =
                        patchedVulnerablePackages.stream().filter(patchedPackage -> patchesInAssignedChannels
                                .stream()
                                .anyMatch(patch ->
                                        patch.getPackageName().equals(Optional.of(patchedPackage.getName()))
                                )
                        ).count();

                boolean allPackagesHavePatchInAssignedChannels =
                        numberOfPackagesWithPatchInAssignedChannels == patchedVulnerablePackages.size();
                boolean somePackagesHavePatchInAssignedChannels = numberOfPackagesWithPatchInAssignedChannels > 0;

                if (allPackagesHavePatchInAssignedChannels) {
                    cveAuditServerBuilder.setPatchStatus(PatchStatus.AFFECTED_FULL_PATCH_APPLICABLE);
                }
                else if (somePackagesHavePatchInAssignedChannels) {
                    cveAuditServerBuilder.setPatchStatus(PatchStatus.AFFECTED_PARTIAL_PATCH_APPLICABLE);
                }
                else {
                    long numberOfPackagesWithPatchInUnassignedChannels =
                            patchedVulnerablePackages.stream().filter(patchedPackage -> patchesInUnassignedChannels
                                    .stream()
                                    .anyMatch(patch ->
                                            patch.getPackageName().equals(Optional.of(patchedPackage.getName()))
                                    )
                            ).count();

                    boolean somePackagesHavePatchInUnassignedChannels =
                            numberOfPackagesWithPatchInUnassignedChannels > 0 &&
                                    numberOfPackagesWithPatchInUnassignedChannels == patchedVulnerablePackages.size();

                    boolean allPackagesHavePatchInUnassignedChannels =
                            numberOfPackagesWithPatchInUnassignedChannels == patchedVulnerablePackages.size();

                    if (allPackagesHavePatchInUnassignedChannels) {
                        boolean allPackagesHavePatchInSuccessorChannel = patchesInUnassignedChannels.stream()
                                .allMatch(patch ->
                                        patch.getChannelRank().orElse(0L) >= SUCCESSOR_PRODUCT_RANK_BOUNDARY);
                        if (allPackagesHavePatchInSuccessorChannel) {
                            cveAuditServerBuilder
                                    .setPatchStatus(PatchStatus.AFFECTED_PATCH_INAPPLICABLE_SUCCESSOR_PRODUCT);
                        }
                        else {
                            cveAuditServerBuilder.setPatchStatus(PatchStatus.AFFECTED_PATCH_INAPPLICABLE);
                        }
                    }
                    else if (somePackagesHavePatchInUnassignedChannels) {
                        cveAuditServerBuilder.setPatchStatus(PatchStatus.AFFECTED_PATCH_INAPPLICABLE);
                    }
                    else {
                        cveAuditServerBuilder.setPatchStatus(PatchStatus.AFFECTED_PATCH_UNAVAILABLE_IN_UYUNI);
                    }
                }
            }
        }

        LOG.debug("'{}' patch status: {}", cveAuditServerBuilder.getSystemName(),
                cveAuditServerBuilder.getPatchStatus());

        return cveAuditServerBuilder;
    }

    private static List<CVEAuditManager.CVEPatchStatus> keepOnlyPatchCandidates(
            List<CVEAuditManager.CVEPatchStatus> results) {
        List<CVEAuditManager.CVEPatchStatus> patchCandidates = new ArrayList<>();

        Map<String, List<CVEAuditManager.CVEPatchStatus>> resultsByPackage = results.stream()
                .filter(result -> result.getPackageName().isPresent())
                .collect(Collectors.groupingBy(r -> r.getPackageName().get()));

        for (Map.Entry<String, List<CVEAuditManager.CVEPatchStatus>> entry : resultsByPackage.entrySet()) {
            List<CVEAuditManager.CVEPatchStatus> packageResults = entry.getValue();
            CVEAuditManager.getPatchCandidateResult(packageResults).ifPresent(patchCandidates::add);
        }

        return patchCandidates;
    }

    /**
     * List visible images with their patch status regarding a given CVE identifier.
     *
     * @param user the calling user
     * @param cveIdentifier the CVE identifier to lookup
     * @param patchStatuses the patch statuses
     * @return list of images records with patch status
     * @throws UnknownCVEIdentifierException if the CVE number is not known
     */
    public static List<CVEAuditImage> listImagesByPatchStatus(User user,
                                                              String cveIdentifier, Set<PatchStatus> patchStatuses)
            throws UnknownCVEIdentifierException {
        return CVEAuditManager.listImagesByPatchStatus(user, cveIdentifier, patchStatuses);
    }

    /**
     * Populate channels for CVE Audit
     * */
    public static void populateCVEChannels() {
        CVEAuditManager.populateCVEChannels();
    }

    /**
     * Launches the OVAL synchronization process
     * */
    public static void syncOVAL() {
        Date startDate = new Date();
        Set<OVALOsProduct> osProductsToSync = getProductsToSync();

        LOG.debug("Detected {} products eligible for OVAL synchronization: {}",
            osProductsToSync.size(), osProductsToSync);

        OVALDownloader ovalDownloader = new OVALDownloader(OVALConfigLoader.loadDefaultConfig());
        for (OVALOsProduct osProduct : osProductsToSync) {
            try {
                syncOVALForProduct(osProduct, ovalDownloader);
            }
            catch (Exception e) {
                LOG.error("Failed to sync OVAL for OS product '{} {}'",
                        osProduct.getOsFamily().fullname(), osProduct.getOsVersion(), e);
            }
        }

        LOG.info("Deleting old OVAL metadata older than {}", startDate);
        try {
            OVALCachingFactory.deleteOldOVALMetadata(startDate);
        }
        catch (Exception e) {
            LOG.error("Failed to delete old OVAL metadata", e);
        }
    }

    private static void syncOVALForProduct(OVALOsProduct osProduct, OVALDownloader ovalDownloader) {
        LOG.debug("Downloading OVAL for {} {}", osProduct.getOsFamily(), osProduct.getOsVersion());
        OVALDownloadResult downloadResult;
        try {
            downloadResult = ovalDownloader.download(osProduct.getOsFamily(), osProduct.getOsVersion());
        }
        catch (IOException e) {
            throw new RuntimeException("Failed to download OVAL data", e);
        }
        LOG.debug("Downloading finished");

        LOG.debug("OVAL vulnerability file: {}",
                downloadResult.getVulnerabilityFile().map(File::getAbsoluteFile).orElse(null));
        LOG.debug("OVAL patch file: {}", downloadResult.getPatchFile().map(File::getAbsoluteFile).orElse(null));

        downloadResult.getVulnerabilityFile().ifPresent(ovalVulnerabilityFile -> {
            extractAndSaveOVALData(osProduct, ovalVulnerabilityFile);
            LOG.debug("Saving Vulnerability OVAL for {} {}", osProduct.getOsFamily(), osProduct.getOsVersion());
        });

        downloadResult.getPatchFile().ifPresent(patchFile -> {
            extractAndSaveOVALData(osProduct, patchFile);
            LOG.debug("Saving Patch OVAL for {} {}", osProduct.getOsFamily(), osProduct.getOsVersion());
        });

        LOG.debug("Saving OVAL finished");
    }

    /**
     * Extracts OVAL metadata from the given {@code ovalFile}, clean it and save it to the database.
     * */
    private static void extractAndSaveOVALData(OVALOsProduct product, File ovalFile) {
        OvalParser ovalParser = new OvalParser();
        OVALResources ovalResources = ovalParser.parseResources(ovalFile);
        AtomicInteger totalDefinitions = new AtomicInteger();
        AtomicInteger totalSavedPackages = new AtomicInteger();

        ovalParser.parseDefinitionsInBulk(ovalFile, definitionsBulk -> {
            totalDefinitions.addAndGet(definitionsBulk.size());

            OvalRootType ovalRoot = new OvalRootType();
            ovalRoot.setDefinitions(definitionsBulk);
            ovalRoot.setTests(ovalResources.getTests());
            ovalRoot.setObjects(ovalResources.getObjects());
            ovalRoot.setStates(ovalResources.getStates());
            ovalRoot.setOsFamily(product.getOsFamily());
            ovalRoot.setOsVersion(product.getOsVersion());

            OVALCleaner.cleanup(ovalRoot);
            totalSavedPackages.addAndGet(OVALCachingFactory.savePlatformsVulnerablePackages(ovalRoot));
        });

        if (totalDefinitions.get() > 0 && totalSavedPackages.get() == 0) {
            LOG.warn("OVAL sync for {} {} parsed {} definitions from '{}' but extracted 0 vulnerable packages. " +
                    "The OVAL feed format or criteria comments may have changed.",
                    product.getOsFamily().fullname(), product.getOsVersion(), totalDefinitions.get(),
                    ovalFile.getName());
        }
    }

    /**
     * Identifies the OS products to synchronize OVAL data for.
     * */
    private static Set<OVALOsProduct> getProductsToSync() {
        return ServerFactory.listAllServersOsAndRelease()
                .stream()
                .map(OsReleasePair::toOVALOsProduct)
                .filter(Optional::isPresent)
                .map(Optional::get).collect(Collectors.toSet());
    }

    public static class OVALOsProduct {
        private OsFamily osFamily;
        private String osVersion;

        /**
         * Default constructor
         * @param osFamilyIn the os family
         * @param osVersionIn the os version
         * */
        public OVALOsProduct(OsFamily osFamilyIn, String osVersionIn) {
            this.osFamily = osFamilyIn;
            this.osVersion = osVersionIn;
        }

        public OsFamily getOsFamily() {
            return osFamily;
        }

        public void setOsFamily(OsFamily osFamilyIn) {
            this.osFamily = osFamilyIn;
        }

        public String getOsVersion() {
            return osVersion;
        }

        public void setOsVersion(String osVersionIn) {
            this.osVersion = osVersionIn;
        }

        @Override
        public boolean equals(Object oIn) {
            if (this == oIn) {
                return true;
            }
            if (oIn == null || getClass() != oIn.getClass()) {
                return false;
            }
            OVALOsProduct that = (OVALOsProduct) oIn;
            return osFamily == that.osFamily && Objects.equals(osVersion, that.osVersion);
        }

        @Override
        public int hashCode() {
            return Objects.hash(osFamily, osVersion);
        }

        @Override
        public String toString() {
            return osFamily.fullname() + " " + osVersion;
        }
    }
}
