package com.localbudget.data

import java.time.LocalDate

/** A recurring item together with a date on which it will be booked. */
data class DueBill(val item: Recurring, val date: LocalDate)

/**
 * How much of the monthly budget is really still free: money for bills that are due before the
 * end of the period is set aside, so "left to spend" doesn't shrink by surprise when they are booked.
 */
data class BudgetStatus(val budget: Long, val spent: Long, val billsDue: Long, val daysLeft: Int) {
    val left: Long get() = budget - spent - billsDue
    val perDay: Long get() = if (left > 0 && daysLeft > 0) left / daysLeft else 0L
    val spentFraction: Float get() = if (budget > 0) spent.toFloat() / budget else 0f
    val billsFraction: Float get() = if (budget > 0) billsDue.toFloat() / budget else 0f
}

/** A repeated entry that can be filled in with one tap. */
data class QuickFill(val amount: Long, val note: String, val category: Category)

/** A note used before, with the category it was last used for. */
data class NoteSuggestion(val note: String, val categoryId: Long?)

object Projection {
    /** Before this many days the daily average says too little to project from. */
    const val MIN_DAYS = 5

    /**
     * Expected spending for the whole period. Bills count once; only day-to-day spending is
     * extrapolated (otherwise the rent on the 1st would be multiplied by the days of the month).
     */
    fun total(billsBooked: Long, billsDue: Long, everyday: Long, daysElapsed: Int, totalDays: Int): Long =
        billsBooked + billsDue + if (daysElapsed > 0) everyday * totalDays / daysElapsed else 0L
}
