/*
 * Copyright (c) 2026 SUSE LLC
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
package com.redhat.rhn.common.util;

import com.redhat.rhn.common.RhnRuntimeException;
import com.redhat.rhn.common.conf.ConfigDefaults;

import org.apache.commons.collections.buffer.CircularFifoBuffer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.UserPrincipal;
import java.nio.file.attribute.UserPrincipalLookupService;
import java.util.Set;
import java.util.stream.Stream;


/**
 * Simple file utilities to read/write strings to a file on disk.
 *
 */
public class FileUtils {

    private static final Logger LOGGER = LogManager.getLogger(FileUtils.class);

    private FileUtils() {
    }

    /**
     * Save a String to a file on disk using specified path. This method DOES NOT validate the path, use it only to
     * read files that cannot be modified by user input.
     *
     * WARNING: This deletes the original file before it writes.
     *
     * @param contents to save to file on disk
     * @param location to save file to.
     */
    public static void writeStringToFile(String contents, String location) {
        writeStringToFile(contents, Path.of(location));
    }

    /**
     * Save a String to a file on disk using specified path. This method validates that the file location is contained
     * within the specified base path.
     *
     * WARNING: This deletes the original file before it writes.
     *
     * @param basePath the base path for the file to read
     * @param contents to save to file on disk
     * @param location to save file to.
     */
    public static void writeStringToFile(String contents, String basePath, String location) {
        writeStringToFile(contents, validateCanonicalPath(basePath, location));
    }

    private static void writeStringToFile(String contents, Path path) {
        try {
            Files.deleteIfExists(path);
            Files.writeString(path, contents);
        }
        catch (Exception e) {
            LOGGER.error("Error trying to write file to disk: [{}]", path, e);
            throw new RhnRuntimeException("Error trying to write file to disk", e);
        }
    }

    /**
     * convenient method to set the owner of a path. This method is no-op if the property
     * {@link ConfigDefaults#SKIP_SET_OWNER} is set in the configuration.
     *
     * @param path path to file
     * @param user username
     * @throws IOException when any of the file operations fail
     */
    public static void setOwner(Path path, String user) throws IOException {
        // Do nothing if the setting the owner of files is disabled in the configuration (unit tests)
        if (ConfigDefaults.get().isSkipSetOwner()) {
            return;
        }

        var service = FileSystems.getDefault().getUserPrincipalLookupService();
        UserPrincipal userPrincipal = service.lookupPrincipalByName(user);
        if (!Files.getOwner(path, LinkOption.NOFOLLOW_LINKS).equals(userPrincipal)) {
            Files.setOwner(path, userPrincipal);
        }
    }

