package com.happypuppy.neonbreaker

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ReleaseConfigTest {
    private fun resolveMainDir(): File {
        val candidates = listOf(
            File("src/main"),
            File("app/src/main"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate main directory from ${System.getProperty("user.dir")}")
    }

    @Test
    fun manifestWiresBackupAndDataExtractionRulesWithoutUnusedPermissions() {
        val manifest = File(resolveMainDir(), "AndroidManifest.xml").readText()
        assertTrue(
            "Manifest must enable allowBackup",
            manifest.contains("""android:allowBackup="true""""),
        )
        assertTrue(
            "Manifest must wire @xml/data_extraction_rules",
            manifest.contains("""android:dataExtractionRules="@xml/data_extraction_rules""""),
        )
        assertTrue(
            "Manifest must wire @xml/backup_rules",
            manifest.contains("""android:fullBackupContent="@xml/backup_rules""""),
        )
        assertTrue(
            "Manifest must declare VIBRATE permission for haptics",
            manifest.contains("""android.permission.VIBRATE"""),
        )
        assertTrue(
            "Manifest must declare android:appCategory=\"game\" for Android 16 large-screen orientation lock",
            manifest.contains("""android:appCategory="game""""),
        )
        assertTrue(
            "Manifest must declare smallestScreenSize in android:configChanges",
            manifest.contains("smallestScreenSize"),
        )
        assertFalse(
            "Offline game must not request INTERNET permission",
            manifest.contains("android.permission.INTERNET"),
        )
        assertFalse(
            "Offline game must not request AD_ID permission",
            manifest.contains("AD_ID"),
        )
    }

    @Test
    fun backupAndDataExtractionRulesIncludeGamePrefsXml() {
        val expectedPrefsFile = "${NeonBreakerRepository.PREFS_NAME}.xml"
        val xmlDir = File(resolveMainDir(), "res/xml")

        val backupRulesFile = File(xmlDir, "backup_rules.xml")
        assertTrue("Missing ${backupRulesFile.path}", backupRulesFile.isFile)
        val backupXml = backupRulesFile.readText()
        assertTrue(
            "backup_rules.xml must include $expectedPrefsFile",
            backupXml.contains("""<include domain="sharedpref" path="$expectedPrefsFile" />"""),
        )

        val extractionRulesFile = File(xmlDir, "data_extraction_rules.xml")
        assertTrue("Missing ${extractionRulesFile.path}", extractionRulesFile.isFile)
        val extractionXml = extractionRulesFile.readText()
        assertTrue(
            "data_extraction_rules.xml must declare cloud-backup",
            extractionXml.contains("<cloud-backup>"),
        )
        assertTrue(
            "data_extraction_rules.xml must declare device-transfer",
            extractionXml.contains("<device-transfer>"),
        )
        val includeCount = Regex("""<include\s+domain="sharedpref"\s+path="$expectedPrefsFile"\s*/>""")
            .findAll(extractionXml)
            .count()
        assertTrue(
            "data_extraction_rules.xml must include $expectedPrefsFile in both cloud-backup and device-transfer (found $includeCount)",
            includeCount == 2,
        )
    }
}
