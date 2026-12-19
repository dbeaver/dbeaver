/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2013-2015 Denis Forveille (titou10.titou10@gmail.com)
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
package org.jkiss.dbeaver.ext.db2;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ext.db2.data.DB2BinaryFormatter;
import org.jkiss.dbeaver.ext.db2.model.DB2Routine;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.DBPIdentifierCase;
import org.jkiss.dbeaver.model.data.DBDBinaryFormatter;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCStatement;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCDataSource;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCSQLDialect;
import org.jkiss.dbeaver.model.impl.sql.AbstractSQLDialectFeatures;
import org.jkiss.dbeaver.model.sql.SQLConstants;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures;
import org.jkiss.dbeaver.model.sql.parser.rules.SQLMultiWordRule;
import org.jkiss.dbeaver.model.sql.parser.tokens.SQLTokenType;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedure;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedureType;
import org.jkiss.dbeaver.model.text.parser.TPRule;
import org.jkiss.dbeaver.model.text.parser.TPRuleProvider;
import org.jkiss.dbeaver.model.text.parser.TPTokenDefault;
import org.jkiss.utils.CommonUtils;

import java.sql.SQLException;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;

/**
 * DB2 SQL dialect
 *
 * @author Denis Forveille
 * 
 */
public class DB2SQLDialect extends JDBCSQLDialect implements TPRuleProvider {

    @Override
    public boolean isSystemCatalogRelation(@NotNull String namespace, @NotNull String name) {
        return switch (namespace) {
            case DB2Constants.SYSTEM_CATALOG_SCHEMA, DB2Constants.SYSTEM_DATATYPE_SCHEMA, "SYSIBMADM", "SYSSTAT" -> true;
            default -> false;
        };
    }

    private static final Log log = Log.getLog(DB2SQLDialect.class);

    public static final String[] EXEC_KEYWORDS = new String[]{"CALL"};

    private static final boolean LOAD_ROUTINES_FROM_SYSCAT = false;
    private static final String[][] BEGIN_END_BLOCK = new String[][]{
        {SQLConstants.BLOCK_BEGIN, SQLConstants.BLOCK_END},
        {SQLConstants.KEYWORD_CASE, SQLConstants.BLOCK_END}
    };


    public DB2SQLDialect() {
        super("Db2 for LUW", "db2_luw");
        setUnquotedIdentCase(DBPIdentifierCase.UPPER);
    }

    public void initDriverSettings(JDBCSession session, JDBCDataSource dataSource, JDBCDatabaseMetaData metaData) {
        super.initDriverSettings(session, dataSource, metaData);
        addSQLKeywords(Arrays.asList(DB2Constants.ADVANCED_KEYWORDS));
        addFunctions(Arrays.asList(DB2Constants.ROUTINES));

        turnFunctionIntoKeyword("TRUNCATE");
    }

    @NotNull
    @Override
    public MultiValueInsertMode getDefaultMultiValueInsertMode() {
        return MultiValueInsertMode.GROUP_ROWS;
    }

    @Override
    public boolean supportsAliasInSelect() {
        return true;
    }

    @NotNull
    @Override
    public String[] getExecuteKeywords() {
        return EXEC_KEYWORDS;
    }

    @Override
    public String[][] getBlockBoundStrings() {
        return BEGIN_END_BLOCK;
    }

    @Override
    protected void loadFunctions(JDBCSession session, JDBCDatabaseMetaData metaData, Set<String> allFunctions) throws DBException, SQLException {
        if (LOAD_ROUTINES_FROM_SYSCAT) {
            try (JDBCStatement stmt = session.createStatement()) {
                try (JDBCResultSet dbResult = stmt.executeQuery(
                    "SELECT DISTINCT ROUTINENAME FROM SYSCAT.ROUTINES")) {
                    while (dbResult.next()) {
                        String routineName = dbResult.getString(1);
                        if (CommonUtils.isEmpty(routineName) || !Character.isLetter(routineName.charAt(0))) {
                            continue;
                        }
                        allFunctions.add(routineName);
                    }
                }
            } catch (Throwable e) {
                log.debug("Error loading DB2 functions", e);
            }
        }
        if (allFunctions.isEmpty()) {
            super.loadFunctions(session, metaData, allFunctions);
        }
    }

    @Override
    protected String getStoredProcedureCallInitialClause(DBSProcedure proc) {
        if (proc.getProcedureType() == DBSProcedureType.FUNCTION && proc instanceof DB2Routine && ((DB2Routine) proc).getFunctionType() == DB2Routine.FunctionType.T) {
            // Function call is special for table functions
            return "SELECT * FROM TABLE (" + proc.getFullyQualifiedName(DBPEvaluationContext.DML);
        }
        return super.getStoredProcedureCallInitialClause(proc);
    }

