/*
 * Copyright (c) 2009--2015 Red Hat, Inc.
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
package com.redhat.rhn.frontend.action.configuration;

import com.redhat.rhn.common.conf.Config;
import com.redhat.rhn.common.conf.ConfigDefaults;
import com.redhat.rhn.common.util.StringUtil;
import com.redhat.rhn.common.validator.ValidatorError;
import com.redhat.rhn.common.validator.ValidatorResult;
import com.redhat.rhn.domain.config.ConfigFile;
import com.redhat.rhn.domain.config.ConfigFileType;
import com.redhat.rhn.domain.config.ConfigRevision;
import com.redhat.rhn.frontend.struts.RequestContext;
import com.redhat.rhn.frontend.struts.ScrubbingDynaActionForm;
import com.redhat.rhn.frontend.struts.StrutsDelegate;
import com.redhat.rhn.manager.configuration.ConfigurationValidation;
import com.redhat.rhn.manager.configuration.file.BinaryFileData;
import com.redhat.rhn.manager.configuration.file.ConfigFileData;
import com.redhat.rhn.manager.configuration.file.DirectoryData;
import com.redhat.rhn.manager.configuration.file.SymlinkData;
import com.redhat.rhn.manager.configuration.file.TextFileData;

import org.apache.struts.upload.FormFile;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.text.DecimalFormat;

import jakarta.servlet.http.HttpServletRequest;

/**
 * ConfigFileForm
 */
public class ConfigFileForm extends ScrubbingDynaActionForm {

    /**
     * Comment for <code>serialVersionUID</code>
     */
    private static final long serialVersionUID = -2162768922109257186L;
    // configFileForm elements
    public static final String REV_PATH         = "cffPath";
    public static final String REV_CONTENTS     = "contents"; //cffContent
    public static final String REV_FILETYPE     = "filetype"; //cffFiletype
    public static final String REV_UPLOAD       = "cffUpload";

    public static final String REV_EDITABLE      = "editable";
    public static final String REV_DISPLAYABLE   = "displayable";
    public static final String REV_TOOLARGE      = "toolarge";
    public static final String REV_NUMBER        = "revnum";


    // This cannot be the right way to find this
    // Here to deal with form-size-limits
    public static final long   MAX_EDITABLE_SIZE;
    static {
        MAX_EDITABLE_SIZE = ConfigDefaults.get().getConfigFileEditSize() * 1024L;
    }

    /**
     * Set acceptable defaults for our form
     */
    public void setDefaults() {
        set(ConfigFileData.REV_PERMS, "644");
        set(ConfigFileData.REV_UID, "root");
        set(ConfigFileData.REV_GID, "root");
        set(ConfigFileForm.REV_FILETYPE, ConfigFileType.FILE);
        setBinary(false);

        String macroStart = Config.get().getString("web.config_delim_start",
                ConfigFileData.DEFAULT_CONFIG_DELIM_START);
        String macroEnd = Config.get().getString("web.config_delim_end",
                ConfigFileData.DEFAULT_CONFIG_DELIM_END);
        set(ConfigFileData.REV_MACROSTART, macroStart);
        set(ConfigFileData.REV_MACROEND, macroEnd);
    }


    /**
     * Validate a file-upload. This checks that:
     * <ul>
     * <li>The file exists
     * <li>The file isn't too large
     * <li>If the file is text, its contents are valid after macro-substitution
     * </ul>
     * @param request the incoming request
     * @return a ValidatorResult..  The list is empty if everything is OK
     */
    public ValidatorResult validateUpload(HttpServletRequest request) {
        ValidatorResult msgs = new ValidatorResult();

        FormFile file = (FormFile)get(REV_UPLOAD);
        //make sure there is a file
        if (file == null ||
            file.getFileName() == null ||
                file.getFileName().trim().isEmpty()) {
            msgs.addError(new ValidatorError("error.config-not-specified"));

        }
        else if (file.getFileSize() == 0) {
            msgs.addError(new ValidatorError("error.config-empty",
                                                        file.getFileName()));
        }
        //make sure they didn't send in something huge
        else if (file.getFileSize() > ConfigFile.getMaxFileSize()) {
            msgs.addError(new ValidatorError("error.configtoolarge",
                    StringUtil.displayFileSize(ConfigFile.getMaxFileSize(), false)));
        }
        // It exists and isn't too big - is it text?
        else if (!isBinary()) {
            try {
                String content = new String(file.getFileData());
                String startDelim = getString(ConfigFileData.REV_MACROSTART);
                String endDelim   = getString(ConfigFileData.REV_MACROEND);
                msgs.append(ConfigurationValidation.validateContent(
                                    content, startDelim, endDelim));
            }
            catch (Exception e) {
                msgs.addError(new ValidatorError("error.fatalupload",
                                  StringUtil.displayFileSize(
                                          ConfigFile.getMaxFileSize(), false)));
            }
        }

        return msgs;
    }

