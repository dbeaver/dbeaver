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
package org.jkiss.dbeaver.model.sql.semantics.model.statements;

import org.antlr.v4.runtime.tree.ErrorNode;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.impl.struct.RelationalObjectType;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryModelRecognizer;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryModelContent;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.sql.semantics.model.ddl.SQLQueryObjectDataModel;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueExpression;
import org.jkiss.dbeaver.model.stm.STMTreeNode;
import org.jkiss.dbeaver.model.struct.DBSObjectType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * A statement with named objects or operands, but no ordinary query row source of its own.
 */
public final class SQLQueryAuxiliaryStatementModel extends SQLQueryModelContent {
    public enum Kind {
        GRANT, REVOKE, ALTER_DEFAULT_PRIVILEGES, SET_SESSION_AUTHORIZATION,
        SHOW_TABLES, SHOW_COLUMNS, SHOW_INDEX, SHOW_DATABASES, SHOW_SCHEMAS, SHOW_CREATE_TABLE, SHOW_CREATE_VIEW, SHOW_GRANTS, SHOW_SETTING,
        TRUNCATE, CREATE_INDEX, CREATE_SYNONYM
    }

    /** Written access-control details, independent of whether the targets bind to database metadata. */
    public record Access(
        @NotNull AccessAction action,
        @Nullable AccessSubject subject,
        @NotNull List<Grantee> grantees,
        @Nullable String grantor,
        @Nullable AccessOption option,
        @Nullable RevokeBehavior revokeBehavior,
        @Nullable DefaultPrivilegesScope defaults
    ) {
        public Access {
            grantees = List.copyOf(grantees);
        }
    }

    public enum AccessAction { GRANT, REVOKE }

    public enum RevokeBehavior { CASCADE, RESTRICT }

    public enum RoleOptionKind { ADMIN, INHERIT, SET }

    public enum RoleOptionValue { OPTION, TRUE, FALSE }

    public enum DefaultPrincipalKind { ROLE, USER }

    public enum RoutineArgumentMode { IN, OUT, INOUT, VARIADIC }

    public enum PrivilegeKind {
        ALL, ALTER, ALTER_SYSTEM, SELECT, INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER, CREATE,
        TEMPORARY, EXECUTE, SET, DROP, MAINTAIN, USAGE, CONNECT
    }

    public enum AccessObjectKind {
        TABLE, VIEW, SEQUENCE, DATABASE, LANGUAGE, SCHEMA, TYPE, FOREIGN_DATA_WRAPPER, FOREIGN_SERVER,
        DOMAIN, PARAMETER, TABLESPACE, FUNCTION, PROCEDURE, ROUTINE
    }

    public enum ObjectCategory { TABLES, SEQUENCES, FUNCTIONS, PROCEDURES, ROUTINES, TYPES, SCHEMAS, LARGE_OBJECTS }

    /** A written grant or role option, interpreted in the context of its action. */
    public sealed interface AccessOption permits GrantOption, RoleOption {}

    public record GrantOption() implements AccessOption {}

    public record RoleOption(@NotNull RoleOptionKind kind, @NotNull RoleOptionValue value) implements AccessOption {}

    public record Grantee(@NotNull String name, boolean group) {}

    public record DefaultPrivilegesScope(
        @Nullable DefaultPrincipalKind principalKind,
        @NotNull List<String> principals,
        @NotNull List<String> schemas
    ) {
        public DefaultPrivilegesScope {
            principals = List.copyOf(principals);
            schemas = List.copyOf(schemas);
        }
    }

    /** Roles being granted or revoked, or privileges on objects. */
    public sealed interface AccessSubject permits RoleMembership, ObjectPrivileges {}

    public record RoleMembership(@NotNull List<String> roles) implements AccessSubject {
        public RoleMembership {
            roles = List.copyOf(roles);
        }
    }

    public record ObjectPrivileges(@NotNull List<Privilege> privileges, @NotNull List<PrivilegeTarget> targets) implements AccessSubject {
        public ObjectPrivileges {
            privileges = List.copyOf(privileges);
            targets = List.copyOf(targets);
        }
    }

    public record Privilege(@NotNull PrivilegeKind kind, @NotNull List<String> columns) {
        public Privilege {
            columns = List.copyOf(columns);
        }
    }

