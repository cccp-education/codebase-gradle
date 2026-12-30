package codebase.koog

import contracts.vibecoding.receipts.InMemoryToolReceiptStore
import contracts.vibecoding.receipts.ToolOperationKey
import contracts.vibecoding.receipts.ToolReceiptLedger
import contracts.vibecoding.receipts.ToolReceiptLookup
import contracts.vibecoding.receipts.ToolReceiptStatus
import contracts.vibecoding.registry.ToolBatchExecutor
import contracts.vibecoding.registry.ToolCall
import contracts.vibecoding.registry.ToolEffect
import contracts.vibecoding.registry.ToolFailureKind
import contracts.vibecoding.registry.ToolOutcome
import contracts.vibecoding.registry.ToolRegistry
import contracts.vibecoding.registry.ToolSpec
import contracts.vibecoding.schema.ToolField
import contracts.vibecoding.schema.ToolFieldType
import contracts.vibecoding.schema.ToolSchema
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.Instant

class ToolReceiptLedgerTest {
    private val fixedClock: () -> Instant = { Instant.parse("2026-12-30T12:00:00Z") }

    private fun writeSpec(
        name: String = "writer",
        version: String = "1",
    ): ToolSpec =
        ToolSpec(
            name = name,
            description = "Write a file",
            effect = ToolEffect.WRITE,
            schema =
                ToolSchema(
                    mapOf(
                        "path" to ToolField("path", ToolFieldType.Text(), required = true),
                        "content" to ToolField("content", ToolFieldType.Text(), required = true),
                    ),
                ),
            version = version,
        )

    private fun readSpec(name: String = "reader"): ToolSpec =
        ToolSpec(
            name = name,
            description = "Read a file",
            effect = ToolEffect.READ,
            schema = ToolSchema(mapOf("path" to ToolField("path", ToolFieldType.Text(), required = true))),
        )

    private fun writeArguments(
        path: String = "notes.txt",
        content: String = "hello",
    ): JsonObject =
        JsonObject(
            mapOf(
                "path" to JsonPrimitive(path),
                "content" to JsonPrimitive(content),
            ),
        )

    private fun writeCall(
        id: String = "call-1",
        name: String = "writer",
        path: String = "notes.txt",
        content: String = "hello",
    ): ToolCall = ToolCall(id = id, name = name, arguments = writeArguments(path, content))

    private fun readCall(
        id: String = "call-1",
        name: String = "reader",
        path: String = "notes.txt",
    ): ToolCall =
        ToolCall(
            id = id,
            name = name,
            arguments = JsonObject(mapOf("path" to JsonPrimitive(path))),
        )

    private fun keyFor(
        workspaceRoot: String,
        path: String = "notes.txt",
        content: String = "hello",
        version: String = "1",
        effect: ToolEffect = ToolEffect.WRITE,
        toolName: String = "writer",
    ): ToolOperationKey = ToolOperationKey.of("default", workspaceRoot, toolName, version, effect, writeArguments(path, content), operationId = "call-1")

    @Test
    fun `read tool executes without creating a receipt`(
        @TempDir tempDir: File,
    ) {
        val registry = ToolRegistry()
        registry.register(readSpec())
        registry.registerHandler("reader") { arguments, _ ->
            "read:${(arguments.getValue("path") as JsonPrimitive).content}"
        }
        val store = InMemoryToolReceiptStore()
        val ledger = ToolReceiptLedger(registry, store, clock = fixedClock)

        val outcome = ledger.execute(readCall(), tempDir.absolutePath)

        assertEquals("read:notes.txt", (outcome as ToolOutcome.Success).output)
        assertTrue(store.all().isEmpty(), "read effects must not consume receipts")
    }

