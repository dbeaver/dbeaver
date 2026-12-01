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
package org.jkiss.dbeaver.ext.firebird.model;

public class FireBirdConstants  {

    public static final String TYPE_FIELD_TYPE = "RDB$FIELD_TYPE";
    public static final String TYPE_FIELD_SUB_TYPE = "RDB$FIELD_SUB_TYPE";
    public static final String TYPE_CHARACTER_SET_NAME = "RDB$CHARACTER_SET_NAME";

    /** Prefix of system objects and of the implicit domains Firebird creates for columns with a built-in type */
    public static final String SYSTEM_OBJECT_PREFIX = "RDB$";

    public static final String CHARSET_OCTETS = "OCTETS";
    public static final String CHARSET_BINARY = "BINARY";

    public static final int BLOB_SUB_TYPE_TEXT = 1;
}
