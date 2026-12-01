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
package org.jkiss.dbeaver.ui.ai.internal;

import org.eclipse.osgi.util.NLS;

public class AIUIMessages extends NLS {
    static final String BUNDLE_NAME = "org.jkiss.dbeaver.ui.ai.internal.AIUIMessages"; //$NON-NLS-1$

    public static String ai_mcp_connections_info;
    public static String ai_mcp_connections_connection;
    public static String ai_mcp_connections_filter;
    public static String ai_mcp_connections_driver;
    public static String ai_mcp_connections_save_error_message;
    public static String ai_mcp_connections_ungrouped;
    public static String ai_mcp_connections_load_all;
    public static String ai_mcp_connections_open_failed;
    public static String ai_mcp_connections_scope;
    public static String ai_mcp_connections_add;
    public static String ai_mcp_connections_remove;
    public static String ai_mcp_connections_count;
    public static String ai_data_reading_group;
    public static String ai_data_reading_label;
    public static String ai_data_reading_tip;
    public static String ai_data_reading_default;
    public static String ai_data_reading_enabled;
    public static String ai_data_reading_disabled;
    public static String confirm_meta_transfer_metadata_label;
    public static String ai_connection_settings_group;
    public static String ai_connection_settings_mcp_group;
    public static String ai_connection_settings_enable_label;
    public static String ai_connection_settings_enable_tip;
    public static String ai_connection_settings_scope_label;
    public static String ai_connection_settings_scope_tip;
    public static String ai_connection_settings_custom_scope_label;
    public static String ai_connection_settings_custom_scope_tip;
    public static String ai_navigator_settings_tooltip;
    public static String ai_navigator_settings_mcp;
    public static String ai_navigator_settings_datadam_mcp;
    public static String ai_navigator_settings_enabled;
    public static String ai_navigator_settings_disabled;
    public static String ollama_preference_page_hostname;
    public static String ollama_preference_page_hostname_required;
    public static String ollama_preference_page_temperature;
    public static String ollama_preference_page_temperature_info;
    public static String ollama_preference_page_context_size;
    public static String ollama_preference_page_model;

    public static String ai_engine_configurator_use_env;
    public static String ai_engine_configurator_use_env_tip;
    public static String ai_engine_configurator_use_env_variables_tip;

    public static String gpt_preference_page_checkbox_enable_ai_label;
    public static String gpt_preference_page_checkbox_enable_ai_tip;
    public static String gpt_preference_page_selector_base_url;
    public static String gpt_preference_page_selector_token;
    public static String gpt_preference_page_token_info;
    public static String gpt_preference_page_completion_group;
    public static String gpt_preference_page_completion_include_source_label;
    public static String gpt_preference_page_completion_include_source_tip;
    public static String gpt_preference_page_completion_send_type_label;
    public static String gpt_preference_page_completion_send_type_tip;
    public static String gpt_preference_page_completion_execute_description_label;
    public static String gpt_preference_page_completion_execute_description_tip;
    public static String gpt_preference_page_schema_group;
    public static String gpt_preference_page_chat_group;
    public static String gpt_preference_page_chat_use_stream_mode_label;
    public static String gpt_preference_page_chat_use_stream_mode_tip;
    public static String gpt_preference_page_chat_execute_in_new_console_label;
    public static String gpt_preference_page_chat_execute_in_new_console_tip;
    public static String gpt_preference_page_combo_engine;
    public static String gpt_preference_page_text_temperature;
    public static String ai_engine_configurator_temperature_default;
    public static String ai_engine_configurator_context_window_size;
    public static String gpt_preference_page_refresh_models;
    public static String gpt_preference_page_ai_query_confirm_group;
    public static String gpt_preference_page_ai_query_confirm_rule_execute;
    public static String gpt_preference_page_ai_query_confirm_rule_confirm;
    public static String gpt_preference_page_ai_query_confirm_rule_disable_autocommit;

    public static String gpt_preference_page_ai_query_confirm_sql_label;
    public static String gpt_preference_page_ai_query_confirm_sql_tip;
    public static String gpt_preference_page_ai_query_confirm_dml_label;
    public static String gpt_preference_page_ai_query_confirm_dml_tip;
    public static String gpt_preference_page_ai_query_confirm_ddl_label;
    public static String gpt_preference_page_ai_query_confirm_ddl_tip;
    public static String gpt_preference_page_ai_query_confirm_other_label;
    public static String gpt_preference_page_ai_query_confirm_other_tip;

    public static String gpt_preference_page_ai_connection_test_label;
    public static String gpt_preference_page_ai_connection_test_connection_success_title;
    public static String gpt_preference_page_ai_connection_test_connection_success_message;
    public static String gpt_preference_page_ai_connection_test_connection_error_title;
    public static String gpt_preference_page_ai_connection_test_connection_error_message;

    public static String gpt_preference_page_prompts_hint;

