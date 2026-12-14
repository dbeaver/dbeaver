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
package org.jkiss.dbeaver.model.sql.analyzer;

import org.eclipse.core.runtime.Platform;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.impl.struct.RelationalObjectType;
import org.jkiss.dbeaver.model.sql.analyzer.builder.TableAttributeContainerBuilder;
import org.jkiss.dbeaver.model.sql.analyzer.builder.request.RequestBuilder;
import org.jkiss.dbeaver.model.sql.analyzer.builder.request.RequestResult;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolOrigin;
import org.jkiss.dbeaver.model.sql.semantics.completion.SQLQueryCompletionItem;
import org.jkiss.dbeaver.model.sql.semantics.completion.SQLQueryCompletionItemKind;
import org.jkiss.dbeaver.model.sql.semantics.completion.SQLQueryWordEntry;
import org.jkiss.dbeaver.model.struct.DBSDataType;
import org.jkiss.dbeaver.model.struct.DBSNamespace;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

import java.util.Collection;
import java.util.List;
import java.util.Set;

import static org.jkiss.dbeaver.model.sql.analyzer.builder.Builder.Consumer.empty;

public class SQLQueryCompletionAnalyzerTest extends DBeaverUnitTest {
    private static RequestResult modelDataRequest;

    @BeforeEach
    public void init() throws DBException {
        if (Platform.isRunning()) {
            modelDataRequest = RequestBuilder
                .tables(t -> {

                    t.table("table1", f -> {
                        f.attribute("attribute1");
                        f.attribute("attribute2");
                        f.attribute("attribute3");
                    });
                    t.table("table2", f -> {
                        f.attribute("attribute1");
                        f.attribute("attribute2");
                        f.attribute("attribute3");
                    });
                    t.table("table3", f -> {
                        f.attribute("attribute1");
                        f.attribute("attribute2");
                        f.attribute("attribute3");
                    });
                    t.table("tableNaMeA", f -> {
                        f.attribute("attribute-a");
                        f.attribute("attribute-A");
                        f.attribute("attribute-Aa");
                    });
                    t.table("tableNaMeB", f -> {
                        f.attribute("attribute-a");
                        f.attribute("attribute-A");
                        f.attribute("attribute-Aa");
                    });
                })
                .prepare();
        }
    }
    
    @Test
    public void testKeywordCompletion() throws DBException {
        final RequestResult request = RequestBuilder
            .empty()
            .prepare();

        {
            final Set<String> proposals = request.requestNewStrings("SEL|");
            
            Assertions.assertTrue(proposals.contains("SELECT"));
        }

        {
            final Set<String> proposals = request.requestNewStrings("SELECT * |");
            
            Assertions.assertTrue(proposals.contains("FROM"));
        }

        {
            final Set<String> proposals = request.requestNewStrings("SELECT * FROM T |");
            
            Assertions.assertTrue(proposals.contains("WHERE"));
        }
    }

    @Test
    public void testDeclaredVariableCompletion() throws DBException {
        Set<String> proposals = RequestBuilder.empty().prepare().requestNewStrings(
            "DECLARE @value INT\nSELECT @va|"
        );

        Assertions.assertTrue(proposals.contains("@value"));
    }

    @Test
    public void testDataTypeCompletionFromNamespace() throws DBException {
        DBSNamespace namespace = Mockito.mock(DBSNamespace.class);
        DBSDataType type = Mockito.mock(DBSDataType.class);
        Mockito.when(type.getName()).thenReturn("custom_type");
        Mockito.when(type.getDataKind()).thenReturn(DBPDataKind.STRUCT);
        Mockito.doReturn(List.of(type)).when(namespace)
            .getObjectsByType(Mockito.any(), Mockito.eq(RelationalObjectType.TYPE_DATA_TYPE));
        BasicSQLDialect dialect = new BasicSQLDialect() {
            @NotNull
            @Override
            public Collection<String> getDataTypes(@Nullable DBPDataSource dataSource) {
                return List.of("custom_type");
            }
        };
        RequestBuilder builder = RequestBuilder.empty().typeNamespace(namespace).dialect(dialect);
        Mockito.when(type.getDataSource()).thenReturn(builder.getDataSource());

        RequestResult request = builder.prepare();
        var model = request.prepareQuery("CREATE TABLE t (col custom_ty)").model();
        Assertions.assertNotNull(model.getQueryModel());
        Assertions.assertTrue(model.getAllSymbols().stream().anyMatch(entry ->
            entry.getRawName().equals("custom_ty") && entry.getOrigin() != null), model.getAllSymbols().toString());
        var proposals = request.requestNewProposals("CREATE TABLE t (col custom_ty|)");
        Assertions.assertTrue(proposals.stream().anyMatch(p ->
            p.getItemKind() == SQLQueryCompletionItemKind.TYPE
                && p.getReplacementString().equalsIgnoreCase("custom_type")), proposals.toString());
        Assertions.assertEquals(1, proposals.stream().filter(p ->
            p.getItemKind() == SQLQueryCompletionItemKind.TYPE
                && p.getReplacementString().equalsIgnoreCase("custom_type")).count());
        Mockito.verify(namespace).getObjectsByType(Mockito.any(), Mockito.eq(RelationalObjectType.TYPE_DATA_TYPE));
    }

    @Test
    public void testDialectTypeNameCompletionWithoutDatabaseObject() throws DBException {
        BasicSQLDialect dialect = new BasicSQLDialect() {
            @NotNull
            @Override
            public Collection<String> getDataTypes(@Nullable DBPDataSource dataSource) {
                return List.of("builtin_alias");
            }
        };
        var proposals = RequestBuilder.empty().dialect(dialect).prepare()
            .requestNewProposals("CREATE TABLE t (col builtin_ali|)");
        var typeProposal = proposals.stream()
            .filter(p -> p.getItemKind() == SQLQueryCompletionItemKind.TYPE)
            .findFirst().orElseThrow(() -> new AssertionError(proposals.toString()));
        Assertions.assertEquals("builtin_alias", typeProposal.getReplacementString());
        Assertions.assertFalse(typeProposal.getAdditionalProposalInfo().isBlank());
        Assertions.assertNotNull(typeProposal.getObjectImage());

        SQLQueryCompletionItem special = SQLQueryCompletionItem.forSpecialText(
            1, new SQLQueryWordEntry(0, "replacement"), "replacement", "Tuple columns expansion"
        );
        Assertions.assertEquals(SQLQueryCompletionItemKind.UNKNOWN, special.getKind());
    }

    @Test
    public void testQualifiedTypeCompletionDoesNotOfferDialectWideNames() throws DBException {
        BasicSQLDialect dialect = new BasicSQLDialect() {
            @NotNull
            @Override
            public Collection<String> getDataTypes(@Nullable DBPDataSource dataSource) {
                return List.of("builtin_alias");
            }
        };
        RequestResult request = RequestBuilder.schemas(schemas -> schemas.schema("APP", empty()))
            .dialect(dialect).prepare();
        var model = request.prepareQuery("CREATE TABLE t (col app.builtin_ali)").model();
        var typeName = model.getAllSymbols().stream()
            .filter(entry -> entry.getRawName().equals("builtin_ali"))
            .findFirst().orElseThrow();
        var origin = Assertions.assertInstanceOf(SQLQuerySymbolOrigin.DbObjectFromDbObject.class, typeName.getOrigin(),
            () -> model.getAllSymbols().stream().map(entry -> entry.getRawName() + ": " + entry.getOrigin()).toList().toString());
        Assertions.assertEquals(SQLQuerySymbolOrigin.DbObjectFilterMode.TYPE, origin.getFilterMode());

        var proposals = request.requestNewProposals("CREATE TABLE t (col app.builtin_ali|)");
        Assertions.assertTrue(proposals.stream().noneMatch(p -> p.getItemKind() == SQLQueryCompletionItemKind.TYPE
            && p.getReplacementString().contains("builtin_alias")), proposals.toString());
    }

