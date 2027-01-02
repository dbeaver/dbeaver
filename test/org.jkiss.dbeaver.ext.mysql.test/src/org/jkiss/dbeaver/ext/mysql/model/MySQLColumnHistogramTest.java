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
package org.jkiss.dbeaver.ext.mysql.model;

import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.time.Instant;

/**
 * Unit tests for {@link MySQLColumnHistogram#parse}: cardinality and skew of singleton and equi-height histograms.
 */
public class MySQLColumnHistogramTest extends DBeaverUnitTest {

    private static final double DELTA = 1e-9;

    @Test
    public void singletonUniformHistogram() {
        MySQLColumnHistogram stats = MySQLColumnHistogram.parse("""
            {"buckets": [[1, 0.25], [2, 0.5], [3, 0.75], [4, 1.0]], "null-values": 0.0,
             "histogram-type": "singleton", "number-of-buckets-specified": 100}""");
        Assertions.assertNotNull(stats);
        Assertions.assertEquals(4, stats.cardinality());
        Assertions.assertEquals(1.0, stats.skew(), DELTA);
    }

    @Test
    public void singletonSkewedHistogramWithNulls() {
        // Non-NULL rows are 90%; value frequencies are 0.1, 0.1 and 0.7, the average is 0.3
        MySQLColumnHistogram stats = MySQLColumnHistogram.parse("""
            {"buckets": [["base64:type254:YQ==", 0.1], ["base64:type254:Yg==", 0.2], ["base64:type254:Yw==", 0.9]],
             "null-values": 0.1, "histogram-type": "singleton"}""");
        Assertions.assertNotNull(stats);
        Assertions.assertEquals(3, stats.cardinality());
        Assertions.assertEquals(0.7 / 0.3, stats.skew(), DELTA);
    }

    @Test
    public void equiHeightHistogram() {
        // Per-value frequencies are 0.05, 0.4 and 0.1/89; 100 distinct values, the average is 0.01
        MySQLColumnHistogram stats = MySQLColumnHistogram.parse("""
            {"buckets": [[1, 10, 0.5, 10], [11, 11, 0.9, 1], [12, 100, 1.0, 89]],
             "null-values": 0.0, "histogram-type": "equi-height"}""");
        Assertions.assertNotNull(stats);
        Assertions.assertEquals(100, stats.cardinality());
        Assertions.assertEquals(40.0, stats.skew(), DELTA);
    }

    @Test
    public void allNullColumnHistogram() {
        // Real histogram of a column which has only NULLs (MySQL 8.4)
        MySQLColumnHistogram stats = MySQLColumnHistogram.parse("""
            {"buckets": [], "data-type": "string", "auto-update": true, "null-values": 1.0, "collation-id": 255,
             "last-updated": "2026-12-17 13:34:02.487125", "sampling-rate": 0.3795469727333455,
             "histogram-type": "singleton", "number-of-buckets-specified": 100}""");
        Assertions.assertNotNull(stats);
        Assertions.assertEquals(0, stats.cardinality());
        Assertions.assertNull(stats.skew());
        Assertions.assertEquals(1.0, stats.nullFraction(), DELTA);
        Assertions.assertEquals(0, stats.bucketCount());
    }

    @Test
    public void histogramAttributes() {
        MySQLColumnHistogram stats = MySQLColumnHistogram.parse("""
            {"buckets": [["base64:type254:QQ==", 0.7], ["base64:type254:Qg==", 0.9], ["base64:type254:Qw==", 1.0]],
             "data-type": "string", "auto-update": false, "null-values": 0.0, "collation-id": 255,
             "last-updated": "2026-12-17 12:22:09.272683", "sampling-rate": 1.0,
             "histogram-type": "singleton", "number-of-buckets-specified": 16}""");
        Assertions.assertNotNull(stats);
        Assertions.assertEquals(MySQLColumnHistogram.HISTOGRAM_TYPE_SINGLETON, stats.type());
        Assertions.assertEquals(3, stats.bucketCount());
        Assertions.assertEquals(16, stats.specifiedBuckets());
        Assertions.assertEquals(1.0, stats.samplingRate(), DELTA);
        Assertions.assertEquals(Boolean.FALSE, stats.autoUpdate());
        // last-updated is in UTC
        Assertions.assertEquals(
            Instant.parse("2026-12-17T12:22:09.272Z"),
            stats.lastUpdated().toInstant());
    }

    @Test
    public void histogramWithoutOptionalAttributes() {
        // MySQL 8.0 has no auto-update attribute
        MySQLColumnHistogram stats = MySQLColumnHistogram.parse("""
            {"buckets": [[1, 1.0]], "histogram-type": "singleton"}""");
        Assertions.assertNotNull(stats);
        Assertions.assertNull(stats.autoUpdate());
        Assertions.assertNull(stats.specifiedBuckets());
        Assertions.assertNull(stats.samplingRate());
        Assertions.assertNull(stats.lastUpdated());
        Assertions.assertEquals(0.0, stats.nullFraction(), DELTA);
    }

    @Test
    public void unknownHistogram() {
        Assertions.assertNull(MySQLColumnHistogram.parse("""
            {"buckets": [[1, 1.0]], "histogram-type": "unknown"}"""));
        Assertions.assertNull(MySQLColumnHistogram.parse("[]"));
    }
}