    /** A written target; not all targets denote an individually resolvable metadata object. */
    public sealed interface PrivilegeTarget
        permits NamedTarget, NamespaceWildcard, GlobalWildcard, AllInSchemaTarget, LargeObjectTarget, DefaultTarget {}

    public record NamedTarget(
        @NotNull String writtenName,
        @Nullable AccessObjectKind explicitKind,
        @Nullable RoutineSignature signature,
        @Nullable SQLQueryObjectDataModel reference
    ) implements PrivilegeTarget {}

    public record RoutineSignature(@NotNull List<RoutineArgument> arguments) {
        public RoutineSignature {
            arguments = List.copyOf(arguments);
        }
    }

    public record RoutineArgument(@Nullable RoutineArgumentMode mode, @Nullable String name, @NotNull String type) {}

    public record NamespaceWildcard(
        @NotNull String writtenNamespace,
        @Nullable SQLQueryObjectDataModel reference
    ) implements PrivilegeTarget {}

    public record GlobalWildcard() implements PrivilegeTarget {}

    public record AllInSchemaTarget(
        @NotNull ObjectCategory category, @NotNull String writtenSchema, @Nullable SQLQueryObjectDataModel reference
    ) implements PrivilegeTarget {}

    public record LargeObjectTarget(@NotNull String writtenId) implements PrivilegeTarget {}

    public record DefaultTarget(@NotNull ObjectCategory category) implements PrivilegeTarget {}

    @NotNull
    private final Kind kind;
    @NotNull
    private final List<SQLQueryObjectDataModel> objectReferences;
    @Nullable
    private final Access access;
    @Nullable
    private final STMTreeNode authorizationValue;
    @Nullable
    private final SQLQueryValueExpression filter;

    private SQLQueryAuxiliaryStatementModel(
        @NotNull STMTreeNode syntax,
        @NotNull Kind kind,
        @NotNull List<SQLQueryObjectDataModel> objectReferences,
        @Nullable Access access,
        @Nullable STMTreeNode authorizationValue,
        @Nullable SQLQueryValueExpression filter
    ) {
        super(syntax.getRealInterval(), syntax, filter);
        this.kind = kind;
        this.objectReferences = List.copyOf(objectReferences);
        this.access = access;
        this.authorizationValue = authorizationValue;
        this.filter = filter;
        this.objectReferences.forEach(this::registerSubnode);
    }

    @NotNull
    public Kind getKind() {
        return this.kind;
    }

    @NotNull
    public List<SQLQueryObjectDataModel> getObjectReferences() {
        return this.objectReferences;
    }

    @Nullable
    public Access getAccess() {
        return this.access;
    }

    @Nullable
    public STMTreeNode getAuthorizationValue() {
        return this.authorizationValue;
    }

    @Nullable
    public STMTreeNode getGrantsPrincipal() {
        return this.getSyntaxNode() instanceof SQLStandardParser.ShowStatementContext show && show.showGrants() != null
            ? show.showGrants().authorizationIdentifier() : null;
    }

    @Nullable
    public SQLQueryValueExpression getFilter() {
        return this.filter;
    }

    @NotNull
    public static SQLQueryAuxiliaryStatementModel recognizeAccess(
        @NotNull SQLQueryModelRecognizer recognizer,
        @NotNull SQLStandardParser.SqlAccessControlStatementContext statement
    ) {
        var defaults = statement.alterDefaultPrivilegesStatement();
        var grant = defaults == null ? statement.accessGrantStatement() : defaults.accessGrantStatement();
        var revoke = defaults == null ? statement.accessRevokeStatement() : defaults.accessRevokeStatement();
        var references = new ArrayList<SQLQueryObjectDataModel>();
        Access access = null;
        if (grant != null || revoke != null) {
            var privileges = grant != null ? grant.accessObjectPrivileges() : revoke.accessObjectPrivileges();
            var roles = grant != null ? grant.accessRoleList() : revoke.accessRoleList();
            var granteeList = grant != null ? grant.accessGranteeList() : revoke.accessGranteeList();
            var grantor = grant != null ? grant.accessGrantor() : revoke.accessGrantor();
            List<Grantee> grantees = new ArrayList<>();
            if (granteeList != null) {
                for (var grantee : granteeList.accessGrantee()) {
                    String name = writtenText(grantee.accessName());
                    if (name != null) {
                        grantees.add(new Grantee(name, grantee.GROUP() != null));
                    }
                }
            }
            access = new Access(
                grant != null ? AccessAction.GRANT : AccessAction.REVOKE,
                privileges != null ? recognizePrivileges(recognizer, references, privileges)
                    : roles == null ? null : new RoleMembership(writtenNames(roles.accessName())),
                grantees,
                grantor == null ? null : writtenText(grantor.accessName()),
                recognizeAccessOption(grant, revoke),
                revoke == null ? null : keyword(RevokeBehavior.class, revoke.accessRevokeBehavior()),
                recognizeDefaultScope(defaults)
            );
        }
        Kind kind = defaults != null ? Kind.ALTER_DEFAULT_PRIVILEGES : grant != null ? Kind.GRANT : Kind.REVOKE;
        return new SQLQueryAuxiliaryStatementModel(statement, kind, references, access, null, null);
    }

