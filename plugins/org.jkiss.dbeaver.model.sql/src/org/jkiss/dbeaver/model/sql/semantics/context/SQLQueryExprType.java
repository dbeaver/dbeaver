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
package org.jkiss.dbeaver.model.sql.semantics.context;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPIdentifierCase;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.model.sql.semantics.*;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsSourceModel;
import org.jkiss.dbeaver.model.struct.*;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Represents information about data type in the sql query semantic model
 */
public abstract class SQLQueryExprType {

    private static final Map<DBPDataKind, SQLQueryExprType>  PREDEFINED_TYPES = Arrays.stream(DBPDataKind.values()).collect(Collectors.toMap(
        k -> k,
        k -> new SQLQueryExprPredefinedType(k.name().toUpperCase(), k)
    ));

    public static final SQLQueryExprType UNKNOWN = forPredefined(DBPDataKind.UNKNOWN);
    public static final SQLQueryExprType STRING = forPredefined(DBPDataKind.STRING);
    public static final SQLQueryExprType BOOLEAN = forPredefined(DBPDataKind.BOOLEAN);
    public static final SQLQueryExprType NUMERIC = forPredefined(DBPDataKind.NUMERIC);
    public static final SQLQueryExprType DATETIME = forPredefined(DBPDataKind.DATETIME);

    public static final SQLQueryExprType DUMMY = new SQLQueryExprDummyType(null);
    private static final SQLQueryExprType DUMMY_FIELD = new SQLQueryExprDummyType(() -> SQLQuerySymbolClass.COMPOSITE_FIELD);

    @Nullable
    public abstract String getDisplayName();

    @Nullable
    public abstract SQLQuerySymbolDefinition getDeclaratorDefinition();

    @NotNull
    public abstract DBPDataKind getDataKind();

    @Nullable
    public abstract DBSTypedObject getTypedDbObject();

    @NotNull
    public List<String> getModifiers() {
        return Collections.emptyList();
    }

    /**
     * Decorate a type with an immutable snapshot of its modifiers, replacing any previous decoration.
     * Modifier order and duplicates are preserved. An empty list leaves the supplied type unchanged.
     */
    @NotNull
    public static SQLQueryExprType withModifiers(@NotNull SQLQueryExprType base, @NotNull List<String> modifiers) {
        if (modifiers.isEmpty() || base.getModifiers().equals(modifiers)) {
            return base;
        }
        return new SQLQueryExprModifiedType(base instanceof SQLQueryExprModifiedType modified ? modified.base : base, modifiers);
    }

    /** Retain the parsed placement of modifiers before type arguments. */
    @NotNull
    public static SQLQueryExprType withModifiers(
        @NotNull SQLQueryExprType base, @NotNull List<String> modifiers, @NotNull String fullDisplayName
    ) {
        if (modifiers.isEmpty()) {
            return base;
        }
        SQLQueryExprType undecorated = base instanceof SQLQueryExprModifiedType modified ? modified.base : base;
        String metadataName = undecorated.getDisplayName();
        return new SQLQueryExprModifiedType(undecorated, modifiers,
            metadataName != null && metadataName.equalsIgnoreCase(fullDisplayName) ? metadataName : fullDisplayName);
    }

    /**
     * Find a member with the specified name and return its type if exists
     */
    @Nullable
    public SQLQueryExprType findNamedMemberType(@NotNull DBRProgressMonitor monitor, @NotNull String memberName) throws DBException {
        return null;
    }

    public record SQLQueryExprTypeMemberInfo(
        @NotNull SQLQueryExprType declaratorType,
        @NotNull String name,
        @NotNull SQLQueryExprType type,
        @Nullable DBSEntityAttribute attribute,
        @Nullable SQLQueryResultColumn column) {
    }

    @NotNull
    public List<SQLQueryExprTypeMemberInfo> getNamedMembers(@NotNull DBRProgressMonitor monitor) throws DBException {
        return Collections.emptyList();
    }

    /** Zero-based field index, for types with an ordered field list. */
    @Nullable
    public SQLQueryExprType getPositionalMemberType(@NotNull DBRProgressMonitor monitor, int zeroBasedIndex) throws DBException {
        return null;
    }

    /** One-based field ordinal. Negative ordinals count from the last field. */
    @Nullable
    public SQLQueryExprType getOrdinalMemberType(@NotNull DBRProgressMonitor monitor, int ordinal) throws DBException {
        return null;
    }

    private static int fieldIndexForOrdinal(int ordinal, int fieldCount) {
        return ordinal >= 0 ? ordinal - 1 : fieldCount + ordinal;
    }

    /**
     * Find an indexed member by the specified indexes and return corresponding item type if exists
     */
    @Nullable
    public SQLQueryExprType findIndexedItemType(
        @NotNull DBRProgressMonitor monitor,
        int depth,
        @Nullable boolean[] slicingSpec
    ) throws DBException {
        return null;
    }

