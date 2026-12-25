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

package org.jkiss.dbeaver.ext.mysql.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.access.DBAPrivilegeGrant;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedureType;
import org.jkiss.utils.CommonUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * User privilege grant
 */
public class MySQLGrant implements DBSObject, DBAPrivilegeGrant {

    private static final Log log = Log.getLog(MySQLGrant.class);

    /**
     * Resolves a privilege name (as it appears in a SHOW GRANTS statement) to a model privilege.
     */
    @FunctionalInterface
    public interface PrivilegeResolver {
        @Nullable
        MySQLPrivilege resolve(@NotNull String privilegeName) throws DBException;
    }

    // A grant target part: a back-tick quoted identifier (a doubled back-tick inside is an escaped one) or a bare name/*
    private static final String IDENTIFIER_PATTERN = "(`(?:[^`]|``)+`|[^`\\s.]+)";
    public static final Pattern TABLE_GRANT_PATTERN = Pattern.compile(
        "GRANT\\s+(.+)\\s+ON\\s+" + IDENTIFIER_PATTERN + "\\." + IDENTIFIER_PATTERN + "\\s+TO\\s+",
        Pattern.CASE_INSENSITIVE);
    public static final Pattern PROCEDURE_GRANT_PATTERN = Pattern.compile(
        "GRANT\\s+(.+)\\s+ON\\s+(PROCEDURE|FUNCTION)\\s+" + IDENTIFIER_PATTERN + "\\." + IDENTIFIER_PATTERN + "\\s+TO\\s+",
        Pattern.CASE_INSENSITIVE);
    public static final Pattern GLOBAL_GRANT_PATTERN = Pattern.compile("GRANT\\s+(.+)\\s+ON\\s+(.+)\\s+TO\\s+", Pattern.CASE_INSENSITIVE);

    public enum ObjectType {
        TABLE,
        PROCEDURE,
        FUNCTION
    }

    private final MySQLUser user;
    private final List<MySQLPrivilege> privileges;
    @Nullable
    private final String catalogName;
    @Nullable
    private final String tableName;
    private boolean allPrivileges;
    private boolean grantOption;
    @NotNull
    private final ObjectType objectType;
    // Column-level privileges: privilege -> column names (original case, matched case-insensitively),
    // e.g. GRANT SELECT (col1, col2) ON db.tbl
    private final Map<MySQLPrivilege, Set<String>> columnPrivileges = new LinkedHashMap<>();

    public MySQLGrant(
        @NotNull MySQLUser user,
        @NotNull List<MySQLPrivilege> privileges,
        @Nullable String catalogName,
        @Nullable String tableName,
        boolean allPrivileges,
        boolean grantOption
    ) {
        this(user, privileges, catalogName, tableName, allPrivileges, grantOption, ObjectType.TABLE);
    }

    public MySQLGrant(
        @NotNull MySQLUser user,
        @NotNull List<MySQLPrivilege> privileges,
        @Nullable String catalogName,
        @Nullable String tableName,
        boolean allPrivileges,
        boolean grantOption,
        @NotNull ObjectType objectType
    ) {
        this.user = user;
        this.privileges = privileges;
        this.catalogName = catalogName;
        this.tableName = tableName;
        this.allPrivileges = allPrivileges;
        this.grantOption = grantOption;
        this.objectType = objectType;
    }

    @NotNull
    public ObjectType getObjectType() {
        return objectType;
    }

    @Nullable
    @Override
    public MySQLUser getParentObject() {
        return this.user;
    }

    @NotNull
    @Override
    public DBPDataSource getDataSource() {
        return this.user.getDataSource();
    }

    @NotNull
    @Override
    public String getName() {
        return getPrivilegeNames();
    }

    @Nullable
    @Override
    public String getDescription() {
        return null;
    }

    @Override
    public boolean isPersisted() {
        return true;
    }

