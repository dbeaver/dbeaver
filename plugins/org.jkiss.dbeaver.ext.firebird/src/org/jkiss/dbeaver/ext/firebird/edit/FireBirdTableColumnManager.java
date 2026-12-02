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
import org.jkiss.dbeaver.ext.firebird.internal.FireBirdMessages;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdConstants;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdDataType;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdFieldType;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdTableColumn;
import org.jkiss.dbeaver.ext.generic.edit.GenericTableColumnManager;
import org.jkiss.dbeaver.ext.generic.model.GenericTableColumn;
import org.jkiss.dbeaver.model.DBConstants;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.edit.DBECommandContext;
import org.jkiss.dbeaver.model.edit.DBEObjectRenamer;
import org.jkiss.dbeaver.model.edit.DBEObjectReorderer;
import org.jkiss.dbeaver.model.edit.DBEPersistAction;
import org.jkiss.dbeaver.model.edit.prop.DBECommandComposite;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.impl.SimpleTypedObject;
import org.jkiss.dbeaver.model.impl.edit.DBECommandAbstract;
import org.jkiss.dbeaver.model.impl.edit.SQLDatabasePersistAction;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.model.struct.DBSTypedObject;
import org.jkiss.utils.CommonUtils;

import java.util.List;
import java.util.Map;

/**
 * FireBirdTableColumnManager
 */