    @NotNull
    public static SQLQueryExprType forPredefined(DBPDataKind dataKind) {
        SQLQueryExprType result = PREDEFINED_TYPES.get(dataKind);
        assert result != null;
        return result;
    }

    /**
     * Prepare type info based on the scalar subquery result
     */
    @NotNull
    public static SQLQueryExprType forScalarSubquery(@NotNull SQLQueryRowsSourceModel source) {
        List<SQLQueryResultColumn> columns = source.getRowsDataContext().getColumnsList();
        return columns.isEmpty() ? SQLQueryExprType.UNKNOWN : columns.getFirst().type;
    }

    /**
     * Prepare predefined type info based on the type name
     */
    @NotNull
    public static SQLQueryExprType forExplicitTypeRef(@NotNull String typeRefString) {
        return new SQLQueryExprPredefinedType(typeRefString, DBPDataKind.UNKNOWN);
    }

    @NotNull
    public static SQLQueryExprType forReferencedRow(
        @NotNull SQLQueryComplexName reference,
        @NotNull SourceResolutionResult referencedSource
    ) {
        return new SQLQueryExprRowType(reference, referencedSource);
    }

    @NotNull
    public static SQLQueryExprType forSynthesizedComposite(
        @NotNull String displayName,
        @NotNull DBPDataSource dataSource,
        @NotNull SQLQuerySymbolDefinition declaratorDefinition,
        @NotNull Map<String, SQLQueryExprType> members
    ) {
        return forSynthesizedComposite(displayName, dataSource.getSQLDialect(), declaratorDefinition, members.entrySet().stream()
            .map(field -> new ConstructorMember(field.getKey(), field.getValue())).toList());
    }

    public record ConstructorMember(@Nullable String name, @NotNull SQLQueryExprType type) {
    }

    @NotNull
    public static SQLQueryExprType forSynthesizedComposite(
        @NotNull String displayName,
        @NotNull SQLDialect dialect,
        @NotNull SQLQuerySymbolDefinition declaratorDefinition,
        @NotNull List<ConstructorMember> members
    ) {
        return new SQLQueryExprSynthesizedComplexType(displayName, dialect, declaratorDefinition, members);
    }

    @NotNull
    public static SQLQueryExprType forSynthesizedArray(
        @NotNull String displayName,
        @NotNull SQLQuerySymbolDefinition declaratorDefinition,
        @NotNull SQLQueryExprType elementType
    ) {
        return new SQLQueryExprSynthesizedIndexableType(displayName, declaratorDefinition, elementType);
    }

    /**
     * Prepare type info based on the data type description, not covered by the database model
     */
    @NotNull
    public static SQLQueryExprType forTypedObject(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBSTypedObjectEx2 typedObj,
        @Nullable SQLQuerySymbolDefinition declaratorDefinition
    ) throws DBException {
        DBSTypeDescriptor typeDesc = typedObj.getTypeDescriptor(monitor);
        return typeDesc == null ? UNKNOWN : forDescribed(monitor, typeDesc, declaratorDefinition);
    }

    /**
     * Prepare type info based on the metadata
     */
    @NotNull
    public static SQLQueryExprType forTypedObject(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBSTypedObject typedObj,
        @NotNull SQLQuerySymbolClass defSymbolClass
    ) throws DBException {
        return forTypedObjectImpl(
            monitor, typedObj,
            typedObj instanceof DBSObject dbObj ? new SQLQuerySymbolByDbObjectDefinition(dbObj, defSymbolClass) : null
        );
    }

    @NotNull
    private static SQLQueryExprType forTypedObjectImpl(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBSTypedObject typedObj,
        @Nullable SQLQuerySymbolDefinition declaratorDefinition
    ) throws DBException {
        if (SQLQueryConnectionDummyContext.isDummyObject(typedObj)) {
            return DUMMY;
        }
        
        if (typedObj instanceof DBSTypedObjectEx2 typedEx2) {
            SQLQueryExprType type = forDescribedIfPresented(monitor, typedObj, typedEx2.getTypeDescriptor(monitor), declaratorDefinition);
            if (type != null) {
                return type;
            }
        }
        
        if (typedObj instanceof DBSTypedObjectEx typedEx) {
            DBSDataType type = typedEx.getDataType();
            if (type != null) {
                return forTypedObjectImpl(monitor, type, declaratorDefinition);
            }
        }

        if (typedObj instanceof DBSDataType type) {
            DBSDataType itemType = type.getComponentType(monitor);
            if (itemType != null) {
                return new SQLQueryExprIndexableType(declaratorDefinition, typedObj, itemType);
            } else if (typedObj instanceof DBSEntity complexType) {
                DBPDataSource dataSource = complexType.getDataSource();
                SQLDialect dialect = dataSource == null ? BasicSQLDialect.INSTANCE : dataSource.getSQLDialect();
                List<? extends DBSEntityAttribute> attrs = complexType.getAttributes(monitor);
                if (attrs != null) {
                    Map<String, DBSEntityAttribute> attrsByName = attrs.stream().collect(Collectors.toMap(
                        a -> SQLUtils.identifierToCanonicalForm(dialect, a.getName(), false, true),
                        a -> a,
                        (a, b) -> a)
                    );
                    return new SQLQueryExprComplexType<>(declaratorDefinition, (DBSEntity & DBSTypedObject) complexType, attrs, attrsByName);
                }
            }
        }
        
        return new SQLQueryExprSimpleType(declaratorDefinition, typedObj);
    }

