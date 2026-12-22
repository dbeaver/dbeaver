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
package org.jkiss.dbeaver.ext.db2.zos;

import org.eclipse.osgi.util.NLS;

public final class DB2ZOSMessages extends NLS {
    private static final String BUNDLE_NAME = "org.jkiss.dbeaver.ext.db2.zos.DB2ZOSResources"; //$NON-NLS-1$

    public static String ddl_incomplete;
    public static String register_accelerator;
    public static String register_application_compatibility;
    public static String register_application_encoding_scheme;
    public static String register_client_acctng;
    public static String register_client_applname;
    public static String register_client_corr_token;
    public static String register_client_userid;
    public static String register_client_wrkstnname;
    public static String register_date;
    public static String register_debug_mode;
    public static String register_decfloat_rounding_mode;
    public static String register_degree;
    public static String register_explain_mode;
    public static String register_get_accel_archive;
    public static String register_locale_lc_ctype;
    public static String register_lock_timeout;
    public static String register_maintained_table_types;
    public static String register_member;
    public static String register_optimization_hint;
    public static String register_package_path;
    public static String register_packageset;
    public static String register_path;
    public static String register_precision;
    public static String register_query_acceleration;
    public static String register_query_acceleration_waitfordata;
    public static String register_refresh_age;
    public static String register_routine_version;
    public static String register_rules;
    public static String register_schema;
    public static String register_server;
    public static String register_sqlid;
    public static String register_temporal_business_time;
    public static String register_temporal_system_time;
    public static String register_time;
    public static String register_timestamp;
    public static String register_timestamp_with_time_zone;
    public static String register_time_zone;
    public static String register_session_time_zone;
    public static String register_session_user;
    public static String register_sysdate;
    public static String register_systimestamp;

    static {
        NLS.initializeMessages(BUNDLE_NAME, DB2ZOSMessages.class);
    }

    private DB2ZOSMessages() {
    }
}
