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
package org.jkiss.dbeaver.model.sql;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryModelRecognizer;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryResultPseudoColumn;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryModel;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.stream.Collectors;

public class SQLDialectGlobalValuesTest extends DBeaverUnitTest {
    @Test
    void recognizesDb2ForIBMIGlobalValues() throws DBException {
        assertGlobalValues("db2_i", """
            SELECT current /* client */ client_programid, CLIENT PROGRAMID, CURRENT_SCHEMA,
                   current_user, SESSION_USER, SYSTEM_USER, CURRENT TIMESTAMP(0), LOCALTIMESTAMP(12)
            """, Map.of(
            "CURRENT CLIENT_PROGRAMID", DBPDataKind.STRING,
            "CLIENT PROGRAMID", DBPDataKind.STRING,
            "CURRENT_SCHEMA", DBPDataKind.STRING,
            "CURRENT_USER", DBPDataKind.STRING,
            "SESSION_USER", DBPDataKind.STRING,
            "SYSTEM_USER", DBPDataKind.STRING,
            "CURRENT TIMESTAMP", DBPDataKind.DATETIME,
            "LOCALTIMESTAMP", DBPDataKind.DATETIME
        ));
    }

    @Test
    void recognizesDb2ForZOSGlobalValues() throws DBException {
        assertGlobalValues("db2_zos", """
            SELECT CURRENT APPLICATION COMPATIBILITY, CURRENT APPLCOMPAT, CURRENT QUERY ACCELERATION,
                   CURRENT QUERY ACCELERATION WAITFORDATA, CURRENT MEMBER, CURRENT_LC_CTYPE,
                   SESSION TIME ZONE, session_user, CURRENT_TIMESTAMP(12), SYSDATE, SYSTIMESTAMP,
                   CURRENT TIMESTAMP WITH TIME ZONE, CURRENT_TIMESTAMP WITHOUT TIME ZONE
            """, Map.ofEntries(
            Map.entry("CURRENT APPLICATION COMPATIBILITY", DBPDataKind.STRING),
            Map.entry("CURRENT APPLCOMPAT", DBPDataKind.STRING),
            Map.entry("CURRENT QUERY ACCELERATION", DBPDataKind.STRING),
            Map.entry("CURRENT QUERY ACCELERATION WAITFORDATA", DBPDataKind.NUMERIC),
            Map.entry("CURRENT MEMBER", DBPDataKind.STRING),
            Map.entry("CURRENT_LC_CTYPE", DBPDataKind.STRING),
            Map.entry("SESSION TIME ZONE", DBPDataKind.STRING),
            Map.entry("SESSION_USER", DBPDataKind.STRING),
            Map.entry("CURRENT_TIMESTAMP", DBPDataKind.DATETIME),
            Map.entry("CURRENT TIMESTAMP WITH TIME ZONE", DBPDataKind.DATETIME),
            Map.entry("CURRENT_TIMESTAMP WITHOUT TIME ZONE", DBPDataKind.DATETIME),
            Map.entry("SYSDATE", DBPDataKind.DATETIME),
            Map.entry("SYSTIMESTAMP", DBPDataKind.DATETIME)
        ));
    }

    @Test
    void recognizesDerbyGlobalValues() throws DBException {
        assertGlobalValues("derby", """
            SELECT CURRENT DATE, current_date, CURRENT ISOLATION, CURRENT SCHEMA, CURRENT SQLID,
                   CURRENT_ROLE, SESSION_USER, current_user, CURRENT TIMESTAMP
            """, Map.of(
            "CURRENT DATE", DBPDataKind.DATETIME,
            "CURRENT_DATE", DBPDataKind.DATETIME,
            "CURRENT ISOLATION", DBPDataKind.STRING,
            "CURRENT SCHEMA", DBPDataKind.STRING,
            "CURRENT SQLID", DBPDataKind.STRING,
            "CURRENT_ROLE", DBPDataKind.STRING,
            "SESSION_USER", DBPDataKind.STRING,
            "CURRENT_USER", DBPDataKind.STRING,
            "CURRENT TIMESTAMP", DBPDataKind.DATETIME
        ));
    }

    @Test
    void normalizesOnlyUnquotedDerbyIdentifiersBeforeConnecting() throws DBException {
        SQLDialect dialect = createDialect("derby");
        Assertions.assertEquals("CURRENT_DATE", SQLUtils.identifierToCanonicalForm(dialect, "current_date", true, false));
        Assertions.assertEquals("MixedCase", SQLUtils.identifierToCanonicalForm(dialect, "\"MixedCase\"", true, false));
    }

    @Test
    void recognizesPostgreSQLCurrentCatalog() throws DBException {
        assertGlobalValues("postgresql", "SELECT CuRrEnT_CaTaLoG", Map.of("current_catalog", DBPDataKind.STRING));
    }

    @Test
    void keepsCatalogsSeparate() throws DBException {
        assertGlobalValues("db2_zos", "SELECT CURRENT_USER, SYSTEM_USER", Map.of());
        assertGlobalValues("derby", "SELECT CURRENT ROLE", Map.of());
    }

