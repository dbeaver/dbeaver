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
package org.jkiss.dbeaver.model.datadam.mcp;

import com.dbeaver.datadam.mcp.api.model.DDMcpDatabaseAuthentication;
import com.dbeaver.datadam.mcp.api.model.DDMcpDatabaseAuthentication.Authentication;
import com.dbeaver.datadam.mcp.api.model.DDMcpDatabaseAuthentication.Field;
import com.dbeaver.datadam.mcp.api.model.DDMcpDatabaseAuthentication.FieldType;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.access.DBAAuthCredentials;
import org.jkiss.dbeaver.model.access.DBACredentialsProvider;
import org.jkiss.dbeaver.model.access.DBAUserCredentialsProvider;
import org.jkiss.dbeaver.model.access.DBAuthUtils;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.connection.DBPDriverConfigurationType;
import org.jkiss.dbeaver.model.impl.auth.AuthModelDatabaseNative;
import org.jkiss.dbeaver.model.preferences.DBPPropertySource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

record DDMcpCredentialForm(@NotNull String modelId, @NotNull Authentication authentication, boolean missingRequiredInput) {
    @Nullable
    static DDMcpCredentialForm describe(@NotNull DBPDataSourceContainer source) {
        try {
            return describeModel(source);
        } catch (RuntimeException | ReflectiveOperationException e) {
            // Credential providers can fail. Never log their input or errors.
            return null;
        }
    }

    static boolean isCandidate(@NotNull DBPDataSourceContainer source) {
        return source.getConnectionConfiguration().getConfigurationType() == DBPDriverConfigurationType.MANUAL
            && !source.isSharedCredentials() && !source.getDriver().isAnonymousAccess()
            && !(source.getOrigin() instanceof DBACredentialsProvider) && source.getRegistry().getAuthCredentialsProvider() == null;
    }

    @Nullable
    private static DDMcpCredentialForm describeModel(@NotNull DBPDataSourceContainer source) throws ReflectiveOperationException {
        if (!isCandidate(source)) {
            return null;
        }
        var configuration = source.getConnectionConfiguration();
        var descriptor = DBAuthUtils.getRemoteCredentialsModel(source, configuration);
        if (descriptor == null) {
            return null;
        }
        boolean nativeModel = AuthModelDatabaseNative.ID.equals(descriptor.getId());
        // Native only needs an empty form and a username hint. Never load the saved password for it.
        DBPPropertySource properties;
        if (nativeModel) {
            properties = descriptor.createCredentialsSource(null, null);
        } else {
            var copy = DBPConnectionConfiguration.copyWithIndependentRuntimeAttributes(configuration);
            copy.getRuntimeAttribute().clear();
            properties = descriptor.createCredentialsSource(source, copy);
        }
        if (!(properties.getEditableValue() instanceof DBAAuthCredentials credentials)) {
            return null;
        }
        boolean missingRequiredInput = false;
        List<Field> fields = new ArrayList<>();
        for (var property : DBAuthUtils.getRemoteCredentialFields(descriptor.getInstance(), configuration, properties)) {
            boolean password = property.isPassword();
            boolean required = nativeModel
                ? !password || !source.getDriver().isAllowsEmptyPassword()
                : DBAuthUtils.isRemoteCredentialRequired(property, credentials);
            // A saved auth mode alone can make the secret store report saved credentials.
            if (!nativeModel && required) {
                var value = property.readValue(credentials, null, false);
                missingRequiredInput |= value == null || value instanceof String text && (password ? text.isEmpty() : text.isBlank());
            }
            var id = property.getId();
            String label = nativeModel ? null : property.getDisplayName();
            if (property.isBoolean() && !password) {
                var checked = Boolean.TRUE.equals(property.readValue(credentials, null, false));
                fields.add(new Field(id, FieldType.BOOLEAN, required, Boolean.toString(checked), label, null));
            } else if (!password && (property.getDataType().isEnum() || property.hasListValueProvider())) {
                var values = property.getPossibleValues(credentials);
                if (values == null || values.length == 0) {
                    return null;
                }
                var options = Arrays.stream(values)
                    .map(value -> value instanceof Enum<?> option ? option.name() : (String) value)
                    .toList();
                fields.add(new Field(id, FieldType.SELECT, required, null, label, options));
            } else {
                var hint = nativeModel && !password ? suggestedUsername(source) : null;
                fields.add(new Field(id, password ? FieldType.PASSWORD : FieldType.TEXT, required, hint, label, null));
            }
        }
        if (fields.stream().noneMatch(field -> field.type() == FieldType.PASSWORD)) {
            return null;
        }
        var id = descriptor.getId();
        var wireId = nativeModel ? id : DDMcpDatabaseAuthentication.PROPERTY_MODEL_PREFIX + id;
        var authentication = new Authentication(wireId, DDMcpDatabaseAuthentication.Interaction.FORM, fields);
        return new DDMcpCredentialForm(id, authentication, missingRequiredInput);
    }

    @Nullable
    private static String suggestedUsername(@NotNull DBPDataSourceContainer source) {
        var driver = source.getDriver();
        var configuration = source.getConnectionConfiguration();
        // Follow native authentication's username lookup without loading the password.
        String username = driver.getDataSourceProvider() instanceof DBAUserCredentialsProvider provider
            ? provider.getConnectionUserName(configuration) : configuration.getUserName();
        if (username == null || username.isBlank()) {
            username = driver.getDefaultUser();
        }
        return username == null || username.isBlank() || username.length() > 1024
            || username.contains("\r") || username.contains("\n") ? null : username;
    }
}
