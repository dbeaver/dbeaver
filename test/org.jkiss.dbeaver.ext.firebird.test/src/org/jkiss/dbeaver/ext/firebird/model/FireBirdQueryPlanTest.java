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
package org.jkiss.dbeaver.ext.firebird.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ext.firebird.model.plan.FireBirdPlanBuilder;
import org.jkiss.dbeaver.ext.firebird.model.plan.FireBirdPlanNode;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.exec.plan.DBCQueryPlannerConfiguration;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

public class FireBirdQueryPlanTest extends DBeaverUnitTest {

    @Test
    public void keepsEachExpressionWithItsOwnChildren() throws Exception {
        String plan = """
            Select Expression
                -> Nested Loop Join (inner)
                    -> Table "A" Full Scan
                    -> Table "B" Full Scan

            Select Expression
                -> Table "C" Full Scan
            """;
        List<FireBirdPlanNode> roots = new FireBirdPlanBuilder(plan, true).build(Mockito.mock(JDBCSession.class));

        Assertions.assertEquals(2, roots.size());
        FireBirdPlanNode join = roots.getFirst().getNested().iterator().next();
        Assertions.assertEquals("Nested Loop Join (inner)", join.getNodeName());
        Assertions.assertEquals(List.of("Table \"A\" Full Scan", "Table \"B\" Full Scan"),
            join.getNested().stream().map(FireBirdPlanNode::getNodeName).toList());
        FireBirdPlanNode scan = roots.getLast().getNested().iterator().next();
        Assertions.assertEquals("Table \"C\" Full Scan", scan.getNodeName());
        Assertions.assertSame(roots.getLast(), scan.getParent());
    }

    @Test
    public void ignoresSavedVerboseSettingOnOlderServers() throws Exception {
        FireBirdDataSource dataSource = Mockito.mock(FireBirdDataSource.class, Mockito.CALLS_REAL_METHODS);
        JDBCSession session = Mockito.mock(JDBCSession.class);
        PlanStatement statement = Mockito.mock(PlanStatement.class);
        String query = "SELECT * FROM T";
        Mockito.when(session.prepareStatement(query)).thenReturn(statement);
        Mockito.when(statement.getOriginal()).thenReturn(statement);
        Mockito.when(statement.getExecutionPlan()).thenReturn("PLAN (T NATURAL)");
        Mockito.when(statement.getExplainedExecutionPlan()).thenReturn("Select Expression\n    -> Table T Full Scan");
        DBCQueryPlannerConfiguration configuration = new DBCQueryPlannerConfiguration();
        configuration.getParameters().put(FireBirdDataSource.PLANNER_PARAM_VERBOSE, true);

        Mockito.doReturn(true).when(dataSource).isServerVersionAtLeast(3, 0);
        Assertions.assertEquals("Select Expression\n    -> Table T Full Scan",
            dataSource.planQueryExecution(session, query, configuration).getPlanSourceData());

        Mockito.doReturn(false).when(dataSource).isServerVersionAtLeast(3, 0);
        Assertions.assertEquals("PLAN (T NATURAL)", dataSource.planQueryExecution(session, query, configuration).getPlanSourceData());
    }

    public interface PlanStatement extends JDBCPreparedStatement {
        @NotNull
        String getExecutionPlan();

        @NotNull
        String getExplainedExecutionPlan();
    }
}
