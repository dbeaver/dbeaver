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
package org.jkiss.dbeaver.tools.transfer.ui.internal;

import org.eclipse.osgi.util.NLS;

public class DTUIMessages extends NLS {
    static final String BUNDLE_NAME = "org.jkiss.dbeaver.tools.transfer.ui.internal.DTUIMessages"; //$NON-NLS-1$

    public static String sql_script_resource_open_error_title;
    public static String sql_script_resource_open_error_message;
    public static String data_transfer_handler_unrecognized_objects_message;
    public static String data_import_container_error_title;
    public static String data_import_container_error_message;
    public static String data_transfer_configuration_load_error_title;
    public static String data_transfer_configuration_load_error_message;
    public static String data_transfer_configuration_multiple_errors_message;
    public static String data_transfer_settings_load_error_title;
    public static String data_transfer_settings_load_error_message;
    public static String database_sql_panel_create_error_title;
    public static String database_sql_panel_create_error_message;
    public static String stream_producer_file_not_found_message;
    public static String stream_producer_file_resolve_error_message;
    public static String stream_producer_settings_update_error_title;
    public static String stream_producer_settings_update_error_message;
    public static String data_transfer_stream_settings_unsupported_message;
    public static String columns_mapping_error_title;
    public static String columns_mapping_error_message;
    public static String columns_mapping_value_error_title;
    public static String columns_mapping_target_column_error_message;
    public static String columns_mapping_target_error_message;
    public static String database_container_init_error_title;

    public static String data_transfer_wizard_name;
    public static String data_transfer_wizard_format_group;
    public static String data_transfer_wizard_migration_group;
    public static String data_transfer_wizard_source_table;
    public static String data_transfer_wizard_data_source;
    public static String data_transfer_wizard_configure_columns;
    public static String data_transfer_wizard_choose_data_source;
    public static String data_transfer_wizard_confirm_remove_sources;
    public static String data_transfer_wizard_empty_sources;
    public static String data_transfer_wizard_sources_locked;
    public static String data_transfer_wizard_select_source;
    public static String data_transfer_wizard_select_query;
    public static String data_transfer_wizard_columns_unavailable;
    public static String data_transfer_wizard_final_column_source;
    public static String data_transfer_wizard_final_column_source_container;
    public static String data_transfer_wizard_final_column_source_format;
    public static String data_transfer_wizard_final_column_target;
    public static String data_transfer_wizard_final_column_target_container;
    public static String data_transfer_wizard_final_column_target_format;
    public static String data_transfer_wizard_final_description;
    public static String data_transfer_wizard_final_group_objects;
    public static String data_transfer_wizard_final_group_settings_source;
    public static String data_transfer_wizard_final_group_settings_target;
    public static String data_transfer_wizard_final_name;
    public static String data_transfer_wizard_final_title;

    public static String database_consumer_wizard_name;
    public static String database_consumer_wizard_title;
    public static String database_consumer_wizard_description;
    public static String database_consumer_wizard_transfer_checkbox_label;
    public static String database_consumer_wizard_transfer_checkbox_tooltip;
    public static String database_consumer_wizard_truncate_checkbox_label;
    public static String database_consumer_wizard_truncate_checkbox_description;
    public static String database_consumer_wizard_disable_referential_integrity_label;
    public static String database_consumer_wizard_disable_referential_integrity_tip_start;
    public static String database_consumer_wizard_performance_group_label;
    public static String database_consumer_wizard_transactions_checkbox_label;
    public static String database_consumer_wizard_commit_spinner_label;
    public static String database_consumer_wizard_general_group_label;
    public static String database_consumer_wizard_table_checkbox_label;
    public static String database_consumer_wizard_final_message_checkbox_label;
    public static String database_consumer_wizard_truncate_checkbox_title;
    public static String database_consumer_wizard_truncate_checkbox_question;
    public static String database_consumer_wizard_checkbox_multi_insert_label;
    public static String database_consumer_wizard_checkbox_multi_insert_description;
    public static String database_consumer_wizard_spinner_multi_insert_batch_size;
    public static String database_consumer_wizard_checkbox_multi_insert_skip_bind_values_label;
    public static String database_consumer_wizard_checkbox_multi_insert_skip_bind_values_description;
    public static String database_consumer_wizard_disable_import_batches_label;
    public static String database_consumer_wizard_disable_import_batches_description;
    public static String database_consumer_wizard_ignore_duplicate_rows_label;
    public static String database_consumer_wizard_ignore_duplicate_rows_tip;
    public static String database_consumer_wizard_use_bulk_load_label;
    public static String database_consumer_wizard_use_bulk_load_description;
    public static String database_consumer_wizard_on_duplicate_key_insert_method_text;
    public static String database_consumer_wizard_link_label_replace_method_wiki;
    public static String database_consumer_wizard_log_insert_queries_check;
    public static String database_consumer_wizard_log_insert_queries_check_tip;

