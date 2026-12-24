package com.spendguard.app

import org.json.JSONArray
import org.json.JSONObject

data class Entry(
    val id: Long,
    val amount: Double,
    val purpose: String,
    val isReservedBill: Boolean,
    val timestampMs: Long
)

data class BudgetState(
    val monthlyBudget: Double = 50000.0,
    val entries: List<Entry> = emptyList()
) {
    val spentNow: Double get() = entries.filter { !it.isReservedBill }.sumOf { it.amount }
    val reservedBills: Double get() = entries.filter { it.isReservedBill }.sumOf { it.amount }
    val remainingBudget: Double get() = (monthlyBudget - spentNow - reservedBills).coerceAtLeast(0.0)
    val totalCommittedRatio: Float get() =
        if (monthlyBudget <= 0.0) 0f else ((spentNow + reservedBills) / monthlyBudget).toFloat().coerceIn(0f, 1.2f)

    fun toJson(): String {
        val root = JSONObject()
        root.put("monthlyBudget", monthlyBudget)
        val arr = JSONArray()
        for (e in entries) {
            arr.put(JSONObject().apply {
                put("id", e.id)
                put("amount", e.amount)
                put("purpose", e.purpose)
                put("isReservedBill", e.isReservedBill)
                put("timestampMs", e.timestampMs)
            })
        }
        root.put("entries", arr)
        return root.toString()
    }

    companion object {
        fun fromJson(raw: String?): BudgetState {
            if (raw.isNullOrBlank()) return BudgetState()
            val root = JSONObject(raw)
            val budget = root.optDouble("monthlyBudget", 50000.0)
            val arr = root.optJSONArray("entries") ?: JSONArray()
            val list = mutableListOf<Entry>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    Entry(
                        id = o.getLong("id"),
                        amount = o.getDouble("amount"),
                        purpose = o.getString("purpose"),
                        isReservedBill = o.optBoolean("isReservedBill", false),
                        timestampMs = o.getLong("timestampMs")
                    )
                )
            }
            return BudgetState(budget, list)
        }
    }
}
