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
package org.jkiss.dbeaver.model.sql.semantics.model.expressions;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures;
import org.jkiss.dbeaver.model.sql.semantics.*;
import org.jkiss.dbeaver.model.sql.semantics.context.*;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.stm.STMTreeNode;
import org.jkiss.dbeaver.model.struct.*;
import org.jkiss.dbeaver.model.struct.rdb.DBSSequence;
import org.jkiss.dbeaver.model.struct.rdb.DBSVariable;

import java.util.Collections;
import java.util.List;

/**
 * Describes a certain value in the query value expression represented with a compound name
 */
public class SQLQueryValueReferenceExpression extends SQLQueryValueExpression {

    private static final List<Class<? extends DBSObject>> ALLOWED_OBJECT_TYPES = List.of(DBSSequence.class, DBSVariable.class);
    private static final List<Class<? extends DBSObject>> SEQUENCE_OBJECT_TYPES = List.of(DBSSequence.class);

    private static final Log log = Log.getLog(SQLQueryValueReferenceExpression.class);

    private final boolean rowRefAllowed;
    private final boolean sequenceNextValue;

    @Nullable
    private final SQLQueryComplexName name;

    @Nullable
    private SQLQueryResultColumn column = null;

    public SQLQueryValueReferenceExpression(
        @NotNull STMTreeNode syntaxNode,
        boolean rowRefAllowed,
        @Nullable SQLQueryComplexName name
    ) {
        this(syntaxNode, rowRefAllowed, name, false);
    }

    public SQLQueryValueReferenceExpression(
        @NotNull STMTreeNode syntaxNode,
        boolean rowRefAllowed,
        @Nullable SQLQueryComplexName name,
        boolean sequenceNextValue
    ) {
        super(syntaxNode);
        this.rowRefAllowed = rowRefAllowed;
        this.sequenceNextValue = sequenceNextValue;
        this.name = name;
    }

    @Nullable
    @Override
    public SQLQuerySymbolClass getAssociatedSymbolClass() {
        return SQLQuerySemanticUtils.getIdentifierSymbolClass(this.name);
    }

