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
package org.jkiss.dbeaver.ext.db2.i.internal;

import org.eclipse.osgi.util.NLS;

public class DB2IMessages extends NLS {
    private static final String BUNDLE_NAME = "org.jkiss.dbeaver.ext.db2.i.internal.DB2IMessages"; //$NON-NLS-1$

    public static String global_variable_current_client_acctng_description;
    public static String global_variable_current_client_applname_description;
    public static String global_variable_current_client_programid_description;
    public static String global_variable_current_client_userid_description;
    public static String global_variable_current_client_wrkstnname_description;
    public static String global_variable_current_date_description;
    public static String global_variable_current_debug_mode_description;
    public static String global_variable_current_decfloat_rounding_mode_description;
    public static String global_variable_current_degree_description;
    public static String global_variable_current_implicit_xmlparse_option_description;
    public static String global_variable_current_path_description;
    public static String global_variable_current_schema_description;
    public static String global_variable_current_server_description;
    public static String global_variable_current_temporal_system_time_description;
    public static String global_variable_current_time_description;
    public static String global_variable_current_timestamp_description;
    public static String global_variable_current_timezone_description;
    public static String global_variable_current_user_description;
    public static String global_variable_session_user_description;
    public static String global_variable_system_user_description;
    public static String global_variable_user_description;

    static {
        NLS.initializeMessages(BUNDLE_NAME, DB2IMessages.class);
    }

    private DB2IMessages() {
    }
}
