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
package org.jkiss.dbeaver.ext.mysql.model;

import org.jkiss.dbeaver.ext.mysql.MySQLConstants;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;

public class MySQLPrivilegeTest extends DBeaverUnitTest {

    @Test
    public void eventPrivilegeIsApplicableToDatabaseOnMariaDB() {
        MySQLPrivilege privilege = createPrivilege(mockDataSource(true), MySQLConstants.PRIVILEGE_EVENT_NAME, MySQLPrivilege.Kind.ADMIN);

        Assertions.assertTrue(privilege.isApplicableToDatabase());
    }

    @Test
    public void eventPrivilegeIsNotApplicableToDatabaseOnMySQL() {
        MySQLPrivilege privilege = createPrivilege(mockDataSource(false), MySQLConstants.PRIVILEGE_EVENT_NAME, MySQLPrivilege.Kind.ADMIN);

        Assertions.assertFalse(privilege.isApplicableToDatabase());
    }

    @Test
    public void otherAdminPrivilegesAreNotApplicableToDatabaseOnMariaDB() {
        MySQLPrivilege privilege = createPrivilege(mockDataSource(true), "Proxy", MySQLPrivilege.Kind.ADMIN);

        Assertions.assertFalse(privilege.isApplicableToDatabase());
    }

    @Test
    public void nonAdminPrivilegesAreApplicableToDatabase() {
        for (MySQLPrivilege.Kind kind : new MySQLPrivilege.Kind[]{
            MySQLPrivilege.Kind.DDL, MySQLPrivilege.Kind.OBJECTS, MySQLPrivilege.Kind.MISC
        }) {
            MySQLPrivilege privilege = createPrivilege(mockDataSource(false), "Select", kind);

            Assertions.assertTrue(privilege.isApplicableToDatabase(), kind.name());
        }
    }

    @Test
    public void adminPrivilegeWithoutDataSourceIsNotApplicableToDatabase() {
        MySQLPrivilege privilege = new MySQLPrivilege(null, "Proxy", "Server Admin", null, MySQLPrivilege.Kind.ADMIN);

        Assertions.assertFalse(privilege.isApplicableToDatabase());
    }

    @Test
    public void eventGrantIsKeptByDatabasePrivilegesEditorOnMariaDB() {
        MySQLPrivilege privilege = createPrivilege(mockDataSource(true), MySQLConstants.PRIVILEGE_EVENT_NAME, MySQLPrivilege.Kind.ADMIN);
        MySQLGrant grant = new MySQLGrant(Mockito.mock(MySQLUser.class), List.of(privilege), "db1", "*", false, false);

        Assertions.assertTrue(grant.hasNonAdminPrivileges());
    }

    @Test
    public void eventGrantIsNotKeptByDatabasePrivilegesEditorOnMySQL() {
        MySQLPrivilege privilege = createPrivilege(mockDataSource(false), MySQLConstants.PRIVILEGE_EVENT_NAME, MySQLPrivilege.Kind.ADMIN);
        MySQLGrant grant = new MySQLGrant(Mockito.mock(MySQLUser.class), List.of(privilege), "db1", "*", false, false);

        Assertions.assertFalse(grant.hasNonAdminPrivileges());
    }

    @Test
    public void dynamicPrivilegeWithoutCommentGetsDescription() {
        MySQLPrivilege privilege = new MySQLPrivilege(null, "BACKUP_ADMIN", "Server Admin", "", MySQLPrivilege.Kind.ADMIN);

        String description = privilege.getDescription();
        Assertions.assertNotNull(description);
        Assertions.assertFalse(description.isBlank());
    }

    @Test
    public void serverCommentIsKept() {
        MySQLPrivilege privilege = new MySQLPrivilege(null, "Select", "Tables", "To retrieve rows from table", MySQLPrivilege.Kind.OBJECTS);

        Assertions.assertEquals("To retrieve rows from table", privilege.getDescription());
    }

    @Test
    public void unknownPrivilegeWithoutCommentHasNoDescription() {
        Assertions.assertNull(MySQLPrivilege.getDefaultDescription("SOME_PLUGIN_PRIVILEGE"));
    }

    @Test
    public void descriptionsFollowServerCommentStyle() {
        // Server comments read "To retrieve rows from table", "To create new databases and tables", ...
        ResourceBundle bundle = ResourceBundle.getBundle(
            "org.jkiss.dbeaver.ext.mysql.model.MySQLPrivilegeDescriptions", Locale.ROOT, MySQLPrivilege.class.getClassLoader());
        Assertions.assertFalse(bundle.keySet().isEmpty());
        for (String key : bundle.keySet()) {
            Assertions.assertTrue(bundle.getString(key).startsWith("To "), key);
        }
    }

    private static MySQLPrivilege createPrivilege(MySQLDataSource dataSource, String name, MySQLPrivilege.Kind kind) {
        return new MySQLPrivilege(dataSource, name, "Server Admin", null, kind);
    }

    private static MySQLDataSource mockDataSource(boolean mariaDB) {
        MySQLDataSource dataSource = Mockito.mock(MySQLDataSource.class);
        Mockito.when(dataSource.isMariaDB()).thenReturn(mariaDB);
        return dataSource;
    }
}