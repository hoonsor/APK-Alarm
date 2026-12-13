package com.hoonsor.alarm.calendar

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.hoonsor.alarm.domain.CalEvent
import com.hoonsor.alarm.domain.CalendarInfo

/**
 * 讀手機上的行事曆（CalendarContract，Google 行事曆同步到手機的那份）。
 * 全程只在手機本機讀取，不連網、不用 Google API，也不寫入行事曆。
 */
object CalendarSource {

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** 手機上所有看得到的行事曆 */
    fun calendars(context: Context): List<CalendarInfo> {
        if (!hasPermission(context)) return emptyList()
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.CALENDAR_COLOR,
            CalendarContract.Calendars.ACCOUNT_TYPE,
        )
        return runCatching {
            context.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, projection, null, null, null)?.use { cur ->
                buildList {
                    while (cur.moveToNext()) {
                        add(
                            CalendarInfo(
                                id = cur.getLong(0),
                                name = cur.str(1) ?: "（未命名）",
                                account = cur.str(2) ?: "",
                                color = if (cur.isNull(3)) 0 else cur.getInt(3),
                                accountType = cur.str(4),
                            ),
                        )
                    }
                }
            }.orEmpty().sortedWith(compareBy({ it.account }, { it.name }))
        }.getOrDefault(emptyList())
    }

    /**
     * 期間內的每一次事件（重複事件會展開成每一次）。eventIds 不為 null 時只查這些事件，
     * 並一併查出「只改這一次」的例外事件（ORIGINAL_ID 指向它們）。
     * 沒有權限或讀取失敗時丟出例外（不回傳空清單），同步才不會把讀不到誤判成「事件被刪除」。
     */
    fun instances(context: Context, fromMs: Long, toMs: Long, eventIds: Collection<Long>? = null): List<CalEvent> {
        if (!hasPermission(context)) throw SecurityException("沒有讀取行事曆權限")
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, fromMs)
            ContentUris.appendId(it, toMs)
        }.build()
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.CALENDAR_ID,
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
            CalendarContract.Instances.DISPLAY_COLOR,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.STATUS,
            CalendarContract.Instances.ORIGINAL_ID,
            CalendarContract.Instances.ORIGINAL_INSTANCE_TIME,
            CalendarContract.Instances.RRULE,
            CalendarContract.Calendars.ACCOUNT_TYPE,
        )
        var selection: String? = null
        var args: Array<String>? = null
        if (eventIds != null) {
            if (eventIds.isEmpty()) return emptyList()
            val ids = eventIds.distinct()
            val marks = ids.joinToString(",") { "?" }
            selection = "${CalendarContract.Instances.EVENT_ID} IN ($marks) OR ${CalendarContract.Instances.ORIGINAL_ID} IN ($marks)"
            args = (ids + ids).map { it.toString() }.toTypedArray()
        }
        return context.contentResolver.query(uri, projection, selection, args, "${CalendarContract.Instances.BEGIN} ASC")?.use { cur ->
            buildList {
                while (cur.moveToNext()) {
                    add(
                        CalEvent(
                            eventId = cur.getLong(0),
                            begin = cur.getLong(1),
                            end = if (cur.isNull(2)) cur.getLong(1) else cur.getLong(2),
                            title = cur.str(3) ?: "",
                            calendarId = cur.getLong(4),
                            calendarName = cur.str(5) ?: "",
                            calendarColor = if (cur.isNull(6)) 0 else cur.getInt(6),
                            allDay = !cur.isNull(7) && cur.getInt(7) == 1,
                            canceled = !cur.isNull(8) && cur.getInt(8) == CalendarContract.Events.STATUS_CANCELED,
                            originalId = if (cur.isNull(9)) null else cur.getLong(9),
                            originalInstanceTime = if (cur.isNull(10)) null else cur.getLong(10),
                            recurring = !cur.str(11).isNullOrBlank(),
                            accountType = cur.str(12),
                        ),
                    )
                }
            }
        } ?: throw IllegalStateException("行事曆查詢失敗（provider 回傳 null）")
    }

    private fun Cursor.str(i: Int): String? = if (isNull(i)) null else getString(i)
}
