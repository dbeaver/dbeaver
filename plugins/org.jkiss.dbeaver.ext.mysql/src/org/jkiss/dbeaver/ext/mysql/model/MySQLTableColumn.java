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

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ext.mysql.MySQLConstants;
import org.jkiss.dbeaver.ext.mysql.MySQLUtils;
import org.jkiss.dbeaver.model.DBConstants;
import org.jkiss.dbeaver.model.DBPNamedObject2;
import org.jkiss.dbeaver.model.DBPOrderedObject;
import org.jkiss.dbeaver.model.DBPScriptObject;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.gis.GisAttribute;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.impl.jdbc.struct.JDBCColumnKeyType;
import org.jkiss.dbeaver.model.impl.jdbc.struct.JDBCTableColumn;
import org.jkiss.dbeaver.model.meta.IPropertyCacheValidator;
import org.jkiss.dbeaver.model.meta.IPropertyValueListProvider;
import org.jkiss.dbeaver.model.meta.IPropertyValueValidator;
import org.jkiss.dbeaver.model.meta.LazyProperty;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.meta.PropertyLength;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLConstants;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.model.struct.*;
import org.jkiss.dbeaver.model.struct.rdb.DBSTableColumn;
import org.jkiss.utils.CommonUtils;

import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * MySQLTableColumn
 */
