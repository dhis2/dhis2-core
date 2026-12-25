/*
 * Copyright (c) 2004-2026, University of Oslo
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 *
 * 1. Redistributions of source code must retain the above copyright notice, this
 * list of conditions and the following disclaimer.
 *
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 * this list of conditions and the following disclaimer in the documentation
 * and/or other materials provided with the distribution.
 *
 * 3. Neither the name of the copyright holder nor the names of its contributors 
 * may be used to endorse or promote products derived from this software without
 * specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
 * ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
 * WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
 * DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE LIABLE FOR
 * ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES
 * (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES;
 * LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON
 * ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
 * (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 * SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package org.hisp.dhis.feedback;

import com.fasterxml.jackson.annotation.JsonCreator;
import java.util.Map;
import lombok.Getter;
import org.hisp.dhis.commons.util.TextUtils;

/**
 * @author Morten Olav Hansen <mortenoh@gmail.com>
 */
@Getter
public enum ErrorCode {
  E0000("Retired error code"),

  /* General */
  E1000("API query must be specified"),
  E1001("API query contains an illegal string"),
  E1002("API version is invalid"),
  E1003("API query contains errors"),
  E1004("API query cannot be performed"),
  E1005("API query object not found"),
  E1006("API request not permitted for the current user"),
  E1007("Feature is disabled by configuration, requires `{0} = on` in dhis.conf"),
  E1008(
      "Request rejected: this endpoint changes server state and does not accept GET requests from"
          + " cross-origin navigations or resource loads. Send the request from the same origin,"
          + " or use POST where the endpoint supports it."),

  /* Basic metadata */
  E1100("Data element not found or not accessible: `{0}`"),
  E1101("Period is invalid: `{0}`"),
  E1102("Organisation unit not found or not accessible: `{0}`"),
  E1103("Category option combo not found or not accessible: `{0}`"),
  E1104("Attribute option combo not found or not accessible: `{0}`"),
  E1105("Data set not found or not accessible: `{0}`"),
  E1106("There are duplicate translation records for property `{0}` and locale `{1}`"),
  E1107("Object type `{0}` is not translatable"),
  E1108("Could not add item to collection: {0}"),
  E1109("Could not remove item from collection: {0}"),
  E1110("Category combo not found or not accessible: `{0}`"),
  E1111("Category option not found or not accessible: `{0}`"),
  E1112("Objects of type `{0}` not found or not accessible: `{1}`"),
  E1113("Object of type `{0}` not found or not accessible: `{1}`"),
  E1114("Data set form type must be custom: `{0}`"),
  E1115("Data element value type must match option set value type: `{0}`"),
  E1116("Data element of value type multi-text must have an option set: `{0}`"),
  E1117(
      "Data element `{0}` of value type multi-text cannot reference an option set `{1}` "
          + "with the separator character in one of its codes: `{2}`"),
  E1118(
      "Option set `{0}` of value type multi-text cannot have option codes with the separator character: `{1}`"),
  E1119("{0} already exists: `{1}`"),
  E1120("Update cannot be applied as it would make existing data values inaccessible"),
  E1121("Data element `{0}` value type cannot be changed as it has associated data values"),

  E1122("Category option combo {0} cannot be associated with the default category combo"),
  E1125("Category option combo {0} contains options not associated with category combo {1}"),
  E1126("Category combo {0} cannot combine more than {1} categories, but had: {2}"),
  E1127("Category {0} cannot have more than {1} options, but had: {2} "),
  E1128("Category combo {0} cannot have more than {1} combinations, but requires: {2}"),
  E1129(
      "Creating a single CategoryOptionCombo is forbidden through this endpoint. CategoryOptionCombos should be auto generated or imported through the metadata import"),
  E1130(
      "Importing {0} CategoryOptionCombos does not match the expected amount of {1} for CategoryCombo {2}"),
  E1131(
      "Unexpected CategoryOptionCombo provided with CategoryOptions: {0} for CategoryCombo: {1}. Missing expected CategoryOptionCombos with CategoryOption sets: {2}"),
  E1132(
      "Provided CategoryOptionCombo {0} cannot be processed (potential duplicate). An existing CategoryOptionCombo {1} has the same CategoryCombo {2} and same CategoryOptions {3}"),
  E1133("CategoryCombo must be provided for Category option combo {0}"),
  E1134(
      "Only properties [attributeValues, code, ignoreApproval] are updatable for Category option combo"),
  E1135("Locale `${locale:{0}}` is not configured for usage; available are: ${locales:{1}}"),
  E1136("Invalid CORS allowlist entry `{0}`: {1}"),

  /* Org unit merge */
  E1500("At least one source org unit must be specified"),
  E1501("Target org unit must be specified"),
  E1502("Target org unit cannot be a source org unit"),
  E1503("Source org unit does not exist: `{0}`"),
  E1504("Target org unit cannot be a descendant of a source org unit"),

  /* Org unit split */
  E1510("Source org unit must be specified"),
  E1511("At least two target org units must be specified"),
  E1512("Source org unit cannot be a target org unit"),
  E1513("Primary target must be specified"),
  E1514("Primary target must be a target org unit"),
  E1515("Target org unit does not exist: `{0}`"),
  E1516("Target org unit cannot be a descendant of the source org unit: `{0}`"),

  /* Org unit move */
  E1520("User `{0}` is not allowed to move organisation units"),
  E1521("User `{0}` is not allowed to move organisation `{1}`"),
  E1522("User `{0}` is not allowed to move organisation `{1}` unit from parent `{2}`"),
  E1523("User `{0}` is not allowed to move organisation `{1}` unit to parent `{2}`"),

  /* Generic merge errors */
  E1505("Another merge is already in progress, please try again later"),
  E1530("At least one source {0} must be specified"),
  E1531("Target {0} must be specified"),
  E1532("Target {0} cannot be a source {1}"),
  E1533("{0} {1} does not exist: `{2}`"),
  E1534("dataMergeStrategy field must be specified. With value `DISCARD` or `LAST_UPDATED`"),