    @Test
    fun `write tool records intent then completed receipt and invokes handler once`(
        @TempDir tempDir: File,
    ) {
        val registry = ToolRegistry()
        registry.register(writeSpec())
        val store = InMemoryToolReceiptStore()
        var statusDuringRun: ToolReceiptStatus? = null
        var invocations = 0
        registry.registerHandler("writer") { arguments, _ ->
            invocations += 1
            statusDuringRun = store.all().single().status
            "written:${(arguments.getValue("path") as JsonPrimitive).content}"
        }
        val ledger = ToolReceiptLedger(registry, store, clock = fixedClock)

        val outcome = ledger.execute(writeCall(), tempDir.absolutePath)

        assertEquals(ToolOutcome.Success("written:notes.txt"), outcome)
        assertEquals(1, invocations)
        assertEquals(ToolReceiptStatus.IN_PROGRESS, statusDuringRun)
        val receipt = store.all().single()
        assertEquals(ToolReceiptStatus.COMPLETED, receipt.status)
        assertEquals(outcome, receipt.outcome)
        assertEquals(fixedClock(), receipt.recordedAt)
        assertEquals(keyFor(tempDir.absolutePath), receipt.key)
    }

    @Test
    fun `replay same key and arguments returns recorded outcome without re-execution`(
        @TempDir tempDir: File,
    ) {
        val registry = ToolRegistry()
        registry.register(writeSpec())
        var invocations = 0
        registry.registerHandler("writer") { arguments, _ ->
            invocations += 1
            "written:${(arguments.getValue("path") as JsonPrimitive).content}"
        }
        val ledger = ToolReceiptLedger(registry, InMemoryToolReceiptStore(), clock = fixedClock)

        val first = ledger.execute(writeCall(), tempDir.absolutePath)
        val second = ledger.execute(writeCall(), tempDir.absolutePath)

        assertEquals(ToolOutcome.Success("written:notes.txt"), first)
        assertEquals(first, second)
        assertEquals(1, invocations, "replay must not invoke the handler again")
    }

    @Test
    fun `same namespace with different arguments is refused as receipt conflict`(
        @TempDir tempDir: File,
    ) {
        val registry = ToolRegistry()
        registry.register(writeSpec())
        var invocations = 0
        registry.registerHandler("writer") { arguments, _ ->
            invocations += 1
            "written:${(arguments.getValue("content") as JsonPrimitive).content}"
        }
        val ledger = ToolReceiptLedger(registry, InMemoryToolReceiptStore(), clock = fixedClock)

        val first = ledger.execute(writeCall(content = "one"), tempDir.absolutePath)
        val second = ledger.execute(writeCall(content = "two"), tempDir.absolutePath)

        assertTrue(first is ToolOutcome.Success)
        val failure = second as ToolOutcome.Failure
        assertEquals(ToolFailureKind.BLOCKED, failure.kind)
        assertTrue(failure.message.contains("RECEIPT CONFLICT"), failure.message)
        assertEquals(1, invocations, "conflicting call must not be executed")
    }

    @Test
    fun `in progress receipt blocks retry without executing`(
        @TempDir tempDir: File,
    ) {
        val registry = ToolRegistry()
        registry.register(writeSpec())
        var invocations = 0
        registry.registerHandler("writer") { _, _ ->
            invocations += 1
            "ran"
        }
        val store = InMemoryToolReceiptStore()
        val key = keyFor(tempDir.absolutePath)
        assertTrue(store.recordIntent(key, fixedClock()))
        val ledger = ToolReceiptLedger(registry, store, clock = fixedClock)

        val outcome = ledger.execute(writeCall(), tempDir.absolutePath)

        val failure = outcome as ToolOutcome.Failure
        assertEquals(ToolFailureKind.BLOCKED, failure.kind)
        assertTrue(failure.message.contains("RECEIPT UNKNOWN"), failure.message)
        assertTrue(failure.message.contains("lookup/reconcile"), failure.message)
        assertEquals(0, invocations)
    }