public class MySQLTableColumn
    extends JDBCTableColumn<MySQLTableBase>
    implements DBSTableColumn, DBPScriptObject, DBSTypedObjectExt3, DBPNamedObject2, DBPOrderedObject, GisAttribute, DBSDescriptionEditable
{
    private static final Log log = Log.getLog(MySQLTableColumn.class);

    public enum KeyType implements JDBCColumnKeyType {
        PRI,
        UNI,
        MUL,
        DUP, AGG; // StarRocks

        @Override
        public boolean isInUniqueKey()
        {
            return this == PRI || this == UNI;
        }

        @Override
        public boolean isInReferenceKey()
        {
            return this == MUL;
        }
    }

    private String comment;
    private long charLength;
    private MySQLCollation collation;
    private KeyType keyType;
    private String extraInfo;
    private String genExpression;
    private long modifiers;
    private Integer srid;

    private boolean histogramLoaded;
    @Nullable
    private MySQLColumnHistogram histogram;

    private String fullTypeName;
    private List<String> enumValues;

    public MySQLTableColumn(MySQLTableBase table)
    {
        super(table, false);
    }

    public MySQLTableColumn(
        MySQLTableBase table,
        ResultSet dbResult)
        throws DBException
    {
        super(table, true);
        loadInfo(dbResult);
    }

    // Copy constructor
    public MySQLTableColumn(
        DBRProgressMonitor monitor, MySQLTableBase table,
        DBSEntityAttribute source)
        throws DBException
    {
        super(table, source, false);
        this.comment = source.getDescription();
        if (source instanceof MySQLTableColumn) {
            MySQLTableColumn mySource = (MySQLTableColumn)source;
            this.charLength = mySource.charLength;
            this.collation = mySource.collation;
            this.keyType = mySource.keyType;
            this.extraInfo = mySource.extraInfo;
            this.genExpression = mySource.genExpression;
            this.fullTypeName = mySource.fullTypeName;
            if (mySource.enumValues != null) {
                this.enumValues = new ArrayList<>(mySource.enumValues);
            }
        } else {
            this.collation = table.getContainer().getAdditionalInfo(monitor).getDefaultCollation();
            this.fullTypeName = DBUtils.getFullTypeName(this);
        }
    }

    private void loadInfo(ResultSet dbResult)
        throws DBException
    {
        name = JDBCUtils.safeGetString(dbResult, MySQLConstants.COL_COLUMN_NAME);
        ordinalPosition = JDBCUtils.safeGetInt(dbResult, MySQLConstants.COL_ORDINAL_POSITION);
        String typeName = JDBCUtils.safeGetString(dbResult, MySQLConstants.COL_DATA_TYPE);
        assert typeName != null;
        String keyTypeName = JDBCUtils.safeGetString(dbResult, MySQLConstants.COL_COLUMN_KEY);
        if (!CommonUtils.isEmpty(keyTypeName)) {
            try {
                keyType = KeyType.valueOf(keyTypeName);
            } catch (IllegalArgumentException e) {
                log.debug(e);
            }
        }
        setTypeName(typeName);
        setValueType(MySQLUtils.typeNameToValueType(typeName));
        DBSDataType dataType = getDataSource().getLocalDataType(typeName);
        this.charLength = JDBCUtils.safeGetLong(dbResult, MySQLConstants.COL_CHARACTER_MAXIMUM_LENGTH);
        if (this.charLength <= 0) {
            if (dataType != null) {
                setMaxLength(CommonUtils.toInt(dataType.getPrecision()));
            }
        } else {
            setMaxLength(this.charLength);
        }
        this.comment = JDBCUtils.safeGetString(dbResult, MySQLConstants.COL_COLUMN_COMMENT);
        this.required = !"YES".equals(JDBCUtils.safeGetString(dbResult, MySQLConstants.COL_IS_NULLABLE));
        this.setScale(JDBCUtils.safeGetInteger(dbResult, MySQLConstants.COL_NUMERIC_SCALE));
        this.setPrecision(JDBCUtils.safeGetInteger(dbResult, MySQLConstants.COL_NUMERIC_PRECISION));
        String defaultValue = JDBCUtils.safeGetString(dbResult, MySQLConstants.COL_COLUMN_DEFAULT);
        if (defaultValue != null) {
            switch (getDataKind()) {
                case STRING:
                    // Escape if it is not NULL (#1913)
                    // Although I didn't reproduce that locally - perhaps depends on server config.
                    if (!SQLConstants.NULL_VALUE.equals(defaultValue) && !SQLUtils.isStringQuoted(getDataSource(), defaultValue)) {
                        defaultValue = SQLUtils.quoteString(getDataSource(), defaultValue);
                    }
                    break;
                case DATETIME:
                    if (!defaultValue.isEmpty() && Character.isDigit(defaultValue.charAt(0))) {
                        defaultValue = "'" + defaultValue + "'";
                    }
                    break;

            }
            setDefaultValue(defaultValue);
        }
        this.collation = getDataSource().getCollation(JDBCUtils.safeGetString(dbResult, MySQLConstants.COL_COLLATION_NAME));

        this.extraInfo = JDBCUtils.safeGetString(dbResult, MySQLConstants.COL_COLUMN_EXTRA);
        this.autoGenerated = extraInfo != null && extraInfo.contains(MySQLConstants.EXTRA_AUTO_INCREMENT);

        this.fullTypeName = JDBCUtils.safeGetString(dbResult, MySQLConstants.COL_COLUMN_TYPE);
        if (!CommonUtils.isEmpty(fullTypeName) && (isTypeEnum() || isTypeSet())) {
            enumValues = parseEnumValues(fullTypeName);
        }

        if (!getDataSource().isMariaDB() && getDataSource().isServerVersionAtLeast(5, 7)) {
            genExpression = JDBCUtils.safeGetString(dbResult, MySQLConstants.COL_COLUMN_GENERATION_EXPRESSION);
        }

        for (String modifier : CommonUtils.notEmpty(fullTypeName).toLowerCase().split(" ")) {
            switch (modifier) {
                case "zerofill":
                    modifiers |= DBSTypedObject.TYPE_MOD_NUMBER_LEADING_ZEROES;
                    break;
                case "unsigned":
                    modifiers |= DBSTypedObject.TYPE_MOD_NUMBER_UNSIGNED;
                    break;
            }
        }

        if (MySQLUtils.isColumnSridSupported(getDataSource())) {
            srid = JDBCUtils.safeGetInteger(dbResult, MySQLConstants.COL_SRS_ID);
        }
    }

    private static List<String> parseEnumValues(String typeName) {
        List<String> values = new ArrayList<>();
        StringBuilder value = new StringBuilder();
        int pos = 0;
        while (true) {
            int startPos = typeName.indexOf('\'', pos);
            if (startPos < 0) {
                break;
            }
            int endPos = -1;
            for (int i = startPos + 1; i < typeName.length(); i++) {
                char c = typeName.charAt(i);
                if (c == '\'') {
                    if (i < typeName.length() - 2 && typeName.charAt(i + 1) == '\'') {
                        // Quote escape
                        value.append(c);
                        i++;
                        continue;
                    }
                    endPos = i;
                    break;
                }
                value.append(c);
            }
            if (endPos < 0) {
                break;
            }
            values.add(value.toString());
            pos = endPos + 1;
            value.setLength(0);
        }
        return values;
    }

    @NotNull
    @Override
    public MySQLDataSource getDataSource()
    {
        return getTable().getDataSource();
    }

    @NotNull
    @Property(viewable = true, editable = true, updatable = true, order = 20, listProvider = ColumnTypeNameListProvider.class)
    public String getFullTypeName() {
        return fullTypeName;
    }

    @Override
    public void setFullTypeName(@NotNull String fullTypeName) throws DBException {
        super.setFullTypeName(fullTypeName);
        this.fullTypeName = fullTypeName;
    }

    @NotNull
    @Override
    public String getTypeName()
    {
        return super.getTypeName();
    }

    public boolean isTypeSet() {
        return typeName.equalsIgnoreCase(MySQLConstants.TYPE_NAME_SET);
    }

    public boolean isTypeEnum() {
        return typeName.equalsIgnoreCase(MySQLConstants.TYPE_NAME_ENUM);
    }

    @Override
    public long getTypeModifiers() {
        return super.getTypeModifiers() | modifiers;
    }

    //@Property(viewable = true, editable = true, updatable = true, order = 40)
    @Override
    public long getMaxLength()
    {
        return super.getMaxLength();
    }

    @Nullable
    @Override
    //@Property(viewable = true, order = 41)
    public Integer getScale()
    {
        return super.getScale();
    }

    @Nullable
    @Override
    //@Property(viewable = true, order = 42)
    public Integer getPrecision()
    {
        return super.getPrecision();
    }

    @Property(viewable = true, editable = true, updatable = true, order = 50)
    @Override
    public boolean isRequired()
    {
        return super.isRequired();
    }

    @Override
    @Property(viewable = true, editable = true, updatable = true, order = 51)
    public boolean isAutoGenerated()
    {
        return autoGenerated;
    }

    @Override
    public void setAutoGenerated(boolean autoGenerated) {
        if (autoGenerated) {
            extraInfo = (CommonUtils.notEmpty(extraInfo) + " " + MySQLConstants.EXTRA_AUTO_INCREMENT).trim();
        } else {
            if (extraInfo != null) {
                extraInfo = extraInfo.replace(MySQLConstants.EXTRA_AUTO_INCREMENT, " ").trim();
            }
        }
        super.setAutoGenerated(autoGenerated);
    }

    @Override
    @Property(viewable = true, editable = true, updatable = true, order = 70)
    public String getDefaultValue()
    {
        return super.getDefaultValue();
    }

    @Property(viewable = true, editable = true, updatable = true, order = 71)
    public String getExtraInfo()
    {
        return extraInfo;
    }

    public void setExtraInfo(String extraInfo) {
        this.extraInfo = extraInfo;
    }

    @Property(viewable = true, editable = true, updatable = true, order = 72)
    public String getGenExpression() {
        return genExpression;
    }

    public void setGenExpression(String genExpression) {
        this.genExpression = genExpression;
    }

    @Override
    @Property(viewable = true, order = 60)
    public KeyType getKeyType()
    {
        return keyType;
    }

    public List<String> getEnumValues()
    {
        return enumValues;
    }

    @Property(viewable = false, editable = true, updatable = true, listProvider = CharsetListProvider.class, order = 81)
    public MySQLCharset getCharset()
    {
        return collation == null ? null : collation.getCharset();
    }

    public void setCharset(MySQLCharset charset)
    {
        this.collation = charset == null ? null : charset.getDefaultCollation();
    }

    @Property(viewable = false, editable = true, updatable = true, listProvider = CollationListProvider.class, order = 82)
    public MySQLCollation getCollation()
    {
        return collation;
    }

    public void setCollation(MySQLCollation collation)
    {
        this.collation = collation;
    }

    @Property(viewable = true, editable = true, updatable = true, length = PropertyLength.MULTILINE, order = 100)
    public String getComment()
    {
        return comment;
    }

    @Override
    public void setDescription(@Nullable String description) {
        setComment(description);
    }

    public void setComment(String comment)
    {
        this.comment = comment;
    }

    @Nullable
    @Override
    public String getDescription() {
        return getComment();
    }

    @Override
    public int getAttributeGeometrySRID(DBRProgressMonitor monitor) {
        return srid != null ? srid : -1;
    }

    @Nullable
    @Override
    public String getAttributeGeometryType(DBRProgressMonitor monitor) {
        return MySQLUtils.isSpatialDataType(typeName) ? typeName : null;
    }

    @Nullable
    public Integer getSrid() {
        return srid;
    }

    @Nullable
    @Property(viewable = true, category = DBConstants.CAT_STATISTICS, order = 110, visibleIf = HistogramSupportedValidator.class)
    @LazyProperty(cacheValidator = HistogramLoadValidator.class)
    public Long getHistogramCardinality(@NotNull DBRProgressMonitor monitor) {
        MySQLColumnHistogram stats = getHistogram(monitor);
        return stats == null ? null : stats.cardinality();
    }

    @Nullable
    @Property(viewable = true, category = DBConstants.CAT_STATISTICS, order = 111, format = "0.00", visibleIf = HistogramSupportedValidator.class)
    @LazyProperty(cacheValidator = HistogramLoadValidator.class)
    public Double getHistogramSkew(@NotNull DBRProgressMonitor monitor) {
        MySQLColumnHistogram stats = getHistogram(monitor);
        return stats == null ? null : stats.skew();
    }

    @Nullable
    @Property(viewable = true, category = DBConstants.CAT_STATISTICS, order = 112, format = "0.##%", visibleIf = HistogramSupportedValidator.class)
    @LazyProperty(cacheValidator = HistogramLoadValidator.class)
    public Double getHistogramNullFraction(@NotNull DBRProgressMonitor monitor) {
        MySQLColumnHistogram stats = getHistogram(monitor);
        return stats == null ? null : stats.nullFraction();
    }

    @Nullable
    @Property(category = DBConstants.CAT_STATISTICS, order = 113, visibleIf = HistogramSupportedValidator.class)
    @LazyProperty(cacheValidator = HistogramLoadValidator.class)
    public String getHistogramType(@NotNull DBRProgressMonitor monitor) {
        MySQLColumnHistogram stats = getHistogram(monitor);
        return stats == null ? null : stats.type();
    }

    /**
     * Buckets created by MySQL and buckets requested, e.g. "3 / 16"
     */
    @Nullable
    @Property(category = DBConstants.CAT_STATISTICS, order = 114, visibleIf = HistogramSupportedValidator.class)
    @LazyProperty(cacheValidator = HistogramLoadValidator.class)
    public String getHistogramBuckets(@NotNull DBRProgressMonitor monitor) {
        MySQLColumnHistogram stats = getHistogram(monitor);
        if (stats == null) {
            return null;
        }
        return stats.specifiedBuckets() == null
            ? String.valueOf(stats.bucketCount())
            : stats.bucketCount() + " / " + stats.specifiedBuckets();
    }

    @Nullable
    @Property(category = DBConstants.CAT_STATISTICS, order = 115, format = "0.##%", visibleIf = HistogramSupportedValidator.class)
    @LazyProperty(cacheValidator = HistogramLoadValidator.class)
    public Double getHistogramSamplingRate(@NotNull DBRProgressMonitor monitor) {
        MySQLColumnHistogram stats = getHistogram(monitor);
        return stats == null ? null : stats.samplingRate();
    }

    @Nullable
    @Property(category = DBConstants.CAT_STATISTICS, order = 116, visibleIf = HistogramSupportedValidator.class)
    @LazyProperty(cacheValidator = HistogramLoadValidator.class)
    public Date getHistogramLastUpdated(@NotNull DBRProgressMonitor monitor) {
        MySQLColumnHistogram stats = getHistogram(monitor);
        return stats == null ? null : stats.lastUpdated();
    }

    @Nullable
    @Property(category = DBConstants.CAT_STATISTICS, order = 117, visibleIf = HistogramAutoUpdateSupportedValidator.class)
    @LazyProperty(cacheValidator = HistogramLoadValidator.class)
    public Boolean getHistogramAutoUpdate(@NotNull DBRProgressMonitor monitor) {
        MySQLColumnHistogram stats = getHistogram(monitor);
        return stats == null ? null : stats.autoUpdate();
    }

    @Nullable
    private MySQLColumnHistogram getHistogram(@NotNull DBRProgressMonitor monitor) {
        if (!histogramLoaded && isPersisted() && getTable() instanceof MySQLTable table) {
            // Load histograms for all table columns at once
            table.loadColumnHistograms(monitor);
        }
        return histogram;
    }

    void setHistogram(@Nullable MySQLColumnHistogram histogram) {
        this.histogram = histogram;
        this.histogramLoaded = true;
    }

    void resetHistogram() {
        this.histogram = null;
        this.histogramLoaded = false;
    }

    /**
     * Histograms exist only for base tables in MySQL 8.0+ (not in MariaDB).
     */
    public static class HistogramSupportedValidator implements IPropertyValueValidator<MySQLTableColumn, Object> {
        @Override
        public boolean isValidValue(@NotNull MySQLTableColumn object, @Nullable Object value) {
            return object.getTable() instanceof MySQLTable && object.getDataSource().supportsColumnStatistics();
        }
    }

    /**
     * The auto-update flag exists since MySQL 8.4.
     */
    public static class HistogramAutoUpdateSupportedValidator extends HistogramSupportedValidator {
        @Override
        public boolean isValidValue(@NotNull MySQLTableColumn object, @Nullable Object value) {
            return super.isValidValue(object, value) && object.getDataSource().supportsHistogramAutoUpdate();
        }
    }

    public static class HistogramLoadValidator implements IPropertyCacheValidator<MySQLTableColumn> {
        @Override
        public boolean isPropertyCached(@NotNull MySQLTableColumn object, @NotNull Object propertyId) {
            return object.histogramLoaded || !object.isPersisted() || !(object.getTable() instanceof MySQLTable);
        }
    }

    public static class CharsetListProvider implements IPropertyValueListProvider<MySQLTableColumn> {
        @Override
        public boolean allowCustomValue()
        {
            return false;
        }
        @Nullable
        @Override
        public Object[] getPossibleValues(MySQLTableColumn object)
        {
            return object.getDataSource().getCharsets().toArray();
        }
    }

    public static class CollationListProvider implements IPropertyValueListProvider<MySQLTableColumn> {
        @Override
        public boolean allowCustomValue()
        {
            return false;
        }
        @Nullable
        @Override
        public Object[] getPossibleValues(MySQLTableColumn object)
        {
            if (object.getCharset() == null) {
                return new Object[0];
            } else {
                return object.getCharset().getCollations().toArray();
            }
        }
    }

    @Override
    public String getObjectDefinitionText(@NotNull DBRProgressMonitor monitor, @NotNull Map<String, Object> options) throws DBException {
        return DBStructUtils.generateObjectDDL(monitor, this, options, false);
    }

}
