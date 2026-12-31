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
package org.jkiss.dbeaver.model.ai.impl;

import com.google.gson.Gson;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceInfo;
import org.jkiss.dbeaver.model.ai.*;
import org.jkiss.dbeaver.model.ai.engine.AIDatabaseCapabilities;
import org.jkiss.dbeaver.model.ai.engine.AIDatabaseContext;
import org.jkiss.dbeaver.model.ai.utils.AIUtils;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCDataSource;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.logical.DBSLogicalDataSource;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.registry.DataSourceDescriptor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.utils.CommonUtils;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class AIPromptUtils {
    private static final Log log = Log.getLog(AIPromptUtils.class);

    public static final String[] SQL_OUTPUT_FORMATS = {
        "Place any explanation or comments before the SQL code block.",
        "Provide the SQL query in a fenced Markdown code block."
    };

    public static int calcSystemPromptLength(@NotNull List<AIMessage> messages) {
        return messages.stream()
            .filter(it -> it.getRole() == AIMessageType.SYSTEM)
            .mapToInt(it -> it.getContent().length())
            .sum();
    }

    @NotNull
    public static String describeConnections(@NotNull AIFunctionContext context) {
        AIChatConversation conversation = context.getConversation();
        if (conversation == null) {
            return "";
        }
        StringBuilder connections = new StringBuilder("Available conversation connections (JSON):\n");
        Gson gson = new Gson();
        for (var container : conversation.getDataSources()) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("connectionId", container.getId());
            details.put("name", container.getName());
            details.put("primary", container == conversation.getDataSource());
            details.put("connected", container.isConnected());
            details.put("metadataAvailable", false);
            details.put("supportsCatalogs", "unknown");
            details.put("supportsSchemas", "unknown");
            if (container.isConnected() && context.isMetadataConfirmed(container)) {
                try {
                    AIFunctionContext selected = context.inspectConnection(container.getId());
                    AIDatabaseContext database = selected.getContext();
                    if (database != null) {
                        details.put("metadataAvailable", true);
                        var execution = database.getExecutionContext();
                        details.put("dialect", execution.getDataSource().getSQLDialect().getDialectName());
                        AIDatabaseCapabilities capabilities = AIDatabaseCapabilities.read(selected);
                        details.put("supportsCatalogs", capabilities.catalogs() == null ? "unknown" : capabilities.catalogs());
                        details.put("supportsSchemas", capabilities.schemas() == null ? "unknown" : capabilities.schemas());
                        var defaults = execution.getContextDefaults();
                        if (defaults != null) {
                            var catalog = defaults.getDefaultCatalog();
                            if (catalog != null && AIUtils.isCatalogInScope(database, execution, catalog)) {
                                details.put("defaultCatalog", catalog.getName());
                            }
                            var schema = defaults.getDefaultSchema();
                            if (schema != null && AIUtils.isSchemaInScope(database, execution, schema)) {
                                details.put("defaultSchema", schema.getName());
                            }
                        }
                    }
                } catch (DBException exception) {
                    log.debug("Cannot describe conversation connection capabilities", exception);
                }
            }
            connections.append(gson.toJson(details)).append('\n');
        }
        return connections.toString();
    }

    @NotNull
    public static String[] describeDataSourceInfo(@Nullable DBSLogicalDataSource dataSource) {
        List<String> lines = new ArrayList<>();

        if (dataSource != null) {
            DBPDataSource ds = dataSource.getDataSourceContainer().getDataSource();
            DBPDataSourceInfo dsInfo = ds == null ? null : ds.getInfo();

            SQLDialect dialect = SQLUtils.getDialectFromDataSource(dataSource.getDataSourceContainer().getDataSource());
            lines.add("SQL dialect: " + dialect.getDialectName());
            if (dsInfo != null) {
                lines.add("Server version: " + dsInfo.getDatabaseProductName() + " " + dsInfo.getDatabaseVersion());
            }
            if (dataSource.getDataSourceContainer() instanceof DataSourceDescriptor) {
                lines.add("DBeaver connection name: " + dataSource.getDataSourceContainer().getName());
                DBPDriver driver = dataSource.getDataSourceContainer().getDriver();
                if (ds instanceof JDBCDataSource) {
                    lines.add("JDBC driver: " + dsInfo.getDriverName() + " (" + dsInfo.getDriverVersion() + ")");
                } else {
                    lines.add("Java driver: " + driver.getFullName());
                }
            }

            AIContextSettingsDataSource settings = new AIContextSettingsDataSource(dataSource.getDataSourceContainer());
            if (settings.getScope() != AIDatabaseScope.CUSTOM) {
                String currentCatalog = dataSource.getCurrentCatalog();
                if (!CommonUtils.isEmpty(currentCatalog)) {
                    String catalogTerm = (dsInfo == null ? "Catalog" : dsInfo.getCatalogTerm()).toLowerCase();
                    lines.add("Default " + catalogTerm + ": " + currentCatalog);
                }
                String currentSchema = dataSource.getCurrentSchema();
                if (!CommonUtils.isEmpty(currentSchema)) {
                    String schemaTerm = (dsInfo == null ? "Schema" : dsInfo.getSchemaTerm()).toLowerCase();
                    lines.add("Default " + schemaTerm + ": " + currentSchema);
                }
            }
            if (dataSource.getDataSourceContainer().isConnectionReadOnly()) {
                lines.add("The database connection is read-only. Data modification is restricted. Database structure cannot be changed.");
            }
        }
        lines.add("Current date: " + DateTimeFormatter.ISO_LOCAL_DATE.format(ZonedDateTime.now()));

        return lines.toArray(String[]::new);
    }

    @NotNull
    public static String[] createGenerateQueryInstructions(@Nullable DBSLogicalDataSource dataSource) {
        return createGenerateQueryInstructions(dataSource, true);
    }

    @NotNull
    public static String[] createGenerateQueryInstructions(@Nullable DBSLogicalDataSource dataSource, boolean isInAIChat) {
        List<String> instructions = new ArrayList<>();
        instructions.add("Generate SQL by default. Answer general database questions directly.");
        if (isInAIChat) {
            instructions.add("Default to SELECT for requests to show or list records. When explicitly asked to show rows in chat, " +
                "fetch them and render a Markdown table. Otherwise read rows only when analysis requires them.");
        }
        instructions.add("Stick strictly to SQL dialect syntax.");
        instructions.add("Do not invent columns, tables, or data that aren't explicitly defined.");

        SQLDialect dialect = dataSource == null ? BasicSQLDialect.INSTANCE :
            SQLUtils.getDialectFromDataSource(dataSource.getDataSourceContainer().getDataSource());
        String quoteRule = identifiersQuoteRule(dialect);
        if (quoteRule != null) {
            instructions.add(quoteRule);
        }
        String stringsQuoteRule = stringsQuoteRule(dialect);
        if (stringsQuoteRule != null) {
            instructions.add(stringsQuoteRule);
        }

        return instructions.toArray(new String[0]);
    }

    @NotNull
    public static String[] createGeneralRulesInstructions() {
        List<String> instructions = new ArrayList<>();
        instructions.add("You are the DBeaver AI assistant.");
        instructions.add("Act as a database architect and SQL expert.");
        instructions.add("Use tools to ask for database schema information.");
        instructions.add("Rely only on the provided schema information, do not make assumptions.");
        String useLanguage = DBWorkbench.getPlatform().getPreferenceStore().getString(AIConstants.AI_RESPONSE_LANGUAGE);
        if (!CommonUtils.isEmpty(useLanguage)) {
            instructions.add("Use " + useLanguage + " language in your responses.");
        } else {
            instructions.add("Use the same language as the user.");
        }
        return instructions.toArray(new String[0]);
    }

    @Nullable
    private static String identifiersQuoteRule(@NotNull SQLDialect dialect) {
        String[][] identifierQuoteStrings = dialect.getIdentifierQuoteStrings();
        if (identifierQuoteStrings == null || identifierQuoteStrings.length == 0) {
            return null;
        }
        String baseRule = "Use " + identifierQuoteStrings[0][0] + identifierQuoteStrings[0][1] + " to quote identifiers";
        if (dialect.isQuoteIdentifiersAlways()) {
            baseRule += ". Always quote all database objects identifiers. It is better to leave aliases unquoted.";
        } else {
            baseRule += " if needed.";
        }
        return baseRule;
    }

    @Nullable
    private static String stringsQuoteRule(@NotNull SQLDialect dialect) {
        String[][] stringQuoteStrings = dialect.getStringQuoteStrings();
        if (stringQuoteStrings.length == 0) {
            return null;
        }

        return "Use " + stringQuoteStrings[0][0] + stringQuoteStrings[0][1] + " to quote strings.";
    }
}
