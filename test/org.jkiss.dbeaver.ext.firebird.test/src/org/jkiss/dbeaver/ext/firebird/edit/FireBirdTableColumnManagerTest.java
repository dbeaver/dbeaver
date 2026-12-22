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
import org.jkiss.dbeaver.ext.firebird.model.FireBirdColumnDomain;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdConstants;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdDataSource;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdDataType;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdFieldType;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdSQLDialect;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdTable;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdTableColumn;
import org.jkiss.dbeaver.ext.generic.model.GenericTableColumn;
import org.jkiss.dbeaver.model.DBConstants;
import org.jkiss.dbeaver.model.edit.DBEPersistAction;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.impl.edit.DBECommandAbstract;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class FireBirdTableColumnManagerTest extends DBeaverUnitTest {

    private static final String DOMAIN_NAME = "DOM_UUID";
    private static final String IMPLICIT_DOMAIN_NAME = "RDB$100";

    private FireBirdDataSource dataSource;
    private FireBirdTable table;
    private DBRProgressMonitor progressMonitor;

    @BeforeEach
    public void setUp() {
        dataSource = Mockito.mock(FireBirdDataSource.class);
        FireBirdSQLDialect dialect = Mockito.mock(FireBirdSQLDialect.class);
        Mockito.when(dialect.getQuotedIdentifier(Mockito.anyString(), Mockito.anyBoolean(), Mockito.anyBoolean()))
            .thenAnswer(invocation -> invocation.getArgument(0));
        Mockito.when(dialect.getColumnTypeModifiers(Mockito.any(), Mockito.any(), Mockito.anyString(), Mockito.any()))
            .thenCallRealMethod();
        Mockito.when(dataSource.getSQLDialect()).thenReturn(dialect);
        FireBirdDataType charType = new FireBirdDataType(dataSource, FireBirdFieldType.CHAR);
        Mockito.when(dataSource.getLocalDataType(DOMAIN_NAME)).thenReturn(domainType(DOMAIN_NAME));
        Mockito.when(dataSource.getLocalDataType(IMPLICIT_DOMAIN_NAME)).thenReturn(domainType(IMPLICIT_DOMAIN_NAME));
        Mockito.when(dataSource.getLocalDataType(charType.getTypeName())).thenReturn(charType);

        table = Mockito.mock(FireBirdTable.class);
        Mockito.when(table.getDataSource()).thenReturn(dataSource);
        Mockito.when(table.getFullyQualifiedName(Mockito.any())).thenReturn("TEST_TABLE");
        progressMonitor = Mockito.mock(DBRProgressMonitor.class);
    }

    @Test
    public void columnDeclarationUsesUserDomainInsteadOfUnderlyingType() throws DBException {
        FireBirdTableColumn column = loadColumn(DOMAIN_NAME);

        Assertions.assertEquals(DOMAIN_NAME, column.getDomainName());
        Assertions.assertEquals("TEST_NAME DOM_UUID NOT NULL", getDeclaration(column));
    }

    @Test
    public void columnDeclarationKeepsCollationDeclaredOnColumn() throws DBException {
        Mockito.when(table.getColumnDomain(Mockito.any(), Mockito.any()))
            .thenReturn(new FireBirdColumnDomain(DOMAIN_NAME, "UNICODE_CI"));
        FireBirdTableColumn column = loadColumn(DOMAIN_NAME);

        Assertions.assertEquals("UNICODE_CI", column.getCollation());
        Assertions.assertEquals("TEST_NAME DOM_UUID NOT NULL COLLATE UNICODE_CI", getDeclaration(column));
        // The collation declared on the column belongs to the previous domain
        column.setTypeName(DOMAIN_NAME);
        Assertions.assertEquals("TEST_NAME DOM_UUID NOT NULL", getDeclaration(column));
    }

    @Test
    public void undoingTypeChangeRestoresDomainAndCollation() throws DBException {
        Mockito.when(table.getColumnDomain(Mockito.any(), Mockito.any()))
            .thenReturn(new FireBirdColumnDomain(DOMAIN_NAME, "UNICODE_CI"));
        FireBirdTableColumn column = loadColumn(DOMAIN_NAME);
        // JDBC reports the underlying type of the domain
        String loadedTypeName = column.getTypeName();

        column.setTypeName("VARCHAR");
        column.setTypeName(loadedTypeName);

        Assertions.assertEquals(DOMAIN_NAME, column.getDomainName());
        Assertions.assertEquals("TEST_NAME DOM_UUID NOT NULL COLLATE UNICODE_CI", getDeclaration(column));
    }

    @Test
    public void columnDeclarationKeepsCollationDifferingFromDomainOnlyInCase() throws DBException {
        FireBirdDataType domain = registerDomain(charDomain("DOM_CODE", 16, "UTF8"));
        domain.setCollationName("CASE_COLL");
        Mockito.when(table.getColumnDomain(Mockito.any(), Mockito.any()))
            .thenReturn(new FireBirdColumnDomain("DOM_CODE", "case_coll"));
        FireBirdTableColumn column = loadColumn("DOM_CODE");

        // Quoted collation names are case-sensitive
        Assertions.assertEquals("TEST_NAME DOM_CODE NOT NULL COLLATE case_coll", getDeclaration(column));
    }

    @Test
    public void columnDeclarationOmitsCollationEqualToDomain() throws DBException {
        FireBirdDataType domain = registerDomain(charDomain("DOM_CODE", 16, "UTF8"));
        domain.setCollationName("UNICODE_CI");
        Mockito.when(table.getColumnDomain(Mockito.any(), Mockito.any()))
            .thenReturn(new FireBirdColumnDomain("DOM_CODE", "UNICODE_CI"));
        FireBirdTableColumn column = loadColumn("DOM_CODE");

        Assertions.assertEquals("TEST_NAME DOM_CODE NOT NULL", getDeclaration(column));
    }

    @Test
    public void columnDeclarationUsesUnderlyingTypeForImplicitDomain() throws DBException {
        FireBirdTableColumn column = loadColumn(IMPLICIT_DOMAIN_NAME);

        Assertions.assertNull(column.getDomainName());
        String declaration = getDeclaration(column);
        Assertions.assertTrue(declaration.startsWith("TEST_NAME CHAR"), declaration);
        Assertions.assertFalse(declaration.contains(IMPLICIT_DOMAIN_NAME), declaration);
    }

    @ParameterizedTest
    @ValueSource(strings = {"MON$NAME", "SEC$NAME"})
    public void columnDeclarationUsesUnderlyingTypeForFlaggedSystemDomain(@NotNull String domainName) throws DBException {
        FireBirdDataType domain = registerDomain(domainType(domainName));
        domain.setSystemDomain(true);
        FireBirdTableColumn column = loadColumn(domainName);

        Assertions.assertNull(column.getDomainName());
        Assertions.assertEquals("TEST_NAME CHAR(16) CHARACTER SET OCTETS NOT NULL", getDeclaration(column));
    }

    @ParameterizedTest
    @ValueSource(strings = {"MON$NAME", "SEC$NAME"})
    public void selectingFlaggedSystemDomainUsesUnderlyingType(@NotNull String domainName) throws DBException {
        FireBirdDataType domain = registerDomain(domainType(domainName));
        domain.setSystemDomain(true);
        FireBirdTableColumn column = newColumn(domain);
        column.setMaxLength(16);

        Assertions.assertNull(column.getDomainName());
        Assertions.assertEquals("TEST_NAME CHAR(16) CHARACTER SET OCTETS", getCreateDeclaration(column, Map.of()));

        column = loadColumn(DOMAIN_NAME);
        column.setTypeName(domainName);
        Assertions.assertNull(column.getDomainName());
        Assertions.assertEquals(
            List.of("ALTER TABLE TEST_TABLE ALTER COLUMN TEST_NAME TYPE CHAR(16)"),
            getModifyScripts(column, Map.of(DBConstants.PROP_ID_TYPE_NAME, domainName)));
    }

    @Test
    public void columnDeclarationKeepsUserDomainContainingDollarSign() throws DBException {
        registerDomain(domainType("DOM$USD"));

        Assertions.assertEquals("TEST_NAME DOM$USD NOT NULL", getDeclaration(loadColumn("DOM$USD")));
    }

    @Test
    public void flattenedSystemDomainKeepsCharsetAndCollation() throws DBException {
        FireBirdDataType domain = registerDomain(charDomain("MON$NAME", 16, "UTF8"));
        domain.setSystemDomain(true);
        domain.setCollationName("UNICODE_CI");

        Assertions.assertEquals(
            "TEST_NAME CHAR(16) CHARACTER SET UTF8 NOT NULL COLLATE UNICODE_CI", getDeclaration(loadColumn("MON$NAME")));

        Mockito.when(table.getColumnDomain(Mockito.any(), Mockito.any()))
            .thenReturn(new FireBirdColumnDomain("MON$NAME", "UNICODE_CI_AI"));
        Assertions.assertEquals(
            "TEST_NAME CHAR(16) CHARACTER SET UTF8 NOT NULL COLLATE UNICODE_CI_AI", getDeclaration(loadColumn("MON$NAME")));
    }

    @Test
    public void flattenedSystemBlobDomainKeepsSubtypeCharsetAndCollation() throws DBException {
        FireBirdDataType domain = new FireBirdDataType(
            dataSource, FireBirdFieldType.BLOB, FireBirdConstants.BLOB_SUB_TYPE_TEXT, "SEC$MEMO", null, 0, 0);
        domain.setSystemDomain(true);
        domain.setCharsetName("UTF8");
        domain.setCollationName("UNICODE_CI");
        registerDomain(domain);

        Assertions.assertEquals(
            "TEST_NAME BLOB SUB_TYPE 1 CHARACTER SET UTF8 COLLATE UNICODE_CI", getCreateDeclaration(newColumn(domain), Map.of()));

        FireBirdTableColumn column = loadColumn(DOMAIN_NAME);
        column.setTypeName("SEC$MEMO");
        Assertions.assertEquals(
            List.of("ALTER TABLE TEST_TABLE ALTER COLUMN TEST_NAME TYPE BLOB SUB_TYPE 1"),
            getModifyScripts(column, Map.of(DBConstants.PROP_ID_TYPE_NAME, "SEC$MEMO")));
    }

    @Test
    public void changingTypeNameUpdatesDomain() throws DBException {
        FireBirdTableColumn column = loadColumn(DOMAIN_NAME);

        column.setTypeName(FireBirdFieldType.VARCHAR.getName());
        Assertions.assertNull(column.getDomainName());

        column.setTypeName(DOMAIN_NAME);
        Assertions.assertEquals(DOMAIN_NAME, column.getDomainName());
    }

    @Test
    public void changingDataTypeUpdatesDomain() throws DBException {
        FireBirdTableColumn column = loadColumn(DOMAIN_NAME);

        column.setDataType(new FireBirdDataType(dataSource, FireBirdFieldType.CHAR));
        Assertions.assertNull(column.getDomainName());

        column.setDataType(domainType(DOMAIN_NAME));
        Assertions.assertEquals(DOMAIN_NAME, column.getDomainName());
    }

    @Test
    public void alterTypeKeepsDomainWithoutSizeChange() throws DBException {
        FireBirdTableColumn column = loadColumn(DOMAIN_NAME);

        Assertions.assertEquals(
            List.of("ALTER TABLE TEST_TABLE ALTER COLUMN TEST_NAME TYPE DOM_UUID"),
            getModifyScripts(column, Map.of(DBConstants.PROP_ID_TYPE_NAME, DOMAIN_NAME)));
    }

    @Test
    public void alterSizeOfDomainColumnUsesUnderlyingType() throws DBException {
        FireBirdTableColumn column = loadColumn(DOMAIN_NAME);
        column.setMaxLength(20);

        Assertions.assertEquals(
            List.of("ALTER TABLE TEST_TABLE ALTER COLUMN TEST_NAME TYPE CHAR(20)"),
            getModifyScripts(column, Map.of("maxLength", 20L)));
    }

    @Test
    public void alterSizeAfterSwitchingToDomainSwitchesDomainFirst() throws DBException {
        FireBirdTableColumn column = loadColumn(IMPLICIT_DOMAIN_NAME);
        // The type name is the domain name now, which must not get a size modifier.
        // Switching to the domain first takes over its character set and collation, the resize keeps them.
        column.setTypeName(DOMAIN_NAME);
        column.setMaxLength(20);

        Assertions.assertEquals(
            List.of(
                "ALTER TABLE TEST_TABLE ALTER COLUMN TEST_NAME TYPE DOM_UUID",
                "ALTER TABLE TEST_TABLE ALTER COLUMN TEST_NAME TYPE CHAR(20)"),
            getModifyScripts(column, Map.of(DBConstants.PROP_ID_TYPE_NAME, DOMAIN_NAME, "maxLength", 20L)));
    }

    @Test
    public void alterSizeAfterSwitchingToShorterDomainWithOtherCollationIsRejected() throws DBException {
        FireBirdDataType domain = registerDomain(charDomain("DOM_CODE", 16, "OCTETS"));
        domain.setCollationName("CUSTOM_COLLATION");
        FireBirdTableColumn column = loadColumn(IMPLICIT_DOMAIN_NAME, 100);
        column.setTypeName("DOM_CODE");
        column.setMaxLength(200);

        // Firebird can't shorten the column to the domain, and nothing else would take over the collation
        DBException error = Assertions.assertThrows(DBException.class, () -> getModifyScripts(
            column, Map.of(DBConstants.PROP_ID_TYPE_NAME, "DOM_CODE", DBConstants.PROP_ID_MAX_LENGTH, 200L)));
        Assertions.assertTrue(error.getMessage().contains("between 100 and 200 characters"), error.getMessage());
    }

    @Test
    public void alterSizeAfterSwitchingToShorterDomainWithSameCollationOnlyResizes() throws DBException {
        registerDomain(charDomain("DOM_CODE", 16, "OCTETS"));
        FireBirdTableColumn column = loadColumn(IMPLICIT_DOMAIN_NAME, 100);
        column.setTypeName("DOM_CODE");
        column.setMaxLength(200);

        // The resize keeps the column's character set and collation, which are those of the domain
        Assertions.assertEquals(
            List.of("ALTER TABLE TEST_TABLE ALTER COLUMN TEST_NAME TYPE CHAR(200)"),
            getModifyScripts(column, Map.of(DBConstants.PROP_ID_TYPE_NAME, "DOM_CODE", DBConstants.PROP_ID_MAX_LENGTH, 200L)));
    }

    @Test
    public void alterSizeAfterSwitchingToWiderDomainWithSameCollationOnlyResizes() throws DBException {
        registerDomain(charDomain("DOM_TEXT", 100, "OCTETS"));
        FireBirdTableColumn column = loadColumn(IMPLICIT_DOMAIN_NAME, 10);
        column.setTypeName("DOM_TEXT");
        column.setMaxLength(20);

        // Switching to the domain first would grow the column to 100, and Firebird can't shorten it to 20 then
        Assertions.assertEquals(
            List.of("ALTER TABLE TEST_TABLE ALTER COLUMN TEST_NAME TYPE CHAR(20)"),
            getModifyScripts(column, Map.of(DBConstants.PROP_ID_TYPE_NAME, "DOM_TEXT", DBConstants.PROP_ID_MAX_LENGTH, 20L)));
    }

    @Test
    public void alterSizeAfterSwitchingToWiderDomainWithOtherCollationIsRejected() throws DBException {
        FireBirdDataType domain = registerDomain(charDomain("DOM_TEXT", 100, "OCTETS"));
        domain.setCollationName("CUSTOM_COLLATION");
        FireBirdTableColumn column = loadColumn(IMPLICIT_DOMAIN_NAME, 10);
        column.setTypeName("DOM_TEXT");
        column.setMaxLength(20);

        DBException error = Assertions.assertThrows(DBException.class, () -> getModifyScripts(
            column, Map.of(DBConstants.PROP_ID_TYPE_NAME, "DOM_TEXT", DBConstants.PROP_ID_MAX_LENGTH, 20L)));
        Assertions.assertTrue(error.getMessage().contains("between 10 and 20 characters"), error.getMessage());
    }

    @Test
    public void alterLengthOfNumericDomainColumnChangesPrecision() throws DBException {
        registerDomain(numericDomain("DOM_MONEY", FireBirdFieldType.BIGINT.getTypeID(), 18, 2));
        FireBirdTableColumn column = loadColumn(IMPLICIT_DOMAIN_NAME);
        column.setTypeName("DOM_MONEY");
        column.setMaxLength(20);

        // The length field of NUMERIC is its precision
        Assertions.assertEquals(
            List.of("ALTER TABLE TEST_TABLE ALTER COLUMN TEST_NAME TYPE NUMERIC(20,2)"),
            getModifyScripts(column, Map.of(DBConstants.PROP_ID_TYPE_NAME, "DOM_MONEY", DBConstants.PROP_ID_MAX_LENGTH, 20L)));
    }

    @Test
    public void alterSizeKeepsSizeEqualToDomain() throws DBException {
        FireBirdTableColumn column = loadColumn(DOMAIN_NAME);

        // The domain has length 16 as well, but the size must not be dropped once the domain is no longer used
        Assertions.assertEquals(
            List.of("ALTER TABLE TEST_TABLE ALTER COLUMN TEST_NAME TYPE CHAR(16)"),
            getModifyScripts(column, Map.of("maxLength", 16L)));
    }

    @Test
    public void newDomainColumnWithoutSizeChangeUsesDomain() {
        FireBirdTableColumn column = newColumn(DOMAIN_NAME);

        Assertions.assertEquals("TEST_NAME DOM_UUID", getCreateDeclaration(column, Map.of(DBConstants.PROP_ID_TYPE_NAME, DOMAIN_NAME)));
    }

    @Test
    public void newDomainColumnWithSizeChangeUsesUnderlyingTypeAndCharset() {
        FireBirdTableColumn column = newColumn(DOMAIN_NAME);
        column.setMaxLength(20);

        Assertions.assertEquals(
            "TEST_NAME CHAR(20) CHARACTER SET OCTETS",
            getCreateDeclaration(column, Map.of(DBConstants.PROP_ID_TYPE_NAME, DOMAIN_NAME, DBConstants.PROP_ID_MAX_LENGTH, 20L)));
    }

    @Test
    public void newDomainColumnWithSizeChangeAppendsCollationLast() {
        FireBirdDataType domain = domainType(DOMAIN_NAME);
        domain.setCollationName("UNICODE_CI");
        FireBirdTableColumn column = newColumn(DOMAIN_NAME);
        column.setDataType(domain);
        column.setMaxLength(20);
        column.setDefaultValue("'x'");
        column.setRequired(true);

        // Firebird accepts COLLATE only at the end of the column definition
        Assertions.assertEquals(
            "TEST_NAME CHAR(20) CHARACTER SET OCTETS DEFAULT 'x' NOT NULL COLLATE UNICODE_CI",
            getCreateDeclaration(column, Map.of(DBConstants.PROP_ID_TYPE_NAME, DOMAIN_NAME, DBConstants.PROP_ID_MAX_LENGTH, 20L)));
        // Without a size change the domain brings its own collation
        Assertions.assertEquals(
            "TEST_NAME DOM_UUID DEFAULT 'x' NOT NULL",
            getCreateDeclaration(column, Map.of(DBConstants.PROP_ID_TYPE_NAME, DOMAIN_NAME)));
    }

    @Test
    public void newNumericDomainColumnTakesUneditedSizesFromDomain() {
        FireBirdDataType domain = registerDomain(numericDomain("DOM_MONEY", FireBirdFieldType.BIGINT.getTypeID(), 18, 2));
        FireBirdTableColumn column = newColumn(domain);
        // The new column still has the sizes of its previous type
        column.setMaxLength(100);
        column.setPrecision(10);
        column.setScale(3);

        Assertions.assertEquals("TEST_NAME NUMERIC(18,3)", getCreateDeclaration(column, Map.of("scale", 3)));
        column.setPrecision(12);
        Assertions.assertEquals("TEST_NAME NUMERIC(12,2)", getCreateDeclaration(column, Map.of("precision", 12)));
    }

    @Test
    public void newSmallNumericDomainColumnKeepsNumericType() {
        // NUMERIC(4,2) is stored as SMALLINT (type 7, subtype 1)
        FireBirdDataType domain = registerDomain(numericDomain("DOM_RATE", FireBirdFieldType.SMALLINT.getTypeID(), 4, 2));
        FireBirdTableColumn column = newColumn(domain);
        column.setPrecision(6);

        Assertions.assertEquals("TEST_NAME NUMERIC(6,2)", getCreateDeclaration(column, Map.of("precision", 6)));
    }

    @Test
    public void textBlobDomainColumnKeepsDomainOnLengthEdit() throws DBException {
        FireBirdDataType memo = new FireBirdDataType(dataSource, FireBirdFieldType.BLOB, 1, "DOM_MEMO", null, 0, 0);
        memo.setFieldLength(8);
        memo.setCharsetName("UTF8");
        FireBirdDataType domain = registerDomain(memo);
        FireBirdTableColumn column = newColumn(domain);
        column.setMaxLength(20);

        // A size has no meaning for BLOB, and a bare BLOB would lose SUB_TYPE TEXT and the character set
        Assertions.assertEquals("TEST_NAME DOM_MEMO", getCreateDeclaration(column, Map.of(DBConstants.PROP_ID_MAX_LENGTH, 20L)));
        FireBirdTableColumn loaded = loadColumn(DOMAIN_NAME);
        loaded.setTypeName("DOM_MEMO");
        loaded.setMaxLength(20);
        Assertions.assertEquals(
            List.of("ALTER TABLE TEST_TABLE ALTER COLUMN TEST_NAME TYPE DOM_MEMO"),
            getModifyScripts(loaded, Map.of(DBConstants.PROP_ID_TYPE_NAME, "DOM_MEMO", DBConstants.PROP_ID_MAX_LENGTH, 20L)));
    }

    @Test
    public void alterAfterSwitchingToNumericDomainTakesUneditedSizesFromDomain() throws DBException {
        registerDomain(numericDomain("DOM_MONEY", FireBirdFieldType.BIGINT.getTypeID(), 18, 2));
        FireBirdTableColumn column = loadColumn(IMPLICIT_DOMAIN_NAME);
        column.setTypeName("DOM_MONEY");
        column.setScale(3);

        Assertions.assertEquals(
            List.of("ALTER TABLE TEST_TABLE ALTER COLUMN TEST_NAME TYPE NUMERIC(18,3)"),
            getModifyScripts(column, Map.of(DBConstants.PROP_ID_TYPE_NAME, "DOM_MONEY", "scale", 3)));
    }

    @NotNull
    private FireBirdDataType numericDomain(@NotNull String name, int storageType, int precision, int scale) {
        // Subtype 1 is NUMERIC; Firebird stores the scale as a negative number
        FireBirdFieldType fieldType = FireBirdFieldType.getById(storageType, 1);
        FireBirdDataType domain = new FireBirdDataType(dataSource, fieldType, 1, name, null, precision, scale);
        domain.setFieldLength(8);
        return domain;
    }

    @NotNull
    private FireBirdDataType registerDomain(@NotNull FireBirdDataType domain) {
        Mockito.when(dataSource.getLocalDataType(domain.getName())).thenReturn(domain);
        return domain;
    }

    @NotNull
    private FireBirdTableColumn newColumn(@NotNull FireBirdDataType domain) {
        FireBirdTableColumn column = new FireBirdTableColumn(table);
        column.setName("TEST_NAME");
        column.setDataType(domain);
        return column;
    }

    @NotNull
    private List<String> getModifyScripts(@NotNull FireBirdTableColumn column, @NotNull Map<String, Object> properties)
        throws DBException {
        return new TestColumnManager().getModifyActions(progressMonitor, column, properties).stream()
            .map(DBEPersistAction::getScript)
            .toList();
    }

    @NotNull
    private FireBirdTableColumn loadColumn(@NotNull String fieldSource) throws DBException {
        return loadColumn(fieldSource, 16);
    }

    @NotNull
    private FireBirdTableColumn loadColumn(@NotNull String fieldSource, long length) throws DBException {
        Mockito.when(table.getColumnDomainType(Mockito.any(), Mockito.any())).thenReturn(fieldSource);
        return new FireBirdTableColumn(
            progressMonitor, null, table, "TEST_NAME", FireBirdFieldType.CHAR.getName(), Types.CHAR, Types.CHAR,
            1, length, length, null, null, 10, true, null, null, false, false);
    }

    @NotNull
    private FireBirdDataType charDomain(@NotNull String name, int length, @NotNull String charset) {
        FireBirdDataType domain = new FireBirdDataType(dataSource, FireBirdFieldType.CHAR, 0, name, null, 0, 0);
        domain.setFieldLength(length);
        domain.setCharLength(length);
        domain.setCharsetName(charset);
        return domain;
    }

    @NotNull
    private FireBirdTableColumn newColumn(@NotNull String domainName) {
        FireBirdTableColumn column = new FireBirdTableColumn(table);
        column.setName("TEST_NAME");
        column.setDataType(domainType(domainName));
        column.setMaxLength(16);
        return column;
    }

    @NotNull
    private FireBirdDataType domainType(@NotNull String name) {
        FireBirdDataType domain = new FireBirdDataType(dataSource, FireBirdFieldType.CHAR, 0, name, null, 0, 0);
        domain.setFieldLength(16);
        domain.setCharLength(16);
        domain.setCharsetName("OCTETS");
        return domain;
    }

    @NotNull
    private String getCreateDeclaration(@NotNull FireBirdTableColumn column, @NotNull Map<String, Object> properties) {
        return new TestColumnManager().getCreateDeclaration(progressMonitor, column, properties);
    }

    @NotNull
    @SuppressWarnings("unchecked")
    private String getDeclaration(@NotNull FireBirdTableColumn column) {
        DBECommandAbstract<GenericTableColumn> command = Mockito.mock(DBECommandAbstract.class);
        Mockito.when(command.getObject()).thenReturn(column);
        return new TestColumnManager().getDeclaration(progressMonitor, column, command);
    }

    /**
     * Exposes the protected column declaration builder of the manager.
     */
    private static class TestColumnManager extends FireBirdTableColumnManager {
        @NotNull
        String getDeclaration(
            @NotNull DBRProgressMonitor monitor,
            @NotNull FireBirdTableColumn column,
            @NotNull DBECommandAbstract<GenericTableColumn> command
        ) {
            return getNestedDeclaration(monitor, column.getTable(), command, Map.of()).toString();
        }

        @NotNull
        String getCreateDeclaration(
            @NotNull DBRProgressMonitor monitor,
            @NotNull FireBirdTableColumn column,
            @NotNull Map<String, Object> properties
        ) {
            ObjectCreateCommand command = makeCreateCommand(column, Map.of());
            command.getProperties().putAll(properties);
            return getNestedDeclaration(monitor, column.getTable(), command, Map.of()).toString();
        }

        @NotNull
        List<DBEPersistAction> getModifyActions(
            @NotNull DBRProgressMonitor monitor,
            @NotNull FireBirdTableColumn column,
            @NotNull Map<String, Object> properties
        ) throws DBException {
            ObjectChangeCommand command = new ObjectChangeCommand(column);
            command.getProperties().putAll(properties);
            List<DBEPersistAction> actions = new ArrayList<>();
            addObjectModifyActions(monitor, Mockito.mock(DBCExecutionContext.class), actions, command, Map.of());
            return actions;
        }
    }
}
