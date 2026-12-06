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
import org.jkiss.code.Nullable;

import java.sql.ResultSet;
import java.util.*;

/**
 * A role (MySQL 8.0+, MariaDB 10.0.5+).
 *
 * <p>A MySQL role is an account ({@code role@host}, the host is {@code %} by default) that can be granted to other
 * accounts. A MariaDB role has no host: it is stored with an empty host and referenced by its name only.
 */
public class MySQLRole extends MySQLUser {

    public MySQLRole(@Nullable MySQLDataSource dataSource, @Nullable ResultSet resultSet) {
        super(dataSource, resultSet);
    }

    @NotNull
    @Override
    public String getName() {
        return isHostless() ? getUserName() : super.getName();
    }

    @NotNull
    @Override
    public String getFullName() {
        return isHostless() ? quoteAccountPart(getUserName()) : super.getFullName();
    }

    @Override
    public boolean isRole() {
        return true;
    }

    /**
     * MariaDB roles have no host
     */
    private boolean isHostless() {
        return getHost() == null || getHost().isEmpty();
    }

    /**
     * {@code GRANT role TO grantee [WITH ADMIN OPTION]}
     */
    @NotNull
    public static String getGrantRoleStatement(@NotNull MySQLRole role, @NotNull MySQLUser grantee, boolean adminOption) {
        return "GRANT " + role.getFullName() + " TO " + grantee.getFullName() + (adminOption ? " WITH ADMIN OPTION" : "");
    }

    /**
     * {@code REVOKE role FROM grantee}
     */
    @NotNull
    public static String getRevokeRoleStatement(@NotNull MySQLRole role, @NotNull MySQLUser grantee) {
        return "REVOKE " + role.getFullName() + " FROM " + grantee.getFullName();
    }

    /**
     * Statements that change the roles granted to the grantee from {@code oldGrants} to {@code newGrants}:
     * grants and revokes first, then the default roles (a default role must be granted).
     */
    @NotNull
    public static List<String> getChangeRoleGrantsStatements(
        @NotNull MySQLUser grantee,
        @NotNull Collection<MySQLRoleGrant> oldGrants,
        @NotNull Collection<MySQLRoleGrant> newGrants,
        boolean mariaDB
    ) {
        Map<MySQLRole, MySQLRoleGrant> oldByRole = new LinkedHashMap<>();
        for (MySQLRoleGrant grant : oldGrants) {
            oldByRole.put(grant.getRole(), grant);
        }
        Map<MySQLRole, MySQLRoleGrant> newByRole = new LinkedHashMap<>();
        for (MySQLRoleGrant grant : newGrants) {
            newByRole.put(grant.getRole(), grant);
        }
        List<String> statements = new ArrayList<>();
        // MySQL drops a revoked role from the default roles, also when it is granted again right away
        boolean regrantedDefaultRole = false;
        for (MySQLRoleGrant oldGrant : oldGrants) {
            if (!newByRole.containsKey(oldGrant.getRole())) {
                statements.add(getRevokeRoleStatement(oldGrant.getRole(), grantee));
            }
        }
        for (MySQLRoleGrant newGrant : newGrants) {
            MySQLRole role = newGrant.getRole();
            MySQLRoleGrant oldGrant = oldByRole.get(role);
            if (oldGrant == null) {
                statements.add(getGrantRoleStatement(role, grantee, newGrant.isAdminOption()));
            } else if (newGrant.isAdminOption() && !oldGrant.isAdminOption()) {
                statements.add(getGrantRoleStatement(role, grantee, true));
            } else if (!newGrant.isAdminOption() && oldGrant.isAdminOption()) {
                if (mariaDB) {
                    statements.add("REVOKE ADMIN OPTION FOR " + role.getFullName() + " FROM " + grantee.getFullName());
                } else {
                    // MySQL can't revoke the admin option alone
                    statements.add(getRevokeRoleStatement(role, grantee));
                    statements.add(getGrantRoleStatement(role, grantee, false));
                    regrantedDefaultRole |= newGrant.isDefaultRole();
                }
            }
        }
        List<MySQLRole> oldDefaults = getDefaultRoles(oldGrants);
        List<MySQLRole> newDefaults = getDefaultRoles(newGrants);
        if (regrantedDefaultRole || !new HashSet<>(oldDefaults).equals(new HashSet<>(newDefaults))) {
            statements.add(getSetDefaultRolesStatement(grantee, newDefaults, mariaDB));
        }
        return statements;
    }

    @NotNull
    private static List<MySQLRole> getDefaultRoles(@NotNull Collection<MySQLRoleGrant> grants) {
        List<MySQLRole> roles = new ArrayList<>();
        for (MySQLRoleGrant grant : grants) {
            if (grant.isDefaultRole()) {
                roles.add(grant.getRole());
            }
        }
        return roles;
    }

    /**
     * Sets the roles which are activated when the grantee connects. MySQL accepts several default roles,
     * MariaDB only one ({@code SET DEFAULT ROLE role FOR user}).
     */
    @NotNull
    public static String getSetDefaultRolesStatement(@NotNull MySQLUser grantee, @NotNull List<MySQLRole> roles, boolean mariaDB) {
        StringJoiner roleList = new StringJoiner(", ");
        for (MySQLRole role : roles) {
            roleList.add(role.getFullName());
        }
        String roleNames = roles.isEmpty() ? "NONE" : roleList.toString();
        return "SET DEFAULT ROLE " + roleNames + (mariaDB ? " FOR " : " TO ") + grantee.getFullName();
    }
}