    public MySQLUser getSubject(@NotNull DBRProgressMonitor monitor) {
        return user;
    }

    @Override
    public Object getObject(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (catalogName != null && !isAllCatalogs() && tableName != null && !isAllTables()) {
            MySQLCatalog catalog = user.getDataSource().getCatalog(catalogName);
            if (catalog != null) {
                if (objectType == ObjectType.TABLE) {
                    MySQLTableBase table = catalog.getTableCache().getObject(monitor, catalog, tableName);
                    if (table != null) {
                        return table;
                    }
                } else {
                    // A function and a procedure may share a name with each other or with a table.
                    for (MySQLProcedure routine : catalog.getProcedures(monitor)) {
                        if (matchesProcedure(routine)) {
                            return routine;
                        }
                    }
                }
            }
        }
        return catalogName + "." + tableName;
    }

    public MySQLPrivilege[] getPrivileges()
    {
        return privileges.toArray(new MySQLPrivilege[0]);
    }

    @Property(viewable = true, order = 1)
    public String getPrivilegeNames() {
        if (allPrivileges || columnPrivileges.isEmpty()) {
            return allPrivileges ? "ALL PRIVILEGES" : privileges.toString();
        }
        List<String> names = new ArrayList<>();
        for (MySQLPrivilege privilege : privileges) {
            names.add(privilege.getName());
        }
        columnPrivileges.forEach((privilege, columns) -> names.add(privilege.getName() + " (" + String.join(", ", columns) + ")"));
        return String.join(", ", names);
    }

    @Override
    public boolean isGranted() {
        return true;
    }

    public boolean isAllCatalogs()
    {
        return "*".equals(catalogName);
    }

    @Property(viewable = true, order = 10)
    @Nullable
    public String getCatalog()
    {
        return catalogName;
    }

    @Property(viewable = true, order = 11)
    @Nullable
    public String getTable()
    {
        return tableName;
    }

    public boolean isAllTables()
    {
        return "*".equals(tableName);
    }

    public boolean isAllPrivileges()
    {
        return allPrivileges;
    }

    public void addPrivilege(MySQLPrivilege privilege)
    {
        privileges.add(privilege);
    }

    public void removePrivilege(MySQLPrivilege privilege)
    {
        privileges.remove(privilege);
    }

    public boolean isGrantOption()
    {
        return grantOption;
    }

    public void setGrantOption(boolean grantOption)
    {
        this.grantOption = grantOption;
    }

    public boolean isEmpty() {
        return privileges.isEmpty() && columnPrivileges.isEmpty() && !isAllPrivileges() && !isGrantOption();
    }

    /**
     * Adds a column to the column list of the given privilege (GRANT priv (column) ON catalog.table).
     * The original case of the column name is preserved: the server matches column names
     * case-sensitively when revoking column privileges.
     */
    public void addColumnPrivilege(@NotNull MySQLPrivilege privilege, @NotNull String columnName) {
        Set<String> columns = columnPrivileges.computeIfAbsent(privilege, p -> new LinkedHashSet<>());
        if (findColumn(columns, columnName) == null) {
            columns.add(columnName);
        }
    }

    public void removeColumnPrivilege(@NotNull MySQLPrivilege privilege, @NotNull String columnName) {
        Set<String> columns = columnPrivileges.get(privilege);
        if (columns != null) {
            String existing = findColumn(columns, columnName);
            if (existing != null) {
                columns.remove(existing);
            }
            if (columns.isEmpty()) {
                columnPrivileges.remove(privilege);
            }
        }
    }

    public boolean hasColumnPrivilege(@NotNull MySQLPrivilege privilege, @NotNull String columnName) {
        Set<String> columns = columnPrivileges.get(privilege);
        return columns != null && findColumn(columns, columnName) != null;
    }

    @NotNull
    public Map<MySQLPrivilege, Set<String>> getColumnPrivileges() {
        return columnPrivileges;
    }

