/*
 * Copyright (c) 2012--2014 Red Hat, Inc.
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
package com.redhat.rhn.domain.audit;

import com.redhat.rhn.common.db.datasource.ModeFactory;
import com.redhat.rhn.common.db.datasource.SelectMode;
import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.common.hibernate.LookupException;
import com.redhat.rhn.common.localization.LocalizationService;
import com.redhat.rhn.domain.org.Org;
import com.redhat.rhn.domain.user.User;

import com.suse.manager.webui.utils.gson.ScapPolicyComplianceSummary;
import com.suse.manager.webui.utils.gson.ScapPolicyScanHistory;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.hibernate.type.StandardBasicTypes;

import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * ScapFactory - the singleton class used to fetch and store
 * com.redhat.rhn.domain.audit.* objects related to SCAP
 * from the database.
 */
public class ScapFactory extends HibernateFactory {

    private static ScapFactory singleton = new ScapFactory();
    private static Logger log = LogManager.getLogger(ScapFactory.class);

    /**
     * Lookup a XCCDF TestResult by the id
     * @param xid of the XCCDF TestResult to search for
     * @return the XccdfTestResult found
     */
    public static XccdfTestResult lookupTestResultById(Long xid) {
        return singleton.lookupObjectByParam(XccdfTestResult.class, "id", xid);
    }

    /**
     * Lookup an XCCDF TestResult by the id and ensure it is assigned with given system
     * @param xid of the XCCDF TestResult to search for
     * @param sid of the system expected
     * @return the XccdfTestResult found
     */
    public static XccdfTestResult lookupTestResultByIdAndSid(Long xid, Long sid) {
        XccdfTestResult result = lookupTestResultById(xid);
        if (result == null || !result.getServer().getId().equals(sid)) {
            LocalizationService ls = LocalizationService.getInstance();
            throw new LookupException("Could not find XCCDF scan " + xid + " for system " + sid,
                    ls.getMessage("lookup.xccdfscan.title"), null, null);
        }
        return result;
    }

    /**
     * Delete XCCDF TestResult
     * @param tr XCCDF TestResult to delete
     */
    public static void delete(XccdfTestResult tr) {
        singleton.removeObject(tr);
    }

    /**
     * Delete XCCDF TestResults for the given server and action.
     * @param serverId the server id
     * @param actionId the action id
     */
    public static void clearTestResult(long serverId, long actionId) {
        List<XccdfTestResult> results = getSession()
                .createQuery("""
                        SELECT r
                        FROM com.redhat.rhn.domain.audit.XccdfTestResult AS r
                        JOIN r.scapActionDetails d
                        WHERE d.parentAction.id=:actionId
                        AND r.server.id=:serverId""", XccdfTestResult.class)
                .setParameter("serverId", serverId, StandardBasicTypes.LONG)
                .setParameter("actionId", actionId, StandardBasicTypes.LONG)
                .list();
        results.forEach(ScapFactory::delete);
    }


    /**
     * Find a {@link XccdfBenchmark} by id.
     * @param benchmarkId benchmark id
     * @return the {@link XccdfBenchmark} if any
     */
    public static Optional<XccdfBenchmark> lookupBenchmarkById(long benchmarkId) {
        return Optional.ofNullable(getSession().find(XccdfBenchmark.class, benchmarkId));
    }

    /**
     * Find a {@link XccdfIdent} by id.
     * @param identId ident id
     * @return the {@link XccdfIdent} if any
     */
    public static Optional<XccdfIdent> lookupIdentById(long identId) {
        return Optional.ofNullable(getSession().find(XccdfIdent.class, identId));
    }

    /**
     * Find a {@link XccdfProfile} by id.
     * @param profileId profile id
     * @return the {@link XccdfProfile} if any
     */
    public static Optional<XccdfProfile> lookupProfileById(long profileId) {
        return Optional.ofNullable(getSession().find(XccdfProfile.class, profileId));
    }

    /**
     * Queries an XccdfRuleResultType by its label.
     *
     * @param label the label of the XccdfRuleResultType
     * @return optional of XccdfRuleResultType
     */
    public static Optional<XccdfRuleResultType> lookupRuleResultType(String label) {
        return getSession().createQuery("FROM XccdfRuleResultType WHERE label = :label", XccdfRuleResultType.class)
                        .setParameter("label", label)
                        .uniqueResultOptional();
    }

