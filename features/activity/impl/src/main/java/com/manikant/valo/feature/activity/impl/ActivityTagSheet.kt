package com.manikant.valo.feature.activity.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.component.ValoSheet
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.domain.ledger.merchant.Categories

/**
 * Tags a payment's payee: one of the user's own tags, a v1 category, or a new tag they name
 * ("Gym", "Vegetable seller"). Every payment to the payee, past and future, gets it, so Valo
 * learns how the user groups their spending.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class) // ValoSheet's state; FlowRow.
@Composable
internal fun TagSheet(
    row: ActivityRow,
    userCategories: List<String>,
    onTag: (categoryId: String?, name: String?) -> Unit,
    onDismiss: () -> Unit,
    onRemove: () -> Unit = {},
) {
    val payee = row.title ?: kindName(row.kind)
    var name by rememberSaveable(row.id) { mutableStateOf("") }
    val save = {
        if (name.isNotBlank()) {
            onTag(null, name.trim())
            onDismiss()
        }
    }
    ValoSheet(onDismissRequest = onDismiss, title = stringResource(R.string.activity_tag_title, payee)) {
        Text(
            stringResource(R.string.activity_tag_body, payee),
            style = ValoTheme.typography.bodyMd,
            color = ValoTheme.colors.content.secondary,
        )
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(MAX_TAG) },
            modifier = Modifier.fillMaxWidth().testTag(ACTIVITY_TAG_FIELD_TEST_TAG),
            label = { Text(stringResource(R.string.activity_tag_new)) },
            placeholder = { Text(stringResource(R.string.activity_tag_new_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { save() }),
        )
        ValoButton(onClick = save, enabled = name.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.activity_tag_save))
        }
        // Only a tag the user made can be taken away; a category Valo found is changed by tagging.
        if (row.categoryId != null && Categories.isUser(row.categoryId)) RemoveTag(payee, onRemove, onDismiss)
        Column(
            Modifier
                .heightIn(max = OPTIONS_MAX)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        ) {
            if (userCategories.isNotEmpty()) {
                OptionsHeading(R.string.activity_tag_yours)
                Options(userCategories, row.categoryId) { onTag(it, null).also { onDismiss() } }
            }
            OptionsHeading(R.string.activity_tag_categories)
            Options(
                Categories.ALL.filter {
                    it != Categories.CASH
                },
                row.categoryId,
            ) { onTag(it, null).also { onDismiss() } }
        }
    }
}

@Composable
private fun RemoveTag(payee: String, onRemove: () -> Unit, onDismiss: () -> Unit) {
    ValoOutlinedButton(
        onClick = {
            onRemove()
            onDismiss()
        },
        modifier = Modifier.fillMaxWidth().testTag(ACTIVITY_TAG_REMOVE_TEST_TAG),
    ) { Text(stringResource(R.string.activity_tag_remove)) }
    Text(
        stringResource(R.string.activity_tag_remove_body, payee),
        style = ValoTheme.typography.caption,
        color = ValoTheme.colors.content.tertiary,
    )
}

@Composable
private fun OptionsHeading(text: Int) {
    Text(stringResource(text), style = ValoTheme.typography.labelLg, color = ValoTheme.colors.content.secondary)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Options(ids: List<String>, current: String?, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        ids.forEach { id ->
            FilterChip(selected = id == current, onClick = { onPick(id) }, label = { Text(categoryName(id)) })
        }
    }
}

private const val MAX_TAG = 40
private val OPTIONS_MAX = 320.dp

const val ACTIVITY_TAG_FIELD_TEST_TAG = "activity_tag_field"
const val ACTIVITY_TAG_REMOVE_TEST_TAG = "activity_tag_remove"
