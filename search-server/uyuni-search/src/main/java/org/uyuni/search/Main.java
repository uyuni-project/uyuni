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
package org.uyuni.search;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.uyuni.search.config.Settings;

import java.util.concurrent.CountDownLatch;

/**
 * Entry point.
 *
 * <ul>
 *   <li>no argument or {@code serve}: run the search server until SIGTERM</li>
 *   <li>{@code cleanindex}: delete all indexes and checkpoints. Stop the service first.</li>
 *   <li>{@code index-once}: run every indexing job once, then exit. Stop the service first.</li>
 * </ul>
 */
public final class Main {

    private static final Logger LOG = LogManager.getLogger(Main.class);

    private Main() {
    }

    /**
     * @param args the command
     * @throws Exception if the command fails
     */
    public static void main(String[] args) throws Exception {
        String command = args.length == 0 ? "serve" : args[0];
        Settings settings = Settings.load();
        switch (command) {
            case "serve" -> serve(settings);
            case "cleanindex" -> {
                SearchServer.cleanIndexes(settings);
                LOG.info("Indexes deleted, they are rebuilt when the service starts");
            }
            case "index-once" -> {
                try (SearchServer server = new SearchServer(settings)) {
                    server.getScheduler().runAllNow();
                }
            }
            default -> {
                System.err.println("Usage: uyuni-search [serve | cleanindex | index-once]");
                System.exit(2);
            }
        }
    }

    private static void serve(Settings settings) throws Exception {
        SearchServer server = new SearchServer(settings);
        CountDownLatch stopped = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            LOG.info("Shutting down");
            server.close();
            stopped.countDown();
        }, "shutdown"));
        server.start();
        stopped.await();
    }
}
