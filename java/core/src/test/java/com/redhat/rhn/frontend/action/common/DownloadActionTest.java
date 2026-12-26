/*
 * Copyright (c) 2009--2010 Red Hat, Inc.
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
package com.redhat.rhn.frontend.action.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.redhat.rhn.common.security.SessionSwap;
import com.redhat.rhn.domain.kickstart.KickstartData;
import com.redhat.rhn.domain.kickstart.KickstartDataTest;
import com.redhat.rhn.domain.kickstart.KickstartSession;
import com.redhat.rhn.domain.kickstart.KickstartSessionTest;
import com.redhat.rhn.domain.kickstart.KickstartableTree;
import com.redhat.rhn.domain.rhnpackage.Package;
import com.redhat.rhn.manager.rhnpackage.PackageManagerTest;
import com.redhat.rhn.testing.RhnMockStrutsTestCase;
import com.redhat.rhn.testing.TestUtils;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.Map;

import jakarta.servlet.http.HttpServletResponse;

/**
 * TinyUrlActionTest
 */
public class DownloadActionTest extends RhnMockStrutsTestCase {

    private KickstartData ksdata;
    private KickstartableTree tree;

    @BeforeEach
    public void setUp() throws Exception {
        ksdata = KickstartDataTest.createKickstartWithChannel(user.getOrg());
        tree = ksdata.getTree();
        tree.setBasePath("/tmp");
        File images = new File("/tmp/images");
        if (!images.exists()) {
            images.mkdir();
        }
        File boot = new File("/tmp/images/boot.iso");
        if (!boot.exists()) {
            boot.createNewFile();
        }
        setRequestPathInfo("/common/DownloadFile");
    }

    @Test
    public void testKsDownload() {
        // /ks/dist/f9-x86_64-distro/images/boot.iso
        addRequestParameter("url", "/ks/dist/" + tree.getLabel() + "/images/boot.iso");
        request.setQueryString("url=/ks/dist/" + tree.getLabel() + "/images/boot.iso");
        actionPerform();
        assertNull(getActualForward());
        assertEquals("application/octet-stream", getResponse().getContentType());
        assertNotNull(request.getAttribute("params"));
        Map params = (Map) request.getAttribute("params");
        String filename = (String) params.get("filename");
        assertNotNull(filename);
    }

    @Test
    public void testKsDownloadSetsLastModifiedHeader() throws Exception {
        createImageFile("last-modified.img");
        addRequestParameter("url", "/ks/dist/" + tree.getLabel() + "/images/last-modified.img");
        request.setQueryString("url=/ks/dist/" + tree.getLabel() + "/images/last-modified.img");

        actionPerform();

        assertEquals("Tue, 05 Mar 2024 07:08:09 GMT", getResponse().getHeader("last-modified"));
    }

    @Test
    public void testKsRangeDownloadSetsLastModifiedHeader() throws Exception {
        createImageFile("last-modified.img");
        addRequestParameter("url", "/ks/dist/" + tree.getLabel() + "/images/last-modified.img");
        request.setQueryString("url=/ks/dist/" + tree.getLabel() + "/images/last-modified.img");
        request.setHeader("Range", "bytes=0-3");

        actionPerform();

        assertEquals("Tue, 05 Mar 2024 07:08:09 GMT", getResponse().getHeader("last-modified"));
    }

    @Test
    public void testKsRangeDownloadClosedRange() throws Exception {
        performKsRangeDownload("bytes=4-7");

        assertPartialContent("bytes 4-7/10", "4567");
    }

    @Test
    public void testKsRangeDownloadOpenEndedRange() throws Exception {
        performKsRangeDownload("bytes=4-");

        assertPartialContent("bytes 4-9/10", "456789");
    }

    @Test
    public void testKsRangeDownloadEndPastFileEnd() throws Exception {
        performKsRangeDownload("bytes=4-99");

        assertPartialContent("bytes 4-9/10", "456789");
    }

    @Test
    public void testKsRangeDownloadSuffixRange() throws Exception {
        performKsRangeDownload("bytes=-3");

        assertPartialContent("bytes 7-9/10", "789");
    }

    @Test
    public void testKsRangeDownloadSuffixLongerThanFile() throws Exception {
        performKsRangeDownload("bytes=-50");

        assertPartialContent("bytes 0-9/10", "0123456789");
    }

    @Test
    public void testKsRangeDownloadStartPastFileEnd() throws Exception {
        performKsRangeDownload("bytes=10-");

        assertEquals(HttpServletResponse.SC_REQUESTED_RANGE_NOT_SATISFIABLE, getResponse().getStatus());
        assertEquals("bytes */10", getResponse().getHeader("Content-Range"));
    }

    private void performKsRangeDownload(String range) throws IOException {
        createImageFile("range.img");
        addRequestParameter("url", "/ks/dist/" + tree.getLabel() + "/images/range.img");
        request.setQueryString("url=/ks/dist/" + tree.getLabel() + "/images/range.img");
        request.setHeader("Range", range);

        actionPerform();
    }

