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
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.firebird.FireBirdUtils;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdDataSource;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdDatabaseTrigger;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdMetaModel;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdTable;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdTableTrigger;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdTrigger;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdTriggerType;
import org.jkiss.dbeaver.ext.generic.model.GenericStructContainer;
import org.jkiss.dbeaver.model.DBConstants;
import org.jkiss.dbeaver.model.edit.DBEPersistAction;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class FireBirdTriggerManagerTest extends DBeaverUnitTest {

    private static final String BODY = "AS\nBEGIN\nEND";

    private FireBirdDataSource dataSource;
    private GenericStructContainer container;
    private FireBirdTable table;
    private DBRProgressMonitor monitor;

    @BeforeEach
    public void setUp() {
        SQLDialect dialect = Mockito.mock(SQLDialect.class);
        Mockito.when(dialect.getQuotedIdentifier(Mockito.anyString(), Mockito.anyBoolean(), Mockito.anyBoolean()))
            .thenAnswer(invocation -> invocation.getArgument(0));
        Mockito.when(dialect.getQuotedString(Mockito.anyString()))
            .thenAnswer(invocation -> "'" + invocation.<String>getArgument(0).replace("'", "''") + "'");
        dataSource = Mockito.mock(FireBirdDataSource.class);
        Mockito.when(dataSource.getSQLDialect()).thenReturn(dialect);
        container = Mockito.mock(GenericStructContainer.class);
        Mockito.when(container.getDataSource()).thenReturn(dataSource);
        table = Mockito.mock(FireBirdTable.class);
        Mockito.when(table.getName()).thenReturn("T_TR");
        Mockito.when(table.getDataSource()).thenReturn(dataSource);
        monitor = Mockito.mock(DBRProgressMonitor.class);
    }

    @Test
    public void headerKeepsStatePositionAndSqlSecurity() {
        FireBirdTableTrigger trigger = new FireBirdTableTrigger(
            table, "TR_A", null, FireBirdTriggerType.BEFORE_INSERT_OR_UPDATE, 5, false);
        trigger.setInactive(true);
        trigger.setSqlSecurityDefiner(false);

        Assertions.assertEquals(
            "CREATE OR ALTER TRIGGER TR_A FOR T_TR\nINACTIVE BEFORE INSERT OR UPDATE POSITION 5\nSQL SECURITY INVOKER\n" + BODY,
            FireBirdUtils.getTriggerSourceWithHeader(trigger, BODY));
    }

    @Test
    public void headerOfDatabaseTrigger() {
        FireBirdDatabaseTrigger trigger = new FireBirdDatabaseTrigger(
            container, "TR_DB", null, FireBirdTriggerType.ON_CONNECT, 0, false);

        Assertions.assertEquals(
            "CREATE OR ALTER TRIGGER TR_DB\nACTIVE ON CONNECT POSITION 0\n" + BODY,
            FireBirdUtils.getTriggerSourceWithHeader(trigger, BODY));
    }

    @Test
    public void newTriggersGetTemplate() throws Exception {
        Assertions.assertEquals(
            "CREATE TRIGGER NEW_TR FOR T_TR\nACTIVE BEFORE INSERT POSITION 0\nAS\nBEGIN\n  /* Trigger text */\nEND",
            new FireBirdTableTrigger(table, "NEW_TR").getObjectDefinitionText(monitor, Map.of()));
        Assertions.assertEquals(
            "CREATE TRIGGER NEW_DB_TR\nACTIVE ON CONNECT POSITION 0\nAS\nBEGIN\n  /* Trigger text */\nEND",
            new FireBirdDatabaseTrigger(container, "NEW_DB_TR").getObjectDefinitionText(monitor, Map.of()));
    }

    @Test
    public void createAndAlterAreMadeOfPropertiesAndBody() {
        FireBirdTableTrigger newTrigger = new FireBirdTableTrigger(table, "NEW_TR");
        newTrigger.setInactive(true);
        newTrigger.setBody(BODY);
        Assertions.assertEquals(
            List.of("CREATE TRIGGER NEW_TR FOR T_TR\nINACTIVE BEFORE INSERT POSITION 0\n" + BODY),
            getScripts(newTrigger, true));

        FireBirdTableTrigger trigger = new FireBirdTableTrigger(table, "TR_A", null, FireBirdTriggerType.AFTER_DELETE, 0, false);
        trigger.setBody("AS\nBEGIN\n  /* AS 'AS' */\nEND");
        trigger.setSequence(3);
        trigger.setTriggerType("BEFORE INSERT OR UPDATE");
        trigger.setSqlSecurity("DEFINER");
        Assertions.assertEquals(
            List.of("CREATE OR ALTER TRIGGER TR_A FOR T_TR\nACTIVE BEFORE INSERT OR UPDATE POSITION 3\nSQL SECURITY DEFINER\n" +
                "AS\nBEGIN\n  /* AS 'AS' */\nEND"),
            getScripts(trigger, false));
    }

    @Test
    public void modifyExecutesDefinitionOnlyIfItChanged() {
        FireBirdTableTrigger trigger = new FireBirdTableTrigger(table, "TR_A", null, FireBirdTriggerType.AFTER_DELETE, 0, false);
        trigger.setBody(BODY);
        trigger.setDescription("It's a trigger");
        String alter = "CREATE OR ALTER TRIGGER TR_A FOR T_TR\nACTIVE AFTER DELETE POSITION 0\n" + BODY;

        Assertions.assertEquals(
            List.of("COMMENT ON TRIGGER TR_A IS 'It''s a trigger'"),
            getModifyScripts(trigger, Map.of(DBConstants.PROP_ID_DESCRIPTION, "It's a trigger")));
        Assertions.assertEquals(List.of(alter), getModifyScripts(trigger, Map.of("body", BODY)));
        Assertions.assertEquals(List.of(alter), getModifyScripts(trigger, Map.of("inactive", false)));
    }

    @Test
    public void clearingSqlSecurityDropsIt() {
        FireBirdTableTrigger trigger = new FireBirdTableTrigger(table, "TR_A", null, FireBirdTriggerType.AFTER_DELETE, 0, false);
        trigger.setBody(BODY);
        trigger.setSqlSecurity("");

        Assertions.assertEquals(
            List.of(
                "CREATE OR ALTER TRIGGER TR_A FOR T_TR\nACTIVE AFTER DELETE POSITION 0\n" + BODY,
                "ALTER TRIGGER TR_A DROP SQL SECURITY"),
            getModifyScripts(trigger, Map.of("sqlSecurity", "")));
    }

    @Test
    public void emptyBodyIsRejected() throws Exception {
        TestTriggerManager manager = new TestTriggerManager();
        FireBirdTableTrigger trigger = new FireBirdTableTrigger(table, "NEW_TR");
        manager.validate(monitor, trigger);

        trigger.setBody("  \n");
        Assertions.assertThrows(DBException.class, () -> manager.validate(monitor, trigger));
        trigger.setBody("");
        Assertions.assertThrows(DBException.class, () -> manager.validate(monitor, trigger));
    }

    @Test
    public void offersTriggerTypesOfTheTriggerKind() {
        FireBirdTrigger.TriggerTypeListProvider provider = new FireBirdTrigger.TriggerTypeListProvider();
        List<Object> tableTypes = List.of(provider.getPossibleValues(new FireBirdTableTrigger(table, "TR_A")));
        List<Object> databaseTypes = List.of(provider.getPossibleValues(new FireBirdDatabaseTrigger(container, "TR_DB")));

        Assertions.assertTrue(tableTypes.contains("AFTER UPDATE OR DELETE"));
        Assertions.assertFalse(tableTypes.contains("ON CONNECT"));
        Assertions.assertTrue(databaseTypes.contains("ON TRANSACTION COMMIT"));
        Assertions.assertFalse(databaseTypes.contains("BEFORE INSERT"));
    }

    @Test
    public void triggersWithUnknownTypeAreReadOnly() {
        TestTriggerManager manager = new TestTriggerManager();
        Assertions.assertFalse(manager.canEditObject(new FireBirdDatabaseTrigger(container, "TR_DDL", null, null, 0, false)));
        Assertions.assertFalse(manager.canEditObject(
            new FireBirdDatabaseTrigger(container, "RDB$TR", null, FireBirdTriggerType.ON_CONNECT, 0, true)));
        Assertions.assertTrue(manager.canEditObject(
            new FireBirdDatabaseTrigger(container, "TR_DB", null, FireBirdTriggerType.ON_CONNECT, 0, false)));
    }

    @Test
    public void readsTriggerState() throws Exception {
        Mockito.when(dataSource.isServerVersionAtLeast(4, 0)).thenReturn(true);
        JDBCResultSet resultSet = Mockito.mock(JDBCResultSet.class);
        Mockito.when(resultSet.getInt("RDB$TRIGGER_TYPE")).thenReturn(FireBirdTriggerType.AFTER_DELETE.getType());
        Mockito.when(resultSet.getInt("RDB$TRIGGER_SEQUENCE")).thenReturn(3);
        Mockito.when(resultSet.getInt("RDB$TRIGGER_INACTIVE")).thenReturn(1);
        Mockito.when(resultSet.getObject("RDB$SQL_SECURITY")).thenReturn(Boolean.TRUE);

        FireBirdTrigger<?> trigger = (FireBirdTrigger<?>) new FireBirdMetaModel()
            .createTableTriggerImpl(Mockito.mock(JDBCSession.class), container, table, "TR_A", resultSet);

        Assertions.assertTrue(trigger.isInactive());
        Assertions.assertEquals("DEFINER", trigger.getSqlSecurity());
        Assertions.assertEquals(3, trigger.getSequence());
        Assertions.assertTrue(trigger.isPersisted());
    }

    @NotNull
    private List<String> getScripts(@NotNull FireBirdTrigger<?> trigger, boolean create) {
        List<DBEPersistAction> actions = new ArrayList<>();
        new TestTriggerManager().createOrReplace(monitor, actions, trigger, create);
        return actions.stream().map(DBEPersistAction::getScript).toList();
    }

    @NotNull
    private List<String> getModifyScripts(@NotNull FireBirdTrigger<?> trigger, @NotNull Map<String, Object> properties) {
        return new TestTriggerManager().getModifyActions(monitor, trigger, properties).stream()
            .map(DBEPersistAction::getScript)
            .toList();
    }

    /**
     * Exposes the protected action builders of the manager.
     */
    private static class TestTriggerManager extends FireBirdTriggerManager {
        @NotNull
        List<DBEPersistAction> getModifyActions(
            @NotNull DBRProgressMonitor monitor,
            @NotNull FireBirdTrigger<?> trigger,
            @NotNull Map<String, Object> properties
        ) {
            ObjectChangeCommand command = new ObjectChangeCommand(trigger);
            command.getProperties().putAll(properties);
            DBCExecutionContext context = Mockito.mock(DBCExecutionContext.class);
            List<DBEPersistAction> actions = new ArrayList<>();
            addObjectModifyActions(monitor, context, actions, command, Map.of());
            addObjectExtraActions(monitor, context, actions, command, Map.of());
            return actions;
        }

        void validate(@NotNull DBRProgressMonitor monitor, @NotNull FireBirdTrigger<?> trigger) throws DBException {
            validateObjectProperties(monitor, new ObjectChangeCommand(trigger), Map.of());
        }

        void createOrReplace(
            @NotNull DBRProgressMonitor monitor,
            @NotNull List<DBEPersistAction> actions,
            @NotNull FireBirdTrigger<?> trigger,
            boolean create
        ) {
            createOrReplaceTriggerQuery(monitor, Mockito.mock(DBCExecutionContext.class), actions, trigger, create);
        }
    }
}
