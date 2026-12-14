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
package org.jkiss.dbeaver.model.impl.edit;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.edit.DBEPersistAction;
import org.jkiss.dbeaver.model.messages.ModelMessages;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * One clause of an ALTER TABLE statement, such as {@code ADD COLUMN ...} or {@code DROP COLUMN ...}.
 * <p>
 * Adjacent clauses for the same table, from different commands, run as one ALTER TABLE statement
 * (see {@link #mergeAdjacent(List)}): the table is rebuilt and locked once, and other sessions see
 * all the changes at the same time. Only databases that accept several comma-separated clauses in one
 * ALTER TABLE statement should create these actions.
 */
public class SQLAlterTableClauseAction extends SQLDatabasePersistAction {

    private final String alterPrefix;
    private final String clause;
    private final Object subject;

    /**
     * @param title       action title
     * @param alterPrefix the statement start shared by the clauses of one table, e.g. {@code ALTER TABLE db.t}
     * @param clause      this clause, e.g. {@code ADD COLUMN c int}
     * @param subject     the object the clause changes (e.g. the column): a statement changes each object only once,
     *                    because the server resolves every clause against the table as it was before the statement
     */
    public SQLAlterTableClauseAction(
        @NotNull String title,
        @NotNull String alterPrefix,
        @NotNull String clause,
        @NotNull Object subject
    ) {
        super(title, alterPrefix + " " + clause);
        this.alterPrefix = alterPrefix;
        this.clause = clause;
        this.subject = subject;
    }

    @NotNull
    public String getAlterPrefix() {
        return alterPrefix;
    }

    @NotNull
    public String getClause() {
        return clause;
    }

    @NotNull
    public Object getSubject() {
        return subject;
    }

    /**
     * Merges runs of adjacent clause actions of the same table into one ALTER TABLE statement.
     * A run ends at any other action, at a clause of another table, and at a second clause for the same subject.
     *
     * @return the actions to run, in the same order and with the same size as {@code actions}:
     * the first action of a run is replaced by the merged statement and the others of the run by {@code null}
     */
    @NotNull
    public static DBEPersistAction[] mergeAdjacent(@NotNull List<? extends DBEPersistAction> actions) {
        DBEPersistAction[] result = actions.toArray(new DBEPersistAction[0]);
        int runStart = -1;
        List<String> clauses = new ArrayList<>();
        Set<Object> subjects = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int i = 0; i < result.length; i++) {
            if (result[i] instanceof SQLAlterTableClauseAction clauseAction) {
                SQLAlterTableClauseAction first = runStart < 0 ? null : (SQLAlterTableClauseAction) actions.get(runStart);
                if (first != null
                    && first.getAlterPrefix().equals(clauseAction.getAlterPrefix())
                    && !subjects.contains(clauseAction.getSubject())
                ) {
                    clauses.add(clauseAction.getClause());
                    subjects.add(clauseAction.getSubject());
                    result[i] = null;
                    continue;
                }
                finishRun(actions, result, runStart, clauses);
                runStart = i;
                clauses.clear();
                subjects.clear();
                clauses.add(clauseAction.getClause());
                subjects.add(clauseAction.getSubject());
            } else {
                finishRun(actions, result, runStart, clauses);
                runStart = -1;
            }
        }
        finishRun(actions, result, runStart, clauses);
        return result;
    }

    private static void finishRun(
        @NotNull List<? extends DBEPersistAction> actions,
        @NotNull DBEPersistAction[] result,
        int runStart,
        @NotNull List<String> clauses
    ) {
        if (runStart < 0 || clauses.size() < 2) {
            return;
        }
        String alterPrefix = ((SQLAlterTableClauseAction) actions.get(runStart)).getAlterPrefix();
        result[runStart] = new SQLDatabasePersistAction(
            ModelMessages.model_jdbc_alter_table,
            alterPrefix + "\n\t" + String.join(",\n\t", clauses)
        );
    }
}