    @NotNull
    @Override
    protected String getProcedureCallEndClause(DBSProcedure procedure) {
        if (procedure.getProcedureType() == DBSProcedureType.FUNCTION) {
            // Only "Select function_name" doesn't work for user-defined DB2 functions. See #10059
            if (procedure instanceof DB2Routine && ((DB2Routine) procedure).getFunctionType() == DB2Routine.FunctionType.T) {
                // Start is in getStoredProcedureCallInitialClause
                return ")";
            }
            // This part necessary for scalar functions
            return "FROM SYSIBM.SYSDUMMY1";
        }
        return super.getProcedureCallEndClause(procedure);
    }

    @Nullable
    @Override
    public String getDualTableName() {
        return "SYSIBM.SYSDUMMY1";
    }

    @NotNull
    @Override
    public DBDBinaryFormatter getNativeBinaryFormatter() {
        return DB2BinaryFormatter.INSTANCE;
    }

    @Override
    public String getScriptDelimiterRedefiner() {
        return "--#SET TERMINATOR";
    }

    @NotNull
    @Override
    public TPRule[] extendRules(@Nullable DBPDataSourceContainer dataSource, @NotNull RulePosition position) {
        if (position == RulePosition.KEYWORDS) {
            final TPTokenDefault keywordToken = new TPTokenDefault(SQLTokenType.T_KEYWORD);
            return new TPRule[] {
                new SQLMultiWordRule(new String[]{"ROW", "BEGIN"}, keywordToken),
                new SQLMultiWordRule(new String[]{"ROW", "END"}, keywordToken) };
        }
        return new TPRule[0];
    }

    @Override
    public boolean supportsAliasInConditions() {
        return false;
    }

    @Override
    public boolean needsDefaultDataTypes() {
        return false;
    }

    @NotNull
    @Override
    public SQLDialectFeatures getDialectFeatures() {
        return DialectFeatures.INSTANCE;
    }

    private static class DialectFeatures extends AbstractSQLDialectFeatures {

        private static final ValuePrecision TIMESTAMP_PRECISION = new ValuePrecision(0, 12, true);

