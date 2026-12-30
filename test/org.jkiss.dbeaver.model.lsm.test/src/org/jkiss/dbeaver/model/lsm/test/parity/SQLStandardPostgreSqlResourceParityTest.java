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

import org.antlr.v4.runtime.tree.Trees;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.stream.Stream;

class SQLStandardPostgreSqlResourceParityTest {
    private static final String STAGED = "Parity scenarios are staged while grammar work is in progress";

    @NotNull
    @TestFactory
    Stream<DynamicTest> recognizesStructuredRoleDdl() {
        return Stream.of(
            scenario("bare role can use a flag as its name", SQLStandardParser.RULE_createNamedObjectStatement,
                "CREATE ROLE login", "login"),
            scenario("generic role authorization remains structured", SQLStandardParser.RULE_legacyCreateRoleClause,
                "CREATE ROLE manifest_role AUTHORIZATION freight_owner", "AUTHORIZATIONfreight_owner"),
            scenario("role flag is contextual and case insensitive", SQLStandardParser.RULE_roleFlagOption,
                "CREATE ROLE \"Yard Auditor\" WITH nObYpAsSrLs", "nObYpAsSrLs"),
            scenario("signed role connection limit", SQLStandardParser.RULE_roleConnectionLimitOption,
                "CREATE ROLE freight_monitor CONNECTION LIMIT -1", "CONNECTIONLIMIT-1"),
            scenario("group creation with legacy members", SQLStandardParser.RULE_createRoleMembershipOption,
                "CREATE GROUP late_shift WITH USER yard_auditor, manifest_clerk", "USERyard_auditor,manifest_clerk"),
            scenario("user alias with an encrypted password", SQLStandardParser.RULE_rolePasswordOption,
                "CREATE USER manifest_clerk WITH ENCRYPTED PASSWORD 'fixture'", "ENCRYPTEDPASSWORD'fixture'"),
            scenario("setting a qualified parameter in a database", SQLStandardParser.RULE_alterRoleConfiguration,
                "ALTER ROLE CURRENT_ROLE IN DATABASE freight_ops SET audit.config = 'strict', on",
                "INDATABASEfreight_opsSETaudit.config='strict',on", "audit.config", "'strict'", "on"),
            scenario("copy the current setting for the session user", SQLStandardParser.RULE_roleSetAction,
                "ALTER USER SESSION_USER SET statement_timeout FROM CURRENT", "SETstatement_timeoutFROMCURRENT"),
            scenario("reset all settings for all roles in a database", SQLStandardParser.RULE_roleResetAction,
                "ALTER ROLE ALL IN DATABASE freight_ops RESET ALL", "RESETALL"),
            scenario("drop users from a group", SQLStandardParser.RULE_roleGroupMembershipAction,
                "ALTER GROUP late_shift DROP USER yard_auditor, manifest_clerk", "DROPUSERyard_auditor,manifest_clerk")
        );
    }

    // PostgreSqlAccessDdlTest reads access-ddl.sql one statement per line.
    @NotNull
    @TestFactory
    @Disabled(STAGED)
    Stream<DynamicTest> recognizesRoleAndGroupVariants() {
        return Stream.of(
            scenario("replication role with a password",
                "CREATE ROLE feed_agent WITH REPLICATION LOGIN PASSWORD 'fixture'",
                "REPLICATION", "PASSWORD'fixture'"),
            scenario("bare role", "CREATE ROLE dock_clerk", "CREATEROLEdock_clerk"),
            scenario("role named LOGIN", "CREATE ROLE LOGIN", "CREATEROLELOGIN"),
            scenario("positive role flags", "CREATE ROLE depot_admin SUPERUSER CREATEDB CREATEROLE INHERIT BYPASSRLS",
                "SUPERUSER", "CREATEDB", "CREATEROLE", "INHERIT", "BYPASSRLS"),
            scenario("negative role flags",
                "CREATE ROLE route_guest WITH NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOLOGIN NOREPLICATION NOBYPASSRLS",
                "NOSUPERUSER", "NOCREATEDB", "NOCREATEROLE", "NOINHERIT", "NOLOGIN", "NOREPLICATION", "NOBYPASSRLS"),
            scenario("negative connection limit", "CREATE ROLE dock_owner CONNECTION LIMIT -1", "CONNECTIONLIMIT-1"),
            scenario("encrypted password with expiration",
                "CREATE ROLE manifest_editor ENCRYPTED PASSWORD 'fixture' VALID UNTIL '2040-05-01'",
                "ENCRYPTEDPASSWORD'fixture'", "VALIDUNTIL'2040-05-01'"),
            scenario("membership in multiple roles", "CREATE ROLE loader IN ROLE dock_clerk, route_guest",
                "INROLEdock_clerk,route_guest"),
            scenario("legacy membership clauses",
                "CREATE ROLE yard_dispatcher IN GROUP night_shift ROLE loader, dock_clerk ADMIN depot_admin USER route_guest",
                "INGROUPnight_shift", "ROLEloader,dock_clerk", "ADMINdepot_admin", "USERroute_guest"),
            scenario("legacy role identifier", "CREATE ROLE stock_taker SYSID 415", "SYSID415"),
            scenario("quoted role name", "CREATE ROLE \"Dock Manager\" LOGIN", "\"Dock Manager\""),
            scenario("user alias without WITH", "CREATE USER safety_officer NOLOGIN", "NOLOGIN"),
            scenario("user alias with a password", "CREATE USER night_operator WITH LOGIN PASSWORD 'fixture'",
                "PASSWORD'fixture'"),
            scenario("bare group alias", "CREATE GROUP dock_team", "CREATEGROUPdock_team"),
            scenario("group alias with members", "CREATE GROUP yard_team WITH USER crane_operator, safety_officer",
                "USERcrane_operator,safety_officer"),
            scenario("alter role connection limit", "ALTER ROLE night_operator CONNECTION LIMIT 23", "CONNECTIONLIMIT23"),
            scenario("alter role flags and null password", "ALTER ROLE dock_owner WITH LOGIN NOSUPERUSER PASSWORD NULL",
                "NOSUPERUSER", "PASSWORDNULL"),
            scenario("alter encrypted password and expiration",
                "ALTER ROLE loader ENCRYPTED PASSWORD 'fixture' VALID UNTIL '2042-06-01'",
                "ENCRYPTEDPASSWORD'fixture'", "VALIDUNTIL'2042-06-01'"),
            scenario("rename role", "ALTER ROLE stock_taker RENAME TO inventory_clerk", "RENAMETOinventory_clerk"),
            scenario("set current user's search path", "ALTER ROLE CURRENT_USER SET search_path TO logistics, audit",
                "CURRENT_USER", "SETsearch_pathTOlogistics,audit"),
            scenario("set current role setting with equals",
                "ALTER ROLE CURRENT_ROLE IN DATABASE freight_ops SET statement_timeout = '9s'",
                "CURRENT_ROLE", "INDATABASEfreight_ops", "SETstatement_timeout='9s'"),
            scenario("set default for all roles", "ALTER ROLE ALL SET work_mem TO DEFAULT", "ALL", "SETwork_memTODEFAULT"),
            scenario("reset one role setting", "ALTER ROLE dock_owner RESET search_path", "RESETsearch_path"),
            scenario("reset all settings for all roles in a database", "ALTER ROLE ALL IN DATABASE freight_ops RESET ALL",
                "INDATABASEfreight_ops", "RESETALL"),
            scenario("alter user options", "ALTER USER night_operator WITH NOLOGIN", "NOLOGIN"),
            scenario("alter session user's setting", "ALTER USER SESSION_USER SET enable_seqscan TO off",
                "SESSION_USER", "SETenable_seqscanTOoff"),
            scenario("add group members", "ALTER GROUP yard_team ADD USER loader, dock_clerk", "ADDUSERloader,dock_clerk"),
            scenario("drop group member", "ALTER GROUP yard_team DROP USER loader", "DROPUSERloader"),
            scenario("rename group", "ALTER GROUP yard_team RENAME TO cargo_team", "RENAMETOcargo_team")
        );
    }