    public static String columns_mapping_dialog_shell_text;
    public static String columns_mapping_dialog_composite_label_text_source_container;
    public static String columns_mapping_dialog_composite_label_text_source_entity;
    public static String columns_mapping_dialog_composite_label_text_target_container;
    public static String columns_mapping_dialog_composite_label_text_target_entity;
    public static String columns_mapping_dialog_composite_label_text_target_collation;
    public static String columns_mapping_dialog_composite_button_reconnect;
    public static String columns_mapping_dialog_column_source_text;
    public static String columns_mapping_dialog_column_source_type_text;
    public static String columns_mapping_dialog_column_target_text;
    public static String columns_mapping_dialog_column_target_type_text;
    public static String columns_mapping_dialog_column_collation_text;
    public static String columns_mapping_dialog_column_collation_tip;
    public static String columns_mapping_dialog_cell_text_existing;
    public static String columns_mapping_dialog_cell_text_new;
    public static String columns_mapping_dialog_cell_text_skip;
    public static String columns_mapping_dialog_column_type_text_mapping;

    public static String database_consumer_page_mapping_name_and_title;
    public static String database_consumer_page_mapping_description;
    public static String database_consumer_page_mapping_button_recreate;
    public static String database_consumer_page_mapping_button_transform_tip;
    public static String database_consumer_page_mapping_target_unspecified;
    public static String database_consumer_page_mapping_column_source_text;
    public static String database_consumer_page_mapping_column_target_text;
    public static String database_consumer_page_mapping_column_transformer_text;
    public static String database_consumer_page_mapping_column_transformer_tip;
    public static String database_consumer_page_mapping_node_title;
    public static String database_consumer_page_mapping_label_hint;
    public static String database_consumer_page_mapping_sqlviewer_title;
    public static String database_consumer_page_mapping_sqlviewer_nonsql_tables_message;
    public static String database_consumer_page_mapping_recreate_confirm_title;
    public static String database_consumer_page_mapping_recreate_confirm_tip;

    public static String database_producer_page_extract_settings_name_and_title;
    public static String database_producer_page_extract_settings_description;
    public static String database_producer_page_extract_settings_query_database;
    public static String database_producer_page_extract_settings_use_fetched_rows;
    public static String database_producer_page_extract_settings_separate_connections;
    public static String database_producer_page_extract_settings_separate_connections_hint;
    public static String database_producer_page_extract_settings_count_rows;
    public static String database_producer_page_extract_settings_count_rows_hint;
    public static String database_producer_page_extract_settings_selected_rows;
    public static String database_producer_page_extract_settings_selected_columns;
    public static String database_producer_page_extract_settings_advanced;
    public static String database_producer_page_extract_settings_parallel_extractions;
    public static String database_producer_page_extract_settings_parallel_extractions_hint;
    public static String database_producer_page_extract_settings_extract_in_batches;
    public static String database_producer_page_extract_settings_rows_per_batch;
    public static String database_producer_page_extract_settings_threads_num_text_tooltip;
    public static String database_producer_page_extract_settings_new_connection_checkbox_tooltip;
    public static String database_producer_page_extract_settings_row_count_checkbox_tooltip;
    public static String database_producer_page_extract_settings_text_fetch_size_label;
    public static String database_producer_page_extract_settings_text_fetch_size_tooltip;

