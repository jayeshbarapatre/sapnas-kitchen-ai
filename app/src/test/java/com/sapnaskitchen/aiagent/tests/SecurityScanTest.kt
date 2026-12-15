package com.sapnaskitchen.aiagent.tests

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Static checks over the shipped sources and manifest. */
class SecurityScanTest {
    private val root = listOf(File("src/main"), File("app/src/main")).first { it.exists() }
    private val sources = root.walk().filter { it.isFile && (it.extension == "kt" || it.extension == "xml") }.toList()

    @Test fun `no hardcoded credentials in sources`() {
        val patterns = listOf(Regex("sk-[A-Za-z0-9_-]{20,}"), Regex("AIza[0-9A-Za-z_-]{30,}"), Regex("EAA[A-Za-z0-9]{40,}"),
            Regex("(?i)(api[_-]?key|token|password)\\s*=\\s*\"[A-Za-z0-9_\\-]{16,}\""))
        val hits = sources.flatMap { f -> f.readLines().withIndex().filter { (_, l) -> patterns.any { it.containsMatchIn(l) } }.map { "${f.name}:${it.index + 1}" } }
        assertTrue("Possible secrets: $hits", hits.isEmpty())
    }

    @Test fun `logging never includes secrets or message text`() {
        val logLines = sources.filter { it.extension == "kt" }.flatMap { f -> f.readLines().filter { "Log." in it || "println(" in it }.map { f.name to it } }
        val bad = logLines.filter { (_, l) -> Regex("\\$\\{?(key|value|secret|token|text|body|message)\\b", RegexOption.IGNORE_CASE).containsMatchIn(l.substringAfter("Log.")) && "key.name" !in l }
        assertTrue("Suspicious log lines: $bad", bad.isEmpty())
        assertTrue("Unexpected number of log calls: $logLines", logLines.size <= 2)
    }

    @Test fun `manifest - no backup, no cleartext, only launcher exported`() {
        val m = File(root, "AndroidManifest.xml").readText()
        assertTrue(m.contains("android:allowBackup=\"false\""))
        assertTrue(m.contains("android:usesCleartextTraffic=\"false\""))
        assertTrue(Regex("android:exported=\"true\"").findAll(m).count() == 1)
        listOf("READ_SMS", "READ_CONTACTS", "SEND_SMS", "CALL_PHONE", "RECORD_AUDIO", "BIND_ACCESSIBILITY_SERVICE").forEach {
            assertTrue("$it must not be requested", !m.contains(it))
        }
    }

    @Test fun `no unofficial whatsapp libraries or private endpoints`() {
        val gradle = listOf(File("build.gradle.kts"), File("app/build.gradle.kts")).first { it.exists() }.readText() +
            listOf(File("../gradle/libs.versions.toml"), File("gradle/libs.versions.toml")).first { it.exists() }.readText()
        listOf("whatsapp-web", "baileys", "yowsup", "firebase-analytics", "firebase-database", "supabase").forEach { assertTrue("$it found in build", !gradle.contains(it, true)) }
        val code = sources.filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
        assertTrue(!code.contains("web.whatsapp.com"))
    }
}