    /**
     * Given the incoming request, fill us in with revision info
     * @param request the request
     * @param cr the revision we're getting data from
     */
    public void updateFromRevision(HttpServletRequest request, ConfigRevision cr) {

        RequestContext requestContext = new RequestContext(request);

        set(ConfigFileForm.REV_PATH, cr.getConfigFile().getConfigFileName().getPath());
        if (cr.isSymlink() && cr.getConfigInfo().getTargetFileName() != null) {
            set(ConfigFileData.REV_SYMLINK_TARGET_PATH,
                    cr.getConfigInfo().getTargetFileName().getPath());
        }

        set(REV_NUMBER, String.valueOf(
                cr.getConfigFile().getLatestConfigRevision().getRevision() + 1));

        Long mode = cr.getConfigInfo().getFilemode();

        String modeStr = mode == null ? "" :
            new DecimalFormat("000").format(mode.longValue());
        set(ConfigFileData.REV_PERMS, modeStr);
        set(ConfigFileData.REV_SELINUX_CTX, cr.getConfigInfo().getSelinuxCtx());
        set(ConfigFileData.REV_UID, cr.getConfigInfo().getUsername());
        set(ConfigFileData.REV_GID, cr.getConfigInfo().getGroupname());
        set("submitted", Boolean.TRUE);
        if (cr.isFile() || cr.isSls()) {
            set(ConfigFileData.REV_BINARY, cr.getConfigContent().isBinary());
            if (!cr.getConfigContent().isBinary()) {
                set(ConfigFileForm.REV_CONTENTS, cr.getConfigContent().getContentsString());
            }
            Boolean toolarge = cr.getConfigContent().getFileSize() > MAX_EDITABLE_SIZE;
            request.setAttribute(REV_TOOLARGE, toolarge);
        }
        ConfigActionHelper.setupRequestAttributes(requestContext, cr.getConfigFile(), cr);

        request.setAttribute(REV_DISPLAYABLE, canDisplayContent(cr));
        request.setAttribute(REV_EDITABLE, true);


    }

    /**
     * You can DISPLAY content IFF
     *   - It's not a directory
     *   - It's not binary
     *   - It's not "too damn big"
     * @param cr file of interest
     * @return true IFF the above conditions are true
     */
    protected boolean canDisplayContent(ConfigRevision cr) {
        return (cr.isFile() || cr.isSls() &&
                !cr.getConfigContent().isBinary() &&
                cr.getConfigContent().getFileSize() < MAX_EDITABLE_SIZE);
    }

    private boolean isUpload() {
        return get(REV_UPLOAD) != null;
    }

    /**
     *
     * @return true if content is binary false other wise
     */
    private boolean isBinary() {
        return Boolean.TRUE.equals(get(ConfigFileData.REV_BINARY));
    }

    /**
     * Returns the config file type of the content
     * @return dir/file...
     */
    private ConfigFileType extractFileType() {
        String ft = getString(ConfigFileForm.REV_FILETYPE);
        return ConfigFileType.lookup(ft);
    }



    /**
     * sets if the file is a binary or text.
     * @param isBinary true if this file is a binary
     */
    private void setBinary(boolean isBinary) {
        set(ConfigFileData.REV_BINARY, isBinary);
    }

    /**
     *
     * @return true if this holds a dir, returns false if it holds a file..
     */
    private boolean isDirectory() {
        return ConfigFileType.dir().equals(extractFileType());
    }

    private String getContents() {
        return StringUtil.webToLinux(getString(ConfigFileForm.REV_CONTENTS));
    }
    /**
     *
     * @return a ConfigFileData representation of this Form
     */
    public ConfigFileData toData() {
        ConfigFileData data;
        if (isDirectory()) {
            data = new DirectoryData();
        }
        else if (ConfigFileType.symlink().equals(extractFileType())) {
            data = new SymlinkData(getString(ConfigFileData.REV_SYMLINK_TARGET_PATH));
        }
        else if (isBinary()) {
            if (isUpload()) {
                FormFile file = (FormFile) get(REV_UPLOAD);
                try {
                    data = new BinaryFileData(new BufferedInputStream(
                            file.getInputStream()), file.getFileSize());
                }
                catch (IOException e) {
                    String msg = "Unable to read the uploaded binary file stream";
                    throw new RuntimeException(msg, e);
                }
            }
            else {
                data = new BinaryFileData(new ByteArrayInputStream(new byte[0]), 0);
            }
        }
        else {
            if (isUpload()) {
                FormFile file = (FormFile) get(REV_UPLOAD);
                StrutsDelegate del = StrutsDelegate.getInstance();
                data = new TextFileData(del.extractString(file));
            }
            else {
                data = new TextFileData(getContents());
            }
            data.setMacroStart(getString(ConfigFileData.REV_MACROSTART));
            data.setMacroEnd(getString(ConfigFileData.REV_MACROEND));
        }
        data.setPath(getString(REV_PATH));
        data.setGroup(getString(ConfigFileData.REV_GID));
        data.setOwner(getString(ConfigFileData.REV_UID));
        data.setPermissions(getString(ConfigFileData.REV_PERMS));
        data.setSelinuxCtx(getString(ConfigFileData.REV_SELINUX_CTX));
        data.setRevNumber(getString(REV_NUMBER));
        data.setType(extractFileType());
        return data;
    }

    /**
     * Returns a ConfigFileData representation of this Form, similar to toData()
     * however in addition it replicates the contents of the passed in revision
     * rev to the ConfigFileData.. This is mainly used in the FileDetailAction
     * where want the contents of a "non-displayable" file replicated on to the
     * newer revision...
     * @param rev the revision to replicate the content stream.
     * @return the newly updated revision..
     */
    public ConfigFileData toRevisedData(ConfigRevision rev) {
        ConfigFileData data = toData();
        boolean toBeBinary = (Boolean)get(ConfigFileData.REV_BINARY) == null ?
                rev.isFile() && rev.getConfigContent().isBinary() :
                 isBinary();
        if (!canDisplayContent(rev) || toBeBinary) {
            data.processRevisedContentFrom(rev);
        }
        return data;

    }
}
