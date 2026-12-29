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

import org.jkiss.code.NotNull;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.stream.Stream;

class SQLStandardPostgreSqlDdlBoundaryParityTest {
    private static final String STAGED = "Parity scenarios are staged while grammar work is in progress";

    @NotNull
    @TestFactory
    Stream<DynamicTest> rejectsMalformedStructuredRoleDdl() {
        return boundaries(
            suffix("CREATE OR REPLACE ROLE freight_monitor COMMENT =", " 'read access'", ""),
            suffix("CREATE ROLE freight_monitor WITH", " NOLOGIN", ""),
            suffix("CREATE ROLE freight_monitor NOLOGIN", "", " unexpected_option"),
            suffix("CREATE ROLE freight_monitor CONNECTION LIMIT", " +5", ""),
            suffix("CREATE USER manifest_clerk ENCRYPTED PASSWORD", " NULL", ""),
            suffix("CREATE ROLE yard_dispatcher VALID UNTIL ", "'infinity'", "infinity"),
            suffix("ALTER ROLE ALL IN DATABASE freight_ops ", "RESET ALL", "NOLOGIN"),
            suffix("ALTER ROLE yard_dispatcher ", "NOINHERIT", "IN GROUP late_shift"),
            suffix("ALTER GROUP late_shift ", "ADD USER manifest_clerk", "SET search_path TO freight")
        );
    }

    @NotNull
    @TestFactory
    @Disabled(STAGED)
    Stream<DynamicTest> rejectsIncompleteRoleOptionsAndInvalidRoleTargets() {
        return boundaries(
            changed("CREATE ROLE dispatch_reader", "CREATE OR REPLACE ROLE dispatch_reader"),
            suffix("CREATE ROLE dispatch_reader WITH ", "LOGIN", ""),
            suffix("CREATE ROLE dispatch_reader CONNECTION ", "LIMIT 24", "24"),
            suffix("CREATE ROLE dispatch_reader PASSWORD", " 'dispatch-example'", ""),
            changed("ALTER ROLE ALL SET statement_timeout TO 41", "ALTER ROLE ALL LOGIN"),
            suffix("ALTER ROLE dispatch_reader IN DATABASE dispatch_data ", "SET statement_timeout TO 41", "LOGIN"),
            suffix("ALTER ROLE dispatch_reader ", "INHERIT", "IN ROLE dispatch_team"),
            suffix("ALTER GROUP dispatch_team ", "ADD USER dispatch_reader", "LOGIN")
        );
    }

    @NotNull
    @TestFactory
    @Disabled(STAGED)
    Stream<DynamicTest> rejectsMisplacedPrivilegeDirectionsAndOptions() {
        return boundaries(
            suffix("GRANT SELECT ON parcels ", "TO dispatch_reader", "FROM dispatch_reader"),
            suffix("REVOKE SELECT ON parcels ", "FROM dispatch_reader", "TO dispatch_reader"),
            changed("GRANT SELECT (parcel_no) ON parcels TO dispatch_reader", "GRANT SELECT () ON parcels TO dispatch_reader"),
            suffix("GRANT SELECT ON parcels TO dispatch_reader WITH ", "GRANT OPTION", "ADMIN OPTION"),
            suffix("GRANT dispatch_team TO dispatch_reader WITH ", "ADMIN OPTION", "GRANT OPTION"),
            changed("REVOKE GRANT OPTION FOR SELECT ON parcels FROM dispatch_reader",
                "REVOKE ADMIN OPTION FOR SELECT ON parcels FROM dispatch_reader"),
            suffix("ALTER DEFAULT PRIVILEGES GRANT SELECT ON TABLE", "S TO dispatch_reader", " parcels TO dispatch_reader"),
            suffix("ALTER DEFAULT PRIVILEGES GRANT SELECT ON TABLES TO dispatch_reader", "", " GRANTED BY dispatch_owner")
        );
    }

    @NotNull
    @TestFactory
    @Disabled(STAGED)
    Stream<DynamicTest> rejectsInvalidTriggerArgumentsAndTimingCombinations() {
        return boundaries(
            suffix("CREATE TRIGGER notify_departure BEFORE INSERT ON parcels FOR EACH ROW EXECUTE FUNCTION report_load(",
                "17)", "parcel_no * 4)"),
            changed("CREATE CONSTRAINT TRIGGER notify_departure AFTER INSERT ON parcels FOR EACH ROW EXECUTE FUNCTION report_load()",
                "CREATE CONSTRAINT TRIGGER notify_departure BEFORE INSERT ON parcels FOR EACH ROW EXECUTE FUNCTION report_load()"),
            changed("CREATE CONSTRAINT TRIGGER notify_departure AFTER INSERT ON parcels DEFERRABLE " +
                    "FOR EACH ROW EXECUTE FUNCTION report_load()",
                "CREATE TRIGGER notify_departure AFTER INSERT ON parcels DEFERRABLE EXECUTE FUNCTION report_load()"),
            changed("CREATE CONSTRAINT TRIGGER notify_departure AFTER INSERT ON parcels FOR EACH ROW EXECUTE FUNCTION report_load()",
                "CREATE OR REPLACE CONSTRAINT TRIGGER notify_departure AFTER INSERT ON parcels FOR EACH ROW EXECUTE FUNCTION report_load()")
        );
    }

