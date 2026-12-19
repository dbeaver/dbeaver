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
package org.jkiss.dbeaver.ext.db2.zos.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ext.db2.zos.DB2ZOSMessages;
import org.jkiss.dbeaver.ext.generic.model.GenericSQLDialect;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.DBPIdentifierCase;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCDataSource;
import org.jkiss.dbeaver.model.impl.sql.AbstractSQLDialectFeatures;
import org.jkiss.dbeaver.model.sql.SQLConstants;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures;

import java.util.Set;

public class DB2ZOSSQLDialect extends GenericSQLDialect {

    private static final Set<String> SYSTEM_RELATIONS = Set.of(
        "SYSTABLES", "SYSCOLUMNS", "SYSVIEWS", "SYSINDEXES", "SYSKEYS", "SYSRELS", "SYSFOREIGNKEYS",
        "SYSROUTINES", "SYSPARMS", "SYSSEQUENCES", "SYSCHECKS", "SYSTABCONST", "SYSDATABASE",
        "SYSTABLESPACE"
    );

    @Override
    public boolean isSystemCatalogRelation(@NotNull String namespace, @NotNull String name) {
        return "SYSIBM".equals(namespace) && SYSTEM_RELATIONS.contains(name);
    }

    private static final String[][] BEGIN_END_BLOCK = new String[][]{
        {SQLConstants.BLOCK_BEGIN, SQLConstants.BLOCK_END},
        {SQLConstants.KEYWORD_CASE, SQLConstants.BLOCK_END}
    };

    public DB2ZOSSQLDialect() {
        super("DB2 for z/OS", "db2_zos");
        setUnquotedIdentCase(DBPIdentifierCase.UPPER);
    }

    @Override
    public boolean supportsOrderByIndex() {
        return false;
    }

    public void initDriverSettings(JDBCSession session, JDBCDataSource dataSource, JDBCDatabaseMetaData metaData) {
        super.initDriverSettings(session, dataSource, metaData);
        turnFunctionIntoKeyword("TRUNCATE");
    }

    @Override
    public String[][] getBlockBoundStrings() {
        return BEGIN_END_BLOCK;
    }

    @Override
    public boolean supportsAliasInSelect() {
        return true;
    }

    @Override
    public boolean supportsAliasInConditions() {
        return false;
    }

    @NotNull
    @Override
    public SQLDialectFeatures getDialectFeatures() {
        return DialectFeatures.INSTANCE;
    }

    private static final class DialectFeatures extends AbstractSQLDialectFeatures {
        private static final DialectFeatures INSTANCE = new DialectFeatures();
        private static final ValuePrecision TIMESTAMP_PRECISION = new ValuePrecision(0, 12, false);

