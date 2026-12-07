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
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.struct.DBSObjectState;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link MySQLUser#getFullName()}: the account is rendered as back-tick quoted
 * identifiers, which mean the same regardless of NO_BACKSLASH_ESCAPES in sql_mode.
 */
public class MySQLUserAccountTest extends DBeaverUnitTest {

    @NotNull
    private static MySQLUser user(@NotNull String userName, @NotNull String host) {
        MySQLUser user = new MySQLUser(null, null);
        user.setUserName(userName);
        user.setHost(host);
        return user;
    }

    @Test
    public void plainAccountIsQuoted() {
        Assertions.assertEquals("`app`@`%`", user("app", "%").getFullName());
    }

    @Test
    public void singleQuoteNeedsNoEscaping() {
        Assertions.assertEquals("`o'brien`@`ho'st`", user("o'brien", "ho'st").getFullName());
    }

    @Test
    public void backtickIsDoubledInBothParts() {
        Assertions.assertEquals("`a``b`@`c``d`", user("a`b", "c`d").getFullName());
    }

    @Test
    public void backslashIsKeptLiterally() {
        // No backslash escaping inside back-ticks, so the result doesn't depend on NO_BACKSLASH_ESCAPES
        Assertions.assertEquals("`a\\b`@`%`", user("a\\b", "%").getFullName());
        Assertions.assertEquals("`x\\`@`%`", user("x\\", "%").getFullName());
    }

    @Test
    public void anonymousAccountIsQuoted() {
        Assertions.assertEquals("``@`localhost`", user("", "localhost").getFullName());
    }

    @Test
    public void lockFlagOfMySQLAndMariaDB() {
        // MySQL: mysql.user.account_locked; MariaDB: JSON_VALUE(global_priv.Priv, '$.account_locked')
        Assertions.assertTrue(MySQLUser.isLockedFlag("Y"));
        Assertions.assertTrue(MySQLUser.isLockedFlag("true"));
        Assertions.assertTrue(MySQLUser.isLockedFlag("1"));
        Assertions.assertFalse(MySQLUser.isLockedFlag("N"));
        Assertions.assertFalse(MySQLUser.isLockedFlag("false"));
        Assertions.assertFalse(MySQLUser.isLockedFlag("0"));
        Assertions.assertFalse(MySQLUser.isLockedFlag(""));
        Assertions.assertFalse(MySQLUser.isLockedFlag(null));
    }

    @Test
    public void lockedUserHasLockOverlay() {
        MySQLUser user = user("app", "%");
        Assertions.assertEquals(DBSObjectState.NORMAL, user.getObjectState());
        user.setLocked(true);
        Assertions.assertEquals(DBIcon.OVER_LOCK, user.getObjectState().getOverlayImage());
    }

    @Test
    public void accountLockStatement() {
        Assertions.assertEquals("ALTER USER `app`@`%` ACCOUNT LOCK", user("app", "%").getAccountLockStatement(true));
        Assertions.assertEquals("ALTER USER `app`@`localhost` ACCOUNT UNLOCK", user("app", "localhost").getAccountLockStatement(false));
        Assertions.assertEquals("ALTER USER `a``b`@`10.0.%` ACCOUNT LOCK", user("a`b", "10.0.%").getAccountLockStatement(true));
    }

    @Test
    public void granteeOfPlainAccount() {
        Assertions.assertEquals("app@%", MySQLDataSource.granteeToKey("'app'@'%'"));
        Assertions.assertEquals("@localhost", MySQLDataSource.granteeToKey("''@'localhost'"));
        Assertions.assertNull(MySQLDataSource.granteeToKey("app"));
    }

    @Test
    public void granteeEscapesAreDecoded() {
        // INFORMATION_SCHEMA quotes GRANTEE parts as string literals: the key must be the raw user@host
        Assertions.assertEquals("o'brien@%", MySQLDataSource.granteeToKey("'o\\'brien'@'%'"));
        Assertions.assertEquals("o'brien@%", MySQLDataSource.granteeToKey("'o''brien'@'%'"));
        Assertions.assertEquals("a\\b@%", MySQLDataSource.granteeToKey("'a\\\\b'@'%'"));
        Assertions.assertEquals("app@10.0.%", MySQLDataSource.granteeToKey("'app'@'10.0.%'"));
    }
}
