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
package org.jkiss.dbeaver.model.sql.semantics.model.ddl;


import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.impl.struct.RelationalObjectType;
import org.jkiss.dbeaver.model.sql.semantics.*;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsSourceModel;
import org.jkiss.dbeaver.model.stm.STMTreeNode;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSObjectType;
import org.jkiss.dbeaver.model.struct.rdb.DBSTable;
import org.jkiss.dbeaver.model.struct.rdb.DBSView;

import java.util.HashSet;
import java.util.List;
import java.util.Set;


/**
 * Describes object reference
 * @apiNote
 * TODO remove objectType and treat this as non-table rows source like table-producing procedures, no matter builtin or not
 *      (see something like {@code SELECT * FROM proc()}  )
 */
public class SQLQueryObjectDataModel extends SQLQueryRowsSourceModel implements SQLQuerySymbolDefinition {

    private static final Log log = Log.getLog(SQLQueryObjectDataModel.class);
    @NotNull
    private final SQLQueryComplexName name;
    @NotNull
    private DBSObjectType objectType;
    @NotNull
    private final Set<DBSObjectType> alternativeObjectTypes;
    @NotNull
    private Set<DBSObjectType> objectContainerTypes;
    @Nullable
    private DBSObject object = null;

    private SQLQuerySymbolOrigin objectNameOrigin = null;

    public SQLQueryObjectDataModel(
        @NotNull STMTreeNode syntaxNode,
        @NotNull SQLQueryComplexName name,
        @NotNull DBSObjectType objectType,
        @NotNull Set<DBSObjectType> objectContainerTypes
    ) {
        this(syntaxNode, name, objectType, objectContainerTypes, Set.of());
    }

    public SQLQueryObjectDataModel(
        @NotNull STMTreeNode syntaxNode,
        @NotNull SQLQueryComplexName name,
        @NotNull DBSObjectType objectType,
        @NotNull Set<DBSObjectType> objectContainerTypes,
        @NotNull Set<DBSObjectType> alternativeObjectTypes
    ) {
        super(syntaxNode);
        this.name = name;
        this.objectType = objectType;
        this.objectContainerTypes = objectContainerTypes;
        this.alternativeObjectTypes = Set.copyOf(alternativeObjectTypes);
    }

    @NotNull
    public DBSObjectType getObjectType() {
        return objectType;
    }

    @NotNull
    public SQLQueryComplexName getName() {
        return this.name;
    }

    @Nullable
    public DBSObject getObject() {
        return object;
    }

    @Nullable
    public SQLQuerySymbolOrigin getObjectNameOrigin() {
        return this.objectNameOrigin;
    }

    @NotNull
    @Override
    public SQLQuerySymbolClass getSymbolClass() {
        return this.object instanceof DBSTable || this.object instanceof DBSView
            ? SQLQuerySymbolClass.TABLE
            : this.object != null ? SQLQuerySymbolClass.OBJECT : SQLQuerySymbolClass.ERROR;
    }

    @Override
    protected SQLQueryRowsSourceContext resolveRowSourcesImpl(
        @NotNull SQLQueryRowsSourceContext context,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        Set<DBSObjectType> scopeMemberTypes = new HashSet<>();
        scopeMemberTypes.addAll(this.objectContainerTypes);
        scopeMemberTypes.add(this.objectType);
        scopeMemberTypes.addAll(this.alternativeObjectTypes);
        this.objectNameOrigin = new SQLQuerySymbolOrigin.DbObjectRef(context, scopeMemberTypes, false);

        if (this.name.invalidPartsCount > 0) {
            SQLQuerySemanticUtils.performPartialResolution(
                context, statistics, this.name, this.objectNameOrigin, SQLQuerySymbolOrigin.DbObjectFilterMode.OBJECT, SQLQuerySymbolClass.ERROR
            );
            statistics.appendError(this.getSyntaxNode(), "Incomplete object name");
            return context.resetAsUnresolved();
        }

        List<? extends DBSObject> candidates;
        if (this.alternativeObjectTypes.isEmpty()) {
            candidates = context.getConnectionInfo().findRealObjects(
                statistics.getMonitor(), this.objectType, this.name.stringParts
            );
        } else {
            Set<Class<? extends DBSObject>> objectClasses = new HashSet<>();
            objectClasses.add(this.objectType.getTypeClass());
            this.alternativeObjectTypes.forEach(type -> objectClasses.add(type.getTypeClass()));
            candidates = context.getConnectionInfo().findRealObjects(statistics.getMonitor(), objectClasses, this.name.stringParts);
        }
        if (candidates.isEmpty()) {
            boolean noFuncNoErr = objectType.isCompatibleWith(RelationalObjectType.TYPE_PROCEDURE) && !statistics.validateFunctions();
            SQLQuerySemanticUtils.performPartialResolution(
                context,
                statistics,
                this.name,
                this.objectNameOrigin,
                SQLQuerySymbolOrigin.DbObjectFilterMode.OBJECT,
                noFuncNoErr ? SQLQuerySymbolClass.FUNCTION : SQLQuerySymbolClass.ERROR
            );
            if (!noFuncNoErr) {
                statistics.appendError(this.getSyntaxNode(), "Object " + this.name.getNameString() + " not found in the database");
                return context.resetAsUnresolved();
            } else {
                return context.reset();
            }
        } else if (candidates.size() > 1) {
            statistics.appendError(this.name.syntaxNode, "Object name " + this.name.getNameString() + " is ambiguous");
            this.name.parts.forEach(p -> p.getSymbol().setSymbolClass(SQLQuerySymbolClass.ERROR));
            return context.resetAsUnresolved();
        } else {
            this.object = candidates.getFirst();
            SQLQuerySemanticUtils.setNamePartsDefinition(
                context,
                this.name,
                this.object,
                this.objectNameOrigin,
                SQLQuerySymbolOrigin.DbObjectFilterMode.OBJECT
            );
            if (!this.objectType.getTypeClass().isInstance(this.object)
                && this.alternativeObjectTypes.stream().noneMatch(type -> type.getTypeClass().isInstance(this.object))) {
                statistics.appendError(
                    this.getSyntaxNode(),
                    SQLQuerySemanticUtils.getObjectTypeName(this.object) + " found while expecting " + this.objectType.getTypeName()
                );
            }
            return context.reset();
        }
    }

    @Override
    protected SQLQueryRowsDataContext resolveRowDataImpl(
        @NotNull SQLQueryRowsDataContext context,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        return this.getRowsSources().makeEmptyTuple();
    }

    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @NotNull T arg) {
        return visitor.visitObjectReference(this, arg);
    }
}
