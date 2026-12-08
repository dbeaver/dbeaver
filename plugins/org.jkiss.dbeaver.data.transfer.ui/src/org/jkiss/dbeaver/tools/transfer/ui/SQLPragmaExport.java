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
package org.jkiss.dbeaver.tools.transfer.ui;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.jkiss.dbeaver.model.impl.PropertyDescriptor;
import org.jkiss.dbeaver.model.preferences.DBPPropertyDescriptor;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLPragmaHandler;
import org.jkiss.dbeaver.model.struct.DBSDataContainer;
import org.jkiss.dbeaver.tasks.ui.wizard.TaskConfigurationWizardDialog;
import org.jkiss.dbeaver.tools.transfer.DTConstants;
import org.jkiss.dbeaver.tools.transfer.DataTransferSettings;
import org.jkiss.dbeaver.tools.transfer.DataTransferState;
import org.jkiss.dbeaver.tools.transfer.database.DatabaseTransferProducer;
import org.jkiss.dbeaver.tools.transfer.registry.DataTransferNodeDescriptor;
import org.jkiss.dbeaver.tools.transfer.registry.DataTransferProcessorDescriptor;
import org.jkiss.dbeaver.tools.transfer.registry.DataTransferRegistry;
import org.jkiss.dbeaver.tools.transfer.stream.StreamTransferConsumer;
import org.jkiss.dbeaver.tools.transfer.ui.wizard.DataTransferWizard;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.utils.CommonUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;

public class SQLPragmaExport implements SQLPragmaHandler {
    private static final Log log = Log.getLog(SQLPragmaExport.class);

    public static final String PARAMETER_TYPE = "type";
    public static final String PARAMETER_INCLUDE_PIPES = "includePipesConfiguration";
    public static final String PARAMETER_SEARCH_SIMILAR = "searchSimilar";

    private static final String PRODUCER_NODE_ID = "database_producer";
    private static final String CONSUMER_NODE_ID = "stream_consumer";
    private static final String PROCESSOR_ID_PREFIX = CONSUMER_NODE_ID + ":stream.";

    @Override
    public int processPragma(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBSDataContainer container,
        @NotNull Map<String, Object> parameters
    ) throws DBException {
        return processPragma(monitor, Collections.singleton(container), parameters);
    }

    public int processPragma(
        @NotNull DBRProgressMonitor monitor,
        @NotNull Collection<? extends DBSDataContainer> containers,
        @NotNull Map<String, Object> parameters
    ) throws DBException {
        if (containers.isEmpty()) {
            throw new DBException("No tables to export");
        }
        final String type = JSONUtils.getString(parameters, PARAMETER_TYPE);
        final boolean includePipes = JSONUtils.getBoolean(parameters, PARAMETER_INCLUDE_PIPES, false);
        final boolean searchSimilar = JSONUtils.getBoolean(parameters, PARAMETER_SEARCH_SIMILAR, false);
        if (CommonUtils.isEmpty(type)) {
            throw new DBException("`type` attribute is mandatory");
        }

        final DataTransferRegistry registry = DataTransferRegistry.getInstance();
        final DataTransferNodeDescriptor producerNode = registry.getNodeById(PRODUCER_NODE_ID);
        final DataTransferNodeDescriptor consumerNode = registry.getNodeById(CONSUMER_NODE_ID);
        final DataTransferProcessorDescriptor processor = findProcessor(registry, consumerNode, type, searchSimilar);

        if (processor == null) {
            throw new DBException("Can't find processor of type '" + type + "'");
        }

        // Only a wizard with a target selection page needs pages for alternative targets.
        List<StreamTransferConsumer> consumers = includePipes ? null : new ArrayList<>(containers.size());
        List<DatabaseTransferProducer> producers = new ArrayList<>(containers.size());
        for (DBSDataContainer container : containers) {
            producers.add(new DatabaseTransferProducer(container, null));
            if (consumers != null) {
                consumers.add(new StreamTransferConsumer());
            }
        }

        final DataTransferSettings settings = new DataTransferSettings(
            producers,
            consumers,
            Map.of(
                DTConstants.PROP_PRODUCER_TYPE, producerNode.getId(),
                DTConstants.PROP_CONSUMER_TYPE, consumerNode.getId(),
                DTConstants.PROP_PROCESSOR_TYPE, processor.getId(),
                DTConstants.PROP_PROCESSORS_LIST, Map.of(
                    processor.getFullId(), createProcessorSettings(processor, parameters)
                ),
                producerNode.getNodeClass().getSimpleName(), createProducerSettings(parameters),
                consumerNode.getNodeClass().getSimpleName(), createConsumerSettings(parameters)
            ),
            new DataTransferState(),
            true,
            true,
            false,
            false
        );

        UIUtils.asyncExec(() -> {
            final DataTransferWizard wizard = new DataTransferWizard(null, settings, true) {
                @Override
                protected boolean includePipesConfigurationPage() {
                    return includePipes;
                }
            };

            new TaskConfigurationWizardDialog(UIUtils.getActiveWorkbenchWindow(), wizard).open();
        });

        return RESULT_CONSUME_PRAGMA | RESULT_CONSUME_QUERY;
    }

