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
package org.jkiss.dbeaver.ext.mysql.ui.editors;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.mysql.MySQLConstants;
import org.jkiss.dbeaver.ext.mysql.model.MySQLCatalog;
import org.jkiss.dbeaver.ext.mysql.model.MySQLDataSource;
import org.jkiss.dbeaver.ext.mysql.model.MySQLDialect;
import org.jkiss.dbeaver.ext.mysql.model.MySQLGrant;
import org.jkiss.dbeaver.ext.mysql.model.MySQLPrivilege;
import org.jkiss.dbeaver.ext.mysql.model.MySQLTableBase;
import org.jkiss.dbeaver.ext.mysql.model.MySQLTableColumn;
import org.jkiss.dbeaver.ext.mysql.model.MySQLUser;
import org.jkiss.dbeaver.ext.mysql.ui.config.MySQLCommandGrantPrivilege;
import org.jkiss.dbeaver.ext.mysql.ui.config.MySQLCommandRevokeObjectGrants;
import org.jkiss.dbeaver.ext.mysql.ui.config.MySQLUserManager;
import org.jkiss.dbeaver.model.app.DBPPlatform;
import org.jkiss.dbeaver.model.edit.DBECommand;
import org.jkiss.dbeaver.model.edit.DBEPersistAction;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.impl.edit.AbstractCommandContext;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockMakers;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public class MySQLPrivilegeCommandTest {
    private final MySQLDataSource source = Mockito.mock(MySQLDataSource.class);
    private final MySQLCatalog schema = Mockito.mock(MySQLCatalog.class);
    private final MySQLTableBase table = Mockito.mock(MySQLTableBase.class);
    private final MySQLUser user = new MySQLUser(source, null);
    private final MySQLPrivilege select = privilege("Select");
    private final MySQLPrivilege update = privilege("Update");
    private final MySQLTableColumn a = column("a");
    private final MySQLTableColumn b = column("b");

    @BeforeEach
    public void initialize() {
        Mockito.when(source.getSQLDialect()).thenReturn(new MySQLDialect());
        Mockito.when(schema.getDataSource()).thenReturn(source);
        Mockito.when(schema.getName()).thenReturn("tenant1");
        Mockito.when(table.getDataSource()).thenReturn(source);
        Mockito.when(table.getName()).thenReturn("orders");
        user.setUserName("demo");
        user.setHost("%");
    }

    @NotNull
    private MySQLPrivilege privilege(@NotNull String name) {
        return new MySQLPrivilege(source, name, "Tables", "", MySQLPrivilege.Kind.OBJECTS);
    }

    @NotNull
    private MySQLTableColumn column(@NotNull String name) {
        MySQLTableColumn column = Mockito.mock(MySQLTableColumn.class);
        Mockito.when(column.getName()).thenReturn(name);
        Mockito.when(column.getDataSource()).thenReturn(source);
        return column;
    }

    @NotNull
    private MySQLCommandGrantPrivilege toggle(boolean grant, @NotNull MySQLTableColumn... columns) {
        return new MySQLCommandGrantPrivilege(user, grant, false, schema, table, List.of(columns), select);
    }

    @NotNull
    private List<? extends DBECommand<?>> saved(@NotNull MySQLCommandGrantPrivilege... commands) {
        var platform = Mockito.mock(DBPPlatform.class, Mockito.RETURNS_DEEP_STUBS);
        try (var workbench = Mockito.mockStatic(DBWorkbench.class, Mockito.withSettings().mockMaker(MockMakers.INLINE))) {
            workbench.when(DBWorkbench::getPlatform).thenReturn(platform);
            var registry = platform.getEditorsRegistry();
            Mockito.doReturn(new MySQLUserManager()).when(registry).getObjectManager(MySQLUser.class);
            var context = new AbstractCommandContext(null, false) {};
            for (MySQLCommandGrantPrivilege command : commands) {
                context.addCommand(command, null);
            }
            return List.copyOf(context.getFinalCommands());
        }
    }

    @NotNull
    private List<String> scripts(@NotNull DBECommand<?> command) throws DBException {
        DBEPersistAction[] actions = command.getPersistActions(
            new VoidProgressMonitor(), Mockito.mock(DBCExecutionContext.class), Map.of());
        Assertions.assertNotNull(actions);
        return Arrays.stream(actions).map(DBEPersistAction::getScript).toList();
    }

    @Test
    public void schemaChangesNeverExpandIntoPatterns() throws DBException {
        Mockito.when(schema.getName()).thenReturn("tenant_1");
        var command = new MySQLCommandGrantPrivilege(user, true, false, schema, update);
        Assertions.assertEquals(List.of("GRANT UPDATE ON `tenant\\_1`.* TO `demo`@`%`"), scripts(command));
        Mockito.when(source.isPartialRevokes()).thenReturn(true);
        Assertions.assertEquals(List.of("GRANT UPDATE ON tenant_1.* TO `demo`@`%`"), scripts(command));
    }

    @Test
    public void overlappingColumnsKeepTheLastRevokeAndTheLastGrant() {
        for (boolean grant : List.of(false, true)) {
            var first = toggle(grant, a);
            var both = toggle(!grant, a, b);
            var last = toggle(grant, a);
            Assertions.assertEquals(List.of(first, both, last), saved(first, both, last));
        }
    }

    @Test
    public void grantOptionChangesAcrossTableAndColumnPanelsKeepTheFinalToggle() {
        MySQLPrivilege tableOption = privilege(MySQLPrivilege.GRANT_PRIVILEGE);
        MySQLPrivilege columnOption = privilege(MySQLConstants.PRIVILEGE_GRANT_OPTION_NAME);
        for (boolean enable : List.of(true, false)) {
            var first = new MySQLCommandGrantPrivilege(user, enable, enable, schema, table, tableOption);
            var middle = new MySQLCommandGrantPrivilege(user, !enable, !enable, schema, table, List.of(a), columnOption);
            var last = new MySQLCommandGrantPrivilege(user, enable, enable, schema, table, tableOption);
            Assertions.assertEquals(List.of(first, middle, last), saved(first, middle, last));
        }
    }

    @Test
    public void grantOptionIsSharedEvenAcrossDisjointColumnSelections() {
        MySQLPrivilege option = privilege(MySQLPrivilege.GRANT_PRIVILEGE);
        MySQLPrivilege otherOption = privilege(MySQLConstants.PRIVILEGE_GRANT_OPTION_NAME);
        var first = new MySQLCommandGrantPrivilege(user, true, true, schema, table, List.of(a), option);
        var middle = new MySQLCommandGrantPrivilege(user, false, false, schema, table, List.of(b), otherOption);
        var last = new MySQLCommandGrantPrivilege(user, true, true, schema, table, List.of(a), option);
        Assertions.assertEquals(List.of(first, middle, last), saved(first, middle, last));
    }

    @Test
    public void disjointColumnsStillAllowCancellation() {
        var other = toggle(true, b);
        Assertions.assertEquals(List.of(other), saved(toggle(true, a), other, toggle(false, a)));
    }

    @Test
    public void tableRevokeBlocksColumnMerge() {
        var first = toggle(true, a);
        var revoke = new MySQLCommandGrantPrivilege(user, false, false, schema, table, select);
        var last = toggle(true, a);
        Assertions.assertEquals(List.of(first, revoke, last), saved(first, revoke, last));
    }

    @Test
    public void removingMixedGrantDoesNotRevokeTheSameColumnTwice() throws DBException {
        var row = new MySQLGrant(user, List.of(update, privilege("Insert"), privilege("References")), "tenant1", "orders", false, false);
        row.addColumnPrivilege(select, "a");
        row.addColumnPrivilege(select, "b");
        row.addColumnPrivilege(update, "b");
        Assertions.assertEquals(List.of(
            "REVOKE UPDATE, INSERT, REFERENCES ON `tenant1`.`orders` FROM `demo`@`%`",
            "REVOKE SELECT (a, b) ON `tenant1`.`orders` FROM `demo`@`%`"
        ), scripts(new MySQLCommandRevokeObjectGrants(user, row)));
    }

    @Test
    public void removingAllTablePrivilegesAlreadyCoversColumns() throws DBException {
        var row = new MySQLGrant(user, List.of(), "tenant1", "orders", true, false);
        row.addColumnPrivilege(update, "b");
        Assertions.assertEquals(List.of("REVOKE ALL PRIVILEGES ON `tenant1`.`orders` FROM `demo`@`%`"),
            scripts(new MySQLCommandRevokeObjectGrants(user, row)));
    }

    @Test
    public void uncheckingOnlyTheTablePrivilegeRestoresItsExplicitColumns() throws DBException {
        var row = new MySQLGrant(user, new ArrayList<>(), "tenant1", "orders", false, false);
        row.addColumnPrivilege(update, "b");
        row.addColumnPrivilege(select, "a");
        var other = new MySQLGrant(user, List.of(), "tenant2", "orders", false, false);
        other.addColumnPrivilege(update, "a");
        var command = new MySQLCommandGrantPrivilege(user, false, false, schema, table, update);
        command.preserveColumnPrivileges(List.of(row, other), update);
        row.removeColumnPrivilege(update, "b");
        Assertions.assertEquals(List.of(
            "REVOKE UPDATE ON tenant1.orders FROM `demo`@`%`",
            "GRANT UPDATE (b) ON tenant1.orders TO `demo`@`%`"
        ), scripts(command));
        command.addPrivilege(select);
        command.removePrivilege(update);
        Assertions.assertEquals(List.of("REVOKE SELECT ON tenant1.orders FROM `demo`@`%`"), scripts(command));
    }
}
