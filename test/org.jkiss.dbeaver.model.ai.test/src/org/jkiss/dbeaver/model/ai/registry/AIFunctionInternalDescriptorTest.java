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
package org.jkiss.dbeaver.model.ai.registry;

import org.eclipse.core.runtime.ContributorFactorySimple;
import org.eclipse.core.runtime.IConfigurationElement;
import org.eclipse.core.runtime.IContributor;
import org.eclipse.core.runtime.IExtensionRegistry;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.RegistryFactory;
import org.eclipse.core.runtime.spi.RegistryStrategy;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.ai.AIConstants;
import org.jkiss.dbeaver.model.ai.AIFunctionDescriptor;
import org.jkiss.dbeaver.model.ai.AIFunctionPurpose;
import org.jkiss.dbeaver.model.ai.engine.openai.dto.OAITool;
import org.jkiss.dbeaver.model.app.DBPPlatform;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Arrays;
import java.util.List;
import java.util.PropertyResourceBundle;

class AIFunctionInternalDescriptorTest {
    @Test
    void localizedTableListKeepsEnglishProviderMetadata() throws Exception {
        Object token = new Object();
        var registry = RegistryFactory.createRegistry(new RegistryStrategy(null, null), token, token);
        try (
            var xml = AIFunctionDescriptor.class.getResourceAsStream("/plugin.xml");
            var messages = AIFunctionDescriptor.class.getResourceAsStream("/OSGI-INF/l10n/bundle_ru.properties")
        ) {
            Assertions.assertNotNull(xml);
            Assertions.assertNotNull(messages);
            Assertions.assertTrue(registry.addContribution(
                xml, ContributorFactorySimple.createContributor(AIConstants.AI_MODEL_PLUGIN_ID),
                false, "plugin.xml", new PropertyResourceBundle(messages), token
            ));
            var config = Arrays.stream(registry.getConfigurationElementsFor(AIFunctionInternalDescriptor.EXTENSION_ID))
                .filter(element -> "listTableNames".equals(element.getAttribute("id")))
                .findFirst().orElseThrow();
            var toolbox = Mockito.mock(AIToolboxInternalDescriptor.class);
            Mockito.when(toolbox.getToolboxId()).thenReturn(AIConstants.INTERNAL_TOOLBOX_ID);
            var function = new AIFunctionInternalDescriptor(toolbox, config);

            Assertions.assertEquals("Список таблиц", function.getName());
            Assertions.assertEquals(
                "Показывает таблицы и представления выбранной базы данных или схемы.",
                function.getUserDescription()
            );
            Assertions.assertEquals("List table names", function.getAiName());
            var tool = OAITool.fromDescriptor(function);
            Assertions.assertEquals("db_listTableNames", tool.name);
            Assertions.assertTrue(tool.description.startsWith("List qualified table and view names"));
            String parameterDescription = tool.parameters.properties.get("schemaNames").description;
            Assertions.assertTrue(parameterDescription.startsWith("Comma-separated names"));
        } finally {
            registry.stop(token);
        }
    }

    @Test
    void preservesFallbacksForExistingContributions() {
        var config = configuration();
        Mockito.when(config.getAttribute("description")).thenReturn("Run a query.");
        var function = new AIFunctionInternalDescriptor(Mockito.mock(AIToolboxInternalDescriptor.class), config);
        Assertions.assertEquals("Query", function.getAiName());
        Assertions.assertNull(function.getUserDescription());
        Assertions.assertEquals("Run a query.", function.getAiDescription());
    }

