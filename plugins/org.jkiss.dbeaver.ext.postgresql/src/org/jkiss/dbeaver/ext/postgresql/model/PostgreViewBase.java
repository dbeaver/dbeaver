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
package org.jkiss.dbeaver.ext.postgresql.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.ext.postgresql.PostgreUtils;
import org.jkiss.dbeaver.ext.postgresql.edit.PostgreTableColumnManager;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.DBPScriptObject;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.edit.DBEPersistAction;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.DBObjectNameCaseTransformer;
import org.jkiss.dbeaver.model.impl.edit.SQLDatabasePersistAction;
import org.jkiss.dbeaver.model.impl.edit.SQLDatabasePersistActionComment;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.rdb.DBSTableIndex;
import org.jkiss.dbeaver.model.struct.rdb.DBSView;
import org.jkiss.utils.ArrayUtils;
import org.jkiss.utils.CommonUtils;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;


/**
 * PostgreViewBase
 */
public abstract class PostgreViewBase extends PostgreTableReal implements DBSView {

    private String source;
    private boolean insertable = true;

    public PostgreViewBase(PostgreSchema catalog)
    {
        super(catalog);
    }

    public PostgreViewBase(@NotNull PostgreSchema catalog, @NotNull ResultSet dbResult) {
        super(catalog, dbResult);
        insertable = !Boolean.FALSE.equals(JDBCUtils.safeGetObject(dbResult, "is_insertable"));
    }

    @NotNull
    @Override
    public String[] getSupportedFeatures() {
        String[] features = super.getSupportedFeatures();
        return insertable ? features : ArrayUtils.remove(String.class, features, FEATURE_DATA_INSERT);
    }

    @NotNull
    @Property(viewable = true, editable = true, valueTransformer = DBObjectNameCaseTransformer.class, order = 1)
    @Override
    public String getName()
    {
        return super.getName();
    }

    @Override
    public boolean isView()
    {
        return true;
    }

    @Override
    public Collection<? extends DBSTableIndex> getIndexes(@NotNull DBRProgressMonitor monitor) throws DBException {
        return null;
    }

    public String getSource() {
        return source;
    }

    @NotNull
    @Override
    @Property(hidden = true, editable = true, updatable = true, order = -1)
    public String getObjectDefinitionText(@NotNull DBRProgressMonitor monitor, @NotNull Map<String, Object> options) throws DBException
    {
        boolean needRefresh = false;
        if (options != null) {
            needRefresh = CommonUtils.toBoolean(options.get(DBPScriptObject.OPTION_REFRESH));
        }

        if (source == null || needRefresh) {
            if (isPersisted()) {
                source = getDataSource().getServerType().readViewDDL(monitor, this);
                if (source == null) {
                    try (JDBCSession session = DBUtils.openMetaSession(monitor, this, "Read view definition")) {

                        String definition = fetchViewQueryResultIfItNull(session);
                        source = PostgreUtils.getViewDDL(monitor, this, definition, options);
                        String extDefinition = readExtraDefinition(session, options);
                        if (extDefinition != null) {
                            this.source += "\n" + extDefinition;
                        }
                    } catch (SQLException e) {
                        throw new DBException("Error reading view definition: " + e.getMessage(), e);
                    }
                }
            } else {
                source = "";
            }
        }

        List<DBEPersistAction> actions = new ArrayList<>();
        if (CommonUtils.getOption(options, DBPScriptObject.OPTION_INCLUDE_COMMENTS)) {
            if (getDescription() != null) {
                actions.add(
                    new SQLDatabasePersistAction("Comment",
                        "COMMENT ON " + getTableTypeName() + " " + getFullyQualifiedName(DBPEvaluationContext.DDL) + " IS " + SQLUtils.quoteString(this, getDescription())));
            }

            for (PostgreTableColumn column : CommonUtils.safeCollection(getAttributes(monitor))) {
                if (!CommonUtils.isEmpty(column.getDescription())) {
                    PostgreTableColumnManager.addColumnCommentAction(actions, column);
                }
            }

        }
        if (isPersisted()) {
            Collection<PostgreTrigger> triggers = getTriggers(monitor);
            if (!CommonUtils.isEmpty(triggers)) {
                if (getDataSource().getContainer().getPreferenceStore().getBoolean(ModelPreferences.META_EXTRA_DDL_INFO)) {
                    actions.add(new SQLDatabasePersistActionComment(getDataSource(), "View Triggers"));
                }
                for (PostgreTrigger trigger : triggers) {
                    actions.add(new SQLDatabasePersistAction("Create trigger", trigger.getObjectDefinitionText(monitor, options)));
                }
            }
        }
        if (isPersisted() && CommonUtils.getOption(options, DBPScriptObject.OPTION_INCLUDE_PERMISSIONS)) {
            PostgreUtils.getObjectGrantPermissionActions(monitor, this, actions, options);
        }

        StringBuilder ddl = new StringBuilder(source);
        if (!actions.isEmpty()) {
            ddl.append("\n\n").append(SQLUtils.generateScript(
                getDataSource(), actions.toArray(new DBEPersistAction[0]), false));
        }

        return ddl.toString();
    }

    private String fetchViewQueryResultIfItNull(JDBCSession session) throws SQLException, DBException {
        // Do not use view id as a parameter. For some reason it doesn't work for Redshift
        String definition = JDBCUtils.queryString(session, "SELECT pg_get_viewdef(" + getObjectId() + ", true)");
        if (definition == null) {
            throw new DBException("View '" + getName() + "' doesn't exist");
        }
        return definition;
    }

    protected String readExtraDefinition(JDBCSession session, Map<String, Object> options) throws DBException {
        return null;
    }

    @Override
    public void setObjectDefinitionText(String sourceText) {
        this.source = sourceText;
    }

    @Override
    public DBSObject refreshObject(@NotNull DBRProgressMonitor monitor) throws DBException {
        this.source = null;
        return super.refreshObject(monitor);
    }
}
