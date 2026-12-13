package com.hoonsor.alarm.domain

import com.hoonsor.alarm.data.AlarmEntity
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 行事曆上的一次事件（CalendarContract.Instances 的一列）。
 * 純資料，讀取在 calendar/CalendarSource，篩選、提前時間與同步判斷在 [CalendarImport]（JVM 單元測試覆蓋）。
 * originalId／originalInstanceTime：重複事件「只改這一次」時，系統會另建一個例外事件，用這兩欄指回原本那一次。
 */
data class CalEvent(
    val eventId: Long,
    val begin: Long,
    val end: Long,
    val title: String,
    val calendarId: Long,
    val calendarName: String = "",
    val calendarColor: Int = 0,
    val allDay: Boolean = false,
    val canceled: Boolean = false,
    val accountType: String? = null,
    val originalId: Long? = null,
    val originalInstanceTime: Long? = null,
    val recurring: Boolean = false,
)

/** 手機上的一個行事曆（Google 帳號同步下來的、本機的…） */
data class CalendarInfo(val id: Long, val name: String, val account: String, val color: Int, val accountType: String? = null)

object CalendarImport {
    /** 提前時間快選（分鐘）；0＝開始時響 */
    val LEAD_PRESETS = listOf(0, 5, 10, 15, 30, 60, 120)
    const val DEFAULT_LEAD = 15
    /** 自訂提前時間上限：2 天 */
    const val MAX_LEAD_MIN = 2 * 24 * 60
    const val MAX_TITLE = 60

    fun leadLabel(min: Int): String = when {
        min <= 0 -> "開始時"
        min < 60 -> "$min 分鐘前"
        min % 60 == 0 -> "${min / 60} 小時前"
        else -> "${min / 60} 小時 ${min % 60} 分前"
    }

    /**
     * Google Tasks 之類的「工作」清單。Google 工作本身不會出現在 CalendarContract，
     * 但有些廠牌或同步工具會把工作做成一個行事曆，名稱或帳號類型看得出來。
     */
    fun isTaskCalendar(name: String, accountType: String?): Boolean {
        val n = name.trim().lowercase()
        if (accountType?.lowercase()?.contains("task") == true) return true
        return n in TASK_NAMES || n.endsWith(" tasks") || n.startsWith("tasks ")
    }

    private val TASK_NAMES = setOf("tasks", "google tasks", "my tasks", "工作", "google 工作", "我的工作", "待辦", "待辦事項", "我的待辦事項", "to-do", "todo")

    /** 可以設提醒的事件：有時間（排除整日事件）、沒被取消、不是工作清單、行事曆沒被隱藏；依開始時間排序 */
    fun eligible(events: List<CalEvent>, hiddenCalendars: Set<Long> = emptySet()): List<CalEvent> =
        events.filter { !it.allDay && !it.canceled && it.calendarId !in hiddenCalendars && !isTaskCalendar(it.calendarName, it.accountType) }
            .distinctBy { key(it.eventId, it.begin) }
            .sortedWith(compareBy({ it.begin }, { it.title }))

    fun key(eventId: Long, begin: Long) = "$eventId@$begin"

    fun ringAt(begin: Long, leadMin: Int): Long = begin - leadMin.coerceIn(0, MAX_LEAD_MIN) * 60_000L

    /** 鬧鐘的提醒文字：事件標題＋開始時間，例如「校務會議 · 14:00 開始」 */
    fun memo(title: String?, begin: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val z = Instant.ofEpochMilli(begin).atZone(zone)
        val t = title?.trim()?.ifBlank { null }?.take(MAX_TITLE) ?: "（無標題）"
        return "$t · ${Fmt.hm(z.hour, z.minute)} 開始"
    }

    data class AlarmTime(val hour: Int, val minute: Int, val notBefore: Long)

    /** 響鈴時刻 → 鬧鐘欄位：時、分與那一天的 00:00（存在 notBefore，和「指定日期的一次性鬧鐘」相同） */
    fun alarmTime(ringAt: Long, zone: ZoneId = ZoneId.systemDefault()): AlarmTime {
        val z = Instant.ofEpochMilli(ringAt).atZone(zone)
        val dayStart = z.toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
        return AlarmTime(z.hour, z.minute, dayStart)
    }

    /** 鬧鐘現在設定的響鈴時刻（行事曆提醒才有意義） */
    fun currentRingAt(a: AlarmEntity, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val nb = a.notBefore ?: return null
        val day = Instant.ofEpochMilli(nb).atZone(zone).toLocalDate()
        return ZonedDateTime.of(day, java.time.LocalTime.of(a.hour, a.minute), zone).toInstant().toEpochMilli()
    }

