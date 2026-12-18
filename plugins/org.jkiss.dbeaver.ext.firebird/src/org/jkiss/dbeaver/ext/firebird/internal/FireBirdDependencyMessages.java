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

public class FireBirdDependencyMessages extends NLS {
    private static final String BUNDLE_NAME = "org.jkiss.dbeaver.ext.firebird.internal.FireBirdDependencyMessages";

    public static String dependency_kind_table;
    public static String dependency_kind_view;
    public static String dependency_kind_table_trigger;
    public static String dependency_kind_database_trigger;
    public static String dependency_kind_check_constraint;
    public static String dependency_kind_computed_column;
    public static String dependency_kind_procedure;
    public static String dependency_kind_function;
    public static String dependency_kind_index;
    public static String dependency_kind_exception;
    public static String dependency_kind_domain;
    public static String dependency_kind_sequence;
    public static String dependency_kind_package;
    public static String dependency_kind_package_body;
    public static String dependency_kind_collation;
    public static String dependency_kind_other;

    static {
        NLS.initializeMessages(BUNDLE_NAME, FireBirdDependencyMessages.class);
    }

    private FireBirdDependencyMessages() {
    }
}
