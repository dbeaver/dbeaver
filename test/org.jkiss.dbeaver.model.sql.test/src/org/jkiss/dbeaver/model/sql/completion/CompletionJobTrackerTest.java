/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2010-2026 DBeaver Corp and others
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.jkiss.dbeaver.model.sql.completion;

import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

@Timeout(value = 30, unit = TimeUnit.SECONDS)
public class CompletionJobTrackerTest extends DBeaverUnitTest {

    @Test
    public void cancelAllCancelsRunningJob() throws Exception {
        CompletionJobTracker tracker = new CompletionJobTracker();
        WaitingJob job = new WaitingJob("tracker-running-cancel");

        try (CompletionJobTracker.Scope scope = tracker.startScope()) {
            Assertions.assertTrue(scope.schedule(job));
            Assertions.assertTrue(job.started.await(5, TimeUnit.SECONDS));

            tracker.cancelAll();

            Assertions.assertTrue(scope.isCanceled());
            Assertions.assertTrue(job.join(5000, null));
            Assertions.assertTrue(job.isCanceled());
            Assertions.assertTrue(job.completed.get());
        } finally {
            tracker.cancelAll();
        }
    }

    @Test
    public void cancelAllCancelsAllActiveScopes() throws Exception {
        CompletionJobTracker tracker = new CompletionJobTracker();
        WaitingJob job1 = new WaitingJob("tracker-multi-scope-1");
        WaitingJob job2 = new WaitingJob("tracker-multi-scope-2");

        try (CompletionJobTracker.Scope scope1 = tracker.startScope();
             CompletionJobTracker.Scope scope2 = tracker.startScope()
        ) {
            Assertions.assertTrue(scope1.schedule(job1));
            Assertions.assertTrue(scope2.schedule(job2));
            Assertions.assertTrue(job1.started.await(5, TimeUnit.SECONDS));
            Assertions.assertTrue(job2.started.await(5, TimeUnit.SECONDS));

            tracker.cancelAll();

            Assertions.assertTrue(scope1.isCanceled());
            Assertions.assertTrue(scope2.isCanceled());
            Assertions.assertTrue(job1.join(5000, null));
            Assertions.assertTrue(job2.join(5000, null));
            Assertions.assertTrue(job1.isCanceled());
            Assertions.assertTrue(job2.isCanceled());
            Assertions.assertTrue(job1.completed.get());
            Assertions.assertTrue(job2.completed.get());
        } finally {
            tracker.cancelAll();
        }
    }

    @Test
    public void canceledScopeDoesNotScheduleOrReplaceJobs() throws Exception {
        CompletionJobTracker tracker = new CompletionJobTracker();
        AtomicBoolean started = new AtomicBoolean();
        AbstractJob job = new AbstractJob("tracker-canceled-schedule") {
            @NotNull
            @Override
            protected IStatus run(@NotNull DBRProgressMonitor monitor) {
                started.set(true);
                return Status.OK_STATUS;
            }
        };
        AbstractJob oldJob = new AbstractJob("tracker-old-job") {
            @NotNull
            @Override
            protected IStatus run(@NotNull DBRProgressMonitor monitor) {
                return Status.OK_STATUS;
            }
        };

        try (CompletionJobTracker.Scope scope = tracker.startScope()) {
            tracker.cancelAll();

            Assertions.assertFalse(scope.schedule(job));
            Assertions.assertFalse(scope.replace(oldJob, job));
            Thread.sleep(100);
            Assertions.assertFalse(started.get());
            Assertions.assertFalse(job.isFinished());
        } finally {
            tracker.cancelAll();
        }
    }

    @Test
    public void closeCancelsUnfinishedJobs() throws Exception {
        CompletionJobTracker tracker = new CompletionJobTracker();
        WaitingJob job = new WaitingJob("tracker-close-cancel");

        try (CompletionJobTracker.Scope scope = tracker.startScope()) {
            Assertions.assertTrue(scope.schedule(job));
            Assertions.assertTrue(job.started.await(5, TimeUnit.SECONDS));
        }

        Assertions.assertTrue(job.join(5000, null));
        Assertions.assertTrue(job.isCanceled());
        Assertions.assertTrue(job.completed.get());
    }

