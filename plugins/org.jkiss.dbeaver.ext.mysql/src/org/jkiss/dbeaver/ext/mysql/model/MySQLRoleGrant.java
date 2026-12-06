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
package org.jkiss.dbeaver.ext.mysql.model;

import org.jkiss.code.NotNull;

/**
 * A role granted to a user or to another role
 */
public class MySQLRoleGrant {

    @NotNull
    private final MySQLRole role;
    private final boolean adminOption;
    private final boolean defaultRole;

    public MySQLRoleGrant(@NotNull MySQLRole role, boolean adminOption, boolean defaultRole) {
        this.role = role;
        this.adminOption = adminOption;
        this.defaultRole = defaultRole;
    }

    @NotNull
    public MySQLRole getRole() {
        return role;
    }

    /**
     * The grantee may grant the role to others
     */
    public boolean isAdminOption() {
        return adminOption;
    }

    /**
     * The role is activated when the grantee connects
     */
    public boolean isDefaultRole() {
        return defaultRole;
    }
}
