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
package org.jkiss.dbeaver.tasks.ui.internal;

import org.eclipse.osgi.util.NLS;

public class TaskUIViewMessages extends NLS {
    static final String BUNDLE_NAME = "org.jkiss.dbeaver.tasks.ui.internal.TaskUIViewMessages"; //$NON-NLS-1$

    public static String task_editor_open_error_title;
    public static String task_editor_open_error_message;
    public static String task_no_configurator_title;
    public static String task_no_configurator_message;
    public static String task_configuration_error_title;
    public static String task_configuration_error_message;
    public static String task_run_error_title;
    public static String task_run_error_message;
    public static String task_variables_error_message;
    public static String task_duplicate_name_title;
    public static String task_duplicate_name_message;
    public static String task_copy_error_title;
    public static String task_copy_error_message;
    public static String task_log_open_error_title;
    public static String task_log_retrieve_error_message;
    public static String task_log_open_error_message;
    public static String task_log_not_found_title;
    public static String task_log_not_found_message;
    public static String task_create_error_title;
    public static String task_create_error_message;

    public static String db_tasks_selector_dialog;

    public static String db_tasks_tree_text_tasks_type;
    public static String db_tasks_tree_column_controller_tasks;
    public static String db_tasks_tree_column_controller_add_name;
    public static String db_tasks_tree_column_controller_add_descr_name;
    public static String db_tasks_tree_column_controller_add_name_created;
    public static String db_tasks_tree_column_controller_add_descr_create_time;
    public static String db_tasks_tree_column_controller_add_name_last_run;
    public static String db_tasks_tree_column_controller_add_descr_start_time;
    public static String db_tasks_tree_column_controller_add_name_last_duration;
    public static String db_tasks_tree_column_controller_add_descr_run_duration;
    public static String db_tasks_tree_column_controller_add_name_last_result;
    public static String db_tasks_tree_column_controller_add_descr_last_result;
    public static String db_tasks_tree_column_controller_add_name_next_run;
    public static String db_tasks_tree_column_controller_add_descr_next_run;
    public static String db_tasks_tree_column_controller_add_name_description;
    public static String db_tasks_tree_column_controller_add_descr_task_description;
    public static String db_tasks_tree_column_controller_add_name_type;
    public static String db_tasks_tree_column_controller_add_descr_task_type;
    public static String db_tasks_tree_column_controller_add_name_category;
    public static String db_tasks_tree_column_controller_add_descr_category;
    public static String db_tasks_tree_column_controller_add_name_project;
    public static String db_tasks_tree_column_controller_add_descr_project;

    public static String db_tasks_view_filtered_tree_text_error_message;
    public static String db_tasks_view_column_controller_add_name_time;
    public static String db_tasks_view_column_controller_add_descr_start_time;
    public static String db_tasks_view_column_controller_add_name_duration;
    public static String db_tasks_view_column_controller_add_descr_task_duration;
    public static String db_tasks_view_column_controller_add_name_result;
    public static String db_tasks_view_column_controller_add_descr_task_result;
    public static String db_tasks_view_cell_text_success;
    public static String db_tasks_view_cell_text_in_progress;
    public static String db_tasks_view_adapter_label_database_tasks;
    public static String db_tasks_view_run_log_view;
    public static String db_tasks_view_run_log_delete;
    public static String db_tasks_view_run_log_confirm_remove;
    public static String db_tasks_view_run_log_confirm_delete_task;
    public static String db_tasks_view_clear_run_log_clear;
    public static String db_tasks_view_clear_run_log_confirm_clear;
    public static String db_tasks_view_clear_run_log_confirm_delete_log;
    public static String db_tasks_view_open_run_log_folder_open;

    public static String task_handler_copy_name_dialog_enter_task;
    public static String task_handler_delete_confirm_title_delete_task;
    public static String task_handler_delete_confirm_question_delete_task;
    public static String task_handler_delete_confirm_title_delete_tasks;
    public static String task_handler_delete_confirm_question_delete_tasks;
    public static String task_handler_delete_error_deleting_task_from_scheduler_title;
    public static String task_handler_delete_error_deleting_task_from_scheduler_message;
    public static String task_handler_delete_confirm_question_delete_task_folder;
    public static String task_handler_delete_folder_error_title;
    public static String task_handler_delete_folder_error_message;

    public static String task_handler_folder_create_dialog_title;
    public static String task_handler_folder_create_dialog_text_label_name;
    public static String task_handler_folder_create_dialog_text_label_folder_project;
    public static String task_handler_folder_create_error_title;
    public static String task_handler_folder_create_error_message;

    public static String task_handler_folder_rename_property_label;
    public static String task_handler_folder_rename_error_title;
    public static String task_handler_folder_rename_error_message;

    static {
        // initialize resource bundle
        NLS.initializeMessages(BUNDLE_NAME, TaskUIViewMessages.class);
    }

    private TaskUIViewMessages() {
    }
}