    /**
     * Prepare type info based on the data type description
     */
    @NotNull
    private static SQLQueryExprType forDescribed(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBSTypeDescriptor typeDesc,
        @Nullable SQLQuerySymbolDefinition declaratorDefinition
    ) throws DBException {
        SQLQueryExprType type = forDescribedIfPresented(monitor, null, typeDesc, declaratorDefinition);
        return type != null ? type : new SQLQueryExprSimpleDescribedType(declaratorDefinition, typeDesc);
    }
    
    @Nullable
    private static SQLQueryExprType forDescribedIfPresented(
        @NotNull DBRProgressMonitor monitor,
        @Nullable DBSTypedObject typedObj,
        @Nullable DBSTypeDescriptor typeDesc,
        @Nullable SQLQuerySymbolDefinition declaratorDefinition
    ) throws DBException {
        if (typeDesc == null) {
            return null;
        }

        return switch (typeDesc.getKind()) {
            case UNKNOWN -> typeDesc.getUnderlyingType() == null
                ? null
                : forTypedObjectImpl(monitor, typeDesc.getUnderlyingType(), declaratorDefinition);
            case INDEXABLE -> typedObj == null
                ? new SQLQueryExprDescribedIndexableType(declaratorDefinition, typeDesc)
                : new SQLQueryExprDescribedIndexableType(declaratorDefinition, typedObj, typeDesc);
            case COMPOSITE -> typedObj == null
                ? new SQLQueryExprDescribedCompositeType(declaratorDefinition, typeDesc)
                : new SQLQueryExprDescribedCompositeType(declaratorDefinition, typedObj, typeDesc);
            case SIMPLE -> new SQLQueryExprSimpleDescribedType(declaratorDefinition, typeDesc);
        };
    }

    @Nullable
    public static SQLQueryExprType tryCombineIfMatches(@NotNull SQLQueryExprType a, @NotNull SQLQueryExprType b) {
        if (a instanceof SQLQueryExprModifiedType || b instanceof SQLQueryExprModifiedType) {
            SQLQueryExprType baseA = a instanceof SQLQueryExprModifiedType modified ? modified.base : a;
            SQLQueryExprType baseB = b instanceof SQLQueryExprModifiedType modified ? modified.base : b;
            SQLQueryExprType commonBase = baseA == baseB ? baseA : tryCombineIfMatches(baseA, baseB);
            // Only identical modifier sequences are known to describe both alternatives.
            return commonBase != null && a.getModifiers().equals(b.getModifiers())
                ? withModifiers(commonBase, a.getModifiers()) : commonBase;
        }
        if (a.getDataKind().equals(DBPDataKind.ANY)) {
            return a;
        }
        if (b.getDataKind().equals(DBPDataKind.ANY)) {
            return b;
        }
        
        boolean matches = (
                // both are simple of the same kind
                !a.getDataKind().isComplex() &&
                !b.getDataKind().isComplex() &&
                a.getDataKind().equals(b.getDataKind())
            ) || (
                // both are complex of the exact same db type
                a instanceof SQLQueryExprComplexType<?> x &&
                b instanceof SQLQueryExprComplexType<?> y &&
                x.complexType.equals(y.complexType)
            ) || (
                a instanceof SQLQueryExprIndexableType x2 &&
                b instanceof SQLQueryExprIndexableType y2 &&
                isDataTypeMatches(x2.elementType, y2.elementType)
            ) || (
                a instanceof SQLQueryExprDescribedIndexableType x3 &&
                b instanceof SQLQueryExprDescribedIndexableType y3 &&
                x3.typeDesc.equals(y3.typeDesc)
            ) || (
                a instanceof SQLQueryExprSynthesizedIndexableType x4 &&
                b instanceof SQLQueryExprSynthesizedIndexableType y4 &&
                tryCombineIfMatches(x4.elementType, y4.elementType) != null
            );
        
        // TODO consider dialect-dependent coercions, consider generalizing coercion 
        return matches ? a : null;
    }
    
