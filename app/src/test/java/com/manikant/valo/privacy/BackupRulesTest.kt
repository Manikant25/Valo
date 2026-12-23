package com.manikant.valo.privacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Nothing sensitive leaves the phone through Auto Backup (Android 11 and lower), cloud backup or
 * device transfer (Android 12+): the ledger database, downloaded models, preferences and anything
 * else Valo stores (APP_SPEC §11, "Cloud backup and device-transfer exclusion ... with a test").
 * Reads the rule files and the manifest that ship in `:app`.
 */
class BackupRulesTest {

    @Test
    fun theManifestTurnsBackupOffAndPointsAtBothRuleFiles() {
        val application = parseXml(appSource("AndroidManifest.xml").readText()).children("application").single()
        // false: no Auto Backup on Android 11 and lower, and no cloud backup on 12+. Device transfer
        // on 12+ ignores this flag and follows data_extraction_rules.xml.
        assertEquals("false", application.getAttributeNS(ANDROID_NS, "allowBackup"))
        assertEquals("@xml/data_extraction_rules", application.getAttributeNS(ANDROID_NS, "dataExtractionRules"))
        assertEquals("@xml/backup_rules", application.getAttributeNS(ANDROID_NS, "fullBackupContent"))
        // Fragile user data would offer to keep the data on the phone after Valo is uninstalled.
        assertNotEquals("true", application.getAttributeNS(ANDROID_NS, "hasFragileUserData"))
    }

    @Test
    fun cloudBackupExcludesEverySensitivePath() {
        assertExcludesAll(dataExtractionRules().children("cloud-backup").single(), "cloud-backup")
    }

    @Test
    fun deviceTransferExcludesEverySensitivePath() {
        assertExcludesAll(dataExtractionRules().children("device-transfer").single(), "device-transfer")
    }

    @Test
    fun autoBackupOnOlderAndroidExcludesEverySensitivePath() {
        val rules = parseXml(appSource("res/xml/backup_rules.xml").readText())
        assertEquals("full-backup-content", rules.tagName)
        assertExcludesAll(rules, "full-backup-content")
    }

    @Test
    fun theCheckCatchesAMissingExclusionAndASensitiveInclude() {
        val databaseOnly = parseXml(
            """
            <full-backup-content>
                <exclude domain="database" path="valo.db" />
                <include domain="file" path="datastore/" />
            </full-backup-content>
            """.trimIndent(),
        )
        val problems = BackupRules.problems(databaseOnly)
        assertTrue(problems.any { "valo.db-wal" in it })
        assertTrue(problems.any { "models/" in it && "not excluded" in it })
        assertTrue(problems.any { "datastore/" in it && "included" in it })
        // The root domain holds files/, databases/ and shared_prefs/, but not external files.
        val rootOnly = BackupRules.problems(parseXml("""<x><exclude domain="root" path="." /></x>"""))
        assertEquals(listOf("external"), rootOnly.map { it.substringBefore(':') }.distinct())
    }

    private fun dataExtractionRules(): Element =
        parseXml(appSource("res/xml/data_extraction_rules.xml").readText()).also {
            assertEquals("data-extraction-rules", it.tagName)
        }

    private fun assertExcludesAll(section: Element, name: String) {
        val problems = BackupRules.problems(section)
        assertTrue("$name:\n" + problems.joinToString("\n"), problems.isEmpty())
    }
}

/** What [problems] checks a set of backup `<include>`/`<exclude>` rules against. */
internal object BackupRules {

    /** A file in one of the backup domains, by its path inside that domain. */
    data class Sensitive(val domain: String, val path: String, val what: String)

    val SENSITIVE = listOf(
        Sensitive("database", "valo.db", "the ledger database"),
        Sensitive("database", "valo.db-wal", "the ledger's write-ahead log"),
        Sensitive("database", "valo.db-shm", "the ledger's shared memory file"),
        Sensitive("database", "valo.db-journal", "the ledger's rollback journal"),
        Sensitive("database", "androidx.work.workdb", "WorkManager's database"),
        Sensitive("file", "models/model.litertlm", "downloaded models (#46: filesDir/models/)"),
        Sensitive("file", "datastore/app_preferences.preferences_pb", "app preferences (DataStore)"),
        Sensitive("file", "datastore/widget_settings.preferences_pb", "widget settings and state"),
        Sensitive("file", "exports/export.csv", "exports and anything else in files/"),
        Sensitive("sharedpref", "valo_model_store.xml", "the model download's state (#46)"),
        Sensitive("sharedpref", "any.xml", "shared preferences"),
        Sensitive("external", "models/model.litertlm", "external files (debug models, perf files)"),
    )

    /** Where each domain lives inside the `root` domain (the app's data directory). */
    private val UNDER_ROOT = mapOf("file" to "files", "database" to "databases", "sharedpref" to "shared_prefs")

    /** One message per [SENSITIVE] path the rules in [section] would back up; empty when none. */
    fun problems(section: Element): List<String> {
        val excludes = section.children("exclude").map { it.getAttribute("domain") to it.getAttribute("path") }
        val includes = section.children("include").map { it.getAttribute("domain") to it.getAttribute("path") }
        return SENSITIVE.flatMap { file ->
            val name = "${file.domain}:${file.path} (${file.what})"
            listOfNotNull(
                "$name is not excluded".takeIf { excludes.none { (domain, path) -> covers(domain, path, file) } },
                "$name is included".takeIf { includes.any { (domain, path) -> covers(domain, path, file) } },
            )
        }
    }

    private fun covers(domain: String, rulePath: String, file: Sensitive): Boolean = when (domain) {
        file.domain -> covers(rulePath, file.path)
        "root" -> UNDER_ROOT[file.domain]?.let { covers(rulePath, "$it/${file.path}") } == true
        else -> false
    }

    /** `.` is the whole domain; a folder covers everything under it. */
    private fun covers(rulePath: String, path: String): Boolean {
        val rule = rulePath.removePrefix("./").trimEnd('/')
        return rule == "." || rule == path || path.startsWith("$rule/")
    }
}
