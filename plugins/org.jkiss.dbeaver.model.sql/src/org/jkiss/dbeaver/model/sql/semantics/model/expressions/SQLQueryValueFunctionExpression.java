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
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.impl.struct.RelationalObjectType;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures.ArraySubquerySemantics;
import org.jkiss.dbeaver.model.sql.semantics.*;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryConnectionContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryExprType;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryResultColumn;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsSourceModel;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSTypedObject;
import org.jkiss.dbeaver.model.struct.rdb.*;
import org.jkiss.utils.CommonUtils;

import java.util.*;
import java.util.stream.Stream;

public class SQLQueryValueFunctionExpression extends SQLQueryValueExpression {
    @Nullable
    private final SQLQueryComplexName procName;
    @NotNull
    private final List<SQLQueryValueExpression> operands;
    @NotNull
    private final List<SQLQueryValueExpression> modifiers;
    private final boolean arraySubqueryConstructor;
    @Nullable
    private DBSProcedure procedure = null;

    private boolean forRows;

    public SQLQueryValueFunctionExpression(
        @NotNull STMTreeNode syntaxNode,
        @Nullable SQLQueryComplexName procName,
        @NotNull List<SQLQueryValueExpression> operands,
        boolean forRows,
        boolean arraySubqueryConstructor
    ) {
        this(syntaxNode, procName, operands, List.of(), forRows, arraySubqueryConstructor);
    }

    public SQLQueryValueFunctionExpression(
        @NotNull STMTreeNode syntaxNode,
        @Nullable SQLQueryComplexName procName,
        @NotNull List<SQLQueryValueExpression> operands,
        @NotNull List<SQLQueryValueExpression> modifiers,
        boolean forRows,
        boolean arraySubqueryConstructor
    ) {
        this(syntaxNode, procName, operands, modifiers, forRows, arraySubqueryConstructor, null);
    }

    public SQLQueryValueFunctionExpression(
        @NotNull STMTreeNode syntaxNode,
        @Nullable SQLQueryComplexName procName,
        @NotNull List<SQLQueryValueExpression> operands,
        @NotNull List<SQLQueryValueExpression> modifiers,
        boolean forRows,
        boolean arraySubqueryConstructor,
        @Nullable SQLQueryLexicalScope operandScope
    ) {
        super(syntaxNode.getRealInterval(), syntaxNode, operandScope,
            Stream.concat(operands.stream(), modifiers.stream()).toArray(SQLQueryValueExpression[]::new));
        this.procName = procName;
        this.operands = operands;
        this.modifiers = List.copyOf(modifiers);
        this.forRows = forRows;
        this.arraySubqueryConstructor = arraySubqueryConstructor;
    }

    @Nullable
    @Override
    public SQLQuerySymbolClass getAssociatedSymbolClass() {
        return SQLQuerySemanticUtils.getIdentifierSymbolClass(this.procName);
    }

    @Nullable
    public SQLQueryComplexName getProcName() {
        return this.procName;
    }

    @Nullable
    public DBSProcedure getProcedure() {
        return this.procedure;
    }

    @Nullable
    @Override
    public SQLQuerySymbol getColumnNameIfTrivialExpression() {
        return this.procName != null && this.procName.parts.getLast() != null
            ? this.procName.parts.getLast().getSymbol()
            : new SQLQuerySymbol("?");
    }

    @NotNull
    public List<SQLQueryValueExpression> getOperands() {
        return this.operands;
    }

    @NotNull
    public List<SQLQueryValueExpression> getModifiers() {
        return this.modifiers;
    }

    /** Whether this call constructs an array from the rows of its query operand. */
    public boolean isArraySubqueryConstructor() {
        return this.arraySubqueryConstructor;
    }

    protected boolean hasUnambiguousArgumentList() {
        return this.operands.stream().noneMatch(
            operand -> operand.getSyntaxNode().getNodeKindId() == SQLStandardParser.RULE_namedCallArgument
        ) && this.modifiers.stream().noneMatch(
            modifier -> modifier.getSyntaxNode().getNodeKindId() == SQLStandardParser.RULE_chainedCallArguments
        );
    }

