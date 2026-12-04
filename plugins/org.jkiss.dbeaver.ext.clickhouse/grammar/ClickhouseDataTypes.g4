/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2010-2024 DBeaver Corp and others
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
grammar ClickhouseDataTypes;

@header {
/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2010-2024 DBeaver Corp and others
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
package org.jkiss.dbeaver.ext.clickhouse;
}

Enum: 'Enum' ('8'|'16');
Map: 'Map';
Array: 'Array';
Tuple: 'Tuple';
Int: 'U'? 'Int' ('8'|'16'|'32'|'64'|'128'|'256');
Float: 'Float32' | 'Float64' | 'BFloat16';
Decimal: 'Decimal' ('32'|'64'|'128'|'256')?;
Date: 'Date' '32'?;
DateTime: 'DateTime' '64'?;
FixedString: 'FixedString';
Dot: '.';
QuotedIdentifier: '`' ('``' | ~'`')* '`' | '"' ('""' | ~'"')* '"';

RightParen: ')';
LeftParen: '(';

Space: [ \t]+ -> channel(HIDDEN);
Number: [-]?[0-9]+;
Identifier: [a-zA-Z_][a-zA-Z0-9_]*;

Comma: ',';
Eq: '=';
String: '\'' ('\\' . | ~('\''|'\\'|'\r'|'\n'))* '\''; // FIXME: string does not support doubled quotes

type
 : anyType EOF
 ;

anyType
 : enumType
 | tupleType
 | mapType
 | arrayType
 | simpleType
 | markerType
 ;

markerType
 : markerTypePrefix LeftParen anyType RightParen
 ;

markerTypePrefix
 : 'Nullable'       # nullableMarker
 | 'LowCardinality' # lowCardinalityMarker
 ;

simpleType
 : intType
 | floatType
 | decimalType
 | stringType
 | jsonType
 | fixedStringType
 | uuidType
 | boolType
 | ipv4Type
 | ipv6Type
 | dateType
 | dateTimeType
 ;

enumType: Enum LeftParen enumEntryList RightParen;
enumEntryList: enumEntry (Comma enumEntry)*;
enumEntry: String Eq Number;

tupleType: Tuple LeftParen tupleElementList RightParen;
tupleElementList: tupleElement (Comma tupleElement)*;
tupleElement: (key=Identifier)? value=anyType;

arrayType: Array LeftParen anyType RightParen;
mapType: Map LeftParen key=anyType Comma value=anyType RightParen;

stringType: 'String';
jsonType: 'JSON' (LeftParen jsonArgumentList? RightParen)?;
jsonArgumentList: jsonArgument (Comma jsonArgument)*;
jsonArgument
  : jsonPath jsonHintType
  | Identifier Eq Number
  | 'SKIP' 'REGEXP' String
  | 'SKIP' jsonPath
  ;
jsonPath: jsonPathPart (Dot jsonPathPart)*;
jsonPathPart: Identifier | QuotedIdentifier;
// JSON typed paths may use types not yet modeled by anyType (e.g. Dynamic or BFloat16).
jsonHintType: jsonHintTypeName (LeftParen jsonHintArgumentList? RightParen)?;
jsonHintTypeName
  : Identifier | Int | Float | Decimal | Date | DateTime | FixedString
  | Enum | Map | Array | Tuple
  | 'Nullable' | 'LowCardinality' | 'String' | 'JSON' | 'UUID'
  | 'Boolean' | 'Bool' | 'IPV4' | 'IPv4' | 'IPV6' | 'IPv6'
  ;
jsonHintArgumentList: jsonHintArgument (Comma jsonHintArgument)*;
jsonHintArgument
  : jsonPath jsonHintType
  | jsonHintType
  | Number
  | String (Eq Number)?
  | Identifier Eq Number
  ;
fixedStringType: FixedString LeftParen Number RightParen;
uuidType: 'UUID';
boolType: 'Boolean' | 'Bool';
intType: Int;
floatType: Float;
ipv4Type: 'IPV4' | 'IPv4';
ipv6Type: 'IPV6' | 'IPv6';
decimalType: Decimal (LeftParen (precision=Number Comma)? scale=Number RightParen)?;
dateType: Date;
dateTimeType
 : DateTime (LeftParen String RightParen)?
 | DateTime (LeftParen Number (Comma String)? RightParen)?
 ;
