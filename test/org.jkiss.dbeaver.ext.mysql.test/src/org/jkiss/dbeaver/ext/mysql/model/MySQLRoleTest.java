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
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * Unit tests for the role statements of {@link MySQLRole}.
 */
public class MySQLRoleTest extends DBeaverUnitTest {

    private final MySQLUser alice = account(new MySQLUser(null, null), "alice", "%");
    // MySQL roles have a host, MariaDB roles don't
    private final MySQLRole read = account(new MySQLRole(null, null), "r_read", "%");
    private final MySQLRole write = account(new MySQLRole(null, null), "r_write", "%");
    private final MySQLRole mariaRead = account(new MySQLRole(null, null), "r_read", "");
    private final MySQLRole mariaWrite = account(new MySQLRole(null, null), "r_write", "");

    @NotNull
    private static <T extends MySQLUser> T account(@NotNull T account, @NotNull String name, @NotNull String host) {
        account.setUserName(name);
        account.setHost(host);
        return account;
    }

    @NotNull
    private List<String> change(@NotNull List<MySQLRoleGrant> oldGrants, @NotNull List<MySQLRoleGrant> newGrants, boolean mariaDB) {
        return MySQLRole.getChangeRoleGrantsStatements(alice, oldGrants, newGrants, mariaDB);
    }

    @Test
    public void roleNames() {
        Assertions.assertEquals("r_read@%", read.getName());
        Assertions.assertEquals("`r_read`@`%`", read.getFullName());
        Assertions.assertEquals("r_read", mariaRead.getName());
        Assertions.assertEquals("`r_read`", mariaRead.getFullName());
    }

    @Test
    public void grantWithSeveralDefaultRoles() {
        Assertions.assertEquals(
            List.of(
                "GRANT `r_read`@`%` TO `alice`@`%`",
                "GRANT `r_write`@`%` TO `alice`@`%` WITH ADMIN OPTION",
                "SET DEFAULT ROLE `r_read`@`%`, `r_write`@`%` TO `alice`@`%`"),
            change(List.of(), List.of(new MySQLRoleGrant(read, false, true), new MySQLRoleGrant(write, true, true)), false));
    }

    @Test
    public void revokeDefaultRole() {
        Assertions.assertEquals(
            List.of("REVOKE `r_read`@`%` FROM `alice`@`%`", "SET DEFAULT ROLE NONE TO `alice`@`%`"),
            change(List.of(new MySQLRoleGrant(read, false, true)), List.of(), false));
    }

    @Test
    public void unchangedGrantsGiveNoStatements() {
        List<MySQLRoleGrant> grants = List.of(new MySQLRoleGrant(read, true, true));
        Assertions.assertEquals(List.of(), change(grants, List.of(new MySQLRoleGrant(read, true, true)), false));
    }

    @Test
    public void mysqlRevokesAdminOptionByGrantingAgain() {
        // The revoke drops the role from the default roles: they are set again
        Assertions.assertEquals(
            List.of(
                "REVOKE `r_read`@`%` FROM `alice`@`%`",
                "GRANT `r_read`@`%` TO `alice`@`%`",
                "SET DEFAULT ROLE `r_read`@`%` TO `alice`@`%`"),
            change(List.of(new MySQLRoleGrant(read, true, true)), List.of(new MySQLRoleGrant(read, false, true)), false));
    }

    @Test
    public void mariaDBRevokesAdminOption() {
        Assertions.assertEquals(
            List.of("REVOKE ADMIN OPTION FOR `r_read` FROM `alice`@`%`"),
            change(List.of(new MySQLRoleGrant(mariaRead, true, false)), List.of(new MySQLRoleGrant(mariaRead, false, false)), true));
    }

    @Test
    public void mariaDBDefaultRole() {
        Assertions.assertEquals(
            List.of("GRANT `r_write` TO `alice`@`%`", "SET DEFAULT ROLE `r_write` FOR `alice`@`%`"),
            change(
                List.of(new MySQLRoleGrant(mariaRead, false, true)),
                List.of(new MySQLRoleGrant(mariaRead, false, false), new MySQLRoleGrant(mariaWrite, false, true)),
                true));
    }
}
