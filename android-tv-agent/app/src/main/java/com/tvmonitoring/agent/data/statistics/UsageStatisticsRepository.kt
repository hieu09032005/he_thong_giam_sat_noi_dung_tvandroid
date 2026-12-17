package com.tvmonitoring.agent.data.statistics

import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

internal data class AppUsageTotal(val packageName: String, val durationMillis: Long, val launches: Long)
internal data class UsageSummary(val apps: List<AppUsageTotal>, val updatedAt: Long?) {
    val durationMillis: Long = apps.sumOf { it.durationMillis }
    val launches: Long = apps.sumOf { it.launches }
    val mostUsed: AppUsageTotal? = apps.firstOrNull()?.takeIf { it.durationMillis > 0 }
}
internal sealed interface UsageStatisticsState {
    data object Loading : UsageStatisticsState
    data object Error : UsageStatisticsState
    data class Ready(val today: UsageSummary, val week: UsageSummary) : UsageStatisticsState
}

@OptIn(ExperimentalCoroutinesApi::class)
internal class UsageStatisticsRepository(
    daoFactory: () -> UsageStatisticsDao,
    scope: CoroutineScope,
    private val today: () -> LocalDate = { LocalDate.now(ZoneId.systemDefault()) },
) {
    private val dao by lazy(daoFactory)
    private data class Request(val day: LocalDate, val revision: Long = 0)
    private val requests = MutableStateFlow(Request(today()))
    private val mutableIncomplete = MutableStateFlow(false)
    val incomplete = mutableIncomplete.asStateFlow()
    val state = requests.flatMapLatest { request ->
        val day = request.day
        flow<UsageStatisticsState> {
            emitAll(dao.observe(day.minusDays(6).toString(), day.toString()).map { rows ->
                UsageStatisticsState.Ready(summarize(rows, day, day), summarize(rows, day.minusDays(6), day))
            })
        }.catch { emit(UsageStatisticsState.Error) }
    }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), UsageStatisticsState.Loading)

    fun refresh() = requests.update { Request(today(), it.revision + 1) }
    fun updateDay() = requests.update { it.copy(day = today()) }
    fun markIncomplete() { mutableIncomplete.value = true }

    suspend fun record(batch: UsageBatch) = withContext(Dispatchers.IO) { dao.apply(batch) }

    suspend fun read(from: LocalDate, through: LocalDate): UsageSummary {
        require(!through.isBefore(from))
        return withContext(Dispatchers.IO) {
            summarize(dao.read(from.toString(), through.toString()), from, through)
        }
    }

    suspend fun readRows(from: LocalDate, through: LocalDate): List<DailyAppUsage> = withContext(Dispatchers.IO) {
        require(!through.isBefore(from))
        dao.read(from.toString(), through.toString())
    }

    suspend fun readAllRows(): List<DailyAppUsage> = withContext(Dispatchers.IO) { dao.readAll() }
}

internal fun summarize(rows: List<DailyAppUsage>, from: LocalDate, through: LocalDate): UsageSummary {
    val fromKey = from.toString()
    val throughKey = through.toString()
    val range = rows.filter { it.usageDate in fromKey..throughKey }
    val apps = range.groupBy { it.packageName }.map { (packageName, days) ->
        AppUsageTotal(packageName, days.sumOf { it.totalForegroundMillis }, days.sumOf { it.launchCount })
    }.sortedWith(compareByDescending(AppUsageTotal::durationMillis).thenBy(AppUsageTotal::packageName))
    return UsageSummary(apps, range.maxOfOrNull { it.updatedAt })
}
