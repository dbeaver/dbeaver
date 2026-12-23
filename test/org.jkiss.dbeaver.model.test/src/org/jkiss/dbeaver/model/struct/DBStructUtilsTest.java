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
package org.jkiss.dbeaver.model.struct;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPScriptObject;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;
import java.util.Set;

class DBStructUtilsTest extends DBeaverUnitTest {
    public interface ScriptTable extends DBSEntity, DBPScriptObject {
    }

    @Test
    void sharesDependenciesAcrossFilteredTablesOnlyWithinOneScript() throws DBException {
        List<ScriptTable> tables = List.of(table("A", "T1"), table("A", "T2"), table("B", "T3"));
        Map<String, Object> options = Map.of(DBPScriptObject.OPTION_INCLUDE_NESTED_OBJECTS, true);
        for (int i = 0; i < 2; i++) {
            StringBuilder sql = new StringBuilder();
            DBStructUtils.generateTableListDDL(new VoidProgressMonitor(), sql, tables, options, false, (monitor, object) -> true);
            Assertions.assertEquals(
                List.of("A;", "T1;", "T2;", "B;", "T3;"),
                sql.toString().lines().filter(line -> !line.isBlank()).toList()
            );
        }
        Assertions.assertFalse(options.containsKey(DBPScriptObject.OPTION_DDL_EMITTED_DEPENDENCIES));
    }

    @Test
    void keepsStandaloneAndOrdinaryScriptsIndependent() throws DBException {
        Map<String, Object> options = Map.of();
        StringBuilder sql = new StringBuilder();
        DBStructUtils.generateTableListDDL(new VoidProgressMonitor(), sql, List.of(table("A", "T1"), table("A", "T2")), options, false);
        Assertions.assertEquals(List.of("A;", "T1;", "A;", "T2;"), sql.toString().lines().filter(line -> !line.isBlank()).toList());
    }

    @NotNull
    private static ScriptTable table(@NotNull String dependency, @NotNull String name) throws DBException {
        ScriptTable table = Mockito.mock(ScriptTable.class);
        Mockito.when(table.getObjectDefinitionText(Mockito.any(), Mockito.anyMap())).thenAnswer(invocation -> {
            Map<String, Object> options = invocation.getArgument(1);
            @SuppressWarnings("unchecked")
            Set<String> emitted = (Set<String>) options.get(DBPScriptObject.OPTION_DDL_EMITTED_DEPENDENCIES);
            return emitted == null || emitted.add(dependency) ? dependency + ";\n" + name : name;
        });
        return table;
    }
}