  /* Category merge */
  E1535("Source CategoryOptions: {0} do not match target CategoryOptions: {1}"),
  E1536(
      "Source and target Categories cannot share a CategoryCombo. Shared CategoryCombos found: {0}"),
  E1537("Source Categories cannot share a CategoryCombo. Shared CategoryCombos found: {0}"),

  /* CategoryOptionCombo merge */
  E1540(
      "CategoryOptionCombos must be duplicates (same cat combo, same cat options, different UID) in order to merge"),

  /* CategoryCombo merge */
  E1545("Source and target CategoryCombos must have identical Categories: source {0} has {1}"),
  E1546(
      "CategoryOptionCombo has incorrect number of CategoryOptions. Expected {0} but found {1} for COC: {2}"),
  E1547(
      "CategoryOptionCombo has CategoryOptions that are not valid for the CategoryCombo categories: {0}"),
  E1548(
      "Duplicate CategoryOptionCombo `{0}` found for CategoryCombo `{1}`. Fix this before attempting the merge."),

  /* DataElement merge */
  E1550("All source ValueTypes must match target ValueType: `{0}`. Other ValueTypes found: `{1}`"),
  E1551(
      "All source DataElementDomains must match target DataElementDomain: `{0}`. Other DataElementDomains found: `{1}`"),

  /* ExternalMapLayer */
  E1552("Invalid image"),

  /* Data */
  E2000("Query parameters cannot be null"),
  E2001("At least one data element, data set or data element group must be specified"),
  E2002(
      "At least one period, start/end dates, last updated or last updated duration must be specified"),
  E2003("Both periods and start/end date cannot be specified"),
  E2004("Start date must be before end date"),
  E2005("Duration is not valid: `{0}`"),
  E2006("At least one organisation unit or organisation unit group must be specified"),
  E2007("Organisation unit children cannot be included for organisation unit groups"),
  E2008("At least one organisation unit must be specified when children are included"),
  E2009("Limit cannot be less than zero: `{0}`"),
  E2010("User is not allowed to read data for data set(s): `${ds:{0}}`"),
  E2011("User is not allowed to read data for attribute option combo(s): `${aoc:{0}}`"),
  E2012("User is not allowed to view org unit(s): `${ou:{0}}`"),
  E2013("At least one data set must be specified"),
  E2014("Unable to parse filter `{0}`"),
  E2015("Unable to parse order param: `{0}`"),
  E2016("Unable to parse element `{0}` on filter `{1}`, the available values are: {2}"),
  E2017("Data set is locked"),
  E2018("Category option combo is required but not specified"),
  E2019("Organisation unit is closed for the selected period: `{0}`"),
  E2020("Organisation unit is not in the hierarchy of the current user: `{0}`"),
  E2021("Data set: `{0}` does not contain data element: `{1}`"),
  E2022("Period: `{0}` is after latest open future period: `{1}` for data element: `{2}`"),
  E2023("Period: `{0}` is before start date: {1} for attribute option: `{2}`"),
  E2024("Period: `{0}` is after start date: {1} for attribute option: `{2}`"),
  E2025("Period: `{0}` is not open for data set: `{1}`"),
  E2026("File resource already assigned or linked to a data value"),
  E2027("File resource is invalid: `{0}`"),
  E2028("Comment is invalid: `{0}`"),
  E2029("Data value is not a valid option of the data element option set: `{0}`"),
  E2030("Data value must match data element value type: `{0}`"),
  E2031("User does not have write access to category option combo: `{0}`"),
  E2032("Data value(s) not found: ${keys:{0}}"),
  E2033("Follow-up must be specified"),
  E2034("Filter not supported: `{0}`"),
  E2035("Operator not supported: `{0}`"),
  E2036("Combination not supported: `{0}`"),
  E2037("Order not supported: `{0}`"),
  E2038("Field not supported: `{0}`"),
  E2039("Stage offset is allowed only for repeatable stages (`{0}` is not repeatable)"),
  E2040("Both category combination and category options must be specified"),
  E2041("Attribute option combo does not exist for given category combo and category options"),
  E2042("Min value must be specified: `{0}`"),
  E2043("Max value must be specified: `{0}`"),
  E2044("Max value must be greater than min value: `{0}`"),
  E2045("Case insensitive operators can only be used with constant values"),
  E2046("Error parsing CSV file: {0}"),
  E2047("Data value key combination does not exist: {0}"),
  E2048("Error processing gzipped content: {0}"),
  E2049("Attribute option combo(s) do not belong to an attribute category combo: `${aoc:{0}}`"),
  E2050("User is not allowed to read data of the data value: `{0}`, `{1}`, `{2}`"),
  E2051(
      "An unpaged data value change log returns at most `{0}` entries to a user who is not a superuser, use paging"),
  E2052(
      "Data value change log pages end at entry `{0}` for a user who is not a superuser, use filters to read older entries"),

  /* Outlier detection */
  E2200("At least one data element must be specified"),
  E2201("Start date and end date or relative period must be specified"),
  E2202("Start date must be before end date"),
  E2203(Constants.AT_LEAST_ONE_ORGANISATION_UNIT_MUST_BE_SPECIFIED),
  E2204("Threshold must be a positive number"),
  E2205("Max results must be a positive number"),
  E2206("Max results exceeds the allowed max limit: `{0}`"),
  E2207("Data start date must be before data end date"),
  E2208("Non-numeric data values encountered during outlier value detection"),
  E2209("Data start date not allowed"),
  E2210("Data end date not allowed"),
  E2211("Algorithm min-max values not allowed"),
  E2212("Specifying both a start date/end date and a relative period is not allowed"),
  E2213("Value of param orderBy is not compatible with algorithm `{0}`"),
  /* Followup analysis */
  E2300("At least one data element or data set must be specified"),
  E2301("Start date and end date must be specified directly or indirectly by specifying a period"),

