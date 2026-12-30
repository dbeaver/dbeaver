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
package org.jkiss.dbeaver.model.lsm.test.parity;

import org.antlr.v4.runtime.tree.ParseTree;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;

class SQLStandardTriggerParityTest {
    @Test
    void ownsPostgreSqlConstraintTriggerClauses() {
        var trigger = createTrigger("""
            CREATE CONSTRAINT TRIGGER "Validate Slot" AFTER UPDATE ON logistics.parcels
                FROM logistics.slots DEFERRABLE INITIALLY DEFERRED FOR EACH ROW
                WHEN (OLD.slot_no <> NEW.slot_no)
                EXECUTE FUNCTION logistics.validate_slot('parcel', 21)
            """);

        Assertions.assertEquals("\"Validate Slot\"", trigger.qualifiedName().getText());
        Assertions.assertNotNull(trigger.CONSTRAINT());
        Assertions.assertNotNull(trigger.AFTER());
        Assertions.assertEquals("UPDATE", trigger.triggerEventList().getText());
        Assertions.assertEquals("ONlogistics.parcels", trigger.constraintTriggerTarget().getText());
        Assertions.assertEquals("logistics.parcels", trigger.constraintTriggerTarget().tableName().getText());
        Assertions.assertEquals("logistics.slots", trigger.triggerConstraintFromClause().tableName().getText());
        Assertions.assertEquals("DEFERRABLEINITIALLYDEFERRED", trigger.constraintAttributes().getText());
        Assertions.assertEquals("FOREACHROW", trigger.triggerConstraintRowOrientation().getText());
        Assertions.assertEquals("OLD.slot_no<>NEW.slot_no", trigger.triggerWhenClause().valueExpression().getText());
        Assertions.assertEquals("EXECUTEFUNCTIONlogistics.validate_slot('parcel',21)", trigger.constraintTriggerBody().getText());
    }

    @Test
    void parsesPostgreSqlConstraintTriggerWithoutReferencedTable() {
        var trigger = createTrigger("""
            CREATE CONSTRAINT TRIGGER verify_slot AFTER INSERT ON parcels
                NOT DEFERRABLE INITIALLY IMMEDIATE FOR ROW EXECUTE PROCEDURE verify_parcel()
            """);

        Assertions.assertEquals("parcels", trigger.constraintTriggerTarget().tableName().getText());
        Assertions.assertNull(trigger.triggerConstraintFromClause());
        Assertions.assertEquals("NOTDEFERRABLEINITIALLYIMMEDIATE", trigger.constraintAttributes().getText());
        Assertions.assertEquals("FORROW", trigger.triggerConstraintRowOrientation().getText());
        Assertions.assertEquals("EXECUTEPROCEDUREverify_parcel()", trigger.constraintTriggerBody().getText());
    }

    @Test
    void requiresAfterAndRowForConstraintTriggers() {
        Assertions.assertThrows(AssertionError.class, () -> SQLStandardParityAssertions.parse("""
            CREATE CONSTRAINT TRIGGER verify_slot BEFORE INSERT ON parcels FOR EACH ROW EXECUTE FUNCTION verify_parcel()
            """));
        Assertions.assertThrows(AssertionError.class, () -> SQLStandardParityAssertions.parse("""
            CREATE CONSTRAINT TRIGGER verify_slot AFTER INSERT ON parcels FOR EACH STATEMENT EXECUTE FUNCTION verify_parcel()
            """));
        Assertions.assertThrows(AssertionError.class, () -> SQLStandardParityAssertions.parse("""
            CREATE OR REPLACE CONSTRAINT TRIGGER verify_slot AFTER INSERT ON parcels FOR EACH ROW EXECUTE FUNCTION verify_parcel()
            """));
    }

    @Test
    void keepsPostgreSqlWhenPredicateSeparateFromExecution() {
        var trigger = createTrigger("""
            CREATE OR REPLACE TRIGGER check_route BEFORE UPDATE OF route_id, slot_no ON logistics.parcels FOR ROW
                WHEN (OLD.route_id IS DISTINCT FROM NEW.route_id) EXECUTE FUNCTION logistics.check_route()
            """);

        Assertions.assertEquals("UPDATEOFroute_id,slot_no", trigger.triggerHeaderPart(0).triggerEventList().getText());
        Assertions.assertEquals("logistics.parcels", trigger.triggerHeaderPart(1).tableName().getText());
        Assertions.assertEquals("FORROW", trigger.triggerHeaderPart(2).getText());
        Assertions.assertNull(trigger.triggerHeaderPart(2).tableName());
        Assertions.assertEquals(
            "OLD.route_idISDISTINCTFROMNEW.route_id",
            trigger.triggerHeaderPart(3).triggerWhenClause().valueExpression().getText()
        );
        Assertions.assertEquals("EXECUTEFUNCTIONlogistics.check_route()", trigger.triggerBody().callStatement().getText());
    }