    @Test
    public void closeIsIdempotentAndKeepsCompletedResult() throws Exception {
        CompletionJobTracker tracker = new CompletionJobTracker();
        CompletingJob job = new CompletingJob("tracker-close-completed");
        CompletionJobTracker.Scope scope = tracker.startScope();
        try {
            Assertions.assertTrue(scope.schedule(job));
            Assertions.assertTrue(job.join(5000, null));
            scope.close();
            scope.close();
        } finally {
            scope.close();
            tracker.cancelAll();
        }

        Assertions.assertTrue(job.isFinished());
        Assertions.assertFalse(job.isCanceled());
        Assertions.assertTrue(job.completed.get());
    }

    @Test
    public void cancelAllDoesNotAffectScopesStartedLater() throws Exception {
        CompletionJobTracker tracker = new CompletionJobTracker();
        WaitingJob oldJob = new WaitingJob("tracker-old-scope");
        try (CompletionJobTracker.Scope oldScope = tracker.startScope()) {
            Assertions.assertTrue(oldScope.schedule(oldJob));
            Assertions.assertTrue(oldJob.started.await(5, TimeUnit.SECONDS));
            tracker.cancelAll();
            Assertions.assertTrue(oldJob.join(5000, null));

            CompletingJob newJob = new CompletingJob("tracker-new-scope");
            try (CompletionJobTracker.Scope newScope = tracker.startScope()) {
                Assertions.assertTrue(newScope.schedule(newJob));
                Assertions.assertTrue(newJob.join(5000, null));
                Assertions.assertFalse(newJob.isCanceled());
                Assertions.assertTrue(newJob.completed.get());
            }
        }
    }