  /* Security */
  E3000("User `{0}` is not allowed to create objects of type {1}"),
  E3001("User `{0}` is not allowed to update object `{1}`"),
  E3002("User `{0}` is not allowed to delete object `{1}`"),
  E3003("User `{0}` is not allowed to grant users access to user role `{1}`"),
  E3004("User `{0}` is not allowed to grant users access to user groups"),
  E3005("User `{0}` is not allowed to grant users access to user group `{1}`"),
  E3008("User `{0}` is not allowed to make public objects of type `{1}`"),
  E3009("User `{0}` is not allowed to make private objects of type `{1}`"),
  E3010("Invalid access string `{0}`"),
  E3011(
      "Data sharing is not enabled for type `{0}`, but access strings contain data sharing read or write"),
  E3012("User `{0}` does not have read access for object `{1}`"),
  E3013("Sharing settings of system default metadata object of type `{0}` cannot be modified"),
  E3014("You do not have manage access to this object"),
  E3015("Invalid public access string: `{0}`"),
  E3016("Data sharing is not enabled for this object"),
  E3017("Invalid user group access string: `{0}`"),
  E3018("Invalid user access string: `{0}`"),
  E3019("Sharing is not enabled for this object `{0}`"),
  E3020(
      "You must have permissions to create user, or ability to manage at least one user group for the user"),
  E3021("Not allowed to disable 2FA for current user"),
  E3022("User has 2FA enabled already, disable 2FA before you try to enroll again"),
  E3023("Invalid 2FA code"),
  E3024("Not allowed to disable 2FA"),
  E3025("No current user"),
  E3026("Could not generate QR code"),
  E3027("No currentUser available"),
  E3028("User must have a 2FA secret"),
  E3029("User must start 2FA enrollment first"),
  E3030(
      "User cannot update their own user's 2FA settings via this API endpoint, must use /2fa/enable or /2fa/disable API"),
  E3031("User has not enabled 2FA"),
  E3032("User `{0}` does not have access to user role"),
  E3040("Could not resolve JwsAlgorithm from the JWK. Can not write a valid JWKSet"),
  E3041("User `{0}` is not allowed to change a user having the ALL authority"),
  E3042("Too many failed disable attempts. Please try again later"),
  E3043(
      "User does not have a verified email, please verify your email before you try to enable 2FA"),
  E3044("TOTP 2FA is not enabled"),
  E3045("Email based 2FA is not enabled"),
  E3046("TOTP 2FA is not enabled"),
  E3047("User is not in TOTP 2FA enrollment mode"),
  E3048("User does not have email 2FA enabled"),
  E3049("Sending 2FA code with email failed"),
  E3050("2FA code can not be null or empty"),
  E3051("2FA code was sent to the user's email"),
  E3052("Email 2FA is enabled on user, can not change email. Disable 2FA first"),
  E3053("User `{0}` is not allowed to replicate a user lacking their dimension constraints"),
  E3054(
      "User `${id:{0}}` does not have access to the hierarchy of organisation unit(s) `${ids:{1}}`"),

  /* Metadata Validation */
  E4000("Missing required property `{0}`"),
  E4001("Maximum length of property `{0}`is {1}, but given length was {2}"),
  E4002("Allowed length range for property `{0}` is [{1} to {2}], but given length was {3}"),
  E4003("Property `{0}` requires a valid email address, was given `{1}`"),
  E4004("Property `{0}` requires a valid URL, was given `{1}`"),
  E4005("Property `{0}` requires a valid password, `{1}`"),
  E4006("Property `{0}` requires a valid HEX color, was given `{1}`"),
  E4007("Allowed size range for collection property `{0}` is [{1} to {2}], but size given was {3}"),
  E4008("Allowed range for numeric property `{0}` is [{1} to {2}], but number given was {3}"),
  E4009("Attribute `{0}` is unique, and value `{1}` already exist"),
  E4010("Attribute `{0}` is not supported for type `{1}`"),
  E4011("Attribute `{0}` is required, but no value was found"),
  E4012(
      "Attribute `{0}` contains elements of different period type than the data set it was added to"),
  E4013("Invalid closing date `{0}`, must be after opening date `{1}`"),
  E4014("Invalid UID `{0}` for property `{1}`"),
  E4015("Property `{0}` refers to an object that does not exist, could not find `{1}`"),
  E4016(
      "Object referenced by the `{0}` property is already associated with another object, value: `{1}`"),
  E4094(
      "Property `{0}` must refer to an unassigned `{1}` file resource uploaded by the current user, but was given `{2}`"),
  E4017("RenderingType `{0}` is not supported for ValueType `{1}`"),
  E4018("Property `{0}` must be set when property `{1}` is `{2}`"),
  E4019("Failed to parse pattern `{0}` {1}"),
  E4020("The value `{0}` does not conform to the attribute pattern `{1}`"),
  E4021("ID-pattern is required to have 1 generated segment (RANDOM or SEQUENTIAL)"),
  E4022("Pattern `{0}` does not conform to the value type `{1}`"),
  E4023("Property `{0}` can not be set when property `{1}` is `{2}`"),
  E4024("Property `{0}` must be set when property `{1}` is `{2}`"),
  E4025("Properties `{0}` and `{1}` are mutually exclusive and cannot be used together"),
  E4026("One of the properties `{0}` and `{1}` is required when property `{2}` is `{3}`"),
  E4027("Value `{0}` is not a valid for property `{1}`"),
  E4028("Option set `{0}` already contains option `{1}`"),
  E4029("Job parameters cannot be null for job type: {0}"),
  E4030("Object could not be deleted because it is associated with another object: {0}"),
  E4031("Property `{0}` requires a valid JSON payload, was given `{1}`"),
  E4032("Patch path `{0}` is not supported"),

