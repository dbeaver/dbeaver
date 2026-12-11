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

package org.jkiss.dbeaver.ext.db2;

import org.eclipse.osgi.util.NLS;

public class DB2Messages extends NLS {
    static final String BUNDLE_NAME = "org.jkiss.dbeaver.ext.db2.DB2Resources"; //$NON-NLS-1$

    public static String dialog_explain_no_tables;
    public static String dialog_explain_no_tables_found_ex;

    public static String no_ddl_for_system_tables;
    public static String no_ddl_for_nicknames;
    public static String no_ddl_for_nonsql_routines;
    public static String no_ddl_for_spaces_in_name;
    public static String ddl_authorization_statements_missing;

    public static String dialog_table_tools_runstats_cols_all;
    public static String dialog_table_tools_runstats_cols_all_and_distribution;
    public static String dialog_table_tools_runstats_cols_no;
    public static String dialog_table_tools_runstats_indexes_detailed;
    public static String dialog_table_tools_runstats_indexes_all;
    public static String dialog_table_tools_runstats_indexes_no;

    public static String dialog_table_tools_truncate_drop_storage;
    public static String dialog_table_tools_truncate_reuse_storage;
    public static String dialog_table_tools_truncate_ignore_delete_triggers;
    public static String dialog_table_tools_truncate_restrict_when_delete_triggers;

    public static String global_variable_client_ipaddr_description;
    public static String global_variable_current_client_acctng_description;
    public static String global_variable_current_client_applname_description;
    public static String global_variable_current_client_userid_description;
    public static String global_variable_current_client_wrkstnname_description;
    public static String global_variable_current_date_description;
    public static String global_variable_current_dbpartitionnum_description;
    public static String global_variable_current_decfloat_rounding_mode_description;
    public static String global_variable_current_default_transform_group_description;
    public static String global_variable_current_degree_description;
    public static String global_variable_current_explain_mode_description;
    public static String global_variable_current_explain_snapshot_description;
    public static String global_variable_current_federated_asynchrony_description;
    public static String global_variable_current_implicit_xmlparse_option_description;
    public static String global_variable_current_isolation_description;
    public static String global_variable_current_locale_lc_messages_description;
    public static String global_variable_current_locale_lc_time_description;
    public static String global_variable_current_lock_timeout_description;
    public static String global_variable_current_maintained_table_types_description;
    public static String global_variable_current_mdc_rollout_mode_description;
    public static String global_variable_current_member_description;
    public static String global_variable_current_optimization_profile_description;
    public static String global_variable_current_package_path_description;
    public static String global_variable_current_path_description;
    public static String global_variable_current_query_optimization_description;
    public static String global_variable_current_refresh_age_description;
    public static String global_variable_current_schema_description;
    public static String global_variable_current_server_description;
    public static String global_variable_current_sql_ccflags_description;
    public static String global_variable_current_temporal_business_time_description;
    public static String global_variable_current_temporal_system_time_description;
    public static String global_variable_current_time_description;
    public static String global_variable_current_timestamp_description;
    public static String global_variable_current_timezone_description;
    public static String global_variable_current_user_description;
    public static String global_variable_current_tenant_description;
    public static String global_variable_session_user_description;
    public static String global_variable_system_user_description;
    public static String global_variable_sysdate_description;
    public static String pseudo_column_datasliceid_description;
    public static String pseudo_column_rid_bit_description;

    static {
        // initialize resource bundle
        NLS.initializeMessages(BUNDLE_NAME, DB2Messages.class);
    }

    private DB2Messages()
    {
        // Pure Utility Class
    }
}
