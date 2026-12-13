package com.hoonsor.alarm.domain

import com.hoonsor.alarm.data.AlarmEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class CalendarImportTest {
    private val zone = ZoneId.of("Asia/Taipei")
    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int) = ZonedDateTime.of(y, mo, d, h, mi, 0, 0, zone).toInstant().toEpochMilli()
    private val now = ms(2026, 12, 13, 9, 0)

    private fun ev(id: Long, begin: Long, title: String = "會議", cal: Long = 1, calName: String = "倬", allDay: Boolean = false, recurring: Boolean = false) =
        CalEvent(eventId = id, begin = begin, end = begin + 3600_000, title = title, calendarId = cal, calendarName = calName, allDay = allDay, recurring = recurring)

    // ---------- 篩選 ----------

    @Test fun eligibleDropsAllDayTasksCanceledAndHidden() {
        val list = listOf(
            ev(1, ms(2026, 12, 15, 10, 0), "校務會議"),
            ev(2, ms(2026, 12, 15, 0, 0), "校慶", allDay = true),
            ev(3, ms(2026, 12, 14, 9, 0), "繳交報表", cal = 7, calName = "Tasks"),
            ev(4, ms(2026, 12, 14, 8, 0), "已取消").copy(canceled = true),
            ev(5, ms(2026, 12, 14, 13, 0), "家庭", cal = 9),
            ev(6, ms(2026, 12, 14, 15, 0), "工作清單", cal = 8, calName = "我的行事曆").copy(accountType = "com.example.tasks"),
            ev(7, ms(2026, 12, 14, 7, 30), "晨會"),
        )
        val r = CalendarImport.eligible(list, hiddenCalendars = setOf(9L))
        assertEquals(listOf(7L, 1L), r.map { it.eventId }) // 依開始時間排序
    }

    @Test fun eligibleRemovesDuplicateInstances() {
        val b = ms(2026, 12, 15, 10, 0)
        assertEquals(1, CalendarImport.eligible(listOf(ev(1, b), ev(1, b))).size)
    }

    @Test fun taskCalendarNames() {
        assertTrue(CalendarImport.isTaskCalendar("Google 工作", null))
        assertTrue(CalendarImport.isTaskCalendar(" tasks ", null))
        assertTrue(CalendarImport.isTaskCalendar("My Tasks", null))
        assertFalse(CalendarImport.isTaskCalendar("人事室工作日誌", null))
        assertFalse(CalendarImport.isTaskCalendar("vul4@gmail.com", "com.google"))
    }

    // ---------- 提前時間 ----------

    @Test fun ringTimeAndAlarmFields() {
        val begin = ms(2026, 12, 15, 10, 0)
        val a = CalendarImport.newAlarm(ev(11, begin, "校務會議"), 15, now, zone)!!
        assertEquals(9, a.hour); assertEquals(45, a.minute)
        assertEquals(ms(2026, 12, 15, 0, 0), a.notBefore)
        assertEquals(0, a.daysMask); assertTrue(a.autoDelete)
        assertEquals(11L, a.calEventId); assertEquals(begin, a.calBegin); assertEquals(15, a.calLeadMin)
        assertEquals("校務會議 · 10:00 開始", a.memo)
        assertEquals(begin - 15 * 60_000, CalendarImport.currentRingAt(a, zone))
    }

    @Test fun leadCrossingMidnightUsesPreviousDay() {
        val a = CalendarImport.newAlarm(ev(1, ms(2026, 12, 16, 0, 30)), 60, now, zone)!!
        assertEquals(23, a.hour); assertEquals(30, a.minute)
        assertEquals(ms(2026, 12, 15, 0, 0), a.notBefore)
    }

    @Test fun pastRingTimeIsNotCreated() {
        // 事件 9:10 開始，提前 15 分＝8:55，已經過了
        assertNull(CalendarImport.newAlarm(ev(1, ms(2026, 12, 13, 9, 10)), 15, now, zone))
        // 提前 5 分＝9:05，還沒過
        assertNotNull(CalendarImport.newAlarm(ev(1, ms(2026, 12, 13, 9, 10)), 5, now, zone))
    }

    @Test fun leadIsClampedAndLabelled() {
        assertEquals(ms(2026, 12, 20, 10, 0) - CalendarImport.MAX_LEAD_MIN * 60_000L, CalendarImport.ringAt(ms(2026, 12, 20, 10, 0), 99999))
        assertEquals("開始時", CalendarImport.leadLabel(0))
        assertEquals("15 分鐘前", CalendarImport.leadLabel(15))
        assertEquals("2 小時前", CalendarImport.leadLabel(120))
        assertEquals("1 小時 30 分前", CalendarImport.leadLabel(90))
    }

    @Test fun changeLead() {
        val a = CalendarImport.newAlarm(ev(1, ms(2026, 12, 15, 10, 0)), 15, now, zone)!!
        val b = CalendarImport.withLead(a, 120, now, zone)!!
        assertEquals(8, b.hour); assertEquals(0, b.minute); assertEquals(120, b.calLeadMin)
        // 改成提前 2 天：12/13 10:00 還沒過
        assertNotNull(CalendarImport.withLead(a, 2 * 24 * 60, now, zone))
        // 事件在今天 9:30，改成提前 1 小時＝8:30 已過
        val c = CalendarImport.newAlarm(ev(2, ms(2026, 12, 13, 9, 30)), 10, now, zone)!!
        assertNull(CalendarImport.withLead(c, 60, now, zone))
    }

    @Test fun calendarAlarmNeverRollsToNextDay() {
        val a = CalendarImport.newAlarm(ev(1, ms(2026, 12, 15, 10, 0)), 15, now, zone)!!
        assertEquals(ms(2026, 12, 15, 9, 45), NextTrigger.nextRegular(a, now, zone))
        // 錯過了（例如手機關機）：不會改到隔天 9:45
        assertNull(NextTrigger.nextRegular(a, ms(2026, 12, 15, 9, 46), zone))
        // 一般單次鬧鐘（沒有行事曆）照舊：錯過就到隔天
        val plain = a.copy(calEventId = null, calBegin = null)
        assertEquals(ms(2026, 12, 16, 9, 45), NextTrigger.nextRegular(plain, ms(2026, 12, 15, 9, 46), zone))
    }

    // ---------- 同步 ----------

    private fun imported(id: Long, begin: Long, title: String = "會議", lead: Int = 15) =
        CalendarImport.newAlarm(ev(id, begin, title), lead, now, zone)!!.copy(id = 100)

    @Test fun unchangedEventKeepsAlarm() {
        val b = ms(2026, 12, 15, 10, 0)
        val a = imported(1, b)
        val found = CalendarImport.resolve(1, b, listOf(ev(1, b), ev(2, b)), zone)!!
        assertEquals(a, CalendarImport.follow(a, found, zone))
        assertNull(CalendarImport.describeChange(a, CalendarImport.follow(a, found, zone)))
    }

    @Test fun eventMovedSameDayMovesAlarm() {
        val a = imported(1, ms(2026, 12, 15, 10, 0))
        val moved = ev(1, ms(2026, 12, 15, 14, 0))
        val found = CalendarImport.resolve(1, a.calBegin!!, listOf(moved), zone)!!
        val b = CalendarImport.follow(a, found, zone)
        assertEquals(13, b.hour); assertEquals(45, b.minute)
        assertEquals(ms(2026, 12, 15, 14, 0), b.calBegin)
        assertEquals("會議 · 14:00 開始", b.memo)
        assertNotNull(CalendarImport.describeChange(a, b))
    }

    @Test fun nonRecurringEventMovedToAnotherDay() {
        val a = imported(1, ms(2026, 12, 15, 10, 0))
        val found = CalendarImport.resolve(1, a.calBegin!!, listOf(ev(1, ms(2026, 12, 18, 9, 0))), zone)!!
        val b = CalendarImport.follow(a, found, zone)
        assertEquals(ms(2026, 12, 18, 0, 0), b.notBefore)
        assertEquals(8, b.hour); assertEquals(45, b.minute)
    }

    @Test fun recurringOccurrenceMovedViaException() {
        val b = ms(2026, 12, 15, 10, 0)
        val a = imported(1, b)
        val series = listOf(ev(1, ms(2026, 12, 22, 10, 0), recurring = true), ev(1, ms(2026, 12, 29, 10, 0), recurring = true))
        val exception = ev(55, ms(2026, 12, 16, 15, 0)).copy(originalId = 1, originalInstanceTime = b)
        val found = CalendarImport.resolve(1, b, series + exception, zone)!!
        val after = CalendarImport.follow(a, found, zone)
        assertEquals(55L, after.calEventId)
        assertEquals(ms(2026, 12, 16, 15, 0), after.calBegin)
        assertEquals(14, after.hour); assertEquals(45, after.minute)
    }

    @Test fun recurringOccurrenceDeletedIsMissing() {
        val b = ms(2026, 12, 15, 10, 0)
        // 其他次還在，但這一次被刪：不能拿別週的那一次頂替
        val series = listOf(ev(1, ms(2026, 12, 22, 10, 0), recurring = true))
        assertNull(CalendarImport.resolve(1, b, series, zone))
        // 系統留下「已取消」的例外事件也一樣
        val canceled = ev(56, b).copy(originalId = 1, originalInstanceTime = b, canceled = true)
        assertNull(CalendarImport.resolve(1, b, series + ev(1, b, recurring = true) + canceled, zone))
    }

    @Test fun deletedEventMarksMissingThenRestores() {
        val a = imported(1, ms(2026, 12, 15, 10, 0))
        assertNull(CalendarImport.resolve(1, a.calBegin!!, emptyList(), zone))
        val missing = CalendarImport.markMissing(a)
        assertTrue(missing.calMissing); assertFalse(missing.enabled)
        assertEquals(missing, CalendarImport.markMissing(missing))
        // 同步暫時讀不到、之後事件又出現：恢復開啟
        val back = CalendarImport.follow(missing, ev(1, a.calBegin!!), zone)
        assertFalse(back.calMissing); assertTrue(back.enabled)
    }

    @Test fun titleChangeUpdatesMemoUnlessEditedByHand() {
        val a = imported(1, ms(2026, 12, 15, 10, 0), "會議")
        val renamed = ev(1, a.calBegin!!, "擴大行政會議")
        assertEquals("擴大行政會議 · 10:00 開始", CalendarImport.follow(a, renamed, zone).memo)
        val edited = a.copy(memo = "帶筆電")
        assertEquals("帶筆電", CalendarImport.follow(edited, renamed, zone).memo)
    }

    @Test fun onlyUpcomingLinksAreSynced() {
        val a = imported(1, ms(2026, 12, 15, 10, 0))
        assertTrue(CalendarImport.needsSync(a, now))
        assertFalse(CalendarImport.needsSync(a, ms(2026, 12, 16, 11, 0)))
        assertFalse(CalendarImport.needsSync(AlarmEntity(hour = 7, minute = 0), now))
    }
}
