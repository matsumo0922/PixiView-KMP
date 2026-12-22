package me.matsumo.fanbox.core.logs

import me.matsumo.fanbox.core.logs.logger.Attribute
import me.matsumo.fanbox.core.logs.logger.analyticsUserProperties
import me.matsumo.fanbox.core.model.Setting
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 文書の語彙と送信するユーザー属性、生成元のイベント定義を照合する。 */
class LogDefinitionTest {
    private val vocabulary = File("../../docs/analytics/logging.md")
        .readLines()
        .filter { it.startsWith("| event |") || it.startsWith("| user |") }
        .map { it.trim('|').split('|').map(String::trim) }

    @Test
    fun userPropertiesMatchVocabulary() {
        val properties = Setting.default().analyticsUserProperties()
        val users = vocabularyFor("user")

        val strings = Attribute.entries.associateBy { it.key }

        assertEquals(users.keys, properties.keys)

        for ((name, value) in properties) {
            val attribute = strings[name]

            assertEquals(if (attribute == null) "!boolean" else "!string 36", users[name])
            assertTrue(value.length <= 36)
            assertTrue(value in (attribute?.options ?: setOf("true", "false")))
        }

        for (attribute in Attribute.entries) {
            val row = vocabulary.single { it[1] == attribute.key }

            assertEquals(attribute.options, row[3].split(" / ").toSet())
            assertTrue(attribute.options.all { it.length in 1..36 })
        }

        assertTrue(users.size <= 25)
    }

    @Test
    fun eventsMatchVocabularyAndFirebaseLimits() {
        val parameters = vocabularyFor("event")
        val definitions = File("../../scripts/daifuku/log_definitions")
            .listFiles { file -> file.extension == "md" }
            .orEmpty()

        assertTrue("item_id" !in parameters)
        assertEquals("BQ", vocabulary.single { it[1] == "operation_id" }.last())
        assertTrue(definitions.isNotEmpty())
        assertTrue(vocabulary.count { it.last() == "dimension" } <= 50)
        assertTrue(vocabulary.count { it.last() == "metric" } <= 50)

        for (file in definitions) {
            checkCategory(file, parameters)
        }
    }

    private fun vocabularyFor(scope: String): Map<String, String> {
        val rows = vocabulary.filter { it.first() == scope }
        val types = rows.associate { row -> definition(row) }

        assertTrue(rows.isNotEmpty())
        assertEquals(rows.size, types.size, "Duplicate key in $scope")

        return types
    }

    private fun definition(row: List<String>): Pair<String, String> {
        assertEquals(6, row.size)
        assertTrue(row.none(String::isBlank))

        val user = row.first() == "user"
        val limit = if (user) 24 else 40
        val name = row[1]
        val type = row[2]
        val treatments = if (user) setOf("user") else setOf("dimension", "metric", "BQ", "standard")

        assertEquals(name in setOf("screen_name", "screen_class"), row.last() == "standard")
        checkName(name, limit)
        val stringProperty = type == "!string 36" && user

        assertTrue(stringProperty || type in setOf("!boolean", "!integer", "!bigint", "!bigint?", "!string 100"), name)
        assertTrue(row.last() in treatments, name)

        return name to type
    }

    private fun checkName(name: String, limit: Int) {
        assertTrue(name.matches(Regex("[a-z][a-z0-9_]*")), name)
        assertTrue(name.length <= limit, "$name exceeds $limit")
        assertTrue(listOf("firebase_", "google_", "ga_").none(name::startsWith), name)
    }

    private fun checkCategory(file: File, parameters: Map<String, String>) {
        val sections = file.readText().split("\n## ")

        assertTrue(sections.size > 1, file.name)
        assertTrue(columns(sections.first()).isEmpty(), file.name)

        for (section in sections.drop(1)) {
            val event = file.nameWithoutExtension + "_" + section.substringBefore('\n').trim()

            checkName(event, 40)
            val standard = columns(section).map { it.substringBefore(':') }.intersect(setOf("screen_name", "screen_class"))

            assertEquals(if (event == "screen_view") 2 else 0, standard.size)
            checkColumns(event, columns(section), parameters)
        }
    }

    private fun columns(section: String) = section
        .lines()
        .filter { it.matches(Regex("""[-*+]\s+.*""")) }
        .map { it.drop(1).trimStart() }

    @Test
    fun optionalColumnsPreserveTypeAndLength() {
        assertTrue(matchesType("!string 100", "!string? 100"))
        assertTrue(matchesType("!bigint", "!bigint?"))
        assertTrue(matchesType("!bigint?", "!bigint?"))
        assertFalse(matchesType("!bigint?", "!bigint"))
        assertFalse(matchesType("!integer", "!bigint?"))
        assertFalse(matchesType("!string 100", "!string? 36"))
        assertFalse(matchesType("!string 100", "!string 100?"))
    }

    private fun matchesType(expected: String, actual: String): Boolean {
        if (expected == actual) return true

        val base = expected.substringBefore(' ')

        if (base.endsWith('?')) return false

        return actual == expected.replaceFirst(base, "$base?")
    }

    private fun checkColumns(
        event: String,
        columns: List<String>,
        parameters: Map<String, String>,
    ) {
        val names = mutableSetOf<String>()

        assertTrue(columns.size <= 25, "$event has ${columns.size} parameters")

        for (column in columns) {
            val name = column.substringBefore(':')
            val type = column.substringAfter(':').trim()

            assertTrue(names.add(name), "$event duplicate $name")
            assertTrue(name in parameters, "$event unknown $name")

            val expected = parameters.getValue(name)

            assertTrue(matchesType(expected, type), "$event $name expected $expected, got $type")
        }
    }
}