  /* ProgramRuleAction validation */
  E4033("A program rule action of type `{0}` associated with program rule name `{1}` is invalid"),
  E4034("ProgramNotificationTemplate `{0}` associated with program rule name `{1}` does not exist"),
  E4035("ProgramNotificationTemplate cannot be null for program rule name `{0}`"),
  E4036("ProgramStageSection cannot be null for program rule `{0}`"),
  E4037("ProgramStageSection `{0}` associated with program rule `{1}` does not exist"),
  E4038("ProgramStage cannot be null for program rule `{0}`"),
  E4039("ProgramStage `{0}` associated with program rule `{1}` does not exist"),
  E4040("Option cannot be null for program rule `{0}`"),
  E4041("Option `{0}` associated with program rule `{1}` does not exist"),
  E4042("OptionGroup cannot be null for program rule `{0}`"),
  E4043("OptionGroup `{0}` associated with program rule `{1}` does not exist"),
  E4044("DataElement or TrackedEntityAttribute cannot be null for program rule `{0}`"),
  E4045("DataElement `{0}` associated with program rule `{1}` does not exist"),
  E4046("TrackedEntityAttribute `{0}` associated with program rule `{1}` does not exist"),
  E4047("DataElement `{0}` is not linked to any ProgramStageDataElement for program rule `{1}`"),
  E4048(
      "TrackedEntityAttribute `{0}` is not linked to ProgramTrackedEntityAttribute for program rule `{1}`"),
  E4049("Property `{0}` requires a valid username, was given `{1}`"),
  E4054("Property `{0}` already exists, was given `{1}`."),
  E4056("Property `{0}` can not be changed, was given `{1}`."),
  E4055("User needs to have at least one user role associated with it"),
  E4050(
      "One of DataElement, TrackedEntityAttribute or ProgramRuleVariable is required for program rule `{0}`"),
  E4093("ProgramRuleAction `{0}` must reference a program rule"),

  /* ProgramRuleVariable validation */
  E4051("A program rule variable with name `{0}` and program uid `{1}` already exists"),
  E4052(
      "For program rule variable with name `{0}` following keywords are forbidden : and , or , not"),
  E4053("Program stage `{0}` must reference a program"),
  E4057("The Program Rule name {0} already exist in Program {1}"),

  E4058("Program Rule `{0}` with Action Type `{1}` has irrelevant reference objects"),
  E4059("ProgramRuleVariable `{0}` with source type `{1}` requires a data element"),
  E4089("ProgramRuleVariable `{0}` with source type `{1}` requires a tracked entity attribute"),
  E4090("ProgramRuleVariable `{0}` is missing a source type"),
  E4091("ProgramRuleVariable `{0}` with source type `{1}` requires a program stage"),
  E4092("ProgramRuleVariable `{0}` with source type `{1}` requires a value type"),

  /* Metadata Validation (continued) */
  E4060("Object could not be deleted: {0}"),
  E4061("DashboardItem `{0}` object reference `{1}` with id `{2}` not found"),
  E4062(
      "Start date or end date have to be specified when date period type is set to ABSOLUTE for item `{0}`"),
  E4063("Assigned users cannot be empty when assigned user mode is set to PROVIDED"),
  E4064("Organisation unit cannot be empty with `{0}` org unit mode"),
  E4065("Data item UID is missing in filter"),
  E4066("No data element found for item: `{0}`"),
  E4067("Attribute UID is missing in filter"),
  E4068("No tracked entity attribute found for attribute: `{0}`"),
  E4069("DashboardItem `{0}` object reference `{1}` with id `{2}` not accessible"),
  E4070("Dashboard `{0}` has a layout with more than 60 columns. `{1}` columns found"),
  E4071("Program indicator `{0}` category mapping `{1}` not found in program `{2}`"),
  E4072("Program `{0}` category mapping `{1}` category `{2}` not found"),
  E4073("Program `{0}` category `{1}` mapping `{2}` option `{3}` not found"),
  E4074("Program indicator `{0}` {1} category `{2}` needs a category mapping in the program"),
  E4075("Program `{0}` has an invalid category mapping `{1}`"),
  E4076("Program `{0}` has duplicate category mapping `{1}`"),
  E4077("Program `{0}` category `{1}` has duplicate category mapping name `{2}`"),
  E4078(
      "Multiple Category Options `{0}` while disaggregating Program Indicator `{1}`-`{2}` Category Combo `{3}`-`{4}` Category `{5}`-`{6}`"),
  E4079(
      "Program `{0}` category mapping `{1}` has multiple option mappings for Category Option `{2}`"),
  E4080("Program `{0}` category mapping `{1}` has an invalid option mapping `{1}`"),
  E4081(
      "The preferred search operator `{0}` provided for the tracked entity attribute `{1}` is not part of the supported tracker operators `{2}`"),
  E4082(
      "The preferred search operator `{0}` is blocked for the selected tracked entity attribute `{1}`"),

  E4083(
      "ProgramRule `{0}` must be associated with a Tracker Program (a program with registration)"),
  E4084("ProgramStage `{0}` is not part of Program `{1}`"),
  E4085("Program is required for tracker data synchronization job"),
  E4086("Program `{0}` does not exist"),
  E4087("Program `{0}` must be of type `{1}`"),
  E4088(
      "The operator(s) `{0}` cannot be blocked. The following operators cannot be blocked: `{1}`."),

  /* SQL views */
  E4300("SQL query is null"),
  E4301("SQL query must be a select query"),
  E4302("SQL query can only contain a single semi-colon at the end of the query"),
  E4303("Variables contain null key"),
  E4304("Variables contain null value"),
  E4305("Variable params are invalid: `{0}`"),
  E4306("Variables are invalid: `{0}`"),
  E4307("SQL query contains variables not provided in request: `{0}`"),
  E4308("Criteria params are invalid: `{0}`"),
  E4309("Criteria values are invalid: `{0}`"),
  E4310("SQL query contains references to protected tables"),
  E4311("SQL query contains illegal keywords"),
  E4312("Current user is not authorised to read data from SQL view: `{0}`"),
  E4313("SQL query contains variable names that are invalid: `{0}`"),
  E4314("Provided `{0}`: (`{1}`) are not part of the selected `{2}`"),
  E4315("Provided program: (`{0}`) is without registration"),

  /* Preheat */
  E5000(
      "Found matching object for reference, but import strategy is CREATE. Identifier was {0}, and object was {1}."),
  E5001("No matching object for reference. Identifier was {0}, and object was {1}."),
  E5002("Invalid reference {0} on object {1} for association `{2}`"),
  E5003("Property `{0}` with value `{1}` on object {2} already exists on object {3}"),
  E5004(
      "Id `{0}` for type `{1}` exists on more than 1 object in the payload, removing all but the first found"),
  E5005("Properties `{0}` in objects `{1}` must be unique within the payload"),
  E5006(
      "Non-owner reference {0} on object {1} for association `{2}` disallowed for payload for ERRORS_NOT_OWNER"),
  E5007("Duplicate reference {0} on object {1} for association `{2}`"),
  E5008("READ access is required for reference {0} on object {1} for association `{2}`"),

