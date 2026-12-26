package com.manikant.valo.core.data.fixture

import com.manikant.valo.core.common.money.Money
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

// Readers for the generator's JSON: amounts are integer paise, absent values are JSON null.

internal fun JsonObject.array(key: String): List<JsonObject> = getValue(key).jsonArray.map { it.jsonObject }

internal fun JsonObject.obj(key: String): JsonObject = getValue(key).jsonObject

internal fun JsonObject.string(key: String): String? = get(key)?.takeUnless { it is JsonNull }?.jsonPrimitive?.content

internal fun JsonObject.money(key: String) = Money(getValue(key).jsonPrimitive.long, PersonaFixtureReader.CURRENCY)

internal fun JsonObject.amounts(key: String): Map<String, Money> =
    obj(key).mapValues { Money(it.value.jsonPrimitive.long, PersonaFixtureReader.CURRENCY) }

internal fun JsonObject.date(key: String): LocalDate = LocalDate.parse(string(key)!!)

/** A JSON array of strings (`ledger_ids`); empty when absent. */
internal fun JsonObject.ids(key: String): List<String> =
    get(key)?.takeUnless { it is JsonNull }?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
