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
package org.jkiss.dbeaver.tools.transfer.stream.exporter;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.model.data.DBDAttributeBinding;
import org.jkiss.dbeaver.model.data.DBDDisplayFormat;
import org.jkiss.dbeaver.model.data.DBDValueHandler;
import org.jkiss.dbeaver.tools.transfer.stream.IStreamDataExporter;
import org.jkiss.dbeaver.tools.transfer.stream.IStreamDataExporterSite;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;

/**
 * Abstract Exporter
 */
public abstract class StreamExporterAbstract implements IStreamDataExporter {

    private boolean useNativeNumbers;
    private IStreamDataExporterSite site;
    private DBDDisplayFormat exportFormat;

    public IStreamDataExporterSite getSite()
    {
        return site;
    }

    protected PrintWriter getWriter() {
        return site.getWriter();
    }

    protected OutputStream getOutputStream() {
        return site.getOutputStream();
    }

    @Override
    public void init(@NotNull IStreamDataExporterSite site) throws DBException {
        this.site = site;
        this.exportFormat = null;
        this.useNativeNumbers = Boolean.TRUE.equals(
            site.getProperties().get(ModelPreferences.RESULT_NATIVE_NUMERIC_FORMAT)
        );
    }

    @Override
    public void dispose() throws IOException
    {
        // do nothing
    }

    @NotNull
    protected String getValueDisplayString(@NotNull DBDAttributeBinding column, @Nullable Object value) {
        final DBDValueHandler valueHandler = column.getValueHandler();
        DBDDisplayFormat format = useNativeNumbers && value instanceof Number
            ? DBDDisplayFormat.NATIVE
            : getValueExportFormat(column);
        return valueHandler.getValueDisplayString(column, value, format);
    }

    @NotNull
    protected DBDDisplayFormat getValueExportFormat(@NotNull DBDAttributeBinding column) {
        if (this.exportFormat == null) {
            this.exportFormat = getSite().getExportFormat();
        }
        return this.exportFormat;
    }

}