        private static final GlobalVariableInfo[] GLOBAL_VARIABLES = {
            register("CLIENT_IPADDR", DB2Messages.global_variable_client_ipaddr_description, DBPDataKind.STRING),
            register("CURRENT_DATE", DB2Messages.global_variable_current_date_description, DBPDataKind.DATETIME),
            register("CURRENT_PATH", DB2Messages.global_variable_current_path_description, DBPDataKind.STRING),
            register("CURRENT_SCHEMA", DB2Messages.global_variable_current_schema_description, DBPDataKind.STRING),
            register("CURRENT_SERVER", DB2Messages.global_variable_current_server_description, DBPDataKind.STRING),
            register("CURRENT_TIME", DB2Messages.global_variable_current_time_description, DBPDataKind.DATETIME),
            timestamp("CURRENT_TIMESTAMP"),
            register("CURRENT_TIMEZONE", DB2Messages.global_variable_current_timezone_description, DBPDataKind.NUMERIC),
            register("CURRENT_USER", DB2Messages.global_variable_current_user_description, DBPDataKind.STRING),
            timestamp("LOCALTIMESTAMP"),
            register("SYSDATE", DB2Messages.global_variable_sysdate_description, DBPDataKind.DATETIME),
            register("CURRENT CLIENT_ACCTNG", DB2Messages.global_variable_current_client_acctng_description, DBPDataKind.STRING),
            register("CLIENT ACCTNG", DB2Messages.global_variable_current_client_acctng_description, DBPDataKind.STRING),
            register("CURRENT CLIENT_APPLNAME", DB2Messages.global_variable_current_client_applname_description, DBPDataKind.STRING),
            register("CLIENT APPLNAME", DB2Messages.global_variable_current_client_applname_description, DBPDataKind.STRING),
            register("CURRENT CLIENT_USERID", DB2Messages.global_variable_current_client_userid_description, DBPDataKind.STRING),
            register("CLIENT USERID", DB2Messages.global_variable_current_client_userid_description, DBPDataKind.STRING),
            register("CURRENT CLIENT_WRKSTNNAME", DB2Messages.global_variable_current_client_wrkstnname_description, DBPDataKind.STRING),
            register("CLIENT WRKSTNNAME", DB2Messages.global_variable_current_client_wrkstnname_description, DBPDataKind.STRING),
            register("CURRENT DATE", DB2Messages.global_variable_current_date_description, DBPDataKind.DATETIME),
            register("CURRENT DBPARTITIONNUM", DB2Messages.global_variable_current_dbpartitionnum_description, DBPDataKind.NUMERIC),
            register("CURRENT DECFLOAT ROUNDING MODE", DB2Messages.global_variable_current_decfloat_rounding_mode_description,
                DBPDataKind.STRING),
            register("CURRENT DEFAULT TRANSFORM GROUP", DB2Messages.global_variable_current_default_transform_group_description,
                DBPDataKind.STRING),
            register("CURRENT DEGREE", DB2Messages.global_variable_current_degree_description, DBPDataKind.STRING),
            register("CURRENT EXPLAIN MODE", DB2Messages.global_variable_current_explain_mode_description, DBPDataKind.STRING),
            register("CURRENT EXPLAIN SNAPSHOT", DB2Messages.global_variable_current_explain_snapshot_description, DBPDataKind.STRING),
            register("CURRENT FEDERATED ASYNCHRONY", DB2Messages.global_variable_current_federated_asynchrony_description,
                DBPDataKind.NUMERIC),
            register("CURRENT FUNCTION PATH", DB2Messages.global_variable_current_path_description, DBPDataKind.STRING),
            register("CURRENT IMPLICIT XMLPARSE OPTION", DB2Messages.global_variable_current_implicit_xmlparse_option_description,
                DBPDataKind.STRING),
            register("CURRENT ISOLATION", DB2Messages.global_variable_current_isolation_description, DBPDataKind.STRING),
            register("CURRENT LOCALE LC_MESSAGES", DB2Messages.global_variable_current_locale_lc_messages_description, DBPDataKind.STRING),
            register("CURRENT LOCALE LC_TIME", DB2Messages.global_variable_current_locale_lc_time_description, DBPDataKind.STRING),
            register("CURRENT LOCK TIMEOUT", DB2Messages.global_variable_current_lock_timeout_description, DBPDataKind.NUMERIC),
            register("CURRENT MAINTAINED TABLE TYPES FOR OPTIMIZATION", DB2Messages.global_variable_current_maintained_table_types_description,
                DBPDataKind.STRING),
            register("CURRENT MDC ROLLOUT MODE", DB2Messages.global_variable_current_mdc_rollout_mode_description, DBPDataKind.STRING),
            register("CURRENT MEMBER", DB2Messages.global_variable_current_member_description, DBPDataKind.NUMERIC),
            register("CURRENT OPTIMIZATION PROFILE", DB2Messages.global_variable_current_optimization_profile_description, DBPDataKind.STRING),
            register("CURRENT PACKAGE PATH", DB2Messages.global_variable_current_package_path_description, DBPDataKind.STRING),
            register("CURRENT PATH", DB2Messages.global_variable_current_path_description, DBPDataKind.STRING),
            register("CURRENT QUERY OPTIMIZATION", DB2Messages.global_variable_current_query_optimization_description, DBPDataKind.NUMERIC),
            register("CURRENT REFRESH AGE", DB2Messages.global_variable_current_refresh_age_description, DBPDataKind.NUMERIC),
            register("CURRENT SCHEMA", DB2Messages.global_variable_current_schema_description, DBPDataKind.STRING),
            register("CURRENT SERVER", DB2Messages.global_variable_current_server_description, DBPDataKind.STRING),
            register("CURRENT SQL_CCFLAGS", DB2Messages.global_variable_current_sql_ccflags_description, DBPDataKind.STRING),
            register("CURRENT TEMPORAL BUSINESS_TIME", DB2Messages.global_variable_current_temporal_business_time_description,
                DBPDataKind.DATETIME),
            register("CURRENT TEMPORAL SYSTEM_TIME", DB2Messages.global_variable_current_temporal_system_time_description, DBPDataKind.DATETIME),
            register("CURRENT TIME", DB2Messages.global_variable_current_time_description, DBPDataKind.DATETIME),
            timestamp("CURRENT TIMESTAMP"),
            register("CURRENT TIMEZONE", DB2Messages.global_variable_current_timezone_description, DBPDataKind.NUMERIC),
            register("CURRENT USER", DB2Messages.global_variable_current_user_description, DBPDataKind.STRING),
            register("CURRENT TENANT", DB2Messages.global_variable_current_tenant_description, DBPDataKind.STRING),
            register("CURRENT_TENANT", DB2Messages.global_variable_current_tenant_description, DBPDataKind.STRING),
            register("SESSION_USER", DB2Messages.global_variable_session_user_description, DBPDataKind.STRING),
            register("SYSTEM_USER", DB2Messages.global_variable_system_user_description, DBPDataKind.STRING),
            register("USER", DB2Messages.global_variable_session_user_description, DBPDataKind.STRING)
        };

        static final DialectFeatures INSTANCE = new DialectFeatures();

        @NotNull
        private static GlobalVariableInfo register(@NotNull String name, @NotNull String description, @NotNull DBPDataKind kind) {
            return new GlobalVariableInfo(name, description, kind);
        }

        @NotNull
        private static GlobalVariableInfo timestamp(@NotNull String name) {
            return new GlobalVariableInfo(
                name, DB2Messages.global_variable_current_timestamp_description, DBPDataKind.DATETIME, TIMESTAMP_PRECISION);
        }

        @NotNull
        @Override
        public GlobalVariableInfo[] getGlobalVariables() {
            return GLOBAL_VARIABLES;
        }

        @Override
        public EnumSet<ProjectionAliasVisibilityScope> getProjectionAliasVisibilityScope() {
            return EnumSet.of(
                ProjectionAliasVisibilityScope.ORDER_BY
            );
        }
    }
}