    @NotNull
    @TestFactory
    @Disabled(STAGED)
    Stream<DynamicTest> rejectsIncompleteReplicationTargetsAndIncorrectClauses() {
        return boundaries(
            suffix("ALTER SUBSCRIPTION dispatch_sync SKIP (", "lsn = '0/1234')", "lsn)"),
            suffix("ALTER SUBSCRIPTION dispatch_sync SKIP (", "lsn = '0/1234')", "copy_data = true)"),
            changed("CREATE PUBLICATION parcel_stream", "CREATE OR REPLACE PUBLICATION parcel_stream"),
            changed("CREATE SUBSCRIPTION dispatch_sync CONNECTION 'dbname=freight' PUBLICATION parcel_stream",
                "CREATE OR REPLACE SUBSCRIPTION dispatch_sync CONNECTION 'dbname=freight' PUBLICATION parcel_stream"),
            suffix("CREATE PUBLICATION parcel_stream FOR TABLE", " parcels", ""),
            suffix("CREATE PUBLICATION parcel_stream FOR TABLE parcels (", "parcel_no)", ")"),
            suffix("CREATE PUBLICATION parcel_stream FOR TABLE parcels WHERE ", "(parcel_no > 21)", "parcel_no > 21"),
            suffix("CREATE PUBLICATION parcel_stream FOR TABLE ONLY parcels", "", " *"),
            suffix("ALTER PUBLICATION parcel_stream DROP TABLE parcels", "", " (parcel_no)"),
            suffix("ALTER PUBLICATION parcel_stream DROP TABLE parcels", "", " WHERE (parcel_no > 21)"),
            changed("CREATE SUBSCRIPTION dispatch_sync CONNECTION 'dbname=freight' PUBLICATION parcel_stream",
                "CREATE SUBSCRIPTION dispatch_sync PUBLICATION parcel_stream"),
            suffix("CREATE SUBSCRIPTION dispatch_sync CONNECTION 'dbname=freight' PUBLICATION", " parcel_stream", ""),
            suffix("ALTER SUBSCRIPTION dispatch_sync SET (", "enabled = false)", ")"),
            suffix("CREATE PUBLICATION parcel_stream WITH (", "publish = 'insert')", "custom_option = true)")
        );
    }

    @NotNull
    @TestFactory
    Stream<DynamicTest> rejectsMalformedStructuredReplicationDdl() {
        return boundaries(
            changed("CREATE PUBLICATION parcel_stream", "CREATE OR REPLACE PUBLICATION parcel_stream"),
            suffix("CREATE PUBLICATION parcel_stream FOR TABLE ONLY parcels", "", " *"),
            suffix("ALTER PUBLICATION parcel_stream DROP TABLE parcels", "", " (parcel_no)"),
            suffix("ALTER PUBLICATION parcel_stream ", "ADD TABLE parcels", "TABLE parcels"),
            suffix("CREATE PUBLICATION parcel_stream WITH (", "publish = 'insert')", "custom_option = true)"),
            suffix("CREATE SUBSCRIPTION dispatch_sync CONNECTION 'dbname=freight' PUBLICATION", " parcel_stream", ""),
            suffix("ALTER SUBSCRIPTION dispatch_sync SET (", "enabled = false)", "publish = 'insert')"),
            suffix("ALTER SUBSCRIPTION dispatch_sync SKIP (", "lsn = NONE)", "lsn)"),
            suffix("ALTER SUBSCRIPTION dispatch_sync SKIP (lsn = NONE", ")", ", copy_data = false)"),
            suffix("ALTER SUBSCRIPTION dispatch_sync ENABLE", "", " unexpected")
        );
    }