    public static String database_producer_page_input_objects_name;
    public static String database_producer_page_input_objects_title;
    public static String database_producer_page_input_objects_description;
    public static String database_producer_page_input_objects_item_text_none;
    public static String database_producer_page_input_objects_node_select_table;
    public static String database_producer_page_input_objects_node_select_target;
    public static String database_producer_page_input_objects_node_select_source;

    public static String stream_consumer_page_output_label_maximum_file_size;
    public static String stream_consumer_page_output_label_show_finish_message;
    public static String stream_consumer_page_output_tooltip_output_directory_pattern;
    public static String stream_consumer_page_output_tooltip_output_file_name_pattern;
    public static String stream_consumer_page_output_label_results;
    public static String stream_consumer_page_output_variables_hint_label;
    public static String stream_consumer_page_settings_title;
    public static String stream_consumer_page_settings_description;
    public static String stream_consumer_page_settings_item_text_none;
    public static String stream_consumer_page_warning_not_enough_sources_chosen;
    public static String stream_consumer_page_mapping_title;
    public static String stream_consumer_page_mapping_name_column_name;
    public static String stream_consumer_page_mapping_type_column_name;
    public static String stream_consumer_page_mapping_label_error_no_columns_selected_text;

    public static String data_transfer_task_configurator_group_label_export_tables;
    public static String data_transfer_task_configurator_group_label_import_into;
    public static String data_transfer_task_configurator_table_column_text_object;
    public static String data_transfer_task_configurator_table_column_text_data_source;
    public static String data_transfer_task_configurator_dialog_button_label_add_table;
    public static String data_transfer_task_configurator_tables_title_choose_source;
    public static String data_transfer_task_configurator_tables_title_choose_target;
    public static String data_transfer_task_configurator_dialog_button_label_add_query;
    public static String data_transfer_task_configurator_sql_query_title;
    public static String data_transfer_task_configurator_dialog_button_label_remove;
    public static String data_transfer_task_configurator_confirm_action_title;
    public static String data_transfer_task_configurator_confirm_action_question;

    public static String sql_script_task_configuration_wizard_default_window_title;
    public static String sql_script_task_configuration_wizard_configuration_error_title;
    public static String sql_script_task_configuration_wizard_configuration_error_message;
    public static String sql_script_task_configuration_wizard_executing;
    public static String sql_script_task_configuration_wizard_done;
    public static String sql_script_task_configuration_wizard_failed;
    public static String sql_script_task_configuration_wizard_task_run_error_title;
    public static String sql_script_task_data_source_selection_dialog_column_description_script;
    public static String sql_script_task_data_source_selection_dialog_column_description_script_data_source;
    public static String sql_script_task_page_log_title;
    public static String sql_script_task_page_log_description;
    public static String sql_script_task_page_settings_tool_item_text_add_script;
    public static String sql_script_task_page_settings_tool_item_text_remove_script;
    public static String sql_script_task_page_settings_tool_item_text_move_script_up;
    public static String sql_script_task_page_settings_tool_item_text_move_script_down;
    public static String sql_script_task_page_settings_tool_item_text_add_data_source;
    public static String sql_script_task_page_settings_tool_item_text_remove_data_source;
    public static String sql_script_task_page_settings_tool_item_text_move_data_source_up;
    public static String sql_script_task_page_settings_tool_item_text_move_data_source_down;
    public static String sql_script_task_selector_dialog_column_description_script;
    public static String sql_script_task_selector_dialog_column_description_script_data_source;

