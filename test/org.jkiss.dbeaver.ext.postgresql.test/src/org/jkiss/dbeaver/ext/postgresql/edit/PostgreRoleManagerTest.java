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
package org.jkiss.dbeaver.ext.postgresql.edit;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.postgresql.model.PostgreDataSource;
import org.jkiss.dbeaver.ext.postgresql.model.PostgreDatabase;
import org.jkiss.dbeaver.ext.postgresql.model.PostgreExecutionContext;
import org.jkiss.dbeaver.ext.postgresql.model.PostgreRole;
import org.jkiss.dbeaver.model.edit.DBECommand;
import org.jkiss.dbeaver.model.edit.DBEPersistAction;
import org.jkiss.dbeaver.model.exec.DBExecUtils;
import org.jkiss.dbeaver.model.impl.edit.TestCommandContext;
import org.jkiss.dbeaver.model.preferences.DBPPropertyDescriptor;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.runtime.properties.PropertySourceEditable;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class PostgreRoleManagerTest extends DBeaverUnitTest {

    private PostgreDataSource testDataSource;
    private PostgreDatabase testDatabase;
    private PostgreExecutionContext executionContext;

    @BeforeEach
    public void setUp() throws Exception {
        testDataSource = new PostgreDataSource(configureTestContainer("postgresql"), "PG Test", "postgres") {
            @Override
            public boolean isServerVersionAtLeast(int major, int minor) {
                // Comments on roles need a known server version
                return true;
            }
        };
        PostgreRole owner = new PostgreRole(null, "tester", "test", true);
        testDatabase = testDataSource.createDatabaseImpl(monitor, "testdb", owner, null, null, null);
        executionContext = new PostgreExecutionContext(testDatabase, "Test");
    }

    @Test
    public void passwordChangeDoesNotRepeatRoleAttributes() throws DBException {
        String script = generateChangeScript(Map.of("password", "new'secret", "confirmPassword", "new'secret"));

        Assertions.assertEquals("ALTER ROLE alice PASSWORD 'new''secret';", script.strip());
    }

    @Test
    public void passwordAndCommentChangeDoesNotRepeatRoleAttributes() throws DBException {
        String script = generateChangeScript(Map.of("password", "secret", "confirmPassword", "secret", "description", "Alice"));

        Assertions.assertTrue(script.contains("ALTER ROLE alice PASSWORD 'secret'"), script);
        Assertions.assertTrue(script.contains("COMMENT ON ROLE alice IS 'Alice'"), script);
        Assertions.assertFalse(script.contains("LOGIN"), script);
    }

    @Test
    public void passwordChangeNeedsMatchingConfirmation() {
        Assertions.assertThrows(DBException.class,
            () -> generateChangeScript(Map.of("password", "secret", "confirmPassword", "secret2")));
        Assertions.assertThrows(DBException.class,
            () -> generateChangeScript(Map.of("password", "secret")));
    }

    @Test
    public void emptyPasswordKeepsCurrentPassword() throws DBException {
        String script = generateChangeScript(Map.of("password", ""));

        Assertions.assertFalse(script.contains("ALTER ROLE"), script);
        Assertions.assertFalse(script.contains("PASSWORD"), script);
    }

    @Test
    public void attributeChangeRepeatsRoleAttributesWithPassword() throws DBException {
        String script = generateChangeScript(Map.of("canLogin", false, "password", "secret", "confirmPassword", "secret"));

        Assertions.assertTrue(script.contains("ALTER ROLE alice"), script);
        Assertions.assertTrue(script.contains(" NOLOGIN"), script);
        Assertions.assertTrue(script.contains(" PASSWORD 'secret'"), script);
    }

    @Test
    public void attributeChangeWithoutPasswordDoesNotSetPassword() throws DBException {
        String script = generateChangeScript(Map.of("canLogin", false));

        Assertions.assertTrue(script.contains(" NOLOGIN"), script);
        Assertions.assertFalse(script.contains("PASSWORD"), script);
    }

    /**
     * Edits the properties of an existing login role as the role editor does, validates the changes
     * and returns the script to save them
     */
    @NotNull
    private String generateChangeScript(@NotNull Map<String, Object> changes) throws DBException {
        PostgreRole role = new PostgreRole(testDatabase, "alice", null, true);
        role.setPersisted(true);

        TestCommandContext commandContext = new TestCommandContext(executionContext, false);
        PropertySourceEditable pse = new PropertySourceEditable(commandContext, role, role);
        pse.collectProperties();
        for (Map.Entry<String, Object> change : changes.entrySet()) {
            setProperty(pse, change.getKey(), change.getValue());
        }

        // Saving validates the commands before running them
        for (DBECommand<?> command : commandContext.getFinalCommands()) {
            command.validateCommand(monitor, new HashMap<>());
        }
        List<DBEPersistAction> actions = DBExecUtils.getActionsListFromCommandContext(
            monitor, commandContext, executionContext, Collections.emptyMap(), null);
        return SQLUtils.generateScript(testDataSource, actions.toArray(new DBEPersistAction[0]), false);
    }

    private void setProperty(@NotNull PropertySourceEditable pse, @NotNull String id, @Nullable Object value) {
        DBPPropertyDescriptor property = pse.getProperty(id);
        Assertions.assertNotNull(property, "No property " + id);
        Assertions.assertTrue(property.isEditable(pse.getEditableValue()), "Property is not editable: " + id);
        pse.setPropertyValue(monitor, id, value);
    }
}