    public static String confirm_meta_transfer_allow_selected;
    public static String confirm_meta_transfer_deny;
    public static String confirm_meta_transfer_usage_title;
    public static String confirm_meta_transfer_usage_message;

    public static String ai_function_allow_menu_ask_every_time;
    public static String ai_function_allow_menu_session_only;
    public static String ai_function_allow_menu_allow_tool_session_only;
    public static String ai_function_allow_menu_allow_tool_always;
    public static String ai_function_allow_menu_allow_agent_session_only;
    public static String ai_function_allow_menu_allow_agent_always;
    public static String ai_function_allow_menu_always;
    public static String ai_function_allow_menu_configure;
    public static String scope_selector_customize;
    public static String scope_selector_hint;
    public static String scope_selector_title;
    public static String scope_selector_selection_catalogs;
    public static String scope_selector_selection_schemas;
    public static String scope_selector_selection_tables;
    public static String scope_selector_empty_scope;
    public static String scope_selector_not_available;
    public static String scope_selector_custom_objects;
    public static String scope_selector_loading;
    public static String scope_selector_load_error;
    public static String scope_selector_empty;
    public static String openai_configurator_log_query_label;
    public static String openai_configurator_log_query_tip;
    public static String openai_configurator_temperature_tip;
    public static String openai_configurator_token_placeholder;
    public static String openai_configurator_custom_headers;
    public static String openai_configurator_header_name;
    public static String openai_configurator_header_value;
    public static String openai_configurator_header_add;
    public static String openai_configurator_header_remove;
    public static String openai_configurator_header_invalid;
    public static String openai_configurator_login_method_label;
    public static String openai_configurator_authentication_api_token;
    public static String openai_configurator_authentication_chatgpt_account;
    public static String openai_configurator_account_label;
    public static String openai_configurator_account_connected;
    public static String openai_configurator_account_connected_as;
    public static String openai_configurator_account_not_connected;
    public static String openai_configurator_sign_in;
    public static String openai_configurator_sign_out;
    public static String openai_configurator_sign_in_failed;
    public static String openai_configurator_sign_in_dialog_title;
    public static String openai_configurator_sign_in_dialog_prompt;
    public static String openai_configurator_sign_in_browser;
    public static String openai_configurator_sign_in_browser_description;
    public static String openai_configurator_sign_in_device_code;
    public static String openai_configurator_sign_in_device_code_description;
    public static String openai_configurator_sign_in_continue;
    public static String openai_configurator_credentials_save_error_title;
    public static String openai_configurator_credentials_save_error_message;
    public static String openai_configurator_sign_out_save_error_title;
    public static String openai_configurator_sign_out_save_error_message;
    public static String openai_configurator_sign_in_to_refresh_models;

    public static String model_selector_refresh_title;
    public static String model_selector_refresh_success_message;
    public static String model_selector_refresh_empty_message;
    public static String model_selector_refresh_error_title;
    public static String model_selector_token_required;

    public static String ai_engine_configurator_advanced_settings;
    public static String ai_engine_configurator_timeout_label;
    public static String ai_engine_configurator_timeout_tip;

    public static String ai_engines_page_create_profile_tip;
    public static String ai_engines_page_duplicate_profile_tip;
    public static String ai_engines_page_delete_profile_tip;
    public static String ai_engines_page_no_active_engine;
    public static String ai_engines_page_provider_unavailable;
    public static String ai_engines_page_provider_unavailable_details;
    public static String ai_engines_page_profile_id_label;
    public static String ai_engines_page_profile_name_label;
    public static String ai_engines_page_group_settings;
    public static String ai_engines_page_column_name;
    public static String ai_engines_page_column_model;
    public static String ai_engines_page_create_error_title;
    public static String ai_engines_page_create_error_message;
    public static String ai_engines_page_duplicate_error_title;
    public static String ai_engines_page_duplicate_error_message;
    public static String ai_engines_page_delete_confirm_title;
    public static String ai_engines_page_delete_error_title;
    public static String ai_profiles_no_personal_profiles;
    public static String ai_profiles_select_personal_profile;
    public static String ai_engines_page_delete_confirm_message;
    public static String ai_engines_page_save_error_title;
    public static String ai_engines_page_save_error_message;
    public static String ai_engines_page_load_error_title;
    public static String ai_engines_page_load_error_message;
    public static String ai_engines_page_configurator_error_title;
    public static String ai_engines_page_configurator_error_message;
    public static String ai_engines_page_configurator_not_found_title;
    public static String ai_engines_page_configurator_not_found_message;

    public static String ai_profiles_default;
    public static String ai_profiles_credentials;
    public static String ai_profiles_credentials_personal;
    public static String ai_profiles_credentials_shared;
    public static String ai_settings_user_save_error_title;

    static {
        // initialize resource bundle
        NLS.initializeMessages(BUNDLE_NAME, AIUIMessages.class);
    }

    private AIUIMessages() {
    }
}
