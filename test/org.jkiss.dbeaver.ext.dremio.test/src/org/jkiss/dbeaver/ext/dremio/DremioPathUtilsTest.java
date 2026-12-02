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
package org.jkiss.dbeaver.ext.dremio;

import org.jkiss.dbeaver.ext.dremio.model.DremioPathUtils;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;

public class DremioPathUtilsTest extends DBeaverUnitTest {

    @Test
    public void splitsSimpleNestedPath() {
        Assertions.assertEquals(
            List.of("analytics", "orders", "curated", "v1"),
            DremioPathUtils.splitSchemaPath("analytics.orders.curated.v1")
        );
    }

    @Test
    public void splitsQuotedSegmentsContainingDotsAndEscapedQuotes() {
        Assertions.assertEquals(
            List.of("Samples", "samples.dremio.com", "my \"folder\""),
            DremioPathUtils.splitSchemaPath("\"Samples\".\"samples.dremio.com\".\"my \"\"folder\"\"\"")
        );
    }

    @Test
    public void splitsHyphenatedCatalogAndFolderNames() {
        Assertions.assertEquals(
            List.of("prod-catalog", "team_a", "product_b", "v0"),
            DremioPathUtils.splitSchemaPath("\"prod-catalog\".team_a.product_b.v0")
        );
    }

    @Test
    public void keepsUnquotedEmailHomeSpaceIntact() {
        Assertions.assertEquals(
            List.of("@alice@example.com"),
            DremioPathUtils.splitSchemaPath("@alice@example.com")
        );
        Assertions.assertEquals(
            List.of("@alice@example.com", "scratch", "v1"),
            DremioPathUtils.splitSchemaPath("@alice@example.com.scratch.v1")
        );
    }

    @Test
    public void formatsQualifiedPathWithQuotingWhereNeeded() {
        Assertions.assertEquals(
            "\"prod-catalog\".team_a.\"samples.dremio.com\".v0",
            DremioPathUtils.formatQualifiedPath(null, List.of("prod-catalog", "team_a", "samples.dremio.com", "v0"))
        );
    }

    @Test
    public void handlesEmptyAndNullPaths() {
        Assertions.assertEquals(List.of(), DremioPathUtils.splitSchemaPath(null));
        Assertions.assertEquals(List.of(), DremioPathUtils.splitSchemaPath(""));
    }
}