    private static boolean isDataTypeMatches(@NotNull DBSDataType a, @NotNull DBSDataType b) {
        return (
                // both are simple of the same kind
                !a.getDataKind().isComplex() &&
                !b.getDataKind().isComplex() &&
                a.getDataKind().equals(b.getDataKind())
            ) || (
                // both are complex of the exact same db type
                a.getDataKind().isComplex() &&
                b.getDataKind().isComplex() &&
                a.equals(b)
            );
    }

    private static abstract class SQLQueryExprTypeBase extends SQLQueryExprType {
        protected final SQLQuerySymbolDefinition declaratorDefinition;
        protected final DBPDataKind dataKind;
        protected final DBSTypedObject typedObject;

        private SQLQueryExprTypeBase(@Nullable SQLQuerySymbolDefinition declaratorDefinition, @NotNull DBPDataKind dataKind) {
            this.declaratorDefinition = declaratorDefinition;
            this.dataKind = dataKind;
            this.typedObject = null;
        }

        private SQLQueryExprTypeBase(@Nullable SQLQuerySymbolDefinition declaratorDefinition, @NotNull DBSTypedObject typedObject) {
            this.declaratorDefinition = declaratorDefinition;
            this.dataKind = typedObject.getDataKind();
            this.typedObject = typedObject;
        }

        @Nullable
        @Override
        public final SQLQuerySymbolDefinition getDeclaratorDefinition() {
            return this.declaratorDefinition;
        }

        @NotNull
        @Override
        public final DBPDataKind getDataKind() {
            return this.dataKind;
        }

        @Nullable
        @Override
        public final DBSTypedObject getTypedDbObject() {
            return this.typedObject;
        }
    }

    private static final class SQLQueryExprModifiedType extends SQLQueryExprType {
        @NotNull
        private final SQLQueryExprType base;
        @NotNull
        private final List<String> modifiers;

        @Nullable
        private final String fullDisplayName;

        private SQLQueryExprModifiedType(@NotNull SQLQueryExprType base, @NotNull List<String> modifiers) {
            this(base, modifiers, null);
        }

        private SQLQueryExprModifiedType(
            @NotNull SQLQueryExprType base, @NotNull List<String> modifiers, @Nullable String fullDisplayName
        ) {
            this.base = base;
            this.modifiers = List.copyOf(modifiers);
            this.fullDisplayName = fullDisplayName;
        }

        @NotNull
        @Override
        public List<String> getModifiers() {
            return this.modifiers;
        }

        @NotNull
        @Override
        public String getDisplayName() {
            if (this.fullDisplayName != null) {
                return this.fullDisplayName;
            }
            String displayName = this.base.getDisplayName();
            String modifierDisplay = String.join(" ", this.modifiers);
            if (displayName == null) {
                return modifierDisplay;
            }
            String suffix = " " + modifierDisplay;
            return displayName.toUpperCase(Locale.ROOT).endsWith(suffix.toUpperCase(Locale.ROOT))
                ? displayName : displayName + suffix;
        }

        @NotNull
        @Override
        public DBPDataKind getDataKind() {
            return this.base.getDataKind();
        }

        @Nullable
        @Override
        public DBSTypedObject getTypedDbObject() {
            return this.base.getTypedDbObject();
        }

        @Nullable
        @Override
        public SQLQuerySymbolDefinition getDeclaratorDefinition() {
            return this.base.getDeclaratorDefinition();
        }

        @Nullable
        @Override
        public SQLQueryExprType findNamedMemberType(@NotNull DBRProgressMonitor monitor, @NotNull String memberName) throws DBException {
            return this.base.findNamedMemberType(monitor, memberName);
        }

        @NotNull
        @Override
        public List<SQLQueryExprTypeMemberInfo> getNamedMembers(@NotNull DBRProgressMonitor monitor) throws DBException {
            return this.base.getNamedMembers(monitor);
        }

        @Nullable
        @Override
        public SQLQueryExprType getPositionalMemberType(@NotNull DBRProgressMonitor monitor, int zeroBasedIndex) throws DBException {
            return this.base.getPositionalMemberType(monitor, zeroBasedIndex);
        }

        @Nullable
        @Override
        public SQLQueryExprType getOrdinalMemberType(@NotNull DBRProgressMonitor monitor, int ordinal) throws DBException {
            return this.base.getOrdinalMemberType(monitor, ordinal);
        }

        @Nullable
        @Override
        public SQLQueryExprType findIndexedItemType(
            @NotNull DBRProgressMonitor monitor,
            int depth,
            @Nullable boolean[] slicingSpec
        ) throws DBException {
            return this.base.findIndexedItemType(monitor, depth, slicingSpec);
        }

        @NotNull
        @Override
        public String toString() {
            return "ModifiedType[" + this.getDisplayName() + "]";
        }
    }

