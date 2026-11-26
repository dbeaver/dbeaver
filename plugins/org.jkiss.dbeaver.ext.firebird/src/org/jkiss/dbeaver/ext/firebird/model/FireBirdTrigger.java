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

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.firebird.FireBirdUtils;
import org.jkiss.dbeaver.ext.generic.model.GenericTrigger;
import org.jkiss.dbeaver.model.DBPSaveableObject;
import org.jkiss.dbeaver.model.DBPSystemObject;
import org.jkiss.dbeaver.model.meta.IPropertyValueListProvider;
import org.jkiss.dbeaver.model.meta.IPropertyValueValidator;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.meta.PropertyLength;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.utils.CommonUtils;

import java.util.Arrays;
import java.util.Map;

import java.util.List;

/**
 * FireBirdTrigger.
 * The header of the trigger (type, position, state, SQL SECURITY) is edited in the properties, the body
 * (the source Firebird stores in RDB$TRIGGER_SOURCE, starting with AS) in the source editor.
 * The complete CREATE [OR ALTER] TRIGGER statement is made of both.
 */
public abstract class FireBirdTrigger<OWNER extends DBSObject> extends GenericTrigger<OWNER>
    implements DBPSystemObject, DBPSaveableObject {

    private static final String NEW_TRIGGER_BODY = "AS\nBEGIN\n  /* Trigger text */\nEND";

    @Nullable
    private FireBirdTriggerType type;
    private int sequence;
    private final boolean isSystem;
    private boolean inactive;
    @Nullable
    private Boolean sqlSecurityDefiner;
    private boolean persisted;
    @Nullable
    private String body;

    public FireBirdTrigger(OWNER container, String name, String description, FireBirdTriggerType type, int sequence, boolean isSystem) {
        super(container, name, description);

        this.type = type;
        this.sequence = sequence;
        this.isSystem = isSystem;
        this.persisted = true;
    }

    /**
     * Creates a new trigger which does not exist in the database yet.
     */
    protected FireBirdTrigger(@NotNull OWNER container, @NotNull String name, @NotNull FireBirdTriggerType type) {
        super(container, name, null);

        this.type = type;
        this.sequence = 0;
        this.isSystem = false;
        this.persisted = false;
    }

    /**
     * The name is entered when a trigger is created and is part of its source, so it is not editable here.
     */
    @NotNull
    @Override
    @Property(viewable = true, order = 1)
    public String getName() {
        return super.getName();
    }

    @Nullable
    @Override
    @Property(viewable = true, editable = true, updatable = true, length = PropertyLength.MULTILINE, order = 100)
    public String getDescription() {
        return super.getDescription();
    }

    @Override
    public void setDescription(@Nullable String description) {
        super.setDescription(description);
    }

    @Nullable
    public FireBirdTriggerType getType() {
        return type;
    }

    @Nullable
    @Property(viewable = true, editable = true, updatable = true, order = 10, listProvider = TriggerTypeListProvider.class)
    public String getTriggerType() {
        return type == null ? null : type.getDisplayName();
    }

    public void setTriggerType(@Nullable String displayName) {
        FireBirdTriggerType newType = Arrays.stream(FireBirdTriggerType.values())
            .filter(tt -> tt.getDisplayName().equals(displayName))
            .findFirst()
            .orElse(null);
        if (newType != null) {
            this.type = newType;
        }
    }

    @Property(viewable = true, editable = true, updatable = true, order = 11)
    public int getSequence() {
        return sequence;
    }

    public void setSequence(int sequence) {
        this.sequence = sequence;
    }

    @Property(viewable = true, editable = true, updatable = true, order = 12)
    public boolean isInactive() {
        return inactive;
    }

    public void setInactive(boolean inactive) {
        this.inactive = inactive;
    }

    /**
     * SQL SECURITY of the trigger (Firebird 4+): true for DEFINER, false for INVOKER,
     * null if the trigger uses the setting of its table.
     */
    @Nullable
    public Boolean getSqlSecurityDefiner() {
        return sqlSecurityDefiner;
    }

    public void setSqlSecurityDefiner(@Nullable Boolean sqlSecurityDefiner) {
        this.sqlSecurityDefiner = sqlSecurityDefiner;
    }

    @Nullable
    @Property(viewable = true, editable = true, updatable = true, order = 13,
        listProvider = SqlSecurityListProvider.class, visibleIf = SqlSecurityValidator.class)
    public String getSqlSecurity() {
        if (sqlSecurityDefiner == null) {
            return null;
        }
        return sqlSecurityDefiner ? FireBirdConstants.SQL_SECURITY_DEFINER : FireBirdConstants.SQL_SECURITY_INVOKER;
    }

    public void setSqlSecurity(@Nullable String sqlSecurity) {
        setSqlSecurityDefiner(CommonUtils.isEmpty(sqlSecurity) ? null : FireBirdConstants.SQL_SECURITY_DEFINER.equals(sqlSecurity));
    }

    /**
     * Body of the trigger, starting with AS. It is read from the database when it is requested first,
     * a new trigger gets a template.
     */
    @Nullable
    @Property(hidden = true, editable = true, updatable = true)
    public String getBody(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (body == null && persisted) {
            body = FireBirdUtils.getTriggerBody(monitor, this);
        }
        return getLoadedBody();
    }

    public void setBody(@Nullable String body) {
        this.body = body;
    }

    /**
     * Body without reading it from the database: the template for a new trigger, null if it was not read yet.
     */
    @Nullable
    public String getLoadedBody() {
        if (body == null && !persisted) {
            body = NEW_TRIGGER_BODY;
        }
        return body;
    }

    /**
     * Complete CREATE [OR ALTER] TRIGGER statement made of the properties and the body.
     * Triggers with an unknown type (e.g. DDL triggers) keep the header Firebird can't give back to us.
     */
    @NotNull
    @Override
    @Property(hidden = true, order = -1)
    public String getObjectDefinitionText(@NotNull DBRProgressMonitor monitor, @NotNull Map<String, Object> options) throws DBException {
        String triggerBody = getBody(monitor);
        return triggerBody == null ? "" : FireBirdUtils.getTriggerSourceWithHeader(this, triggerBody);
    }

    /**
     * The body is edited in a source editor of its own.
     */
    @Override
    public boolean supportsSourceEditor() {
        return false;
    }

    @Override
    public boolean isPersisted() {
        return persisted;
    }

    @Override
    public void setPersisted(boolean persisted) {
        this.persisted = persisted;
    }

    @Override
    public boolean isSystem() {
        return isSystem;
    }

    /**
     * Objects this trigger depends on, from RDB$DEPENDENCIES
     */
    @NotNull
    public List<FireBirdDependency> getDependencies(@NotNull DBRProgressMonitor monitor) throws DBException {
        return FireBirdDependency.readDependencies(monitor, this, new int[] {FireBirdDependency.TYPE_TRIGGER}, false);
    }

    /**
     * Offers the DML trigger types for table triggers and the database events for database triggers.
     */
    public static class TriggerTypeListProvider implements IPropertyValueListProvider<FireBirdTrigger<?>> {
        @Override
        public boolean allowCustomValue() {
            return false;
        }

        @NotNull
        @Override
        public Object[] getPossibleValues(@Nullable FireBirdTrigger<?> object) {
            boolean databaseTrigger = object instanceof FireBirdDatabaseTrigger;
            return Arrays.stream(FireBirdTriggerType.values())
                .filter(tt -> tt.isDbEvent() == databaseTrigger)
                .map(FireBirdTriggerType::getDisplayName)
                .toArray();
        }
    }

    /**
     * An empty value means that the trigger uses the SQL SECURITY of its table.
     */
    public static class SqlSecurityListProvider implements IPropertyValueListProvider<FireBirdTrigger<?>> {
        @Override
        public boolean allowCustomValue() {
            return false;
        }

        @NotNull
        @Override
        public Object[] getPossibleValues(@Nullable FireBirdTrigger<?> object) {
            return new Object[]{"", FireBirdConstants.SQL_SECURITY_DEFINER, FireBirdConstants.SQL_SECURITY_INVOKER};
        }
    }

    /**
     * SQL SECURITY exists since Firebird 4.
     */
    public static class SqlSecurityValidator implements IPropertyValueValidator<FireBirdTrigger<?>, Object> {
        @Override
        public boolean isValidValue(@NotNull FireBirdTrigger<?> object, @Nullable Object value) {
            return object.getDataSource().isServerVersionAtLeast(4, 0);
        }
    }
}