    @Test
    public void waitForJobCompletionReturnsAfterCompletion() {
        CompletingJob job = new CompletingJob("tracker-wait-complete");
        Assertions.assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
            job.schedule();
            CompletionJobTracker.waitForJobCompletion(job, () -> false, () -> false);
            Assertions.assertTrue(job.isFinished());
            Assertions.assertTrue(job.completed.get());
        });
    }

    @Test
    public void waitForJobCompletionStopsForQueuedCanceledJob() throws Exception {
        WaitingJob job = new WaitingJob("tracker-wait-queued");
        job.schedule(60_000L);
        Assertions.assertEquals(Job.SLEEPING, job.getState());

        job.cancel();
        Assertions.assertEquals(Job.NONE, job.getState());
        Assertions.assertFalse(job.isFinished());
        Assertions.assertFalse(job.isCanceled());

        Assertions.assertTimeoutPreemptively(Duration.ofSeconds(2), () ->
            CompletionJobTracker.waitForJobCompletion(job, job::isCanceled, () -> false)
        );
        Assertions.assertFalse(job.started.await(100, TimeUnit.MILLISECONDS));
    }

    @Test
    public void waitForJobCompletionStopsWhenAborted() throws Exception {
        CompletionJobTracker tracker = new CompletionJobTracker();
        WaitingJob job = new WaitingJob("tracker-wait-abort");
        CountDownLatch waiterStarted = new CountDownLatch(1);
        AtomicBoolean waiterReturned = new AtomicBoolean();

        try (CompletionJobTracker.Scope scope = tracker.startScope()) {
            Assertions.assertTrue(scope.schedule(job));
            Assertions.assertTrue(job.started.await(5, TimeUnit.SECONDS));

            Thread waiter = new Thread(() -> {
                waiterStarted.countDown();
                CompletionJobTracker.waitForJobCompletion(
                    job,
                    () -> scope.isCanceled() || job.isCanceled(),
                    () -> false
                );
                waiterReturned.set(true);
            }, "completion-waiter-test");
            waiter.setDaemon(true);
            waiter.start();

            Assertions.assertTrue(waiterStarted.await(5, TimeUnit.SECONDS));
            Thread.sleep(50);
            Assertions.assertFalse(waiterReturned.get());

            tracker.cancelAll();
            waiter.join(5000);
            Assertions.assertFalse(waiter.isAlive());
            Assertions.assertTrue(waiterReturned.get());
            Assertions.assertTrue(job.join(5000, null));
        } finally {
            tracker.cancelAll();
        }
    }

    @Test
    public void waitForJobCompletionStopsWhenShuttingDown() throws Exception {
        WaitingJob job = new WaitingJob("tracker-wait-shutdown");
        CountDownLatch waiterStarted = new CountDownLatch(1);
        AtomicBoolean waiterReturned = new AtomicBoolean();
        AtomicBoolean shuttingDown = new AtomicBoolean();
        try {
            job.schedule();
            Assertions.assertTrue(job.started.await(5, TimeUnit.SECONDS));

            Thread waiter = new Thread(() -> {
                waiterStarted.countDown();
                CompletionJobTracker.waitForJobCompletion(job, () -> false, shuttingDown::get);
                waiterReturned.set(true);
            }, "completion-waiter-shutdown-test");
            waiter.setDaemon(true);
            waiter.start();

            Assertions.assertTrue(waiterStarted.await(5, TimeUnit.SECONDS));
            Thread.sleep(50);
            Assertions.assertFalse(waiterReturned.get());

            shuttingDown.set(true);
            waiter.join(5000);
            Assertions.assertFalse(waiter.isAlive());
            Assertions.assertTrue(waiterReturned.get());
        } finally {
            job.cancel();
            Assertions.assertTrue(job.join(5000, null));
        }
    }

    @Test
    public void waitForJobCompletionStopsWhenInterrupted() throws Exception {
        WaitingJob job = new WaitingJob("tracker-wait-interrupt");
        CountDownLatch waiterStarted = new CountDownLatch(1);
        AtomicBoolean waiterReturned = new AtomicBoolean();
        try {
            job.schedule();
            Assertions.assertTrue(job.started.await(5, TimeUnit.SECONDS));

            Thread waiter = new Thread(() -> {
                waiterStarted.countDown();
                CompletionJobTracker.waitForJobCompletion(job, () -> false, () -> false);
                waiterReturned.set(true);
            }, "completion-waiter-interrupt-test");
            waiter.setDaemon(true);
            waiter.start();

            Assertions.assertTrue(waiterStarted.await(5, TimeUnit.SECONDS));
            Thread.sleep(50);
            Assertions.assertFalse(waiterReturned.get());

            waiter.interrupt();
            waiter.join(5000);
            Assertions.assertFalse(waiter.isAlive());
            Assertions.assertTrue(waiterReturned.get());
        } finally {
            job.cancel();
            Assertions.assertTrue(job.join(5000, null));
        }
    }

    @Test
    public void replaceTracksReplacementJob() throws Exception {
        CompletionJobTracker tracker = new CompletionJobTracker();
        CompletingJob oldJob = new CompletingJob("tracker-replace-old");
        WaitingJob newJob = new WaitingJob("tracker-replace-new");

        try (CompletionJobTracker.Scope scope = tracker.startScope()) {
            Assertions.assertTrue(scope.schedule(oldJob));
            Assertions.assertTrue(oldJob.join(5000, null));
            Assertions.assertTrue(scope.replace(oldJob, newJob));
            Assertions.assertTrue(newJob.started.await(5, TimeUnit.SECONDS));

            tracker.cancelAll();

            Assertions.assertTrue(scope.isCanceled());
            Assertions.assertTrue(newJob.join(5000, null));
            Assertions.assertTrue(newJob.isCanceled());
            Assertions.assertTrue(newJob.completed.get());
        } finally {
            tracker.cancelAll();
        }
    }

    @Test
    public void concurrentReplaceAndCancelDoesNotLeaveUncancelledJob() throws Exception {
        CompletionJobTracker tracker = new CompletionJobTracker();
        for (int i = 0; i < 10; i++) {
            CompletingJob oldJob = new CompletingJob("tracker-race-old-" + i);
            WaitingJob newJob = new WaitingJob("tracker-race-new-" + i);
            try (CompletionJobTracker.Scope scope = tracker.startScope()) {
                Assertions.assertTrue(scope.schedule(oldJob));
                Assertions.assertTrue(oldJob.join(5000, null));

                CountDownLatch start = new CountDownLatch(1);
                AtomicBoolean replaced = new AtomicBoolean();
                Thread replacer = new Thread(() -> {
                    try {
                        start.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    replaced.set(scope.replace(oldJob, newJob));
                }, "completion-replace-test-" + i);
                replacer.setDaemon(true);
                replacer.start();
                start.countDown();
                tracker.cancelAll();
                replacer.join(5000);

                Assertions.assertFalse(replacer.isAlive());
                Assertions.assertTrue(scope.isCanceled());
                if (replaced.get()) {
                    assertCanceledOrNotStarted(newJob);
                } else {
                    Assertions.assertFalse(newJob.started.await(20, TimeUnit.MILLISECONDS));
                }
            } finally {
                newJob.cancel();
                tracker.cancelAll();
            }
        }
    }

    @Test
    public void concurrentScheduleAndCancelDoesNotLeaveUncancelledJob() throws Exception {
        CompletionJobTracker tracker = new CompletionJobTracker();
        for (int i = 0; i < 10; i++) {
            WaitingJob job = new WaitingJob("tracker-schedule-race-" + i);
            try (CompletionJobTracker.Scope scope = tracker.startScope()) {
                CountDownLatch start = new CountDownLatch(1);
                AtomicBoolean scheduled = new AtomicBoolean();
                Thread scheduler = new Thread(() -> {
                    try {
                        start.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    scheduled.set(scope.schedule(job));
                }, "completion-schedule-test-" + i);
                scheduler.setDaemon(true);
                scheduler.start();
                start.countDown();
                tracker.cancelAll();
                scheduler.join(5000);

                Assertions.assertFalse(scheduler.isAlive());
                Assertions.assertTrue(scope.isCanceled());
                if (scheduled.get()) {
                    assertCanceledOrNotStarted(job);
                } else {
                    Assertions.assertFalse(job.started.await(20, TimeUnit.MILLISECONDS));
                }
            } finally {
                job.cancel();
                tracker.cancelAll();
            }
        }
    }

    private static void assertCanceledOrNotStarted(WaitingJob job) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline
            && job.started.getCount() > 0
            && !CompletionJobTracker.isJobAborted(job)
            && !job.isFinished()
        ) {
            job.started.await(10, TimeUnit.MILLISECONDS);
        }
        if (job.started.getCount() == 0) {
            Assertions.assertTrue(job.join(5000, null));
            Assertions.assertTrue(job.isCanceled());
            Assertions.assertTrue(job.completed.get());
        } else {
            Assertions.assertTrue(
                CompletionJobTracker.isJobAborted(job),
                "Replacement job must be canceled if it was not started"
            );
            Assertions.assertFalse(job.isFinished());
        }
    }

    private static class CompletingJob extends AbstractJob {
        final AtomicBoolean completed = new AtomicBoolean();

        CompletingJob(String name) {
            super(name);
            setSystem(true);
        }

        @NotNull
        @Override
        protected IStatus run(@NotNull DBRProgressMonitor monitor) {
            completed.set(true);
            return Status.OK_STATUS;
        }
    }

    private static class WaitingJob extends AbstractJob {
        final CountDownLatch started = new CountDownLatch(1);
        final AtomicBoolean completed = new AtomicBoolean();

        WaitingJob(String name) {
            super(name);
            setSystem(true);
        }

        @NotNull
        @Override
        protected IStatus run(@NotNull DBRProgressMonitor monitor) {
            started.countDown();
            try {
                while (!monitor.isCanceled()) {
                    Thread.sleep(10);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                completed.set(true);
            }
            return monitor.isCanceled() ? Status.CANCEL_STATUS : Status.OK_STATUS;
        }
    }
}
