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

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoField;
import java.util.Date;

/**
 * Column histogram (MySQL 8+, information_schema.COLUMN_STATISTICS.HISTOGRAM) and statistics derived from it.
 *
 * @param type             histogram type: singleton or equi-height
 * @param bucketCount      number of buckets MySQL created
 * @param specifiedBuckets number of buckets requested in ANALYZE TABLE, null if unknown
 * @param nullFraction     fraction of NULL values (0..1)
 * @param samplingRate     fraction of rows read to build the histogram (0..1), null if unknown
 * @param lastUpdated      time the histogram was built, null if unknown
 * @param autoUpdate       whether ANALYZE TABLE rebuilds the histogram automatically, null before MySQL 8.4
 * @param cardinality      estimated number of distinct non-NULL values
 * @param skew             ratio of the most frequent value's frequency to the average value frequency
 *                         (1.0 means a uniform distribution), null if the column has no non-NULL values
 */
public record MySQLColumnHistogram(
    @NotNull String type,
    int bucketCount,
    @Nullable Integer specifiedBuckets,
    double nullFraction,
    @Nullable Double samplingRate,
    @Nullable Date lastUpdated,
    @Nullable Boolean autoUpdate,
    long cardinality,
    @Nullable Double skew
) {

    public static final String HISTOGRAM_TYPE_SINGLETON = "singleton";
    public static final String HISTOGRAM_TYPE_EQUI_HEIGHT = "equi-height";

    private static final String ATTR_HISTOGRAM_TYPE = "histogram-type";
    private static final String ATTR_BUCKETS = "buckets";
    private static final String ATTR_SPECIFIED_BUCKETS = "number-of-buckets-specified";
    private static final String ATTR_NULL_VALUES = "null-values";
    private static final String ATTR_SAMPLING_RATE = "sampling-rate";
    private static final String ATTR_LAST_UPDATED = "last-updated";
    private static final String ATTR_AUTO_UPDATE = "auto-update";

    // "2026-12-17 12:22:09.272368", in UTC
    private static final DateTimeFormatter LAST_UPDATED_FORMAT = new DateTimeFormatterBuilder()
        .appendPattern("yyyy-MM-dd HH:mm:ss")
        .optionalStart()
        .appendFraction(ChronoField.MICRO_OF_SECOND, 0, 6, true)
        .optionalEnd()
        .toFormatter();

    /**
     * Parses histogram JSON and calculates cardinality and skew.
     * <p>
     * Bucket layouts:
     * <ul>
     *     <li>singleton: [value, cumulative_frequency] - one bucket per distinct value</li>
     *     <li>equi-height: [lower, upper, cumulative_frequency, num_distinct]</li>
     * </ul>
     * Frequencies are cumulative fractions of all table rows (NULLs are excluded), so the frequency of
     * a bucket is the difference with the previous bucket. For equi-height histograms the per-value
     * frequency of a bucket is its frequency divided by its number of distinct values (values are assumed
     * to be uniform inside a bucket), so the skew is a lower bound there.
     * <p>
     * A column which has only NULL values has a histogram without buckets: its cardinality is 0 and its skew is null.
     *
     * @return histogram or null if the JSON has an unknown format
     */
    @Nullable
    public static MySQLColumnHistogram parse(@NotNull String histogramJson) {
        JsonElement root = JsonParser.parseString(histogramJson);
        if (!root.isJsonObject()) {
            return null;
        }
        JsonObject histogram = root.getAsJsonObject();
        if (!histogram.has(ATTR_HISTOGRAM_TYPE) || !histogram.has(ATTR_BUCKETS)) {
            return null;
        }
        String type = histogram.get(ATTR_HISTOGRAM_TYPE).getAsString();
        boolean singleton;
        if (HISTOGRAM_TYPE_SINGLETON.equals(type)) {
            singleton = true;
        } else if (HISTOGRAM_TYPE_EQUI_HEIGHT.equals(type)) {
            singleton = false;
        } else {
            return null;
        }
        JsonArray buckets = histogram.getAsJsonArray(ATTR_BUCKETS);

        long cardinality = 0;
        double maxValueFrequency = 0;
        double prevCumulativeFrequency = 0;
        for (JsonElement bucketElement : buckets) {
            JsonArray bucket = bucketElement.getAsJsonArray();
            double cumulativeFrequency = bucket.get(singleton ? 1 : 2).getAsDouble();
            long distinctValues = singleton ? 1 : bucket.get(3).getAsLong();
            double bucketFrequency = cumulativeFrequency - prevCumulativeFrequency;
            prevCumulativeFrequency = cumulativeFrequency;
            if (distinctValues <= 0) {
                continue;
            }
            cardinality += distinctValues;
            maxValueFrequency = Math.max(maxValueFrequency, bucketFrequency / distinctValues);
        }
        // The last cumulative frequency is the fraction of non-NULL rows
        Double skew = null;
        if (cardinality > 0 && prevCumulativeFrequency > 0) {
            double avgValueFrequency = prevCumulativeFrequency / cardinality;
            skew = maxValueFrequency / avgValueFrequency;
        }

        Double nullFraction = getDouble(histogram, ATTR_NULL_VALUES);
        JsonElement specifiedBuckets = histogram.get(ATTR_SPECIFIED_BUCKETS);
        JsonElement autoUpdate = histogram.get(ATTR_AUTO_UPDATE);
        return new MySQLColumnHistogram(
            type,
            buckets.size(),
            isPrimitive(specifiedBuckets) ? specifiedBuckets.getAsInt() : null,
            nullFraction == null ? 0 : nullFraction,
            getDouble(histogram, ATTR_SAMPLING_RATE),
            parseLastUpdated(histogram.get(ATTR_LAST_UPDATED)),
            isPrimitive(autoUpdate) ? autoUpdate.getAsBoolean() : null,
            cardinality,
            skew);
    }

    private static boolean isPrimitive(@Nullable JsonElement element) {
        return element != null && element.isJsonPrimitive();
    }

    @Nullable
    private static Double getDouble(@NotNull JsonObject object, @NotNull String name) {
        JsonElement element = object.get(name);
        return isPrimitive(element) ? element.getAsDouble() : null;
    }

    @Nullable
    private static Date parseLastUpdated(@Nullable JsonElement element) {
        if (!isPrimitive(element)) {
            return null;
        }
        try {
            LocalDateTime time = LocalDateTime.parse(element.getAsString(), LAST_UPDATED_FORMAT);
            return Date.from(time.toInstant(ZoneOffset.UTC));
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
