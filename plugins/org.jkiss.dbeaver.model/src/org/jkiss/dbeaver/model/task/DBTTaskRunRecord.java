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
package org.jkiss.dbeaver.model.task;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.messages.ModelMessages;

import java.util.Date;

/**
 * An execution snapshot with an optional short result/error summary.
 * Excludes user/product metadata, task settings, full results/errors, stack traces and log contents.
 *
 * @param id workspace-unique execution identity; also the log filename ID for new executions
 * @param legacyRunId original log filename ID for imported executions, whose old IDs were only task-scoped;
 *                    null for new executions. Logs stay in the task's statistics directory without being renamed.
 * @param resultSummary short single-line result, error or cancellation reason
 */
public record DBTTaskRunRecord(
    @NotNull String id,
    @NotNull String taskId,
    @NotNull String taskName,
    @NotNull String taskTypeId,
    @NotNull String taskTypeName,
    @NotNull String projectId,
    @NotNull String projectName,
    long startTime,
    long finishTime,
    @NotNull Status status,
    boolean hasLog,
    @Nullable String legacyRunId,
    @Nullable String resultSummary
) implements DBTTaskRun {
    public static final int MAX_RESULT_SUMMARY_LENGTH = 1024;

    public enum Status {
        RUNNING, SUCCESS, FAILED, CANCELED
    }

    public DBTTaskRunRecord {
        resultSummary = normalizeResultSummary(resultSummary);
    }

    public DBTTaskRunRecord(
        @NotNull String id,
        @NotNull String taskId,
        @NotNull String taskName,
        @NotNull String taskTypeId,
        @NotNull String taskTypeName,
        @NotNull String projectId,
        @NotNull String projectName,
        long startTime,
        long finishTime,
        @NotNull Status status,
        boolean hasLog,
        @Nullable String legacyRunId
    ) {
        this(id, taskId, taskName, taskTypeId, taskTypeName, projectId, projectName,
            startTime, finishTime, status, hasLog, legacyRunId, null);
    }

    public DBTTaskRunRecord(
        @NotNull String id,
        @NotNull String taskId,
        @NotNull String taskName,
        @NotNull String taskTypeId,
        @NotNull String taskTypeName,
        @NotNull String projectId,
        @NotNull String projectName,
        long startTime,
        long finishTime,
        @NotNull Status status,
        boolean hasLog
    ) {
        this(id, taskId, taskName, taskTypeId, taskTypeName, projectId, projectName,
            startTime, finishTime, status, hasLog, null);
    }

    @NotNull
    public DBTTaskRunRecord finished(long time, @NotNull Status outcome) {
        return finished(time, outcome, resultSummary);
    }

    @NotNull
    public DBTTaskRunRecord finished(long time, @NotNull Status outcome, @Nullable String resultSummary) {
        return new DBTTaskRunRecord(id, taskId, taskName, taskTypeId, taskTypeName, projectId, projectName,
            startTime, time, outcome, hasLog, legacyRunId, resultSummary);
    }

    /** Bounds summaries at capture time as well as when constructing a snapshot. */
    @Nullable
    public static String normalizeResultSummary(@Nullable String summary) {
        if (summary == null) {
            return null;
        }
        summary = summary.replaceAll("\\R|\\t", " ").strip();
        if (summary.isEmpty()) {
            return null;
        }
        if (summary.length() > MAX_RESULT_SUMMARY_LENGTH) {
            int end = MAX_RESULT_SUMMARY_LENGTH;
            // Keep supplementary characters intact at the UTF-16 length boundary.
            if (Character.isHighSurrogate(summary.charAt(end - 1)) && Character.isLowSurrogate(summary.charAt(end))) {
                end--;
            }
            summary = summary.substring(0, end).stripTrailing();
        }
        return summary;
    }

    @NotNull
    @Override
    public String getId() {
        return id;
    }

    @NotNull
    @Override
    public Date getStartTime() {
        return new Date(startTime);
    }

    /** Desktop-local history does not retain user metadata required by other task-run implementations. */
    @NotNull
    @Override
    public String getStartUser() {
        return "";
    }

    /** Desktop-local history does not retain the product that started the run. */
    @NotNull
    @Override
    public String getStartedBy() {
        return "";
    }

    @Override
    public long getRunDuration() {
        return isFinished() ? Math.max(0, finishTime - startTime) : -1;
    }

    @Override
    public boolean isRunSuccess() {
        return status == Status.SUCCESS;
    }

    @Override
    public boolean isFinished() {
        return status != Status.RUNNING;
    }

    @Nullable
    @Override
    public String getErrorMessage() {
        return switch (status) {
            case FAILED -> resultSummary == null ? ModelMessages.task_execution_failed : resultSummary;
            case CANCELED -> ModelMessages.task_execution_canceled;
            default -> null;
        };
    }

    @Nullable
    @Override
    public String getErrorStackTrace() {
        return null;
    }

    @Nullable
    @Override
    public String getExtraMessage() {
        return switch (status) {
            case SUCCESS, CANCELED -> resultSummary;
            default -> null;
        };
    }
}
