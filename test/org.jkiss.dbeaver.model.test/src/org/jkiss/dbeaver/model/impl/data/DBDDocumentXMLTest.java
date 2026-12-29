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

import com.sun.net.httpserver.HttpServer;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.utils.xml.XMLException;
import org.jkiss.utils.xml.XMLUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Element;

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.io.StringWriter;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

class DBDDocumentXMLTest {
    private final VoidProgressMonitor monitor = new VoidProgressMonitor();
    private DBDDocumentXML document;

    @BeforeEach
    void setUp() throws XMLException {
        document = new DBDDocumentXML(XMLUtils.parseDocument(new StringReader("<original/>")));
    }

    @Test
    void updatesAndSerializesNamespacedXml() throws Exception {
        String xml = "<d:doc xmlns:d='urn:doc' d:name='π &amp; Ω'><d:item>текст</d:item><![CDATA[a & b]]></d:doc>";
        document.updateDocument(monitor, new StringReader(xml));
        Assertions.assertTrue(document.isModified());
        Element root = (Element) document.getRootNode();
        Assertions.assertEquals("urn:doc", root.getNamespaceURI());
        Assertions.assertEquals("doc", root.getLocalName());
        Assertions.assertEquals("π & Ω", root.getAttributeNS("urn:doc", "name"));
        Assertions.assertEquals("текстa & b", root.getTextContent());

        StringWriter output = new StringWriter();
        document.serializeDocument(monitor, output);
        document.updateDocument(monitor, new StringReader(output.toString()));
        Assertions.assertTrue(root.isEqualNode((Element) document.getRootNode()));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "<!DOCTYPE doc><doc/>",
        "<!DOCTYPE doc [<!ENTITY value 'internal'>]><doc>&value;</doc>",
        "<unfinished>"
    })
    void rejectsDoctypeAndMalformedXmlWithoutChangingDocument(@NotNull String xml) {
        assertRejected(xml);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "<!DOCTYPE doc SYSTEM 'URL'><doc/>",
        "<!DOCTYPE doc [<!ENTITY value SYSTEM 'URL'>]><doc>&value;</doc>",
        "<!DOCTYPE doc [<!ENTITY % param SYSTEM 'URL'>%param;]><doc/>",
        "<!DOCTYPE doc SYSTEM 'URL'><unfinished>"
    })
    void openingAndUpdatingNeverRequestExternalResources(@NotNull String template) throws Exception {
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            try (exchange) {
                exchange.sendResponseHeaders(404, -1);
            }
        });
        server.start();
        try {
            String xml = template.replace("URL", "http://127.0.0.1:" + server.getAddress().getPort() + "/resource");
            byte[] bytes = xml.getBytes(StandardCharsets.UTF_8);
            Assertions.assertThrows(XMLException.class, () -> XMLUtils.parseDocument(new ByteArrayInputStream(bytes)));
            Assertions.assertEquals(0, requests.get(), "Opening XML");
            assertRejected(xml);
            Assertions.assertEquals(0, requests.get(), "Updating XML");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void doesNotExpandLocalFiles(@TempDir @NotNull Path directory) throws Exception {
        String marker = "local-file-marker";
        Path file = Files.writeString(directory.resolve("marker.txt"), marker);
        String xml = "<!DOCTYPE doc [<!ENTITY value SYSTEM '" + file.toUri() + "'>]><doc>&value;</doc>";
        assertRejected(xml);
        StringWriter output = new StringWriter();
        document.serializeDocument(monitor, output);
        Assertions.assertFalse(output.toString().contains(marker));
    }

    private void assertRejected(@NotNull String xml) {
        Object original = document.getRawValue();
        Assertions.assertThrows(DBException.class, () -> document.updateDocument(monitor, new StringReader(xml)));
        Assertions.assertSame(original, document.getRawValue());
        Assertions.assertFalse(document.isModified());
    }
}
