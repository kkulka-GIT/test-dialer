package com.example.testdialer.persistence

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.testdialer.active.ActiveRunCoordinator
import com.example.testdialer.domain.AttemptId
import com.example.testdialer.domain.CorrelationMetadata
import com.example.testdialer.domain.CorrelationReference
import com.example.testdialer.domain.EventId
import com.example.testdialer.domain.ExpectedResult
import com.example.testdialer.domain.Observation
import com.example.testdialer.domain.ObservationSource
import com.example.testdialer.domain.ObservationStatus
import com.example.testdialer.domain.RunId
import com.example.testdialer.domain.ScenarioDefinition
import com.example.testdialer.domain.ScenarioId
import com.example.testdialer.domain.ScenarioStepDefinition
import com.example.testdialer.domain.StepId
import com.example.testdialer.domain.TestAction
import com.example.testdialer.domain.TestEvent
import com.example.testdialer.domain.TestRun
import com.example.testdialer.domain.TestRunStatus
import com.example.testdialer.domain.TimelineEntryId
import com.example.testdialer.domain.execution.CapturedTime
import com.example.testdialer.domain.execution.TimelineEntry
import com.example.testdialer.domain.execution.TimelineEntryKind
import com.example.testdialer.notes.RunNotesStore
import com.example.testdialer.review.BillingReview
import com.example.testdialer.review.BillingReviewStore
import com.example.testdialer.review.BillingVerdict
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TestRunPersistenceTest {
    private lateinit var database: TestDialerDatabase
    private lateinit var repository: RoomTestRunRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            TestDialerDatabase::class.java,
        ).allowMainThreadQueries().build()
        repository = RoomTestRunRepository(database.testRunDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun failedCompletionRollsBackAndRetryKeepsOneEventAndOneTerminalEntry() {
        val coordinator = ActiveRunCoordinator(repository)
        coordinator.startEmpty("Próba zapisu")
        val before = coordinator.record(
            null, TestAction.Sms("test", "synthetic"),
            Observation(ObservationStatus.NOT_VERIFIED, ObservationSource.TESTER, "FIXTURE"),
        ).stored
        val db = database.openHelper.writableDatabase
        // Fail late in Room's transaction, after the update of the run row.
        db.execSQL("""CREATE TRIGGER reject_completion BEFORE INSERT ON timeline_entries
            WHEN NEW.kind = 'RUN_COMPLETED'
            BEGIN SELECT RAISE(ABORT, 'fixture write failure'); END""")
        assertThrows(IllegalStateException::class.java) { coordinator.complete() }
        assertEquals(before, repository.get(before.run.id))
        assertEquals(before, coordinator.active()?.stored)

        db.execSQL("DROP TRIGGER reject_completion")
        val saved = coordinator.complete()
        assertEquals(saved, repository.get(before.run.id))
        assertEquals(before.revision + 1, saved.revision)
        assertEquals(before.run.events, saved.run.events)
        assertEquals(1, saved.run.events.size)
        assertEquals(before.run.timeline, saved.run.timeline.dropLast(1))
        assertEquals(TimelineEntryKind.RUN_COMPLETED, saved.run.timeline.last().kind)
        assertEquals(1, repository.listSummaries().size)
        assertNull(coordinator.active())
    }

    @Test
    fun completeSnapshotRoundTripsEveryDomainField() {
        val scenario = scenario()
        val run = completedRun()

        val stored = repository.saveSnapshot(scenario, run)
        val loaded = repository.get(run.id)

        assertEquals(0L, stored.revision)
        assertEquals(StoredTestRun(scenario, run, 0L), loaded)
        assertEquals(listOf(run.id), repository.listSummaries().map { it.runId })
        assertEquals(run.events.size, repository.listSummaries().single().eventCount)
    }

    @Test
    fun annotationsShareOneTransactionAndKeepTechnicalHistorySeparate() {
        val scenario = scenario()
        val run = completedRun()
        repository.saveSnapshot(scenario, run)
        val eventId = run.events.first().id.value
        val annotations = AnnotationSnapshot(
            RunNoteEntity(run.id.value, "Notatka testera"),
            listOf(BillingReviewEntity(eventId, "0,79 PLN", "1,58 PLN", "FAIL", 2_000)),
            RunInterruptionEntity(run.id.value, 2_100),
        )
        database.testRunDao().storeAnnotations(annotations)
        assertEquals(annotations, database.testRunDao().loadAnnotations(run.id.value))
        assertEquals(true, repository.get(run.id)?.run?.events?.first()?.observation != null)

        val replacement = annotations.copy(
            note = RunNoteEntity(run.id.value, "Nie może zostać częściowo zapisane"),
            reviews = listOf(BillingReviewEntity("missing-event", "x", "y", "FAIL", 2_200)),
        )
        assertThrows(Exception::class.java) { database.testRunDao().storeAnnotations(replacement) }
        assertEquals(annotations, database.testRunDao().loadAnnotations(run.id.value))
    }

    private fun <T> onWorker(action: () -> T): T {
        val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
        return try { worker.submit<T> { action() }.get(10, java.util.concurrent.TimeUnit.SECONDS) }
        finally { worker.shutdownNow() }
    }

    private fun archiveEntry(run: TestRun = completedRun(), revision: Long = 7L) =
        com.example.testdialer.report.HistoryArchiveEntry(
            StoredTestRun(scenario(), run, revision), "archive note",
            mapOf(run.events.first().id to BillingReview("1 PLN", "2 PLN", BillingVerdict.FAIL, 3000)), 4000,
        )

    private fun renamedRun(suffix: String): TestRun = completedRun().let { run ->
        val id = RunId("run-$suffix")
        run.copy(id = id,
            events = run.events.map { it.copy(id = EventId(it.id.value + suffix), runId = id) },
            timeline = run.timeline.map { it.copy(id = TimelineEntryId(it.id.value + suffix), runId = id,
                relatedEventId = it.relatedEventId?.let { event -> EventId(event.value + suffix) }) })
    }

    @Test
    fun restoreIsRepeatablePreservesRevisionAndRefreshesCacheAfterCommit() {
        val room = RoomAnnotationStore(ApplicationProvider.getApplicationContext(), database.testRunDao()) {}
        val entry = archiveEntry(runningRun())
        onWorker {
            assertEquals(1, room.restoreHistory(listOf(entry)).addedRuns)
            assertEquals(HistoryRestoreResult(0, 1, LegacyMigrationResult(0, 0, 0)),
                room.restoreHistory(listOf(entry)))
        }
        assertEquals(entry.stored, repository.get(entry.stored.run.id))
        assertEquals("archive note", room.note(entry.stored.run.id.value)?.text)
        assertEquals("FAIL", room.review(entry.stored.run.events.first().id.value)?.verdict)
        assertEquals(4000L, room.interruption(entry.stored.run.id.value)?.interruptedAtMillis)
        val encoded = com.example.testdialer.report.HistoryArchive.encode(listOf(entry))
        assertEquals(listOf(entry), com.example.testdialer.report.HistoryArchive.decode(encoded))
        assertThrows(IllegalStateException::class.java) { room.restoreHistory(listOf(entry)) }
    }

    @Test
    fun restoreKeepsExistingAnnotationsEvenWhenArchiveDiffers() {
        val run = completedRun()
        val stored = repository.saveSnapshot(scenario(), run)
        val annotations = AnnotationSnapshot(RunNoteEntity(run.id.value, "local note"),
            listOf(BillingReviewEntity(run.events.first().id.value, "3", "3", "PASS", 9000)),
            RunInterruptionEntity(run.id.value, 9500))
        database.testRunDao().storeAnnotations(annotations)
        val room = RoomAnnotationStore(ApplicationProvider.getApplicationContext(), database.testRunDao()) {}
        onWorker { assertEquals(0, room.restoreHistory(listOf(archiveEntry().copy(stored = stored))).addedRuns) }
        assertEquals(annotations, database.testRunDao().loadAnnotations(run.id.value))
        assertEquals("local note", room.note(run.id.value)?.text)
        assertEquals("PASS", room.review(run.events.first().id.value)?.verdict)
    }

    @Test
    fun lateSnapshotConflictRollsBackEarlierRunAndDoesNotPublishCache() {
        val original = repository.saveSnapshot(scenario(), completedRun())
        val room = RoomAnnotationStore(ApplicationProvider.getApplicationContext(), database.testRunDao()) {}
        onWorker {
            room.initialize()
            val newEntry = archiveEntry(renamedRun("new"))
            // A different revision is also a conflicting snapshot, never silently overwritten.
            try {
                room.restoreHistory(listOf(newEntry, archiveEntry()))
                org.junit.Assert.fail("Expected snapshot conflict")
            } catch (_: SnapshotConflictException) { }
            assertNull(repository.get(newEntry.stored.run.id))
            assertNull(room.note(newEntry.stored.run.id.value))
        }
        assertEquals(original, repository.get(original.run.id))
        assertEquals(1, repository.listSummaries().size)
    }

    @Test
    fun invalidAnnotationReferenceRejectsWholeArchiveBeforeWrite() {
        val room = RoomAnnotationStore(ApplicationProvider.getApplicationContext(), database.testRunDao()) {}
        val invalid = archiveEntry().copy(reviews = mapOf(EventId("missing") to
            BillingReview("1", "2", BillingVerdict.FAIL, 3000)))
        onWorker {
            try {
                room.restoreHistory(listOf(archiveEntry(renamedRun("valid")), invalid))
                org.junit.Assert.fail("Expected invalid reference")
            } catch (_: IllegalArgumentException) { }
        }
        assertEquals(emptyList<TestRunSummary>(), repository.listSummaries())
        assertEquals(emptyList<RunNoteEntity>(), database.testRunDao().allRunNotes())
    }

    @Test
    fun eventIdentityCollisionRollsBackAllInsertedRunsAndScenarios() {
        val original = repository.saveSnapshot(scenario(), completedRun())
        val other = renamedRun("collision").let { run ->
            val duplicateId = original.run.events.first().id
            run.copy(events = run.events.map { it.copy(id = duplicateId) },
                timeline = run.timeline.map { it.copy(relatedEventId = it.relatedEventId?.let { duplicateId }) })
        }
        val room = RoomAnnotationStore(ApplicationProvider.getApplicationContext(), database.testRunDao()) {}
        onWorker {
            try {
                room.restoreHistory(listOf(archiveEntry(renamedRun("first")), archiveEntry(other)))
                org.junit.Assert.fail("Expected event primary key collision")
            } catch (_: android.database.sqlite.SQLiteConstraintException) { }
        }
        assertEquals(listOf(original.run.id), repository.listSummaries().map { it.runId })
        assertEquals(original, repository.get(original.run.id))
        assertEquals(emptyList<RunNoteEntity>(), database.testRunDao().allRunNotes())
    }

    @Test
    fun roomStoresMigrateOnWorkerAndPersistEditsAcrossColdStart() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(RunNotesStore.PREFERENCES_NAME, 0).edit().clear().commit()
        context.getSharedPreferences(BillingReviewStore.PREFERENCES_NAME, 0).edit().clear().commit()
        val run = completedRun()
        repository.saveSnapshot(scenario(), run)
        RunNotesStore(context).save(run.id, "legacy backup")
        val room = RoomAnnotationStore(context, database.testRunDao())
        val notes = RunNotesStore(context, room)
        val reviews = BillingReviewStore(context, room)
        assertEquals("legacy backup", notes.get(run.id))
        onWorker {
            org.junit.Assert.assertTrue(room.initialize())
            org.junit.Assert.assertTrue(notes.save(run.id, "Room edit"))
            org.junit.Assert.assertTrue(reviews.save(run.events.first().id, BillingReview("1", "2", BillingVerdict.FAIL, 3000)))
            org.junit.Assert.assertTrue(reviews.markInterrupted(run.id, 4000))
            org.junit.Assert.assertFalse(notes.save(RunId("missing-run"), "rejected"))
        }
        assertEquals("Room edit", notes.get(run.id))
        assertEquals("legacy backup", RunNotesStore(context).get(run.id))
        assertThrows(IllegalStateException::class.java) { notes.save(run.id, "main thread rejected") }
        val restarted = RoomAnnotationStore(context, database.testRunDao())
        onWorker { org.junit.Assert.assertTrue(restarted.initialize()) }
        assertEquals("Room edit", RunNotesStore(context, restarted).get(run.id))
        assertEquals(BillingVerdict.FAIL, BillingReviewStore(context, restarted).get(run.events.first().id).verdict)
        assertEquals(4000L, BillingReviewStore(context, restarted).interruptedAt(run.id))
        assertEquals("Room edit", notes.get(run.id))
    }

    @Test
    fun failedMigrationKeepsLegacyReadableAndRejectsUncommittedWrites() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = RunId("fallback-run")
        RunNotesStore(context).save(id, "safe backup")
        val room = RoomAnnotationStore(context, database.testRunDao()) {
            throw IllegalStateException("Simulated migration failure")
        }
        val notes = RunNotesStore(context, room)
        onWorker {
            org.junit.Assert.assertFalse(room.initialize())
            org.junit.Assert.assertFalse(notes.save(id, "must not be reported saved"))
        }
        assertEquals("safe backup", notes.get(id))
        assertEquals("safe backup", RunNotesStore(context).get(id))
    }

    @Test
    fun legacyMigrationIsIdempotentPreservesBackupAndNeverOverwritesRoom() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        repository.saveSnapshot(scenario(), completedRun())
        RunNotesStore(context).save(RunId("run-1"), "legacy note")
        RunNotesStore(context).save(RunId("missing-run"), "orphan note")
        BillingReviewStore(context).save(
            EventId("event-1"),
            BillingReview("0,79 PLN", "1,58 PLN", BillingVerdict.FAIL, 2_000),
        )
        BillingReviewStore(context).markInterrupted(RunId("run-1"), 2_100)
        database.testRunDao().storeAnnotations(
            AnnotationSnapshot(RunNoteEntity("run-1", "newer Room note"), emptyList(), null),
        )

        val migrator = LegacyAnnotationMigrator(context, database.testRunDao())
        assertEquals(LegacyMigrationResult(0, 1, 1), migrator.migrate())
        assertEquals(LegacyMigrationResult(0, 0, 0), migrator.migrate())
        val stored = database.testRunDao().loadAnnotations("run-1")
        assertEquals("newer Room note", stored.note?.text)
        assertEquals("FAIL", stored.reviews.single().verdict)
        assertEquals(2_100L, stored.interruption?.interruptedAtMillis)
        assertEquals("legacy note", RunNotesStore(context).get(RunId("run-1")))
        assertEquals("orphan note", RunNotesStore(context).get(RunId("missing-run")))
    }

    @Test
    fun extensionAndRejectedAppendPreserveAllAnnotations() {
        val original = TestRunPersistenceMapper.toPersistence(scenario(), runningRun())
        val dao = database.testRunDao()
        dao.storeSnapshot(original, null)
        val annotations = AnnotationSnapshot(
            RunNoteEntity(original.run.runId, "Keep note"),
            listOf(BillingReviewEntity(original.events.first().eventId, "0", "1", "FAIL", 2_000)),
            RunInterruptionEntity(original.run.runId, 2_100),
        )
        dao.storeAnnotations(annotations)
        val invalidEntry = original.timeline.last().copy(
            timelineEntryId = "invalid-append",
            sequenceNumber = original.timeline.size.toLong(),
            relatedEventId = "missing-event",
        )
        assertThrows(RuntimeException::class.java) {
            dao.storeSnapshot(original.copy(timeline = original.timeline + invalidEntry), 0L)
        }
        assertEquals(original, dao.loadSnapshot(original.run.runId))
        assertEquals(annotations, dao.loadAnnotations(original.run.runId))

        repository.saveSnapshot(scenario(), completedRun(), 0L)
        assertEquals(completedRun(), repository.get(RunId(original.run.runId))?.run)
        assertEquals(annotations, dao.loadAnnotations(original.run.runId))
        assertEquals(original.references, dao.findReferences(original.run.runId))
    }

    @Test
    fun revisionConflictDoesNotReplaceExistingSnapshot() {
        val scenario = scenario()
        val first = runningRun()
        val initial = repository.saveSnapshot(scenario, first)
        val extended = first.copy(
            timeline = first.timeline + timelineEntry(
                sequence = 4,
                kind = TimelineEntryKind.ATTEMPT_FINISHED,
                stepId = StepId("voice"),
                attemptId = AttemptId("attempt-1"),
            ),
        )

        val updated = repository.saveSnapshot(scenario, extended, initial.revision)
        assertEquals(1L, updated.revision)

        assertThrows(SnapshotConflictException::class.java) {
            repository.saveSnapshot(scenario, first, initial.revision)
        }
        assertEquals(extended, repository.get(first.id)?.run)
    }

    @Test
    fun scenarioConflictRollsBackWithoutChangingStoredHistory() {
        val scenario = scenario()
        val run = runningRun()
        repository.saveSnapshot(scenario, run)
        val conflicting = scenario.copy(name = "Different definition")

        assertThrows(SnapshotConflictException::class.java) {
            repository.saveSnapshot(conflicting, run, 0L)
        }
        assertEquals(scenario, repository.get(run.id)?.scenario)
        assertEquals(run, repository.get(run.id)?.run)
    }

    @Test
    fun mapperRejectsUnknownActionKind() {
        val snapshot = TestRunPersistenceMapper.toPersistence(scenario(), runningRun())
        val corrupted = snapshot.copy(
            events = snapshot.events.map { it.copy(actionKind = "UNKNOWN") },
        )

        assertThrows(IllegalArgumentException::class.java) {
            TestRunPersistenceMapper.fromPersistence(corrupted)
        }
    }

    @Test
    fun mapperRejectsUnknownEnumAndIncompleteNullableStructures() {
        val snapshot = TestRunPersistenceMapper.toPersistence(scenario(), runningRun())

        assertThrows(IllegalArgumentException::class.java) {
            TestRunPersistenceMapper.fromPersistence(
                snapshot.copy(run = snapshot.run.copy(status = "UNKNOWN")),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            TestRunPersistenceMapper.fromPersistence(
                snapshot.copy(events = snapshot.events.map {
                    it.copy(observationSource = null)
                }),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            TestRunPersistenceMapper.fromPersistence(
                snapshot.copy(scenarioSteps = snapshot.scenarioSteps.mapIndexed { index, step ->
                    if (index == 0) step.copy(expectedResultDescription = null) else step
                }),
            )
        }
    }

    @Test
    fun immutableIdentityAndIllegalStatusRollbackCompletely() {
        val original = TestRunPersistenceMapper.toPersistence(scenario(), runningRun())
        database.testRunDao().storeSnapshot(original, null)

        assertThrows(SnapshotConflictException::class.java) {
            database.testRunDao().storeSnapshot(
                original.copy(run = original.run.copy(startedAtMillis = original.run.startedAtMillis + 1)),
                0L,
            )
        }
        assertThrows(SnapshotConflictException::class.java) {
            database.testRunDao().storeSnapshot(
                original.copy(run = original.run.copy(status = "CREATED")),
                0L,
            )
        }

        assertEquals(0L, database.testRunDao().findRun(original.run.runId)?.revision)
        assertEquals(original, database.testRunDao().loadSnapshot(original.run.runId))
    }

    @Test
    fun legalExtensionAppendsHistoryWithoutDuplicates() {
        val initial = repository.saveSnapshot(scenario(), runningRun())
        val completed = completedRun()

        repository.saveSnapshot(scenario(), completed, initial.revision)

        assertEquals(completed.events.size, database.testRunDao().eventCount(completed.id.value))
        assertEquals(completed.timeline.size, database.testRunDao().timelineCount(completed.id.value))
        assertEquals(completed, repository.get(completed.id)?.run)
    }

    @Test
    fun failureDuringAppendRollsBackCasAndChildren() {
        val original = TestRunPersistenceMapper.toPersistence(scenario(), runningRun())
        database.testRunDao().storeSnapshot(original, null)
        val invalidEntry = original.timeline.last().copy(
            timelineEntryId = "invalid-fk-entry",
            sequenceNumber = original.timeline.size.toLong(),
            relatedEventId = "missing-event",
        )
        val invalid = original.copy(timeline = original.timeline + invalidEntry)

        assertThrows(RuntimeException::class.java) {
            database.testRunDao().storeSnapshot(invalid, 0L)
        }

        assertEquals(original, database.testRunDao().loadSnapshot(original.run.runId))
        assertEquals(0L, database.testRunDao().findRun(original.run.runId)?.revision)
    }

    @Test
    fun terminalSnapshotIsImmutable() {
        val terminal = completedRun()
        repository.saveSnapshot(scenario(), terminal)

        assertThrows(SnapshotConflictException::class.java) {
            repository.saveSnapshot(scenario(), terminal, 0L)
        }
        assertEquals(StoredTestRun(scenario(), terminal, 0L), repository.get(terminal.id))
    }

    @Test
    fun compositeForeignKeyRejectsEventFromAnotherRun() {
        val first = TestRunPersistenceMapper.toPersistence(scenario(), runningRun())
        database.testRunDao().storeSnapshot(first, null)
        val secondRunId = "run-2"
        val second = first.copy(
            run = first.run.copy(runId = secondRunId, revision = 0L),
            events = emptyList(),
            references = emptyList(),
            timeline = listOf(
                first.timeline.first().copy(
                    timelineEntryId = "run-2-entry",
                    runId = secondRunId,
                    relatedEventId = first.events.single().eventId,
                ),
            ),
        )

        assertThrows(RuntimeException::class.java) {
            database.testRunDao().storeSnapshot(second, null)
        }
        assertNull(database.testRunDao().findRun(secondRunId))
    }

    @Test
    fun staleCasAcrossTwoDatabaseInstancesCannotOverwriteWinner() {
        database.close()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "cas-${UUID.randomUUID()}.db"
        val firstDatabase = fileDatabase(context, name)
        val secondDatabase = fileDatabase(context, name)
        try {
            val firstRepository = RoomTestRunRepository(firstDatabase.testRunDao())
            val secondRepository = RoomTestRunRepository(secondDatabase.testRunDao())
            firstRepository.saveSnapshot(scenario(), runningRun())
            val firstView = requireNotNull(firstRepository.get(RunId("run-1")))
            val secondView = requireNotNull(secondRepository.get(RunId("run-1")))
            assertEquals(0L, firstView.revision)
            assertEquals(0L, secondView.revision)

            val winner = firstRepository.saveSnapshot(
                scenario(),
                completedRun(),
                firstView.revision,
            )
            assertEquals(1L, winner.revision)
            assertThrows(SnapshotConflictException::class.java) {
                secondRepository.saveSnapshot(
                    scenario(),
                    abortedRun(),
                    secondView.revision,
                )
            }

            val finalState = secondRepository.get(RunId("run-1"))
            assertEquals(1L, finalState?.revision)
            assertEquals(completedRun(), finalState?.run)
        } finally {
            firstDatabase.close()
            secondDatabase.close()
            context.deleteDatabase(name)
            database = Room.inMemoryDatabaseBuilder(context, TestDialerDatabase::class.java)
                .allowMainThreadQueries()
                .build()
            repository = RoomTestRunRepository(database.testRunDao())
        }
    }

    private fun fileDatabase(context: Context, name: String): TestDialerDatabase =
        Room.databaseBuilder(context, TestDialerDatabase::class.java, name)
            .allowMainThreadQueries()
            .build()

    private fun scenario() = ScenarioDefinition(
        id = ScenarioId("rating-e2e"),
        version = 2,
        name = "Rating E2E",
        description = "Voice, SMS and data billing",
        steps = listOf(
            ScenarioStepDefinition(
                id = StepId("voice"),
                order = 0,
                title = "Voice",
                instruction = "Call the destination",
                action = TestAction.Voice("+48123123123"),
                expectedResult = ExpectedResult("VOICE_CDR", "One voice CDR is rated"),
            ),
            ScenarioStepDefinition(
                id = StepId("sms"),
                order = 1,
                title = "SMS",
                instruction = "Send the message",
                action = TestAction.Sms("+48999999999", "billing marker"),
                expectedResult = ExpectedResult("SMS_CDR", "One SMS CDR is rated"),
            ),
            ScenarioStepDefinition(
                id = StepId("data"),
                order = 2,
                title = "Data",
                instruction = "Fetch the target",
                action = TestAction.Data("https://example.invalid/marker"),
                expectedResult = null,
            ),
        ),
    )

    private fun runningRun(): TestRun {
        val runId = RunId("run-1")
        val eventId = EventId("event-1")
        val stepId = StepId("voice")
        val attemptId = AttemptId("attempt-1")
        val event = TestEvent(
            id = eventId,
            runId = runId,
            stepId = stepId,
            action = TestAction.Voice("+48123123123"),
            occurredAtMillis = 1_700_000_000_002L,
            observation = Observation(
                ObservationStatus.CONFIRMED,
                ObservationSource.TESTER,
                "MANUAL_OK",
                "Tester observed completion",
            ),
            correlation = CorrelationMetadata(
                sourceAddress = "subscriber-A",
                destinationAddress = "+48123123123",
                subscriberAlias = "rating-user",
                references = listOf(
                    CorrelationReference("test-marker", "abc"),
                    CorrelationReference("external-session", "xyz"),
                ),
            ),
        )
        return TestRun(
            id = runId,
            scenarioId = ScenarioId("rating-e2e"),
            scenarioVersion = 2,
            status = TestRunStatus.RUNNING,
            startedAtMillis = 1_700_000_000_000L,
            events = listOf(event),
            timeline = listOf(
                timelineEntry(0, TimelineEntryKind.RUN_STARTED),
                timelineEntry(1, TimelineEntryKind.STEP_STARTED, stepId),
                timelineEntry(2, TimelineEntryKind.ATTEMPT_STARTED, stepId, attemptId),
                timelineEntry(3, TimelineEntryKind.ACTION_RECORDED, stepId, attemptId, eventId),
            ),
        )
    }

    private fun completedRun(): TestRun {
        val running = runningRun()
        return running.copy(
            status = TestRunStatus.COMPLETED,
            completedAtMillis = 1_699_999_999_900L,
            timeline = running.timeline + listOf(
                timelineEntry(4, TimelineEntryKind.ATTEMPT_FINISHED, StepId("voice"), AttemptId("attempt-1")),
                timelineEntry(5, TimelineEntryKind.STEP_FINISHED, StepId("voice")),
                timelineEntry(6, TimelineEntryKind.RUN_COMPLETED),
            ),
        )
    }

    private fun abortedRun(): TestRun {
        val running = runningRun()
        return running.copy(
            status = TestRunStatus.ABORTED,
            completedAtMillis = 1_700_000_000_010L,
            timeline = running.timeline + timelineEntry(4, TimelineEntryKind.RUN_ABORTED),
        )
    }

    private fun timelineEntry(
        sequence: Long,
        kind: TimelineEntryKind,
        stepId: StepId? = null,
        attemptId: AttemptId? = null,
        eventId: EventId? = null,
    ) = TimelineEntry(
        id = TimelineEntryId("timeline-$sequence"),
        runId = RunId("run-1"),
        sequenceNumber = sequence,
        kind = kind,
        capturedAt = CapturedTime(
            epochMillis = 1_700_000_000_000L - sequence,
            monotonicNanos = 10_000L + sequence,
        ),
        stepId = stepId,
        attemptId = attemptId,
        relatedEventId = eventId,
    )
}
