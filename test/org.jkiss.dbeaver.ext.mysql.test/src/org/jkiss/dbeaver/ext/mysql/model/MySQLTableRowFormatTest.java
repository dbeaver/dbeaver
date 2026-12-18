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

import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link MySQLTable#addRowFormat(String, String)} on SHOW CREATE TABLE output of MySQL 8.4 and MariaDB 11.4.
 */
public class MySQLTableRowFormatTest extends DBeaverUnitTest {

    private static final String PLAIN = """
        CREATE TABLE `t_def` (
          `id` int NOT NULL,
          `c` varchar(10) DEFAULT NULL,
          PRIMARY KEY (`id`)
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='with ) paren'""";

    @Test
    public void rowFormatIsAppendedToTableOptions() {
        Assertions.assertEquals(
            PLAIN + " ROW_FORMAT=DYNAMIC",
            MySQLTable.addRowFormat(PLAIN, "Dynamic"));
    }

    @Test
    public void explicitRowFormatIsKept() {
        String ddl = """
            CREATE TABLE `t_comp` (
              `id` int NOT NULL,
              PRIMARY KEY (`id`)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=COMPRESSED""";
        Assertions.assertSame(ddl, MySQLTable.addRowFormat(ddl, "Compressed"));
    }

    @Test
    public void partitionClauseStaysLast() {
        String mysql = """
            CREATE TABLE `t_part` (
              `id` int NOT NULL,
              PRIMARY KEY (`id`)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
            /*!50100 PARTITION BY HASH (`id`)
            PARTITIONS 2 */""";
        Assertions.assertEquals(
            mysql.replace("utf8mb4_0900_ai_ci\n", "utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC\n"),
            MySQLTable.addRowFormat(mysql, "Dynamic"));

        String mariaDB = """
            CREATE TABLE `t_part` (
              `id` int(11) NOT NULL,
              PRIMARY KEY (`id`)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci
             PARTITION BY HASH (`id`)
            PARTITIONS 2""";
        Assertions.assertEquals(
            mariaDB.replace("utf8mb4_uca1400_ai_ci\n", "utf8mb4_uca1400_ai_ci ROW_FORMAT=DYNAMIC\n"),
            MySQLTable.addRowFormat(mariaDB, "Dynamic"));
    }

    @Test
    public void windowsLineEndings() {
        String ddl = PLAIN.replace("\n", "\r\n") + "\r\n";
        Assertions.assertEquals(
            PLAIN.replace("\n", "\r\n") + " ROW_FORMAT=COMPACT\r\n",
            MySQLTable.addRowFormat(ddl, "Compact"));
    }

    @Test
    public void unknownRowFormatOrDDL() {
        Assertions.assertSame(PLAIN, MySQLTable.addRowFormat(PLAIN, null));
        Assertions.assertSame(PLAIN, MySQLTable.addRowFormat(PLAIN, ""));
        Assertions.assertEquals("DDL is not available", MySQLTable.addRowFormat("DDL is not available", "Dynamic"));
    }
}