    @Test
    public void testTemporaryTableCompletionAfterNestedBlock() throws DBException {
        String sql = """
            CREATE PROCEDURE qa_temps AS BEGIN
                CREATE TEMP TABLE removed (id INT);
                CREATE TEMP TABLE replaced (id INT);
                CREATE TEMP TABLE retained (id INT);
                BEGIN
                    DROP TABLE removed, replaced;
                    CREATE TEMP TABLE replaced (id TEXT);
                END;
                SELECT id FROM removed;
                SELECT id FROM repl|;
                SELECT id FROM retained;
            END;
            """;
        RequestResult request = RequestBuilder.empty().dialect(BasicSQLDialect.INSTANCE).prepare();
        Set<String> proposals = request.requestNewStrings(sql);
        Assertions.assertTrue(proposals.stream().anyMatch(s -> s.equalsIgnoreCase("replaced")), proposals.toString());
        Set<String> retained = request.requestNewStrings(sql.replace("repl|", "reta|"));
        Assertions.assertTrue(retained.stream().anyMatch(s -> s.equalsIgnoreCase("retained")), retained.toString());
        Set<String> removed = request.requestNewStrings(sql.replace("repl|", "rem|"));
        Assertions.assertTrue(removed.stream().noneMatch(s -> s.equalsIgnoreCase("removed")), removed.toString());
        Set<String> columns = request.requestNewStrings(sql.replace("SELECT id FROM repl|", "SELECT | FROM replaced"));
        Assertions.assertTrue(columns.stream().anyMatch(s -> s.equalsIgnoreCase("id")), columns.toString());
    }

    @Test
    public void testParenthesizedTableFunctionBodyCompletion() throws DBException {
        RequestResult request = RequestBuilder.tables(tables -> tables.table("rects3rects", table -> {
            table.attribute("x");
            table.attribute("other_column");
        })).prepare();
        Set<String> tables = request.requestNewStrings(
            "CREATE TABLE FUNCTION dataset.qa_table_fn(x INT64) AS (SELECT x FROM rects3r|)"
        );
        Assertions.assertTrue(tables.stream().anyMatch(s -> s.replace("\"", "").startsWith("rects3rects")), tables.toString());

        Set<String> columns = request.requestNewStrings(
            "CREATE TABLE FUNCTION dataset.qa_table_fn(x INT64) AS (SELECT | FROM rects3rects)"
        );
        Set<String> standaloneColumns = request.requestNewStrings("SELECT | FROM rects3rects");
        Assertions.assertTrue(standaloneColumns.stream().anyMatch(s -> s.equalsIgnoreCase("other_column")), standaloneColumns.toString());
        Assertions.assertTrue(columns.stream().anyMatch(s -> s.equalsIgnoreCase("other_column")), columns.toString());
    }

    @Test
    public void testColumnCompletionAfterConsecutiveDeclarations() throws DBException {
        RequestResult request = RequestBuilder.tables(tables -> tables.table("employee_table", table -> {
            table.attribute("first_name");
            table.attribute("last_name");
            table.attribute("hire_date");
        })).prepare();

        Set<String> proposals = request.requestNewStrings("""
            DECLARE @start_date DATE = DATEADD(MONTH, -1, CURRENT_TIMESTAMP)
            DECLARE @end_date DATE = CURRENT_TIMESTAMP
            SELECT e.| FROM employee_table e
            WHERE e.hire_date BETWEEN @start_date AND @end_date
            """);

        Assertions.assertTrue(proposals.contains("first_name"));
        Assertions.assertTrue(proposals.contains("last_name"));
        Assertions.assertTrue(proposals.contains("hire_date"));
    }

    @Test
    public void testColumnNamesCompletion() throws DBException {
        final RequestResult request = RequestBuilder
            .tables(s -> {
                s.table("Table1", t -> {
                    t.attribute("Col1");
                    t.attribute("Col2");
                    t.attribute("Col3");
                });
                s.table("Table2", t -> {
                    t.attribute("Col4");
                    t.attribute("Col5");
                    t.attribute("Col6");
                });
                s.table("Table 3", t -> {
                    t.attribute("Col7");
                    t.attribute("Col8");
                    t.attribute("Col9");
                });
            })
            .prepare();

        {
            final Set<String> proposals = request
                .requestNewStrings("SELECT | FROM Table1");


            Assertions.assertTrue(proposals.contains("Col1"));
            Assertions.assertTrue(proposals.contains("Col2"));
            Assertions.assertTrue(proposals.contains("Col3"));
        }

        {
            final Set<String> proposals = request
                .requestNewStrings("SELECT * FROM Table1 WHERE |");

            
            Assertions.assertTrue(proposals.contains("Col1"));
            Assertions.assertTrue(proposals.contains("Col2"));
            Assertions.assertTrue(proposals.contains("Col3"));
        }

        {
            final Set<String> proposals = request
                .requestNewStrings("SELECT * FROM Table1 WHERE Table1.|");


            Assertions.assertTrue(proposals.contains("Col1"));
            Assertions.assertTrue(proposals.contains("Col2"));
            Assertions.assertTrue(proposals.contains("Col3"));
        }

        {
            final Set<String> proposals = request
                .requestNewStrings("SELECT * FROM Table1 t WHERE t.|");

            
            Assertions.assertTrue(proposals.contains("Col1"));
            Assertions.assertTrue(proposals.contains("Col2"));
            Assertions.assertTrue(proposals.contains("Col3"));
        }

        {
            final Set<String> proposals = request
                .requestNewStrings("SELECT * FROM \"Table 3\" t WHERE t.|");

            
            Assertions.assertTrue(proposals.contains("Col7"));
            Assertions.assertTrue(proposals.contains("Col8"));
            Assertions.assertTrue(proposals.contains("Col9"));
        }

        {
            final Set<String> proposals = request
                .requestNewStrings("SELECT t.| FROM Table1 t");

            
            Assertions.assertTrue(proposals.contains("Col1"));
            Assertions.assertTrue(proposals.contains("Col2"));
            Assertions.assertTrue(proposals.contains("Col3"));
        }

        {
            final Set<String> proposals = request
                .requestNewStrings("SELECT t2.| FROM Table1 t, Table2 t2");

            
            Assertions.assertTrue(proposals.contains("Col4"));
            Assertions.assertTrue(proposals.contains("Col5"));
            Assertions.assertTrue(proposals.contains("Col6"));
        }
    }

