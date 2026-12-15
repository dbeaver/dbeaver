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
package org.jkiss.dbeaver.ext.db2.i.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ext.db2.i.internal.DB2IMessages;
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

public class DB2ISQLDialect extends GenericSQLDialect {

    private static final Set<String> SYSTEM_RELATIONS = Set.of(
        "SYSTABLES", "SYSCOLUMNS", "SYSVIEWS", "SYSINDEXES", "SYSKEYS", "SYSSCHEMAS", "SYSCST", "SYSKEYCST",
        "CHECK_CONSTRAINTS", "SYSROUTINES", "SYSPARMS", "SYSSEQUENCES"
    );

    @Override
    public boolean isSystemCatalogRelation(@NotNull String namespace, @NotNull String name) {
        return "QSYS2".equals(namespace) && SYSTEM_RELATIONS.contains(name)
            || "SYSIBM".equals(namespace) && ("TABLE_CONSTRAINTS".equals(name) || "SEQUENCES".equals(name));
    }

    private static final String[][] BEGIN_END_BLOCK = new String[][]{
        {SQLConstants.BLOCK_BEGIN, SQLConstants.BLOCK_END},
        {SQLConstants.KEYWORD_CASE, SQLConstants.BLOCK_END}
    };

    public DB2ISQLDialect() {
        super("IBM DB2 i", "db2_i");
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

    @NotNull
    @Override
    public MultiValueInsertMode getDefaultMultiValueInsertMode() {
        return MultiValueInsertMode.GROUP_ROWS;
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

        // https://www.ibm.com/docs/en/i/7.5.0?topic=elements-special-registers
        private static final GlobalVariableInfo[] GLOBAL_VARIABLES = {
            new GlobalVariableInfo("CURRENT CLIENT_ACCTNG", DB2IMessages.global_variable_current_client_acctng_description, DBPDataKind.STRING),
            new GlobalVariableInfo("CLIENT ACCTNG", DB2IMessages.global_variable_current_client_acctng_description, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT CLIENT_APPLNAME", DB2IMessages.global_variable_current_client_applname_description, DBPDataKind.STRING),
            new GlobalVariableInfo("CLIENT APPLNAME", DB2IMessages.global_variable_current_client_applname_description, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT CLIENT_PROGRAMID", DB2IMessages.global_variable_current_client_programid_description, DBPDataKind.STRING),
            new GlobalVariableInfo("CLIENT PROGRAMID", DB2IMessages.global_variable_current_client_programid_description, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT CLIENT_USERID", DB2IMessages.global_variable_current_client_userid_description, DBPDataKind.STRING),
            new GlobalVariableInfo("CLIENT USERID", DB2IMessages.global_variable_current_client_userid_description, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT CLIENT_WRKSTNNAME", DB2IMessages.global_variable_current_client_wrkstnname_description, DBPDataKind.STRING),
            new GlobalVariableInfo("CLIENT WRKSTNNAME", DB2IMessages.global_variable_current_client_wrkstnname_description, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT DATE", DB2IMessages.global_variable_current_date_description, DBPDataKind.DATETIME),
            new GlobalVariableInfo("CURRENT_DATE", DB2IMessages.global_variable_current_date_description, DBPDataKind.DATETIME),
            new GlobalVariableInfo("CURRENT DEBUG MODE", DB2IMessages.global_variable_current_debug_mode_description, DBPDataKind.STRING),
            new GlobalVariableInfo(
                "CURRENT DECFLOAT ROUNDING MODE", DB2IMessages.global_variable_current_decfloat_rounding_mode_description, DBPDataKind.STRING
            ),
            new GlobalVariableInfo("CURRENT DEGREE", DB2IMessages.global_variable_current_degree_description, DBPDataKind.STRING),
            new GlobalVariableInfo(
                "CURRENT IMPLICIT XMLPARSE OPTION", DB2IMessages.global_variable_current_implicit_xmlparse_option_description, DBPDataKind.STRING
            ),
            new GlobalVariableInfo("CURRENT FUNCTION PATH", DB2IMessages.global_variable_current_path_description, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT PATH", DB2IMessages.global_variable_current_path_description, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT_PATH", DB2IMessages.global_variable_current_path_description, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT SCHEMA", DB2IMessages.global_variable_current_schema_description, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT_SCHEMA", DB2IMessages.global_variable_current_schema_description, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT SERVER", DB2IMessages.global_variable_current_server_description, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT_SERVER", DB2IMessages.global_variable_current_server_description, DBPDataKind.STRING),
            new GlobalVariableInfo(
                "CURRENT TEMPORAL SYSTEM_TIME", DB2IMessages.global_variable_current_temporal_system_time_description, DBPDataKind.DATETIME
            ),
            new GlobalVariableInfo("CURRENT TIME", DB2IMessages.global_variable_current_time_description, DBPDataKind.DATETIME),
            new GlobalVariableInfo("CURRENT_TIME", DB2IMessages.global_variable_current_time_description, DBPDataKind.DATETIME),
            new GlobalVariableInfo(
                "CURRENT TIMESTAMP", DB2IMessages.global_variable_current_timestamp_description, DBPDataKind.DATETIME, TIMESTAMP_PRECISION
            ),
            new GlobalVariableInfo(
                "CURRENT_TIMESTAMP", DB2IMessages.global_variable_current_timestamp_description, DBPDataKind.DATETIME, TIMESTAMP_PRECISION
            ),
            new GlobalVariableInfo(
                "LOCALTIMESTAMP", DB2IMessages.global_variable_current_timestamp_description, DBPDataKind.DATETIME, TIMESTAMP_PRECISION
            ),
            new GlobalVariableInfo("CURRENT TIME ZONE", DB2IMessages.global_variable_current_timezone_description, DBPDataKind.NUMERIC),
            new GlobalVariableInfo("CURRENT TIMEZONE", DB2IMessages.global_variable_current_timezone_description, DBPDataKind.NUMERIC),
            new GlobalVariableInfo("CURRENT_TIMEZONE", DB2IMessages.global_variable_current_timezone_description, DBPDataKind.NUMERIC),
            new GlobalVariableInfo("CURRENT USER", DB2IMessages.global_variable_current_user_description, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT_USER", DB2IMessages.global_variable_current_user_description, DBPDataKind.STRING),
            new GlobalVariableInfo("SESSION_USER", DB2IMessages.global_variable_session_user_description, DBPDataKind.STRING),
            new GlobalVariableInfo("SYSTEM_USER", DB2IMessages.global_variable_system_user_description, DBPDataKind.STRING),
            new GlobalVariableInfo("USER", DB2IMessages.global_variable_user_description, DBPDataKind.STRING)
        };

        @NotNull
        @Override
        public GlobalVariableInfo[] getGlobalVariables() {
            return GLOBAL_VARIABLES;
        }
    }
}
