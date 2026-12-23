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
package org.jkiss.dbeaver.ext.firebird;

import org.jkiss.dbeaver.model.net.DBWUtils;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class FireBirdUtilsTest extends DBeaverUnitTest {

    @Test
    public void preservesAbsolutePathWithoutExplicitPort() {
        Assertions.assertEquals(
            new DBWUtils.ConnectivityParameters("db.example", null, "/var/db/demo.fdb", null, null),
            FireBirdUtils.parseRemoteUrl("jdbc:firebirdsql://db.example//var/db/demo.fdb")
        );
    }

    @Test
    public void separatesExplicitPortAndQueryFromDatabaseAlias() {
        Assertions.assertEquals(
            new DBWUtils.ConnectivityParameters("[::1]", "3051", "demo", null, null),
            FireBirdUtils.parseRemoteUrl("jdbc:firebirdsql://[::1]:3051/demo?encoding=UTF8")
        );
    }

    @Test
    public void rejectsEmbeddedUrl() {
        Assertions.assertNull(FireBirdUtils.parseRemoteUrl("jdbc:firebirdsql:embedded:/var/db/demo.fdb"));
    }
}
