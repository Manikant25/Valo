package com.manikant.valo.feature.settings.api

import kotlinx.serialization.Serializable

/**
 * T-07 Your data (APP_SPEC §8.9): the hub for moving, backing up, exporting and deleting. Opened
 * from Settings as a full screen with a back arrow.
 */
@Serializable
data object YourDataRoute

/** D-03, making a backup: an encrypted `.valo` file saved through the system file picker. */
@Serializable
data object BackupRoute

/**
 * D-03, restoring a backup file: pick the file, enter its passphrase, see what it holds, then
 * replace this phone's data and restart. Onboarding's *Moving from another phone?* (O-02) can
 * open this directly; nothing here assumes Settings opened it.
 */
@Serializable
data object RestoreBackupRoute

/** D-04, export to a spreadsheet: a zip of CSV files saved through the system file picker. */
@Serializable
data object ExportRoute

/** T-10 Delete everything: type to confirm, confirm again, then Valo's data is erased and it closes. */
@Serializable
data object DeleteEverythingRoute

/** Receipt photos (#304): the photos kept with scanned receipts, newest first, to view or delete. */
@Serializable
data object ReceiptPhotosRoute

/** One kept receipt photo, full size, by the id it was kept under. */
@Serializable
data class ReceiptPhotoRoute(val id: String)
