package ai.roticagas.justawhisper.storage

import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.WhisperKind
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import com.networknt.schema.JsonSchemaFactory
import com.networknt.schema.SpecVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SchemaFixturesTest {
    private val schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012)
        .getSchema(File("schema/whisper.schema.json").toURI())
    private val mapper = ObjectMapper()

    private fun validateAgainstSchema(json: String) {
        val errors = schema.validate(mapper.readTree(json))
        assertTrue("schema violations for $json: $errors", errors.isEmpty())
    }

    @Test
    fun `v1-canonical gives 4 whispers, kinds in order, round-trips`() {
        val text = File("schema/fixtures/v1-canonical.jsonl").readText()
        val doc = WhisperJsonl.decode(text)

        assertEquals(4, doc.whispers.size)
        assertEquals(
            listOf(WhisperKind.HUMAN, WhisperKind.HUMAN, WhisperKind.SYSTEM, WhisperKind.MACHINE),
            doc.whispers.map { it.kind },
        )
        assertEquals(text, WhisperJsonl.encode(doc))
    }

    @Test
    fun `v1-invalid gives 0 whispers, every line is Raw, round-trips`() {
        val text = File("schema/fixtures/v1-invalid.jsonl").readText()
        val doc = WhisperJsonl.decode(text)

        assertEquals(0, doc.whispers.size)
        assertTrue(doc.entries.isNotEmpty())
        assertTrue(doc.entries.all { it is JsonlEntry.Raw })
        assertEquals(text, WhisperJsonl.encode(doc))
    }

    @Test
    fun `v1-unknown-keys round-trips to the expected fixture`() {
        val text = File("schema/fixtures/v1-unknown-keys.jsonl").readText()
        val expected = File("schema/fixtures/v1-unknown-keys.expected.jsonl").readText()

        assertEquals(expected, WhisperJsonl.encode(WhisperJsonl.decode(text)))
    }

    @Test
    fun `v1-block gives 2 whispers, one BLOCK with endLine, round-trips`() {
        val text = File("schema/fixtures/v1-block.jsonl").readText()
        val doc = WhisperJsonl.decode(text)
        assertEquals(2, doc.whispers.size)
        assertEquals(AnchorType.BLOCK, doc.whispers[1].anchorType)
        assertTrue((doc.whispers[1].where?.endLine ?: 0) > (doc.whispers[1].where?.originalLine ?: 0))
        assertEquals(text, WhisperJsonl.encode(doc))
        text.lines().filter { it.isNotBlank() }.forEach { validateAgainstSchema(it) }
    }

    @Test
    fun `a BLOCK with a null endLine or endLineContentSnapshot fails the schema`() {
        val blockLine = File("schema/fixtures/v1-block.jsonl").readText().lines()
            .first { it.isNotBlank() && mapper.readTree(it)["anchorType"].asText() == "block" }
        validateAgainstSchema(blockLine) // sanity: the unmodified record is valid

        for (field in listOf("endLine", "endLineContentSnapshot")) {
            val record = mapper.readTree(blockLine) as ObjectNode
            (record["where"] as ObjectNode).putNull(field)
            val errors = schema.validate(record)
            assertFalse("expected a schema violation for a BLOCK with \"$field\": null", errors.isEmpty())
            // Both validators reject it too — the schema must not be more lenient than they are.
            assertEquals(0, WhisperJsonl.decode(mapper.writeValueAsString(record)).whispers.size)
        }
    }

    @Test
    fun `every parsed canonical whisper validates against the schema`() {
        val text = File("schema/fixtures/v1-canonical.jsonl").readText()
        WhisperJsonl.decode(text).whispers.forEach { validateAgainstSchema(WhisperJsonl.encodeLine(it)) }
    }

    @Test
    fun `every jsonl-fenced example in the format guide decodes as a valid machine whisper`() {
        val guide = File("docs/whisper-format.md").readText()
        val fenced = Regex("```jsonl\\n(.*?)```", RegexOption.DOT_MATCHES_ALL)
            .find(guide)?.groupValues?.get(1)
            ?: error("no ```jsonl fenced block found in docs/whisper-format.md")
        val lines = fenced.lines().filter { it.isNotBlank() }

        assertTrue("expected at least one example line", lines.isNotEmpty())
        lines.forEach { line ->
            val doc = WhisperJsonl.decode(line)
            assertEquals("not a valid single record: $line", 1, doc.whispers.size)
            assertEquals(WhisperKind.MACHINE, doc.whispers.single().kind)
            validateAgainstSchema(line)
        }
    }
}