    @NotNull
    @TestFactory
    @Disabled(STAGED)
    Stream<DynamicTest> recognizesGrantTargetsAndGrantees() {
        return Stream.of(
            scenario("implicit table target", "GRANT SELECT ON freight.shipments TO dock_clerk", "freight.shipments"),
            scenario("TYPE as a table name", "GRANT UPDATE ON type TO dock_clerk", "type"),
            scenario("TABLES as a table name", "GRANT UPDATE ON tables TO dock_clerk", "tables"),
            scenario("FUNCTION and GRANTED as names", "GRANT UPDATE ON function TO granted", "function", "granted"),
            scenario("keyword table names in a list", "GRANT INSERT ON tables, types TO dock_clerk", "tables,types"),
            scenario("keyword as a table qualifier", "GRANT SELECT ON type.crates TO dock_clerk", "type.crates"),
            scenario("multiple tables and grantees with insert privilege",
                "GRANT SELECT, INSERT, UPDATE ON TABLE freight.crates, freight.bins TO loader, inspector",
                "SELECT,INSERT,UPDATE", "TABLEfreight.crates,freight.bins", "loader,inspector"),
            scenario("all privileges to public", "GRANT ALL PRIVILEGES ON TABLE freight.manifests TO PUBLIC WITH GRANT OPTION",
                "ALLPRIVILEGES", "PUBLIC", "WITHGRANTOPTION"),
            scenario("column references privilege granted to a group",
                "GRANT REFERENCES (manifest_id) ON freight.manifests TO GROUP dock_team",
                "REFERENCES(manifest_id)", "GROUPdock_team"),
            scenario("maintenance and trigger privileges",
                "GRANT TRUNCATE, TRIGGER, MAINTAIN ON freight.staging TO night_operator",
                "TRUNCATE,TRIGGER,MAINTAIN"),
            scenario("sequence target", "GRANT USAGE, SELECT, UPDATE ON SEQUENCE freight.crate_no TO loader",
                "SEQUENCEfreight.crate_no"),
            scenario("all sequences in multiple schemas",
                "GRANT ALL ON ALL SEQUENCES IN SCHEMA freight, archive TO dock_clerk", "ALLSEQUENCESINSCHEMAfreight,archive"),
            scenario("database privileges", "GRANT CREATE, CONNECT, TEMPORARY ON DATABASE freight_ops TO loader",
                "CREATE,CONNECT,TEMPORARY", "DATABASEfreight_ops"),
            scenario("TEMP synonym", "GRANT TEMP ON DATABASE freight_ops TO inspector", "TEMP"),
            scenario("domain target", "GRANT USAGE ON DOMAIN freight.crate_weight TO loader", "DOMAINfreight.crate_weight"),
            scenario("foreign data wrapper target", "GRANT USAGE ON FOREIGN DATA WRAPPER crate_fdw TO loader",
                "FOREIGNDATAWRAPPERcrate_fdw"),
            scenario("foreign server target", "GRANT USAGE ON FOREIGN SERVER crate_server TO loader", "FOREIGNSERVERcrate_server"),
            scenario("positional function argument types",
                "GRANT EXECUTE ON FUNCTION freight.estimate_weight(bigint, numeric) TO inspector", "(bigint,numeric)"),
            scenario("procedure target", "GRANT EXECUTE ON PROCEDURE freight.scan_crate(bigint) TO loader",
                "PROCEDUREfreight.scan_crate(bigint)"),
            scenario("routine target to current user", "GRANT EXECUTE ON ROUTINE freight.scan_bin(bigint) TO CURRENT_USER",
                "ROUTINEfreight.scan_bin(bigint)", "CURRENT_USER"),
            scenario("all functions", "GRANT EXECUTE ON ALL FUNCTIONS IN SCHEMA freight TO PUBLIC",
                "ALLFUNCTIONSINSCHEMAfreight"),
            scenario("all procedures", "GRANT EXECUTE ON ALL PROCEDURES IN SCHEMA freight TO loader",
                "ALLPROCEDURESINSCHEMAfreight"),
            scenario("all routines", "GRANT EXECUTE ON ALL ROUTINES IN SCHEMA freight TO inspector",
                "ALLROUTINESINSCHEMAfreight"),
            scenario("language target", "GRANT USAGE ON LANGUAGE sql TO inspector", "LANGUAGEsql"),
            scenario("numeric large-object targets", "GRANT SELECT, UPDATE ON LARGE OBJECT 215, 307 TO loader",
                "LARGEOBJECT215,307"),
            scenario("parameter privileges", "GRANT SET, ALTER SYSTEM ON PARAMETER work_mem, temp_buffers TO inspector",
                "SET,ALTERSYSTEM", "PARAMETERwork_mem,temp_buffers"),
            scenario("schema target with role as grantor",
                "GRANT USAGE, CREATE ON SCHEMA archive TO loader GRANTED BY CURRENT_ROLE",
                "SCHEMAarchive", "GRANTEDBYCURRENT_ROLE"),
            scenario("tablespace target", "GRANT CREATE ON TABLESPACE deep_storage TO loader", "TABLESPACEdeep_storage"),
            scenario("type target", "GRANT USAGE ON TYPE freight.crate_state TO loader", "TYPEfreight.crate_state")
        );
    }