  /* Metadata import */
  E6000("Program `{0}` has more than one Enrollment"),
  E6001(
      "Program stage `{0}` has invalid next event scheduling property `{1}`"
          + "This property need to be data element of value type date and belong the program stage"),
  E6002("Class name {0} is not supported"),
  E6003("Could not patch object with id {0}"),
  E6004("Attribute `{0}` has invalid GeoJSON value"),
  E6005("Attribute `{0}` has unsupported GeoJSON value"),
  E6006("AttributeValue `{0}` is an invalid integer value"),
  E6007("AttributeValue `{0}` is an invalid positive integer value"),
  E6008("AttributeValue `{0}` is an invalid number value"),
  E6009("AttributeValue `{0}` is an invalid zero or positive integer value"),
  E6010("AttributeValue `{0}` is an invalid percentage value"),
  E6011("AttributeValue `{0}` is an invalid Unit Interval value"),
  E6012("Attribute `{0}` is not assigned to `{1}`"),
  E6013("AttributeValue `{0}` is an invalid negative integer value"),
  E6014("AttributeValue `{0}` is an invalid date value"),
  E6015("AttributeValue `{0}` is an invalid datetime value"),
  E6016("AttributeValue `{0}` is an invalid boolean value"),
  E6017("AttributeValue `{0}` is an invalid true value"),
  E6018("AttributeValue `{0}` is an invalid email value"),
  E6019("AttributeValue `{0}` is an invalid `{1}` ID"),
  E6020("AttributeValue `{0}` is an invalid username"),
  E6021("AttributeValue `{0}` is an invalid phone number"),
  E6022("Object cannot reference itself by property `{0}`"),
  E6023("Type `{0}` cannot be imported via metadata"),
  E6024("Object reference `{0}` is not of the form `type:id`"),
  E6026("Type `{0}` is not supported as a dependency export root, supported types are: {1}"),
  E6028("At least one `objects` parameter must be given, of the form `type:id`"),
  E6029(
      "Type `{0}` is not yet available for multi-object dependency export, use that type''s"
          + " single-object metadata endpoint instead. Available types: {1}"),

  /* File resource */
  E6100("Filename not present"),
  E6101("File type not allowed"),
  E6102("File content could not be stored"),
  E6103("File resource appears to have no content"),

  /* Users */
  E6200("Feedback message recipients user group not defined"),
  E6201("User account not found"),
  E6202("User account does not have a valid email address"),
  E6203("SMTP server/email sending is not available"),
  E6204("Username is already taken"),
  E6205("Restore token does not exist"),
  E6206("Restore type does not exist"),
  E6207("Restore token is not in valid format"),
  E6208("Restore token is incorrect"),
  E6209("Restore token is not set for user account"),
  E6210("Restore expiration date is not set for user account"),
  E6211("User account restore invitation has expired"),

  /* Data exchange */
  E6300("DHIS 2 client request failed: {0} {1}"),
  E6301("Aggregate data exchange not found or not accessible: `{0}`"),
  E6302("Aggregate data exchange must specify at least one source request: `{0}`"),
  E6303(
      "Aggregate data exchange source request must contain at least one data item, one period and one org unit"),
  E6304("Aggregate data exchange target API must be specified when target type is EXTERNAL"),
  E6305(
      "Aggregate data exchange target API must specify either access token or username and password"),
  E6306("Aggregate data exchange source using periods of different types: `{0}` ({1}) vs `{2}`"),
  E6307(
      "Aggregate data exchange source request contains data item with unsupported type: `{0}`, allowed types are: {1}"),

  /*Analytics table hook*/
  E6400("Analytics table hook `{0}` is a duplicate of `{1}`"),

  /* Scheduling */
  E7000("Job of same type already scheduled with cron expression: `{0}`"),
  E7003("Only interval property can be configured for non configurable job type: `{0}`"),
  E7004("Cron expression must be not null for job with scheduling type CRON: `{0}`"),
  E7005("Cron expression is invalid: `{0}`"),
  E7006("Failed to execute job: `{0}`"),
  E7007("Delay must be not null for job with scheduling type FIXED_DELAY: `{0}`"),
  E7010("Failed to validate job runtime: `{0}`"),
  E7020("Job queue does not exist: `{0}`"),
  E7021("Job queue already exist: `{0}`"),
  E7022("Job `{0}` is already used in another queue: `{1}`"),
  E7023("Job `{0}` is a system job and as such cannot be added to a queue.`"),
  E7024("Job queue must have at least two jobs."),

