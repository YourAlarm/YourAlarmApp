package app.youralarm

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintSet
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

/**
 * Activity that turns on the screen and keeps it on while the alarm is ringing.
 * Shows alarm information and controls. Handles challenges for stopping or snoozing.
 */
class WakeScreenActivity : AppCompatActivity() {

    private var alarmId: Long = -1L
    private var alarmName: String = ""
    private var challengeStop = false
    private var challengeSnooze = false
    private var challengeSnoozeNth = 1
    private var selectedChallengesStop = ""
    private var selectedChallengesSnooze = ""
    private var currentChallengeType = ""
    private var expectedAnswer = ""
    private var isActionStop = false
    private var snoozeMinutesValue = 10
    private var snoozeCountValue = 0
    private var webhooksOnStart = ""
    private var webhooksOnStop = ""
    private var webhooksOnSnooze = ""

    private val stopReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            AppLogger.i(TAG, "Received stop-wake broadcast for alarm $alarmId ($alarmName), finishing")
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        alarmId = intent.getLongExtra(AlarmReceiver.EXTRA_ALARM_ID, -1L)
        alarmName = intent.getStringExtra("alarm_name") ?: ""
        AppLogger.i(
            TAG,
            "onCreate: alarmId=$alarmId ($alarmName)"
        )
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        val km = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        km.requestDismissKeyguard(this, null)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_wake_screen)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.rootWakeScreen)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(
                left = systemBars.left,
                top = systemBars.top,
                right = systemBars.right,
                bottom = systemBars.bottom
            )
            insets
        }

        alarmId = intent.getLongExtra(AlarmReceiver.EXTRA_ALARM_ID, -1L)
        val snoozeEnabled = intent.getBooleanExtra("snooze_enabled", false)
        val snoozeMinutes = intent.getIntExtra("snooze_minutes", 10)
        val snoozeCount = intent.getIntExtra(AlarmReceiver.EXTRA_SNOOZE_COUNT, 0)
        val stopButtonSize = intent.getIntExtra("stop_button_size", 0)
        val snoozeButtonSize = intent.getIntExtra("snooze_button_size", 0)
        val stopButtonAtTop = intent.getBooleanExtra("stop_button_at_top", true)
        val stopButtonColor = intent.getIntExtra("stop_button_color", 0)
        val snoozeButtonColor = intent.getIntExtra("snooze_button_color", 0)

        challengeStop = intent.getBooleanExtra("challenge_stop", false)
        challengeSnooze = intent.getBooleanExtra("challenge_snooze", false)
        challengeSnoozeNth = intent.getIntExtra("challenge_snooze_nth", 1)
        selectedChallengesStop = intent.getStringExtra("selected_challenges_stop") ?: ""
        selectedChallengesSnooze = intent.getStringExtra("selected_challenges_snooze") ?: ""
        snoozeMinutesValue = snoozeMinutes
        snoozeCountValue = snoozeCount
        webhooksOnStart = intent.getStringExtra("webhooks_on_start") ?: ""
        webhooksOnStop = intent.getStringExtra("webhooks_on_stop") ?: ""
        webhooksOnSnooze = intent.getStringExtra("webhooks_on_snooze") ?: ""

        findViewById<TextView>(R.id.textAlarmName).text = alarmName

        val btnStop = findViewById<Button>(R.id.btnStop)
        btnStop.setOnClickListener {
            if (challengeStop) {
                isActionStop = true
                showChallenge()
            } else {
                performStop()
            }
        }

        if (stopButtonColor != 0) {
            btnStop.backgroundTintList = ColorStateList.valueOf(stopButtonColor)
            val textColor =
                if (ColorUtils.calculateLuminance(stopButtonColor) > 0.5) Color.BLACK else Color.WHITE
            btnStop.setTextColor(textColor)
        }

        val btnSnooze = findViewById<Button>(R.id.btnSnooze)
        if (snoozeEnabled) {
            btnSnooze.visibility = View.VISIBLE
            btnSnooze.text = resources.getQuantityString(
                R.plurals.snooze_minutes_label,
                snoozeMinutes,
                snoozeMinutes
            )
            if (snoozeButtonColor != 0) {
                btnSnooze.backgroundTintList = ColorStateList.valueOf(snoozeButtonColor)
                val textColor =
                    if (ColorUtils.calculateLuminance(snoozeButtonColor) > 0.5) Color.BLACK else Color.WHITE
                btnSnooze.setTextColor(textColor)
            }
            btnSnooze.setOnClickListener {
                if (challengeSnooze && (snoozeCountValue + 1) >= challengeSnoozeNth) {
                    isActionStop = false
                    showChallenge()
                } else {
                    performSnooze()
                }
            }
        } else {
            btnSnooze.visibility = View.GONE
        }

        findViewById<Button>(R.id.btnSubmitChallenge).setOnClickListener {
            checkChallenge()
        }

        findViewById<Button>(R.id.btnShowChallengeAgain).setOnClickListener {
            val question = findViewById<TextView>(R.id.textChallengeQuestion)
            val btnShowAgain = findViewById<Button>(R.id.btnShowChallengeAgain)
            val editInput = findViewById<TextInputEditText>(R.id.editChallengeInput)

            question.text = expectedAnswer
            btnShowAgain.visibility = View.GONE

            // Hide keyboard if it was open
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(editInput.windowToken, 0)
            editInput.clearFocus()
        }

        applyButtonSizes(snoozeEnabled, stopButtonSize, snoozeButtonSize, stopButtonAtTop)

        val directStop = intent.getBooleanExtra("direct_challenge_stop", false)
        val directSnooze = intent.getBooleanExtra("direct_challenge_snooze", false)
        if (directStop) {
            isActionStop = true
            showChallenge()
        } else if (directSnooze) {
            isActionStop = false
            showChallenge()
        }

        AppLogger.i(TAG, "WakeScreenActivity started for alarm $alarmId ($alarmName) – screen on, kept awake")
        ContextCompat.registerReceiver(
            this,
            stopReceiver,
            IntentFilter(AlarmService.ACTION_STOP_WAKE),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    private fun performStop() {
        val stopIntent = Intent(this, AlarmService::class.java).apply {
            action = AlarmService.ACTION_STOP
            putExtra(AlarmReceiver.EXTRA_ALARM_ID, alarmId)
            putExtra("webhooks_on_start", webhooksOnStart)
            putExtra("webhooks_on_stop", webhooksOnStop)
            putExtra("webhooks_on_snooze", webhooksOnSnooze)
        }
        startService(stopIntent)
        finish()
    }

    private fun performSnooze() {
        val snoozeIntent = Intent(this, AlarmService::class.java).apply {
            action = AlarmService.ACTION_SNOOZE
            putExtra(AlarmReceiver.EXTRA_ALARM_ID, alarmId)
            putExtra(AlarmService.EXTRA_SNOOZE_MINUTES, snoozeMinutesValue)
            putExtra(AlarmReceiver.EXTRA_SNOOZE_COUNT, snoozeCountValue)
            putExtra("webhooks_on_start", webhooksOnStart)
            putExtra("webhooks_on_stop", webhooksOnStop)
            putExtra("webhooks_on_snooze", webhooksOnSnooze)
        }
        startService(snoozeIntent)
        finish()
    }

    private fun showChallenge() {
        val challenges = if (isActionStop) {
            selectedChallengesStop.split(",").filter { it.isNotBlank() }
        } else {
            selectedChallengesSnooze.split(",").filter { it.isNotBlank() }
        }
        currentChallengeType = if (challenges.isEmpty()) "math" else challenges.random()

        findViewById<View>(R.id.layoutChallenge).visibility = View.VISIBLE
        val instruction = findViewById<TextView>(R.id.textChallengeInstruction)
        val question = findViewById<TextView>(R.id.textChallengeQuestion)
        val editInput = findViewById<TextInputEditText>(R.id.editChallengeInput)
        val inputLayout = findViewById<TextInputLayout>(R.id.layoutChallengeInput)
        val btnShowAgain = findViewById<Button>(R.id.btnShowChallengeAgain)

        editInput.setText("")
        inputLayout.error = null
        btnShowAgain.visibility = View.GONE

        // Reset focus/click listeners
        editInput.setOnFocusChangeListener(null)
        editInput.setOnClickListener(null)

        when (currentChallengeType) {
            "math" -> {
                val a = (10..50).random()
                val b = (10..50).random()
                expectedAnswer = (a + b).toString()
                instruction.text = ""
                question.text = getString(R.string.challenge_math_question, a, b)
                editInput.inputType = InputType.TYPE_CLASS_NUMBER
            }

            "typing" -> {
                val typingTexts = resources.getStringArray(R.array.challenge_typing_texts)
                expectedAnswer = typingTexts.random()
                instruction.text = getString(R.string.challenge_typing_instruction)
                question.text = expectedAnswer
                editInput.inputType =
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            }

            "memory" -> {
                val numbers = (1000..9999).random().toString()
                expectedAnswer = numbers
                instruction.text = getString(R.string.challenge_memory_instruction)
                question.text = numbers
                editInput.inputType = InputType.TYPE_CLASS_NUMBER

                val onFocusOrClick = View.OnFocusChangeListener { _, hasFocus ->
                    if (hasFocus && currentChallengeType == "memory") {
                        question.text = "****"
                        btnShowAgain.visibility = View.VISIBLE
                    }
                }
                editInput.onFocusChangeListener = onFocusOrClick
                editInput.setOnClickListener {
                    if (currentChallengeType == "memory") {
                        question.text = "****"
                        btnShowAgain.visibility = View.VISIBLE
                        // Ensure keyboard shows if it didn't on tap
                        editInput.requestFocus()
                        WindowCompat.getInsetsController(window, editInput)
                            .show(WindowInsetsCompat.Type.ime())
                    }
                }
            }

            else -> {
                val a = (1..10).random()
                val b = (1..10).random()
                expectedAnswer = (a + b).toString()
                instruction.text = ""
                question.text = getString(R.string.challenge_math_question, a, b)
                editInput.inputType = InputType.TYPE_CLASS_NUMBER
            }
        }

        if (currentChallengeType != "memory") {
            editInput.requestFocus()
            WindowCompat.getInsetsController(window, editInput).show(WindowInsetsCompat.Type.ime())
        } else {
            editInput.clearFocus()
        }
    }

    private fun checkChallenge() {
        val editInput = findViewById<TextInputEditText>(R.id.editChallengeInput)
        val inputLayout = findViewById<TextInputLayout>(R.id.layoutChallengeInput)
        val userAnswer = editInput.text.toString().trim()

        if (userAnswer.equals(expectedAnswer, ignoreCase = true)) {
            if (isActionStop) performStop() else performSnooze()
        } else {
            inputLayout.error = getString(R.string.challenge_wrong_answer)
            editInput.setText("")
        }
    }

    private fun applyButtonSizes(
        snoozeEnabled: Boolean,
        stopSize: Int,
        snoozeSize: Int,
        stopAtTop: Boolean
    ) {
        val root = findViewById<ConstraintLayout>(R.id.rootWakeScreen)
        val set = ConstraintSet()
        set.clone(root)

        val heightPercents = floatArrayOf(0.12f, 0.25f, 0.45f, 0.7f, 1.0f)
        val stopP = heightPercents.getOrElse(stopSize) { heightPercents[0] }

        // Always fill width
        set.constrainPercentWidth(R.id.btnStop, 1.0f)

        if (snoozeEnabled) {
            val (topBtnId, bottomBtnId) = if (stopAtTop) {
                Pair(R.id.btnStop, R.id.btnSnooze)
            } else {
                Pair(R.id.btnSnooze, R.id.btnStop)
            }

            // Always center info text
            set.connect(
                R.id.layoutAlarmInfo,
                ConstraintSet.TOP,
                ConstraintSet.PARENT_ID,
                ConstraintSet.TOP
            )
            set.connect(
                R.id.layoutAlarmInfo,
                ConstraintSet.BOTTOM,
                ConstraintSet.PARENT_ID,
                ConstraintSet.BOTTOM
            )

            // Top button: Centered between Parent Top and Info Top
            set.connect(topBtnId, ConstraintSet.TOP, ConstraintSet.PARENT_ID, ConstraintSet.TOP)
            set.connect(topBtnId, ConstraintSet.BOTTOM, R.id.layoutAlarmInfo, ConstraintSet.TOP)

            // Bottom button: Centered between Info Bottom and Parent Bottom
            set.connect(bottomBtnId, ConstraintSet.TOP, R.id.layoutAlarmInfo, ConstraintSet.BOTTOM)
            set.connect(
                bottomBtnId,
                ConstraintSet.BOTTOM,
                ConstraintSet.PARENT_ID,
                ConstraintSet.BOTTOM
            )

            // Button heights
            set.constrainPercentHeight(R.id.btnStop, stopP * 0.42f)
            val snoozeP = heightPercents.getOrElse(snoozeSize) { heightPercents[0] }
            set.constrainPercentWidth(R.id.btnSnooze, 1.0f)
            set.constrainPercentHeight(R.id.btnSnooze, snoozeP * 0.42f)

            set.constrainWidth(R.id.btnSnooze, ConstraintSet.MATCH_CONSTRAINT)
            set.constrainHeight(R.id.btnSnooze, ConstraintSet.MATCH_CONSTRAINT)
        } else {
            // One button centered on screen, info text pushed to top or bottom to avoid overlap?
            // No, user said info text "in the middle".
            // We'll use a packed vertical chain to put them together at the center.
            set.createVerticalChain(
                ConstraintSet.PARENT_ID, ConstraintSet.TOP,
                ConstraintSet.PARENT_ID, ConstraintSet.BOTTOM,
                intArrayOf(R.id.layoutAlarmInfo, R.id.btnStop), // Info then Button
                null,
                ConstraintSet.CHAIN_PACKED
            )
            set.setVerticalBias(R.id.layoutAlarmInfo, 0.5f)
            set.setMargin(R.id.btnStop, ConstraintSet.TOP, 32) // Gap between text and button

            set.constrainPercentHeight(R.id.btnStop, stopP * 0.75f)
        }

        set.constrainWidth(R.id.btnStop, ConstraintSet.MATCH_CONSTRAINT)
        set.constrainHeight(R.id.btnStop, ConstraintSet.MATCH_CONSTRAINT)

        set.applyTo(root)
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(stopReceiver)
        AppLogger.i(TAG, "WakeScreenActivity destroyed for alarm $alarmId ($alarmName)")
    }

    companion object {
        private const val TAG = "WakeScreenActivity"
    }
}
