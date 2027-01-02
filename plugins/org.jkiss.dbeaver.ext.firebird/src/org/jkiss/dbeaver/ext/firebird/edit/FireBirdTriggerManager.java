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
package org.jkiss.dbeaver.ext.firebird.edit;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.firebird.FireBirdUtils;
import org.jkiss.dbeaver.ext.firebird.internal.FireBirdMessages;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdDatabaseTrigger;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdTableTrigger;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdTrigger;
import org.jkiss.dbeaver.ext.generic.edit.GenericTriggerManager;
import org.jkiss.dbeaver.ext.generic.model.GenericDataSource;
import org.jkiss.dbeaver.ext.generic.model.GenericStructContainer;
import org.jkiss.dbeaver.ext.generic.model.GenericTableBase;
import org.jkiss.dbeaver.model.DBConstants;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.edit.DBECommandContext;
import org.jkiss.dbeaver.model.edit.DBEPersistAction;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.impl.DBObjectNameCaseTransformer;
import org.jkiss.dbeaver.model.impl.edit.SQLDatabasePersistAction;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.cache.DBSObjectCache;
import org.jkiss.utils.CommonUtils;

import java.util.List;
import java.util.Map;

/**
 * Firebird trigger manager.
 * CREATE [OR ALTER] TRIGGER is made of the trigger properties (header) and the trigger body.
 * Dropping is inherited from the generic manager.
 */
public class FireBirdTriggerManager extends GenericTriggerManager<FireBirdTrigger<?>> {

    private static final String BASE_TRIGGER_NAME = "NEW_TRIGGER";
    private static final String PROP_SQL_SECURITY = "sqlSecurity";
    private static final List<String> DEFINITION_PROPERTIES = List.of(
        "body", "triggerType", "sequence", "inactive", PROP_SQL_SECURITY);

    @Override
    public boolean canCreateObject(@NotNull Object container) {
        return container instanceof GenericTableBase || container instanceof GenericStructContainer;
    }

    @Override
    public boolean canEditObject(@NotNull FireBirdTrigger<?> object) {
        // The header of triggers with an unknown type (e.g. DDL triggers) can't be restored
        return object.getType() != null && !object.isSystem();
    }

    @Nullable
    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public DBSObjectCache<? extends DBSObject, FireBirdTrigger<?>> getObjectsCache(@NotNull FireBirdTrigger<?> object) {
        if (object instanceof FireBirdDatabaseTrigger && object.getDataSource() instanceof GenericDataSource dataSource) {
            return (DBSObjectCache) dataSource.getContainerTriggerCache();
        }
        return super.getObjectsCache(object);
    }

    @NotNull
    @Override
    protected FireBirdTrigger<?> createDatabaseObject(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBECommandContext context,
        @NotNull Object container,
        @Nullable Object copyFrom,
        @NotNull Map<String, Object> options
    ) throws DBException {
        if (container instanceof GenericTableBase table) {
            return new FireBirdTableTrigger(table, DBObjectNameCaseTransformer.transformName(table.getDataSource(), BASE_TRIGGER_NAME));
        }
        GenericStructContainer structContainer = (GenericStructContainer) container;
        return new FireBirdDatabaseTrigger(
            structContainer,
            DBObjectNameCaseTransformer.transformName(structContainer.getDataSource(), BASE_TRIGGER_NAME));
    }

    @Override
    protected void validateObjectProperties(
        @NotNull DBRProgressMonitor monitor,
        @NotNull ObjectChangeCommand command,
        @NotNull Map<String, Object> options
    ) throws DBException {
        super.validateObjectProperties(monitor, command, options);
        // Reads the body if only the header was changed. CREATE [OR ALTER] TRIGGER needs a body: without it
        // no statement could be generated and saving would report success without changing the trigger.
        FireBirdTrigger<?> trigger = command.getObject();
        String body = trigger.getBody(monitor);
        if (body == null && trigger.isPersisted()) {
            throw new DBException("Can't read the body of trigger '" + trigger.getName() + "'");
        }
        if (CommonUtils.isEmptyTrimmed(body)) {
            throw new DBException("The body of trigger '" + trigger.getName() + "' is empty");
        }
    }

    @Override
    protected void addObjectModifyActions(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionContext executionContext,
        @NotNull List<DBEPersistAction> actionList,
        @NotNull ObjectChangeCommand command,
        @NotNull Map<String, Object> options
    ) {
        // Only a changed body or header requires CREATE OR ALTER, a changed comment is handled in the extra actions
        FireBirdTrigger<?> trigger = command.getObject();
        if (DEFINITION_PROPERTIES.stream().anyMatch(command::hasProperty)) {
            createOrReplaceTriggerQuery(monitor, executionContext, actionList, trigger, false);
        }
        // CREATE OR ALTER without SQL SECURITY keeps the previous setting, the inherited one needs an explicit DROP
        if (command.hasProperty(PROP_SQL_SECURITY) && trigger.getSqlSecurity() == null && trigger.isPersisted()) {
            actionList.add(new SQLDatabasePersistAction(
                FireBirdMessages.action_alter_trigger,
                "ALTER TRIGGER " + DBUtils.getQuotedIdentifier(trigger) + " DROP SQL SECURITY"));
        }
    }

    @Override
    protected void addObjectExtraActions(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionContext executionContext,
        @NotNull List<DBEPersistAction> actions,
        @NotNull NestedObjectCommand<FireBirdTrigger<?>, PropertyHandler> command,
        @NotNull Map<String, Object> options
    ) {
        FireBirdTrigger<?> trigger = command.getObject();
        if (command.hasProperty(DBConstants.PROP_ID_DESCRIPTION)) {
            actions.add(new SQLDatabasePersistAction(
                FireBirdMessages.action_comment_trigger,
                "COMMENT ON TRIGGER " + DBUtils.getQuotedIdentifier(trigger) +
                    " IS " + SQLUtils.quoteString(trigger, CommonUtils.notEmpty(trigger.getDescription()))));
        }
    }

    @Override
    protected void createOrReplaceTriggerQuery(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionContext executionContext,
        @NotNull List<DBEPersistAction> actions,
        @NotNull FireBirdTrigger<?> trigger,
        boolean create
    ) {
        String body = trigger.getLoadedBody();
        if (CommonUtils.isEmpty(body)) {
            return;
        }
        actions.add(new SQLDatabasePersistAction(
            create ? FireBirdMessages.action_create_trigger : FireBirdMessages.action_alter_trigger,
            FireBirdUtils.getTriggerSourceWithHeader(trigger, body)));
    }
}
