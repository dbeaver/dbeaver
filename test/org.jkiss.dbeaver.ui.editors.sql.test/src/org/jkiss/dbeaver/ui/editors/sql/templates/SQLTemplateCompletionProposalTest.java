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
package org.jkiss.dbeaver.ui.editors.sql.templates;

import org.eclipse.jface.text.Document;
import org.eclipse.jface.text.Position;
import org.eclipse.jface.text.Region;
import org.eclipse.jface.text.templates.DocumentTemplateContext;
import org.eclipse.jface.text.templates.Template;
import org.eclipse.jface.text.templates.TemplateContextType;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class SQLTemplateCompletionProposalTest {

    private static final String PATTERN = "SELECT * FROM ${selection} LIMIT 100;";

    @Test
    public void selectionProposalRequiresExplicitChoice() {
        SQLTemplateCompletionProposal proposal = createProposal(0, "public.users".length(), false);
        Assertions.assertFalse(proposal.isAutoInsertable());
    }

    @Test
    public void regularProposalCanBeAutoInserted() {
        SQLTemplateCompletionProposal proposal = createProposal(0, 0, true);
        Assertions.assertTrue(proposal.isAutoInsertable());
    }

    @Test
    public void proposalWithoutExplicitFlagIsAutoInsertable() {
        Document document = new Document("public.users");
        DocumentTemplateContext context = new DocumentTemplateContext(
            new TemplateContextType("sql", "SQL"),
            document,
            new Position(0, 0)
        );
        SQLTemplateCompletionProposal proposal = new SQLTemplateCompletionProposal(
            createTemplate(),
            context,
            new Region(0, 0),
            null
        );
        Assertions.assertTrue(proposal.isAutoInsertable());
    }

    private static SQLTemplateCompletionProposal createProposal(int offset, int length, boolean autoInsertable) {
        Document document = new Document("public.users");
        DocumentTemplateContext context = new DocumentTemplateContext(
            new TemplateContextType("sql", "SQL"),
            document,
            new Position(offset, length)
        );
        return new SQLTemplateCompletionProposal(
            createTemplate(),
            context,
            new Region(offset, length),
            null,
            autoInsertable
        );
    }

    private static Template createTemplate() {
        return new Template("Select 100", "", "sql", PATTERN, true);
    }
}