    @NotNull
    @TestFactory
    @Disabled(STAGED)
    Stream<DynamicTest> recognizesMembershipRevokesAndDefaultPrivileges() {
        return Stream.of(
            scenario("multiple roles with admin option", "GRANT loader, inspector TO night_operator WITH ADMIN OPTION",
                "loader,inspector", "WITHADMINOPTION"),
            scenario("membership without inheritance", "GRANT inspector TO night_operator WITH INHERIT FALSE", "WITHINHERITFALSE"),
            scenario("revoke function privilege", "REVOKE EXECUTE ON FUNCTION freight.weigh(bigint, bigint) FROM loader",
                "FUNCTIONfreight.weigh(bigint,bigint)", "FROMloader"),
            scenario("revoke table grant option", "REVOKE GRANT OPTION FOR SELECT ON TABLE freight.bins FROM loader CASCADE",
                "GRANTOPTIONFOR", "TABLEfreight.bins", "CASCADE"),
            scenario("restrict column privilege revocation", "REVOKE SELECT (mass) ON freight.bins FROM inspector RESTRICT",
                "SELECT(mass)", "RESTRICT"),
            scenario("revoke all table privileges across a schema",
                "REVOKE ALL PRIVILEGES ON ALL TABLES IN SCHEMA archive FROM PUBLIC",
                "ALLPRIVILEGES", "ALLTABLESINSCHEMAarchive", "PUBLIC"),
            scenario("revoke with current user as grantor",
                "REVOKE USAGE ON SCHEMA archive FROM inspector GRANTED BY CURRENT_USER CASCADE",
                "SCHEMAarchive", "GRANTEDBYCURRENT_USER", "CASCADE"),
            scenario("revoke multiple memberships", "REVOKE loader, inspector FROM night_operator", "loader,inspector"),
            scenario("revoke inherit option", "REVOKE INHERIT OPTION FOR loader FROM night_operator RESTRICT",
                "INHERITOPTIONFOR", "RESTRICT"),
            scenario("revoke set option", "REVOKE SET OPTION FOR inspector FROM night_operator GRANTED BY dock_owner",
                "SETOPTIONFOR", "GRANTEDBYdock_owner"),
            scenario("default privileges scoped only to a schema",
                "ALTER DEFAULT PRIVILEGES IN SCHEMA freight GRANT SELECT ON TABLES TO inspector",
                "INSCHEMAfreight", "GRANTSELECTONTABLESTOinspector"),
            scenario("default function revocation for a user",
                "ALTER DEFAULT PRIVILEGES FOR USER dock_owner REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC",
                "FORUSERdock_owner", "REVOKEEXECUTEONFUNCTIONSFROMPUBLIC"),
            scenario("default routine privilege", "ALTER DEFAULT PRIVILEGES GRANT EXECUTE ON ROUTINES TO loader",
                "GRANTEXECUTEONROUTINESTOloader"),
            scenario("default type privilege", "ALTER DEFAULT PRIVILEGES GRANT USAGE ON TYPES TO inspector",
                "GRANTUSAGEONTYPESTOinspector"),
            scenario("default schema privilege", "ALTER DEFAULT PRIVILEGES GRANT CREATE ON SCHEMAS TO dock_owner",
                "GRANTCREATEONSCHEMASTOdock_owner"),
            scenario("default large-object privilege", "ALTER DEFAULT PRIVILEGES GRANT SELECT ON LARGE OBJECTS TO inspector",
                "GRANTSELECTONLARGEOBJECTSTOinspector")
        );
    }

    @NotNull
    @TestFactory
    @Disabled(STAGED)
    Stream<DynamicTest> recognizesTriggerEventAndExecutionVariants() {
        return Stream.of(
            trigger("multiple trigger events", """
                CREATE TRIGGER crate_events AFTER INSERT OR UPDATE ON freight.crates
                    FOR EACH ROW EXECUTE FUNCTION freight.log_crate()
                """, "INSERTORUPDATE"),
            trigger("deferred constraint trigger", """
                CREATE CONSTRAINT TRIGGER pending_load AFTER INSERT ON crate_assignments
                    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION check_load()
                """, "DEFERRABLEINITIALLYDEFERRED"),
            trigger("nondeferrable constraint trigger with referenced table", """
                CREATE CONSTRAINT TRIGGER assigned_bin AFTER UPDATE ON crates
                    FROM bins NOT DEFERRABLE FOR EACH ROW EXECUTE FUNCTION check_bin()
                """, "FROMbins", "NOTDEFERRABLE"),
            trigger("immediate constraint trigger executing a procedure", """
                CREATE CONSTRAINT TRIGGER ready_crate AFTER INSERT ON loading_queue
                    INITIALLY IMMEDIATE FOR EACH ROW EXECUTE PROCEDURE verify_crate()
                """, "INITIALLYIMMEDIATE", "EXECUTEPROCEDUREverify_crate()"),
            trigger("replace update trigger with predicate and mixed arguments", """
                CREATE OR REPLACE TRIGGER route_change BEFORE UPDATE OF dock_id, cutoff ON freight.routes
                    FOR EACH ROW WHEN (OLD.dock_id IS DISTINCT FROM NEW.dock_id)
                    EXECUTE FUNCTION freight.log_route('dock', 21, revised)
                """, "UPDATEOFdock_id,cutoff", "WHEN(OLD.dock_idISDISTINCTFROMNEW.dock_id)",
                "EXECUTEFUNCTIONfreight.log_route('dock',21,revised)"),
            trigger("instead-of trigger", """
                CREATE TRIGGER incoming_manifest INSTEAD OF INSERT ON freight.manifest_view
                    FOR EACH ROW EXECUTE FUNCTION freight.store_manifest()
                """, "INSTEADOF", "freight.manifest_view"),
            trigger("truncate event without an orientation",
                "CREATE TRIGGER emptied_bin AFTER TRUNCATE ON staging_bins EXECUTE FUNCTION log_empty_bin()", "TRUNCATE"),
            trigger("statement orientation without EACH",
                "CREATE TRIGGER purge_notice AFTER DELETE ON freight.crates FOR STATEMENT EXECUTE FUNCTION notify_purge()",
                "FORSTATEMENT"),
            trigger("two transition tables", """
                CREATE TRIGGER crate_updates AFTER UPDATE ON freight.crates
                    REFERENCING OLD TABLE AS previous_crates NEW TABLE AS changed_crates
                    FOR EACH STATEMENT EXECUTE FUNCTION freight.log_batch()
                """, "OLDTABLEASprevious_crates", "NEWTABLEASchanged_crates", "FOREACHSTATEMENT"),
            trigger("transition table without AS", """
                CREATE TRIGGER crate_inserts AFTER INSERT ON freight.crates REFERENCING NEW TABLE added_crates
                    FOR EACH STATEMENT EXECUTE PROCEDURE freight.handle_batch()
                """, "NEWTABLEadded_crates"),
            trigger("row orientation without EACH", """
                CREATE TRIGGER changed_bin AFTER UPDATE ON crates FOR ROW WHEN (OLD.bin_no <> NEW.bin_no)
                    EXECUTE FUNCTION track_move()
                """, "FORROW", "WHEN(OLD.bin_no<>NEW.bin_no)"),
            trigger("quoted trigger and routine names with an escaped argument", """
                CREATE TRIGGER "Log Shipment" BEFORE DELETE ON "Freight"."Crates" FOR EACH ROW
                    EXECUTE FUNCTION "Freight"."Log Crate"('clerk''s notice')
                """, "\"Log Shipment\"", "\"Freight\".\"Crates\"", "EXECUTEFUNCTION\"Freight\".\"Log Crate\"('clerk''s notice')")
        );
    }

