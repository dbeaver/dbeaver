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
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.data.DBDDocument;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.DBRRunnable;
import org.jkiss.dbeaver.utils.MimeTypes;
import org.jkiss.utils.xml.XMLUtils;
import org.w3c.dom.Document;
import org.xml.sax.InputSource;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import javax.xml.parsers.SAXParserFactory;
import javax.xml.transform.Result;
import javax.xml.transform.Transformer;
import javax.xml.transform.dom.DOMResult;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.sax.SAXSource;
import javax.xml.transform.stream.StreamResult;

/**
 * XML document
 */
public class DBDDocumentXML implements DBDDocument {

    private Document document;
    private boolean modified;

    public DBDDocumentXML(Document document) {
        this.document = document;
    }

    @Nullable
    @Override
    public Object getDocumentId() {
        return document.getDocumentURI();
    }

    @Nullable
    @Override
    public Object getDocumentProperty(String name) {
        if (PROP_ID.equals(name)) {
            return getDocumentId();
        }
        return null;
    }

    @NotNull
    @Override
    public String getDocumentContentType() {
        return MimeTypes.TEXT_XML;
    }

    @NotNull
    @Override
    public Object getRootNode() {
        return document.getDocumentElement();
    }

    @Override
    public void serializeDocument(@NotNull DBRProgressMonitor monitor, @NotNull Writer writer) throws IOException, DBException {
        try {
            Transformer transformer = XMLUtils.newSecureTransformerFactory().newTransformer();
            Result output = new StreamResult(writer);

            transformer.transform(
                new DOMSource(document),
                output);
        } catch (Exception e) {
            throw new DBException("Error serializing XML document", e);
        }
    }

    @Override
    public void updateDocument(@NotNull DBRProgressMonitor monitor, @NotNull Reader reader) throws IOException, DBException {
        updateDocument(reader, null);
    }

    void updateDocument(@NotNull Reader reader, @Nullable DBRRunnable saveContent) throws DBException {
        Document parsed;
        try {
            SAXParserFactory parserFactory = XMLUtils.newSecureSAXParserFactory();
            parserFactory.setNamespaceAware(true);
            SAXSource source = new SAXSource(parserFactory.newSAXParser().getXMLReader(), new InputSource(reader));
            Transformer transformer = XMLUtils.newSecureTransformerFactory().newTransformer();
            DOMResult output = new DOMResult();
            transformer.transform(source, output);
            parsed = (Document) output.getNode();
        } catch (Exception e) {
            throw new DBException("Error transforming XML document", e);
        }
        // Publish the new DOM only after the backing content has accepted the validated XML.
        if (saveContent != null) {
            saveContent.run();
        }
        document = parsed;
        modified = true;
    }

    @Nullable
    @Override
    public Object getRawValue() {
        return document;
    }

    @Override
    public boolean isNull() {
        return document == null;
    }

    @Override
    public boolean isModified() {
        return modified;
    }

    @Override
    public void release() {
        document = null;
    }

}