    private static class SQLQueryExprRowType extends SQLQueryExprTypeBase {
        @NotNull
        private final SQLQueryComplexName reference;
        @NotNull
        private final SourceResolutionResult referencedSource;

        public SQLQueryExprRowType(@NotNull SQLQueryComplexName reference, @NotNull SourceResolutionResult referencedSource) {
            super(reference.parts.getLast().getDefinition(), DBPDataKind.ANY);
            this.reference = reference;
            this.referencedSource = referencedSource;
        }

        @NotNull
        @Override
        public String getDisplayName() {
            String tableObjectName = this.referencedSource.tableOrNull == null
                ? null
                : SQLQuerySemanticUtils.getObjectTypeName(this.referencedSource.tableOrNull);
            return tableObjectName != null ? tableObjectName : this.reference.getNameString();
        }

        @NotNull
        @Override
        public List<SQLQueryExprTypeMemberInfo> getNamedMembers(@NotNull DBRProgressMonitor monitor) throws DBException {
            return this.referencedSource.source.getRowsDataContext().getColumnsList().stream().map(
                c -> new SQLQueryExprTypeMemberInfo(this, c.symbol.getName(), c.type, c.realAttr, c)
            ).toList();
        }

        @Nullable
        @Override
        public SQLQueryExprType getPositionalMemberType(@NotNull DBRProgressMonitor monitor, int zeroBasedIndex) {
            return SQLQueryExprRowType.getColumnType(this.referencedSource.source.getRowsDataContext().getColumnsList(), zeroBasedIndex);
        }

        @Nullable
        @Override
        public SQLQueryExprType getOrdinalMemberType(@NotNull DBRProgressMonitor monitor, int ordinal) {
            List<SQLQueryResultColumn> columns = this.referencedSource.source.getRowsDataContext().getColumnsList();
            return SQLQueryExprRowType.getColumnType(columns, SQLQueryExprType.fieldIndexForOrdinal(ordinal, columns.size()));
        }

        @Nullable
        private static SQLQueryExprType getColumnType(@NotNull List<SQLQueryResultColumn> columns, int zeroBasedIndex) {
            return zeroBasedIndex >= 0 && zeroBasedIndex < columns.size() ? columns.get(zeroBasedIndex).type : null;
        }

        @Nullable
        @Override
        public SQLQueryExprType findNamedMemberType(@NotNull DBRProgressMonitor monitor, @NotNull String memberName) throws DBException {
            SQLQueryResultColumn column = this.referencedSource.source.getRowsDataContext().resolveColumn(monitor, memberName);
            return column == null ? null : column.type;
        }

        @NotNull
        @Override
        public String toString() {
            return "RowType[" + this.getDisplayName() + "]";
        }
    }

    /**
     * The composite type covered by the type descriptor
     */
    private static class SQLQueryExprDescribedCompositeType extends SQLQueryExprTypeBase {
        private final DBSTypeDescriptor typeDesc;

        public SQLQueryExprDescribedCompositeType(
            @Nullable SQLQuerySymbolDefinition declaratorDefinition,
            @NotNull DBSTypedObject typedObject,
            @NotNull DBSTypeDescriptor typeDesc
        ) {
            super(declaratorDefinition, typedObject);
            this.typeDesc = typeDesc;
        }

        public SQLQueryExprDescribedCompositeType(
            @Nullable SQLQuerySymbolDefinition declaratorDefinition,
            @NotNull DBSTypeDescriptor typeDesc
        ) {
            super(declaratorDefinition, DBPDataKind.STRUCT);
            this.typeDesc = typeDesc;
        }

        @NotNull
        @Override
        public String getDisplayName() {
            return this.typeDesc.getTypeName();
        }

        @NotNull
        @Override
        public List<SQLQueryExprTypeMemberInfo> getNamedMembers(@NotNull DBRProgressMonitor monitor) throws DBException {
            Collection<DBSTypeDescriptor.CompositeMemberInfo> members = this.typeDesc.getCompositeMembers(monitor);
            if (members == null || members.isEmpty()) {
                return Collections.emptyList();
            } else {
                List<SQLQueryExprTypeMemberInfo> result = new ArrayList<>(members.size());
                for  (DBSTypeDescriptor.CompositeMemberInfo member : members) {
                    result.add(new SQLQueryExprTypeMemberInfo(
                        this,
                        member.name(),
                        this.makeMemberType(monitor, member.type()),
                        null,
                        null
                    ));
                }
                return result;
            }
        }

        @Nullable
        @Override
        public SQLQueryExprType findNamedMemberType(@NotNull DBRProgressMonitor monitor, @NotNull String memberName) throws DBException {
            DBSTypeDescriptor memberTypeDesc = this.typeDesc.findCompositeMember(monitor, memberName);
            return memberTypeDesc == null ? null : this.makeMemberType(monitor, memberTypeDesc);
        }