    // PostgreSqlReplicationDdlTest reads replication-ddl.sql one statement per line.
    @NotNull
    @TestFactory
    @Disabled(STAGED)
    Stream<DynamicTest> recognizesPublicationTargetAndActionVariants() {
        return Stream.of(
            scenario("publication without targets", "CREATE PUBLICATION cargo_pending", "CREATEPUBLICATIONcargo_pending"),
            scenario("table list with published operations", """
                CREATE PUBLICATION crate_changes FOR TABLE freight.crates, freight.bins
                    WITH (publish = 'insert, update, delete')
                """, "TABLEfreight.crates,freight.bins", "publish='insert, update, delete'"),
            scenario("ONLY table with a column list and row filter", """
                CREATE PUBLICATION cold_storage FOR TABLE ONLY freight.crates (crate_no, temperature)
                    WHERE (temperature < 6) WITH (publish_via_partition_root = true)
                """, "ONLYfreight.crates(crate_no,temperature)WHERE(temperature<6)", "publish_via_partition_root=true"),
            scenario("current schema publication target", "CREATE PUBLICATION local_changes FOR TABLES IN SCHEMA CURRENT_SCHEMA",
                "TABLESINSCHEMACURRENT_SCHEMA"),
            scenario("consecutive explicit table groups", "CREATE PUBLICATION bin_changes FOR TABLE freight.bins, TABLE archive.bins",
                "TABLEfreight.bins", "TABLEarchive.bins"),
            scenario("partition root option set to off", "CREATE PUBLICATION ungrouped FOR ALL TABLES WITH (publish_via_partition_root = off)",
                "publish_via_partition_root=off"),
            scenario("replace publication targets", "ALTER PUBLICATION crate_changes SET TABLE ONLY freight.crates, TABLES IN SCHEMA archive",
                "TABLEONLYfreight.crates", "TABLESINSCHEMAarchive"),
            scenario("remove a table with descendants", "ALTER PUBLICATION crate_changes DROP TABLE freight.crates *, freight.bins",
                "freight.crates*", "freight.bins"),
            scenario("set publication operations", "ALTER PUBLICATION bin_changes SET (publish = 'delete, truncate')",
                "publish='delete, truncate'"),
            scenario("set publication options with ON and a string", """
                ALTER PUBLICATION bin_changes SET (publish_via_partition_root = on, publish_generated_columns = 'stored')
                """, "publish_via_partition_root=on", "publish_generated_columns='stored'"),
            scenario("change publication owner", "ALTER PUBLICATION bin_changes OWNER TO CURRENT_USER", "OWNERTOCURRENT_USER"),
            scenario("rename publication", "ALTER PUBLICATION bin_changes RENAME TO depot_changes", "RENAMETOdepot_changes"),
            scenario("quoted publication target and filter", """
                CREATE PUBLICATION "Crate Feed" FOR TABLE "Freight"."Crates" ("Crate No") WHERE ("Crate No" > 21)
                """, "\"Crate Feed\"", "\"Freight\".\"Crates\"", "(\"Crate No\")", "WHERE(\"Crate No\">21)")
        );
    }