    public static String data_transfer_handler_title_data_transfer_error;
    public static String data_transfer_handler_message_data_transfer_error;
    public static String database_consumer_page_mapping_title_error_mapping_table;
    public static String database_consumer_page_mapping_message_error_mapping_target_table;
    public static String database_consumer_page_mapping_title_mapping_error;
    public static String database_consumer_page_mapping_message_error_auto_mapping_source_table;
    public static String database_consumer_page_mapping_message_error_mapping_existing_table;
    public static String database_consumer_page_mapping_title_target_DDL;
    public static String database_consumer_page_mapping_message_error_generating_target_DDL;
    public static String database_consumer_page_mapping_title_target_table;
    public static String database_consumer_page_mapping_message_error_generating_target_table;
    public static String database_producer_page_input_objects_title_assign_error;
    public static String database_producer_page_input_objects_message_error_reading_container_objects;
    public static String database_producer_page_input_objects_error_message_auto_assign_failed;
    public static String stream_producer_column_mapping_error_title;
    public static String stream_producer_column_mapping_error_message;
    public static String stream_producer_select_input_file;
    public static String stream_producer_page_input_files_hint;
    public static String stream_producer_page_preview_title_load_entity_meta;
    public static String stream_producer_page_preview_message_entity_attributes;
    public static String data_transfer_page_final_title_error_initializing_transfer_pipe;
    public static String data_transfer_page_final_message_error_initializing_data_transfer_pipe;
    public static String data_transfer_task_configurator_title_error_opening_data_source;
    public static String data_transfer_task_configurator_message_error_while_opening_data_source;
    public static String data_transfer_error_source_not_specified;
    public static String data_transfer_error_target_not_specified;
    public static String data_transfer_error_no_objects_selected;
    public static String database_consumer_page_mapping_error_message_set_target_container;
    public static String database_consumer_page_mapping_error_message_import_not_supported;
    public static String database_consumer_page_mapping_error_message_set_all_tables_mappings;
    public static String database_consumer_page_mapping_error_no_schema_changes_info;
    public static String database_consumer_page_mapping_error_schema_save_title;
    public static String database_consumer_page_mapping_error_schema_save_info;
    public static String database_consumer_page_mapping_browse_button_tooltip;
    public static String database_consumer_page_mapping_create_target_object_confirmation_title;
    public static String database_consumer_page_mapping_create_target_object_confirmation_question;
    public static String sql_script_task_page_settings_error_message_you_must_select_script_execute;
    public static String sql_script_task_page_settings_error_message_you_must_select_connection;

    public static String page_configure_metadata_title;
    public static String page_configure_table_properties_tab_title;
    public static String page_configure_table_DDL_button_execute;
    public static String page_configure_table_DDL_full_tab_title;
    public static String page_configure_table_DDL_foreign_keys_comment;
    public static String page_configure_table_properties_text;
    public static String page_configure_table_properties_no_properties;
    public static String page_configure_table_properties_info_text;

    public static String value_format_selector_value;
    public static String value_format_selector_display;
    public static String value_format_selector_editable;
    public static String value_format_selector_database_native;

    public static String data_transfer_event_processor_execute_command_command;
    public static String data_transfer_event_processor_execute_command_working_directory;
    public static String data_transfer_event_processor_execute_command_working_directory_title;

    public static String pref_data_transfer_wizard_title;
    public static String pref_data_transfer_wizard_reconnect_to_database;
    public static String pref_data_transfer_wizard_capture_unsaved_task_logs;
    public static String pref_data_transfer_options_title;
    public static String pref_data_transfer_options_fallback_directory;
    public static String pref_data_transfer_options_fallback_directory_tip;
    public static String pref_data_transfer_mapping_group;
    public static String pref_data_transfer_info_label_mapping;
    public static String pref_data_transfer_name_case_label;
    public static String pref_data_transfer_replacing_combo_label;
    public static String pref_data_transfer_replacing_combo_tip;
    public static String pref_data_transfer_spanner_max_length;
    public static String pref_data_transfer_spanner_max_length_tip;
    public static String pref_open_fs_browser_on_enter;
    public static String pref_open_fs_browser_on_enter_tooltip;

    public static String mapping_default_columns;
    public static String mapping_save_column_defaults;
    public static String mapping_task_columns;
    public static String mapping_skip_missing_columns;
    public static String mapping_invalid_rule;
    public static String mappings_rules_dialog_title;
    public static String mappings_rules_dialog_save_settings_checkbox;
    public static String mappings_rules_dialog_save_settings_checkbox_tip;
    public static String mappings_rules_dialog_confirmation_title;
    public static String mappings_rules_dialog_confirmation_message;