        private SQLQueryExprType makeMemberType(@NotNull DBRProgressMonitor monitor, @NotNull DBSTypeDescriptor typeDesc) throws DBException {
            SQLQuerySymbolDefinition def = this.declaratorDefinition instanceof SQLQuerySymbolByDbObjectDefinition byObjDef
                ? new SQLQuerySymbolByDbObjectDefinition(byObjDef.getDbObject(), SQLQuerySymbolClass.COMPOSITE_FIELD) : null;
            return SQLQueryExprType.forDescribed(monitor, typeDesc, def);
        }

        @NotNull
        @Override
        public String toString() {
            return "DescribedCompositeType[" + this.typeDesc.getTypeName() + "]";
        }
    }

    private static class SQLQueryExprSynthesizedComplexType extends SQLQueryExprTypeBase {
        @NotNull
        private final String displayName;
        @NotNull
        private final SQLDialect dialect;
        @NotNull
        private final List<ConstructorMember> attrs;

        public SQLQueryExprSynthesizedComplexType(
            @NotNull String displayName,
            @NotNull SQLDialect dialect,
            @NotNull SQLQuerySymbolDefinition declaratorDefinition,
            @NotNull List<ConstructorMember> attrs
        ) {
            super(declaratorDefinition, DBPDataKind.STRUCT);
            this.displayName = displayName;
            this.dialect = dialect;
            this.attrs = List.copyOf(attrs);
        }

        @NotNull
        @Override
        public String getDisplayName() {
            return this.displayName;
        }

        @NotNull
        @Override
        public List<SQLQueryExprTypeMemberInfo> getNamedMembers(@NotNull DBRProgressMonitor monitor) throws DBException {
            List<SQLQueryExprTypeMemberInfo> result = new ArrayList<>(this.attrs.size());
            for (ConstructorMember attr : this.attrs) {
                if (attr.name() != null) {
                    result.add(new SQLQueryExprTypeMemberInfo(this, attr.name(), attr.type(), null, null));
                }
            }
            return result;
        }

        @Nullable
        @Override
        public SQLQueryExprType getPositionalMemberType(@NotNull DBRProgressMonitor monitor, int zeroBasedIndex) {
            return zeroBasedIndex >= 0 && zeroBasedIndex < this.attrs.size() ? this.attrs.get(zeroBasedIndex).type() : null;
        }

        @Nullable
        @Override
        public SQLQueryExprType getOrdinalMemberType(@NotNull DBRProgressMonitor monitor, int ordinal) {
            return this.getPositionalMemberType(monitor, SQLQueryExprType.fieldIndexForOrdinal(ordinal, this.attrs.size()));
        }

        @Nullable
        @Override
        public SQLQueryExprType findNamedMemberType(@NotNull DBRProgressMonitor monitor, @NotNull String memberName) throws DBException {
            SQLQueryExprType attrType = this.findMemberType(memberName, false);
            if (attrType == null) {
                String unquoted = this.dialect.getUnquotedIdentifier(memberName);
                attrType = this.findMemberType(unquoted, false);
                boolean isQuoted = this.dialect.isQuotedIdentifier(memberName);
                if (attrType == null && ((!isQuoted && this.dialect.storesUnquotedCase() == DBPIdentifierCase.MIXED)
                    || this.dialect.useCaseInsensitiveNameLookup())) {
                    attrType = this.findMemberType(unquoted, true);
                }
            }
            return attrType;
        }

        @Nullable
        private SQLQueryExprType findMemberType(@NotNull String name, boolean ignoreCase) {
            for (ConstructorMember member : this.attrs) {
                if (ignoreCase ? name.equalsIgnoreCase(member.name()) : name.equals(member.name())) {
                    return member.type();
                }
            }
            return null;
        }

        @NotNull
        @Override
        public String toString() {
            return "SynthesizedComplexType[" + this.displayName + "]";
        }
    }

    private static class SQLQueryExprComplexType<T extends DBSEntity & DBSTypedObject> extends SQLQueryExprTypeBase {
        private final T complexType;
        private final List<? extends DBSEntityAttribute> orderedAttrs;
        private final Map<String, DBSEntityAttribute> attrs;

        public SQLQueryExprComplexType(
            @Nullable SQLQuerySymbolDefinition declaratorDefinition,
            @NotNull T complexType,
            @NotNull List<? extends DBSEntityAttribute> orderedAttrs,
            @NotNull Map<String, DBSEntityAttribute> attrs
        ) {
            super(declaratorDefinition, complexType);
            this.complexType = complexType;
            this.orderedAttrs = List.copyOf(orderedAttrs);
            this.attrs = attrs;
        }

        @NotNull
        @Override
        public String getDisplayName() {
            return this.complexType.getFullTypeName();
        }