    @Nullable
    public SQLQueryComplexName getName() {
        return this.name;
    }

    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @NotNull T arg) {
        return visitor.visitValueReferenceExpr(this, arg);
    }

    @Nullable
    public SQLQuerySymbolEntry getColumnName() {
        return this.name == null || this.name.parts.isEmpty() || this.name.parts.getLast() == null ? null : this.name.parts.getLast();
    }

    @Nullable
    @Override
    public SQLQuerySymbol getColumnNameIfTrivialExpression() {
        return this.sequenceNextValue || this.name == null || this.name.parts.isEmpty() || this.name.parts.getLast() == null
            ? null
            : this.name.parts.getLast().getSymbol();
    }

    @Nullable
    @Override
    public SQLQueryResultColumn getColumnIfTrivialExpression() {
        return this.column;
    }

    @Override
    protected void resolveRowSourcesImpl(@NotNull SQLQueryRowsSourceContext context, @NotNull SQLQueryRecognitionContext statistics) {
    }

    @NotNull
    @Override
    protected SQLQueryExprType resolveValueTypeImpl(
        @NotNull SQLQueryRowsDataContext context,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        SQLQueryExprType type;
        SQLQueryResultColumn resultColumn;
        SQLQueryResultPseudoColumn resultPseudoColumn;
        SQLQueryVariableInfo resultVariable;
        SQLQueryLocalVariableInfo resultLocalVariable;
        boolean isLocalVariableAmbiguous = false;
        SQLQuerySymbolEntry columnRefEntry;
        SQLQueryRowsDataContext columnContext;
        SQLQueryRowsSourceContext.SourceResolutionInfo tableRef;
        List<String> objectName;

        if (this.name != null) {
            SQLQuerySymbolOrigin columnRefOrigin = new SQLQuerySymbolOrigin.RowsDataRef(context);
            List<SQLQuerySymbolEntry> restParts = this.name.parts;
            if (this.name.invalidPartsCount > 0) {
                int invalidPartIndex = restParts.indexOf(null);
                restParts = restParts.subList(0, invalidPartIndex);
            }

            // 1: match for suitable reference target
            // 1.1: resolve as a prefixless column, pseudo-column or local variable
            if (!this.sequenceNextValue && !restParts.isEmpty()) {
                columnContext = context;
                columnRefEntry = restParts.getFirst();
                if (this.name.parts.size() == 1 && this.name.endingPeriodNode == null) {
                    // Special registers follow keyword matching. Identifier canonicalization can add quotes
                    // to a reserved spelling, making a valid bare register look like a delimited identifier.
                    resultPseudoColumn = context.getConnection().resolveGlobalPseudoColumn(columnRefEntry.getRawName());
                } else {
                    resultPseudoColumn = null;
                }
                if (resultPseudoColumn == null) {
                    resultPseudoColumn = context.resolvePseudoColumn(columnRefEntry.getName());
                }
                if (resultPseudoColumn == null) {
                    resultColumn = context.resolveColumn(statistics.getMonitor(), columnRefEntry.getName());
                } else {
                    resultColumn = null;
                }
                resultLocalVariable = context.getRowsSources().getLocalVariables().findLocalVariable(
                    columnRefEntry, SQLDialectFeatures.LocalVariableCapability.VALUE);
                if (resultLocalVariable != null) {
                    // FIXME: Selecting a local value by the first name part can preclude the qualified row-source
                    // lookup below when names overlap. Revisit precedence for a reported, reproducible conflict;
                    // qualified sources and composite members are otherwise handled by the existing resolution.
                    // Dummy metadata can supply synthetic columns; they must not make a local variable ambiguous.
                    boolean hasColumn = !context.getConnection().isDummy() &&
                        (resultColumn != null || resultPseudoColumn != null);
                    SQLDialectFeatures.ProceduralVariableConflictPolicy policy = context.getConnection().dialect.getDialectFeatures().getProceduralVariableConflictPolicy();
                    if (resultLocalVariable.lambdaParameter()) {
                        resultColumn = null;
                        resultPseudoColumn = null;
                    } else if (hasColumn && policy == SQLDialectFeatures.ProceduralVariableConflictPolicy.UNRESOLVED) {
                        // Keep the ambiguity through later rowset/object lookup without classifying either candidate.
                        isLocalVariableAmbiguous = true;
                        resultLocalVariable = null;
                        resultColumn = null;
                        resultPseudoColumn = null;
                    } else if (!hasColumn || policy == SQLDialectFeatures.ProceduralVariableConflictPolicy.PREFER_VARIABLE) {
                        resultColumn = null;
                        resultPseudoColumn = null;
                    } else {
                        resultLocalVariable = null;
                    }
                }
                if (resultPseudoColumn == null && resultColumn == null && resultLocalVariable == null && !isLocalVariableAmbiguous) {
                    resultVariable = context.getRowsSources().resolveScriptVariable(columnRefEntry);
                } else {
                    resultVariable = null;
                }
            } else {
                columnContext = null;
                columnRefEntry = null;
                resultVariable = null;
                resultLocalVariable = null;
                resultPseudoColumn = null;
                resultColumn = null;
            }

            if (!this.sequenceNextValue && resultLocalVariable == null && !isLocalVariableAmbiguous && (
                (resultColumn == null && resultPseudoColumn == null && resultVariable == null) || this.name.parts.size() > 1
            )) {
                // 1.2: try to resolve rowset reference prefix and classify it if resolved
                tableRef = context.getRowsSources().findReferencedSource(this.name);
                if (tableRef != null) {
                    columnContext = tableRef.target().source.getRowsDataContext();
                    restParts = this.name.parts.subList(tableRef.key().parts.size(), restParts.size());
                    SQLQuerySemanticUtils.setNamePartsDefinition(tableRef.key(), tableRef.target(), columnRefOrigin);
                    columnRefOrigin = new SQLQuerySymbolOrigin.ColumnRefFromReferencedContext(tableRef.target());
                    // resolve rowset's column
                    if (!restParts.isEmpty()) {
                        columnRefEntry = restParts.getFirst();
                        restParts = restParts.subList(1, restParts.size());
                        if (resultPseudoColumn == null) {
                            resultPseudoColumn = columnContext.resolvePseudoColumn(columnRefEntry.getName());
                        }
                        if (resultPseudoColumn == null) {
                            resultColumn = columnContext.resolveColumn(statistics.getMonitor(), columnRefEntry.getName());
                        }
                    } else {
                        columnRefEntry = null;
                        resultColumn = null;
                    }
                }
            } else {
                tableRef = null;
            }

            List<? extends DBSObject> dbObjects;
            DBSObject dbObject;
            SQLQuerySymbolClass forcedClass;
            if (resultColumn == null && resultPseudoColumn == null && tableRef == null && resultVariable == null &&
                resultLocalVariable == null && !isLocalVariableAmbiguous) {
                // 1.3: no columns and no rowsets, so try for db objects
                if (context.getConnection().isDummy()) {
                    // no real database - no point to treat any random name as object
                    objectName = null;
                    dbObjects = Collections.emptyList();
                } else if (!restParts.isEmpty() && (!this.sequenceNextValue ||
                    this.name.invalidPartsCount == 0 && this.name.endingPeriodNode == null)) {
                    objectName = this.name.stringParts.subList(0, restParts.size());
                    dbObjects = context.getRowsSources().getConnectionInfo()
                        .findRealObjects(statistics.getMonitor(),
                            this.sequenceNextValue ? SEQUENCE_OBJECT_TYPES : ALLOWED_OBJECT_TYPES, objectName);
                    while (!this.sequenceNextValue && dbObjects.isEmpty() && objectName.size() > 1) {
                        objectName = objectName.subList(0, objectName.size() - 1);
                        dbObjects = context.getRowsSources().getConnectionInfo()
                            .findRealObjects(statistics.getMonitor(), ALLOWED_OBJECT_TYPES, objectName);
                    }
                    if (dbObjects.size() == 1) {
                        restParts = restParts.subList(objectName.size(), restParts.size());
                    }
                } else {
                    objectName = null;
                    dbObjects = Collections.emptyList();
                }
                dbObject = dbObjects.size() == 1 ? dbObjects.getFirst() : null;
                if (dbObjects.size() > 1) {
                    forcedClass = null;
                } else if (!this.sequenceNextValue && dbObject == null && this.name.parts.size() == 1 && this.name.invalidPartsCount == 0) {
                    // 1.4: no objects also, so failing back to default classification
                    SQLQuerySymbolEntry stringEntry = this.name.parts.getFirst();
                    String rawString = stringEntry.getRawName();
                    SQLDialect dialect = context.getConnection().dialect;
                    if (dialect.isQuotedString(rawString)) {
                        forcedClass = SQLQuerySymbolClass.STRING;
                    } else {
                        forcedClass = SQLQueryModelRecognizer.tryFallbackSymbolForStringLiteral(dialect, stringEntry, false);
                    }
                } else {
                    forcedClass = null;
                }
            } else {
                dbObjects = Collections.emptyList();
                dbObject = null;
                forcedClass = null;
                objectName = null;
            }

            // 2: final classification applications based on findings
            // 2.1: last-chance findings are the simplest
            if (forcedClass != null) {
                this.name.parts.getFirst().getSymbol().setSymbolClass(forcedClass);
                type = forcedClass == SQLQuerySymbolClass.STRING ? SQLQueryExprType.STRING : SQLQueryExprType.UNKNOWN;
                restParts = this.name.parts.subList(1, restParts.size());
            } else if (dbObject != null) {
                // TODO consider bringing DB objects like sequences to the autocompletion proposals
                SQLQuerySymbolClass objClass = SQLQuerySymbolClass.OBJECT;
                try {
                    if (dbObject instanceof DBSTypedObject typedObject) {
                        type = SQLQueryExprType.forTypedObject(statistics.getMonitor(), typedObject, objClass);
                    } else if (dbObject instanceof DBSTypedObjectEx2 typedObject) {
                        type = SQLQueryExprType.forTypedObject(
                            statistics.getMonitor(),
                            typedObject,
                            new SQLQuerySymbolByDbObjectDefinition(dbObject, objClass)
                        );
                    } else if (dbObject instanceof DBSTypedObjectEx typedObject) {
                        DBSDataType dataType = typedObject.getDataType();
                        type = dataType == null
                            ? SQLQueryExprType.UNKNOWN
                            : SQLQueryExprType.forTypedObject(statistics.getMonitor(), dataType, SQLQuerySymbolClass.TYPE);
                    } else {
                        type = this.sequenceNextValue ? SQLQueryExprType.NUMERIC : SQLQueryExprType.UNKNOWN;
                    }
                } catch (DBException e) {
                    type = SQLQueryExprType.UNKNOWN;
                    statistics.appendError(
                        this.name.syntaxNode,
                        "Failed to resolve referenced object type info for " + dbObject.getName(),
                        e
                    );
                }
                if (!this.sequenceNextValue && dbObject instanceof DBSSequence && restParts.isEmpty()) {
                    statistics.appendError(this.name.syntaxNode, "Incomplete sequence reference, pseudoattribute required");
                    if (this.name.endingPeriodNode != null) {
                        this.name.endingPeriodNode.setOrigin(new SQLQuerySymbolOrigin.MemberOfType(type));
                    }
                }
                SQLQuerySemanticUtils.setNamePartsDefinition(
                    context.getRowsSources(),
                    this.name.parts.subList(0, objectName.size()), dbObject, objClass, new SQLQuerySymbolOrigin.RowsDataRef(context),
                    SQLQuerySymbolOrigin.DbObjectFilterMode.VALUE
                );
            } else if (dbObjects.size() > 1) {
                type = SQLQueryExprType.UNKNOWN;
                SQLQuerySemanticUtils.performPartialResolution(
                    context.getRowsSources(),
                    statistics,
                    this.name,
                    columnRefOrigin,
                    SQLQuerySymbolOrigin.DbObjectFilterMode.VALUE,
                    SQLQuerySymbolClass.OBJECT
                );
            } else if (this.sequenceNextValue) {
                type = SQLQueryExprType.NUMERIC;
                if (!context.getConnection().isDummy()) {
                    statistics.appendError(this.name.syntaxNode, "Unresolved sequence " + this.name.getNameString());
                }
            } else {
                type = null;
            }

            if (type == null) {
                if (isLocalVariableAmbiguous) {
                    type = SQLQueryExprType.UNKNOWN;
                    resultColumn = null;
                    columnRefEntry.setOrigin(columnRefOrigin);
                } else if (columnRefEntry != null) {
                    if (resultLocalVariable != null) {
                        type = resultLocalVariable.type();
                        if (columnRefEntry.isNotClassified()) {
                            columnRefEntry.setDefinition(resultLocalVariable.declaration());
                        }
                        columnRefEntry.setOrigin(columnRefOrigin);
                    } else if (columnContext.getRowsSources().hasUnresolvedSource() && (
                        resultColumn == null && resultPseudoColumn == null && resultVariable == null
                    )) {
                        // do nothing more and don't generate errors on failed column resolutions while unresolved sources presented
                        type = SQLQueryExprType.UNKNOWN;
                        columnRefEntry.setOrigin(columnRefOrigin);
                    } else {
                        // 2.2: apply column classification
                        if (resultVariable != null) {
                            type = resultVariable.type();
                            columnRefEntry.setDefinition(resultVariable);
                            columnRefEntry.setOrigin(columnRefOrigin);
                        } else if (resultPseudoColumn != null) {
                            resultColumn = null; // not a real column, so we don't need to propagate its source and don't have real entity attribute
                            type = resultPseudoColumn.type;
                            columnRefEntry.setDefinition(resultPseudoColumn);
                            columnRefEntry.setOrigin(columnRefOrigin);
                        } else if (tableRef == null && resultColumn == null) {
                            SQLQuerySemanticUtils.performPartialResolution(
                                context.getRowsSources(), statistics, this.name, columnRefOrigin,
                                SQLQuerySymbolOrigin.DbObjectFilterMode.VALUE, SQLQuerySymbolClass.ERROR
                            );
                            type = SQLQueryExprType.UNKNOWN;
                            statistics.appendError(this.getSyntaxNode(), "Invalid column reference");
                        } else {
                            SQLQuerySemanticUtils.propagateColumnDefinition(columnRefEntry, resultColumn, statistics, columnRefOrigin);
                            type = resultColumn != null ? resultColumn.type : SQLQueryExprType.UNKNOWN;
                        }
                    }
                    if (tableRef == null && (resultColumn != null || resultPseudoColumn != null || resultVariable != null ||
                        resultLocalVariable != null)) {
                        restParts = restParts.subList(1, restParts.size());
                    }
                } else {
                    // 2.3: no column reference (if rowset-ref presented - it is already classified), so decide on column-related errors
                    resultColumn = null;
                    if (tableRef != null) {
                        SQLQueryExprType rowType = SQLQueryExprType.forReferencedRow(tableRef.key(), tableRef.target());
                        if (this.name.endingPeriodNode == null && tableRef.key().endingPeriodNode == null) {
                            // TODO see the issue about postgre referencing tuples as composite types, maybe introduce a dialect parameter
                            type = rowType;
                        } else  {
                            type = SQLQueryExprType.UNKNOWN;
                            statistics.appendError(this.name.syntaxNode, "Incomplete column reference");
                            if (tableRef.key().endingPeriodNode != null) {
                                tableRef.key().endingPeriodNode.setOrigin(new SQLQuerySymbolOrigin.MemberOfType(rowType));
                            }
                        }
                    } else {
                        type = SQLQueryExprType.UNKNOWN;
                        statistics.appendError(this.name.syntaxNode, "Illegal column reference");
                        if (!this.name.parts.isEmpty() && this.name.parts.getFirst() != null && this.name.parts.getFirst().getOrigin() == null) {
                            this.name.parts.getFirst().setOrigin(new SQLQuerySymbolOrigin.RowsDataRef(context));
                        }
                    }
                }
            }
            // try on composite members
            int restMemberIndex = 0;
            if (!restParts.isEmpty() && type != SQLQueryExprType.UNKNOWN) {
                while (restMemberIndex < restParts.size() && type != null && restParts.get(restMemberIndex) != null) {
                    type = SQLQuerySemanticUtils.tryResolveMemberReference(
                        statistics,
                        type,
                        restParts.get(restMemberIndex),
                        new SQLQuerySymbolOrigin.MemberOfType(type)
                    );
                    restMemberIndex++;
                }
                if (type == null) {
                    type = SQLQueryExprType.UNKNOWN;
                }
            }
            // A dot before a missing member has no symbol entry to carry its origin.
            if (this.name.endingPeriodNode != null
                && this.name.endingPeriodNode.getOrigin() == null
                && restMemberIndex == restParts.size()
                && type != SQLQueryExprType.UNKNOWN
            ) {
                this.name.endingPeriodNode.setOrigin(new SQLQuerySymbolOrigin.MemberOfType(type));
            }
        } else {
            statistics.appendError(this.getSyntaxNode(), this.sequenceNextValue ? "Invalid sequence reference" : "Invalid column reference");
            resultColumn = null;
            type = SQLQueryExprType.UNKNOWN;
        }

        this.column = resultColumn;
        return type;
    }

    @Override
    public String toString() {
        String name = this.name == null ? "<NULL>" : this.name.getNameString();
        String type = this.type == null ? "<NULL>" : this.type.toString();
        return "ValueReference[" + name + ":" + type + "]";
    }
}