    @Test
    public void testColumnWithNonExistingAliases() throws DBException {
        final RequestResult request = RequestBuilder.tables(s -> {
            s.table("Table1", t -> {
                t.attribute("Col1");
                t.attribute("Col2");
            });
            s.table("Table2", t -> {
                t.attribute("Col4");
                t.attribute("Col5");
            });
        }).prepare();
        {
            final Set<String> proposals = request.requestNewStrings("SELECT * FROM Table1 join Table2 t on t.|", false);
            Assertions.assertTrue(proposals.contains("Col4"));
            Assertions.assertTrue(proposals.contains("Col5"));
        }
        {
            final Set<String> proposals = request.requestNewStrings("SELECT * FROM Table1 b join Table2 on b.|", false);
            Assertions.assertTrue(proposals.contains("Col1"));
            Assertions.assertTrue(proposals.contains("Col2"));
        }
    }

    @Test
    public void testColumnNamesExpandCompletion() throws DBException {
        final RequestResult request = RequestBuilder
            .tables(s -> {
                s.table("Table1", t -> {
                    t.attribute("Col1");
                    t.attribute("Col2");
                    t.attribute("Col3");
                });
            })
            .prepare();

        {
            final Set<String> proposals = request
                .requestNewStrings("SELECT *| FROM Table1", false);

            
            Assertions.assertTrue(proposals.contains("Col1, Col2, Col3"));
        }

        {
            final Set<String> proposals = request
                .requestNewStrings("SELECT t.*| FROM Table1 t", false);

            
            Assertions.assertTrue(proposals.contains("t.Col1, t.Col2, t.Col3"));
        }

        {
            final Set<String> proposals = request
                .requestNewStrings("SELECT Table1.*| FROM Table1", false);

            
            Assertions.assertTrue(proposals.contains("Col1, Col2, Col3"));
        }
    }

    @Test
    public void testTableNamesCompletion() throws DBException {
        final RequestResult request = RequestBuilder
            .tables(s -> {
                s.table("Table1", empty());
                s.table("Table2", empty());
                s.table("Table3", empty());
                s.table("Tbl4", empty());
                s.table("Tbl5", empty());
                s.table("Tbl6", empty());
            })
            .prepare();

        {
            final Set<String> proposals = request.requestNewStrings("SELECT * FROM |");
            Assertions.assertTrue(proposals.size() >= 3);
            Assertions.assertTrue(proposals.contains("Table1 t"));
            Assertions.assertTrue(proposals.contains("Table2 t"));
            Assertions.assertTrue(proposals.contains("Table3 t"));
            Assertions.assertTrue(proposals.contains("Tbl4 t"));
            Assertions.assertTrue(proposals.contains("Tbl5 t"));
            Assertions.assertTrue(proposals.contains("Tbl6 t"));
        }

        {
            final Set<String> proposals = request.requestNewStrings("SELECT * FROM Tb|");
            Assertions.assertFalse(proposals.contains("Table1 t"));
            Assertions.assertFalse(proposals.contains("Table2 t"));
            Assertions.assertFalse(proposals.contains("Table3 t"));
            Assertions.assertTrue(proposals.contains("Tbl4 t"));
            Assertions.assertTrue(proposals.contains("Tbl5 t"));
            Assertions.assertTrue(proposals.contains("Tbl6 t"));
        }
    }

    @Test
    public void testSchemaTableNamesCompletion() throws DBException {
        final RequestResult request = RequestBuilder
            .schemas(d -> {
                d.schema("Schema1", s -> {
                    s.table("Table1", empty());
                    s.table("Table2", empty());
                    s.table("Table3", empty());
                });
                d.schema("Schema2", s -> {
                    s.table("Table4", empty());
                    s.table("Table5", empty());
                    s.table("Table6", empty());
                });
            })
            .prepare();

        {
            final Set<String> proposals = request.requestNewStrings("SELECT * FROM Sch|");
            
            Assertions.assertTrue(proposals.contains("Schema1"));
            Assertions.assertTrue(proposals.contains("Schema2"));
        }

        {
            final Set<String> proposals = request.requestNewStrings("SELECT * FROM Schema1.|");
            
            Assertions.assertTrue(proposals.contains("Table1 t"));
            Assertions.assertTrue(proposals.contains("Table2 t"));
            Assertions.assertTrue(proposals.contains("Table3 t"));
        }
    }

    @Test
    public void testDatabaseSchemaTableNamesCompletion() throws DBException {
        final RequestResult request = RequestBuilder
            .databases(x -> {
                x.database("Database1", d -> {
                    d.schema("Schema1", s -> {
                        s.table("Table1", empty());
                        s.table("Table2", empty());
                        s.table("Table3", empty());
                    });
                });
                x.database("Database2", d -> {
                    d.schema("Schema2", s -> {
                        s.table("Table4", empty());
                        s.table("Table5", empty());
                        s.table("Table6", empty());
                    });
                });
                x.database("Database3", d -> {
                    d.schema("a.schema", s -> {
                        s.table("a.table", empty());
                    });
                });
            })
            .prepare();

        {
            final Set<String> proposals = request.requestNewStrings("SELECT * FROM Da|");
            
            Assertions.assertTrue(proposals.contains("Database1"));
            Assertions.assertTrue(proposals.contains("Database2"));
            Assertions.assertTrue(proposals.contains("Database3"));
        }

        {
            final Set<String> proposals = request.requestNewStrings("SELECT * FROM Database1.|");
            
            Assertions.assertTrue(proposals.contains("Schema1"));
        }

        {
            final Set<String> proposals = request.requestNewStrings("SELECT * FROM Database1.Schema1.|");
            
            Assertions.assertTrue(proposals.contains("Table1 t"));
            Assertions.assertTrue(proposals.contains("Table2 t"));
            Assertions.assertTrue(proposals.contains("Table3 t"));
        }

        {
            final Set<String> proposals = request.requestNewStrings("SELECT * FROM Database3.|");
            
            Assertions.assertTrue(proposals.contains("\"a.schema\""));
            
        }

        {
            final Set<String> proposals = request.requestNewStrings("SELECT * FROM Database3.\"a.schema\".|");
            
            Assertions.assertTrue(proposals.contains("\"a.table\" t"));
            
        }
    }

    @Test
    public void testColumnsQuotedNamesCompletion() throws DBException {
        final RequestResult request = RequestBuilder
            .databases(x -> {
                x.database("Database1", d -> {
                    d.schema("Schema1", s -> {
                        s.table("Table1", t -> {
                            t.attribute("Col1");
                            t.attribute("Col2");
                            t.attribute("Col3");
                        });
                    });
                });
            })
            .prepare();

        {
            final Set<String> proposals = request.requestNewStrings("SELECT | FROM Database1.Schema1.Table1");
            
            Assertions.assertTrue(proposals.contains("Col1"));
            Assertions.assertTrue(proposals.contains("Col2"));
            Assertions.assertTrue(proposals.contains("Col3"));
        }

        {
            final Set<String> proposals = request.requestNewStrings("SELECT | FROM \"Database1\".Schema1.\"Table1\"");
            
            Assertions.assertTrue(proposals.contains("Col1"));
            Assertions.assertTrue(proposals.contains("Col2"));
            Assertions.assertTrue(proposals.contains("Col3"));
        }

        {
            final Set<String> proposals = request.requestNewStrings("SELECT | FROM \"Database1\".\"Schema1\".\"Table1\"");
            
            Assertions.assertTrue(proposals.contains("Col1"));
            Assertions.assertTrue(proposals.contains("Col2"));
            Assertions.assertTrue(proposals.contains("Col3"));
        }
    }