    @NotNull
    private static ObjectPrivileges recognizePrivileges(
        @NotNull SQLQueryModelRecognizer recognizer,
        @NotNull List<SQLQueryObjectDataModel> references,
        @NotNull SQLStandardParser.AccessObjectPrivilegesContext syntax
    ) {
        List<Privilege> privileges = new ArrayList<>();
        if (syntax.accessPrivilegeList() != null) {
            for (var privilege : syntax.accessPrivilegeList().accessPrivilege()) {
                var kind = privilege.accessPrivilegeKind();
                PrivilegeKind value = kind == null ? null
                    : kind.ALL() != null ? PrivilegeKind.ALL
                    : kind.SYSTEM() != null ? PrivilegeKind.ALTER_SYSTEM
                    : kind.TEMP() != null ? PrivilegeKind.TEMPORARY
                    : keyword(PrivilegeKind.class, kind);
                if (value != null) {
                    var columns = privilege.accessPrivilegeColumns();
                    privileges.add(new Privilege(value, columns == null ? List.of() : writtenNames(columns.accessName())));
                }
            }
        }
        List<PrivilegeTarget> targets = new ArrayList<>();
        var target = syntax.accessPrivilegeTarget();
        if (target == null) {
            ObjectCategory category = keyword(ObjectCategory.class, syntax.accessDefaultTarget());
            if (category != null) {
                targets.add(new DefaultTarget(category));
            }
        } else if (target.accessNamedTarget() instanceof SQLStandardParser.AccessNamedTargetContext named) {
            var kind = named.accessNamedTargetKind();
            AccessObjectKind explicitKind = kind == null ? null
                : kind.WRAPPER() != null ? AccessObjectKind.FOREIGN_DATA_WRAPPER
                : kind.SERVER() != null ? AccessObjectKind.FOREIGN_SERVER
                : keyword(AccessObjectKind.class, kind);
            DBSObjectType type = kind == null
                ? (privileges.stream().anyMatch(privilege -> privilege.kind() == PrivilegeKind.EXECUTE)
                    ? RelationalObjectType.TYPE_PROCEDURE : RelationalObjectType.TYPE_TABLE)
                : referenceType(explicitKind);
            Set<DBSObjectType> alternatives = kind == null && type == RelationalObjectType.TYPE_TABLE
                ? Set.of(RelationalObjectType.TYPE_VIEW) : Set.of();
            for (var item : named.accessNamedTargetItem()) {
                if (item.accessWildcardTarget() instanceof SQLStandardParser.AccessWildcardTargetContext wildcard) {
                    var namespace = wildcard.qualifiedName();
                    String written = writtenText(namespace);
                    if (written != null) {
                        targets.add(new NamespaceWildcard(written, addReference(recognizer, references, namespace,
                            RelationalObjectType.TYPE_CATALOG, RelationalObjectType.TYPE_SCHEMA)));
                    } else if (namespace == null && wildcard.Asterisk().size() == 2 && !wildcard.hasErrorChildren()) {
                        targets.add(new GlobalWildcard());
                    }
                } else {
                    var name = item.accessObjectName();
                    String written = writtenText(name);
                    if (written != null) {
                        var reference = type == null ? null : addReference(recognizer, references, name, type, alternatives);
                        targets.add(new NamedTarget(written, explicitKind, null, reference));
                    }
                }
            }
        } else if (target.accessAllInSchemaTarget() instanceof SQLStandardParser.AccessAllInSchemaTargetContext all) {
            ObjectCategory category = keyword(ObjectCategory.class, all.accessAllInSchemaKind());
            for (var name : all.accessObjectName()) {
                String written = writtenText(name);
                if (written != null && category != null) {
                    targets.add(new AllInSchemaTarget(category, written,
                        addReference(recognizer, references, name, RelationalObjectType.TYPE_SCHEMA)));
                }
            }
        } else if (target.accessRoutineTarget() instanceof SQLStandardParser.AccessRoutineTargetContext routines) {
            AccessObjectKind kind = keyword(AccessObjectKind.class, routines.accessRoutineKind());
            for (var routine : routines.accessRoutineReference()) {
                var signature = routine.accessRoutineSignature();
                String written = writtenText(routine);
                if (written != null) {
                    if (signature != null) {
                        int nameEnd = signature.getRealInterval().a - routine.getRealInterval().a;
                        if (nameEnd < 0 || nameEnd > written.length()) {
                            continue;
                        }
                        written = written.substring(0, nameEnd).stripTrailing();
                    }
                    if (!written.isBlank()) {
                        targets.add(new NamedTarget(written, kind, recognizeSignature(signature),
                            addReference(recognizer, references, routine, RelationalObjectType.TYPE_PROCEDURE)));
                    }
                }
            }
        } else if (target.accessLargeObjectTarget() instanceof SQLStandardParser.AccessLargeObjectTargetContext large) {
            for (var id : large.UnsignedInteger()) {
                if (!(id instanceof ErrorNode)) {
                    targets.add(new LargeObjectTarget(id.getText()));
                }
            }
        }
        return new ObjectPrivileges(privileges, targets);
    }

