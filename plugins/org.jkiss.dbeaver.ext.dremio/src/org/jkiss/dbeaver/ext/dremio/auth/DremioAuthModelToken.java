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
package org.jkiss.dbeaver.ext.dremio.auth;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ext.dremio.DremioConstants;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.impl.auth.AuthModelDatabaseNative;
import org.jkiss.dbeaver.model.impl.auth.AuthModelDatabaseNativeCredentials;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.utils.CommonUtils;

import java.util.Properties;

/**
 * Dremio Personal Access Token (PAT) authentication for Arrow Flight SQL connections.
 * Stores the token as the connection password and passes it via the {@code token} JDBC property.
 */
public class DremioAuthModelToken extends AuthModelDatabaseNative<DremioAuthModelToken.Credentials> {

    public static final String ID = "dremio_cloud_token";

    @NotNull
    @Override
    public Credentials createCredentials() {
        return new Credentials();
    }

    @Override
    public boolean isUserNameApplicable() {
        return false;
    }

    @Override
    public void collectConnectionProperties(
        @NotNull DBPDataSourceContainer dataSourceContainer,
        @NotNull Credentials credentials,
        @NotNull DBPConnectionConfiguration configuration,
        @NotNull Properties connectProps,
        boolean collectSecuredProps
    ) {
        String token = credentials.getUserPassword();
        if (collectSecuredProps && !CommonUtils.isEmpty(token)) {
            connectProps.putIfAbsent(DremioConstants.PROP_TOKEN, token);
        }
    }

    public static class Credentials extends AuthModelDatabaseNativeCredentials {
        @Nullable
        @Override
        @Property(hidden = true)
        public String getUserName() {
            return null;
        }
    }
}