    @Test
    public void testColumnsCompletionInUpdate() throws DBException {
        final RequestResult request = RequestBuilder
            .databases(x -> {
                x.database(
                    "db", d -> {
                        d.schema(
                            "sch", s -> {
                                s.table(
                                    "tbl", t -> {
                                        t.attribute("col1");
                                        t.attribute("col2");
                                        t.attribute("col3");
                                    }
                                );
                            }
                        );
                    }
                );
            })
            .prepare();

        {
            final Set<String> proposals = request.requestNewStrings("UPDATE db.sch.tbl t SET |");
            Assertions.assertTrue(proposals.contains("col1"));
            Assertions.assertTrue(proposals.contains("col2"));
            Assertions.assertTrue(proposals.contains("col3"));
        }
        {
            final Set<String> proposals = request.requestNewStrings("UPDATE db.sch.tbl t SET t.|");
            Assertions.assertTrue(proposals.contains("col1"));
            Assertions.assertTrue(proposals.contains("col2"));
            Assertions.assertTrue(proposals.contains("col3"));
        }
        {
            final Set<String> sources = request.requestNewStrings("UPDATE db.sch.tbl t SET col1 = |");
            Assertions.assertTrue(sources.contains("t.col2"), sources.toString());
            final Set<String> nextTargets = request.requestNewStrings("UPDATE db.sch.tbl t SET col1 = 1, |");
            Assertions.assertTrue(nextTargets.contains("col2"), nextTargets.toString());
            Assertions.assertFalse(nextTargets.contains("t.col2"), nextTargets.toString());
        }
    }

    @Test
    public void testColumnsCompletionInMultiTableUpdate() throws DBException {
        RequestResult request = RequestBuilder.tables(tables -> {
            tables.table("first_table", table -> {
                table.attribute("id");
                table.attribute("first_only");
            });
            tables.table("second_table", table -> {
                table.attribute("id");
                table.attribute("second_only");
            });
        }).prepare();

        Set<String> proposals = request.requestNewStrings(
            "UPDATE first_table a JOIN second_table b ON a.id = b.id SET |");
        Assertions.assertTrue(proposals.contains("a.first_only"), proposals.toString());
        Assertions.assertTrue(proposals.contains("b.second_only"), proposals.toString());
        Assertions.assertTrue(proposals.contains("a.id"), proposals.toString());
        Assertions.assertTrue(proposals.contains("b.id"), proposals.toString());
        Assertions.assertFalse(proposals.contains("id"), proposals.toString());
        Assertions.assertFalse(proposals.contains("first_only"), proposals.toString());
        Assertions.assertFalse(proposals.contains("second_only"), proposals.toString());

        Set<String> sources = request.requestNewStrings(
            "UPDATE first_table a SET first_only = | FROM second_table b");
        Assertions.assertTrue(sources.contains("a.first_only"), sources.toString());

        Set<String> nextTargets = request.requestNewStrings(
            "UPDATE first_table a SET first_only = 1,|  FROM second_table b");
        Assertions.assertTrue(nextTargets.contains("a.first_only"), nextTargets.toString());
        Assertions.assertFalse(nextTargets.contains("second_only"), nextTargets.toString());

        String trailingComma = "UPDATE first_table a JOIN second_table b ON a.id = b.id "
            + "SET a.id = 1, b.id = 2,";
        Set<String> targetProposals = request.requestNewStrings(trailingComma + "|   WHERE a.id = 3");
        Assertions.assertTrue(targetProposals.contains("a.first_only"), targetProposals.toString());
        Assertions.assertTrue(targetProposals.contains("b.second_only"), targetProposals.toString());
        Assertions.assertEquals(targetProposals, request.requestNewStrings(trailingComma + " |  WHERE a.id = 3"));
        Set<String> keywordProposals = request.requestNewStrings(trailingComma + " | WHERE a.id = 3");
        Assertions.assertTrue(keywordProposals.contains("WHERE"), keywordProposals.toString());
        Assertions.assertTrue(keywordProposals.contains("a.first_only"), keywordProposals.toString());
        Set<String> atWhere = request.requestNewStrings(trailingComma + "  |WHERE a.id = 3");
        Assertions.assertTrue(atWhere.contains("WHERE"), atWhere.toString());
        Assertions.assertFalse(atWhere.contains("a.first_only"), atWhere.toString());

        Set<String> beforeComma = request.requestNewStrings(
            "UPDATE first_table a JOIN second_table b ON a.id = b.id SET a.id =   |, b.id = 3");
        Assertions.assertTrue(beforeComma.contains("a.first_only"), beforeComma.toString());
        Assertions.assertTrue(beforeComma.contains("b.second_only"), beforeComma.toString());

        Set<String> emptyTarget = request.requestNewStrings(
            "UPDATE first_table a JOIN second_table b ON a.id = b.id SET a.id = 1, |, b.id = 3");
        Assertions.assertTrue(emptyTarget.stream().anyMatch(s -> s.endsWith("first_only")), emptyTarget.toString());
        Assertions.assertTrue(emptyTarget.stream().anyMatch(s -> s.endsWith("second_only")), emptyTarget.toString());
    }

    @Test
    public void testSeparatorBoundaryCompletion() throws DBException {
        RequestResult request = RequestBuilder.tables(tables -> tables.table("tbl", table -> {
            table.attribute("id");
            table.attribute("amount");
        })).prepare();

        Set<String> updateEquals = request.requestNewStrings("UPDATE tbl SET id=|");
        Set<String> updateEqualsSpace = request.requestNewStrings("UPDATE tbl SET id= |");
        Assertions.assertEquals(updateEqualsSpace, updateEquals);
        Assertions.assertTrue(updateEquals.contains("amount"));
        Assertions.assertTrue(updateEquals.contains("CAST"));
        Set<String> updateBeforeWhere = request.requestNewStrings("UPDATE tbl SET id=|  WHERE id=1");
        Set<String> updateBeforeWhereSpace = request.requestNewStrings("UPDATE tbl SET id= | WHERE id=1");
        Assertions.assertEquals(updateBeforeWhereSpace, updateBeforeWhere);
        Assertions.assertTrue(updateBeforeWhereSpace.contains("amount"));
        Set<String> selectComma = request.requestNewStrings("SELECT id,| FROM tbl");
        Set<String> selectCommaSpace = request.requestNewStrings("SELECT id, | FROM tbl");
        Assertions.assertEquals(selectCommaSpace, selectComma);
        Assertions.assertTrue(selectComma.contains("CAST"));
        Assertions.assertTrue(selectComma.contains("amount"));

        Assertions.assertEquals(request.requestNewStrings("SELECT COALESCE(id,|amount) FROM tbl"),
            request.requestNewStrings("SELECT COALESCE(id, |amount) FROM tbl"));

        Set<String> predicateEquals = request.requestNewStrings("SELECT id FROM tbl WHERE id=|");
        Set<String> predicateEqualsSpace = request.requestNewStrings("SELECT id FROM tbl WHERE id= |");
        Assertions.assertEquals(predicateEqualsSpace, predicateEquals);
        Assertions.assertTrue(predicateEquals.contains("CAST"));
        Assertions.assertTrue(predicateEquals.contains("DEFAULT"));

        Set<String> plus = request.requestNewStrings("SELECT id +| amount FROM tbl");
        Set<String> plusSpace = request.requestNewStrings("SELECT id + | amount FROM tbl");
        Assertions.assertEquals(plusSpace, plus);
        Assertions.assertTrue(plus.contains("CAST"));

        Set<String> semicolon = request.requestNewStrings("SELECT id FROM tbl;|");
        Assertions.assertEquals(semicolon, request.requestNewStrings("SELECT id FROM tbl; |"));
        Assertions.assertTrue(semicolon.contains("GROUP"));
        Assertions.assertFalse(semicolon.contains("SELECT"));
    }
    