    @NotNull
    @TestFactory
    @Disabled(STAGED)
    Stream<DynamicTest> recognizesSubscriptionOptionAndActionVariants() {
        return Stream.of(
            scenario("subscription without options",
                "CREATE SUBSCRIPTION depot_feed CONNECTION 'dbname=freight' PUBLICATION crate_changes, bin_changes",
                "CREATESUBSCRIPTIONdepot_feedCONNECTION'dbname=freight'PUBLICATIONcrate_changes,bin_changes"),
            scenario("subscription without slot creation", """
                CREATE SUBSCRIPTION archive_feed CONNECTION 'dbname=freight_archive' PUBLICATION crate_history
                    WITH (enabled = false, create_slot = false, slot_name = NONE)
                """, "create_slot=false"),
            scenario("bare binary option and remote apply setting", """
                CREATE SUBSCRIPTION temperature_feed CONNECTION 'dbname=cold_store' PUBLICATION sensor_changes
                    WITH (binary, copy_data = false, streaming = parallel, synchronous_commit = remote_apply)
                """, "binary", "copy_data=false", "synchronous_commit=remote_apply"),
            scenario("subscription security and delivery options", """
                CREATE SUBSCRIPTION dispatch_feed CONNECTION 'dbname=dispatch' PUBLICATION dispatch_changes
                    WITH (two_phase = true, disable_on_error = true, password_required = true,
                        run_as_owner = false, origin = none, failover = true)
                """, "two_phase=true", "disable_on_error=true", "password_required=true",
                "run_as_owner=false", "origin=none", "failover=true"),
            scenario("streaming and commit options with ON and OFF", """
                CREATE SUBSCRIPTION tracking_feed CONNECTION 'dbname=tracking' PUBLICATION route_changes
                    WITH (streaming = on, synchronous_commit = off)
                """, "streaming=on", "synchronous_commit=off"),
            scenario("quoted and numeric boolean options", """
                CREATE SUBSCRIPTION route_feed CONNECTION 'dbname=routing' PUBLICATION route_changes
                    WITH (binary = 'yes', enabled = 0)
                """, "binary='yes'", "enabled=0"),
            scenario("replace subscription connection", "ALTER SUBSCRIPTION depot_feed CONNECTION 'host=replica.example dbname=freight'",
                "CONNECTION'host=replica.example dbname=freight'"),
            scenario("add one publication without copy",
                "ALTER SUBSCRIPTION depot_feed ADD PUBLICATION dock_changes WITH (copy_data = false)",
                "ADDPUBLICATIONdock_changesWITH(copy_data=false)", "copy_data=false"),
            scenario("drop one publication and refresh without copy",
                "ALTER SUBSCRIPTION depot_feed DROP PUBLICATION crate_changes WITH (refresh = true, copy_data = false)",
                "DROPPUBLICATIONcrate_changesWITH(refresh=true,copy_data=false)", "refresh=true", "copy_data=false"),
            scenario("refresh without options", "ALTER SUBSCRIPTION depot_feed REFRESH PUBLICATION", "REFRESHPUBLICATION"),
            scenario("enable subscription", "ALTER SUBSCRIPTION depot_feed ENABLE", "ENABLE"),
            scenario("disable subscription", "ALTER SUBSCRIPTION depot_feed DISABLE", "DISABLE"),
            scenario("clear subscription slot", "ALTER SUBSCRIPTION depot_feed SET (slot_name = NONE)", "slot_name=NONE"),
            scenario("set streaming, commit, and origin options",
                "ALTER SUBSCRIPTION depot_feed SET (streaming = off, synchronous_commit = local, origin = any)",
                "streaming=off", "synchronous_commit=local", "origin=any"),
            scenario("set binary, two-phase, and failover options",
                "ALTER SUBSCRIPTION depot_feed SET (binary = true, two_phase = false, failover = false)",
                "binary=true", "two_phase=false", "failover=false"),
            scenario("change subscription owner", "ALTER SUBSCRIPTION depot_feed OWNER TO CURRENT_ROLE", "OWNERTOCURRENT_ROLE"),
            scenario("rename subscription", "ALTER SUBSCRIPTION depot_feed RENAME TO yard_feed", "RENAMETOyard_feed")
        );
    }

    @NotNull
    @TestFactory
    Stream<DynamicTest> recognizesStructuredReplicationDdl() {
        return Stream.of(
            replicationScenario("all-table publication with a quoted option name", SQLStandardParser.RULE_createPublicationStatement,
                SQLStandardParser.RULE_publicationWithOptions,
                "CREATE PuBliCaTiOn publication FOR ALL TABLES WITH (\"publish\" = 'insert', publish_via_partition_root = on)",
                "WITH(\"publish\"='insert',publish_via_partition_root=on)"),
            replicationScenario("drop publication tables and schemas", SQLStandardParser.RULE_alterPublicationStatement,
                SQLStandardParser.RULE_publicationDropTargetsAction,
                "ALTER PUBLICATION publication DROP TABLE freight.crates *, TABLES IN SCHEMA CURRENT_SCHEMA, archive",
                "DROPTABLEfreight.crates*,TABLESINSCHEMACURRENT_SCHEMA,archive"),
            replicationScenario("set publication options", SQLStandardParser.RULE_alterPublicationStatement,
                SQLStandardParser.RULE_publicationSetOptionsAction,
                "ALTER PUBLICATION publication SET (publish_generated_columns = stored)",
                "SET(publish_generated_columns=stored)"),
            replicationScenario("subscription with bare and valued options", SQLStandardParser.RULE_createSubscriptionStatement,
                SQLStandardParser.RULE_subscriptionOptions, """
                CREATE SUBSCRIPTION subscription CONNECTION 'dbname=freight' PUBLICATION publication, connection
                    WITH (binary, slot_name = 'NONE', enabled = 0)
                """, "(binary,slot_name='NONE',enabled=0)"),
            replicationScenario("replace subscription publications", SQLStandardParser.RULE_alterSubscriptionStatement,
                SQLStandardParser.RULE_subscriptionPublicationAction,
                "ALTER SUBSCRIPTION subscription SET PUBLICATION publication, refresh WITH (refresh = false)",
                "SETPUBLICATIONpublication,refreshWITH(refresh=false)"),
            replicationScenario("clear the skipped position", SQLStandardParser.RULE_alterSubscriptionStatement,
                SQLStandardParser.RULE_subscriptionSkipOption,
                "ALTER SUBSCRIPTION subscription SKIP (\"LSN\" = NONE)", "\"LSN\"=NONE"),
            scenario("replication keywords remain available as identifiers", SQLStandardParser.RULE_selectStatement,
                "SELECT publication, subscription FROM tables", "publication", "subscription", "tables")
        );
    }

