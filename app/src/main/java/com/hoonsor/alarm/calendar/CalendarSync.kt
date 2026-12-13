package com.hoonsor.alarm.calendar

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.provider.CalendarContract
import com.hoonsor.alarm.Graph
import com.hoonsor.alarm.domain.CalendarImport
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tw.hoonsor.log.HLog

/**
 * 行事曆提醒的同步：事件改時間就跟著改鬧鐘、改標題就改提醒文字、被刪除就停用並標示（不直接刪）。
 * 觸發時機：開啟 App、每天一次（JobScheduler 週期工作）、行事曆有變更時（JobScheduler 內容觸發，
 * App 沒在執行也會被叫起來；不用常駐的 ContentObserver）。全程只讀本機行事曆。
 */
object CalendarSync {
    private const val TAG = "CalendarSync"
    private const val JOB_CHANGED = 72_001
    private const val JOB_DAILY = 72_002
    private val mutex = Mutex()

    /** 結果：checked＝檢查幾個提醒、changed＝改了幾個；error 不為 null 表示這次沒同步 */
    data class Result(val checked: Int, val changed: Int, val error: String? = null)

    suspend fun sync(context: Context, reason: String): Result = mutex.withLock {
        val now = System.currentTimeMillis()
        val linked = Graph.db.alarmDao().getCalendarLinked().filter { CalendarImport.needsSync(it, now) }
        if (linked.isEmpty()) return Result(0, 0)
        if (!CalendarSource.hasPermission(context)) {
            HLog.w(TAG, "同步略過（$reason）：沒有讀取行事曆權限，${linked.size} 個行事曆提醒不會跟著事件改")
            return Result(linked.size, 0, "沒有讀取行事曆權限")
        }
        val events = try {
            // 往前一天（今天稍早的事件）、往後一年多（改到很久以後的也找得到）
            CalendarSource.instances(context, now - 2 * DAY, now + 400 * DAY, linked.mapNotNull { it.calEventId })
        } catch (e: Exception) {
            HLog.e(TAG, "同步失敗（$reason）：讀不到行事曆，這次不改任何鬧鐘", e)
            return Result(linked.size, 0, "讀不到行事曆")
        }
        val changed = linked.mapNotNull { a ->
            val ev = CalendarImport.resolve(a.calEventId!!, a.calBegin!!, events)
            val after = if (ev == null) CalendarImport.markMissing(a) else CalendarImport.follow(a, ev)
            CalendarImport.describeChange(a, after)?.let { HLog.i(TAG, "$it（$reason）"); after }
        }
        Graph.repo.saveCalendarAlarms(changed, "行事曆同步")
        Graph.settings.calLastSyncAt = now
        if (changed.isEmpty()) HLog.d(TAG, "同步（$reason）：${linked.size} 個行事曆提醒都沒變")
        Result(linked.size, changed.size)
    }

    /** 背景同步（開 App 時用），不阻塞畫面 */
    fun syncAsync(context: Context, reason: String): Job = Graph.appScope.launch {
        runCatching { sync(context.applicationContext, reason) }.onFailure { HLog.e(TAG, "同步例外（$reason）", it) }
    }

    /**
     * 排好兩個背景工作：行事曆變更時（內容觸發，每次執行完要重排）、每天一次。
     * 沒有權限時取消。內容觸發的工作不能設成開機保留，所以 App 每次啟動（開機後鬧鐘重排也會啟動 App）都呼叫一次。
     */
    fun ensureScheduled(context: Context) {
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        if (!CalendarSource.hasPermission(context)) {
            js.cancel(JOB_CHANGED); js.cancel(JOB_DAILY)
            return
        }
        val component = ComponentName(context, CalendarSyncJobService::class.java)
        if (js.getPendingJob(JOB_CHANGED) == null) scheduleChanged(js, component)
        if (js.getPendingJob(JOB_DAILY) == null) {
            runCatching {
                js.schedule(
                    JobInfo.Builder(JOB_DAILY, component)
                        .setPeriodic(24 * 3600_000L, 6 * 3600_000L)
                        .setPersisted(true)
                        .build(),
                )
            }.onFailure { HLog.e(TAG, "每日同步排程失敗", it) }
        }
    }

    internal fun scheduleChanged(js: JobScheduler, component: ComponentName) {
        runCatching {
            js.schedule(
                JobInfo.Builder(JOB_CHANGED, component)
                    .addTriggerContentUri(JobInfo.TriggerContentUri(CalendarContract.CONTENT_URI, JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                    .setTriggerContentUpdateDelay(5_000)
                    .setTriggerContentMaxDelay(60_000)
                    .build(),
            )
        }.onFailure { HLog.e(TAG, "行事曆變更監聽排程失敗", it) }
    }

    internal fun isChangedJob(id: Int) = id == JOB_CHANGED

    private const val DAY = 24 * 3600_000L
}

/** JobScheduler 叫起來執行同步；內容觸發的工作執行完要重新排，才會繼續監聽下一次變更 */
class CalendarSyncJobService : JobService() {
    private var job: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val changed = CalendarSync.isChangedJob(params.jobId)
        job = Graph.appScope.launch {
            try {
                CalendarSync.sync(applicationContext, if (changed) "行事曆變更" else "每日檢查")
            } catch (e: Exception) {
                HLog.e("CalendarSync", "背景同步失敗", e)
            } finally {
                jobFinished(params, false)
                // 先結束這一次再重排同一個 id，避免把還在跑的自己取消
                if (changed) {
                    getSystemService(JobScheduler::class.java)?.let {
                        CalendarSync.scheduleChanged(it, ComponentName(applicationContext, CalendarSyncJobService::class.java))
                    }
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        job?.cancel()
        return true
    }
}