    @Test
    public void testCompleteTablesWithAliasesPositive() throws DBException {
        Set<String> proposals = modelDataRequest
            .requestNewStrings("SELECT * FROM table1 a, table2 b WHERE |");
        
        Assertions.assertTrue(proposals.contains("a.attribute1"));
        Assertions.assertTrue(proposals.contains("a.attribute2"));
        Assertions.assertTrue(proposals.contains("a.attribute3"));
        Assertions.assertTrue(proposals.contains("b.attribute1"));
        Assertions.assertTrue(proposals.contains("b.attribute2"));
        Assertions.assertTrue(proposals.contains("b.attribute3"));

        proposals = modelDataRequest
            .requestNewStrings("SELECT * FROM table1 a, table2 b WHERE a.|");
        Assertions.assertTrue(proposals.contains("attribute1"));
        Assertions.assertTrue(proposals.contains("attribute2"));
        Assertions.assertTrue(proposals.contains("attribute3"));

        proposals = modelDataRequest
            .requestNewStrings("SELECT * FROM table1 a, table2 b WHERE b.|");
        Assertions.assertTrue(proposals.contains("attribute1"));
        Assertions.assertTrue(proposals.contains("attribute2"));
        Assertions.assertTrue(proposals.contains("attribute3"));
        
        proposals = modelDataRequest
            .requestNewStrings("SELECT * FROM table1 a, table2 b WHERE a.attribute1=1 AND |");
        Assertions.assertTrue(proposals.contains("a.attribute1"));
        Assertions.assertTrue(proposals.contains("a.attribute2"));
        Assertions.assertTrue(proposals.contains("a.attribute3"));
        Assertions.assertTrue(proposals.contains("b.attribute1"));
        Assertions.assertTrue(proposals.contains("b.attribute2"));
        Assertions.assertTrue(proposals.contains("b.attribute3"));
        
        proposals = modelDataRequest
            .requestNewStrings("SELECT * FROM table1 a, table2 b WHERE a.attribute1=1 AND b.|");
        Assertions.assertTrue(proposals.contains("attribute1"));
        Assertions.assertTrue(proposals.contains("attribute2"));
        Assertions.assertTrue(proposals.contains("attribute3"));

        // all
        proposals = modelDataRequest
            .requestNewStrings("SELECT * FROM tableNaMeA a, tableNaMeB b WHERE |");
        Assertions.assertTrue(proposals.contains("a.\"attribute-a\""));
        Assertions.assertTrue(proposals.contains("a.\"attribute-A\""));
        Assertions.assertTrue(proposals.contains("a.\"attribute-Aa\""));
        Assertions.assertTrue(proposals.contains("b.\"attribute-a\""));
        Assertions.assertTrue(proposals.contains("b.\"attribute-A\""));
        Assertions.assertTrue(proposals.contains("b.\"attribute-Aa\""));

        // a
        proposals = modelDataRequest
            .requestNewStrings("SELECT * FROM tableNaMeA a, tableNaMeB b WHERE a.|");
        Assertions.assertTrue(proposals.contains("\"attribute-a\""));
        Assertions.assertTrue(proposals.contains("\"attribute-A\""));
        Assertions.assertTrue(proposals.contains("\"attribute-Aa\""));

        // b
        proposals = modelDataRequest
            .requestNewStrings("SELECT * FROM tableNaMeA a, tableNaMeB b WHERE a.attribute-a=1 AND b.|");
        Assertions.assertTrue(proposals.contains("\"attribute-a\""));
        Assertions.assertTrue(proposals.contains("\"attribute-A\""));
        Assertions.assertTrue(proposals.contains("\"attribute-Aa\""));
    }
    
    @Test
    public void testCompleteTablesWithAliasesQuotedPositive() throws DBException {
        Set<String> proposals = modelDataRequest
            .requestNewStrings("SELECT * FROM tableNaMeA a, tableNaMeB b WHERE |");
        // alias from a and b
        Assertions.assertTrue(proposals.contains("a.\"attribute-a\""));
        Assertions.assertTrue(proposals.contains("a.\"attribute-A\""));
        Assertions.assertTrue(proposals.contains("a.\"attribute-Aa\""));
        Assertions.assertTrue(proposals.contains("b.\"attribute-a\""));
        Assertions.assertTrue(proposals.contains("b.\"attribute-A\""));
        Assertions.assertTrue(proposals.contains("b.\"attribute-Aa\""));
        // alias from a
        proposals = modelDataRequest
            .requestNewStrings("SELECT * FROM tableNaMeA a, tableNaMeB b WHERE a.|");
        Assertions.assertTrue(proposals.contains("\"attribute-a\""));
        Assertions.assertTrue(proposals.contains("\"attribute-A\""));
        Assertions.assertTrue(proposals.contains("\"attribute-Aa\""));
        // alias from b
        proposals = modelDataRequest
            .requestNewStrings("SELECT * FROM tableNaMeA a, tableNaMeB b WHERE a.attribute-a=1 AND b.|");
        Assertions.assertTrue(proposals.contains("\"attribute-a\""));
        Assertions.assertTrue(proposals.contains("\"attribute-A\""));
        Assertions.assertTrue(proposals.contains("\"attribute-Aa\""));
    }

    @Test
    public void testCompleteTablesByAliaseNegative() throws DBException {
        Set<String> proposals = modelDataRequest
            .requestNewStrings("SELECT * FROM table1 a, table2 b WHERE c.|");
        Assertions.assertTrue(proposals.isEmpty());
    }

    @Test
    public void testPro3816ColumnsBetweenCommasHaveNoGeneratedAliases() throws DBException {
        RequestResult request = RequestBuilder.tables(s -> {
            s.table("J1_TBL", t -> {
                t.attribute("i");
                t.attribute("j");
            });
            s.table("J2_TBL", t -> {
                t.attribute("i");
                t.attribute("k");
            });
        }).prepare();

        Set<String> proposals = request.requestNewStrings(
            "SELECT '' AS \"xxx\", | FROM J1_TBL t1 CROSS JOIN J2_TBL t2"
        );
        assertContains(proposals, "t1.i", "t1.j", "t2.i", "t2.k");
        Assertions.assertTrue(proposals.stream().noneMatch(p -> p.contains(" AS ") || p.contains("t1.t1.") ||
            p.contains("t2.t2.")), proposals::toString);
    }

