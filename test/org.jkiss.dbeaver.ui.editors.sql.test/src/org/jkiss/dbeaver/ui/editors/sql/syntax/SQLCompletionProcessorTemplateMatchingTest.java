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
package org.jkiss.dbeaver.ui.editors.sql.syntax;

import org.eclipse.jface.text.templates.Template;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class SQLCompletionProcessorTemplateMatchingTest {

    private static final String SELECTION_TEMPLATE = "SELECT * FROM ${selection} LIMIT 100;";
    private static final String PLAIN_TEMPLATE = "SELECT 1;";

    @Test
    public void offersSelectionTemplateForSelectedText() {
        Assertions.assertTrue(SQLCompletionProcessor.isTemplateApplicable(
            template("Select 100", SELECTION_TEMPLATE),
            "public.users",
            true,
            true
        ));
    }

    @Test
    public void ignoresTemplateWithoutSelectionVariableInSelectionMode() {
        Assertions.assertFalse(SQLCompletionProcessor.isTemplateApplicable(
            template("Select 1", PLAIN_TEMPLATE),
            "public.users",
            true,
            true
        ));
    }

    @Test
    public void ignoresTemplateNamePrefixInSelectionMode() {
        Assertions.assertFalse(SQLCompletionProcessor.isTemplateApplicable(
            template("Select 1", PLAIN_TEMPLATE),
            "sel",
            true,
            true
        ));
    }

    @Test
    public void usesTemplateNamePrefixWithoutSelection() {
        Assertions.assertTrue(SQLCompletionProcessor.isTemplateApplicable(
            template("Select 1", PLAIN_TEMPLATE),
            "sel",
            false,
            true
        ));
        Assertions.assertFalse(SQLCompletionProcessor.isTemplateApplicable(
            template("Select 1", PLAIN_TEMPLATE),
            "public.users",
            false,
            true
        ));
    }

    @Test
    public void keepsTemplateNamePrefixForTemplateLookupCommand() {
        Assertions.assertTrue(SQLCompletionProcessor.isTemplateApplicable(
            template("Select 1", PLAIN_TEMPLATE),
            "sel",
            true,
            false
        ));
    }

    @Test
    public void clampsContentTypeCheckOffsetAtDocumentStart() {
        Assertions.assertEquals(0, SQLCompletionProcessor.getContextCheckOffset(0));
        Assertions.assertEquals(0, SQLCompletionProcessor.getContextCheckOffset(1));
        Assertions.assertEquals(9, SQLCompletionProcessor.getContextCheckOffset(10));
    }

    private static Template template(String name, String pattern) {
        return new Template(name, "", "sql", pattern, true);
    }
}
