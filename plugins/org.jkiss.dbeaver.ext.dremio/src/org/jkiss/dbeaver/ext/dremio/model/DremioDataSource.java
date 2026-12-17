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
package org.jkiss.dbeaver.ext.dremio.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.generic.model.GenericDataSource;
import org.jkiss.dbeaver.ext.generic.model.GenericSchema;
import org.jkiss.dbeaver.ext.generic.model.meta.GenericMetaModel;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCFactory;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSStructureAssistant;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Dremio data source.
 */
public class DremioDataSource extends GenericDataSource {

    @NotNull
    private volatile Map<String, DremioSchema> rawSchemaIndex = Collections.emptyMap();

    public DremioDataSource(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBPDataSourceContainer container,
        @NotNull GenericMetaModel metaModel
    ) throws DBException {
        super(monitor, container, metaModel, new DremioSQLDialect());
    }

    void setRawSchemaIndex(@NotNull Map<String, DremioSchema> rawSchemaIndex) {
        this.rawSchemaIndex = Map.copyOf(rawSchemaIndex);
    }

    @NotNull
    @Override
    protected JDBCFactory createJdbcFactory() {
        return new DremioJdbcFactory();
    }

    @Nullable
    @Override
    public <T> T getAdapter(@NotNull Class<T> adapter) {
        if (adapter == DBSStructureAssistant.class) {
            return adapter.cast(new DremioStructureAssistant(this));
        }
        return super.getAdapter(adapter);
    }

    @Nullable
    @Override
    public GenericSchema getSchema(String name) {
        if (name == null) {
            return null;
        }
        GenericSchema direct = super.getSchema(name);
        if (direct != null) {
            return direct;
        }
        DremioSchema indexed = rawSchemaIndex.get(name);
        if (indexed != null) {
            return indexed;
        }
        List<GenericSchema> rootSchemas = getSchemas();
        List<String> knownHomeSpaces = rootSchemas == null
            ? Collections.emptyList()
            : rootSchemas.stream()
                .map(GenericSchema::getName)
                .filter(s -> s.startsWith("@") && s.indexOf('@', 1) > 1)
                .toList();
        List<String> segments = DremioPathUtils.splitSchemaPath(name, knownHomeSpaces);
        if (segments.isEmpty()) {
            return null;
        }
        GenericSchema root = super.getSchema(segments.get(0));
        if (!(root instanceof DremioSchema current)) {
            return null;
        }
        for (int i = 1; i < segments.size(); i++) {
            current = current.getSubFolder(segments.get(i));
            if (current == null) {
                return null;
            }
        }
        return current;
    }
}
