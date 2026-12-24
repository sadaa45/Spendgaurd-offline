package com.spendguard.app

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.*
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class MainActivity : Activity() {

    private lateinit var gaugeView: SpeedGaugeView
    private lateinit var remainingRing: RingView
    private lateinit var reservedRing: RingView
    private lateinit var historyText: TextView
    private lateinit var state: BudgetState

    private val prefs by lazy { getSharedPreferences("spendguard_store", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        state = BudgetState.fromJson(prefs.getString("state_json", null))

        val root = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0D1117"))
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 40, 36, 60)
        }
        root.addView(col)

        val title = TextView(this).apply {
            text = "SpendGuard"
            textSize = 24f
            setTextColor(Color.WHITE)
        }
        col.addView(title)

        gaugeView = SpeedGaugeView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(230)
            )
        }
        col.addView(gaugeView)

        val ringsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 24)
        }
        remainingRing = RingView(this, "Remaining", Color.parseColor("#2EA043")).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(150), 1f)
        }
        reservedRing = RingView(this, "Reserved Bills", Color.parseColor("#D29922")).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(150), 1f)
        }
        ringsRow.addView(remainingRing)
        ringsRow.addView(reservedRing)
        col.addView(ringsRow)

        val amountInput = EditText(this).apply {
            hint = "Amount (e.g. 1200)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }
        val purposeInput = EditText(this).apply {
            hint = "Purpose (e.g. Internet bill, Lunch)"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }
        val reserveCheckbox = CheckBox(this).apply {
            text = "Reserve for end-of-month bill"
            setTextColor(Color.LTGRAY)
        }
        val saveBtn = Button(this).apply {
            text = "Save Entry"
        }
        val budgetBtn = Button(this).apply {
            text = "Set Monthly Budget (${state.monthlyBudget.toInt()})"
        }

        col.addView(amountInput)
        col.addView(purposeInput)
        col.addView(reserveCheckbox)
        col.addView(saveBtn)
        col.addView(budgetBtn)

        historyText = TextView(this).apply {
            setTextColor(Color.parseColor("#C9D1D9"))
            textSize = 13f
            setPadding(0, 24, 0, 0)
        }
        col.addView(historyText)

        saveBtn.setOnClickListener {
            val amt = amountInput.text.toString().toDoubleOrNull()
            val purpose = purposeInput.text.toString().trim().ifEmpty { "Entry" }
            if (amt == null || amt <= 0.0) {
                Toast.makeText(this, "Enter a valid amount", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val updated = state.entries.toMutableList().apply {
                add(0, Entry(System.currentTimeMillis(), amt, purpose, reserveCheckbox.isChecked, System.currentTimeMillis()))
            }
            state = state.copy(entries = updated)
            persistAndAnimate()
            amountInput.text.clear()
            purposeInput.text.clear()
            reserveCheckbox.isChecked = false
        }

        budgetBtn.setOnClickListener {
            val input = EditText(this).apply {
                inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                setText(state.monthlyBudget.toInt().toString())
            }
            android.app.AlertDialog.Builder(this)
                .setTitle("Monthly Budget")
                .setView(input)
                .setPositiveButton("Save") { _, _ ->
                    val b = input.text.toString().toDoubleOrNull()
                    if (b != null && b > 0.0) {
                        state = state.copy(monthlyBudget = b)
                        budgetBtn.text = "Set Monthly Budget (${state.monthlyBudget.toInt()})"
                        persistAndAnimate()
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        setContentView(root)
        persistAndAnimate()
    }

    private fun persistAndAnimate() {
        prefs.edit().putString("state_json", state.toJson()).apply()

        val usedRatio = state.totalCommittedRatio.coerceIn(0f, 1f)
        val remainingRatio = if (state.monthlyBudget <= 0.0) 0f
        else (state.remainingBudget / state.monthlyBudget).toFloat().coerceIn(0f, 1f)
        val reservedRatio = if (state.monthlyBudget <= 0.0) 0f
        else (state.reservedBills / state.monthlyBudget).toFloat().coerceIn(0f, 1f)

        gaugeView.animateTo(usedRatio, "${(usedRatio * 100).toInt()}% used")
        remainingRing.animateTo(remainingRatio, "${state.remainingBudget.toInt()}")
        reservedRing.animateTo(reservedRatio, "${state.reservedBills.toInt()}")

        val fmt = SimpleDateFormat("dd MMM HH:mm", Locale.getDefault())
        historyText.text = if (state.entries.isEmpty()) {
            "No entries yet."
        } else {
            state.entries.take(25).joinToString("\n") { e ->
                val tag = if (e.isReservedBill) "[BILL]" else "[SPENT]"
                "${fmt.format(Date(e.timestampMs))}  $tag  ${e.purpose}: ${e.amount.toInt()}"
            }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}

class SpeedGaugeView(context: Context) : View(context) {
    private var progress = 0f
    private var label = "0% used"

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 34f
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#21262D")
    }
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 34f
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#58A6FF")
    }
    private val needlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 8f
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#FF7B72")
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 44f
        textAlign = Paint.Align.CENTER
    }

    fun animateTo(target: Float, text: String) {
        label = text
        ValueAnimator.ofFloat(progress, target).apply {
            duration = 900
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val pad = 48f
        val diameter = min(width - pad * 2, (height - pad) * 2)
        val left = (width - diameter) / 2f
        val top = pad
        val rect = RectF(left, top, left + diameter, top + diameter)

        canvas.drawArc(rect, 180f, 180f, false, trackPaint)
        canvas.drawArc(rect, 180f, 180f * progress, false, activePaint)

        val cx = width / 2f
        val cy = top + diameter / 2f
        val angleRad = Math.toRadians((180.0 + 180.0 * progress))
        val radius = diameter / 2f - 28f
        val nx = cx + (radius * cos(angleRad)).toFloat()
        val ny = cy + (radius * sin(angleRad)).toFloat()

        canvas.drawLine(cx, cy, nx, ny, needlePaint)
        canvas.drawCircle(cx, cy, 16f, needlePaint)
        canvas.drawText(label, cx, cy - 28f, textPaint)
    }
}

class RingView(
    context: Context,
    private val title: String,
    colorHex: Int
) : View(context) {
    private var fraction = 0f
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 22f
        color = Color.parseColor("#21262D")
    }
    private val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 22f
        strokeCap = Paint.Cap.ROUND
        color = colorHex
    }
    private val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 34f
        textAlign = Paint.Align.CENTER
    }
    private val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.GRAY
        textSize = 28f
        textAlign = Paint.Align.CENTER
    }
    private var valueText = "0"

    fun animateTo(target: Float, text: String) {
        valueText = text
        ValueAnimator.ofFloat(fraction, target).apply {
            duration = 800
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                fraction = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height) - 44f
        val left = (width - size) / 2f
        val top = (height - size) / 2f - 10f
        val rect = RectF(left, top, left + size, top + size)

        canvas.drawArc(rect, 0f, 360f, false, bgPaint)
        canvas.drawArc(rect, -90f, 360f * fraction, false, fgPaint)

        val cx = width / 2f
        val cy = top + size / 2f
        canvas.drawText(valueText, cx, cy + 10f, valPaint)
        canvas.drawText(title, cx, height - 8f, lblPaint)
    }
}
