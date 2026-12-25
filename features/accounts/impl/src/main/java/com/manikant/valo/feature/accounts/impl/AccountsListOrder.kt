package com.manikant.valo.feature.accounts.impl

/**
 * The keys of C-01's list in the order it shows them: the banner, then each group's heading and
 * rows, then the ones that aren't the user's. The list's rows rise in by their place here.
 */
internal fun AccountsUiState.Ready.listKeys(): List<String> = buildList {
    if (toConfirm > 0) add("banner")
    groups.forEach { (group, items) ->
        add("group-$group")
        items.forEach { add(it.instrument.id) }
    }
    if (notMine.isNotEmpty()) add("group-not-mine")
    notMine.forEach { add("not-mine-${it.id}") }
}
