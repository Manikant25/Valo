package com.manikant.valo.core.database.mapper

import com.manikant.valo.core.database.entity.LearnedTemplateEntity
import com.manikant.valo.core.database.entity.MerchantEntity
import com.manikant.valo.core.database.entity.RuleEntity
import com.manikant.valo.core.model.LearnedTemplate
import com.manikant.valo.core.model.Merchant
import com.manikant.valo.core.model.Rule
import com.manikant.valo.core.model.TxnKind
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

fun Merchant.toEntity() = MerchantEntity(
    id = id,
    displayName = displayName,
    aliases = Json.encodeToString(aliasesSerializer, aliases),
    categoryId = categoryId,
)

fun MerchantEntity.toModel() = Merchant(
    id = id,
    displayName = displayName,
    aliases = Json.decodeFromString(aliasesSerializer, aliases),
    categoryId = categoryId,
)

fun Rule.toEntity() = RuleEntity(id = id, matcher = matcher, categoryId = categoryId, kind = kind?.name)

fun RuleEntity.toModel() = Rule(id = id, matcher = matcher, categoryId = categoryId, kind = kind?.let(TxnKind::valueOf))

fun LearnedTemplate.toEntity() = LearnedTemplateEntity(
    id = id,
    senderHeader = senderHeader,
    pattern = pattern,
    fieldMap = Json.encodeToString(fieldMapSerializer, fieldMap),
    verifiedCount = verifiedCount,
)

fun LearnedTemplateEntity.toModel() = LearnedTemplate(
    id = id,
    senderHeader = senderHeader,
    pattern = pattern,
    fieldMap = Json.decodeFromString(fieldMapSerializer, fieldMap),
    verifiedCount = verifiedCount,
)

private val aliasesSerializer = ListSerializer(String.serializer())

private val fieldMapSerializer = MapSerializer(String.serializer(), String.serializer())