    @NotNull
    private SQLQueryExprType resolveArraySubqueryType(
        @NotNull SQLQueryRowsDataContext context,
        @NotNull SQLQueryRecognitionContext statistics,
        @NotNull SQLQuerySymbolOrigin origin
    ) {
        SQLQuerySymbolEntry name = this.procName.parts.getFirst();
        name.getSymbol().setSymbolClass(SQLQuerySymbolClass.FUNCTION);
        name.setOrigin(origin);
        SQLQueryRowsSourceModel source = ((SQLQueryValueSubqueryExpression) this.operands.getFirst()).getSource();
        if (!source.isResolved() && !source.tryResolveValueRelations(context, statistics)) {
            return SQLQueryExprType.UNKNOWN;
        }
        List<SQLQueryResultColumn> columns = source.getRowsDataContext().getColumnsList();
        if (columns.size() != 1) {
            statistics.appendError(this.getSyntaxNode(), "ARRAY subquery must return exactly one column");
            return SQLQueryExprType.UNKNOWN;
        }
        SQLQueryExprType elementType = columns.getFirst().type;
        ArraySubquerySemantics semantics = context.getConnection().dialect.getDialectFeatures().getArraySubquerySemantics();
        if (elementType.getDataKind() == DBPDataKind.ARRAY &&
            semantics == ArraySubquerySemantics.NO_NESTED_ARRAY) {
            statistics.appendError(this.getSyntaxNode(), "ARRAY subquery cannot contain array elements in this dialect");
            return SQLQueryExprType.UNKNOWN;
        }
        // PostgreSQL promotes the array's dimension, not its SQL element type.
        if (elementType.getDataKind() == DBPDataKind.ARRAY &&
            semantics == ArraySubquerySemantics.MULTIDIMENSIONAL) {
            return elementType;
        }
        return SQLQueryExprType.forSynthesizedArray(STMKnownRuleNames.ARRAY_TERM, name, elementType);
    }

    @Override
    protected void resolveRowSourcesImpl(@NotNull SQLQueryRowsSourceContext context, @NotNull SQLQueryRecognitionContext statistics) {
        for (SQLQueryValueExpression expr : this.operands) {
            expr.resolveRowSources(context, statistics);
        }
        for (SQLQueryValueExpression modifier : this.modifiers) {
            modifier.resolveRowSources(context, statistics);
        }
    }