    @Test
    public void testPro3829ParenthesizedJoinScopes() throws DBException {
        RequestResult request = RequestBuilder.tables(s -> {
            s.table("x", t -> {
                t.attribute("x1");
                t.attribute("x2");
            });
            s.table("y", t -> {
                t.attribute("y1");
                t.attribute("y2");
            });
        }).prepare();

        Set<String> innerJoin = request.requestNewStrings(
            "select * from (x left join y on (|x1 = y1)) left join x xx(xx1, xx2) " +
                "on (x1 = xx1 and y2 is not null)"
        );
        assertContains(innerJoin, "x1", "x2", "y1", "y2");
        assertNotContains(innerJoin, "xx.xx1", "xx.xx2");

        Set<String> outerJoin = request.requestNewStrings(
            "select * from (x left join y on (x1 = y1)) left join x xx(xx1, xx2) " +
                "on (|x1 = xx1 and xx2 is not null)"
        );
        assertContains(outerJoin, "x1", "x2", "y1", "y2", "xx.xx1", "xx.xx2");

        // following scenarios cover presently not-properly-supported forms of value-expressions their support requires
        // TODO not just slight grammar adjustments, but certain grammar refactoring and semantic resolution improvement
        //      (valueExpression vs rowValueConstructor ambiguity)

//        Set<String> simpleCorrelatedColumns = request.requestNewStrings(
//            "select * from x left join x xx(xx1, xx2) on (x1 = xx1 and xx.|)"
//        );
//        assertContains(simpleCorrelatedColumns, "xx1", "xx2");

//        Set<String> correlatedColumns = request.requestNewStrings(
//            "select * from (x left join y on (x1 = y1)) left join x xx(xx1, xx2) " +
//                "on (x1 = xx1 and xx.|)"
//        );
//        assertContains(correlatedColumns, "xx1", "xx2");
//        assertNotContains(correlatedColumns, "x1", "x2");
    }

    @Test
    public void testPro3830PartialTableName() throws DBException {
        RequestResult request = RequestBuilder.tables(s -> {
            s.table("y", empty());
            s.table("yy", empty());
            s.table("xx", empty());
        }).prepare();

        Set<String> proposals = request.requestNewStrings("select * from y|");
        assertContains(proposals, "y y2", "yy y2");
        assertNotContains(proposals, "xx x");
    }

    @Test
    public void testPro3831UsingColumns() throws DBException {
        RequestResult request = RequestBuilder.tables(s -> {
            s.table("J1_TBL", t -> {
                t.attribute("i");
                t.attribute("j");
            });
            s.table("J2_TBL", t -> {
                t.attribute("i");
                t.attribute("k");
            });
        }).prepare();

        Set<String> proposals = request.requestNewStrings(
            "SELECT * FROM J1_TBL JOIN J2_TBL USING (|i)"
        );
        assertContains(proposals, "i", "j", "k");
        Assertions.assertTrue(proposals.stream().noneMatch(p -> p.contains(".")), proposals::toString);
    }

    @Test
    public void testPro3832NestedQueryColumns() throws DBException {
        RequestResult request = RequestBuilder.tables(s -> {
            s.table("t1", t -> {
                t.attribute("a");
                t.attribute("b");
                t.attribute("c");
            });
            s.table("t2", t -> {
                t.attribute("a");
                t.attribute("b");
                t.attribute("c");
            });
        }).prepare();

        Set<String> proposals = request.requestNewStrings("""
            SELECT | FROM
                (SELECT * FROM t1 WHERE a < 450) a1
                FULL JOIN
                (SELECT * FROM t2 WHERE b > 250) a2
                    ON a1.a = a2.b
            WHERE a1.b = 0 OR a2.a = 0
            ORDER BY a1.a, a2.b
            """);
        assertContains(proposals, "a1.a", "a1.b", "a1.c", "a2.a", "a2.b", "a2.c");
        Assertions.assertTrue(proposals.stream().noneMatch(p -> p.contains("a1.a1.") || p.contains("a2.a2.")),
            proposals::toString);
    }

    @Test
    public void testPro3839InsertColumns() throws DBException {
        RequestResult request = RequestBuilder.tables(s -> s.table("inserttest", t -> {
            t.attribute("col1");
            t.attribute("col2");
            t.attribute("col3");
        })).prepare();

        Set<String> proposals = request.requestNewStrings(
            "insert into inserttest (|col1, col2, col3) values (1, DEFAULT, DEFAULT)"
        );
        assertContains(proposals, "col1", "col2", "col3");
        assertNotContains(proposals, "inserttest.col1", "inserttest.col2", "inserttest.col3");
    }

    @Test
    public void testPro3923CompletionInDerivedTableJoin() throws DBException {
        RequestResult request = RequestBuilder.tables(s -> {
            s.table("yy", t -> {
                t.attribute("pkyy");
                t.attribute("pkxx");
            });
            s.table("xx", t -> t.attribute("pkxx"));
        }).prepare();

        Set<String> proposals = request.requestNewStrings("""
            select yy.pkyy as yy_pkyy, yy.pkxx as yy_pkxx, yya.pkyy as yya_pkyy,
                   xxa.pkxx as xxa_pkxx, xxb.pkxx as xxb_pkxx
            from yy
                 left join (SELECT * FROM yy where pkyy = 101) as yya ON yy.pkyy = yya.|
                 left join xx xxa on yya.pkxx = xxa.pkxx
                 left join xx xxb on coalesce (xxa.pkxx, 1) = xxb.pkxx
            """);
        assertContains(proposals, "pkyy", "pkxx");
        assertNotContains(proposals, "yya.pkyy", "yya.pkxx", "yy.pkyy", "yy.pkxx");
    }

    @Test
    public void testPro4029TableCompletionImmediatelyAfterFrom() throws DBException {
        RequestResult request = RequestBuilder.tables(s -> {
            s.table("Artist", t -> {
                t.attribute("ArtistId");
                t.attribute("Name");
            });
            s.table("Album", t -> {
                t.attribute("AlbumId");
                t.attribute("Title");
            });
        }).prepare();

        Set<String> proposals = request.requestNewStrings("SELECT * FROM |");
        assertContains(proposals, "Artist a", "Album a");
        assertNotContains(proposals, "ArtistId", "AlbumId", "Name", "Title");
    }

    @Test
    public void testPro4058ColumnsAtJoinConditionTail() throws DBException {
        RequestResult request = RequestBuilder.tables(s -> {
            s.table("Artist", t -> {
                t.attribute("ArtistId");
                t.attribute("Name");
            });
            s.table("Album", t -> {
                t.attribute("AlbumId");
                t.attribute("Title");
                t.attribute("ArtistId");
            });
        }).prepare();

        Set<String> proposals = request.requestNewStrings("select * FROM Artist art join Album al ON |");
        assertContains(proposals, "art.ArtistId", "art.Name", "al.AlbumId", "al.Title", "al.ArtistId");
        assertNotContains(proposals, "Artist a", "Album a");
    }