  /* Aggregate analytics */
  E7100("Query parameters cannot be null"),
  E7101("At least one dimension must be specified"),
  E7102(
      "At least one data dimension item or data element group set dimension item must be specified"),
  E7103("Dimensions cannot be specified as dimension and filter simultaneously: `{0}`"),
  E7104("At least one period as dimension or filter, or start and dates, must be specified"),
  E7105("Periods and start and end dates cannot be specified simultaneously"),
  E7106("Start date cannot be after end date"),
  E7107("Start and end dates cannot be specified for reporting rates"),
  E7108("Only a single indicator can be specified as filter"),
  E7109("Only a single reporting rate can be specified as filter"),
  E7110("Category option combos cannot be specified as filter"),
  E7111("Dimensions cannot be specified more than once: `{0}`"),
  E7112("Reporting rates can only be specified together with dimensions of type: `{0}`"),
  E7113("Assigned categories cannot be specified when data elements are not specified"),
  E7114("Assigned categories can only be specified together with data elements"),
  E7115("Data elements must be of a value and aggregation type that allow aggregation: `{0}`"),
  E7116("Indicator expressions cannot contain cyclic references: `{0}`"),
  E7117("A data dimension 'dx' must be specified when output format is DATA_VALUE_SET"),
  E7118("A period dimension 'pe' must be specified when output format is DATA_VALUE_SET"),
  E7119(
      "An organisation unit dimension 'ou' must be specified when output format is DATA_VALUE_SET"),
  E7120("User: `{0}` is not allowed to view org unit: `{1}`"),
  E7121("User: `{0}` is not allowed to read data for `{1}`: `{2}`"),
  E7122("Data approval level does not exist: `{0}`"),
  E7123("Current user is constrained by a dimension but has access to no dimension items: `{0}`"),
  E7124("Dimension is present in query without any valid dimension options: `{0}`"),
  E7125("Dimension identifier does not reference any dimension: `{0}`"),
  E7126("Column must be present as dimension in query: `{0}`"),
  E7127("Row must be present as dimension in query: `{0}`"),
  E7128("Query result set exceeded max limit: `{0}`"),
  E7129("Program is specified but does not exist: `{0}`"),
  E7130("Program stage is specified but does not exist: `{0}`"),
  E7131("Query failed, likely because the query timed out"),
  E7132("Expression violation. Maybe an indicator caused division by zero?"),
  E7133("Query cannot be executed, possibly because of invalid types or invalid operation"),
  E7134("Cannot retrieve total value for data elements with skip total category combination"),
  E7135("Date time is not parsable: `{0}`"),
  E7136("Query exceeded the maximum allowed execution time"),
  E7137("Expression is not parsable: `{0}`"),
  E7138("Invalid offset: `{0}`"),
  E7139("Parameters programStatus and enrollmentStatus cannot be used together"),
  E7140(
      "Parameters programStatus/enrollmentStatus must be of the form: [programUid].[ENROLLMENT_STATUS]"),
  E7141("Parameter eventStatus must be of the form: [programUid].[programStageUid].[EVENT_STATUS]"),
  E7142("Program(s) `{0}` are not defined on Tracked Entity Type `{1}`"),
  E7143("Organisation unit or organisation unit level is not valid"),
  E7144(
      "Query failed because a referenced table does not exist. Please ensure analytics job was run"),
  E7145("Query failed because of a syntax error"),
  E7146("A {0} date was not specified in periods, dimensions, filters"),
  E7147("Query failed because of a missing column: `{0}`"),
  E7148("Could not create CTE SQL query, unexpected error: `{0}`"),
  E7149("Invalid measure filter operator: `{0}`"),
  E7150("No periods found for subexpression query"),
  E7151("Too many combinations of columns or rows."),
  E7152("Periods as filter not supported with Indicator with period offset"),
  E7153(
      "Query would compute `{0}` indicator values, more than the max of `{1}`. Remove dimensions or dimension items, or move dimensions to filters"),
  E7154(
      "Invalid reference. Analytics tables may be outdated (full export might be required), or the column is invalid. Ask your administrator"),
  /* Analytics outliers */

  E7180(
      "The analytics outliers data does not exist. Please ensure analytics job was run and did not skip the outliers"),
  E7181("Column `{0}` specified, in orderBy, is not eligible for orderBy or does not exist"),

  /* Event analytics */
  E7200(Constants.AT_LEAST_ONE_ORGANISATION_UNIT_MUST_BE_SPECIFIED),
  E7201("Dimensions cannot be specified more than once: `{0}`"),
  E7202("Query items cannot be specified more than once: `{0}`"),
  E7204("Value dimension or aggregate data must be specified when aggregation type is specified"),
  E7205("Start and end date or at least one period must be specified"),
  E7206("Start date is after end date: `{0}`, `{1}`"),
  E7207("Page number must be a positive number: `{0}`"),
  E7208("Page size must be zero or a positive number: `{0}`"),
  E7209("Limit is larger than max limit: `{0}`, `{1}`"),
  E7210("Time field is invalid: `{0}`"),
  E7211("Org unit field is invalid: `{0}`"),
  E7212("Cluster size must be a positive number: `{0}`"),
  E7213("Bbox is invalid, must be on format: 'min-lng,min-lat,max-lng,max-lat': `{0}`"),
  E7214("Cluster field must be specified when bbox or cluster size are specified"),
  E7215("Query item cannot specify both legend set and option set: `{0}`"),
  E7216("Query item must be aggregateable when used in aggregate query: `{0}`"),
  E7217("User is not allowed to view event analytics data: `{0}`"),
  E7218("Spatial database support is not enabled"),
  E7219(
      "Data element must be of value type coordinate or org unit to be used as coordinate field: `{0}`"),
  E7220(
      "Attribute must be of value type coordinate or org unit to be used as coordinate field: `{0}`"),
  E7221("Coordinate field is invalid: `{0}`"),
  E7222("Query item or filter is invalid: `{0}`"),
  E7223(
      "Value does not refer to a data element or attribute which are numeric or boolean and part of the program: `{0}`"),
  E7224(
      "Item identifier does not reference any data element, attribute or indicator part of the program: `{0}`"),
  E7225(
      "Program stage is mandatory for data element dimensions in enrollment analytics queries: `{0}`"),
  E7226("Dimension is not a valid query item: `{0}`"),
  E7227("Relationship entity type not supported: `{0}`"),
  E7228("Fallback coordinate field is invalid: `{0}` "),
  E7229("Query operator `{0}` does not allow missing values"),
  E7230("Header param `{0}` does not exist"),
  E7231("Legacy `{0}` can be updated only through event visualizations"),
  E7232("Fallback coordinate field is invalid: `{0}`"),
  E7234("Query filter: `{0}` not valid for query item value type: `{1}`"),
  E7235("Either programId or programStageId must be specified"),
  E7236("Program stage '{0}' is not associated to program '{0}'"),
  E7237("Sorting must have a valid dimension and a direction"),
  E7238("Sorting dimension ‘{0}’ is not a column"),
  E7239("Invalid operator for 'null' value: `{0}`"),
  E7240("Event query with org unit ownership does not support time fields"),
  E7241("Stage parameter cannot be used with stage-specific dimension identifiers"),
  E7242(
      "Period dimension cannot be used with stage-specific date dimensions (ie: EVENT_DATE, SCHEDULED_DATE)"),
  E7243("Duplicate stage dimension identifier: `{0}`"),
  E7244("Multiple stages in stage-specific dimensions are not allowed: `{0}`"),
  E7245("Program stage `{0}` does not belong to program `{1}`"),
  E7246("Sorting by `{0}` requires ENROLLMENT_OU as a dimension or filter"),
  E7247("Query filter keyword `{0}` can only be used with option set dimensions"),