    @Test
    void exposesDamFunctionsOnlyToDataDamMcp() {
        var extensions = Mockito.mock(IExtensionRegistry.class);
        var platform = Mockito.mock(DBPPlatform.class, Mockito.RETURNS_DEEP_STUBS);
        IConfigurationElement[] definitions = Arrays.stream(AIFunctionPurpose.values()).map(purpose -> {
            var config = configuration();
            Mockito.when(config.getName()).thenReturn("function");
            Mockito.when(config.getAttribute("id")).thenReturn(purpose.name());
            Mockito.when(config.getAttribute("purpose")).thenReturn(purpose.name());
            Mockito.when(config.getAttribute("class")).thenReturn("test.Function");
            return config;
        }).toArray(IConfigurationElement[]::new);
        Mockito.when(extensions.getConfigurationElementsFor(AIFunctionInternalDescriptor.EXTENSION_ID)).thenReturn(definitions);
        Mockito.when(extensions.getConfigurationElementsFor(AIFunctionImplementationDescriptor.EXTENSION_ID))
            .thenReturn(new IConfigurationElement[0]);
        try (var eclipse = Mockito.mockStatic(Platform.class, Mockito.withSettings().mockMaker("mock-maker-inline"));
             var workbench = Mockito.mockStatic(DBWorkbench.class, Mockito.withSettings().mockMaker("mock-maker-inline"))) {
            eclipse.when(Platform::getExtensionRegistry).thenReturn(extensions);
            workbench.when(DBWorkbench::getPlatform).thenReturn(platform);
            var registry = new AIFunctionInternalRegistry(Mockito.mock(AIToolboxInternalDescriptor.class));

            Assertions.assertEquals(List.of("TOOL", "ALL"), functionIds(registry, AIFunctionPurpose.TOOL));
            Assertions.assertEquals(List.of("MCP", "ALL"), functionIds(registry, AIFunctionPurpose.MCP));
            Assertions.assertEquals(List.of("MCP", "DAM", "ALL"), functionIds(registry, AIFunctionPurpose.DAM));
            Assertions.assertEquals(List.of("TOOL", "MCP", "ALL"), functionIds(registry, AIFunctionPurpose.ALL));
        }
    }

    @NotNull
    private List<String> functionIds(@NotNull AIFunctionInternalRegistry registry, @NotNull AIFunctionPurpose purpose) {
        return registry.getAllFunctions(purpose).stream().map(AIFunctionDescriptor::getId).toList();
    }

    @Test
    void usesMcpDefaultsWhenXmlOmitsHints() {
        var descriptor = new AIFunctionInternalDescriptor(Mockito.mock(AIToolboxInternalDescriptor.class), configuration());
        Assertions.assertFalse(descriptor.isReadOnlyHint());
        Assertions.assertTrue(descriptor.isDestructiveHint());
        Assertions.assertFalse(descriptor.isIdempotentHint());
    }

    @Test
    void readsExplicitHintsFromXml() {
        var config = configuration();
        Mockito.when(config.getAttribute("readOnlyHint")).thenReturn("true");
        Mockito.when(config.getAttribute("destructiveHint")).thenReturn("false");
        Mockito.when(config.getAttribute("idempotentHint")).thenReturn("true");
        var descriptor = new AIFunctionInternalDescriptor(Mockito.mock(AIToolboxInternalDescriptor.class), config);
        Assertions.assertTrue(descriptor.isReadOnlyHint());
        Assertions.assertFalse(descriptor.isDestructiveHint());
        Assertions.assertTrue(descriptor.isIdempotentHint());
    }

    @Test
    void readsDangerousFlagAndParameterPreview() {
        var config = configuration();
        var contributor = config.getContributor();
        var parameter = Mockito.mock(IConfigurationElement.class);
        Mockito.when(parameter.getContributor()).thenReturn(contributor);
        Mockito.when(parameter.getAttribute("name")).thenReturn("sqlQuery");
        Mockito.when(parameter.getAttribute("preview")).thenReturn("sql");
        Mockito.when(config.getAttribute("dangerous")).thenReturn("true");
        Mockito.when(config.getChildren("parameter")).thenReturn(new IConfigurationElement[] { parameter });
        var descriptor = new AIFunctionInternalDescriptor(Mockito.mock(AIToolboxInternalDescriptor.class), config);
        Assertions.assertTrue(descriptor.isDangerous());
        Assertions.assertEquals("sql", descriptor.getParameters()[0].getPreview());

        var plain = new AIFunctionInternalDescriptor(Mockito.mock(AIToolboxInternalDescriptor.class), configuration());
        Assertions.assertFalse(plain.isDangerous());
    }

    @NotNull
    private IConfigurationElement configuration() {
        var config = Mockito.mock(IConfigurationElement.class);
        var contributor = Mockito.mock(IContributor.class);
        Mockito.when(config.getContributor()).thenReturn(contributor);
        Mockito.when(contributor.getName()).thenReturn("org.jkiss.dbeaver.model.ai");
        Mockito.when(config.getAttribute("id")).thenReturn("query");
        Mockito.when(config.getAttribute("name")).thenReturn("Query");
        Mockito.when(config.getChildren("parameter")).thenReturn(new IConfigurationElement[0]);
        return config;
    }
}