    @Test
    void recognizesAdditionalDb2ForLUWRegisters() throws DBException {
        assertGlobalValues("db2_luw", """
            SELECT CURRENT TENANT, current_tenant
            """, Map.of(
            "CURRENT TENANT", DBPDataKind.STRING,
            "CURRENT_TENANT", DBPDataKind.STRING
        ));
    }

    @Test
    void describesAllCatalogedValues() throws DBException {
        for (String dialectId : new String[] { "db2_luw", "db2_i", "db2_zos", "derby", "sqlserver" }) {
            SQLDialectFeatures.GlobalVariableInfo[] globals = createDialect(dialectId).getDialectFeatures().getGlobalVariables();
            Assertions.assertTrue(globals.length > 0, dialectId);
            for (SQLDialectFeatures.GlobalVariableInfo global : globals) {
                String description = global.description();
                Assertions.assertNotNull(description, () -> dialectId + ": " + global.name());
                Assertions.assertFalse(description.isBlank() || description.startsWith("NLS missing message:"),
                    () -> dialectId + ": " + global.name());
            }
        }
    }

    @Test
    void recognizesDb2ForZOSMaintainedTypesSpellings() throws DBException {
        assertGlobalValues("db2_zos", """
            SELECT CURRENT MAINTAINED TYPES, CURRENT MAINTAINED TABLE TYPES,
                   CURRENT MAINTAINED TYPES FOR OPTIMIZATION, CURRENT MAINTAINED TABLE TYPES FOR OPTIMIZATION
            """, Map.of(
            "CURRENT MAINTAINED TYPES", DBPDataKind.STRING,
            "CURRENT MAINTAINED TABLE TYPES", DBPDataKind.STRING,
            "CURRENT MAINTAINED TYPES FOR OPTIMIZATION", DBPDataKind.STRING,
            "CURRENT MAINTAINED TABLE TYPES FOR OPTIMIZATION", DBPDataKind.STRING
        ));
    }

    // FIXME: Disambiguate parse paths from valueExpression to qualifiedName before re-enabling this test.
    @Test
    @Disabled("A trailing dot can parse as a postfix member step, leaving its base eligible for special-register binding")
    void doesNotResolveDerbyCurrentDateInDottedReferences() throws DBException {
        for (String sql : new String[] { "SELECT CURRENT_DATE.col", "SELECT CURRENT_DATE." }) {
            SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(recognitionContext("derby"), sql);
            Assertions.assertNotNull(model, sql);
            Assertions.assertTrue(globalValues(model).isEmpty(), sql);
        }
    }

    @Test
    void validatesPrecisionWithoutDroppingTheNextExpression() throws DBException {
        for (String dialectId : new String[] { "db2_i", "db2_zos" }) {
            SQLQueryRecognitionContext context = recognitionContext(dialectId);
            SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(context,
                "SELECT CURRENT_TIMESTAMP(13), CURRENT TIMESTAMP(), CURRENT_DATE");

            Assertions.assertNotNull(model);
            Assertions.assertEquals(2, context.getProblems().size(), () -> context.getProblems().toString());
            Assertions.assertEquals(Map.of(
                "CURRENT_TIMESTAMP", DBPDataKind.DATETIME,
                "CURRENT TIMESTAMP", DBPDataKind.DATETIME,
                "CURRENT_DATE", DBPDataKind.DATETIME
            ), globalValues(model));
        }
    }

    private static void assertGlobalValues(
        @NotNull String dialectId,
        @NotNull String sql,
        @NotNull Map<String, DBPDataKind> expected
    ) throws DBException {
        SQLQueryRecognitionContext context = recognitionContext(dialectId);
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
        Assertions.assertNotNull(model);
        Assertions.assertTrue(context.getProblems().isEmpty(), () -> context.getProblems().toString());
        Assertions.assertEquals(expected, globalValues(model));
    }

    @NotNull
    private static Map<String, DBPDataKind> globalValues(@NotNull SQLQueryModel model) {
        return model.getAllSymbols().stream()
            .map(symbol -> symbol.getDefinition())
            .filter(SQLQueryResultPseudoColumn.class::isInstance)
            .map(SQLQueryResultPseudoColumn.class::cast)
            .collect(Collectors.toMap(global -> global.symbol.getName(), global -> global.type.getDataKind()));
    }

    @NotNull
    private static SQLQueryRecognitionContext recognitionContext(@NotNull String dialectId) throws DBException {
        SQLDialect dialect = createDialect(dialectId);
        SQLSyntaxManager syntaxManager = new SQLSyntaxManager();
        syntaxManager.init(dialect, DBWorkbench.getPlatform().getPreferenceStore());
        return new SQLQueryRecognitionContext(new VoidProgressMonitor(), null, false, false, syntaxManager, dialect);
    }

    @NotNull
    private static SQLDialect createDialect(@NotNull String dialectId) throws DBException {
        SQLDialectMetadata metadata = DBWorkbench.getPlatform().getSQLDialectRegistry().getDialect(dialectId);
        Assertions.assertNotNull(metadata, dialectId);
        return metadata.createInstance();
    }
}