    @Test
    public void testJoinConditionBeforeFollowingClause() throws DBException {
        RequestResult request = RequestBuilder.tables(s -> {
            TableAttributeContainerBuilder artist = s.tableBuilder("Artist", t -> {
                t.attribute("ArtistId");
                t.attribute("Name");
            });
            s.tableBuilder("Album", t -> {
                t.attribute("AlbumId");
                t.attribute("ArtistId");
            }).foreignKey("ArtistId", artist, "ArtistId");
        }).prepare();

        Set<String> tail = request.requestNewStrings("select * from Artist art join Album al on |");
        assertContains(tail, "art.ArtistId = al.ArtistId");

        for (String clause : List.of("where art.ArtistId = 5", "group by art.ArtistId")) {
            Set<String> proposals = request.requestNewStrings(
                "select *\nfrom Artist art\njoin Album al on | \n" + clause + "\n;"
            );
            assertContains(proposals, "art.ArtistId = al.ArtistId", "art.ArtistId", "art.Name", "al.AlbumId", "al.ArtistId");
            assertNotContains(proposals, "Artist a", "Album a");
        }

        assertContains(request.requestNewStrings("select * from Artist art join |"), "Album a", "Artist a");
    }

    @Test
    public void testJoinConditionBeforeAnotherJoin() throws DBException {
        RequestResult request = RequestBuilder.tables(s -> {
            TableAttributeContainerBuilder artist = s.tableBuilder("Artist", t -> t.attribute("ArtistId"));
            TableAttributeContainerBuilder album = s.tableBuilder("Album", t -> {
                t.attribute("AlbumId");
                t.attribute("ArtistId");
            }).foreignKey("ArtistId", artist, "ArtistId");
            s.tableBuilder("Track", t -> t.attribute("AlbumId"))
                .foreignKey("AlbumId", album, "AlbumId");
        }).prepare();

        Set<String> first = request.requestNewStrings(
            "select * from Artist art join Album al on | \njoin Track tr on tr.AlbumId = al.AlbumId\nwhere art.ArtistId = 5;"
        );
        assertContains(first, "art.ArtistId = al.ArtistId");
        assertNotContains(first, "al.AlbumId = tr.AlbumId", "tr.AlbumId");

        Set<String> second = request.requestNewStrings(
            "select * from Artist art join Album al on art.ArtistId = al.ArtistId\njoin Track tr on | \nwhere art.ArtistId = 5;"
        );
        assertContains(second, "al.AlbumId = tr.AlbumId", "tr.AlbumId");
        assertNotContains(second, "art.ArtistId = al.ArtistId");
    }

    @Test
    public void testDbeaver36708And36887PreserveAliasCase() throws DBException {
        RequestResult request = RequestBuilder.tables(s -> {
            s.table("ACCESS$", t -> {
                t.attribute("D_OBJ#");
                t.attribute("ORDER#");
            });
            s.table("ROLE_TAB_PRIVS", t -> t.attribute("ROLE"));
        }).prepare();

        Set<String> proposals = request.requestNewStrings(
            "SELECT * FROM \"ACCESS$\" AS aCc JOIN ROLE_TAB_PRIVS rt ON true WHERE |"
        );
        assertContains(proposals, "aCc.\"D_OBJ#\"", "aCc.\"ORDER#\"", "rt.ROLE");
        Assertions.assertTrue(proposals.stream().noneMatch(p -> p.startsWith("ACC.") || p.startsWith("ACc.")),
            proposals::toString);
    }

    @Test
    public void testDbeaver36693CompletionAfterTableHint() throws DBException {
        RequestResult request = RequestBuilder.schemas(d -> d.schema("dbo", s -> s.table("Customers", t -> {
            t.attribute("id");
            t.attribute("Customer");
        }))).prepare();

        Set<String> proposals = request.requestNewStrings(
            "select c.id, c.Customer from dbo.Customers c with(nolock) where c.|"
        );
        assertContains(proposals, "id", "Customer");
    }

    @Test
    public void testDbeaver36582CompletionAfterSelectInto() throws DBException {
        RequestResult request = RequestBuilder.tables(s -> s.table("film_actor", t -> {
            t.attribute("actor_id");
            t.attribute("film_id");
        })).prepare();

        Set<String> proposals = request.requestNewStrings(
            "select * into film_actor_copy from film_actor as fa where fa.|"
        );
        assertContains(proposals, "actor_id", "film_id");
    }

    @Test
    public void testDbeaver36573GroupByColumnsHaveNoAliases() throws DBException {
        RequestResult request = RequestBuilder.tables(s -> s.table("tab1", t -> {
            t.attribute("id");
            t.attribute("statdate");
            t.attribute("enddate");
        })).prepare();

        Set<String> proposals = request.requestNewStrings("select * from tab1 as t group by |");
        assertContains(proposals, "id", "statdate", "enddate");
        Assertions.assertTrue(proposals.stream().noneMatch(p -> p.contains(" AS ")), proposals::toString);
    }

    @Test
    public void testDbeaver37074CorrelatedSubqueryScopes() throws DBException {
        RequestResult request = RequestBuilder.tables(s -> {
            s.table("test_tab_1", t -> {
                t.attribute("id");
                t.attribute("code");
                t.attribute("name");
                t.attribute("ext_id");
            });
            s.table("test_tab_2", t -> {
                t.attribute("id");
                t.attribute("code");
            });
        }).prepare();

        Set<String> inner = request.requestNewStrings("""
            select * from test_tab_1 t1
            where exists (select 1 from test_tab_2 t2 where t2.|)
            """);
        assertContains(inner, "id", "code");
        assertNotContains(inner, "name", "ext_id");

        Set<String> outer = request.requestNewStrings("""
            select * from test_tab_1 t1
            where exists (select 1 from test_tab_2 t2 where t2.id = t1.|)
            """);
        assertContains(outer, "id", "code", "name", "ext_id");
    }

    @Test
    public void testDbeaver34251SelfJoinAliases() throws DBException {
        RequestResult request = RequestBuilder.tables(s -> s.table("test", t -> {
            t.attribute("id");
            t.attribute("value");
        })).prepare();

        assertContains(request.requestNewStrings("select t1.| from test t1 join test t2 on true"), "id", "value");
        assertContains(request.requestNewStrings("select t2.| from test t1 join test t2 on true"), "id", "value");
    }

    @Test
    public void testDbeaver37431CompletionAfterStraightJoin() throws DBException {
        RequestResult request = RequestBuilder.tables(s -> {
            s.table("sMarketplace_supply", t -> {
                t.attribute("id");
                t.attribute("mpWarehouseID");
                t.attribute("mpSupplyDateFact");
            });
            s.table("sPlace", t -> t.attribute("mpSupplyID"));
            s.table("sSerial", t -> t.attribute("placeID"));
        }).prepare();

        Set<String> proposals = request.requestNewStrings("""
            SELECT * FROM sMarketplace_supply AS mps
            STRAIGHT_JOIN sPlace AS pl ON pl.mpSupplyID = mps.id
            STRAIGHT_JOIN sSerial AS s ON s.placeID = pl.placeID
            WHERE mps.|
            """);
        assertContains(proposals, "id", "mpWarehouseID", "mpSupplyDateFact");
    }

    @Test
    public void testDbeaver36357LateralJoinScopes() throws DBException {
        RequestResult request = RequestBuilder.tables(s -> {
            s.table("pg_class", t -> {
                t.attribute("oid");
                t.attribute("relname");
            });
            s.table("pg_attribute", t -> {
                t.attribute("attrelid");
                t.attribute("attname");
            });
        }).prepare();

        Set<String> correlated = request.requestNewStrings("""
            select * from pg_class
            inner join lateral (
                select * from pg_attribute where attrelid = pg_class.|
            ) t on true
            """);
        assertContains(correlated, "oid", "relname");

        Set<String> projected = request.requestNewStrings("""
            select t.| from pg_class
            inner join lateral (
                select * from pg_attribute where attrelid = pg_class.oid
            ) t on true
            """);
        assertContains(projected, "attrelid", "attname");
    }

