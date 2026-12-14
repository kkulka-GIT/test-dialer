package com.example.testdialer

import android.content.res.Configuration
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ScrollView
import com.example.testdialer.ui.RunHomeView
import com.example.testdialer.ui.SystemStatusStripView
import com.example.testdialer.persistence.TestRunRepository
import com.example.testdialer.persistence.StoredTestRun
import com.example.testdialer.persistence.TestRunSummary
import com.example.testdialer.domain.EventId
import com.example.testdialer.domain.RunId
import com.example.testdialer.domain.ScenarioDefinition
import com.example.testdialer.domain.ScenarioId
import com.example.testdialer.domain.ScenarioStepDefinition
import com.example.testdialer.domain.StepId
import com.example.testdialer.domain.TestAction
import com.example.testdialer.domain.TestEvent
import com.example.testdialer.domain.TestRun
import com.example.testdialer.domain.TestRunStatus
import com.example.testdialer.register.RegisterUiState
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.Executors
import com.example.testdialer.sms.GuidedSmsUiState

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MainActivitySmokeTest {
    @Test
    fun `operations home replaces separate Status and Test navigation`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val root = activity.findViewById<android.view.ViewGroup>(android.R.id.content)
        val buttons = descendants(root).filterIsInstance<Button>().toList()
        val allText = collectText(root)
        val settings = buttons.single { it.text.toString() == "Ustawienia" }

        assertEquals("Operacje", activity.getString(R.string.nav_operations))
        assertEquals(activity.getString(R.string.settings_accessibility), settings.contentDescription.toString())
        assertTrue(settings.contentDescription.toString().contains("kopie zapasowe"))
        assertTrue(buttons.any { it.text.toString() == "Operacje" })
        assertTrue(buttons.any { it.text.toString() == activity.getString(R.string.nav_register) })
        assertFalse(buttons.any { it.text.toString() == activity.getString(R.string.nav_status) })
        assertFalse(buttons.any { it.text.toString() == activity.getString(R.string.nav_test) })
        assertFalse(allText.contains(activity.getString(R.string.status_dashboard_title)))
        assertFalse(allText.contains("Ręczna sesja billingowa"))
        assertTrue(allText.contains(activity.getString(R.string.run_home_title)))
    }

    @Test
    fun `run centered shell is neutral and keeps all task entry points`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()

        findButton(activity, activity.getString(R.string.nav_operations)).performClick()
        val allText = collectText(activity.findViewById(android.R.id.content))

        assertTrue(allText.contains(activity.getString(R.string.run_empty_title)))
        assertTrue(allText.contains(activity.getString(R.string.run_tasks_title)))
        val addTest = findButton(activity, activity.getString(R.string.run_add_test))
        assertNotNull(addTest)
        assertNotNull(findButton(activity, activity.getString(R.string.voice_type)))
        assertNotNull(findButton(activity, activity.getString(R.string.sms_type)))
        assertNotNull(findButton(activity, activity.getString(R.string.data_type)))
        assertNotNull(findButton(activity, activity.getString(R.string.manual_session_start)))

        addTest.performClick()
        val afterCta = collectText(activity.findViewById(android.R.id.content))
        assertTrue(afterCta.contains(activity.getString(R.string.run_empty_title)))
        assertFalse(afterCta.contains(activity.getString(R.string.manual_session_active, "")))
    }

    @Test
    fun `add test opens a chooser without persisting or executing until service is selected`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val repository = (activity.application as TestDialerApplication).testRunRepository
        val before = persistedRunCount(repository)
        findButton(activity, activity.getString(R.string.run_add_test)).performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull(dialog)
        assertEquals("Połączenie", dialog.listView.adapter.getItem(0).toString())
        assertEquals("SMS", dialog.listView.adapter.getItem(1).toString())
        assertEquals("Dane", dialog.listView.adapter.getItem(2).toString())
        assertEquals(before, persistedRunCount(repository))
        assertNull(Shadows.shadowOf(activity).nextStartedActivity)
        dialog.dismiss()
        controller.pause().stop().destroy()
    }

    @Test
    fun `legacy voice UI remains reachable after ComponentActivity migration`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        findButton(activity, activity.getString(R.string.nav_operations)).performClick()

        assertNotNull(findButton(activity, activity.getString(R.string.dial_test)))
        assertTrue(activity.findViewById<android.view.View>(android.R.id.content).isShown)
        controller.configurationChange(Configuration())
    }

    @Test
    fun `manual session and history entry points are visible`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        findButton(activity, activity.getString(R.string.nav_operations)).performClick()
        assertNotNull(findButton(activity, activity.getString(R.string.manual_session_start)))

        findButton(activity, activity.getString(R.string.nav_register)).performClick()
        val allText = collectText(activity.findViewById(android.R.id.content))
        assertTrue(allText.contains(activity.getString(R.string.manual_history_title)))
        assertTrue(allText.contains(activity.getString(R.string.legacy_voice_history_title)))
    }

    @Test
    fun `guided SMS and cellular Data remain reachable without hiding Voice`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        findButton(activity, activity.getString(R.string.nav_operations)).performClick()

        findButton(activity, activity.getString(R.string.sms_type)).performClick()
        var allText = collectText(activity.findViewById(android.R.id.content))
        assertTrue(allText.contains(activity.getString(R.string.sms_card_title)))
        assertNotNull(findButton(activity, activity.getString(R.string.sms_open_composer)))
        assertSingleStatusStrip(activity)

        findButton(activity, activity.getString(R.string.data_type)).performClick()
        allText = collectText(activity.findViewById(android.R.id.content))
        assertTrue(allText.contains(activity.getString(R.string.data_card_title)))
        assertNotNull(findButton(activity, activity.getString(R.string.data_start)))
        assertSingleStatusStrip(activity)

        findButton(activity, activity.getString(R.string.voice_type)).performClick()
        assertNotNull(findButton(activity, activity.getString(R.string.dial_test)))
        assertSingleStatusStrip(activity)
    }

    @Test
    fun `selected task survives rotation in run centered shell`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        findButton(activity, activity.getString(R.string.nav_operations)).performClick()
        findButton(activity, activity.getString(R.string.data_type)).performClick()

        controller.configurationChange(Configuration())
        val rotated = controller.get()

        assertTrue(collectText(rotated.findViewById(android.R.id.content)).contains(
            rotated.getString(R.string.data_card_title),
        ))
        val dataButton = findButton(rotated, rotated.getString(R.string.data_type))
        assertEquals(1f, dataButton.alpha)
        assertTrue(dataButton.isSelected)
    }

    @Test
    fun `planned Task actions name the Task for accessibility and reopen a fresh prefilled form`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        prepareBuiltInScenario(activity)
        val smsTitle = "SMS standard"
        val openDescription = activity.getString(R.string.task_open_accessibility, smsTitle)
        val skipDescription = activity.getString(R.string.task_skip_accessibility, smsTitle)
        val openSms = awaitButtonWithDescription(activity, openDescription)

        assertNotNull(awaitButtonWithDescription(activity, skipDescription))
        MainActivity::class.java.getDeclaredField("guidedSmsState").apply {
            isAccessible = true
            set(activity, GuidedSmsUiState(saved = true))
        }

        openSms.performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val inputs = descendants(activity.findViewById(android.R.id.content)).filterIsInstance<EditText>().toList()
        assertTrue(inputs.any { it.text.toString() == "+48123456789" })
        assertTrue(inputs.any { it.text.toString() == "Test Dialer" })
        assertNotNull(findButton(activity, activity.getString(R.string.sms_open_composer)))
    }

    @Test
    fun `planned execution keeps Run Task and stage visible with compact optional fields`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        prepareBuiltInScenario(activity)
        val taskTitle = "SMS standard"
        awaitButtonWithDescription(
            activity,
            activity.getString(R.string.task_open_accessibility, taskTitle),
        ).performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val root = activity.findViewById<android.view.ViewGroup>(android.R.id.content)
        val context = descendants(root).first {
            it.contentDescription?.toString()?.contains("Aktywna sesja") == true &&
                it.contentDescription?.toString()?.contains(taskTitle) == true
        }
        assertTrue(context.contentDescription.contains(activity.getString(R.string.execution_stage_prepare)))
        val optionalButton = findButton(activity, activity.getString(R.string.execution_optional_details))
        val labelInput = descendants(root).filterIsInstance<EditText>()
            .first { it.hint == activity.getString(R.string.sms_label_hint) }
        assertEquals(View.GONE, labelInput.parent.let { it as View }.visibility)
        assertEquals(
            activity.getString(R.string.execution_optional_collapsed),
            optionalButton.stateDescription,
        )

        optionalButton.performClick()
        assertTrue(labelInput.isShown)
        assertEquals(activity.getString(R.string.execution_optional_hide), optionalButton.text.toString())
        assertEquals(activity.getString(R.string.execution_optional_hide), optionalButton.contentDescription)
        assertEquals(
            activity.getString(R.string.execution_optional_expanded),
            optionalButton.stateDescription,
        )
        assertSingleStatusStrip(activity)
    }

    @Test
    fun `unfinished asynchronous SMS keeps its execution screen selected`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        findButton(activity, activity.getString(R.string.sms_type)).performClick()
        MainActivity::class.java.getDeclaredField("guidedSmsState").apply {
            isAccessible = true
            set(activity, GuidedSmsUiState(awaitingObservation = true))
        }
        renderScenario(activity, "SMS")

        val dataButton = findButton(activity, activity.getString(R.string.data_type))

        assertFalse(dataButton.isEnabled)
        dataButton.performClick()
        assertTrue(findButton(activity, activity.getString(R.string.sms_type)).isSelected)
        assertTrue(collectText(activity.findViewById(android.R.id.content)).contains(
            activity.getString(R.string.sms_observation_title),
        ))
    }

    @Test
    fun `unfinished Voice observation keeps its execution screen selected`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        MainActivity::class.java.getDeclaredField("awaitingVoiceOutcome").apply {
            isAccessible = true
            setBoolean(activity, true)
        }
        renderScenario(activity, "VOICE")

        val smsButton = findButton(activity, activity.getString(R.string.sms_type))

        assertFalse(smsButton.isEnabled)
        smsButton.performClick()
        assertTrue(findButton(activity, activity.getString(R.string.voice_type)).isSelected)
        assertTrue(collectText(activity.findViewById(android.R.id.content)).contains(
            activity.getString(R.string.voice_outcome_title),
        ))
    }

    @Test
    fun `Voice observation requires confirmation and cancel keeps it unsaved`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        MainActivity::class.java.getDeclaredField("pendingPhoneNumber").apply {
            isAccessible = true
            set(activity, "+48123123123")
        }
        MainActivity::class.java.getDeclaredField("awaitingVoiceOutcome").apply {
            isAccessible = true
            setBoolean(activity, true)
        }
        renderScenario(activity, "VOICE")

        findButton(activity, activity.getString(R.string.outcome_success)).performClick()
        val dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(dialog.isShowing)
        assertTrue(dialog.findViewById<android.widget.TextView>(android.R.id.message).text.contains("+48123123123"))
        assertTrue(dialog.findViewById<android.widget.TextView>(android.R.id.message).text.contains(
            activity.getString(R.string.outcome_success),
        ))
        dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick()

        assertTrue(MainActivity::class.java.getDeclaredField("awaitingVoiceOutcome").apply {
            isAccessible = true
        }.getBoolean(activity))
        assertTrue(collectText(activity.findViewById(android.R.id.content)).contains(
            activity.getString(R.string.voice_outcome_title),
        ))
    }

    @Test
    fun `SMS observation requires confirmation and cancel keeps it pending`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        MainActivity::class.java.getDeclaredField("guidedSmsState").apply {
            isAccessible = true
            set(activity, GuidedSmsUiState(
                awaitingObservation = true,
                input = com.example.testdialer.sms.GuidedSmsInput("+48999888777", "Kontrola", null),
            ))
        }
        renderScenario(activity, "SMS")

        findButton(activity, activity.getString(R.string.sms_user_reported_sent)).performClick()
        val dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(dialog.isShowing)
        assertTrue(dialog.findViewById<android.widget.TextView>(android.R.id.message).text.contains("+48999888777"))
        assertTrue(dialog.findViewById<android.widget.TextView>(android.R.id.message).text.contains(
            activity.getString(R.string.sms_user_reported_sent),
        ))
        dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick()

        assertTrue(collectText(activity.findViewById(android.R.id.content)).contains(
            activity.getString(R.string.sms_observation_title),
        ))
    }

    @Test
    fun `running Data keeps its execution screen selected`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        findButton(activity, activity.getString(R.string.data_type)).performClick()
        MainActivity::class.java.getDeclaredField("cellularDataState").apply {
            isAccessible = true
            set(activity, com.example.testdialer.data.CellularDataUiState(busy = true))
        }
        renderScenario(activity, "DATA")

        val smsButton = findButton(activity, activity.getString(R.string.sms_type))

        assertFalse(smsButton.isEnabled)
        smsButton.performClick()
        assertTrue(findButton(activity, activity.getString(R.string.data_type)).isSelected)
        assertTrue(collectText(activity.findViewById(android.R.id.content)).contains(
            activity.getString(R.string.data_running),
        ))
    }

    @Test
    fun `edited Scenario parameters survive rotation and remain executable`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        prepareBuiltInScenario(activity)
        awaitButtonWithDescription(
            activity,
            activity.getString(R.string.task_open_accessibility, "SMS standard"),
        ).performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val inputs = descendants(activity.findViewById(android.R.id.content)).filterIsInstance<EditText>().toList()
        inputs.first { it.hint == activity.getString(R.string.sms_destination_hint) }.setText("+48999888777")
        inputs.first { it.hint == activity.getString(R.string.sms_message_hint) }.setText("Edytowana treść")

        controller.configurationChange(Configuration())
        val rotated = controller.get()
        val rotatedInputs = descendants(rotated.findViewById(android.R.id.content)).filterIsInstance<EditText>().toList()
        assertEquals("+48999888777", rotatedInputs.first { it.hint == rotated.getString(R.string.sms_destination_hint) }.text.toString())
        assertEquals("Edytowana treść", rotatedInputs.first { it.hint == rotated.getString(R.string.sms_message_hint) }.text.toString())
        assertNotNull(findButton(rotated, rotated.getString(R.string.sms_open_composer)))
        assertSingleStatusStrip(rotated)
    }

    @Test
    fun `test section and status strip survive lifecycle restart and rotation`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        findButton(activity, activity.getString(R.string.nav_operations)).performClick()

        controller.pause().stop().start().resume()
        controller.configurationChange(Configuration())
        val restored = controller.get()

        assertTrue(collectText(restored.findViewById(android.R.id.content)).contains(
            restored.getString(R.string.run_home_title),
        ))
        val strip = descendants(restored.findViewById(android.R.id.content))
            .filterIsInstance<SystemStatusStripView>()
            .single()
        assertTrue(collectText(strip).contains(restored.getString(R.string.status_wifi_label)))
        assertNotNull(findButton(restored, restored.getString(R.string.run_add_test)))
    }

    @Test
    fun `register labels new Run history and separates legacy Voice records`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        setRegisterState(activity, RegisterUiState())
        findButton(activity, activity.getString(R.string.nav_register)).performClick()
        val text = collectText(activity.findViewById(android.R.id.content))

        assertTrue(text.contains(activity.getString(R.string.register_runs_empty_title)))
        assertTrue(text.contains(activity.getString(R.string.manual_history_title)))
        assertTrue(text.contains(activity.getString(R.string.legacy_voice_history_title)))
        assertTrue(text.contains(activity.getString(R.string.legacy_voice_history_description)))
        assertTrue(text.indexOf(activity.getString(R.string.manual_history_title)) <
            text.indexOf(activity.getString(R.string.legacy_voice_history_title)))
    }

    @Test
    fun `register navigates from run list to event details and back`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val stored = sampleStoredRun()
        setRegisterState(
            activity,
            RegisterUiState(
                runs = listOf(TestRunSummary(
                    stored.run.id,
                    stored.scenario.name,
                    1,
                    TestRunStatus.CREATED,
                    1L,
                    null,
                    0L,
                    1,
                )),
            ),
        )
        findButton(activity, activity.getString(R.string.nav_register)).performClick()
        findButton(activity, activity.getString(R.string.register_open_run)).performClick()
        setRegisterState(activity, RegisterUiState(runs = listOf(), selectedRun = stored))
        findButton(activity, activity.getString(R.string.register_open_event)).performClick()
        setRegisterState(
            activity,
            RegisterUiState(selectedRun = stored, selectedEventId = EventId("event-1")),
        )
        val detailText = collectText(activity.findViewById(android.R.id.content))
        assertTrue(detailText.contains(activity.getString(R.string.register_event_detail_title)))
        assertTrue(detailText.contains("+48123"))
        assertTrue(detailText.contains("event-1"))

        findButton(activity, activity.getString(R.string.register_copy_correlation)).performClick()
        val copied = activity.getSystemService(android.content.ClipboardManager::class.java)
            .primaryClip!!.getItemAt(0).text.toString()
        assertTrue(copied.contains("Epoch ms: 1"))
        assertTrue(copied.contains("Event ID: event-1"))
        assertTrue(copied.contains("Cel: +48123"))
        assertTrue(copied.contains("Ocena billingu: poza tym zestawem"))
        assertFalse(copied.contains("Oczekiwano:"))

        findButton(activity, activity.getString(R.string.register_back_to_run)).performClick()
        setRegisterState(activity, RegisterUiState(selectedRun = stored))
        assertTrue(collectText(activity.findViewById(android.R.id.content)).contains(
            activity.getString(R.string.register_events_title),
        ))
    }

    @Test
    fun `register error remains visible and accessible in run and event details`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val stored = sampleStoredRun()
        val error = "Błąd odświeżenia Rejestru"

        setRegisterState(activity, RegisterUiState(selectedRun = stored, error = error))
        var root = activity.findViewById<android.view.ViewGroup>(android.R.id.content)
        assertTrue(collectText(root).contains(error))
        assertTrue(descendants(root).any { it.contentDescription?.toString() == error })

        setRegisterState(
            activity,
            RegisterUiState(
                selectedRun = stored,
                selectedEventId = EventId("event-1"),
                error = error,
            ),
        )
        root = activity.findViewById(android.R.id.content)
        assertTrue(collectText(root).contains(error))
        assertTrue(descendants(root).any { it.contentDescription?.toString() == error })
    }

    @Test
    fun `system back ignores register selection outside register section`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val stored = sampleStoredRun()
        setRegisterState(activity, RegisterUiState(selectedRun = stored))
        findButton(activity, activity.getString(R.string.nav_operations)).performClick()

        activity.onBackPressedDispatcher.onBackPressed()

        val state = MainActivity::class.java.getDeclaredField("registerState").apply {
            isAccessible = true
        }.get(activity) as RegisterUiState
        assertEquals(stored.run.id, state.selectedRun?.run?.id)
    }

    @Test
    fun `register detail survives rotation through retained view model state`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        prepareBuiltInScenario(activity)
        findButton(activity, activity.getString(R.string.nav_register)).performClick()
        val openRun = awaitButtonWithDescription(
            activity,
            activity.getString(
                R.string.register_open_run_accessibility,
                "Podstawowy test Voice / SMS / Data",
            ),
        )
        openRun.performClick()
        repeat(100) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (collectText(activity.findViewById(android.R.id.content)).contains(
                    activity.getString(R.string.register_events_title),
                )
            ) return@repeat
            Thread.sleep(10)
        }
        controller.configurationChange(Configuration())

        val rotated = controller.get()
        val text = collectText(rotated.findViewById(android.R.id.content))
        assertTrue(text.contains(rotated.getString(R.string.register_events_title)))
        assertTrue(text.contains(rotated.getString(R.string.register_back_to_runs)))
    }

    private fun prepareBuiltInScenario(activity: MainActivity) {
        val ui = Shadows.shadowOf(Looper.getMainLooper())
        val title = activity.getString(R.string.run_choose_scenario)
        fun enabledChooserButton(): Button? {
            repeat(100) {
                ui.idle()
                descendants(activity.findViewById(android.R.id.content)).filterIsInstance<Button>()
                    .firstOrNull { it.text.toString() == title && it.isEnabled && it.isShown }
                    ?.let { return it }
                // Restoring the active run uses the repository executor.
                Thread.sleep(10)
            }
            return null
        }
        checkNotNull(enabledChooserButton()) { "Scenario button did not become ready" }.performClick()
        ui.idle()
        val chooser = checkNotNull(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()) {
            "Scenario chooser did not open"
        }
        check(chooser.isShowing)
        checkNotNull(chooser.listView) { "Scenario choices were not shown" }.performItemClick(null, 0, 0)
        ui.idle()
        val preview = checkNotNull(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog())
        check(preview !== chooser && preview.isShowing) { "Scenario preview did not open" }
        checkNotNull(preview.getButton(android.app.AlertDialog.BUTTON_POSITIVE)).performClick()
    }

    private fun findButton(activity: MainActivity, text: String): Button {
        val root = activity.findViewById<android.view.ViewGroup>(android.R.id.content)
        return descendants(root).filterIsInstance<Button>().first { it.text.toString() == text }
    }

    private fun awaitButtonWithDescription(activity: MainActivity, description: String): Button {
        repeat(100) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            descendants(activity.findViewById(android.R.id.content)).filterIsInstance<Button>()
                .firstOrNull { it.contentDescription?.toString() == description }
                ?.let { return it }
            Thread.sleep(10)
        }
        error("Button not found: $description")
    }

    private fun collectText(root: android.view.View): String =
        descendants(root).filterIsInstance<android.widget.TextView>().joinToString("\n") { it.text }

    private fun renderScenario(activity: MainActivity, typeName: String) {
        val typeClass = Class.forName("com.example.testdialer.ui.TestType")
        val type = typeClass.enumConstants.first { (it as Enum<*>).name == typeName }
        MainActivity::class.java.getDeclaredMethod("renderScenario", typeClass).apply {
            isAccessible = true
            invoke(activity, type)
        }
    }

    private fun persistedRunCount(repository: TestRunRepository): Int {
        val executor = Executors.newSingleThreadExecutor()
        return try {
            executor.submit<Int> { repository.listSummaries().size }.get()
        } finally {
            executor.shutdownNow()
        }
    }

    private fun assertSingleStatusStrip(activity: MainActivity) {
        val strips = descendants(activity.findViewById(android.R.id.content))
            .filterIsInstance<SystemStatusStripView>()
            .toList()
        assertEquals(1, strips.size)
        val text = collectText(strips.single())
        assertTrue(text.contains(activity.getString(R.string.status_sim_label)))
        assertTrue(text.contains(activity.getString(R.string.status_cellular_label)))
        assertTrue(text.contains("VPN"))
        assertTrue(text.contains(activity.getString(R.string.status_wifi_label)))
        assertTrue(text.contains("Sieć domyślna aplikacji:"))
    }

    private fun setRegisterState(activity: MainActivity, state: RegisterUiState) {
        MainActivity::class.java.getDeclaredField("registerState").apply {
            isAccessible = true
            set(activity, state)
        }
        MainActivity::class.java.getDeclaredMethod("renderRegister").apply {
            isAccessible = true
            invoke(activity)
        }
    }

    private fun sampleStoredRun(): StoredTestRun {
        val scenario = ScenarioDefinition(
            id = ScenarioId("register-test"),
            version = 1,
            name = "Register test",
            steps = listOf(ScenarioStepDefinition(
                id = StepId("step-1"),
                order = 0,
                title = "Voice",
                instruction = "Record",
                action = TestAction.Voice("+48123"),
            )),
        )
        val runId = RunId("run-1")
        val event = TestEvent(
            id = EventId("event-1"),
            runId = runId,
            stepId = StepId("step-1"),
            action = TestAction.Voice("+48123"),
            occurredAtMillis = 1L,
        )
        return StoredTestRun(
            scenario = scenario,
            run = TestRun(
                id = runId,
                scenarioId = scenario.id,
                scenarioVersion = 1,
                status = TestRunStatus.CREATED,
                startedAtMillis = 1L,
                events = listOf(event),
            ),
            revision = 0L,
        )
    }

    private fun descendants(root: android.view.View): Sequence<android.view.View> = sequence {
        yield(root)
        if (root is android.view.ViewGroup) {
            repeat(root.childCount) { yieldAll(descendants(root.getChildAt(it))) }
        }
    }
}