    @Test
    void ownsPostgreSqlStatementOrientationAndTransitionTables() {
        var withEach = createTrigger("""
            CREATE TRIGGER parcel_updates AFTER UPDATE ON logistics.parcels
                REFERENCING OLD TABLE AS previous_parcels NEW TABLE changed_parcels
                FOR EACH STATEMENT EXECUTE FUNCTION logistics.log_batch()
            """);
        var withoutEach = createTrigger("""
            CREATE TRIGGER parcel_cleanup AFTER DELETE OR TRUNCATE ON logistics.parcels
                FOR STATEMENT EXECUTE FUNCTION logistics.log_cleanup()
            """);

        Assertions.assertEquals(
            List.of("OLDTABLEASprevious_parcels", "NEWTABLEchanged_parcels"),
            withEach.triggerHeaderPart(2).triggerTransition().stream().map(ParseTree::getText).toList()
        );
        Assertions.assertEquals("FOREACHSTATEMENT", withEach.triggerHeaderPart(3).getText());
        Assertions.assertNotNull(withEach.triggerHeaderPart(3).triggerStatementOrientation());
        Assertions.assertNull(withEach.triggerHeaderPart(3).tableName());
        Assertions.assertEquals("EXECUTEFUNCTIONlogistics.log_batch()", withEach.triggerBody().callStatement().getText());
        Assertions.assertEquals("DELETEORTRUNCATE", withoutEach.triggerHeaderPart(0).triggerEventList().getText());
        Assertions.assertEquals("FORSTATEMENT", withoutEach.triggerHeaderPart(2).getText());
        Assertions.assertNotNull(withoutEach.triggerHeaderPart(2).triggerStatementOrientation());
        Assertions.assertNull(withoutEach.triggerHeaderPart(2).tableName());
    }

    @Test
    void ownsMySqlQuotedDefinerAndFollowsBeforeSetBody() {
        var trigger = createTrigger("""
            CREATE DEFINER = 'ingest_owner'@'localhost' TRIGGER fold_sku BEFORE INSERT ON stock_items
                FOR EACH ROW FOLLOWS strip_sku SET NEW.sku = LOWER(NEW.sku)
            """);

        var definer = trigger.mysqlTriggerDefiner(0);
        Assertions.assertEquals("'ingest_owner'", definer.mysqlDefiner().triggerDefinerAccountPart().getText());
        Assertions.assertEquals("@'localhost'", definer.mysqlDefiner().triggerDefinerHost().getText());
        Assertions.assertEquals("fold_sku", trigger.qualifiedName().getText());
        Assertions.assertEquals("stock_items", trigger.triggerHeaderPart(1).tableName().getText());
        Assertions.assertEquals("FOLLOWSstrip_sku", trigger.triggerHeaderPart(2).mysqlTriggerOrder().getText());
        var assignment = trigger.triggerBody().triggerSetStatement().triggerRowAssignment(0);
        Assertions.assertEquals("sku", assignment.identifier().getText());
        Assertions.assertEquals("LOWER(NEW.sku)", assignment.valueExpression().getText());
    }

    @Test
    void ownsMySqlBareDefinerAndPrecedesBeforeBlockBody() {
        var trigger = createTrigger("""
            CREATE DEFINER=ingest_owner@localhost TRIGGER audit_item AFTER DELETE ON stock_items
                FOR EACH ROW PRECEDES audit_totals
                BEGIN
                    INSERT INTO audit_log VALUES (OLD.id);
                    CALL update_totals();
                END
            """);

        var definer = trigger.mysqlTriggerDefiner(0);
        Assertions.assertEquals("ingest_owner", definer.mysqlDefiner().triggerDefinerAccountPart().getText());
        Assertions.assertEquals("@localhost", definer.mysqlDefiner().triggerDefinerHost().getText());
        Assertions.assertEquals("PRECEDESaudit_totals", trigger.triggerHeaderPart(2).mysqlTriggerOrder().getText());
        var statements = trigger.triggerBody().proceduralBlock().proceduralStatements();
        Assertions.assertEquals(
            List.of("INSERTINTOaudit_logVALUES(OLD.id)", "CALLupdate_totals()"),
            statements.proceduralStatement().stream().map(ParseTree::getText).toList()
        );
    }

    @Test
    void retainsGenericForTableHeaderAndBlockBody() {
        var trigger = createTrigger("""
            CREATE TRIGGER parcel_insert FOR statement.parcels AFTER INSERT AS
            BEGIN
                INSERT INTO audit_log VALUES (NEW.id);
            END
            """);

        Assertions.assertEquals("statement.parcels", trigger.triggerHeaderPart(0).tableName().getText());
        Assertions.assertEquals("INSERT", trigger.triggerHeaderPart(1).triggerEventList().getText());
        Assertions.assertNotNull(trigger.triggerBody().proceduralBlock());
    }

    @NotNull
    private static SQLStandardParser.CreateTriggerStatementContext createTrigger(@NotNull String sql) {
        return Assertions.assertInstanceOf(
            SQLStandardParser.CreateTriggerStatementContext.class,
            SQLStandardParityAssertions.onlyRule(SQLStandardParityAssertions.parse(sql), SQLStandardParser.RULE_createTriggerStatement)
        );
    }
}
