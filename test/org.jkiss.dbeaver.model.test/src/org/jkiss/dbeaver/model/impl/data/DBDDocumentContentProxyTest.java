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
package org.jkiss.dbeaver.model.impl.data;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.data.DBDContent;
import org.jkiss.dbeaver.model.data.DBDDocument;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.utils.xml.XMLException;
import org.jkiss.utils.xml.XMLUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.StringReader;
import java.io.StringWriter;

class DBDDocumentContentProxyTest {
    private final DBRProgressMonitor monitor = Mockito.mock(DBRProgressMonitor.class);

    @Test
    void rejectedEditPreservesLastValidContent() throws Exception {
        StringContent content = new StringContent(Mockito.mock(DBCExecutionContext.class), "<original/>");
        DBDDocument proxy = createProxy(content);

        String valid = "<updated name='test'/>";
        proxy.updateDocument(monitor, new StringReader(valid));
        Object updated = proxy.getRawValue();
        Assertions.assertThrows(DBException.class, () -> proxy.updateDocument(monitor, new StringReader("<invalid>")));
        Assertions.assertThrows(DBException.class, () -> proxy.updateDocument(monitor, new StringReader("<!DOCTYPE doc><doc/>")));

        Assertions.assertSame(updated, proxy.getRawValue());
        Assertions.assertTrue(proxy.isModified());
        StringWriter output = new StringWriter();
        proxy.serializeDocument(monitor, output);
        Assertions.assertEquals(valid, output.toString());
    }

    @Test
    void failedContentWritePreservesOriginalDocument() throws Exception {
        DBDContent content = Mockito.mock(DBDContent.class);
        Mockito.when(content.getRawValue()).thenReturn("<original/>");
        DBException failure = new DBException("Content write failed");
        Mockito.when(content.updateContents(Mockito.eq(monitor), Mockito.any())).thenThrow(failure);
        DBDDocument proxy = createProxy(content);
        Object original = proxy.getRawValue();

        DBException error = Assertions.assertThrows(
            DBException.class,
            () -> proxy.updateDocument(monitor, new StringReader("<updated/>"))
        );
        Assertions.assertSame(failure, error);
        Assertions.assertSame(original, proxy.getRawValue());
        Assertions.assertFalse(proxy.isModified());
    }

    @NotNull
    private static DBDDocument createProxy(@NotNull DBDContent content) throws DBException {
        return new DBDDocumentContentProxy(content) {
            @NotNull
            @Override
            protected DBDDocument createDocumentFromContent(@NotNull DBDContent input) throws DBException {
                try {
                    return new DBDDocumentXML(XMLUtils.parseDocument(new StringReader((String) input.getRawValue())));
                } catch (XMLException e) {
                    throw new DBException("Error reading XML", e);
                }
            }
        };
    }
}