    /**
     * Returns true if any privilege of this grant is restricted to the given column.
     */
    public boolean hasColumnPrivileges(@NotNull String columnName) {
        for (Set<String> columns : columnPrivileges.values()) {
            if (findColumn(columns, columnName) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * The column name as stored in this grant for the privilege (its case may differ from the metadata name),
     * or {@code null} if the privilege isn't granted on the column. A column REVOKE must use the stored name.
     */
    @Nullable
    public String getStoredColumnName(@NotNull MySQLPrivilege privilege, @NotNull String columnName) {
        Set<String> columns = columnPrivileges.get(privilege);
        return columns == null ? null : findColumn(columns, columnName);
    }

    /** Case-insensitive lookup that returns the stored column name (with its original case). */
    @Nullable
    private static String findColumn(@NotNull Set<String> columns, @NotNull String columnName) {
        for (String column : columns) {
            if (column.equalsIgnoreCase(columnName)) {
                return column;
            }
        }
        return null;
    }

    /**
     * Returns true if the given catalog exists and it is comparable to this grant catalog
     * or the given catalog is empty, but the grant applies to all catalogs.
     * The grant catalog is a LIKE pattern only in a schema-level grant ({@code db.*}) with partial_revokes
     * disabled; as the qualifier of a table, column or routine grant MySQL takes it literally.
     */
    public boolean matches(@Nullable MySQLCatalog catalog) {
        if (catalog == null || CommonUtils.isEmpty(catalogName) || isAllCatalogs()) {
            return catalog == null && isAllCatalogs();
        }
        boolean caseSensitive = isCaseSensitiveNames();
        boolean schemaLevel = objectType == ObjectType.TABLE && isAllTables();
        if (!schemaLevel || isPartialRevokes()) {
            return caseSensitive ? catalog.getName().equals(catalogName) : catalog.getName().equalsIgnoreCase(catalogName);
        }
        return caseSensitive
            ? Pattern.compile(SQLUtils.makeLikePattern(catalogName)).matcher(catalog.getName()).matches()
            : SQLUtils.matchesLike(catalog.getName(), catalogName);
    }

    /** A schema pattern can cover other schemas, so it is never an editable grant of a single schema. */
    public boolean isSchemaPattern() {
        if (objectType != ObjectType.TABLE || !isAllTables() || catalogName == null || isPartialRevokes()) {
            return false;
        }
        for (int i = 0; i < catalogName.length(); i++) {
            char ch = catalogName.charAt(i);
            if (ch == '\\') {
                i++;
            } else if (ch == '%' || ch == '_') {
                return true;
            }
        }
        return false;
    }

    public boolean matchesDirectly(@Nullable MySQLCatalog catalog) {
        return matches(catalog) && !isSchemaPattern();
    }

    /**
     * Selects a direct grant to edit. When table and column grants are stored separately, prefer
     * the row holding the privilege. A matching schema pattern must never become the fallback.
     */
    @Nullable
    public static MySQLGrant findDirectGrant(
        @NotNull Collection<MySQLGrant> grants,
        @Nullable MySQLCatalog catalog,
        @Nullable MySQLTableBase table,
        @Nullable MySQLProcedure procedure,
        @Nullable String column,
        @NotNull MySQLPrivilege privilege
    ) {
        MySQLGrant fallback = null;
        for (MySQLGrant grant : grants) {
            boolean matchesObject = procedure == null ? grant.matches(table) : grant.matchesProcedure(procedure);
            if (!matchesObject || !grant.matchesDirectly(catalog)) {
                continue;
            }
            boolean holdsPrivilege = privilege.isGrantOption()
                ? grant.isGrantOption()
                : column == null
                    ? grant.isAllPrivileges() || grant.privileges.contains(privilege)
                    : grant.hasColumnPrivilege(privilege, column);
            if (holdsPrivilege) {
                return grant;
            }
            if (fallback == null) {
                fallback = grant;
            }
        }
        return fallback;
    }

    public boolean matches(@Nullable MySQLTableBase table) {
        if (objectType != ObjectType.TABLE) {
            return false;
        }
        if (table == null) {
            return isAllTables();
        }
        return isCaseSensitiveNames() ? table.getName().equals(tableName) : table.getName().equalsIgnoreCase(tableName);
    }

    /**
     * With partial_revokes enabled MySQL takes {@code %} and {@code _} in schema names of grants literally.
     */
    private boolean isPartialRevokes() {
        MySQLDataSource dataSource = user.getDataSource();
        return dataSource != null && dataSource.isPartialRevokes();
    }

    /**
     * With {@code lower_case_table_names=0} schema and table names are case-sensitive, so e.g. grants
     * on {@code Foo} and {@code foo} are distinct. Routine names are always case-insensitive in MySQL.
     */
    private boolean isCaseSensitiveNames() {
        MySQLDataSource dataSource = user.getDataSource();
        // The MySQL dialect derives this from lower_case_table_names (same check as the catalog cache)
        return dataSource != null && dataSource.getSQLDialect() != null
            && !dataSource.getSQLDialect().useCaseInsensitiveNameLookup();
    }

    /**
     * Returns true if this is a routine grant and the given procedure/function is its target.
     */
    public boolean matchesProcedure(@Nullable MySQLProcedure procedure) {
        if (procedure == null || objectType == ObjectType.TABLE) {
            return false;
        }
        ObjectType procedureType = procedure.getProcedureType() == DBSProcedureType.FUNCTION ? ObjectType.FUNCTION : ObjectType.PROCEDURE;
        return objectType == procedureType && procedure.getName().equalsIgnoreCase(tableName);
    }

    public boolean hasNonAdminPrivileges() {
        for (MySQLPrivilege priv : privileges) {
            if (priv.isApplicableToDatabase()) {
                return true;
            }
        }
        // Column-only grants (GRANT SELECT (col) ON ...) keep their privileges in the column map,
        // so they must be counted here or the grant would be treated as empty and dropped.
        for (MySQLPrivilege priv : columnPrivileges.keySet()) {
            if (priv.getKind() != MySQLPrivilege.Kind.ADMIN) {
                return true;
            }
        }
        return false;
    }

    /**
     * Parses a single {@code SHOW GRANTS} line into a grant for the given user.
     *
     * @return the parsed grant, or {@code null} if the line is not a recognizable GRANT statement.
     */
    @Nullable
    public static MySQLGrant parseGrant(
        @NotNull MySQLUser user,
        @NotNull String rawGrant,
        @NotNull PrivilegeResolver resolver
    ) throws DBException {
        // Keep the original case: object/column names are needed verbatim for generated REVOKE statements
        String grantString = rawGrant.trim();
        boolean grantOption = grantString.toUpperCase(Locale.ENGLISH).endsWith(" WITH GRANT OPTION");

        String privString;
        String catalog = null;
        String table = null;
        ObjectType objectType = ObjectType.TABLE;
        Matcher matcher = PROCEDURE_GRANT_PATTERN.matcher(grantString);
        if (matcher.find()) {
            privString = matcher.group(1);
            objectType = "FUNCTION".equalsIgnoreCase(matcher.group(2)) ? ObjectType.FUNCTION : ObjectType.PROCEDURE;
            catalog = unquoteIdentifier(matcher.group(3));
            table = unquoteIdentifier(matcher.group(4));
        } else if ((matcher = TABLE_GRANT_PATTERN.matcher(grantString)).find()) {
            privString = matcher.group(1);
            catalog = unquoteIdentifier(matcher.group(2));
            table = unquoteIdentifier(matcher.group(3));
        } else if ((matcher = GLOBAL_GRANT_PATTERN.matcher(grantString)).find()) {
            privString = matcher.group(1);
        } else {
            log.debug("Skipping unsupported SHOW GRANTS statement");
            return null;
        }

        List<MySQLPrivilege> privileges = new ArrayList<>();
        Map<MySQLPrivilege, List<String>> columnPrivs = new LinkedHashMap<>();
        boolean allPrivilegesFlag = false;
        for (String token : splitPrivileges(privString)) {
            String privName = token.trim();
            if (privName.isEmpty()) {
                continue;
            }
            String columnsPart = null;
            int parenIdx = privName.indexOf('(');
            if (parenIdx >= 0 && privName.endsWith(")")) {
                columnsPart = privName.substring(parenIdx + 1, privName.length() - 1);
                privName = privName.substring(0, parenIdx).trim();
            }
            if (privName.equalsIgnoreCase(MySQLPrivilege.ALL_PRIVILEGES)) {
                allPrivilegesFlag = true;
                continue;
            }
            MySQLPrivilege priv = resolver.resolve(privName);
            if (priv == null) {
                log.warn("Can't find privilege '" + privName + "'");
            } else if (columnsPart == null) {
                privileges.add(priv);
            } else {
                columnPrivs.computeIfAbsent(priv, p -> new ArrayList<>()).addAll(parseColumnList(columnsPart));
            }
        }

        MySQLGrant grant = new MySQLGrant(user, privileges, catalog, table, allPrivilegesFlag, grantOption, objectType);
        for (Map.Entry<MySQLPrivilege, List<String>> entry : columnPrivs.entrySet()) {
            for (String column : entry.getValue()) {
                grant.addColumnPrivilege(entry.getKey(), column);
            }
        }
        return grant;
    }

    /**
     * Splits a privilege list on top-level commas, keeping column lists such as
     * {@code SELECT (col1, col2)} intact (commas inside parentheses are not separators).
     * Parentheses and commas inside back-tick quoted column names are part of the name;
     * a doubled back-tick ({@code ``}) inside quotes is an escaped back-tick.
     */
    @NotNull
    static List<String> splitPrivileges(@NotNull String privString) {
        List<String> tokens = new ArrayList<>();
        int depth = 0;
        int start = 0;
        boolean quoted = false;
        for (int i = 0; i < privString.length(); i++) {
            char c = privString.charAt(i);
            if (c == '`') {
                if (quoted && i + 1 < privString.length() && privString.charAt(i + 1) == '`') {
                    i++;
                } else {
                    quoted = !quoted;
                }
            } else if (quoted) {
                continue;
            } else if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
            } else if (c == ',' && depth == 0) {
                tokens.add(privString.substring(start, i));
                start = i + 1;
            }
        }
        tokens.add(privString.substring(start));
        return tokens;
    }

    /**
     * Strips back-tick quotes from a grant target part and unescapes doubled back-ticks;
     * a bare name (or {@code *}) is returned as is.
     */
    @NotNull
    static String unquoteIdentifier(@NotNull String identifier) {
        if (identifier.length() >= 2 && identifier.startsWith("`") && identifier.endsWith("`")) {
            return identifier.substring(1, identifier.length() - 1).replace("``", "`");
        }
        return identifier;
    }

    /**
     * Parses a column list such as {@code `col1`, `col2`} from a column-level grant. Handles
     * back-tick quoting: commas inside quotes are not separators, and a doubled back-tick inside a
     * quoted identifier ({@code ``}) is an escaped back-tick.
     */
    @NotNull
    static List<String> parseColumnList(@NotNull String columnsPart) {
        List<String> columns = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < columnsPart.length(); i++) {
            char c = columnsPart.charAt(i);
            if (c == '`') {
                if (quoted && i + 1 < columnsPart.length() && columnsPart.charAt(i + 1) == '`') {
                    current.append('`');
                    i++;
                } else {
                    quoted = !quoted;
                }
            } else if (c == ',' && !quoted) {
                addColumn(columns, current);
                current.setLength(0);
            } else if (quoted || !Character.isWhitespace(c)) {
                // Whitespace around names is a separator; inside back-ticks it belongs to the name
                current.append(c);
            }
        }
        addColumn(columns, current);
        return columns;
    }

    private static void addColumn(@NotNull List<String> columns, @NotNull StringBuilder value) {
        if (!value.isEmpty()) {
            columns.add(value.toString());
        }
    }

    /**
     * Replaces the {@code ALL PRIVILEGES} flag by the explicit privileges it stands for on this grant's
     * level, so that a single privilege can then be revoked from the local model (otherwise the flag
     * would keep reporting it as granted). The grant option is a separate flag and is not added.
     *
     * @param levelPrivileges all privileges applicable on this grant's level
     */
    public void expandAllPrivileges(@NotNull Collection<MySQLPrivilege> levelPrivileges) {
        if (!allPrivileges) {
            return;
        }
        allPrivileges = false;
        for (MySQLPrivilege privilege : levelPrivileges) {
            if (!privilege.isGrantOption() && !privileges.contains(privilege)) {
                privileges.add(privilege);
            }
        }
    }

    /**
     * For a schema-level grant stored under a LIKE pattern (e.g. {@code tenant\_%}) and shown under a
     * matching concrete schema, returns the stored pattern: GRANT/REVOKE statements must address that
     * stored grant row, not the concrete schema. Returns {@code null} for an ordinary grant of the schema.
     */
    @Nullable
    public String getWildcardSchemaPattern(@NotNull MySQLCatalog catalog) {
        if (objectType != ObjectType.TABLE || !isAllTables() || CommonUtils.isEmpty(catalogName) || isAllCatalogs()) {
            return null;
        }
        return catalogName.equals(catalog.getName()) ? null : catalogName;
    }

    /**
     * The grant target as written after {@code ON} in GRANT/REVOKE: {@code `db`.*}, {@code `db`.`tbl`}
     * or {@code PROCEDURE `db`.`proc`}. The schema is taken from the grant itself, so a wildcard schema
     * pattern (e.g. {@code `tenant\_%`}) is kept as is and the statement addresses the stored grant row.
     */
    @NotNull
    public String getObjectSpec() {
        String schema = CommonUtils.isEmpty(catalogName) || isAllCatalogs() ? "*" : quoteIdentifier(catalogName);
        String object = CommonUtils.isEmpty(tableName) || isAllTables() ? "*" : quoteIdentifier(tableName);
        String prefix = switch (objectType) {
            case PROCEDURE -> "PROCEDURE ";
            case FUNCTION -> "FUNCTION ";
            default -> "";
        };
        return prefix + schema + "." + object;
    }

    /**
     * Escapes the LIKE wildcards {@code _} and {@code %} of a concrete schema name, so a schema-level
     * GRANT/REVOKE ({@code `db`.*}) addresses only that schema and not every schema matching it as a pattern.
     */
    @NotNull
    public static String escapeSchemaWildcards(@NotNull String schemaName) {
        return schemaName.replace("_", "\\_").replace("%", "\\%");
    }

    /**
     * The schema name a new schema-level grant ({@code `db`.*}) of the given concrete schema is stored under:
     * its {@code _}/{@code %} escaped unless partial_revokes makes them literal. Pending local grant rows use it,
     * so every later statement on the row addresses the same target as the GRANT that created it.
     */
    @NotNull
    public static String getSchemaGrantName(@NotNull MySQLCatalog catalog) {
        MySQLDataSource dataSource = catalog.getDataSource();
        return dataSource != null && dataSource.isPartialRevokes() ? catalog.getName() : escapeSchemaWildcards(catalog.getName());
    }

    @NotNull
    private static String quoteIdentifier(@NotNull String name) {
        return "`" + name.replace("`", "``") + "`";
    }

    public boolean isStatic() {
        return CommonUtils.isEmpty(catalogName) || "*".equals(catalogName);
    }
}