    @Nullable
    private static DataTransferProcessorDescriptor findProcessor(
        @NotNull DataTransferRegistry registry,
        @NotNull DataTransferNodeDescriptor consumerNode,
        @NotNull String type,
        boolean searchSimilar
    ) {
        DataTransferProcessorDescriptor processor = registry.getProcessor(PROCESSOR_ID_PREFIX + type);
        if (!searchSimilar) {
            return processor;
        }

        for (DataTransferProcessorDescriptor descriptor : consumerNode.getProcessors()) {
            if (type.equalsIgnoreCase(descriptor.getAIFormatId())) {
                return descriptor;
            }
        }
        if (processor != null) {
            return processor;
        }
        for (DataTransferProcessorDescriptor descriptor : consumerNode.getProcessors()) {
            if (type.equalsIgnoreCase(descriptor.getShortId())) {
                return descriptor;
            }
        }
        for (DataTransferProcessorDescriptor descriptor : consumerNode.getProcessors()) {
            if (type.equalsIgnoreCase(descriptor.getProcessorFileExtension())) {
                return descriptor;
            }
        }
        return null;
    }

    @NotNull
    private static Map<String, Object> createProducerSettings(@NotNull Map<String, Object> parameters) {
        // TODO: Do we need to sanitize input data here?
        return JSONUtils.getObject(parameters, DTConstants.PROP_PRODUCER_TYPE);
    }

    @NotNull
    private static Map<String, Object> createConsumerSettings(
        @NotNull Map<String, Object> parameters) {
        // TODO: Do we need to sanitize input data here?
        return JSONUtils.getObject(parameters, DTConstants.PROP_CONSUMER_TYPE);
    }

    @NotNull
    private static Map<String, Object> createProcessorSettings(
        @NotNull DataTransferProcessorDescriptor processor,
        @NotNull Map<String, Object> parameters
    ) {
        final Map<String, Object> properties = new HashMap<>();
        final StringJoiner names = new StringJoiner(",");

        for (DBPPropertyDescriptor property : processor.getProperties()) {
            properties.put(property.getId(), property.getDefaultValue());
            names.add(property.getId());
        }

        for (Map.Entry<String, Object> property : JSONUtils.getObject(parameters, DTConstants.PROP_PROCESSOR_TYPE).entrySet()) {
            final DBPPropertyDescriptor propertyDescriptor = processor.getProperty(property.getKey());

            if (propertyDescriptor == null) {
                log.debug("Skipping unknown property " + property.getKey());
                continue;
            }

            properties.put(property.getKey(), PropertyDescriptor.convertString(CommonUtils.toString(property.getValue()), propertyDescriptor.getDataType()));
        }

        properties.put(DTConstants.PROP_NAME, names.toString());

        return properties;
    }
}