    @Test
    fun `unknown receipt blocks retry then reconcile allows replay`(
        @TempDir tempDir: File,
    ) {
        val registry = ToolRegistry()
        registry.register(writeSpec())
        var invocations = 0
        registry.registerHandler("writer") { _, _ ->
            invocations += 1
            "ran"
        }
        val store = InMemoryToolReceiptStore()
        val key = keyFor(tempDir.absolutePath)
        assertTrue(store.recordIntent(key, fixedClock()))
        store.markUnknown(key, "connection lost", fixedClock())
        val ledger = ToolReceiptLedger(registry, store, clock = fixedClock)

        val blocked = ledger.execute(writeCall(), tempDir.absolutePath)

        val failure = blocked as ToolOutcome.Failure
        assertEquals(ToolFailureKind.BLOCKED, failure.kind)
        assertTrue(failure.message.contains("RECEIPT UNKNOWN"), failure.message)
        assertEquals(0, invocations)

        ledger.reconcile(key, ToolOutcome.Success("recovered"))

        assertEquals(ToolReceiptStatus.COMPLETED, ledger.lookup(key)?.status)
        assertTrue(ledger.lookupResult(key) is ToolReceiptLookup.Replay)
        val replayed = ledger.execute(writeCall(), tempDir.absolutePath)
        assertEquals(ToolOutcome.Success("recovered"), replayed)
        assertEquals(0, invocations, "reconciled outcome replays without execution")
    }

    @Test
    fun `mark unknown after completion blocks retry`(
        @TempDir tempDir: File,
    ) {
        val registry = ToolRegistry()
        registry.register(writeSpec())
        var invocations = 0
        registry.registerHandler("writer") { _, _ ->
            invocations += 1
            "completed"
        }
        val ledger = ToolReceiptLedger(registry, InMemoryToolReceiptStore(), clock = fixedClock)
        val first = ledger.execute(writeCall(), tempDir.absolutePath)
        assertTrue(first is ToolOutcome.Success)
        val key = keyFor(tempDir.absolutePath)

        ledger.markUnknown(key, "io lost")
        val retry = ledger.execute(writeCall(), tempDir.absolutePath)

        assertEquals(ToolReceiptStatus.UNKNOWN, ledger.lookup(key)?.status)
        assertNull(ledger.lookup(key)?.outcome)
        val failure = retry as ToolOutcome.Failure
        assertEquals(ToolFailureKind.BLOCKED, failure.kind)
        assertTrue(failure.message.contains("RECEIPT UNKNOWN"), failure.message)
        assertEquals(1, invocations)
    }

    @Test
    fun `failure outcomes are recorded and replayed identically`(
        @TempDir tempDir: File,
    ) {
        val registry = ToolRegistry()
        registry.register(writeSpec())
        var invocations = 0
        registry.registerHandler("writer") { _, _ ->
            invocations += 1
            throw RuntimeException("boom")
        }
        val store = InMemoryToolReceiptStore()
        val ledger = ToolReceiptLedger(registry, store, clock = fixedClock)

        val first = ledger.execute(writeCall(), tempDir.absolutePath)
        val second = ledger.execute(writeCall(), tempDir.absolutePath)

        val failure = first as ToolOutcome.Failure
        assertEquals(ToolFailureKind.FAILED, failure.kind)
        assertEquals("boom", failure.message)
        assertEquals(first, second)
        assertEquals(1, invocations)
        val receipt = store.all().single()
        assertEquals(ToolReceiptStatus.COMPLETED, receipt.status)
        assertEquals(first, receipt.outcome)
    }

    @Test
    fun `dry run creates no receipt for a write tool`(
        @TempDir tempDir: File,
    ) {
        val registry = ToolRegistry()
        registry.register(writeSpec())
        var invocations = 0
        registry.registerHandler("writer") { _, _ ->
            invocations += 1
            "ran"
        }
        val store = InMemoryToolReceiptStore()
        val ledger = ToolReceiptLedger(registry, store, clock = fixedClock)

        val outcome = ledger.execute(writeCall(), tempDir.absolutePath, dryRun = true)

        assertTrue(outcome is ToolOutcome.Success)
        assertTrue((outcome as ToolOutcome.Success).output.startsWith("DRY RUN:"))
        assertTrue(store.all().isEmpty(), "dry run must not create receipts")
        assertEquals(0, invocations)
    }

    @Test
    fun `unknown tool delegates without creating a receipt`(
        @TempDir tempDir: File,
    ) {
        val registry = ToolRegistry()
        val store = InMemoryToolReceiptStore()
        val ledger = ToolReceiptLedger(registry, store, clock = fixedClock)

        val outcome = ledger.execute(ToolCall(id = "c1", name = "ghost"), tempDir.absolutePath)

        val failure = outcome as ToolOutcome.Failure
        assertEquals(ToolFailureKind.UNKNOWN_TOOL, failure.kind)
        assertTrue(store.all().isEmpty())
    }

