package me.matsumo.fanbox.core.logs

import org.junit.Test
import java.io.File
import kotlin.test.assertTrue

/**
 * ログ定義（`scripts/daifuku/log_definitions`）から作られる、Firebase Analytics のイベント名とパラメータ数を検証するテスト。
 *
 * Firebase Analytics に送る名前は「カテゴリ_イベント名」で、40 文字を超える名前のイベントは送信の時点で破棄される。
 * カテゴリはログ定義のファイル名、イベント名は `## ` で始まる見出しから作られる。
 */
class LogDefinitionTest {

    // テストはモジュールのディレクトリ（core/logs）で実行されるため、リポジトリの根から辿る。
    private val definitionDirectory = File("../../scripts/daifuku/log_definitions")

    private val definitions = definitionDirectory
        .listFiles { file -> file.extension == "md" }
        .orEmpty()

    @Test
    fun everyEventNameFitsTheFirebaseAnalyticsLimit() {
        val eventNames = definitions.flatMap(::eventNamesOf)
        val tooLongNames = eventNames.filter { it.length > 40 }

        assertTrue(eventNames.isNotEmpty(), "No event definitions were found in ${definitionDirectory.absolutePath}")
        assertTrue(tooLongNames.isEmpty(), "Event names longer than 40 characters: ${tooLongNames.joinToString { "$it (${it.length})" }}")
    }

    @Test
    fun everyEventFitsTheParameterLimit() {
        val common = parameterNames(definitionDirectory.resolve("common.md").readText())

        assertTrue(common.isNotEmpty())

        for (file in definitions) {
            checkParameters(file, common)
        }
    }

    private fun checkParameters(file: File, common: Set<String>) {
        val events = file
            .readText()
            .split("\n## ")
            .drop(1)

        for (event in events) {
            val name = file.nameWithoutExtension + "_" + event.substringBefore('\n').trim()
            val parameters = common + parameterNames(event) + setOf("event_category", "event_name")

            assertTrue(parameters.size <= 25, "$name has ${parameters.size} parameters")
        }
    }

    private fun parameterNames(markdown: String): Set<String> = markdown
        .lineSequence()
        .filter { it.startsWith("- ") }
        .map { it.removePrefix("- ").substringBefore(':') }
        .toSet()

    private fun eventNamesOf(file: File): List<String> = file
        .readLines()
        .filter { it.startsWith("## ") }
        .map { heading -> "${file.nameWithoutExtension}_${heading.removePrefix("## ").trim()}" }
}