  /* TE analytics */
  E7250("Dimension is not a fully qualified: `{0}`"),
  E7251("Query does not support program indicators: `{0}`"),
  E7252("Sorting is only supported on grouped dimensions in an aggregate query: `{0}`"),
  E7253(
      "Dimension `{0}` is not supported for program stage `{1}`. Only event-level dimensions are supported for stage-specific scope"),
  E7254("Aggregation type is not supported by tracked entity aggregate queries: `{0}`"),
  E7255("Aggregation type `{0}` requires the `value` parameter"),
  E7256("Value `{0}` is not a numeric tracked entity attribute of tracked entity type `{1}`"),
  E7257(
      "Value `{0}` does not reference a numeric data element of a program stage; expected format `programUid.programStageUid.dataElementUid`"),
  E7258(
      "Dimension is not supported as a group by in a tracked entity aggregate query: `{0}`. Supported dimensions are the registration organisation unit, tracked entity static fields, tracked entity attributes, and program or program stage scoped organisation units, dates, statuses and data elements"),
  E7259("Dimension `{0}` is not supported for a program without registration"),
  E7260("Dimension `{0}` must specify organisation units in an aggregate query"),
  E7262("Sorting by `{0}` requires the `{1}` dimension"),
  E7263(
      "Dimensions `{0}` and `{1}` are reported under the same name `{2}` in a tracked entity aggregate query. Request one offset of a program stage dimension at a time"),
  E7264("Repeatable stage offset is not supported in `value`: `{0}`"),
  E7265("Value `{0}` has aggregation type NONE, specify an `aggregationType`"),
  E7266(
      "Value `{0}` must be a data element prefixed with a program stage that contains it, or an attribute of the program without a stage prefix"),
  E7267(
      "Aggregation type `{0}` is not supported by enrollment aggregate queries, specify `aggregationType` as one of COUNT, SUM, AVERAGE, MIN, MAX, STDDEV or VARIANCE"),
  E7268("Category `{0}` is not part of the category combination of program `{1}`"),
  E7269("Category option group set `{0}` is not supported in enrollment analytics"),
  E7270(
      "Date range `{0}` is not supported as a dimension in aggregate queries, use it as a filter instead"),
  E7271(
      "Stage date dimension `{0}` combines a date range with other items, a date range must be the only item of a stage date dimension in aggregate queries"),
  E7272(
      "Program stage specific category `{0}` is not supported in enrollment analytics, use the category without a program stage prefix"),

  /* Org unit analytics */
  E7300(Constants.AT_LEAST_ONE_ORGANISATION_UNIT_MUST_BE_SPECIFIED),
  E7301("At least one organisation unit group set must be specified"),
  E7302(
      "Invalid organisation unit sets specified: `{0}`. Please verify it and also ensure that the analytics job was run"),

  /* Debug analytics */
  E7400("Debug query must contain at least one data element, one period and one organisation unit"),

  /* Validation Results API */
  E7500("Organisation unit does not exist: `{0}`"),
  E7501("Validation rule does not exist: `{0}`"),
  E7502("Filter for period is not valid: `{0}`"),
  E7503("Filter for created date period is not valid: `{0}`"),

  /* (Old) Data import validation */
  /* E7600-E7610 retired */
  E7605("All compulsory data element operands need to be filled: `{0}`"),
  E7611("Period not valid: `{0}`"),
  /* E7612-E7616 retired */
  E7617("Organisation unit: `{0}` not in hierarchy of current user: `{1}`"),
  /* E7618-E7621 retired */
  E7622("Current user `{0}` has no access to any organisation unit data"),
  /* E7630-E7645 retired */

  /* Data store query validation */
  E7650("Not a valid path: `{0}`"),
  E7651("Illegal fields expression, expected `,`, `[` or `]` at position {0} but found `{1}`"),
  E7652("Illegal filter expression `{0}`: {1}"),
  E7653("Illegal filter `{0}`: {1}"),

  /* GeoJSON import validation and conflicts */
  E7700("Error reading JSON input: {0}"),
  E7701("Input is not a valid GeoJSON document: {0}"),
  E7702("GeoJSON attribute does not exist: {0}"),
  E7703("GeoJSON attribute is not of type {0} but: {1}"),
  E7704("GeoJSON attribute is not applicable to organisation units"),
  E7705("GeoJSON feature lacks identifier property: `{0}`"),
  E7706("GeoJSON feature lacks geometry property"),
  E7707("GeoJSON geometry is not valid"),
  E7708("GeoJSON target organisation unit does not exist"),
  E7709("Organisation unit could not be updated with new GeoJSON geometry"),
  E7710("User is not allowed to update the target organisation unit"),
  E7711("Organisation unit cannot be uniquely identified by its name"),
  E7712("GeoJSON geometry coordinates must be non empty but was: `{0}`"),

  /* Data entry (SQL backed implementation) */
  // set level decoding and general input issues
  E8000("Atomic mode requires all values to be valid but only {0}/{1} were. First issue: {2}"),
  E8001("PDF input does not support Acro fields"),
  E8002("Data set detection failed, found multiple sets: `${datasets:{0}}`"),
  E8003("Data set detection failed, found no set for data element(s): `${elements:{0}}`"),
  E8004("Data set UID not valid: `${id:{0}}`"),
  E8005("Data set not found: `${id:{0}}`"),
  E8006("PDF file error : ${error:{0}}"),
  E8007("XML file error : ${error:{0}}"),
  E8008("Data set `completeDate` is not a valid date string: `${date:{0}}`"),
  E8009(
      "Data set `completeDate` requires data set, org unit, period and attribute option combo to be defined at the group level."),