    /**
     * Persist {@link XccdfTestResult} to db.
     *
     * @param result entity to persist
     * @return the managed {@link XccdfTestResult} instance
     */
    public XccdfTestResult save(XccdfTestResult result) {
        return saveObject(result);
    }

    /**
     * Persist {@link XccdfRuleResult} to db.
     *
     * @param ruleResult entity to persist
     * @return the managed {@link XccdfRuleResult} instance
     */
    public XccdfRuleResult save(XccdfRuleResult ruleResult) {
        return saveObject(ruleResult);
    }

    /**
     * List all tailoring files objects in the database for an organization
     * @param org the organization
     * @return Returns a list of  tailoring files
     */
    public static List<TailoringFile> listTailoringFiles(Org org) {
        return getSession()
                .createQuery("FROM TailoringFile t WHERE t.org = :org", TailoringFile.class)
                .setParameter("org", org)
                .getResultList();
    }

    /**
     * Lookup for a tailoring file object based on the id and organization
     * @param id tailoring file ID
     * @param org the organization
     * @return optional of tailoring file object
     */
    public static Optional<TailoringFile> lookupTailoringFileByIdAndOrg(Integer id, Org org) {
        if (Objects.isNull(id)) {
            return Optional.empty();
        }
        return getSession()
                .createQuery("FROM TailoringFile t WHERE t.id = :id AND t.org = :org", TailoringFile.class)
                .setParameter("id", id.longValue())
                .setParameter("org", org)
                .uniqueResultOptional();
    }