    public static String data_transfer_wizard_init_column_exported;
    public static String data_transfer_wizard_init_description;
    public static String data_transfer_wizard_init_title;
    public static String data_transfer_wizard_job_name;
    public static String data_transfer_wizard_output_checkbox_split_files;
    public static String data_transfer_wizard_output_checkbox_split_files_tip;
    public static String data_transfer_wizard_output_checkbox_extract_in_batches;
    public static String data_transfer_wizard_output_checkbox_extract_in_batches_tip;
    public static String data_transfer_wizard_output_description;
    public static String data_transfer_wizard_output_group_general;
    public static String data_transfer_wizard_output_label_global_settings;
    public static String data_transfer_wizard_output_label_use_single_file_tip;
    public static String data_transfer_wizard_output_label_insert_bom_tooltip;
    public static String data_transfer_wizard_output_label_max_threads;
    public static String data_transfer_wizard_output_error_empty_output_directory;
    public static String data_transfer_wizard_output_error_empty_output_filename;
    public static String data_transfer_wizard_output_error_invalid_charset;
    public static String data_transfer_wizard_output_event_processor_configure;
    public static String data_transfer_wizard_output_event_processor_configure_title;
    public static String data_transfer_wizard_output_event_processor_error_incomplete_configuration;
    public static String data_transfer_wizard_output_name;
    public static String data_transfer_wizard_output_title;
    public static String data_transfer_wizard_output_export_to_external_storage_link;
    public static String data_transfer_wizard_settings_binaries_item_inline;
    public static String data_transfer_wizard_settings_binaries_item_save_to_file;
    public static String data_transfer_wizard_settings_binaries_item_set_to_null;
    public static String data_transfer_wizard_settings_button_edit;
    public static String data_transfer_wizard_settings_listbox_formatting_item_default;
    public static String data_transfer_wizard_settings_name;
    public static String data_transfer_wizard_page_input_files_name;
    public static String data_transfer_wizard_page_input_files_title;
    public static String data_transfer_wizard_page_input_files_description;
    public static String data_transfer_wizard_page_ddl_name;
    public static String data_transfer_wizard_page_preview_name;
    public static String data_transfer_wizard_page_preview_title;
    public static String data_transfer_wizard_page_preview_description;
    public static String data_transfer_wizard_producers_title;
    public static String data_transfer_wizard_producers_description;
    public static String data_transfer_wizard_mappings_name;
    public static String data_transfer_wizard_restricted_title;
    public static String data_transfer_wizard_restricted_description;
    public static String data_transfer_wizard_settings_group_input_files;
    public static String data_transfer_wizard_settings_group_importer;
    public static String data_transfer_wizard_settings_group_preview;
    public static String data_transfer_wizard_settings_group_preview_columns;
    public static String data_transfer_db_consumer_target_container;
    public static String data_transfer_db_consumer_choose_container;
    public static String data_transfer_db_consumer_mapping_rules_button;
    public static String data_transfer_db_consumer_mapping_rules_button_tip;
    public static String data_transfer_db_consumer_auto_assign;
    public static String data_transfer_db_consumer_button_customise;
    public static String data_transfer_db_consumer_button_customise_description;
    public static String data_transfer_db_consumer_up_tooltip;
    public static String data_transfer_db_consumer_down_tooltip;
    public static String sql_script_task_title;
    public static String sql_script_task_page_settings_title;
    public static String sql_script_task_page_settings_description;
    public static String sql_script_task_page_settings_group_files;
    public static String sql_script_task_page_settings_group_connections;
    public static String sql_script_task_page_settings_group_script;
    public static String sql_script_task_page_settings_option_ignore_errors;
    public static String sql_script_task_page_settings_option_dump_results;
    public static String sql_script_task_page_settings_option_auto_commit;
    public static String sql_script_task_page_settings_option_auto_commit_tip;
    public static String sql_script_task_page_settings_option_separate_connection;
    public static String sql_script_task_page_settings_option_separate_connection_tip;
    public static String sql_script_task_page_settings_option_separate_connection_warning;
    public static String sql_script_task_page_settings_option_separate_connection_default_drivers;
    public static String data_transfer_file_conflict_confirm_override_title;
    public static String data_transfer_file_conflict_confirm_override_message;
    public static String data_transfer_file_name_conflict_behavior_setting_text;
    public static String dialog_policy_data_import_msg;
    public static String dialog_policy_data_import_title;

    static {
        // initialize resource bundle
        NLS.initializeMessages(BUNDLE_NAME, DTUIMessages.class);
    }

    private DTUIMessages() {
    }
}
