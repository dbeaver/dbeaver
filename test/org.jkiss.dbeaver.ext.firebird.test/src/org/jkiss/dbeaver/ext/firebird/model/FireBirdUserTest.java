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
package org.jkiss.dbeaver.ext.firebird.model;

import org.jkiss.dbeaver.model.DBPScriptObject;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseNode;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.runtime.properties.ObjectPropertyDescriptor;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

public class FireBirdUserTest extends DBeaverUnitTest {

    private FireBirdDataSource dataSource;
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
        monitor = Mockito.mock(DBRProgressMonitor.class);
    }

    @Test
    public void commonPropertyLabelsUseSharedTranslations() throws Exception {
        Method nameGetter = FireBirdUser.class.getMethod("getName");
        Method descriptionGetter = FireBirdUser.class.getMethod("getDescription");
        ObjectPropertyDescriptor name = new ObjectPropertyDescriptor(
            null, null, nameGetter.getAnnotation(Property.class), nameGetter, "en", true);
        ObjectPropertyDescriptor description = new ObjectPropertyDescriptor(
            null, null, descriptionGetter.getAnnotation(Property.class), descriptionGetter, "en", true);
        Assertions.assertEquals("Name", name.getDisplayName());
        Assertions.assertEquals("Description", description.getDisplayName());
        name = new ObjectPropertyDescriptor(null, null, nameGetter.getAnnotation(Property.class), nameGetter, "de", true);
        description = new ObjectPropertyDescriptor(
            null, null, descriptionGetter.getAnnotation(Property.class), descriptionGetter, "de", true);
        Assertions.assertEquals("Name", name.getDisplayName());
        Assertions.assertEquals("Beschreibung", description.getDisplayName());
    }

    @Test
    public void generatesUserWithAllOptions() throws Exception {
        FireBirdUser user = Mockito.spy(new FireBirdUser(
            dataSource, "ALICE", "Alice", null, "O'Neil", false, true, "Srp", "Sales lead"));
        Map<String, String> tags = new LinkedHashMap<>();
        tags.put("DEPT", "sales");
        tags.put("LEVEL", "2");
        Mockito.doReturn(tags).when(user).getTags(monitor);

        Assertions.assertEquals(
            "-- The password can't be read from the database, replace <password> before running the script\n"
                + "CREATE USER ALICE PASSWORD <password>\n"
                + "    FIRSTNAME 'Alice'\n"
                + "    LASTNAME 'O''Neil'\n"
                + "    INACTIVE\n"
                + "    USING PLUGIN Srp\n"
                + "    TAGS (DEPT = 'sales', LEVEL = '2')\n"
                + "    GRANT ADMIN ROLE;\n\n"
                + "COMMENT ON USER ALICE USING PLUGIN Srp IS 'Sales lead';",
            user.getObjectDefinitionText(monitor, DBPScriptObject.EMPTY_OPTIONS));
        Assertions.assertEquals("DEPT=sales, LEVEL=2", user.getTagsText(monitor));
    }

    @Test
    public void generatesMinimalUser() throws Exception {
        FireBirdUser user = Mockito.spy(new FireBirdUser(dataSource, "BOB", null, null, null, true, false, null, null));
        Mockito.doReturn(Map.of()).when(user).getTags(monitor);

        Assertions.assertEquals(
            "-- The password can't be read from the database, replace <password> before running the script\n"
                + "CREATE USER BOB PASSWORD <password>;",
            user.getObjectDefinitionText(monitor, DBPScriptObject.EMPTY_OPTIONS));
    }

    @Test
    public void preservesValuelessTagsSeparatelyFromEmptyValues() throws Exception {
        FireBirdUser user = Mockito.spy(new FireBirdUser(dataSource, "ALICE", null, null, null, true, false, "Srp", null));
        JDBCSession session = Mockito.mock(JDBCSession.class);
        JDBCPreparedStatement statement = Mockito.mock(JDBCPreparedStatement.class);
        JDBCResultSet resultSet = Mockito.mock(JDBCResultSet.class);
        Mockito.when(session.prepareStatement(Mockito.anyString())).thenReturn(statement);
        Mockito.when(statement.executeQuery()).thenReturn(resultSet);
        Mockito.when(resultSet.next()).thenReturn(true, true, true, false);
        Mockito.when(resultSet.getString("SEC$KEY")).thenReturn("FLAG", "EMPTY", "QUOTED");
        Mockito.when(resultSet.getString("SEC$VALUE")).thenReturn(null, "", "O'Neil");
        Map<String, String> tags = user.readTags(session);
        Assertions.assertTrue(tags.containsKey("FLAG"));
        Assertions.assertNull(tags.get("FLAG"));
        Assertions.assertEquals("", tags.get("EMPTY"));
        Mockito.doReturn(tags).when(user).getTags(monitor);

        Assertions.assertEquals("FLAG, EMPTY=, QUOTED=O'Neil", user.getTagsText(monitor));
        Assertions.assertTrue(user.getObjectDefinitionText(monitor, DBPScriptObject.EMPTY_OPTIONS)
            .contains("TAGS (FLAG, EMPTY = '', QUOTED = 'O''Neil')"));
    }

    @Test
    public void preservesExplicitlyEmptyNamesAndDescription() throws Exception {
        FireBirdUser user = Mockito.spy(new FireBirdUser(dataSource, "ALICE", "", "", "", true, false, null, ""));
        Mockito.doReturn(Map.of()).when(user).getTags(monitor);

        Assertions.assertEquals(
            "-- The password can't be read from the database, replace <password> before running the script\n"
                + "CREATE USER ALICE PASSWORD <password>\n"
                + "    FIRSTNAME ''\n"
                + "    MIDDLENAME ''\n"
                + "    LASTNAME '';\n\n"
                + "COMMENT ON USER ALICE IS '';",
            user.getObjectDefinitionText(monitor, DBPScriptObject.EMPTY_OPTIONS));
    }

    @Test
    public void quotesCustomUserManagerPluginInBothStatements() throws Exception {
        Mockito.when(dataSource.getSQLDialect()).thenReturn(new FireBirdSQLDialect());
        FireBirdUser user = Mockito.spy(new FireBirdUser(
            dataSource, "ALICE", null, null, null, true, false, "Acme-UM", "Custom manager"));
        Mockito.doReturn(Map.of()).when(user).getTags(monitor);

        String ddl = user.getObjectDefinitionText(monitor, DBPScriptObject.EMPTY_OPTIONS);

        Assertions.assertTrue(ddl.contains("USING PLUGIN \"Acme-UM\";"), ddl);
        Assertions.assertTrue(ddl.contains("COMMENT ON USER ALICE USING PLUGIN \"Acme-UM\" IS 'Custom manager';"), ddl);
    }

    @Test
    public void readsUserFromResultSet() throws Exception {
        JDBCResultSet resultSet = Mockito.mock(JDBCResultSet.class);
        Mockito.when(resultSet.getString("SEC$USER_NAME")).thenReturn("ALICE   ");
        Mockito.when(resultSet.getString("SEC$FIRST_NAME")).thenReturn("Alice");
        Mockito.when(resultSet.getString("SEC$LAST_NAME")).thenReturn("O'Neil");
        Mockito.when(resultSet.getBoolean("SEC$ACTIVE")).thenReturn(true);
        Mockito.when(resultSet.getBoolean("SEC$ADMIN")).thenReturn(false);
        Mockito.when(resultSet.getString("SEC$PLUGIN")).thenReturn("Srp   ");
        Mockito.when(resultSet.getString("SEC$DESCRIPTION")).thenReturn("Sales lead");

        FireBirdUser user = new FireBirdUserCache().fetchObject(Mockito.mock(JDBCSession.class), dataSource, resultSet);

        Assertions.assertNotNull(user);
        Assertions.assertEquals("ALICE", user.getName());
        Assertions.assertEquals("Alice", user.getFirstName());
        Assertions.assertNull(user.getMiddleName());
        Assertions.assertEquals("O'Neil", user.getLastName());
        Assertions.assertTrue(user.isActive());
        Assertions.assertFalse(user.isAdmin());
        Assertions.assertEquals("Srp", user.getPlugin());
        Assertions.assertEquals("Sales lead", user.getDescription());
    }

    @Test
    public void navigatorDisplaysPluginWhileSimpleNameStaysUnqualified() {
        FireBirdUser user = new FireBirdUser(dataSource, "ALICE", null, null, null, true, false, "Srp", null);
        DBNDatabaseNode node = Mockito.mock(DBNDatabaseNode.class, Mockito.CALLS_REAL_METHODS);
        Mockito.when(node.getObject()).thenReturn(user);

        Assertions.assertEquals("ALICE (Srp)", node.getNodeDisplayName());
        Assertions.assertEquals("ALICE", node.getPlainNodeName(true, true));

        FireBirdUser otherPlugin = new FireBirdUser(dataSource, "ALICE", null, null, null, true, false, "Legacy_UserManager", null);
        Mockito.when(node.getObject()).thenReturn(otherPlugin);
        Assertions.assertEquals("ALICE (Legacy_UserManager)", node.getNodeDisplayName());
    }

    @Test
    public void uniqueNameIncludesPlugin() {
        Assertions.assertEquals("ALICE (Srp)",
            new FireBirdUser(dataSource, "ALICE", null, null, null, true, false, "Srp", null).getUniqueName());
        Assertions.assertEquals("ALICE (Legacy_UserManager)",
            new FireBirdUser(dataSource, "ALICE", null, null, null, true, false, "Legacy_UserManager", null).getUniqueName());
        Assertions.assertEquals("BOB",
            new FireBirdUser(dataSource, "BOB", null, null, null, true, false, null, null).getUniqueName());
    }
}