  // set level current user access issues: Current user cannot enter...
  E8010("Current user cannot enter data for data set: `${ds:{0}}`"),
  E8011("Current user cannot enter data for org unit(s): `${units:{0}}`"),
  E8012("Current user cannot enter data for category option(s): `${options:{0}}`"),
  // set level model consistency issues: X not usable with Y
  E8020("Data set ${ds:{0}} not usable with data element(s): `${elements:{1}}`"),
  E8021("Data set ${ds:{0}} not usable with period(s): `${periods:{1}}`"),
  E8022("Data set ${ds:{0}} not usable with org unit(s): `${units:{1}}`"),
  E8023("Data set ${ds:{0}} not usable with attribute option combo(s): `${combos:{1}}`"),
  E8024(
      "Data set ${ds:{0}} + data element ${de:{1}} not usable with category option combo(s): `${combos:{2}}`"),
  E8025("Attribute option combo ${combo:{0}} not usable with org unit(s): `${units:{1}}`"),
  // set level timeliness issues: untimely data entry...
  E8030("Untimely data entry for data set ${ds:{0}} and period(s): `${periods:{1}}`"),
  E8031("Untimely data entry for org unit ${unit:{0}} and period(s): `${periods:{1}}`"),
  E8032(
      "Untimely data entry for attribute option combo ${combo:{0}} and period(s): `${periods:{1}}`"),
  E8033(
      "Untimely data entry (already approved) for attribute option combo ${combo:{0}}, org unit ${unit:{1}} and periods: `${periods:{2}}`"),
  E8034("Data set deletion scope ID refers to a non-existing object: `${id:{0}}`"),
  E8035("Data set deletion scope ID is not a valid UID: `${id:{0}}`"),
  E8036("Data value import error: ${error:{0}}"),
  // value level decoding and input issues
  E8100("Value #${index:{0}} period not defined in group or value: `${dv:{1}}`"),
  E8101("Value #${index:{0}} data set is required to decode category options: `${options:{1}}`"),
  E8102("Value #${index:{0}} data element not defined in group or value: `${dv:{1}}`"),
  E8103("Value #${index:{0}} data element not found: `${id:{1}}`"),
  E8104("Value #${index:{0}} data element UID not valid: `${uid:{1}}`"),
  E8105("Value #${index:{0}} org unit not defined in group or value: `${dv:{1}}`"),
  E8106("Value #${index:{0}} org unit UID is not valid: `${uid:{1}}`"),
  E8107("Value #${index:{0}} org unit not found: `${id:{1}}`"),
  E8108("Value #${index:{0}} category option combo not found: `${id:{1}}`"),
  E8109("Value #${index:{0}} category option combo UID is not valid: `${uid:{1}}`"),
  E8110("Value #${index:{0}} attribute option combo not found: `${id:{1}}`"),
  E8111("Value #${index:{0}} attribute option combo UID is not valid: `${uid:{1}}`"),
  // value level, value and comment validity issues
  E8120("Value #${index:{0}} value is required"),
  E8121("Value #${index:{0}} value or comment is required"),
  E8122("Value #${index:{0}} value `${value:{1}}` is no valid ${type:{2}}: ${reason:{3}}"),
  E8123(
      "Value #${index:{0}} value `${value:{1}}` is no valid option for data element `${element:{2}}`"),
  E8124("Value #${index:{0}} comment is restricted to options and does not allow `${comment:{1}}`"),
  E8125("Value #${index:{0}} comment too long (max ${max:{1}} characters)"),
  E8126("Value #${index:{0}} category combo not found: `${combo:{1}}`"),
  E8127(
      "Value #${index:{0}} category combo ${combo:{1}} has no option combo for options: `${options:{2}}`"),
  E8128("Value #${indexes:{0}} all affect the same data value: `${key:{1}}`"),

  /* Data export - data encoding */
  E8200(
      "Export as ${schema:{0}} not possible as the property is undefined for data set: `${id:{1}}`"),
  E8201(
      "Export as ${schema:{0}} not possible as the property is undefined for data element(s): `${ids:{1}}`"),
  E8202(
      "Export as ${schema:{0}} not possible as the property is undefined for org unit(s): `${ids:{1}}`"),
  E8203(
      "Export as ${schema:{0}} not possible as the property is undefined for category option combo(s): `${ids:{1}}`"),
  E8204(
      "Export as category ${schema:{0}} and category options ${schema:{1}} not possible as the property is undefined for at least one of them linked to category option combo(s): `${ids:{1}}`"),

  /*
  URL parameter validation (e.g. query APIs)
   */
  E8300("Parameter `${name:{0}}` is required but not specified"),
  E8301("Parameter `${name:{0}}` must be positive, but was: ${value:{1}}"),
  E8302("Parameter `${name:{0}}` must not be negative, but was: ${value:{1}}"),
  E8303("Parameter `${name:{0}}` requires parameter `${name2:{1}}` which was not specified"),
  E8304("Parameter `${name:{0}}` is mutually exclusive with parameter `${name2:{1}}`"),
  E8305("Parameter `${name:{0}}` requires (at least) `${n:{1}}` values, but got: ${value:{2}}");

  private final String message;

  ErrorCode(String message) {
    // this is a little trick that allows to name the placeholders (optional)
    // using ${name:default} syntax where the "default" picked
    // is always the {index} syntax originally used by the message template
    this.message = TextUtils.replace(message, Map.of());
  }

  /**
   * {@link ErrorCode}s are deserialized from DB in a few places, so we have to make sure deleted
   * codes do not cause a racket. Therefore, any reasonable unknown code maps to {@link
   * ErrorCode#E0000}.
   */
  @JsonCreator
  public static ErrorCode of(String code) {
    if (code == null) return null;
    try {
      return ErrorCode.valueOf(code);
    } catch (IllegalArgumentException ex) {
      if (code.matches("E[1-9][0-9]{3}")) return ErrorCode.E0000;
      throw ex;
    }
  }

  private static class Constants {
    public static final String AT_LEAST_ONE_ORGANISATION_UNIT_MUST_BE_SPECIFIED =
        "At least one organisation unit must be specified";
  }
}