    @Nullable
    private static DBSObjectType referenceType(@Nullable AccessObjectKind kind) {
        return switch (kind) {
            case TABLE -> RelationalObjectType.TYPE_TABLE;
            case VIEW -> RelationalObjectType.TYPE_VIEW;
            case SCHEMA -> RelationalObjectType.TYPE_SCHEMA;
            case DATABASE -> RelationalObjectType.TYPE_CATALOG;
            case SEQUENCE -> RelationalObjectType.TYPE_SEQUENCE;
            case TYPE, DOMAIN -> RelationalObjectType.TYPE_DATA_TYPE;
            case null, default -> null;
        };
    }

    @Nullable
    private static RoutineSignature recognizeSignature(@Nullable SQLStandardParser.AccessRoutineSignatureContext signature) {
        if (signature == null) {
            return null;
        }
        List<RoutineArgument> arguments = new ArrayList<>();
        for (var argument : signature.accessRoutineArgument()) {
            String type = writtenText(argument.accessRoutineArgumentType());
            if (type != null) {
                arguments.add(new RoutineArgument(keyword(RoutineArgumentMode.class, argument.accessRoutineArgumentMode()),
                    writtenText(argument.accessRoutineArgumentName()), type));
            }
        }
        return new RoutineSignature(arguments);
    }

    @Nullable
    private static AccessOption recognizeAccessOption(
        @Nullable SQLStandardParser.AccessGrantStatementContext grant,
        @Nullable SQLStandardParser.AccessRevokeStatementContext revoke
    ) {
        if (grant != null) {
            if (grant.accessGrantOption() != null) {
                return new GrantOption();
            }
            var option = grant.accessRoleGrantOption();
            if (option != null) {
                RoleOptionKind kind = keyword(RoleOptionKind.class, option.accessRoleOptionKind());
                if (kind != null) {
                    if (option.TRUE() != null) {
                        return new RoleOption(kind, RoleOptionValue.TRUE);
                    }
                    if (option.FALSE() != null) {
                        return new RoleOption(kind, RoleOptionValue.FALSE);
                    }
                    if (option.OPTION() != null) {
                        return new RoleOption(kind, RoleOptionValue.OPTION);
                    }
                }
            }
        } else if (revoke != null) {
            if (revoke.accessRevokeGrantOption() != null) {
                return new GrantOption();
            }
            var option = revoke.accessRevokeRoleOption();
            RoleOptionKind kind = option == null ? null : keyword(RoleOptionKind.class, option.accessRoleOptionKind());
            if (kind != null && option.OPTION() != null) {
                return new RoleOption(kind, RoleOptionValue.OPTION);
            }
        }
        return null;
    }

