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

import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.core.runtime.jobs.Job;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.runtime.AbstractJob;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Tracks jobs owned by completion request scopes and allows canceling all of them atomically.
 * <p>
 * A scope represents a single completion request. Jobs can only be scheduled through a non-canceled
 * scope, and canceling a scope prevents any further jobs from being scheduled for it. This keeps job
 * ownership and cancellation ordering consistent even if cancellation comes from another thread.
 * <p>
 * Cancellation is cooperative: jobs are canceled through Eclipse {@link Job} cancellation and any
 * database work that already reached the server may still complete according to the driver/database
 * behavior. This tracker only guarantees local job ownership and waiting consistency.
 */
public final class CompletionJobTracker {
    private static final Log log = Log.getLog(CompletionJobTracker.class);

    private final Object lock = new Object();
    private final Set<Scope> activeScopes = new LinkedHashSet<>();

    /**
     * Starts a new completion scope.
     */
    @NotNull
    public Scope startScope() {
        synchronized (lock) {
            Scope scope = new Scope();
            activeScopes.add(scope);
            return scope;
        }
    }

    /**
     * Cancels all jobs that belong to currently active scopes and prevents their scopes from scheduling new jobs.
     * Any scope started after this call is not affected.
     */
    public void cancelAll() {
        List<Scope> scopes;
        List<AbstractJob> jobs = new ArrayList<>();
        synchronized (lock) {
            scopes = new ArrayList<>(activeScopes);
            for (Scope scope : scopes) {
                scope.canceled = true;
                jobs.addAll(scope.jobs);
            }
        }
        for (AbstractJob job : jobs) {
            cancelJob(job);
        }
        synchronized (lock) {
            for (Scope scope : scopes) {
                scope.jobs.removeAll(jobs);
            }
        }
    }

    /**
     * Returns whether the job is known to be unable to complete normally. A canceled queued job
     * transitions to {@link Job#NONE} without setting {@link AbstractJob#isCanceled()}.
     */
    public static boolean isJobAborted(@NotNull AbstractJob job) {
        return !job.isFinished() && (job.isCanceled() || job.getState() == Job.NONE);
    }

    /**
     * Waits for a job without pumping a UI event loop. Used when completion runs outside the UI thread.
     */
    public static void waitForJobCompletion(
        @NotNull AbstractJob job,
        @NotNull BooleanSupplier isAborted,
        @NotNull BooleanSupplier isShuttingDown
    ) {
        while (!job.isFinished()
            && !isJobAborted(job)
            && !isAborted.getAsBoolean()
            && !isShuttingDown.getAsBoolean()
        ) {
            if (Thread.currentThread().isInterrupted()) {
                return;
            }
            try {
                job.join(100, null);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (OperationCanceledException e) {
                return;
            }
        }
    }

    private static void cancelJob(@NotNull AbstractJob job) {
        try {
            job.cancel();
        } catch (RuntimeException e) {
            log.debug("Error canceling completion job", e);
        }
    }

    public final class Scope implements AutoCloseable {
        private final List<AbstractJob> jobs = new ArrayList<>();
        private volatile boolean canceled;
        private boolean closed;

        /**
         * Schedules a job as part of this scope. Returns {@code false} without scheduling it if the scope
         * was already canceled or closed.
         */
        public boolean schedule(@NotNull AbstractJob job) {
            synchronized (lock) {
                if (canceled || closed) {
                    return false;
                }
                job.schedule();
                jobs.add(job);
                return true;
            }
        }

        /**
         * Replaces a completed job with a restarted one. The replacement is scheduled only if the scope
         * is still active and not canceled.
         */
        public boolean replace(@NotNull AbstractJob oldJob, @NotNull AbstractJob newJob) {
            synchronized (lock) {
                jobs.remove(oldJob);
                if (canceled || closed) {
                    return false;
                }
                newJob.schedule();
                jobs.add(newJob);
                return true;
            }
        }

        public boolean isCanceled() {
            return canceled;
        }

        /**
         * Unregisters this scope and cancels any jobs that are still unfinished.
         */
        @Override
        public void close() {
            List<AbstractJob> remainingJobs;
            synchronized (lock) {
                if (closed) {
                    return;
                }
                closed = true;
                activeScopes.remove(this);
                remainingJobs = new ArrayList<>(jobs);
                jobs.clear();
            }
            for (AbstractJob job : remainingJobs) {
                if (!job.isFinished()) {
                    cancelJob(job);
                }
            }
        }
    }
}