    /**
     * convenient method to set user/group and permissions of a file in one go. This method is no-op if the property
     * {@link ConfigDefaults#SKIP_SET_OWNER} is set in the configuration.
     *
     * @param path path to file
     * @param user username
     * @param group groupname
     * @param perms set of permissions
     * @throws IOException when any of the file operations fail
     */
    public static void setOwnerAndAttributes(Path path, String user, String group, Set<PosixFilePermission> perms)
            throws IOException {
        // Do nothing if the setting the owner of files is disabled in the configuration (unit tests)
        if (ConfigDefaults.get().isSkipSetOwner()) {
            return;
        }

        var view = Files.getFileAttributeView(path, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        UserPrincipalLookupService service = FileSystems.getDefault().getUserPrincipalLookupService();

        view.setOwner(service.lookupPrincipalByName(user));
        view.setGroup(service.lookupPrincipalByGroupName(group));
        view.setPermissions(perms);
    }

    /**
     * Change the ownership of a path from the specified user to the target one. Nothing happens if the path
     * does not belong to the {@code fromUser}. This method is no-op if the property
     * {@link ConfigDefaults#SKIP_SET_OWNER} is set in the configuration.
     * @param path path to the file
     * @param fromUser the source user
     * @param toUser the target user
     * @throws IOException when any of the file operations fail
     */
    public static void modifyOwner(Path path, String fromUser, String toUser) throws IOException {
        // Do nothing if the setting the owner of files is disabled in the configuration (unit tests)
        if (ConfigDefaults.get().isSkipSetOwner()) {
            return;
        }

        var service = FileSystems.getDefault().getUserPrincipalLookupService();

        UserPrincipal sourceUserPrincipal = service.lookupPrincipalByName(fromUser);
        if (Files.getOwner(path, LinkOption.NOFOLLOW_LINKS).equals(sourceUserPrincipal)) {
            UserPrincipal targetUserPrincipal = service.lookupPrincipalByName(toUser);
            Files.setOwner(path, targetUserPrincipal);
        }
    }

    /**
     * Read a file off disk into a String and return it. This method DOES NOT validate the path, use it only to read
     * files that cannot be modified by user input.
     *
     * Expect weird stuff if the file is not textual.
     *
     * @param url of file to read in
     * @return String containing file.
     */
    public static String readStringFromFile(URL url) {
        return readStringFromFile(Path.of(url.getPath()), false);
    }

    /**
     * Read a file off disk into a String and return it. This method DOES NOT validate the path, use it only to read
     * files that cannot be modified by user input.
     *
     * Expect weird stuff if the file is not textual.
     *
     * @param path of file to read in
     * @return String containing file.
     */
    public static String readStringFromFile(String path) {
        return readStringFromFile(Path.of(path), false);
    }

    /**
     * Read a file off disk into a String and return it. This method DOES NOT validate the path, use it only to read
     * files that cannot be modified by user input.
     *
     * Expect weird stuff if the file is not textual.
     *
     * @param path of file to read in
     * @return String containing file.
     */
    public static String readStringFromFile(Path path) {
        return readStringFromFile(path, false);
    }

    /**
     * Read a file off disk into a String and return it. This method DOES NOT validate the path, use it only to read
     * files that cannot be modified by user input.
     *
     * Expect weird stuff if the file is not textual.
     *
     * @param path of file to read in
     * @param noLog don't log the content of the file
     * @return String containing file.
     */
    public static String readStringFromFile(String path, boolean noLog) {
        return readStringFromFile(Path.of(path), noLog);
    }

    /**
     * Read a file off disk into a String and return it. This method validates that the file location is contained
     * within the specified base path.
     *
     * Expect weird stuff if the file is not textual.
     *
     * @param basePath the base path for the file to read
     * @param location file to read. Can be absolute or relative to base path.
     * @return String containing file.
     */
    public static String readStringFromFile(String basePath, String location) {
        return readStringFromFile(validateCanonicalPath(basePath, location), false);
    }

    /**
     * Read a file off disk into a String and return it. This method validates that the file location is contained
     * within the specified base path.
     *
     * Expect weird stuff if the file is not textual.
     *
     * @param basePath the base path for the file to read
     * @param location file to read. Can be absolute or relative to base path.
     * @param noLog don't log the content of the file
     * @return String containing file.
     */
    public static String readStringFromFile(String basePath, String location, boolean noLog) {
        return readStringFromFile(validateCanonicalPath(basePath, location), noLog);
    }

    private static String readStringFromFile(Path path, boolean noLog) {
        if (LOGGER.isDebugEnabled()) {
            LOGGER.debug("readStringFromFile: {}", StringUtil.sanitizeLogInput(path.toString()));
        }

        try {
            String contents = Files.readString(path);
            if (!noLog && LOGGER.isDebugEnabled()) {
                LOGGER.debug("contents: {}", contents);
            }
            return contents;
        }
        catch (IOException e) {
            throw new RhnRuntimeException("Unable to load file content", e);
        }
    }

    /**
     * Read a file off disk into a byte array with specified range
     *
     * This can use lots of memory if you read a large file
     *
     * @param fileToRead File to read part of into byte array
     * @param start index of read
     * @param end index of read
     * @return byte[] array from file.
     */
    public static byte[] readByteArrayFromFile(File fileToRead, long start, long end) {
        LOGGER.debug("readByteArrayFromFile: {} start: {} end: {}", fileToRead.getAbsolutePath(), start, end);

        int size = (int) (end - start);
        LOGGER.debug("size of array: {}", size);

        try (SeekableByteChannel byteChannel = Files.newByteChannel(fileToRead.toPath(), StandardOpenOption.READ)) {
            // Skip ahead
            byteChannel.position(start);

            // Create the byte array to hold the data
            ByteBuffer byteBuffer = ByteBuffer.allocate(size);
            byteChannel.read(byteBuffer);

            return byteBuffer.array();
        }
        catch (IOException e) {
            LOGGER.error("Could not read from: {}", fileToRead.getAbsolutePath());
            throw new RhnRuntimeException("Could not read bytes from file", e);
        }
    }

    /**
     * Reads and returns the last n lines from a given file as string.
     * @param pathToFile path to file
     * @param lines size of the tail
     * @return tail of file as string
     */
    public static String getTailOfFile(String pathToFile, Integer lines) {
        CircularFifoBuffer buffer = new CircularFifoBuffer(lines);

        try (Stream<String> linesStream = Files.lines(Path.of(pathToFile))) {
            linesStream.forEach(line -> buffer.add(line));
        }
        catch (IOException e) {
            LOGGER.error("File not found: {}", pathToFile);
            throw new RhnRuntimeException(e);
        }

        // Construct a string from the buffered lines
        StringBuilder sb = new StringBuilder();
        for (Object s : buffer) {
            sb.append(s);
            sb.append(System.getProperty("line.separator"));
        }

        return sb.toString();
    }

    /**
     * Delete file with a given path.
     * @param path path of the file to be deleted
     */
    public static void deleteFile(Path path) {
        try {
            Files.deleteIfExists(path);
        }
        catch (IOException e) {
            LOGGER.warn("Could not delete file: {}", path, e);
        }
    }

    /**
     * Checks and validate an untrusted path
     *
     * @param basePath the base directory
     * @param fileLocation the file name
     *
     * @return a validated canonical path object
     */
    public static Path validateCanonicalPath(String basePath, String fileLocation) {
        File directory = new File(basePath);
        if (!directory.isAbsolute()) {
            throw new IllegalArgumentException("targetDirectory must be an absolute path");
        }

        File file = new File(fileLocation);
        if (!file.isAbsolute()) {
            file = Path.of(basePath, fileLocation).toFile();
        }

        try {
            if (!file.getCanonicalPath().startsWith(directory.getCanonicalPath())) {
                throw new IllegalArgumentException("Entry is outside of the target directory");
            }

            return file.getCanonicalFile().toPath();
        }
        catch (IOException | SecurityException ex) {
            throw new RhnRuntimeException("Unable to validate path", ex);
        }
    }
}
