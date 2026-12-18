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

import org.jkiss.dbeaver.ext.dremio.model.DremioDataSource;
import org.jkiss.dbeaver.ext.dremio.model.DremioMetaModel;
import org.jkiss.dbeaver.ext.dremio.model.DremioSQLDialect;
import org.jkiss.dbeaver.ext.dremio.model.DremioSchema;
import org.jkiss.dbeaver.ext.dremio.model.DremioSchemaTreeBuilder;
import org.jkiss.dbeaver.ext.dremio.model.DremioTable;
import org.jkiss.dbeaver.ext.generic.model.GenericSchema;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class DremioSchemaTreeBuilderTest extends DBeaverUnitTest {

    @Test
    public void buildsNestedFolderTreeAndMarksSyntheticParents() {
        DremioDataSource dataSource = Mockito.mock(DremioDataSource.class);
        Mockito.when(dataSource.getSQLDialect()).thenReturn(new DremioSQLDialect());
        Mockito.when(dataSource.getMetaModel()).thenReturn(new DremioMetaModel());

        List<String> rawSchemas = List.of(
            "analytics.orders.curated.v0",
            "analytics.orders.raw.v1",
            "analytics",
            "\"prod-catalog\".analytics.orders.curated.v0",
            "$scratch",
            "INFORMATION_SCHEMA",
            "sys"
        );

        Map<String, DremioSchema> flatIndex = new HashMap<>();
        List<GenericSchema> roots = DremioSchemaTreeBuilder.buildTree(dataSource, null, rawSchemas, flatIndex);

        Assertions.assertEquals(
            List.of("$scratch", "analytics", "INFORMATION_SCHEMA", "prod-catalog", "sys"),
            roots.stream().map(GenericSchema::getName).toList()
        );

        DremioSchema scratchSchema = (DremioSchema) roots.get(0);
        Assertions.assertTrue(scratchSchema.isSystem());

        DremioSchema analytics = (DremioSchema) roots.get(1);
        Assertions.assertTrue(analytics.isRoot());
        Assertions.assertTrue(analytics.isDirectSchema());
        Assertions.assertEquals("analytics", analytics.getRawSchemaName());
        Assertions.assertFalse(analytics.isSystem());

        DremioSchema orders = analytics.getSubFolder("orders");
        Assertions.assertNotNull(orders);
        Assertions.assertFalse(orders.isRoot());
        Assertions.assertFalse(orders.isDirectSchema());
        Assertions.assertNull(orders.getRawSchemaName());
        Assertions.assertEquals(analytics, orders.getParentObject());

        DremioSchema curated = orders.getSubFolder("curated");
        Assertions.assertNotNull(curated);
        Assertions.assertFalse(curated.isDirectSchema());

        DremioSchema v0 = curated.getSubFolder("v0");
        Assertions.assertNotNull(v0);
        Assertions.assertTrue(v0.isDirectSchema());
        Assertions.assertEquals("analytics.orders.curated.v0", v0.getRawSchemaName());
        Assertions.assertEquals("analytics.orders.curated.v0", v0.getFullyQualifiedName(DBPEvaluationContext.DML));

        DremioTable table = new DremioTable(v0, "order_items", "TABLE", null);
        Assertions.assertEquals(
            "analytics.orders.curated.v0.order_items",
            table.getFullyQualifiedName(DBPEvaluationContext.DML)
        );

        DremioSchema prodRoot = (DremioSchema) roots.get(3);
        DremioSchema prodV0 = flatIndex.get("\"prod-catalog\".analytics.orders.curated.v0");
        Assertions.assertNotNull(prodV0);
        Assertions.assertEquals("v0", prodV0.getName());
        Assertions.assertEquals(
            prodRoot,
            prodV0.getParentSchema().getParentSchema().getParentSchema().getParentSchema()
        );
        Assertions.assertEquals(
            "\"prod-catalog\".analytics.orders.curated.v0",
            prodV0.getFullyQualifiedName(DBPEvaluationContext.DML)
        );

        DremioSchema infoSchema = (DremioSchema) roots.get(2);
        DremioSchema sysSchema = (DremioSchema) roots.get(4);
        Assertions.assertTrue(infoSchema.isSystem());
        Assertions.assertTrue(sysSchema.isSystem());
    }

    @Test
    public void preservesDottedEmailHomeSpacesInTreeAndFullyQualifiedNames() {
        DremioDataSource dataSource = Mockito.mock(DremioDataSource.class);
        Mockito.when(dataSource.getSQLDialect()).thenReturn(new DremioSQLDialect());
        Mockito.when(dataSource.getMetaModel()).thenReturn(new DremioMetaModel());

        List<String> rawSchemas = List.of(
            "@first.last@example.com",
            "@user@example.co.uk",
            "@user@example.co.uk.scratch.v1"
        );

        Map<String, DremioSchema> flatIndex = new HashMap<>();
        List<GenericSchema> roots = DremioSchemaTreeBuilder.buildTree(dataSource, null, rawSchemas, flatIndex);

        Assertions.assertEquals(
            List.of("@first.last@example.com", "@user@example.co.uk"),
            roots.stream().map(GenericSchema::getName).toList()
        );

        DremioSchema firstLast = (DremioSchema) roots.get(0);
        Assertions.assertTrue(firstLast.isDirectSchema());
        Assertions.assertTrue(firstLast.getSubFolders().isEmpty());
        Assertions.assertEquals("\"@first.last@example.com\"", firstLast.getFullyQualifiedName(DBPEvaluationContext.DML));

        DremioSchema ukHome = (DremioSchema) roots.get(1);
        Assertions.assertTrue(ukHome.isDirectSchema());
        Assertions.assertEquals("\"@user@example.co.uk\"", ukHome.getFullyQualifiedName(DBPEvaluationContext.DML));

        DremioSchema scratch = ukHome.getSubFolder("scratch");
        Assertions.assertNotNull(scratch);
        Assertions.assertFalse(scratch.isDirectSchema());

        DremioSchema v1 = scratch.getSubFolder("v1");
        Assertions.assertNotNull(v1);
        Assertions.assertTrue(v1.isDirectSchema());
        Assertions.assertEquals("@user@example.co.uk.scratch.v1", v1.getRawSchemaName());
        Assertions.assertEquals(
            "\"@user@example.co.uk\".scratch.v1",
            v1.getFullyQualifiedName(DBPEvaluationContext.DML)
        );
    }
}