        // https://www.ibm.com/docs/en/db2-for-zos/13.0.0?topic=elements-special-registers
        private static final GlobalVariableInfo[] GLOBAL_VARIABLES = {
            new GlobalVariableInfo("CURRENT ACCELERATOR", DB2ZOSMessages.register_accelerator, DBPDataKind.STRING),
            new GlobalVariableInfo(
                "CURRENT APPLICATION COMPATIBILITY", DB2ZOSMessages.register_application_compatibility, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT APPLCOMPAT", DB2ZOSMessages.register_application_compatibility, DBPDataKind.STRING),
            new GlobalVariableInfo(
                "CURRENT APPLICATION ENCODING SCHEME", DB2ZOSMessages.register_application_encoding_scheme, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT CLIENT_ACCTNG", DB2ZOSMessages.register_client_acctng, DBPDataKind.STRING),
            new GlobalVariableInfo("CLIENT ACCTNG", DB2ZOSMessages.register_client_acctng, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT CLIENT_APPLNAME", DB2ZOSMessages.register_client_applname, DBPDataKind.STRING),
            new GlobalVariableInfo("CLIENT APPLNAME", DB2ZOSMessages.register_client_applname, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT CLIENT_CORR_TOKEN", DB2ZOSMessages.register_client_corr_token, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT CLIENT_USERID", DB2ZOSMessages.register_client_userid, DBPDataKind.STRING),
            new GlobalVariableInfo("CLIENT USERID", DB2ZOSMessages.register_client_userid, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT CLIENT_WRKSTNNAME", DB2ZOSMessages.register_client_wrkstnname, DBPDataKind.STRING),
            new GlobalVariableInfo("CLIENT WRKSTNNAME", DB2ZOSMessages.register_client_wrkstnname, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT DATE", DB2ZOSMessages.register_date, DBPDataKind.DATETIME),
            new GlobalVariableInfo("CURRENT_DATE", DB2ZOSMessages.register_date, DBPDataKind.DATETIME),
            new GlobalVariableInfo("CURRENT DEBUG MODE", DB2ZOSMessages.register_debug_mode, DBPDataKind.STRING),
            new GlobalVariableInfo(
                "CURRENT DECFLOAT ROUNDING MODE", DB2ZOSMessages.register_decfloat_rounding_mode, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT DEGREE", DB2ZOSMessages.register_degree, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT EXPLAIN MODE", DB2ZOSMessages.register_explain_mode, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT GET_ACCEL_ARCHIVE", DB2ZOSMessages.register_get_accel_archive, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT LOCALE LC_CTYPE", DB2ZOSMessages.register_locale_lc_ctype, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT LC_CTYPE", DB2ZOSMessages.register_locale_lc_ctype, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT_LC_CTYPE", DB2ZOSMessages.register_locale_lc_ctype, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT LOCK TIMEOUT", DB2ZOSMessages.register_lock_timeout, DBPDataKind.NUMERIC),
            new GlobalVariableInfo("CURRENT MAINTAINED TYPES", DB2ZOSMessages.register_maintained_table_types, DBPDataKind.STRING),
            new GlobalVariableInfo(
                "CURRENT MAINTAINED TABLE TYPES", DB2ZOSMessages.register_maintained_table_types, DBPDataKind.STRING),
            new GlobalVariableInfo(
                "CURRENT MAINTAINED TYPES FOR OPTIMIZATION", DB2ZOSMessages.register_maintained_table_types, DBPDataKind.STRING),
            new GlobalVariableInfo(
                "CURRENT MAINTAINED TABLE TYPES FOR OPTIMIZATION",
                DB2ZOSMessages.register_maintained_table_types,
                DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT MEMBER", DB2ZOSMessages.register_member, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT OPTIMIZATION HINT", DB2ZOSMessages.register_optimization_hint, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT PACKAGE PATH", DB2ZOSMessages.register_package_path, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT PACKAGESET", DB2ZOSMessages.register_packageset, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT PATH", DB2ZOSMessages.register_path, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT_PATH", DB2ZOSMessages.register_path, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT PRECISION", DB2ZOSMessages.register_precision, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT QUERY ACCELERATION", DB2ZOSMessages.register_query_acceleration, DBPDataKind.STRING),
            new GlobalVariableInfo(
                "CURRENT QUERY ACCELERATION WAITFORDATA",
                DB2ZOSMessages.register_query_acceleration_waitfordata,
                DBPDataKind.NUMERIC),
            new GlobalVariableInfo("CURRENT REFRESH AGE", DB2ZOSMessages.register_refresh_age, DBPDataKind.NUMERIC),
            new GlobalVariableInfo("CURRENT ROUTINE VERSION", DB2ZOSMessages.register_routine_version, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT RULES", DB2ZOSMessages.register_rules, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT SCHEMA", DB2ZOSMessages.register_schema, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT_SCHEMA", DB2ZOSMessages.register_schema, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT SERVER", DB2ZOSMessages.register_server, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT_SERVER", DB2ZOSMessages.register_server, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT SQLID", DB2ZOSMessages.register_sqlid, DBPDataKind.STRING),
            new GlobalVariableInfo(
                "CURRENT TEMPORAL BUSINESS_TIME", DB2ZOSMessages.register_temporal_business_time, DBPDataKind.DATETIME),
            new GlobalVariableInfo(
                "CURRENT TEMPORAL SYSTEM_TIME", DB2ZOSMessages.register_temporal_system_time, DBPDataKind.DATETIME),
            new GlobalVariableInfo("CURRENT TIME", DB2ZOSMessages.register_time, DBPDataKind.DATETIME),
            new GlobalVariableInfo("CURRENT_TIME", DB2ZOSMessages.register_time, DBPDataKind.DATETIME),
            new GlobalVariableInfo(
                "CURRENT TIMESTAMP", DB2ZOSMessages.register_timestamp, DBPDataKind.DATETIME, TIMESTAMP_PRECISION),
            new GlobalVariableInfo(
                "CURRENT_TIMESTAMP", DB2ZOSMessages.register_timestamp, DBPDataKind.DATETIME, TIMESTAMP_PRECISION),
            // These fixed forms have no precision suffix after the zone clause.
            new GlobalVariableInfo(
                "CURRENT TIMESTAMP WITH TIME ZONE", DB2ZOSMessages.register_timestamp_with_time_zone, DBPDataKind.DATETIME),
            new GlobalVariableInfo(
                "CURRENT_TIMESTAMP WITH TIME ZONE", DB2ZOSMessages.register_timestamp_with_time_zone, DBPDataKind.DATETIME),
            new GlobalVariableInfo(
                "CURRENT TIMESTAMP WITHOUT TIME ZONE", DB2ZOSMessages.register_timestamp, DBPDataKind.DATETIME),
            new GlobalVariableInfo(
                "CURRENT_TIMESTAMP WITHOUT TIME ZONE", DB2ZOSMessages.register_timestamp, DBPDataKind.DATETIME),
            new GlobalVariableInfo("CURRENT TIME ZONE", DB2ZOSMessages.register_time_zone, DBPDataKind.NUMERIC),
            new GlobalVariableInfo("CURRENT TIMEZONE", DB2ZOSMessages.register_time_zone, DBPDataKind.NUMERIC),
            new GlobalVariableInfo("CURRENT_TIMEZONE", DB2ZOSMessages.register_time_zone, DBPDataKind.NUMERIC),
            new GlobalVariableInfo("SESSION TIME ZONE", DB2ZOSMessages.register_session_time_zone, DBPDataKind.STRING),
            new GlobalVariableInfo("SESSION TIMEZONE", DB2ZOSMessages.register_session_time_zone, DBPDataKind.STRING),
            new GlobalVariableInfo("SESSION_USER", DB2ZOSMessages.register_session_user, DBPDataKind.STRING),
            new GlobalVariableInfo("USER", DB2ZOSMessages.register_session_user, DBPDataKind.STRING),
            new GlobalVariableInfo("SYSDATE", DB2ZOSMessages.register_sysdate, DBPDataKind.DATETIME),
            new GlobalVariableInfo("SYSTIMESTAMP", DB2ZOSMessages.register_systimestamp, DBPDataKind.DATETIME)
        };

        @NotNull
        @Override
        public GlobalVariableInfo[] getGlobalVariables() {
            return GLOBAL_VARIABLES;
        }
    }
}