    @NotNull
    @TestFactory
    Stream<DynamicTest> rejectsMalformedStructuredTypeAndDomainDdl() {
        return boundaries(
            suffix("CREATE TYPE cost_range AS RANGE (CANONICAL = normalize_cost", ", SUBTYPE = numeric)", ")"),
            suffix("CREATE TYPE cost_range AS RANGE (SUBTYPE = numeric", ")", ", BAD_OPTION = normalize_cost)"),
            suffix("CREATE TYPE crate_state AS ENUM (", "'held')", "held)"),
            suffix("ALTER TYPE crate_state ADD VALUE 'held' AFTER ", "'released'", ""),
            suffix("ALTER TYPE route_note DROP ATTRIBUTE old_code, ADD ", "ATTRIBUTE rank_no bigint", "VALUE 'held'"),
            suffix("CREATE DOMAIN route_code text CHECK (", "VALUE <> '')", ")"),
            changed("CREATE DOMAIN route_code text DEFAULT 'held'", "CREATE DOMAIN route_code text DEFAULT ON NULL 'held'"),
            suffix("ALTER DOMAIN route_code ADD CONSTRAINT usable ", "NOT NULL", "NULL"),
            changed("ALTER DOMAIN route_code ADD CHECK (VALUE <> '') NOT VALID",
                "ALTER DOMAIN route_code ADD NOT NULL NOT VALID"),
            changed("ALTER DOMAIN route_code SET SCHEMA freight", "ALTER DOMAIN route_code TABLE freight")
        );
    }

    @NotNull
    @TestFactory
    @Disabled(STAGED)
    Stream<DynamicTest> rejectsInvalidTypeAndDomainDefinitions() {
        return boundaries(
            changed("CREATE TYPE load_state AS ENUM ('ready')", "CREATE OR REPLACE TYPE load_state AS ENUM ('ready')"),
            changed("CREATE DOMAIN parcel_size AS BIGINT", "CREATE OR REPLACE DOMAIN parcel_size AS BIGINT"),
            suffix("CREATE TYPE size_range AS RANGE (", "SUBTYPE = BIGINT)", "BAD_OPTION = BIGINT)"),
            suffix("CREATE TYPE size_range AS RANGE (", "SUBTYPE = BIGINT)", "CANONICAL = normalize_size)"),
            suffix("ALTER TYPE load_state ADD VALUE ", "'closed'", "closed"),
            suffix("ALTER TYPE load_attributes ADD ATTRIBUTE bay_no", " BIGINT", ""),
            suffix("CREATE DOMAIN parcel_size AS BIGINT CHECK (", "VALUE > 21)", ")"),
            suffix("ALTER DOMAIN parcel_size ADD ", "CHECK (VALUE > 21)", "NULL"),
            suffix("ALTER DOMAIN parcel_size ADD ", "CHECK (VALUE > 21) NOT VALID", "NOT NULL NOT VALID")
        );
    }

    @NotNull
    @TestFactory
    Stream<DynamicTest> rejectsMalformedStructuredExtensionDdl() {
        return boundaries(
            changed("CREATE EXTENSION depot_tools", "CREATE OR REPLACE EXTENSION depot_tools"),
            changed("CREATE EXTENSION depot_tools", "CREATE EXTENSION depot_tools FUNCTION load_manifest()"),
            suffix("CREATE EXTENSION depot_tools ", "VERSION '2.7'", "FROM '2.7'"),
            suffix("ALTER EXTENSION depot_tools UPDATE TO ", "'2.7'", ""),
            changed("ALTER EXTENSION depot_tools ADD TABLE logistics.parcels", "ALTER EXTENSION depot_tools TABLE logistics.parcels"),
            suffix("ALTER EXTENSION depot_tools ADD ", "TABLE logistics.parcels", "UNKNOWN logistics.parcels"),
            suffix("ALTER EXTENSION depot_tools ADD TABLE logistics.parcels", "", " USING btree"),
            suffix("ALTER EXTENSION depot_tools ADD FUNCTION parcel_weight(", "BIGINT)", "*)"),
            suffix("ALTER EXTENSION depot_tools ADD FUNCTION parcel_weight(", "BIGINT)", "BIGINT ORDER BY BIGINT)"),
            suffix("ALTER EXTENSION depot_tools ADD AGGREGATE largest_parcel", "(BIGINT)", ""),
            suffix("ALTER EXTENSION depot_tools ADD OPERATOR CLASS logistics.parcel_ops", " USING btree", ""),
            suffix("ALTER EXTENSION depot_tools ADD OPERATOR + (bigint", ", bigint)", ")")
        );
    }

    @NotNull
    private static Boundary changed(@NotNull String control, @NotNull String invalid) {
        return new Boundary(control, invalid);
    }

    @NotNull
    private static Boundary suffix(@NotNull String prefix, @NotNull String valid, @NotNull String invalid) {
        return changed(prefix + valid, prefix + invalid);
    }

    @NotNull
    private static Stream<DynamicTest> boundaries(@NotNull Boundary... cases) {
        return Stream.of(cases).map(test -> DynamicTest.dynamicTest(test.invalid(), () -> {
            SQLStandardParityAssertions.parse(test.control());
            Assertions.assertThrows(AssertionError.class, () -> SQLStandardParityAssertions.parse(test.invalid()));
        }));
    }

    private record Boundary(@NotNull String control, @NotNull String invalid) {
    }
}