    /**
     * Lookup for Tailoring files by an id list and organization
     * @param ids tailoring file id list
     * @param org the organization
     * @return Returns a list of tailoring files with the given ids if it exists
     * inside the organization
     */
    public static List<TailoringFile>  lookupTailoringFilesByIds(List<Long> ids, Org org) {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptyList();
        }
        return getSession()
                .createQuery("FROM TailoringFile t WHERE t.id IN (:ids) AND t.org = :org", TailoringFile.class)
                .setParameterList("ids", ids)
                .setParameter("org", org)
                .getResultList();
    }

    /**
     * Deletes the Tailoring file object from the database
     * @param tailoringFile TailoringFile object
     */
    public static void deleteTailoringFile(TailoringFile tailoringFile) {
        singleton.removeObject(tailoringFile);
    }
    /**
     * Save the tailoringFile object to the database
     * @param tailoringFile object
     */
    public static void saveTailoringFile(TailoringFile tailoringFile) {
        tailoringFile.setModified(new Date());
        singleton.saveObject(tailoringFile);
    }

    /**
     * List all SCAP polices objects in the database
     * @param org the organization
     * @return Returns a list of  ScapPolicies
     */
    public static List<ScapPolicy> listScapPolicies(Org org) {
        return getSession()
                .createQuery("FROM ScapPolicy p WHERE p.org = :org", ScapPolicy.class)
                .setParameter("org", org)
                .getResultList();
    }

    /**
     * List the compliance summary of all SCAP policies in the user's organization,
     * counting only the systems the user can access
     * @param user the user
     * @return the compliance summary of each policy
     */
    public static List<ScapPolicyComplianceSummary> listScapPolicyCompliance(User user) {
        SelectMode m = ModeFactory.getMode("scap_queries", "all_policies_compliance");
        return m.execute(Map.of("user_id", user.getId(), "org_id", user.getOrg().getId()));
    }

    /**
     * List the scan history of a SCAP policy on the systems the user can access
     * @param user the user
     * @param policyId the SCAP policy id
     * @return the scan history of the policy
     */
    public static List<ScapPolicyScanHistory> listScapPolicyScanHistory(User user, Integer policyId) {
        SelectMode m = ModeFactory.getMode("scap_queries", "policy_scan_history");
        return m.execute(Map.of("user_id", user.getId(), "policy_id", policyId));
    }

    /**
     * Lookup for Scap policies by an id list and organization
     * @param ids ScapPolicy id list
     * @param org the organization
     * @return Returns a list of  ScapPolicies inside the organization
     */
    public static List<ScapPolicy>  lookupScapPoliciesByIds(List<Integer> ids, Org org) {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptyList();
        }
        return getSession()
                .createQuery("FROM ScapPolicy p WHERE p.id IN (:ids) AND p.org = :org", ScapPolicy.class)
                .setParameterList("ids", ids)
                .setParameter("org", org)
                .getResultList();
    }
    /**
     * Lookup for a ScapPolicy object based on the id and organization
     * @param id ScapPolicy ID
     * @param org the organization
     * @return optional of ScapPolicy object
     */
    public static Optional<ScapPolicy> lookupScapPolicyByIdAndOrg(Integer id, Org org) {
        if (Objects.isNull(id)) {
            return Optional.empty();
        }
        return getSession()
                .createQuery("FROM ScapPolicy p WHERE p.id = :id AND p.org = :org", ScapPolicy.class)
                .setParameter("id", id)
                .setParameter("org", org)
                .uniqueResultOptional();
    }
    /**
     * Deletes the Scap Policy object from the database
     * @param scapPolicy ScapPolicy object
     */
    public static void deleteScapPolicy(ScapPolicy scapPolicy) {
        singleton.removeObject(scapPolicy);
    }
    /**
     * Save the scapPolicy object to the database
     * @param scapPolicy object
     */
    public static void saveScapPolicy(ScapPolicy scapPolicy) {
        scapPolicy.setModified(new Date());
        singleton.saveObject(scapPolicy);
    }

    /**
     * List all SCAP content objects in the database
     * @return Returns a list of SCAP content
     */
    public static List<ScapContent> listScapContent() {
        return getSession().createQuery("FROM ScapContent", ScapContent.class).getResultList();
    }

    /**
     * Lookup for a SCAP content object based on the id
     * @param id SCAP content ID
     * @return optional of SCAP content object
     */
    public static Optional<ScapContent> lookupScapContentById(Long id) {
        if (Objects.isNull(id)) {
            return Optional.empty();
        }
        return Optional.ofNullable(singleton.lookupObjectByParam(ScapContent.class, "id", id));
    }

    /**
     * Lookup for SCAP content by an id list
     * @param ids SCAP content id list
     * @return Returns a list of SCAP content with the given ids
     */
    public static List<ScapContent> lookupScapContentByIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptyList();
        }
        return getSession()
                .createQuery("FROM ScapContent c WHERE c.id IN (:ids)", ScapContent.class)
                .setParameterList("ids", ids)
                .getResultList();
    }

    /**
     * Deletes the SCAP content object from the database
     * @param scapContent ScapContent object
     */
    public static void deleteScapContent(ScapContent scapContent) {
        singleton.removeObject(scapContent);
    }

    /**
     * Deletes the SCAP content object from the database and flushes to enforce constraints immediately.
     * @param scapContent ScapContent object
     */
    public static void deleteScapContentAndFlush(ScapContent scapContent) {
        singleton.removeObject(scapContent);
        getSession().flush();
    }

    /**
     * Save the SCAP content object to the database
     * @param scapContent object
     */
    public static void saveScapContent(ScapContent scapContent) {
        scapContent.setModified(new Date());
        singleton.saveObject(scapContent);
    }

    /**
     * Save the XccdfRuleFix object
     * @param xccdfRuleFix the XccdfRuleFix to save
     */
    public static void saveXccfRuleFix(XccdfRuleFix xccdfRuleFix) {
        singleton.saveObject(xccdfRuleFix);
    }

    /**
     * Find a {@link XccdfRuleFix} by identifier and benchmark id.
     * @param benchmarkId benchmark id
     * @param identifier identifier
     * @return the {@link XccdfRuleFix} if any
     */
    public static Optional<XccdfRuleFix> lookupRuleRemediation(String benchmarkId, String identifier) {
        return getSession()
                .createQuery("""
                        FROM XccdfRuleFix f
                        WHERE f.benchmarkIdentifier = :benchmarkId
                        AND f.identifier = :identifier
                        """, XccdfRuleFix.class)
                .setParameter("benchmarkId", benchmarkId)
                .setParameter("identifier", identifier)
                .getResultStream()
                .findFirst();
    }

    /**
     * Find all {@link XccdfRuleFix} for a given benchmark id (bulk lookup).
     * @param benchmarkId benchmark id
     * @return map of identifier to XccdfRuleFix
     */
    public static Map<String, XccdfRuleFix> lookupRuleRemediationsByBenchmark(String benchmarkId) {
        return getSession()
                .createQuery("FROM XccdfRuleFix f WHERE f.benchmarkIdentifier = :benchmarkId", XccdfRuleFix.class)
                .setParameter("benchmarkId", benchmarkId)
                .getResultStream()
                .collect(Collectors.toMap(
                    XccdfRuleFix::getIdentifier,
                    fix -> fix,
                    (existing, replacement) -> existing
                ));
    }

    /**
     * Lookup custom remediation for a rule and organization.
     * @param ruleFixId the XccdfRuleFix ID
     * @param org the organization
     * @return optional custom remediation
     */
    public static Optional<XccdfRuleFixCustom> lookupCustomRemediation(Long ruleFixId, Org org) {
        return getSession()
                .createQuery("FROM XccdfRuleFixCustom c WHERE c.ruleFix.id = :ruleFixId AND c.org = :org",
                        XccdfRuleFixCustom.class)
                .setParameter("ruleFixId", ruleFixId)
                .setParameter("org", org)
                .uniqueResultOptional();
    }

    /**
     * Lookup custom remediation by identifier, benchmark, and organization.
     * @param identifier the rule identifier
     * @param benchmarkId the benchmark ID
     * @param org the organization
     * @return optional custom remediation
     */
    public static Optional<XccdfRuleFixCustom> lookupCustomRemediationByIdentifier(
            String identifier, String benchmarkId, Org org) {
        Optional<XccdfRuleFix> ruleFix = lookupRuleRemediation(benchmarkId, identifier);
        if (ruleFix.isEmpty()) {
            return Optional.empty();
        }
        return lookupCustomRemediation(ruleFix.get().getId(), org);
    }

    /**
     * Save or update custom remediation.
     * @param identifier the rule identifier
     * @param benchmarkId the benchmark ID
     * @param scriptType the script type (BASH or SALT)
     * @param remediationContent the script content
     * @param org the organization
     * @param user the user making the change
     */
    public static void saveCustomRemediation(String identifier, String benchmarkId,
                                            ScriptType scriptType, String remediationContent,
                                            Org org, User user) {
        XccdfRuleFix ruleFix = lookupRuleRemediation(benchmarkId, identifier)
                .orElseThrow(() -> new IllegalArgumentException(
                        "No SCAP rule fix found for identifier: " + identifier));
        XccdfRuleFixCustom custom = lookupCustomRemediation(ruleFix.getId(), org)
                .orElseGet(() -> {
                    XccdfRuleFixCustom newCustom = new XccdfRuleFixCustom();
                    newCustom.setRuleFix(ruleFix);
                    newCustom.setOrg(org);
                    newCustom.setCreated(new Date());
                    newCustom.setCreatedBy(user);
                    return newCustom;
                });

        if (scriptType == ScriptType.BASH) {
            custom.setCustomRemediationBash(remediationContent);
        }
        else if (scriptType == ScriptType.SALT) {
            custom.setCustomRemediationSalt(remediationContent);
        }
        else {
            throw new IllegalArgumentException("Script type must be 'bash' or 'salt'");
        }
        custom.setModified(new Date());
        custom.setModifiedBy(user);
        singleton.saveObject(custom);
    }

    /**
     * Delete custom remediation for a specific script type.
     * @param identifier the rule identifier
     * @param benchmarkId the benchmark ID
     * @param scriptType the script type (BASH or SALT)
     * @param org the organization
     * @return true if deleted, false if not found
     */
    public static boolean deleteCustomRemediation(String identifier, String benchmarkId,
                                                 ScriptType scriptType, Org org) {
        Optional<XccdfRuleFixCustom> customOpt = lookupCustomRemediationByIdentifier(identifier, benchmarkId, org);
        if (customOpt.isEmpty()) {
            return false;
        }
        XccdfRuleFixCustom custom = customOpt.get();
        if (scriptType == ScriptType.BASH) {
            custom.setCustomRemediationBash(null);
        }
        else if (scriptType == ScriptType.SALT) {
            custom.setCustomRemediationSalt(null);
        }
        else {
            return false;
        }

        custom.setModified(new Date());

        // If both are null, delete the entire custom record
        if (custom.getCustomRemediationBash() == null &&
            custom.getCustomRemediationSalt() == null) {
            singleton.removeObject(custom);
        }
        else {
            singleton.saveObject(custom);
        }

        return true;
    }

    /**
     * Get the Logger for the derived class so log messages
     * show up on the correct class.
     * @return Logger
     */
     @Override
     protected Logger getLogger() {
         return log;
     }

}