    @Test
    fun `batch executor with ledger replays receipts and keeps call order`(
        @TempDir tempDir: File,
    ) {
        val registry = ToolRegistry()
        registry.register(readSpec())
        registry.register(writeSpec())
        var writeInvocations = 0
        var readInvocations = 0
        registry.registerHandler("reader") { arguments, _ ->
            readInvocations += 1
            "read:${(arguments.getValue("path") as JsonPrimitive).content}"
        }
        registry.registerHandler("writer") { arguments, _ ->
            writeInvocations += 1
            "written:${(arguments.getValue("path") as JsonPrimitive).content}"
        }
        val store = InMemoryToolReceiptStore()
        val ledger = ToolReceiptLedger(registry, store, clock = fixedClock)
        val executor = ToolBatchExecutor(registry, parallelism = 2, ledger = ledger)
        val calls =
            listOf(
                readCall(id = "r1", path = "notes.txt"),
                writeCall(id = "w1", path = "notes.txt", content = "hello"),
            )

        val firstBatch = executor.execute(calls, tempDir.absolutePath)
        val secondBatch = executor.execute(calls, tempDir.absolutePath)

        assertEquals(listOf("r1", "w1"), firstBatch.results.map { it.callId })
        assertEquals(listOf("r1", "w1"), secondBatch.results.map { it.callId })
        assertEquals(ToolOutcome.Success("read:notes.txt"), firstBatch.results[0].outcome)
        assertEquals(ToolOutcome.Success("written:notes.txt"), firstBatch.results[1].outcome)
        assertEquals(firstBatch.results.map { it.outcome }, secondBatch.results.map { it.outcome })
        assertEquals(2, readInvocations, "read tools re-execute on every batch")
        assertEquals(1, writeInvocations, "write tools replay the recorded receipt")
        assertEquals(1, store.all().size)
    }

    @Test
    fun `canonical signature ignores key order and normalizes target`() {
        val first =
            ToolOperationKey.of(
                "s",
                "/tmp/work/",
                "writer",
                "1",
                ToolEffect.WRITE,
                JsonObject(mapOf("b" to JsonPrimitive(2), "a" to JsonPrimitive(1))),
            )
        val second =
            ToolOperationKey.of(
                "s",
                "/tmp/work",
                "writer",
                "1",
                ToolEffect.WRITE,
                JsonObject(mapOf("a" to JsonPrimitive(1), "b" to JsonPrimitive(2))),
            )
        val spaced = Json.parseToJsonElement("{ \"a\": 1, \"b\": 2 }").jsonObject
        val third = ToolOperationKey.of("s", "/tmp/work", "writer", "1", ToolEffect.WRITE, spaced)
        val nestedA =
            JsonObject(
                mapOf("outer" to JsonObject(mapOf("y" to JsonPrimitive(2), "x" to JsonPrimitive(1)))),
            )
        val nestedB =
            JsonObject(
                mapOf("outer" to JsonObject(mapOf("x" to JsonPrimitive(1), "y" to JsonPrimitive(2)))),
            )
        val nestedFirst = ToolOperationKey.of("s", "/tmp/work", "writer", "1", ToolEffect.WRITE, nestedA)
        val nestedSecond = ToolOperationKey.of("s", "/tmp/work", "writer", "1", ToolEffect.WRITE, nestedB)
        val different = ToolOperationKey.of("s", "/tmp/work", "writer", "1", ToolEffect.WRITE, JsonObject(mapOf("a" to JsonPrimitive(1))))

        assertEquals(first.signature, second.signature)
        assertEquals(first, second)
        assertEquals("s", first.subject)
        assertEquals("/tmp/work", first.target)
        assertEquals(first.signature, third.signature)
        assertEquals(nestedFirst.signature, nestedSecond.signature)
        assertNotEquals(first.signature, different.signature)
        assertTrue(first.sameNamespace(second))
        assertNotEquals(
            first,
            ToolOperationKey.of("s", "/tmp/work", "writer", "2", ToolEffect.WRITE, JsonObject(mapOf("a" to JsonPrimitive(1), "b" to JsonPrimitive(2)))),
        )
    }
}