public class FireBirdTableColumnManager extends GenericTableColumnManager
    implements DBEObjectRenamer<GenericTableColumn>, DBEObjectReorderer<GenericTableColumn>
{
    private static final String PROP_PRECISION = "precision";
    private static final String PROP_SCALE = "scale";

    /**
     * Columns declared with a user-defined domain must reference the domain instead of its underlying type.
     * The domain already defines length, precision and character set, so no type modifiers are appended.
     * If the size of a new column was edited after selecting the domain, the domain can't be used
     * (DOM_NAME(20) is invalid), so the column is declared with the domain's underlying type and character set.
     */
    private final ColumnModifier<GenericTableColumn> domainDataTypeModifier = (monitor, column, sql, command) -> {
        final FireBirdTableColumn fbColumn = (FireBirdTableColumn) column;
        final String domainName = fbColumn.getDomainName();
        if (domainName == null) {
            FireBirdDataType systemDomain = getSystemDomain(fbColumn);
            boolean blob = systemDomain != null && FireBirdFieldType.BLOB.getName().equals(systemDomain.getFieldType());
            if (blob) {
                sql.append(' ').append(systemDomain.getFieldType()).append(" SUB_TYPE ").append(systemDomain.getSubType());
            } else {
                DataTypeModifier.appendModifier(monitor, column, sql, command);
            }
            // A flattened domain no longer supplies its character set or BLOB subtype to CREATE/ADD COLUMN.
            if (systemDomain != null
                && (isCharacterType(systemDomain.getFieldType())
                    || (blob && systemDomain.getSubType() == FireBirdConstants.BLOB_SUB_TYPE_TEXT))
                && CommonUtils.isNotEmpty(fbColumn.getCharset())) {
                sql.append(" CHARACTER SET ").append(DBUtils.getQuotedIdentifier(column.getDataSource(), fbColumn.getCharset()));
            }
        } else if (isDetachedFromDomain(fbColumn, command)) {
            sql.append(' ').append(getUnderlyingTypeClause(fbColumn, (DBECommandComposite<?, ?>) command, true));
        } else {
            sql.append(' ').append(DBUtils.getQuotedIdentifier(column.getDataSource(), domainName));
        }
    };

    /**
     * Adds the collation to a column declared with the domain's underlying type (see above),
     * and to a column declared with a domain and a collation of its own (DOMAIN_NAME COLLATE X).
     * Firebird accepts COLLATE only at the end of a column definition, after DEFAULT and NOT NULL.
     */
    private final ColumnModifier<GenericTableColumn> domainCollateModifier = (monitor, column, sql, command) -> {
        final FireBirdTableColumn fbColumn = (FireBirdTableColumn) column;
        final String collation = fbColumn.getCollation();
        if (CommonUtils.isEmpty(collation)) {
            return;
        }
        boolean detached = isDetachedFromDomain(fbColumn, command);
        if (getSystemDomain(fbColumn) != null
            || (fbColumn.getDomainName() != null
                && ((detached && isCharacterType(fbColumn.getBaseTypeName())) || (!detached && fbColumn.hasCollationOverride())))) {
            sql.append(" COLLATE ").append(DBUtils.getQuotedIdentifier(column.getDataSource(), collation));
        }
    };

    private final ColumnModifier<GenericTableColumn> ComputedModifier = (monitor, column, sql, command) -> {
        final String definition = ((FireBirdTableColumn) column).getComputedDefinition();
        if (CommonUtils.isNotEmpty(definition)) {
            sql.append(" GENERATED ALWAYS AS ").append(definition);
        }
    };

    private final ColumnModifier<GenericTableColumn> IncrementModifier = (monitor, column, sql, command) -> {
        if (column.isAutoIncrement()) {
            sql.append(" GENERATED BY DEFAULT AS IDENTITY"); //$NON-NLS-1$
        }
    };

    @Override
    public void addIncrementClauseToNestedDeclaration(DBECommandAbstract<GenericTableColumn> command, StringBuilder decl) {
        // Increment clause already append with the IncrementModifier
    }

    @NotNull
    @Override
    protected ColumnModifier[] getSupportedModifiers(@NotNull GenericTableColumn column, @NotNull Map<String, Object> options) {
        if (CommonUtils.isNotEmpty(((FireBirdTableColumn) column).getComputedDefinition())) {
            // Only GENERATED ALWAYS AS is supported when field is computed
            return new ColumnModifier[] {domainDataTypeModifier, ComputedModifier};
        }
        if (column.isAutoIncrement()) {
            // DefaultModifier and ComputedModifier not supported in this case, IncrementModifier must be before NotNullModifier
            return new ColumnModifier[] {domainDataTypeModifier, IncrementModifier, NotNullModifier};
        }
        // According to SQL92 DEFAULT comes before constraints
        return new ColumnModifier[] {domainDataTypeModifier, DefaultModifier, NotNullModifier, domainCollateModifier};
    }

    @Override
    protected void addObjectCreateActions(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionContext executionContext,
        @NotNull List<DBEPersistAction> actions,
        @NotNull ObjectCreateCommand command,
        @NotNull Map<String, Object> options
    ) throws DBException {
        super.addObjectCreateActions(monitor, executionContext, actions, command, options);
        if (CommonUtils.isNotEmpty(command.getObject().getDescription())) {
            addColumnCommentAction(actions, command.getObject(), command.getObject().getTable());
        }
    }

    /**
     * Is is pretty standard
     */
    @Override
    protected void addObjectModifyActions(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionContext executionContext,
        @NotNull List<DBEPersistAction> actionList,
        @NotNull ObjectChangeCommand command,
        @NotNull Map<String, Object> options
    ) throws DBException {
        final FireBirdTableColumn column = (FireBirdTableColumn) command.getObject();

        String prefix = "ALTER TABLE " + DBUtils.getObjectFullName(column.getTable(), DBPEvaluationContext.DDL)
            + " ALTER COLUMN " + DBUtils.getQuotedIdentifier(column) + " ";
        boolean typeSizeChanged = isTypeSizeChanged(command);
        boolean typeNameChanged = command.getProperty(DBConstants.PROP_ID_TYPE_NAME) != null;
        String typeClause = getAlterTypeClause(column, command);
        String computedDefinition = column.getComputedDefinition(monitor);
        if (typeNameChanged && isDetachedFromDomain(column, command) && isCharacterType(column.getBaseTypeName())
            && needsDomainSwitch(column)) {
            // Switched to a character domain and resized in one change. The resize detaches the column from the
            // domain, and ALTER COLUMN ... TYPE doesn't accept COLLATE. So the column is switched to the domain first,
            // which takes over the domain's character set and collation; the resize below then keeps both.
            // Not done for numeric domains: there is nothing to take over, and Firebird wouldn't allow
            // a larger scale after the switch.
            actionList.add(new SQLDatabasePersistAction(FireBirdMessages.action_set_column_domain, getAlterTypeStatement(
                prefix, DBUtils.getQuotedIdentifier(column.getDataSource(), column.getDomainName()), computedDefinition)));
        }
        if (typeNameChanged || typeSizeChanged) {
            actionList.add(new SQLDatabasePersistAction(
                "Set column type", getAlterTypeStatement(prefix, typeClause, computedDefinition)));
        }
        if (command.getProperty(DBConstants.PROP_ID_DEFAULT_VALUE) != null) {
            if (CommonUtils.isEmpty(column.getDefaultValue())) {
                actionList.add(new SQLDatabasePersistAction("Drop column default", prefix + "DROP DEFAULT"));
            } else {
                actionList.add(new SQLDatabasePersistAction("Set column default", prefix + "SET DEFAULT " + column.getDefaultValue()));
            }
        }
        if (command.getProperty("computedDefinition") != null) {
            actionList.add(new SQLDatabasePersistAction(
                "Set column computed definition",
                prefix + "TYPE " + typeClause + " GENERATED ALWAYS AS (" + computedDefinition + ")"
            ));
        }
        if (command.getProperty(DBConstants.PROP_ID_DESCRIPTION) != null) {
            actionList.add(new SQLDatabasePersistAction("Set column comment", "COMMENT ON COLUMN " +
                DBUtils.getObjectFullName(column.getTable(), DBPEvaluationContext.DDL) + "." + DBUtils.getQuotedIdentifier(column) +
                " IS " + SQLUtils.quoteString(column, CommonUtils.notEmpty(column.getDescription()))));
        }
    }

    @Override
    protected void addObjectRenameActions(@NotNull DBRProgressMonitor monitor, @NotNull DBCExecutionContext executionContext, @NotNull List<DBEPersistAction> actions, @NotNull ObjectRenameCommand command, @NotNull Map<String, Object> options)
    {
        final GenericTableColumn column = command.getObject();

        actions.add(
            new SQLDatabasePersistAction(
                "Rename column",
                "ALTER TABLE " + DBUtils.getQuotedIdentifier(column.getTable()) + " ALTER COLUMN " +
                    DBUtils.getQuotedIdentifier(column.getDataSource(), command.getOldName()) +
                    " TO " + DBUtils.getQuotedIdentifier(column.getDataSource(), command.getNewName())));
    }

    @Override
    public void renameObject(@NotNull DBECommandContext commandContext, @NotNull GenericTableColumn object, @NotNull Map<String, Object> options, @NotNull String newName) throws DBException {
        processObjectRename(commandContext, object, options, newName);
    }

    ///////////////////////////////////////////////
    // Reorder

    @Override
    protected void addObjectReorderActions(@NotNull DBRProgressMonitor monitor, @NotNull DBCExecutionContext executionContext, @NotNull List<DBEPersistAction> actions, @NotNull ObjectReorderCommand command, @NotNull Map<String, Object> options) {
        final GenericTableColumn column = command.getObject();
        actions.add(
            new SQLDatabasePersistAction(
                "Reorder column",
                "ALTER TABLE " + DBUtils.getQuotedIdentifier(command.getObject().getTable()) + " ALTER COLUMN " +
                    DBUtils.getQuotedIdentifier(command.getObject()) + " POSITION " + column.getOrdinalPosition()));
    }

    @Override
    public int getMinimumOrdinalPosition(@NotNull GenericTableColumn object) {
        return 1;
    }

    @Override
    public int getMaximumOrdinalPosition(@NotNull GenericTableColumn object) {
        try {
            return object.getTable().getAttributes(new VoidProgressMonitor()).size();
        } catch (DBException e) {
            log.error("Error reading columns for maximum order position", e);
            return 0;
        }
    }

    @Override
    public void setObjectOrdinalPosition(@NotNull DBECommandContext commandContext, @NotNull GenericTableColumn object, @NotNull List<GenericTableColumn> siblingObjects, int newPosition) throws DBException {
        processObjectReorder(commandContext, object, siblingObjects, newPosition);
    }

    @NotNull
    private static String getAlterTypeStatement(
        @NotNull String prefix,
        @NotNull String typeClause,
        @Nullable String computedDefinition
    ) {
        String ddl = prefix + "TYPE " + typeClause;
        if (CommonUtils.isNotEmpty(computedDefinition)) {
            // Can't change type for computed columns without this clause.
            ddl += " GENERATED ALWAYS AS " + computedDefinition;
        }
        return ddl;
    }

    /**
     * Checks whether an existing column must be switched to its new domain before it is resized (see above).
     * Firebird never shortens a column, so the domain can be used as an intermediate type only if its length is
     * between the current and the requested length. Otherwise this is only a problem if the domain has another
     * character set or collation: ALTER COLUMN ... TYPE can't change them in any other way.
     * With the same character set and collation the resize alone gives the same result.
     */
    private static boolean needsDomainSwitch(@NotNull FireBirdTableColumn column) throws DBException {
        FireBirdDataType domain = column.getFireBirdDataType();
        if (domain == null || domain.getCharLength() <= 0) {
            return true;
        }
        long domainLength = domain.getCharLength();
        if (domainLength >= column.getPersistedLength() && domainLength <= column.getMaxLength()) {
            return true;
        }
        String charset = column.getPersistedCharset();
        if (charset != null && charset.equalsIgnoreCase(domain.getCharsetName())
            && getEffectiveCollation(charset, column.getPersistedCollation())
                .equalsIgnoreCase(getEffectiveCollation(charset, domain.getCollationName()))) {
            return false;
        }
        throw new DBException("Can't switch column " + column.getName() + " to domain " + column.getDomainName()
            + " and resize it to " + column.getMaxLength() + " characters: Firebird can't shorten a column, so the"
            + " domain (" + domainLength + " characters) must have between " + column.getPersistedLength() + " and "
            + column.getMaxLength() + " characters to take over its character set and collation."
            + " ALTER COLUMN TYPE can't change them otherwise.");
    }

    /**
     * The default collation of a character set has the name of the character set
     */
    @NotNull
    private static String getEffectiveCollation(@NotNull String charset, @Nullable String collation) {
        return CommonUtils.isEmpty(collation) ? charset : collation;
    }

    /**
     * Returns the type for ALTER COLUMN TYPE. A column declared with a domain keeps referencing the domain.
     * An explicit size change detaches the column from its domain: then the domain's underlying type is used
     * with the new size, because a domain name can't take size modifiers (DOM_NAME(20) is invalid).
     */
    @NotNull
    private static String getAlterTypeClause(@NotNull FireBirdTableColumn column, @NotNull DBECommandComposite<?, ?> command) {
        String domainName = column.getDomainName();
        if (domainName == null) {
            FireBirdDataType systemDomain = getSystemDomain(column);
            if (systemDomain != null && FireBirdFieldType.BLOB.getName().equals(systemDomain.getFieldType())) {
                return systemDomain.getFieldType() + " SUB_TYPE " + systemDomain.getSubType();
            }
            return column.getFullTypeName();
        }
        if (!isDetachedFromDomain(column, command)) {
            return DBUtils.getQuotedIdentifier(column.getDataSource(), domainName);
        }
        // No CHARACTER SET is appended on purpose: without it, ALTER COLUMN ... TYPE keeps the column's current
        // character set and collation (it does not fall back to the database default)
        return getUnderlyingTypeClause(column, command, false);
    }

    @Nullable
    private static FireBirdDataType getSystemDomain(@NotNull FireBirdTableColumn column) {
        FireBirdDataType dataType = column.getFireBirdDataType();
        return dataType != null && dataType.isDomain() && dataType.isSystem() ? dataType : null;
    }

    /**
     * True if a column with a domain is declared with the domain's underlying type, because its size was edited.
     * Only types with a size are detached: for other domains (e.g. BLOB SUB_TYPE TEXT) a size has no meaning,
     * and their underlying type name alone would lose attributes like the subtype, so they keep the domain.
     */
    private static boolean isDetachedFromDomain(@NotNull FireBirdTableColumn column, @NotNull DBECommandAbstract<?> command) {
        return column.getDomainName() != null
            && command instanceof DBECommandComposite<?, ?> composite
            && isTypeSizeChanged(composite)
            && isSizedType(column.getBaseTypeName());
    }

    private static boolean isTypeSizeChanged(@NotNull DBECommandComposite<?, ?> command) {
        return command.getProperty(DBConstants.PROP_ID_MAX_LENGTH) != null
            || command.getProperty(PROP_PRECISION) != null
            || command.getProperty(PROP_SCALE) != null;
    }

    /**
     * Returns the domain's underlying type, optionally with the domain's character set.
     * Sizes edited in the command are taken from the column, all other sizes from the domain:
     * the column still has the sizes of its previous type after the domain was selected.
     */
    @NotNull
    private static String getUnderlyingTypeClause(
        @NotNull FireBirdTableColumn column,
        @NotNull DBECommandComposite<?, ?> command,
        boolean withCharset
    ) {
        String baseTypeName = column.getBaseTypeName();
        FireBirdDataType domain = column.getFireBirdDataType();
        // Pass the sizes without the column itself: the dialect omits sizes equal to those of the column's
        // data type (here the domain), but they are needed once the column no longer uses the domain
        DBSTypedObject sizedType = new SimpleTypedObject(baseTypeName) {
            @NotNull
            @Override
            public DBPDataKind getDataKind() {
                return column.getDataKind();
            }

            @Nullable
            @Override
            public Integer getScale() {
                return domain == null || command.getProperty(PROP_SCALE) != null ? column.getScale() : domain.getScale();
            }

            @Nullable
            @Override
            public Integer getPrecision() {
                if (domain == null || command.getProperty(PROP_PRECISION) != null) {
                    return column.getPrecision();
                }
                if (command.getProperty(DBConstants.PROP_ID_MAX_LENGTH) != null && !isCharacterType(baseTypeName)) {
                    // The length field of NUMERIC and DECIMAL is their precision
                    return (int) column.getMaxLength();
                }
                return domain.getPrecision();
            }

            @Override
            public long getMaxLength() {
                return domain == null || command.getProperty(DBConstants.PROP_ID_MAX_LENGTH) != null
                    ? column.getMaxLength()
                    : domain.getCharLength();
            }
        };
        String modifiers = SQLUtils.getColumnTypeModifiers(column.getDataSource(), sizedType, baseTypeName, column.getDataKind());
        String typeClause = modifiers == null ? baseTypeName : baseTypeName + modifiers;
        String charset = column.getCharset();
        if (withCharset && CommonUtils.isNotEmpty(charset) && isCharacterType(baseTypeName)) {
            typeClause += " CHARACTER SET " + DBUtils.getQuotedIdentifier(column.getDataSource(), charset);
        }
        return typeClause;
    }

    private static boolean isCharacterType(@NotNull String typeName) {
        return FireBirdFieldType.CHAR.getName().equals(typeName) || FireBirdFieldType.VARCHAR.getName().equals(typeName);
    }

    private static boolean isSizedType(@NotNull String typeName) {
        return isCharacterType(typeName)
            || FireBirdFieldType.NUMERIC.getName().equals(typeName)
            || FireBirdFieldType.DECIMAL.getName().equals(typeName);
    }
}