        @Nullable
        @Override
        public SQLQueryExprType getPositionalMemberType(@NotNull DBRProgressMonitor monitor, int zeroBasedIndex) throws DBException {
            return zeroBasedIndex >= 0 && zeroBasedIndex < this.orderedAttrs.size()
                ? SQLQueryExprType.forTypedObject(monitor, this.orderedAttrs.get(zeroBasedIndex), SQLQuerySymbolClass.COMPOSITE_FIELD)
                : null;
        }

        @Nullable
        @Override
        public SQLQueryExprType getOrdinalMemberType(@NotNull DBRProgressMonitor monitor, int ordinal) throws DBException {
            return this.getPositionalMemberType(monitor, SQLQueryExprType.fieldIndexForOrdinal(ordinal, this.orderedAttrs.size()));
        }

        @NotNull
        @Override
        public List<SQLQueryExprTypeMemberInfo> getNamedMembers(@NotNull DBRProgressMonitor monitor) throws DBException {
            if (attrs != null) {
                List<SQLQueryExprTypeMemberInfo> result = new ArrayList<>(attrs.size());
                for (DBSEntityAttribute attr : this.attrs.values()) {
                    result.add(new SQLQueryExprTypeMemberInfo(this, attr.getName(), forTypedObject(monitor, attr, SQLQuerySymbolClass.COMPOSITE_FIELD), attr, null));
                }
                return result;
            } else {
                return Collections.emptyList();
            }
        }

        @Nullable
        @Override
        public SQLQueryExprType findNamedMemberType(@NotNull DBRProgressMonitor monitor, @NotNull String memberName) throws DBException {
            DBSAttributeBase attr = attrs.get(memberName);
            SQLDialect dialect = this.complexType.getDataSource().getSQLDialect();
            if (attr == null) {
                String unquoted = dialect.getUnquotedIdentifier(memberName);
                attr = this.complexType.getAttribute(monitor, unquoted);
                if (attr == null) {
                    // "some" database plugins "intentionally" doesn't implement data type's attribute lookup, so try to mimic its logic
                    boolean isQuoted = DBUtils.isQuotedIdentifier(this.complexType.getDataSource(), memberName);
                    if ((!isQuoted && dialect.storesUnquotedCase() == DBPIdentifierCase.MIXED) || dialect.useCaseInsensitiveNameLookup()) {
                        attr = attrs.entrySet().stream()
                            .filter(e -> e.getKey().equalsIgnoreCase(unquoted))
                            .findFirst().map(Map.Entry::getValue).orElse(null);
                    }
                }
            }
            return attr == null ? null : forTypedObject(monitor, attr, SQLQuerySymbolClass.COMPOSITE_FIELD);
        }

        @NotNull
        @Override
        public String toString() {
            return "ComplexType[" + this.complexType.getFullTypeName() + "]";
        }
    }
    
    private static class SQLQueryExprIndexableType extends SQLQueryExprTypeBase {
        private final DBSDataType elementType;
        
        public SQLQueryExprIndexableType(
            @Nullable SQLQuerySymbolDefinition declaratorDefinition,
            @NotNull DBSTypedObject typedObject,
            @NotNull DBSDataType elementType
        ) {
            super(declaratorDefinition, typedObject);
            this.elementType = elementType;
        }
        
        @Override
        public String getDisplayName() {
            return this.typedObject.getFullTypeName();
        }
        
        private SQLQueryExprType prepareElementType(DBRProgressMonitor monitor) throws DBException {
            return SQLQueryExprType.forTypedObjectImpl(monitor, this.elementType, this.getDeclaratorDefinition());
        }
        
        @Override
        public SQLQueryExprType findIndexedItemType(
            @NotNull DBRProgressMonitor monitor,
            int depth,
            @Nullable boolean[] slicingSpec
        ) throws DBException {
            if (slicingSpec == null) { // TODO take a look at the SQL Standard
                SQLQueryExprType type = this.prepareElementType(monitor);
                return depth == 1 ? type : type.findIndexedItemType(monitor, depth - 1, slicingSpec);
            } else {
                return slicingSpec[slicingSpec.length - depth] ? this : this.prepareElementType(monitor);
            }
        }

        @NotNull
        @Override
        public String toString() {
            return "IndexableType[" + this.elementType.getFullTypeName() + "]";
        }
    }
    
    private static class SQLQueryExprDescribedIndexableType extends SQLQueryExprTypeBase {
        private final DBSTypeDescriptor typeDesc;

        public SQLQueryExprDescribedIndexableType(
            @Nullable SQLQuerySymbolDefinition declaratorDefinition,
            @NotNull DBSTypedObject typedObject,
            @NotNull DBSTypeDescriptor typeDesc
        ) {
            super(declaratorDefinition, typedObject);
            this.typeDesc = typeDesc;
        }

