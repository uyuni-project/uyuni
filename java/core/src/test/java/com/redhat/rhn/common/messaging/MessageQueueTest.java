/*
 * Copyright (c) 2009--2014 Red Hat, Inc.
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

package com.redhat.rhn.common.messaging;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.common.conf.Config;
import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.testing.BaseTestCase;
import com.redhat.rhn.testing.UserForTest;
import com.redhat.rhn.testing.UserForTestCaseExtension;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.hibernate.Transaction;
import org.hibernate.resource.transaction.spi.TransactionStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@ExtendWith(UserForTestCaseExtension.class)
public class MessageQueueTest extends BaseTestCase {

    private static Logger logger = LogManager.getLogger(MessageQueueTest.class);

    @UserForTest
    protected User user;

    @BeforeEach
    public void setUp() {
        logger.debug("setUp - start");
        Config.get().setString("web.mailer_class",
                MockMail.class.getName());
        TestAction.registerAction();
        TestDBAction.registerAction();
        MessageQueue.startMessaging();
        logger.debug("setUp - end");
    }

    @AfterEach
    public void tearDown() throws Exception {
        logger.debug("tearDown - start");
        TestAction.deRegisterAction();
        TestDBAction.deRegisterAction();
        MessageQueue.stopMessaging();

        user = null;
        logger.debug("tearDown - end");
    }

    @Test
    public void testPublish() throws Exception {
        logger.debug("testPublish - start");
        TestEventMessage me = new TestEventMessage();
        MessageQueue.publish(me);
        // Just need to relinquish control to let the notify happen.
        Thread.sleep(1000);
        assertTrue(me.getMessageReceived());
        logger.debug("testPublish - end");
    }

    @Test
    public void testPublishAfterCommit() throws Exception {
        TestEventMessage me = new TestEventMessage();
        MessageQueue.publishAfterCommit(me);
        Thread.sleep(200);
        assertFalse(me.getMessageReceived(), "the message must wait for the commit");

        HibernateFactory.commitTransaction();

        waitForMessage(me);
        assertTrue(me.getMessageReceived());
    }

    @Test
    public void testPublishAfterCommitDropsMessageOnRollback() throws Exception {
        TestEventMessage me = new TestEventMessage();
        MessageQueue.publishAfterCommit(me);

        HibernateFactory.rollbackTransaction();

        Thread.sleep(500);
        assertFalse(me.getMessageReceived(), "the message must be dropped after a rollback");
    }

    private static void waitForMessage(TestEventMessage msg) throws InterruptedException {
        for (int i = 0; i < 50 && !msg.getMessageReceived(); i++) {
            Thread.sleep(100);
        }
    }

    @Test
    public void testMultiThreadedPublish() throws Exception {
        logger.debug("testMultiThreadedPublish - start");
        // Crank up 10 Threads to add test messages to the queue
        for (int i = 0; i < 10; i++) {
            Thread pub = new MessagePublisher();
            pub.start();
        }
        // Wait for all the messages to be processed
        // If this unit test deadlocks we have a bug
        while (MessageQueue.getMessageCount() > 0) {
            Thread.sleep(1000);
        }
        // make sure we get here
        assertTrue(true);
        logger.debug("testMultiThreadedPublish - end");

    }


    /**
     * tests to see if we can allow multiple registers, unregisters
     * and publishers.
     * @throws Exception something bad happened
     */
    @Test
    public void testMultiThreadedPublishRegister() throws Exception {
        logger.debug("testMultiThreadedPublishRegister - start");
        // Let's start 10 publishers, 10 registers,
        // and 10 unregisters.

        int size = 10;
        Thread[] pubs = new Thread[size];
        Thread[] regs = new Thread[size];
        Thread[] deregs = new Thread[size];

        for (int i = 0; i < size; i++) {
            pubs[i] = new MessagePublisher();
            regs[i] = new MessageRegister();
            deregs[i] = new MessageUnregister();
            pubs[i].start();
            regs[i].start();
            deregs[i].start();
        }

        while (MessageQueue.getMessageCount() > 0) {
            Thread.sleep(1000);
        }

        for (int i = 0; i < size; i++) {
            while (pubs[i].isAlive()) {
                Thread.sleep(10);
            }
            while (regs[i].isAlive()) {
                Thread.sleep(10);
            }
            while (deregs[i].isAlive()) {
                Thread.sleep(10);
            }
        }

        assertTrue(true);
        logger.debug("testMultiThreadedPublishRegister - end");
    }

    @Test
    public void testStop() throws Exception {
        logger.debug("testStop - start");
        MessageQueue.stopMessaging();
        assertFalse(MessageQueue.isMessaging());
        Thread.sleep(5000);
        // Just need to relinquish control to let the notify happen.
        TestEventMessage me = new TestEventMessage();
        // OLDTODO: figure out why this breaks on galaga but not on my
        // workstation
        verifyMessageEvent(me, false);
        logger.debug("testStop - end");
    }

    /**
     * This test seems to fail randomly every few days.  going to skip it
     *  for now
     * @throws Exception something bad happened
     */
    @Test
    public void skipTestDeRegister() throws Exception {
        logger.debug("testDeRegister - start");
        TestAction.deRegisterAction();
        Thread.sleep(1000);
        TestEventMessage me = new TestEventMessage();
        verifyMessageEvent(me, false);
        logger.debug("testDeRegister - end");
    }

    @Test
    public void testDeRegisterMultiple() {
        logger.debug("testDeRegisterMultiple - start");
        TestAction.deRegisterAction();
        TestAction.deRegisterAction();
        logger.debug("testDeRegisterMultiple - end");
    }

    @Test
    public void testQueueSetup() {
        logger.debug("testQueueSetup - start");
        assertTrue(MessageQueue.isMessaging());
        assertTrue(MessageQueue.getRegisteredEventNames().length > 0);
        logger.debug("testQueueSetup - end");
    }

    @Test
    public void testThreadKiller() throws InterruptedException {
        logger.debug("testThreadKiller - start");
        TestAction.deRegisterAction();
        TestExceptionAction.registerAction();
        TestEventMessage me = new TestEventMessage();
        MessageQueue.publish(me);
        // Just need to relinquish control to let the notify happen.
        Thread.sleep(2000);
        assertTrue(me.getMessageReceived());
        TestExceptionAction.deRegisterAction();
        logger.debug("testThreadKiller - end");
    }

    private void verifyMessageEvent(TestEventMessage me, boolean matchingValue)
            throws InterruptedException {
        MessageQueue.publish(me);
        boolean wasReceived = true;
        int count = 0;
        while (true) {
            wasReceived = me.getMessageReceived();
            if (!wasReceived) {
                break;
            }
            count++;
            if (count > 25) {
                break;
            }
            Thread.sleep(500);
        }
        if (matchingValue) {
            assertTrue(wasReceived);
        }
        else {
            assertFalse(wasReceived);
        }

    }

    @Test
    public void testTransactionPolling() throws Exception {
        logger.debug("testTransactionPolling - start");

        final AtomicReference<TransactionStatus> statusRef =
            new AtomicReference<>(TransactionStatus.ACTIVE);
        final AtomicBoolean activeRef = new AtomicBoolean(true);

        Transaction mockTxn = (Transaction) Proxy.newProxyInstance(
            Transaction.class.getClassLoader(),
            new Class<?>[] { Transaction.class },
            (proxy, method, args) -> {
                if (method.getName().equals("isActive")) {
                    return activeRef.get();
                }
                else if (method.getName().equals("getStatus")) {
                    return statusRef.get();
                }
                return null;
            }
        );

        // Create a custom action to catch when it executes
        final CountDownLatch latch = new CountDownLatch(1);
        MessageAction testAction = new MessageAction() {
            @Override
            public void execute(EventMessage msg) {
                latch.countDown();
            }
            @Override
            public boolean needsTransactionHandling() {
                return false;
            }
        };

        MessageQueue.registerAction(testAction, TestDBEventMessage.class);

        try {
            TestDBEventMessage msg = new TestDBEventMessage(mockTxn, "test");
            MessageQueue.publish(msg);

            // Wait 200 milliseconds; the latch should NOT count down because status is ACTIVE & active is true.
            boolean completed = latch.await(200, TimeUnit.MILLISECONDS);
            assertFalse(completed);

            // Transition active to false, but status to COMMITTING.
            // Under old code, it would have started executing. Under new code, it must still wait.
            activeRef.set(false);
            statusRef.set(TransactionStatus.COMMITTING);
            completed = latch.await(200, TimeUnit.MILLISECONDS);
            assertFalse(completed);

            // Transition status to COMMITTED. Now it should execute!
            statusRef.set(TransactionStatus.COMMITTED);

            // Wait up to 5 seconds for the message dispatcher thread to execute.
            completed = latch.await(5, TimeUnit.SECONDS);
            assertTrue(completed);
        }
        finally {
            MessageQueue.deRegisterAction(testAction, TestDBEventMessage.class);
        }

        logger.debug("testTransactionPolling - end");
    }

    /**
    * Util thread to simulate multiple Threads publishing
    * events.
    */
    public class MessagePublisher extends Thread {

        /**
          * Run the thread.
          * This is the method that loops waiting for a message so that it can
          * hand the message to the regstered action types.
          */
        @Override
        public void run() {
            // simulate doing some work
            try {
                Thread.sleep(1);
            }
            catch (InterruptedException iee) {
                logger.debug("Caught iee{}", iee);
            }
            for (int i = 0; i < 10; i++) {
                MessageQueue.publish(new TestEventMessage());
            }
        }
    }

    /**
     * Util thread to simulate multiple Threads publishing
     * events.
     */
    public class MessageRegister extends Thread {

        /**
          * Run the thread.
          * This is the method that loops waiting for a message so that it can
          * hand the message to the regstered action types.
          */
        @Override
        public void run() {
            // simulate doing some work
            try {
                Thread.sleep(1);
                for (int i = 0; i < 10; i++) {
                    TestAction.registerAction();
                }
            }
            catch (InterruptedException iee) {
                logger.debug("Caught iee{}", iee);
            }
        }

    }

    /**
     * Util thread to simulate multiple Threads publishing
     * events.
     */
    public class MessageUnregister extends Thread {
        /**
          * Run the thread.
          * This is the method that loops waiting for a message so that it can
          * hand the message to the regstered action types.
          */
        @Override
        public void run() {
            // simulate doing some work
            try {
                Thread.sleep(1);
                for (int i = 0; i < 10; i++) {
                    TestAction.deRegisterAction();
                }
            }
            catch (InterruptedException iee) {
                logger.debug("Caught iee{}", iee);
            }
        }
    }
}


