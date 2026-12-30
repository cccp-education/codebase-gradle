package codebase.scenarios

import codebase.koog.session.runtime.AttemptId
import codebase.koog.session.runtime.CompactionPlan
import codebase.koog.session.runtime.CompactionPlanner
import codebase.koog.session.runtime.SendNowOutcome
import codebase.koog.session.runtime.SessionInteractionQueue
import codebase.koog.session.runtime.SessionJournal
import codebase.koog.session.runtime.SessionLogEntry
import codebase.koog.session.runtime.SessionLogKind
import codebase.koog.session.runtime.SessionLogObserver
import codebase.koog.session.runtime.SessionLogWriter
import io.cucumber.java.Before
import io.cucumber.java.en.Given
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SessionRuntimeSteps {
    private var queue: SessionInteractionQueue = SessionInteractionQueue()
    private var currentAttempt: AttemptId? = null
    private var staleAttempt: AttemptId? = null
    private var originalAttempt: AttemptId? = null
    private var newAttempt: AttemptId? = null
    private var stopResult: Boolean = false
    private var sendNowOutcome: SendNowOutcome? = null
    private var takenSteering: List<String> = emptyList()
    private var journal: SessionJournal = SessionJournal(SessionLogWriter { })
    private val events: MutableList<String> = mutableListOf()
    private var observerCalls: Int = 0
    private var failNextWrite: Boolean = false
    private var appendFailure: Throwable? = null
    private var journalEntry: SessionLogEntry? = null
    private var entries: List<SessionLogEntry> = emptyList()
    private var compactionPlan: CompactionPlan? = null

    @Before("@session_runtime")
    fun reset() {
        queue = SessionInteractionQueue()
        currentAttempt = null
        staleAttempt = null
        originalAttempt = null
        newAttempt = null
        stopResult = false
        sendNowOutcome = null
        takenSteering = emptyList()
        events.clear()
        observerCalls = 0
        failNextWrite = false
        appendFailure = null
        journalEntry = null
        entries = emptyList()
        compactionPlan = null
        journal = SessionJournal(recordingWriter(), recordingObserver())
    }

    private fun recordingWriter(): SessionLogWriter =
        SessionLogWriter { entry ->
            if (failNextWrite) {
                failNextWrite = false
                events.add("writer-failed:${entry.seq}")
                throw IllegalStateException("writer failure")
            }
            events.add("writer:${entry.seq}")
        }

    private fun recordingObserver(): SessionLogObserver =
        SessionLogObserver { entry ->
            observerCalls += 1
            events.add("observer:${entry.seq}")
        }

    @Given("a session runtime with a started attempt")
    fun `runtime with started attempt`() {
        val started = queue.startAttempt("initial prompt")
        currentAttempt = started
        originalAttempt = started
    }

    @Given("a session runtime with an attempt captured as stale")
    fun `runtime with stale attempt`() {
        staleAttempt = queue.startAttempt("old prompt")
        currentAttempt = staleAttempt
    }

    @When("the current session attempt is stopped")
    fun `stop current attempt`() {
        stopResult = queue.stop(assertNotNull(currentAttempt))
    }

    @Then("the stop succeeded for the current attempt")
    fun `stop succeeded`() {
        assertTrue(stopResult)
    }

    @Then("no session attempt is current")
    fun `no current attempt`() {
        assertNull(queue.currentAttempt())
    }

    @When("the stale attempt is sent now with confirmation")
    fun `send now from stale attempt`() {
        val outcome = queue.sendNow("urgent prompt", confirmed = true)
        sendNowOutcome = outcome
        newAttempt = (outcome as SendNowOutcome.Started).attemptId
        currentAttempt = newAttempt
    }

    @When("the stale attempt is stopped")
    fun `stop stale attempt`() {
        stopResult = queue.stop(assertNotNull(staleAttempt))
    }

    @Then("the stale stop is rejected")
    fun `stale stop rejected`() {
        assertFalse(stopResult)
    }

    @Then("the new session attempt is still current")
    fun `new attempt still current`() {
        assertEquals(newAttempt, queue.currentAttempt())
        assertFalse(queue.isCurrent(assertNotNull(staleAttempt)))
    }

    @When("the session queue receives steering {string}")
    fun `queue receives steering`(prompt: String) {
        queue.steer(prompt)
    }

    @When("the session queue receives follow-up {string}")
    fun `queue receives follow up`(prompt: String) {
        queue.enqueue(prompt)
    }

    @Then("the session queue reports a pending steering count of {int}")
    fun `pending steering count`(expected: Int) {
        assertEquals(expected, queue.pendingSteering().size)
    }

    @Then("the session queue reports a queued follow-up count of {int}")
    fun `queued follow up count`(expected: Int) {
        assertEquals(expected, queue.queuedFollowUps().size)
    }

    @When("the session queue takes steering messages")
    fun `queue takes steering`() {
        takenSteering = queue.takeSteering()
    }

    @Then("the taken steering messages are {string}")
    fun `taken steering messages`(expected: String) {
        assertEquals(listOf(expected), takenSteering)
    }

    @When("the session send now request {string} is not confirmed")
    fun `send now unconfirmed`(prompt: String) {
        sendNowOutcome = queue.sendNow(prompt, confirmed = false)
    }

    @Then("the send now outcome requires confirmation")
    fun `send now requires confirmation`() {
        assertTrue(sendNowOutcome is SendNowOutcome.ConfirmationRequired)
    }

    @Then("the original session attempt is still current")
    fun `original attempt still current`() {
        assertEquals(originalAttempt, queue.currentAttempt())
    }

    @When("the session send now request {string} is confirmed")
    fun `send now confirmed`(prompt: String) {
        originalAttempt = originalAttempt ?: currentAttempt
        sendNowOutcome = queue.sendNow(prompt, confirmed = true)
    }

    @Then("the send now outcome started a new attempt")
    fun `send now started new attempt`() {
        val started = assertNotNull(sendNowOutcome as? SendNowOutcome.Started)
        newAttempt = started.attemptId
        assertTrue(started.attemptId.value.isNotBlank())
    }

    @Then("the previous session attempt is no longer current")
    fun `previous attempt no longer current`() {
        assertFalse(queue.isCurrent(assertNotNull(originalAttempt)))
    }

    @Given("a session journal with a recording writer")
    fun `journal with recording writer`() {
        events.clear()
        observerCalls = 0
        failNextWrite = false
        appendFailure = null
        journalEntry = null
        journal = SessionJournal(recordingWriter(), recordingObserver())
    }

    @When("the journal appends a {string} entry {string} with {int} estimated tokens")
    fun `journal appends entry`(
        kind: String,
        content: String,
        tokens: Int,
    ) {
        journalEntry = journal.append(SessionLogKind.valueOf(kind), content, estimatedTokens = tokens)
    }

    @Then("the journal committed entry count is {int}")
    fun `journal committed count`(expected: Int) {
        assertEquals(expected, journal.size())
    }

    @Then("the writer was called before the observer")
    fun `writer before observer`() {
        val writerIndex = events.indexOfFirst { event -> event.startsWith("writer:") }
        val observerIndex = events.indexOfFirst { event -> event.startsWith("observer:") }
        assertTrue(writerIndex >= 0)
        assertTrue(observerIndex > writerIndex)
    }

    @Then("the committed entry has sequence {long} and {int} estimated tokens")
    fun `committed entry sequence and tokens`(
        sequence: Long,
        tokens: Int,
    ) {
        val entry = assertNotNull(journalEntry)
        assertEquals(sequence, entry.seq)
        assertEquals(tokens, entry.estimatedTokens)
    }

    @When("the session journal writer fails on the next entry")
    fun `journal writer fails`() {
        failNextWrite = true
        appendFailure =
            try {
                journal.append(SessionLogKind.ASSISTANT_MESSAGE, "boom", estimatedTokens = 3)
                null
            } catch (exception: Exception) {
                exception
            }
    }

    @Then("the journal append fails with an exception")
    fun `journal append fails`() {
        assertNotNull(appendFailure)
    }

    @Then("the observer was not called for the failed entry")
    fun `observer not called for failed entry`() {
        assertEquals(1, observerCalls)
        assertTrue(events.none { event -> event == "observer:2" })
    }

    @Given("a session journal with 4 entries of 100 estimated tokens each")
    fun `journal with four entries`() {
        entries =
            (1L..4L).map { seq ->
                SessionLogEntry(
                    seq = seq,
                    kind = SessionLogKind.USER_PROMPT,
                    content = "entry-$seq",
                    estimatedTokens = 100,
                )
            }
    }

    @When("compaction plans with context window {int}, reserve {int} and keep recent {int}")
    fun `compaction plans`(
        contextWindow: Int,
        reserve: Int,
        keepRecent: Int,
    ) {
        compactionPlan = CompactionPlanner.plan(entries, contextWindow, reserve, keepRecent)
    }

    @Then("the compaction keeps {int} entries and summarizes {int} entries")
    fun `compaction keeps and summarizes`(
        kept: Int,
        summarized: Int,
    ) {
        val plan = assertNotNull(compactionPlan)
        assertEquals(kept, plan.kept.size)
        assertEquals(summarized, plan.summarized.size)
    }

    @Then("the compaction fits the budget")
    fun `compaction fits budget`() {
        val plan = assertNotNull(compactionPlan)
        assertTrue(plan.fits)
    }
}