    @Test
    public void testDbeaver37476CompletionAtStatementTail() throws DBException {
        RequestResult request = RequestBuilder.schemas(d -> d.schema("clients", s -> s.table("tabl_clients", t -> {
            t.attribute("client_id");
            t.attribute("client_name");
            t.attribute("status");
        }))).prepare();

        Set<String> proposals = request.requestNewStrings(
            "SELECT * FROM clients.tabl_clients WHERE client_|"
        );
        assertContains(proposals, "client_id", "client_name");
    }

    @Test
    public void testDbeaver39812CompletionInsideDistinctAggregateCase() throws DBException {
        RequestResult request = RequestBuilder.tables(tables -> {
            tables.table("street", table -> {
                table.attribute("street_id");
                table.attribute("street_name");
            });
            tables.table("taxi_shift", table -> {
                table.attribute("shift_id");
                table.attribute("street_id");
            });
        }).prepare();

        assertContains(request.requestNewStrings("""
            SELECT COUNT(DISTINCT sh.shift_id) AS active_taxi_count,
                   STRING_AGG(DISTINCT CASE WHEN sh.shift_id IS NOT NULL THEN s.| END, ',') AS street_list
            FROM street s
            LEFT JOIN taxi_shift sh ON sh.street_id = s.street_id
            GROUP BY s.street_id
            """), "street_name", "street_id");
    }

    @Test
    public void testColumnCompletionInsideAggregateFilterAndWindowPartition() throws DBException {
        RequestResult request = RequestBuilder.tables(tables -> tables.table("items", table -> {
            table.attribute("x");
            table.attribute("category");
        })).prepare();

        assertContains(request.requestNewStrings("SELECT SUM(t.x) FILTER (WHERE t.|) FROM items t"), "x", "category");
        assertContains(request.requestNewStrings("SELECT SUM(t.x) OVER (PARTITION BY t.|) FROM items t"), "x", "category");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "SELECT STRING_AGG(t.x, ',') WITHIN GROUP (ORDER BY t.|) FROM items t",
        "SELECT LISTAGG(t.x, ',') WITHIN GROUP (ORDER BY t.|) FROM items t",
        "SELECT GROUP_CONCAT(DISTINCT t.x ORDER BY t.| SEPARATOR ',') FROM items t"
    })
    public void testColumnCompletionInsideAggregateOrdering(@NotNull String sql) throws DBException {
        RequestResult request = RequestBuilder.tables(tables -> tables.table("items", table -> {
            table.attribute("x");
            table.attribute("category");
        })).prepare();

        assertContains(request.requestNewStrings(sql), "x", "category");
    }

    @Test
    public void testColumnCompletionAfterCteWithQualify() throws DBException {
        RequestResult request = RequestBuilder.tables(tables -> tables.table("items", table -> {
            table.attribute("x");
            table.attribute("category");
        })).prepare();

        assertContains(request.requestNewStrings("""
            WITH ranked AS (
                SELECT x, category FROM items
                QUALIFY ROW_NUMBER() OVER (PARTITION BY category ORDER BY x) = 1
            )
            SELECT r.| FROM ranked r
            """), "x", "category");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "SELECT SUM(t.x) OVER w FROM items t WINDOW w AS (PARTITION BY t.|) QUALIFY SUM(t.x) OVER w > 0",
        "SELECT SUM(t.x) OVER w FROM items t QUALIFY SUM(t.x) OVER w > 0 WINDOW w AS (ORDER BY t.|)",
        "SELECT SUM(t.x) OVER (w ORDER BY t.|) FROM items t WINDOW w AS (PARTITION BY t.category)",
        "SELECT SUM(t.x) FROM items t GROUP BY GROUPING SETS ((t.|), ()) HAVING SUM(t.x) > 0"
    })
    public void testColumnCompletionInsideWindowDefinitionsAndGroupingSets(@NotNull String sql) throws DBException {
        RequestResult request = RequestBuilder.tables(tables -> tables.table("items", table -> {
            table.attribute("x");
            table.attribute("category");
        })).prepare();

        assertContains(request.requestNewStrings(sql), "x", "category");
    }

    @Test
    public void testDbeaver42776CompletionInsideParenthesizedBooleanConditions() throws DBException {
        RequestResult request = RequestBuilder.tables(tables -> tables.table("orders", table -> {
            table.attribute("status");
            table.attribute("is_paid");
            table.attribute("is_shipped");
            table.attribute("region");
        })).prepare();

        for (String condition : List.of("(o.is_paid OR o.|)", "(o.is_paid = TRUE AND o.| = TRUE)")) {
            assertContains(request.requestNewStrings(
                "SELECT * FROM orders o WHERE o.status = 'OPEN' AND " + condition + " AND o.region = 'EU'"
            ), "is_paid", "is_shipped");
        }
    }

    @Test
    public void testDbeaver23431CompletionAfterDistinctFrom() throws DBException {
        RequestResult request = RequestBuilder.tables(tables -> tables.table("test_tab", table -> {
            table.attribute("id");
            table.attribute("code");
            table.attribute("name");
        })).prepare();

        for (String sql : List.of(
            "SELECT tt.id, tt.code IS DISTINCT FROM 2, tt.| FROM test_tab tt",
            "SELECT tt.id, tt.code IS DISTINCT FROM 2 FROM test_tab tt WHERE tt.|",
            "SELECT tt.id FROM test_tab tt WHERE tt.code IS NOT DISTINCT FROM tt.|"
        )) {
            assertContains(request.requestNewStrings(sql), "id", "code", "name");
        }
    }

    @Test
    public void testColumnCompletionAfterPredicateTruthTests() throws DBException {
        RequestResult request = RequestBuilder.tables(tables -> tables.table("items", table -> {
            table.attribute("a");
            table.attribute("b");
            table.attribute("category");
        })).prepare();

        assertContains(request.requestNewStrings("""
            SELECT * FROM items t
            WHERE t.a = t.b IS TRUE AND t.a IN (1, 2) IS NOT TRUE AND t.| = 1
            """), "category");
    }

    @Test
    public void testColumnCompletionInsideComputedArraySubscript() throws DBException {
        RequestResult request = RequestBuilder.tables(tables -> tables.table("test_tab", table -> {
            table.attribute("items");
            table.attribute("item_index");
        })).prepare();

        assertContains(request.requestNewStrings("SELECT t.items[t.| + 1] FROM test_tab t"), "item_index");
    }

    private static void assertContains(@NotNull Set<String> actual, @NotNull String... expected) {
        for (String value : expected) {
            Assertions.assertTrue(actual.contains(value), () -> "Expected '" + value + "' in " + actual);
        }
    }

    private static void assertNotContains(@NotNull Set<String> actual, @NotNull String... unexpected) {
        for (String value : unexpected) {
            Assertions.assertFalse(actual.contains(value), () -> "Did not expect '" + value + "' in " + actual);
        }
    }
}