    // PostgreSqlTypeDdlTest reads type-ddl.sql one statement per line.
    @NotNull
    @TestFactory
    @Disabled(STAGED)
    Stream<DynamicTest> recognizesTypeDefinitionAndAlterationVariants() {
        return Stream.of(
            scenario("qualified quoted enum and escaped label",
                "CREATE TYPE freight.\"Crate State\" AS ENUM ('clerk''s hold', 'released')",
                "freight.\"Crate State\"", "ENUM('clerk''s hold','released')"),
            scenario("empty enum", "CREATE TYPE freight.unused_state AS ENUM ()", "ENUM()"),
            scenario("shell type", "CREATE TYPE freight.crate_state", "CREATETYPEfreight.crate_state"),
            scenario("plain composite with type precision",
                "CREATE TYPE freight.crate_measurement AS (label text, dock_no integer, weight numeric(8, 3))",
                "labeltext", "dock_nointeger", "weightnumeric(8,3)"),
            scenario("empty composite", "CREATE TYPE freight.empty_manifest AS ()", "CREATETYPEfreight.empty_manifestAS()"),
            scenario("composite attribute with a time zone",
                "CREATE TYPE freight.load_time AS (departed timestamp with time zone)", "departedtimestampwithtimezone"),
            scenario("range option order and multirange type", """
                CREATE TYPE freight.label_range AS RANGE (SUBTYPE_OPCLASS = pg_catalog.text_ops, SUBTYPE = text,
                    COLLATION = pg_catalog."C", CANONICAL = freight.canonical_label, MULTIRANGE_TYPE_NAME = freight.label_spans)
                """, "SUBTYPE_OPCLASS=pg_catalog.text_ops", "SUBTYPE=text", "COLLATION=pg_catalog.\"C\"",
                "CANONICAL=freight.canonical_label", "MULTIRANGE_TYPE_NAME=freight.label_spans"),
            scenario("insert enum value before another", "ALTER TYPE freight.crate_state ADD VALUE 'held' BEFORE 'released'",
                "ADDVALUE'held'BEFORE'released'"),
            scenario("append enum value", "ALTER TYPE freight.crate_state ADD VALUE 'audited'", "ADDVALUE'audited'"),
            scenario("change type owner", "ALTER TYPE freight.crate_state OWNER TO CURRENT_USER", "OWNERTOCURRENT_USER"),
            scenario("rename type", "ALTER TYPE freight.crate_state RENAME TO shipment_state", "RENAMETOshipment_state"),
            scenario("move type to another schema", "ALTER TYPE freight.crate_state SET SCHEMA archive", "SETSCHEMAarchive"),
            scenario("rename attribute with cascade",
                "ALTER TYPE freight.crate_measurement RENAME ATTRIBUTE label TO barcode CASCADE",
                "RENAMEATTRIBUTElabelTObarcodeCASCADE"),
            scenario("add collated attribute with restrict",
                "ALTER TYPE freight.crate_measurement ADD ATTRIBUTE barcode text COLLATE \"POSIX\" RESTRICT",
                "COLLATE\"POSIX\"", "RESTRICT"),
            scenario("drop attribute with cascade",
                "ALTER TYPE freight.crate_measurement DROP ATTRIBUTE IF EXISTS old_weight CASCADE",
                "DROPATTRIBUTEIFEXISTSold_weightCASCADE"),
            scenario("change attribute data type with restrict",
                "ALTER TYPE freight.crate_measurement ALTER ATTRIBUTE dock_no SET DATA TYPE bigint RESTRICT",
                "ALTERATTRIBUTEdock_noSETDATATYPEbigintRESTRICT"),
            scenario("short TYPE clause in an attribute change",
                "ALTER TYPE freight.crate_measurement ALTER ATTRIBUTE label TYPE varchar(64)",
                "ALTERATTRIBUTElabelTYPEvarchar(64)")
        );
    }

    @NotNull
    @TestFactory
    @Disabled(STAGED)
    Stream<DynamicTest> recognizesDomainConstraintAndActionVariants() {
        return Stream.of(
            scenario("unnamed domain check", "CREATE DOMAIN freight.bin_number AS integer CHECK (VALUE > 200)", "CHECK(VALUE>200)"),
            scenario("explicitly nullable domain", "CREATE DOMAIN freight.dock_number AS integer NULL", "NULL"),
            scenario("multiple unnamed domain checks", """
                CREATE DOMAIN freight.load_ratio AS numeric(6, 3) DEFAULT 1 CHECK (VALUE > 0) CHECK (VALUE < 8)
                """, "numeric(6,3)", "DEFAULT1", "CHECK(VALUE>0)", "CHECK(VALUE<8)"),
            scenario("add unnamed domain check", "ALTER DOMAIN freight.bin_number ADD CHECK (VALUE < 700)", "ADDCHECK(VALUE<700)"),
            scenario("add named domain not-null constraint",
                "ALTER DOMAIN freight.bin_number ADD CONSTRAINT assigned_number NOT NULL",
                "ADDCONSTRAINTassigned_numberNOTNULL"),
            scenario("set a domain's expression default", "ALTER DOMAIN freight.bin_number SET DEFAULT 200 + 5", "SETDEFAULT200+5"),
            scenario("drop domain default", "ALTER DOMAIN freight.bin_number DROP DEFAULT", "DROPDEFAULT"),
            scenario("set domain not null", "ALTER DOMAIN freight.bin_number SET NOT NULL", "SETNOTNULL"),
            scenario("drop domain not null", "ALTER DOMAIN freight.bin_number DROP NOT NULL", "DROPNOTNULL"),
            scenario("drop optional domain constraint with cascade",
                "ALTER DOMAIN freight.bin_number DROP CONSTRAINT IF EXISTS usable_bin CASCADE",
                "DROPCONSTRAINTIFEXISTSusable_binCASCADE"),
            scenario("drop domain constraint with restrict",
                "ALTER DOMAIN freight.bin_number DROP CONSTRAINT usable_bin RESTRICT", "DROPCONSTRAINTusable_binRESTRICT"),
            scenario("rename domain constraint",
                "ALTER DOMAIN freight.bin_number RENAME CONSTRAINT usable_bin TO allocatable_bin",
                "RENAMECONSTRAINTusable_binTOallocatable_bin"),
            scenario("change domain owner", "ALTER DOMAIN freight.bin_number OWNER TO SESSION_USER", "OWNERTOSESSION_USER"),
            scenario("rename domain", "ALTER DOMAIN freight.bin_number RENAME TO storage_number", "RENAMETOstorage_number"),
            scenario("move domain to another schema", "ALTER DOMAIN freight.bin_number SET SCHEMA archive", "SETSCHEMAarchive")
        );
    }

