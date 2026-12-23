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

import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBConstants;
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

    @Test
    public void detectsEmbeddedDriverAndUrl() {
        Assertions.assertTrue(FireBirdUtils.isEmbeddedConnection("jaybird_embedded", null));
        Assertions.assertTrue(FireBirdUtils.isEmbeddedConnection("jaybird", "jdbc:firebirdsql:embedded:/var/db/demo.fdb"));
        Assertions.assertFalse(FireBirdUtils.isEmbeddedConnection("jaybird", "jdbc:firebirdsql://db.example/demo"));
    }

    @Test
    public void readsAndDecodesAuthenticationFromUrl() throws DBException {
        var properties = FireBirdUtils.getUrlAuthenticationProperties(
            "jdbc:firebirdsql://db.example/demo?user_name=demo%20user;password=a%2Bb%26c%3B%3D&encoding=UTF8"
        );
        Assertions.assertEquals("demo user", properties.getProperty(DBConstants.PROP_USER));
        Assertions.assertEquals("a+b&c;=", properties.getProperty(DBConstants.PROP_PASSWORD));
        Assertions.assertEquals(2, properties.size());
    }

    @Test
    public void preservesExplicitEmptyAuthenticationProperty() throws DBException {
        var properties = FireBirdUtils.getUrlAuthenticationProperties("jdbc:firebirdsql://db.example/demo?password=");
        Assertions.assertEquals("", properties.getProperty(DBConstants.PROP_PASSWORD, "fallback"));
        Assertions.assertEquals("fallback", properties.getProperty(DBConstants.PROP_USER, "fallback"));
    }
}