    @Nullable
    private static DefaultPrivilegesScope recognizeDefaultScope(
        @Nullable SQLStandardParser.AlterDefaultPrivilegesStatementContext defaults
    ) {
        if (defaults == null) {
            return null;
        }
        var roles = defaults.accessDefaultRoleClause();
        var schemas = defaults.accessDefaultSchemaClause();
        return new DefaultPrivilegesScope(
            roles == null ? null
                : roles.USER() != null ? DefaultPrincipalKind.USER
                : roles.ROLE() != null ? DefaultPrincipalKind.ROLE : null,
            roles == null || roles.accessRoleList() == null ? List.of() : writtenNames(roles.accessRoleList().accessName()),
            schemas == null || schemas.accessRoleList() == null ? List.of() : writtenNames(schemas.accessRoleList().accessName())
        );
    }

    @Nullable
    private static <E extends Enum<E>> E keyword(@NotNull Class<E> type, @Nullable STMTreeNode syntax) {
        if (syntax == null || syntax.hasErrorChildren() || syntax.findFirstNonErrorChild() == null) {
            return null;
        }
        String text = syntax.getText().toUpperCase(Locale.ROOT);
        if (text.equals("LARGEOBJECTS")) {
            text = "LARGE_OBJECTS";
        }
        for (E value : type.getEnumConstants()) {
            if (value.name().equals(text)) {
                return value;
            }
        }
        return null;
    }

    @Nullable
    private static String writtenText(@Nullable STMTreeNode syntax) {
        if (syntax == null || syntax.findFirstNonErrorChild() == null) {
            return null;
        }
        String text = syntax.getTextContent();
        return text.isBlank() ? null : text;
    }

    @NotNull
    private static List<String> writtenNames(@NotNull List<? extends STMTreeNode> names) {
        List<String> written = new ArrayList<>();
        for (var name : names) {
            String text = writtenText(name);
            if (text != null) {
                written.add(text);
            }
        }
        return written;
    }

    @NotNull
    public static SQLQueryAuxiliaryStatementModel recognizeAuthorization(
        @NotNull SQLStandardParser.SetSessionAuthorizationIdentifierStatementContext statement
    ) {
        STMTreeNode value = statement.valueSpecification() == null ? statement.identifier() : statement.valueSpecification();
        return new SQLQueryAuxiliaryStatementModel(statement, Kind.SET_SESSION_AUTHORIZATION, List.of(), null, value, null);
    }

    @NotNull
    public static SQLQueryAuxiliaryStatementModel recognizeShow(
        @NotNull SQLQueryModelRecognizer recognizer,
        @NotNull SQLStandardParser.ShowStatementContext statement
    ) {
        var references = new ArrayList<SQLQueryObjectDataModel>();
        Kind kind = Kind.SHOW_SETTING;
        SQLStandardParser.ShowTableFilterContext filter = null;
        if (statement.showTables() instanceof SQLStandardParser.ShowTablesContext tables) {
            kind = Kind.SHOW_TABLES;
            if (tables.showDatabase() != null) {
                addReference(recognizer, references, tables.showDatabase().qualifiedName(),
                    RelationalObjectType.TYPE_CATALOG, RelationalObjectType.TYPE_SCHEMA);
            }
            filter = tables.showTableFilter();
        } else if (statement.showColumns() instanceof SQLStandardParser.ShowColumnsContext columns) {
            kind = Kind.SHOW_COLUMNS;
            addReference(recognizer, references, columns.tableName(), RelationalObjectType.TYPE_TABLE, RelationalObjectType.TYPE_VIEW);
            filter = columns.showTableFilter();
        } else if (statement.showIndex() instanceof SQLStandardParser.ShowIndexContext indexes) {
            kind = Kind.SHOW_INDEX;
            addReference(recognizer, references, indexes.tableName(), RelationalObjectType.TYPE_TABLE);
        } else if (statement.showNamespaces() instanceof SQLStandardParser.ShowNamespacesContext namespaces) {
            kind = namespaces.DATABASES() != null ? Kind.SHOW_DATABASES : Kind.SHOW_SCHEMAS;
            filter = namespaces.showTableFilter();
        } else if (statement.showCreate() instanceof SQLStandardParser.ShowCreateContext create) {
            boolean view = create.VIEW() != null;
            kind = view ? Kind.SHOW_CREATE_VIEW : Kind.SHOW_CREATE_TABLE;
            addReference(recognizer, references, create.tableName(),
                view ? RelationalObjectType.TYPE_VIEW : RelationalObjectType.TYPE_TABLE);
        } else if (statement.showGrants() != null) {
            kind = Kind.SHOW_GRANTS;
        }
        STMTreeNode filterValue = filter == null ? null
            : filter.pattern() != null ? filter.pattern().characterValueExpression() : filter.valueExpression();
        return new SQLQueryAuxiliaryStatementModel(statement, kind, references, null, null,
            filterValue == null ? null : recognizer.collectValueExpression(filterValue, null));
    }