    @NotNull
    @TestFactory
    Stream<DynamicTest> recognizesStructuredTypeAndDomainDdl() {
        return Stream.of(
            scenario("enum definition", SQLStandardParser.RULE_enumTypeDefinition,
                "CREATE TYPE freight.\"Crate State\" AS eNuM ('clerk''s hold', 'released')", "eNuM('clerk''s hold','released')"),
            scenario("collated and array attributes", SQLStandardParser.RULE_compositeTypeDefinition,
                "CREATE TYPE freight.route_note AS (label text COLLATE pg_catalog.\"C\", checkpoints bigint[4][])",
                "labeltextCOLLATEpg_catalog.\"C\"", "bigint[4][]", "[4]", "[]"),
            scenario("range with named options before and after the subtype", SQLStandardParser.RULE_rangeTypeDefinition, """
                CREATE TYPE freight.cost_range AS RANGE (SUBTYPE_OPCLASS = pg_catalog.numeric_ops, SUBTYPE = numeric(8, 3),
                    COLLATION = pg_catalog."C", CANONICAL = freight.canonical_cost,
                    SUBTYPE_DIFF = freight.cost_diff, MULTIRANGE_TYPE_NAME = freight.cost_spans)
                """, "SUBTYPE_OPCLASS=pg_catalog.numeric_ops", "SUBTYPE=numeric(8,3)", "COLLATION=pg_catalog.\"C\"",
                "CANONICAL=freight.canonical_cost", "SUBTYPE_DIFF=freight.cost_diff", "MULTIRANGE_TYPE_NAME=freight.cost_spans"),
            scenario("guarded enum insertion", SQLStandardParser.RULE_typeAddValueAction,
                "ALTER TYPE freight.crate_state ADD VALUE IF NOT EXISTS 'shipped' AFTER 'released'", "AFTER'released'"),
            scenario("enum value rename", SQLStandardParser.RULE_typeRenameValueAction,
                "ALTER TYPE freight.crate_state RENAME VALUE 'held' TO 'reserved'", "RENAMEVALUE'held'TO'reserved'"),
            scenario("mixed attribute changes", SQLStandardParser.RULE_typeAttributeChangeList, """
                ALTER TYPE freight.route_note ADD ATTRIBUTE summary text COLLATE "C" RESTRICT,
                    DROP ATTRIBUTE IF EXISTS old_code CASCADE, ALTER ATTRIBUTE weight SET DATA TYPE numeric(8, 3)
                """, "ADDATTRIBUTEsummarytextCOLLATE\"C\"RESTRICT", "DROPATTRIBUTEIFEXISTSold_codeCASCADE",
                "ALTERATTRIBUTEweightSETDATATYPEnumeric(8,3)"),
            scenario("domain without AS and with a default and constraints", SQLStandardParser.RULE_createDomainStatement, """
                CREATE DOMAIN freight.route_code text COLLATE "C" DEFAULT 'pending'
                    NULL CONSTRAINT nonblank CHECK (VALUE <> '')
                """, "COLLATE\"C\"", "DEFAULT'pending'", "NULL", "CONSTRAINTnonblankCHECK(VALUE<>'')"),
            scenario("domain check with deferred validation", SQLStandardParser.RULE_domainAddConstraintAction,
                "ALTER DOMAIN freight.route_code ADD CONSTRAINT max_code CHECK (length(VALUE) < 40) NOT VALID",
                "CHECK(length(VALUE)<40)", "NOTVALID"),
            scenario("domain constraint validation", SQLStandardParser.RULE_domainValidateConstraintAction,
                "ALTER DOMAIN freight.route_code VALIDATE CONSTRAINT max_code", "VALIDATECONSTRAINTmax_code"),
            scenario("typed table remains a table definition", SQLStandardParser.RULE_typedTableColumnOverride,
                "CREATE TABLE freight.route_notes OF freight.route_note (label WITH OPTIONS NOT NULL)", "NOTNULL"),
            scenario("generic alter retains table modifiers", SQLStandardParser.RULE_alterTableStatement,
                "ALTER ONLINE TABLE freight.route_notes ADD COLUMN rank_no bigint", "ADDCOLUMNrank_nobigint")
        );
    }

    @NotNull
    @TestFactory
    Stream<DynamicTest> recognizesStructuredExtensionDdl() {
        return Stream.of(
            extensionScenario("extension creation options", SQLStandardParser.RULE_extensionOptions,
                "CREATE EXTENSION IF NOT EXISTS freight_tools WITH VERSION '4.3' SCHEMA freight CASCADE",
                "WITHVERSION'4.3'SCHEMAfreightCASCADE"),
            extensionScenario("extension update to an identifier version", SQLStandardParser.RULE_extensionUpdateAction,
                "ALTER EXTENSION freight_tools UPDATE TO release_four", "UPDATETOrelease_four"),
            extensionScenario("extension schema change", SQLStandardParser.RULE_extensionSetSchemaAction,
                "ALTER EXTENSION freight_tools SET SCHEMA archive", "SETSCHEMAarchive"),
            extensionScenario("text search template member", SQLStandardParser.RULE_extensionNamedMember,
                "ALTER EXTENSION freight_tools DROP TEXT SEARCH TEMPLATE freight.codes", "TEXTSEARCHTEMPLATEfreight.codes"),
            extensionScenario("function member with argument modes", SQLStandardParser.RULE_extensionRoutineMember, """
                ALTER EXTENSION freight_tools ADD FUNCTION freight.pack(IN crate_no bigint, OUT code text, VARIADIC notes text[])
                """, "FUNCTIONfreight.pack(INcrate_nobigint,OUTcodetext,VARIADICnotestext[])"),
            extensionScenario("aggregate member with star signature", SQLStandardParser.RULE_extensionAggregateSignature,
                "ALTER EXTENSION freight_tools ADD AGGREGATE freight.count_crates(*)", "(*)"),
            extensionScenario("aggregate member with ordered-set signature", SQLStandardParser.RULE_extensionAggregateOrderBy,
                "ALTER EXTENSION freight_tools ADD AGGREGATE freight.estimate_weight(numeric ORDER BY numeric)", "ORDERBYnumeric"),
            extensionScenario("cast member", SQLStandardParser.RULE_extensionCastMember,
                "ALTER EXTENSION freight_tools ADD CAST (text AS freight.barcode)", "CAST(textASfreight.barcode)"),
            extensionScenario("transform member", SQLStandardParser.RULE_extensionTransformMember,
                "ALTER EXTENSION freight_tools ADD TRANSFORM FOR freight.barcode LANGUAGE plpython3u",
                "TRANSFORMFORfreight.barcodeLANGUAGEplpython3u"),
            extensionScenario("operator family access method", SQLStandardParser.RULE_extensionOperatorAccessMethod,
                "ALTER EXTENSION freight_tools ADD OPERATOR FAMILY freight.crate_ops USING hash", "USINGhash"),
            extensionScenario("qualified unary operator member", SQLStandardParser.RULE_extensionOperatorMember,
                "ALTER EXTENSION freight_tools ADD OPERATOR freight.- (NONE, bigint)", "OPERATORfreight.-(NONE,bigint)"),
            extensionScenario("operator split by the default lexer", SQLStandardParser.RULE_extensionOperatorSymbol,
                "ALTER EXTENSION freight_tools ADD OPERATOR ?& (jsonb, text[])", "?&")
        );
    }