    @NotNull
    @Override
    protected SQLQueryExprType resolveValueTypeImpl(
        @NotNull SQLQueryRowsDataContext context,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        if (this.procName == null) {
            statistics.appendError(this.getSyntaxNode(), "Invalid function reference");
            return SQLQueryExprType.UNKNOWN;
        }

        SQLQuerySymbolOrigin origin = this.forRows
            ? new SQLQuerySymbolOrigin.RowsSourceRef(context.getRowsSources())
            : new SQLQuerySymbolOrigin.RowsDataRef(context);

        if (this.procName.invalidPartsCount > 0) {
            SQLQuerySemanticUtils.performPartialResolution(
                context.getRowsSources(),
                statistics,
                this.procName,
                origin,
                SQLQuerySymbolOrigin.DbObjectFilterMode.FUNCTION,
                SQLQuerySymbolClass.ERROR
            );
            statistics.appendError(this.getSyntaxNode(), "Invalid function reference");
            return SQLQueryExprType.UNKNOWN;
        }

        if (this.isArraySubqueryConstructor()) {
            return this.resolveArraySubqueryType(context, statistics, origin);
        }

        if (context.getConnection().isDummy()) {
            this.procName.parts.forEach(p -> p.getSymbol().setSymbolClass(SQLQuerySymbolClass.FUNCTION));
            return SQLQueryExprType.UNKNOWN;
        }

        if (!statistics.validateFunctions()) {
            SQLQuerySemanticUtils.performPartialResolution(
                context.getRowsSources(),
                statistics,
                this.procName,
                origin,
                SQLQuerySymbolOrigin.DbObjectFilterMode.FUNCTION,
                SQLQuerySymbolClass.FUNCTION
            );
            return SQLQueryExprType.UNKNOWN;
        }

        if (this.procName.parts.size() == 1) {
            SQLQuerySymbolEntry name = this.procName.parts.getFirst();
            // Canonical names may be quoted for keywords even when the call itself is unquoted.
            String rawName = name.getRawName();
            if (!context.getConnection().dialect.isQuotedIdentifier(rawName)
                && context.getConnection().dialect.isFunction(rawName)) {
                name.getSymbol().setSymbolClass(SQLQuerySymbolClass.FUNCTION);
                name.setOrigin(origin);
                return SQLQueryExprType.UNKNOWN;
            }
        }

        List<? extends DBSObject> candidates = context.getConnection().findRealObjects(
            statistics.getMonitor(),
            RelationalObjectType.TYPE_PROCEDURE,
            this.procName.stringParts
        );

        List<CandidateProcedure> procs = new ArrayList<>(candidates.size());
        try {
            for (DBSObject candidate : candidates) {
                DBSObject targetObj = SQLQueryConnectionContext.expandAliases(statistics.getMonitor(), candidate);
                if (targetObj instanceof DBSProcedure p) {
                    procs.add(prepareFunctionApplication(this, candidate, p, statistics));
                }
            }
        } catch (DBException ex) {
            statistics.appendError(this.procName.syntaxNode, "Failed to obtain function information", ex);
            return SQLQueryExprType.UNKNOWN;
        }

        CandidateProcedure proc;
        if (procs.isEmpty()) {
            proc = null;
        } else if (procs.size() == 1) {
            proc = procs.getFirst();
        } else {
            CandidateProcedure firstMatch = procs.stream().filter(p -> CommonUtils.isEmpty(p.validationErrors)).findFirst().orElse(null);
            long totalOkMatches = procs.stream().filter(p -> CommonUtils.isEmpty(p.validationErrors)).count();
            if (procs.stream().allMatch(CandidateProcedure::checked)) {
                if (firstMatch != null && totalOkMatches == 1) {
                    proc = firstMatch; // only one overload with no errors, take it
                } else {
                    proc = null; // cannot decide, so ignore them all
                }
            } else {
                proc = null;
            }
            if (proc == null) {
                this.procName.parts.getLast().getSymbol().setSymbolClass(SQLQuerySymbolClass.FUNCTION);
                if (this.procName.parts.size() > 1) {
                    SQLQuerySemanticUtils.performPartialResolution(
                        context.getRowsSources(),
                        statistics,
                        this.procName.trimEnd(),
                        origin,
                        SQLQuerySymbolOrigin.DbObjectFilterMode.FUNCTION,
                        SQLQuerySymbolClass.FUNCTION
                    );
                }
                return SQLQueryExprType.UNKNOWN;
            }
        }

        this.procedure = proc == null ? null : proc.procedure;

        if (this.procedure != null) {
            SQLQuerySemanticUtils.setNamePartsDefinition(
                context.getRowsSources(),
                this.procName,
                proc.referenceTarget,
                SQLQuerySymbolClass.FUNCTION,
                origin,
                SQLQuerySymbolOrigin.DbObjectFilterMode.FUNCTION
            );

            if (proc.validationErrors != null) {
                proc.validationErrors.forEach(Runnable::run);
            }

            SQLQueryExprType resultType = null;
            try {
                if (proc.results != null) {
                    if (proc.results.size() == 1) {
                        resultType = SQLQueryExprType.forTypedObject(
                            statistics.getMonitor(),
                            proc.results.getFirst().getParameterType(),
                            SQLQuerySymbolClass.FUNCTION
                        );
                    } else if (proc.results.size() > 1 && proc.results.getFirst().getParameterKind() == DBSProcedureParameterKind.TABLE) {
                        Map<String, SQLQueryExprType> fields = new HashMap<>(proc.results.size());
                        for (DBSProcedureParameter ret : proc.results) {
                            SQLQueryExprType fieldType = SQLQueryExprType.forTypedObject(
                                statistics.getMonitor(),
                                ret.getParameterType(),
                                SQLQuerySymbolClass.COMPOSITE_FIELD
                            );
                            fields.put(ret.getName(), fieldType);
                        }
                        SQLQuerySymbolDefinition declarator = new SQLQuerySymbolByDbObjectDefinition(
                            this.procedure,
                            SQLQuerySymbolClass.FUNCTION
                        );
                        resultType = SQLQueryExprType.forSynthesizedArray(
                            this.procName.getNameString() + ":resultTable",
                            declarator,
                            SQLQueryExprType.forSynthesizedComposite(
                                this.procName.getNameString() + ":resultRow",
                                this.procedure.getDataSource(),
                                declarator,
                                fields
                            )
                        );
                    }
                }
                if (resultType == null && proc.returnType != null) {
                    resultType = SQLQueryExprType.forTypedObject(
                        statistics.getMonitor(),
                        proc.returnType,
                        SQLQuerySymbolClass.FUNCTION
                    );
                }
            } catch (DBException e) {
                statistics.appendError(this.procName.syntaxNode, this.procName.getNameString() + " failed to obtain function info", e);
            } finally {
                if (resultType == null) {
                    resultType = SQLQueryExprType.UNKNOWN;
                }
            }
            return resultType;
        } else {
            SQLQuerySymbolClass tableSymbolClass = statistics.isTreatErrorsAsWarnings()
                ? SQLQuerySymbolClass.FUNCTION
                : SQLQuerySymbolClass.ERROR;
            SQLQuerySemanticUtils.performPartialResolution(
                context.getRowsSources(),
                statistics,
                this.procName,
                origin,
                SQLQuerySymbolOrigin.DbObjectFilterMode.FUNCTION,
                tableSymbolClass
            );
            if (candidates.isEmpty()) {
                statistics.appendError(this.procName.syntaxNode, "Function " + this.procName.getNameString() + " not found");
            }
            return SQLQueryExprType.UNKNOWN;
        }
    }

    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @Nullable T arg) {
        return visitor.visitValueFunctionExpr(this, arg);
    }

    private record CandidateProcedure(
        @NotNull
        DBSObject referenceTarget,
        @NotNull
        DBSProcedure procedure,

        @Nullable
        List<DBSProcedureParameter> arguments,
        @Nullable
        List<DBSProcedureParameter> results,
        @Nullable
        DBSTypedObject returnType,

        boolean checked,
        @Nullable
        List<Runnable> validationErrors
    ) {
    }

    @NotNull
    private static CandidateProcedure prepareFunctionApplication(
        @NotNull SQLQueryValueFunctionExpression callExpr,
        @NotNull DBSObject referenceTarget,
        @NotNull DBSProcedure procedure,
        @NotNull SQLQueryRecognitionContext statistics
    ) throws DBException {

        DBSTypedObject returnType = procedure.getReturnType(statistics.getMonitor());
        List<DBSProcedureParameter> arguments;
        List<DBSProcedureParameter> results;
        List<Runnable> errors = null;
        boolean checked;

        Collection<? extends DBSProcedureParameter> params = procedure.getParameters(statistics.getMonitor());
        if (params != null) {
            arguments = new ArrayList<>(params.size());
            results = new ArrayList<>(params.size());

            for (DBSProcedureParameter param : params) {
                switch (param.getParameterKind()) {
                    case IN:
                    case OUT:
                    case INOUT:
                        arguments.add(param);
                        break;
                    case RETURN:
                    case RESULTSET:
                    case TABLE:
                        results.add(param);
                        break;
                    default:
                }
            }
        } else {
            arguments = null;
            results = null;
        }

        if (arguments != null && callExpr.hasUnambiguousArgumentList()) {
            if (arguments.size() != callExpr.operands.size()) {
                errors = noteError(
                    errors, callExpr.getSyntaxNode(),
                    "Illegal amount of arguments: given " + callExpr.operands.size() + " while expected " + arguments.size(),
                    statistics
                );
            }
            for (int i = 0; i < arguments.size() && i < callExpr.operands.size(); i++) {
                SQLQueryExprType srcType = callExpr.operands.get(i).type;
                DBSTypedObject tgtType = arguments.get(i).getParameterType();
                DBPDataKind src = srcType.getDataKind();
                DBPDataKind tgt = tgtType.getDataKind();
                boolean comparable = !(
                    src == DBPDataKind.UNKNOWN || src == DBPDataKind.ANY ||
                    tgt == DBPDataKind.UNKNOWN || tgt == DBPDataKind.ANY
                );
                if (comparable && !DBPDataKind.canConsume(src, tgt)) {
                    errors = noteError(
                        errors, callExpr.operands.get(i).getSyntaxNode(),
                        "Inconsistent parameter type: expected " + tgtType.getFullTypeName() + " while given "
                            + srcType.getDisplayName(),
                        statistics
                    );
                }
            }
            checked = true;
        } else {
            checked = false;
        }

        return new CandidateProcedure(
            referenceTarget,
            procedure,
            arguments,
            results,
            returnType,
            checked,
            errors
        );
    }

    @NotNull
    private static List<Runnable> noteError(
        @Nullable List<Runnable> validationErrors,
        @NotNull STMTreeNode syntaxNode,
        @NotNull String message,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        if (validationErrors == null) {
            validationErrors = new ArrayList<>();
        }
        validationErrors.add(() -> statistics.appendError(syntaxNode, message));
        return validationErrors;
    }
}