    /** 為選取的事件建立一次性提醒鬧鐘；響鈴時間 ≤ now 的不建立（回傳 null） */
    fun newAlarm(ev: CalEvent, leadMin: Int, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): AlarmEntity? {
        val lead = leadMin.coerceIn(0, MAX_LEAD_MIN)
        val ring = ringAt(ev.begin, lead)
        if (ring <= nowMs) return null
        val t = alarmTime(ring, zone)
        return AlarmEntity(
            hour = t.hour, minute = t.minute, daysMask = 0, notBefore = t.notBefore,
            memo = memo(ev.title, ev.begin, zone), autoDelete = true,
            calEventId = ev.eventId, calBegin = ev.begin, calLeadMin = lead, calTitle = ev.title.take(MAX_TITLE),
        )
    }

    /** 改提前時間：重新算響鈴時刻；回傳 null＝新的響鈴時間已經過了 */
    fun withLead(a: AlarmEntity, leadMin: Int, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): AlarmEntity? {
        val begin = a.calBegin ?: return null
        val lead = leadMin.coerceIn(0, MAX_LEAD_MIN)
        val ring = ringAt(begin, lead)
        if (ring <= nowMs) return null
        val t = alarmTime(ring, zone)
        return a.copy(hour = t.hour, minute = t.minute, notBefore = t.notBefore, calLeadMin = lead, snoozeUntil = null, enabled = true)
    }

    // ---------- 同步（事件改時間、改標題、被刪除） ----------

    /**
     * 在行事曆目前的事件裡找出鬧鐘對應的那一次；找不到（被刪除、被取消）回傳 null。
     * 順序：①重複事件「只改這一次」產生的例外事件 ②同一個事件、同一個開始時間 ③同一個事件在同一天只有一次（改了時間）
     * ④不重複的事件只有一次（改到別天）。
     */
    fun resolve(eventId: Long, begin: Long, instances: List<CalEvent>, zone: ZoneId = ZoneId.systemDefault()): CalEvent? {
        val exception = instances.firstOrNull { it.originalId == eventId && it.originalInstanceTime == begin }
        if (exception != null) return exception.takeIf { !it.canceled }
        val own = instances.filter { it.eventId == eventId && !it.canceled }
        own.firstOrNull { it.begin == begin }?.let { return it }
        val day = Instant.ofEpochMilli(begin).atZone(zone).toLocalDate()
        own.filter { Instant.ofEpochMilli(it.begin).atZone(zone).toLocalDate() == day }.singleOrNull()?.let { return it }
        return own.singleOrNull()?.takeIf { !it.recurring }
    }

    /**
     * 把鬧鐘對齊到事件目前的時間與標題（提前分鐘不變）。
     * 提醒文字只有在沒被手動改過（等於依舊標題、舊時間產生的文字）時才跟著改。
     * 之前標成「事件不見」的，事件又出現時恢復開啟。
     */
    fun follow(a: AlarmEntity, ev: CalEvent, zone: ZoneId = ZoneId.systemDefault()): AlarmEntity {
        val lead = a.calLeadMin ?: 0
        val t = alarmTime(ringAt(ev.begin, lead), zone)
        val oldMemo = memo(a.calTitle, a.calBegin ?: ev.begin, zone)
        val newMemo = if (a.memo == oldMemo) memo(ev.title, ev.begin, zone) else a.memo
        val moved = ev.begin != a.calBegin
        return a.copy(
            hour = t.hour, minute = t.minute, notBefore = t.notBefore,
            memo = newMemo, calEventId = ev.eventId, calBegin = ev.begin, calTitle = ev.title.take(MAX_TITLE),
            calMissing = false, enabled = if (a.calMissing) true else a.enabled,
            snoozeUntil = if (moved) null else a.snoozeUntil,
        )
    }

    /** 事件不見了：停用並標示（不直接刪，避免同步暫時讀不到時誤刪） */
    fun markMissing(a: AlarmEntity): AlarmEntity = if (a.calMissing) a else a.copy(calMissing = true, enabled = false, snoozeUntil = null)

    /** 只同步還沒過期的提醒：事件開始時間在一天以內或之後 */
    fun needsSync(a: AlarmEntity, nowMs: Long): Boolean =
        a.calEventId != null && a.calBegin != null && a.daysMask == 0 && a.calBegin >= nowMs - 24 * 3600_000L

    /** 一次同步的結果文字（寫進 Log，不含標題） */
    fun describeChange(before: AlarmEntity, after: AlarmEntity): String? = when {
        before == after -> null
        after.calMissing && !before.calMissing -> "事件不見，停用鬧鐘#${before.id}（事件 ${before.calEventId}）"
        before.calMissing && !after.calMissing -> "事件又出現，恢復鬧鐘#${before.id} ${Fmt.hm(after.hour, after.minute)}"
        before.calBegin != after.calBegin ->
            "事件改時間，鬧鐘#${before.id} ${Fmt.hm(before.hour, before.minute)} → ${Fmt.dateTime(currentRingAt(after) ?: 0)}" +
                if (before.calEventId != after.calEventId) "（改成例外事件 ${after.calEventId}）" else ""
        else -> "事件標題變更，更新鬧鐘#${before.id} 的提醒文字"
    }
}
