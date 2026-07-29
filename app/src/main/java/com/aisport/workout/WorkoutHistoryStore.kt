package com.aisport.workout

import android.content.Context
import java.util.Calendar

data class WorkoutRecord(
    val timestampMs: Long,
    val sportType: String,
    val repetitions: Int,
    val durationMs: Long,
    val calories: Float
)

data class WorkoutHistoryState(
    val monthlyGoal: Int = 12,
    val monthlyCompleted: Int = 0,
    val activeDaysThisMonth: Int = 0,
    val currentStreakDays: Int = 0,
    val todayCompleted: Int = 0,
    val todayRepetitions: Int = 0,
    val weekDays: List<WorkoutDay> = emptyList(),
    val recentRecords: List<WorkoutRecord> = emptyList()
)

data class WorkoutDay(
    val label: String,
    val dayOfMonth: Int,
    val completed: Boolean
)

/** Small local-only workout journal. It keeps the product useful without an account or cloud backend. */
class WorkoutHistoryStore(context: Context) {
    private val preferences = context.getSharedPreferences("workout_history", Context.MODE_PRIVATE)

    fun load(): WorkoutHistoryState {
        val records = readRecords()
        val now = Calendar.getInstance()
        val monthly = records.filter { sameMonth(it.timestampMs, now) }
        val todayKey = dayKey(now.timeInMillis)
        return WorkoutHistoryState(
            monthlyGoal = preferences.getInt(KEY_MONTHLY_GOAL, 12).coerceIn(1, 31),
            monthlyCompleted = monthly.size,
            activeDaysThisMonth = monthly.map { dayKey(it.timestampMs) }.toSet().size,
            currentStreakDays = calculateStreak(records, now),
            todayCompleted = records.count { dayKey(it.timestampMs) == todayKey },
            todayRepetitions = records.filter { dayKey(it.timestampMs) == todayKey }.sumOf { it.repetitions },
            weekDays = buildWeekDays(records, now),
            recentRecords = records.take(5)
        )
    }

    fun setMonthlyGoal(goal: Int): WorkoutHistoryState {
        preferences.edit().putInt(KEY_MONTHLY_GOAL, goal.coerceIn(1, 31)).apply()
        return load()
    }

    fun add(record: WorkoutRecord): WorkoutHistoryState {
        val records = (listOf(record) + readRecords()).take(MAX_RECORDS)
        val payload = records.joinToString(";") {
            listOf(it.timestampMs, it.sportType, it.repetitions, it.durationMs, it.calories).joinToString("|")
        }
        preferences.edit().putString(KEY_RECORDS, payload).apply()
        return load()
    }

    private fun readRecords(): List<WorkoutRecord> = preferences
        .getString(KEY_RECORDS, "")
        .orEmpty()
        .split(';')
        .mapNotNull { encoded ->
            val values = encoded.split('|')
            if (values.size != 5) return@mapNotNull null
            val timestamp = values[0].toLongOrNull() ?: return@mapNotNull null
            val reps = values[2].toIntOrNull() ?: return@mapNotNull null
            val duration = values[3].toLongOrNull() ?: return@mapNotNull null
            val calories = values[4].toFloatOrNull() ?: return@mapNotNull null
            WorkoutRecord(timestamp, values[1], reps, duration, calories)
        }
        .sortedByDescending { it.timestampMs }

    private fun sameMonth(timestampMs: Long, now: Calendar): Boolean {
        val date = Calendar.getInstance().apply { timeInMillis = timestampMs }
        return date.get(Calendar.YEAR) == now.get(Calendar.YEAR) &&
            date.get(Calendar.MONTH) == now.get(Calendar.MONTH)
    }

    private fun calculateStreak(records: List<WorkoutRecord>, now: Calendar): Int {
        val activeDays = records.map { dayKey(it.timestampMs) }.toSet()
        val cursor = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (dayKey(cursor.timeInMillis) !in activeDays) cursor.add(Calendar.DAY_OF_YEAR, -1)

        var streak = 0
        while (dayKey(cursor.timeInMillis) in activeDays) {
            streak++
            cursor.add(Calendar.DAY_OF_YEAR, -1)
        }
        return streak
    }

    private fun buildWeekDays(records: List<WorkoutRecord>, now: Calendar): List<WorkoutDay> {
        val activeDays = records.map { dayKey(it.timestampMs) }.toSet()
        val labels = listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun")
        val monday = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            val offset = (get(Calendar.DAY_OF_WEEK) + 5) % 7
            add(Calendar.DAY_OF_YEAR, -offset)
        }
        return (0..6).map { index ->
            val day = (monday.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, index) }
            WorkoutDay(
                label = labels[index],
                dayOfMonth = day.get(Calendar.DAY_OF_MONTH),
                completed = dayKey(day.timeInMillis) in activeDays
            )
        }
    }

    private fun dayKey(timestampMs: Long): String {
        val date = Calendar.getInstance().apply { timeInMillis = timestampMs }
        return "%04d%02d%02d".format(
            date.get(Calendar.YEAR),
            date.get(Calendar.MONTH) + 1,
            date.get(Calendar.DAY_OF_MONTH)
        )
    }

    private companion object {
        const val KEY_MONTHLY_GOAL = "monthly_goal"
        const val KEY_RECORDS = "records"
        const val MAX_RECORDS = 60
    }
}