    @NotNull
    @TestFactory
    @Disabled(STAGED)
    Stream<DynamicTest> recognizesExtensionOptionsAndObjectMembers() {
        return Stream.of(
            scenario("extension without options", "CREATE EXTENSION freight_tools", "CREATEEXTENSIONfreight_tools"),
            scenario("explicit WITH before schema",
                "CREATE EXTENSION IF NOT EXISTS freight_tools WITH SCHEMA freight", "WITHSCHEMAfreight"),
            scenario("identifier extension version", "CREATE EXTENSION freight_tools WITH VERSION release_four",
                "VERSIONrelease_four"),
            scenario("update to the default version", "ALTER EXTENSION freight_tools UPDATE", "ALTEREXTENSIONfreight_toolsUPDATE"),
            scenario("update to a string version", "ALTER EXTENSION freight_tools UPDATE TO '4.3'", "UPDATETO'4.3'"),
            scenario("add table member", "ALTER EXTENSION freight_tools ADD TABLE freight.container_rules", "TABLEfreight.container_rules"),
            scenario("drop view member", "ALTER EXTENSION freight_tools DROP VIEW freight.route_summary", "VIEWfreight.route_summary"),
            scenario("add materialized view member", "ALTER EXTENSION freight_tools ADD MATERIALIZED VIEW freight.route_cache",
                "MATERIALIZEDVIEWfreight.route_cache"),
            scenario("add foreign table member", "ALTER EXTENSION freight_tools ADD FOREIGN TABLE freight.remote_bins",
                "FOREIGNTABLEfreight.remote_bins"),
            scenario("drop function without a signature", "ALTER EXTENSION freight_tools DROP FUNCTION freight.open_bin",
                "FUNCTIONfreight.open_bin"),
            scenario("add procedure with empty signature", "ALTER EXTENSION freight_tools ADD PROCEDURE freight.load_manifest()",
                "PROCEDUREfreight.load_manifest()"),
            scenario("add routine with multiword argument types", """
                ALTER EXTENSION freight_tools ADD ROUTINE freight.estimate(double precision, timestamp with time zone)
                """, "ROUTINEfreight.estimate(doubleprecision,timestampwithtimezone)"),
            scenario("add aggregate with regular argument types",
                "ALTER EXTENSION freight_tools ADD AGGREGATE freight.total_weight(numeric)", "AGGREGATEfreight.total_weight(numeric)"),
            scenario("add type member", "ALTER EXTENSION freight_tools ADD TYPE freight.crate_state", "TYPEfreight.crate_state"),
            scenario("add domain member", "ALTER EXTENSION freight_tools ADD DOMAIN freight.bin_number", "DOMAINfreight.bin_number"),
            scenario("add collation member", "ALTER EXTENSION freight_tools ADD COLLATION freight.local_labels",
                "COLLATIONfreight.local_labels"),
            scenario("add text search configuration member", "ALTER EXTENSION freight_tools ADD TEXT SEARCH CONFIGURATION freight.codes",
                "TEXTSEARCHCONFIGURATIONfreight.codes"),
            scenario("add text search dictionary member", "ALTER EXTENSION freight_tools ADD TEXT SEARCH DICTIONARY freight.labels",
                "TEXTSEARCHDICTIONARYfreight.labels"),
            scenario("add operator class member specifying an access method",
                "ALTER EXTENSION freight_tools ADD OPERATOR CLASS freight.bin_ops USING btree",
                "OPERATORCLASSfreight.bin_opsUSINGbtree"),
            scenario("add access method member", "ALTER EXTENSION freight_tools ADD ACCESS METHOD crate_index",
                "ACCESSMETHODcrate_index"),
            scenario("add foreign data wrapper member", "ALTER EXTENSION freight_tools ADD FOREIGN DATA WRAPPER crate_fdw",
                "FOREIGNDATAWRAPPERcrate_fdw"),
            scenario("add event trigger member", "ALTER EXTENSION freight_tools ADD EVENT TRIGGER route_install", "EVENTTRIGGERroute_install"),
            scenario("add procedural language member", "ALTER EXTENSION freight_tools ADD PROCEDURAL LANGUAGE plpgsql",
                "PROCEDURALLANGUAGEplpgsql"),
            scenario("add qualified binary operator", "ALTER EXTENSION freight_tools ADD OPERATOR freight.&& (bigint, bigint)",
                "OPERATORfreight.&&(bigint,bigint)"),
            scenario("drop unqualified binary operator", "ALTER EXTENSION freight_tools DROP OPERATOR = (freight.barcode, freight.barcode)",
                "OPERATOR=(freight.barcode,freight.barcode)"),
            scenario("add unary operator with absent left argument", "ALTER EXTENSION freight_tools ADD OPERATOR - (NONE, bigint)",
                "OPERATOR-(NONE,bigint)")
        );
    }

    @NotNull
    private static DynamicTest extensionScenario(@NotNull String name, int rule, @NotNull String sql, @NotNull String span) {
        return DynamicTest.dynamicTest(name, () -> {
            var statement = SQLStandardParityAssertions.onlyRule(
                SQLStandardParityAssertions.parse(sql), SQLStandardParser.RULE_extensionDdlStatement);
            Assertions.assertEquals(span, SQLStandardParityAssertions.onlyRule(statement, rule).getText());
        });
    }

    @NotNull
    private static DynamicTest replicationScenario(
        @NotNull String name,
        int statementRule,
        int rule,
        @NotNull String sql,
        @NotNull String span
    ) {
        return DynamicTest.dynamicTest(name, () -> {
            var statement = SQLStandardParityAssertions.onlyRule(SQLStandardParityAssertions.parse(sql), statementRule);
            Assertions.assertEquals(span, SQLStandardParityAssertions.onlyRule(statement, rule).getText());
        });
    }

    @NotNull
    private static DynamicTest trigger(@NotNull String name, @NotNull String sql, @NotNull String... spans) {
        return scenario(name, SQLStandardParser.RULE_createTriggerStatement, sql, spans);
    }

    @NotNull
    private static DynamicTest scenario(@NotNull String name, @NotNull String sql, @NotNull String... spans) {
        return scenario(name, SQLStandardParser.RULE_sqlQueryBody, sql, spans);
    }

    @NotNull
    private static DynamicTest scenario(@NotNull String name, int rule, @NotNull String sql, @NotNull String... spans) {
        return DynamicTest.dynamicTest(name, () -> {
            var statement = SQLStandardParityAssertions.onlyRule(SQLStandardParityAssertions.parse(sql), rule);
            Assertions.assertTrue(
                Trees.findAllRuleNodes(statement, SQLStandardParser.RULE_anyWordsWithProperty).isEmpty(),
                statement::getText
            );
            for (String span : spans) {
                SQLStandardParityAssertions.assertRuleSpan(statement, span);
            }
        });
    }
}