        public SQLQueryExprDescribedIndexableType(
            @Nullable SQLQuerySymbolDefinition declaratorDefinition,
            @NotNull DBSTypeDescriptor typeDesc
        ) {
            super(declaratorDefinition, DBPDataKind.ARRAY);
            this.typeDesc = typeDesc;
        }

        @NotNull
        @Override
        public String getDisplayName() {
            return this.typeDesc.getTypeName();
        }

        @Nullable
        @Override
        public SQLQueryExprType findIndexedItemType(
            @NotNull DBRProgressMonitor monitor,
            int depth,
            @Nullable boolean[] slicingSpec
        ) throws DBException {
            return SQLQueryExprType.forDescribedIfPresented(
                monitor,
                this.typedObject,
                this.typeDesc.getIndexableItemType(depth, slicingSpec),
                this.getDeclaratorDefinition()
            );
        }

        @NotNull
        @Override
        public String toString() {
            return "DescribedIndexableType[" + this.typeDesc.getTypeName() + "]";
        }
    }

    private static class SQLQueryExprSynthesizedIndexableType extends SQLQueryExprTypeBase {
        @NotNull
        private final String displayName;
        @NotNull
        private final SQLQueryExprType elementType;

        public SQLQueryExprSynthesizedIndexableType(
            @NotNull String displayName,
            @Nullable SQLQuerySymbolDefinition declaratorDefinition,
            @NotNull SQLQueryExprType elementType
        ) {
            super(declaratorDefinition, DBPDataKind.ARRAY);
            this.displayName = displayName;
            this.elementType = elementType;
        }

        @NotNull
        @Override
        public String getDisplayName() {
            return this.displayName;
        }

        @Nullable
        @Override
        public SQLQueryExprType findIndexedItemType(
            @NotNull DBRProgressMonitor monitor,
            int depth,
            @Nullable boolean[] slicingSpec
        ) throws DBException {
            return depth == 1 && (slicingSpec == null || (slicingSpec.length == 1 && !slicingSpec[0])) ? this.elementType : null;
        }

        @NotNull
        @Override
        public String toString() {
            return "SynthesizedIndexableType[" + this.displayName + "]";
        }
    }

    private static class SQLQueryExprSimpleType extends SQLQueryExprTypeBase {
        
        public SQLQueryExprSimpleType(@Nullable SQLQuerySymbolDefinition declaratorDefinition, @NotNull DBSTypedObject typedObject) {
            super(declaratorDefinition, typedObject);
        }

        @NotNull
        @Override
        public String getDisplayName() {
            return this.typedObject.getFullTypeName();
        }

        @NotNull
        @Override
        public String toString() {
            return "SimpleType[" + this.typedObject.getFullTypeName() + "]";
        }
    }

    /**
     * The type based on the type descriptor and treated as atomic
     */
    private static class SQLQueryExprSimpleDescribedType extends SQLQueryExprTypeBase {

        @NotNull
        private final DBSTypeDescriptor typeDesc;

        public SQLQueryExprSimpleDescribedType(
            @Nullable SQLQuerySymbolDefinition declaratorDefinition,
            @NotNull DBSTypeDescriptor typeDesc
        ) {
            super(declaratorDefinition, typeDesc.getDataKind() != null ? typeDesc.getDataKind() : DBPDataKind.UNKNOWN);
            this.typeDesc = typeDesc;
        }

        @NotNull
        @Override
        public String getDisplayName() {
            return this.typeDesc.getTypeName();
        }

        @NotNull
        @Override
        public String toString() {
            return "SimpleDescribedType[" + this.typeDesc.getTypeName() + "]";
        }
    }
    
    private static class SQLQueryExprPredefinedType extends SQLQueryExprTypeBase {
        private final String name;
        
        public SQLQueryExprPredefinedType(@NotNull String name, @NotNull DBPDataKind kind) {
            super(null, kind);
            this.name = name;
        }

        @NotNull
        @Override
        public String getDisplayName() {
            return this.name;
        }

        @NotNull
        @Override
        public String toString() {
            return "PredefinedType[" + this.name + "]";
        }
    }

    private static class SQLQueryExprDummyType extends SQLQueryExprTypeBase {

        public SQLQueryExprDummyType(@Nullable SQLQuerySymbolDefinition declaratorDefinition) {
            super(declaratorDefinition, DBPDataKind.ANY);
        }

        @Nullable
        @Override
        public String getDisplayName() {
            return null;
        }

        @NotNull
        @Override
        public SQLQueryExprType findNamedMemberType(@NotNull DBRProgressMonitor monitor, @NotNull String memberName) {
            return DUMMY_FIELD;
        }

        @NotNull
        @Override
        public SQLQueryExprType findIndexedItemType(@NotNull DBRProgressMonitor monitor, int depth, @Nullable boolean[] slicingSpec) {
            return DUMMY_FIELD;
        }

        @NotNull
        @Override
        public String toString() {
            return "DummyType[]";
        }
    }
}