    @NotNull
    public static SQLQueryAuxiliaryStatementModel recognizeTruncate(
        @NotNull SQLQueryModelRecognizer recognizer,
        @NotNull SQLStandardParser.TruncateStatementContext statement
    ) {
        var references = new ArrayList<SQLQueryObjectDataModel>();
        for (var target : statement.truncateTarget()) {
            addReference(recognizer, references, target.tableName(), RelationalObjectType.TYPE_TABLE);
        }
        return new SQLQueryAuxiliaryStatementModel(statement, Kind.TRUNCATE, references, null, null, null);
    }

    @NotNull
    public static SQLQueryAuxiliaryStatementModel recognizeDdlReference(
        @NotNull SQLQueryModelRecognizer recognizer,
        @NotNull STMTreeNode statement,
        @NotNull Kind kind,
        @Nullable STMTreeNode target,
        @NotNull DBSObjectType type
    ) {
        var references = new ArrayList<SQLQueryObjectDataModel>();
        addReference(recognizer, references, target, type);
        return new SQLQueryAuxiliaryStatementModel(statement, kind, references, null, null, null);
    }

    @Nullable
    private static SQLQueryObjectDataModel addReference(
        @NotNull SQLQueryModelRecognizer recognizer,
        @NotNull List<SQLQueryObjectDataModel> references,
        @Nullable STMTreeNode syntax,
        @NotNull DBSObjectType type,
        @NotNull DBSObjectType... alternatives
    ) {
        return addReference(recognizer, references, syntax, type, Set.of(alternatives));
    }

    @Nullable
    private static SQLQueryObjectDataModel addReference(
        @NotNull SQLQueryModelRecognizer recognizer,
        @NotNull List<SQLQueryObjectDataModel> references,
        @Nullable STMTreeNode syntax,
        @NotNull DBSObjectType type,
        @NotNull Set<DBSObjectType> alternatives
    ) {
        var name = syntax == null ? null : recognizer.collectQualifiedName(syntax);
        if (name != null) {
            var reference = new SQLQueryObjectDataModel(syntax, name, type, Set.of(), alternatives);
            references.add(reference);
            return reference;
        }
        return null;
    }

    @Override
    public void resolveObjectAndRowsReferences(@NotNull SQLQueryRowsSourceContext context, @NotNull SQLQueryRecognitionContext statistics) {
        this.objectReferences.forEach(reference -> reference.resolveObjectAndRowsReferences(context, statistics));
        if (this.filter != null) {
            this.filter.resolveRowSources(context.resetAsUnresolved(), statistics);
        }
    }

    @Override
    public boolean tryResolveValueRelations(@NotNull SQLQueryRowsDataContext context, @NotNull SQLQueryRecognitionContext statistics) {
        // The metadata result's column shape is unknown; don't bind its names to the inspected table.
        return this.filter == null || this.filter.tryResolveValueRelations(
            context.getRowsSources().resetAsUnresolved().makeEmptyTuple(), statistics
        );
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @Nullable T arg) {
        return visitor.visitAuxiliaryStatement(this, arg);
    }
}
