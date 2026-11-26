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
package org.jkiss.dbeaver.ext.firebird.internal;

import org.eclipse.osgi.util.NLS;

public class FireBirdMessages extends NLS {
    private static final String BUNDLE_NAME = "org.jkiss.dbeaver.ext.firebird.internal.FireBirdMessages";

    public static String action_alter_trigger;
    public static String action_comment_index;
    public static String action_comment_trigger;
    public static String action_create_trigger;
    public static String action_set_column_domain;
    public static String action_set_index_state;
    public static String task_load_domain_types;
    public static String task_load_object_dependencies;
    public static String task_load_user_attributes;

    static {
        NLS.initializeMessages(BUNDLE_NAME, FireBirdMessages.class);
    }

    private FireBirdMessages() {
    }
}