    private void assertPartialContent(String expectedContentRange, String expectedBody) throws IOException {
        assertEquals(HttpServletResponse.SC_PARTIAL_CONTENT, getResponse().getStatus());
        assertEquals(expectedContentRange, getResponse().getHeader("Content-Range"));
        assertEquals(String.valueOf(expectedBody.length()), getResponse().getHeader("Content-Length"));
        assertEquals(expectedBody, response.getOutputStream().toString());
    }

    private static void createImageFile(String name) throws IOException {
        Path file = Path.of("/tmp/images", name);
        Files.writeString(file, "0123456789", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(file, FileTime.from(Instant.parse("2024-03-05T07:08:09Z")));
    }

    @Test
    public void testKSPackageDownload() throws Exception {
        //  /ks/dist/rhel5-i386-u2/Server/iproute-2.6.18-7.el5.i386.rpm
        Package p = PackageManagerTest.addPackageToChannel("some-package",
                tree.getChannel());
        String fileName = "some-package-2.13.1-6.fc9.x86_64.rpm";
        p.setPath("redhat/1/c7d/some-package/2.13.1-6.fc9/" +
                "x86_64/c7dd5e9b6975bc7f80f2f4657260af53/" +
                fileName);
        TestUtils.saveAndFlush(p); //reassign variable if still needed

        addRequestParameter("url", "/ks/dist/" + tree.getLabel() + "/Server/" + fileName);
        request.setQueryString("url=/ks/dist/" + tree.getLabel() + "/Server/" + fileName);
        actionPerform();
        assertNotNull(request.getAttribute("params"));
        // https://dhcp77-150.rhndev.redhat.com/
        // download/package/4ad2199e64aa756a21b9a33fe6f4faf355586b70/
        // 1236742778254/1/3709/alsa-utils-1.0.6-6.i386.rpm

    }
    @Test
    public void testKsSessionDownload() throws Exception {
        // /ks/dist/f9-x86_64-distro/images/boot.iso
        KickstartSession ksession =
            KickstartSessionTest.createKickstartSession(ksdata, user);

        ksession.setKstree(tree);
        ksession.setKsdata(ksdata);

        ksession = TestUtils.saveAndFlush(ksession);
        String encodedSession = SessionSwap.encodeData(ksession.getId().toString());

        addRequestParameter("url", "/ks/dist/session/" + encodedSession + "/" +
                tree.getLabel() + "/images/boot.iso");
        request.setQueryString("url=/ks/dist/session/" + encodedSession + "/" +
                tree.getLabel() + "/images/boot.iso");

        actionPerform();
        assertNull(getActualForward());
        assertNotNull(request.getAttribute("params"));
        Map params = (Map) request.getAttribute("params");
        // //tmp/images/boot.iso
        String filename = (String) params.get("filename");
        assertNotNull(filename);
    }

    @Test
    public void testKSSessionAndPackageCount() throws Exception {
        Package p = PackageManagerTest.addPackageToChannel("some-package",
                tree.getChannel());
        String fileName = "some-package-2.13.1-6.fc9.x86_64.rpm";
        p.setPath("redhat/1/c7d/some-package/2.13.1-6.fc9/" +
                "x86_64/c7dd5e9b6975bc7f80f2f4657260af53/" +
                fileName);
        TestUtils.saveAndFlush(p); //reassign variable if still needed

        FileUtils.touch(new File("/tmp/Server/" + fileName));

        KickstartSession ksession =
            KickstartSessionTest.createKickstartSession(ksdata, user);
        ksession.setKstree(tree);
        ksession.setKsdata(ksdata);
        ksession = TestUtils.saveAndFlush(ksession);
        String encodedSession = SessionSwap.encodeData(ksession.getId().toString());

        addRequestParameter("url", "/ks/dist/session/" + encodedSession + "/" +
                tree.getLabel() +  "/Server/" + fileName);
        request.setQueryString("url=/ks/dist/session/" + encodedSession + "/" +
                tree.getLabel() +  "/Server/" + fileName);

        actionPerform();
        assertNotNull(request.getAttribute("params"));
        assertEquals(1, ksession.getPackageFetchCount().longValue());

        request.setHeader("Range", "333");
        actionPerform();
        assertEquals(1, ksession.getPackageFetchCount().longValue());

    }

    @Test
    public void testDirHit() throws Exception {
        // /ks/dist/f9-x86_64-distro/images/boot.iso
        KickstartSession ksession =
            KickstartSessionTest.createKickstartSession(ksdata, user);
        TestUtils.saveAndFlush(ksession); //reassign variable if still needed
        addRequestParameter("url", "/ks/dist/" + tree.getLabel() + "/images/");
        request.setQueryString("url=/ks/dist/" + tree.getLabel() + "/images/");
        actionPerform();
        assertNull(getActualForward());
        assertEquals("text/plain", getResponse().getContentType());
    }

}
