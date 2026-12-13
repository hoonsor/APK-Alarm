package com.hoonsor.alarm.ui.calendar

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.hoonsor.alarm.Graph
import com.hoonsor.alarm.calendar.CalendarSource
import com.hoonsor.alarm.calendar.CalendarSync
import com.hoonsor.alarm.data.AlarmEntity
import com.hoonsor.alarm.domain.CalEvent
import com.hoonsor.alarm.domain.CalendarImport
import com.hoonsor.alarm.domain.CalendarInfo
import com.hoonsor.alarm.domain.DateWords
import com.hoonsor.alarm.domain.Fmt
import com.hoonsor.alarm.ui.common.Glyph
import com.hoonsor.alarm.ui.common.GlyphIcon
import com.hoonsor.alarm.ui.common.textFieldColors
import com.hoonsor.alarm.ui.theme.C
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tw.hoonsor.log.HLog
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private const val DAY_MS = 24 * 3600_000L

/** 範圍：7 天、30 天，或自訂日期區間（含頭尾兩天） */
private sealed interface Range {
    data class Days(val days: Int) : Range
    data class Custom(val from: LocalDate, val to: LocalDate) : Range
}

/** 提前時間對話框要改的對象 */
private sealed interface LeadTarget {
    data object Default : LeadTarget
    data class Selected(val key: String) : LeadTarget
    data class Imported(val alarm: AlarmEntity) : LeadTarget
}

/**
 * 從行事曆匯入提醒鬧鐘：讀手機行事曆（只在本機）、只列有時間的事件，倬自己勾選並設定開始前多久響，
 * 確定後每個事件建立一個一次性鬧鐘。已匯入的事件可改提前時間或取消提醒。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarImportScreen(onBack: () -> Unit, initialRangeDays: Int? = null) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val settings = Graph.settings
    val zone = ZoneId.systemDefault()

    var permission by remember { mutableStateOf(CalendarSource.hasPermission(context)) }
    /** 問過、被拒，而且系統不會再跳詢問（Android 11 起拒絕兩次就是這樣）：改成引導到 App 設定 */
    var deniedForever by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permission = granted
        deniedForever = !granted && activity != null &&
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.READ_CALENDAR)
        HLog.i("CalendarImport", if (granted) "已允許讀取行事曆" else "拒絕讀取行事曆")
        if (granted) CalendarSync.ensureScheduled(context)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val now = CalendarSource.hasPermission(context)
        if (now && !permission) CalendarSync.ensureScheduled(context)
        permission = now
    }

    var range by remember { mutableStateOf<Range>(Range.Days(initialRangeDays ?: settings.calRangeDays)) }
    var hidden by remember { mutableStateOf(settings.calHidden) }
    var defaultLead by remember { mutableIntStateOf(settings.calDefaultLead) }
    var calendars by remember { mutableStateOf<List<CalendarInfo>>(emptyList()) }
    var events by remember { mutableStateOf<List<CalEvent>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    /** 勾選的事件：key → 個別提前分鐘（null＝用上方預設） */
    val selected = remember { mutableStateMapOf<String, Int?>() }
    var leadTarget by remember { mutableStateOf<LeadTarget?>(null) }
    var showRangePicker by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var cancelling by remember { mutableStateOf<AlarmEntity?>(null) }
    var busy by remember { mutableStateOf(false) }

    val linked by remember { Graph.db.alarmDao().observeCalendarLinked() }.collectAsState(initial = emptyList())
    val importedByKey = linked.filter { it.calBegin != null }.associateBy { CalendarImport.key(it.calEventId!!, it.calBegin!!) }

    LaunchedEffect(permission, range, hidden, reload) {
        if (!permission) return@LaunchedEffect
        loading = true
        val (from, to) = bounds(range, zone)
        val r = withContext(Dispatchers.IO) {
            runCatching {
                val cals = CalendarSource.calendars(context).filter { !CalendarImport.isTaskCalendar(it.name, it.accountType) }
                cals to CalendarImport.eligible(CalendarSource.instances(context, from, to), hidden)
            }
        }
        r.onSuccess { (cals, evs) ->
            calendars = cals; events = evs; loadError = null
            // 範圍外的勾選拿掉
            val keys = evs.map { CalendarImport.key(it.eventId, it.begin) }.toSet()
            selected.keys.toList().filter { it !in keys }.forEach { selected.remove(it) }
        }.onFailure {
            loadError = "讀不到行事曆：${it.message ?: it.javaClass.simpleName}"
            HLog.e("CalendarImport", "讀取行事曆失敗", it)
        }
        loading = false
    }

    val now = System.currentTimeMillis()
    fun leadOf(key: String) = selected[key] ?: defaultLead
    val selectable = events.filter { it.begin > now && CalendarImport.key(it.eventId, it.begin) !in importedByKey }

    fun createSelected() {
        if (busy) return
        busy = true
        val picks = events.filter { CalendarImport.key(it.eventId, it.begin) in selected }
        scope.launch {
            val t = System.currentTimeMillis()
            val made = picks.mapNotNull { ev -> CalendarImport.newAlarm(ev, leadOf(CalendarImport.key(ev.eventId, ev.begin)), t)?.let { ev to it } }
            val past = picks.filter { ev -> made.none { it.first === ev } }
            val ids = Graph.repo.addCalendarAlarms(made.map { it.second })
            HLog.i("CalendarImport", "匯入：建立 ${ids.size} 個（#${ids.joinToString(",")}），響鈴時間已過略過 ${past.size} 個")
            selected.clear()
            result = buildString {
                append(if (ids.isEmpty()) "沒有建立任何鬧鐘。" else "已建立 ${ids.size} 個一次性提醒鬧鐘，響完會自動刪除。")
                if (past.isNotEmpty()) {
                    append("\n\n以下 ${past.size} 個的響鈴時間已經過了，沒有建立：")
                    past.forEach { append("\n· ${eventLine(it, zone)}") }
                }
            }
            busy = false
        }
    }

    Column(Modifier.fillMaxSize().background(C.bg)) {
        // ---------- 標題列 ----------
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { GlyphIcon(Glyph.Back, "返回", tint = C.text) }
            Text("從行事曆匯入", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = C.text, modifier = Modifier.weight(1f))
            if (permission && selectable.isNotEmpty()) {
                val all = selectable.all { CalendarImport.key(it.eventId, it.begin) in selected }
                TextButton(onClick = {
                    if (all) selected.clear() else selectable.forEach { ev -> CalendarImport.key(ev.eventId, ev.begin).let { if (it !in selected) selected[it] = null } }
                }) { Text(if (all) "全不選" else "全選", color = C.accent) }
            }
        }

        if (!permission) {
            PermissionCard(
                deniedForever = deniedForever,
                onRequest = { permissionLauncher.launch(Manifest.permission.READ_CALENDAR) },
                onOpenSettings = {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                },
            )
            return@Column
        }

        // ---------- 範圍、行事曆、預設提前 ----------
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ChipRow("範圍") {
                Chip("接下來 7 天", range == Range.Days(7)) { range = Range.Days(7); settings.calRangeDays = 7 }
                Chip("30 天", range == Range.Days(30)) { range = Range.Days(30); settings.calRangeDays = 30 }
                val custom = range as? Range.Custom
                Chip(custom?.let { "${DateWords.short(it.from)}～${DateWords.short(it.to)}" } ?: "自訂…", custom != null) { showRangePicker = true }
            }
            if (calendars.size > 1) {
                ChipRow("行事曆") {
                    calendars.forEach { cal ->
                        Chip(cal.name, cal.id !in hidden, dot = Color(cal.color or 0xFF000000.toInt())) {
                            hidden = if (cal.id in hidden) hidden - cal.id else hidden + cal.id
                            settings.calHidden = hidden
                        }
                    }
                }
            }
            ChipRow("預設提前") {
                CalendarImport.LEAD_PRESETS.forEach { m ->
                    Chip(shortLead(m), defaultLead == m) { defaultLead = m; settings.calDefaultLead = m }
                }
                Chip(if (defaultLead in CalendarImport.LEAD_PRESETS) "自訂…" else shortLead(defaultLead), defaultLead !in CalendarImport.LEAD_PRESETS) {
                    leadTarget = LeadTarget.Default
                }
            }
        }
        HorizontalDivider(color = C.border, modifier = Modifier.padding(top = 10.dp))

        // ---------- 事件清單 ----------
        Box(Modifier.weight(1f)) {
            when {
                loadError != null -> Message(loadError!!, action = "重新讀取") { reload++ }
                loading && events.isEmpty() -> Message("讀取行事曆中…")
                events.isEmpty() -> Message(
                    "這段期間沒有可設提醒的事件。\n整日事件與工作（Tasks）不會列出；被關掉的行事曆也不會列出。",
                    action = "重新讀取",
                ) { reload++ }
                else -> {
                    val byDay = events.groupBy { Instant.ofEpochMilli(it.begin).atZone(zone).toLocalDate() }
                    LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 24.dp)) {
                        byDay.forEach { (day, list) ->
                            item(key = "day_$day") {
                                Text(
                                    DateWords.label(day, LocalDate.now(zone)).let { if (it == DateWords.short(day)) it else "$it · ${DateWords.short(day)}" },
                                    color = C.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(start = 6.dp, top = 12.dp, bottom = 6.dp),
                                )
                            }
                            items(list, key = { "ev_${it.eventId}_${it.begin}" }) { ev ->
                                val key = CalendarImport.key(ev.eventId, ev.begin)
                                EventRow(
                                    ev = ev,
                                    zone = zone,
                                    imported = importedByKey[key],
                                    started = ev.begin <= now,
                                    checked = key in selected,
                                    lead = leadOf(key),
                                    customLead = selected[key] != null,
                                    nowMs = now,
                                    onToggle = { if (key in selected) selected.remove(key) else selected[key] = null },
                                    onLead = { leadTarget = LeadTarget.Selected(key) },
                                    onImportedLead = { leadTarget = LeadTarget.Imported(it) },
                                    onCancel = { cancelling = it },
                                )
                            }
                        }
                    }
                }
            }
        }

        // ---------- 確定 ----------
        HorizontalDivider(color = C.border)
        Row(Modifier.fillMaxWidth().background(C.bgDeep).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            val n = selected.size
            Text(
                if (n == 0) "勾選要設提醒的事件" else "已選 $n 個 · 預設 ${CalendarImport.leadLabel(defaultLead)}響",
                color = C.muted, fontSize = 13.sp, modifier = Modifier.weight(1f),
            )
            Button(
                onClick = ::createSelected,
                enabled = n > 0 && !busy,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = C.accent, contentColor = C.onAccent, disabledContainerColor = C.switchOff, disabledContentColor = C.dim),
            ) { Text(if (n == 0) "建立提醒" else "建立 $n 個提醒", fontWeight = FontWeight.SemiBold) }
        }
    }

    // ---------- 對話框 ----------
    leadTarget?.let { target ->
        val current = when (target) {
            LeadTarget.Default -> defaultLead
            is LeadTarget.Selected -> leadOf(target.key)
            is LeadTarget.Imported -> target.alarm.calLeadMin ?: 0
        }
        LeadDialog(
            title = when (target) {
                LeadTarget.Default -> "預設開始前多久響"
                else -> "這個事件開始前多久響"
            },
            current = current,
            onDismiss = { leadTarget = null },
            onPick = { m ->
                leadTarget = null
                when (target) {
                    LeadTarget.Default -> { defaultLead = m; settings.calDefaultLead = m }
                    is LeadTarget.Selected -> selected[target.key] = m
                    is LeadTarget.Imported -> scope.launch {
                        val updated = CalendarImport.withLead(target.alarm, m, System.currentTimeMillis())
                        if (updated == null) {
                            result = "改成${CalendarImport.leadLabel(m)}的話，響鈴時間已經過了，沒有修改。"
                        } else {
                            Graph.repo.saveCalendarAlarms(listOf(updated), "行事曆提醒改提前 ${m} 分")
                            HLog.i("CalendarImport", "鬧鐘#${updated.id} 改成提前 $m 分（${Fmt.hm(updated.hour, updated.minute)}）")
                        }
                    }
                }
            },
        )
    }

    cancelling?.let { a ->
        AlertDialog(
            onDismissRequest = { cancelling = null },
            containerColor = C.surfaceHi,
            title = { Text("取消這個提醒？", color = C.text) },
            text = { Text("會刪除 ${Fmt.hm(a.hour, a.minute)}「${a.memo}」這個鬧鐘，行事曆的事件不受影響。之後可以再勾選匯入。", color = C.textSoft) },
            confirmButton = {
                TextButton(onClick = {
                    cancelling = null
                    scope.launch {
                        Graph.repo.deleteAlarms(listOf(a.id))
                        HLog.i("CalendarImport", "取消行事曆提醒，刪除鬧鐘#${a.id}")
                    }
                }) { Text("取消提醒", color = C.danger) }
            },
            dismissButton = { TextButton(onClick = { cancelling = null }) { Text("保留", color = C.muted) } },
        )
    }

    result?.let { msg ->
        AlertDialog(
            onDismissRequest = { result = null },
            containerColor = C.surfaceHi,
            title = { Text("行事曆提醒", color = C.text) },
            text = { Text(msg, color = C.textSoft, modifier = Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { result = null }) { Text("好", color = C.accent) } },
            dismissButton = { TextButton(onClick = { result = null; onBack() }) { Text("回到鬧鐘", color = C.muted) } },
        )
    }

    if (showRangePicker) {
        val today = LocalDate.now(zone)
        val custom = range as? Range.Custom
        val state = rememberDateRangePickerState(
            initialSelectedStartDateMillis = (custom?.from ?: today).toEpochDay() * DAY_MS,
            initialSelectedEndDateMillis = (custom?.to ?: today.plusDays(13)).toEpochDay() * DAY_MS,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis / DAY_MS in today.toEpochDay()..today.plusDays(366).toEpochDay()
                override fun isSelectableYear(year: Int) = year in today.year..today.year + 1
            },
        )
        val colors = DatePickerDefaults.colors(
            containerColor = C.surfaceHi,
            titleContentColor = C.text, headlineContentColor = C.text,
            weekdayContentColor = C.muted, navigationContentColor = C.text,
            yearContentColor = C.text, dayContentColor = C.text, disabledDayContentColor = C.faint,
            selectedDayContainerColor = C.accent, selectedDayContentColor = C.onAccent,
            dayInSelectionRangeContainerColor = C.accent.copy(alpha = 0.25f), dayInSelectionRangeContentColor = C.text,
            todayContentColor = C.accentSoft, todayDateBorderColor = C.accent,
        )
        val start = state.selectedStartDateMillis
        val end = state.selectedEndDateMillis ?: start
        DatePickerDialog(
            onDismissRequest = { showRangePicker = false },
            confirmButton = {
                TextButton(enabled = start != null, onClick = {
                    if (start != null && end != null) {
                        range = Range.Custom(LocalDate.ofEpochDay(start / DAY_MS), LocalDate.ofEpochDay(end / DAY_MS))
                    }
                    showRangePicker = false
                }) { Text("確定", color = if (start != null) C.accent else C.dim) }
            },
            dismissButton = { TextButton(onClick = { showRangePicker = false }) { Text("取消", color = C.muted) } },
            colors = colors,
        ) {
            DateRangePicker(
                state = state,
                title = { Text("選擇日期區間", color = C.text, modifier = Modifier.padding(start = 24.dp, top = 16.dp)) },
                showModeToggle = false,
                colors = colors,
                modifier = Modifier.heightIn(max = 520.dp),
            )
        }
    }
}

/** 查詢的起訖（epoch ms）：7／30 天從現在開始；自訂區間從開始那天 00:00 到結束那天 24:00 */
private fun bounds(range: Range, zone: ZoneId): Pair<Long, Long> = when (range) {
    is Range.Days -> System.currentTimeMillis().let { it to it + range.days * DAY_MS }
    is Range.Custom -> range.from.atStartOfDay(zone).toInstant().toEpochMilli() to
        range.to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
}

private fun shortLead(m: Int): String = when {
    m <= 0 -> "準時"
    m < 60 -> "$m 分"
    m % 60 == 0 -> "${m / 60} 小時"
    else -> "${m / 60} 時 ${m % 60} 分"
}

private fun hm(ms: Long, zone: ZoneId) = Instant.ofEpochMilli(ms).atZone(zone).let { Fmt.hm(it.hour, it.minute) }

private fun eventLine(ev: CalEvent, zone: ZoneId): String {
    val d = Instant.ofEpochMilli(ev.begin).atZone(zone).toLocalDate()
    return "${DateWords.short(d)} ${hm(ev.begin, zone)} ${ev.title.ifBlank { "（無標題）" }}"
}

@Composable
private fun EventRow(
    ev: CalEvent,
    zone: ZoneId,
    imported: AlarmEntity?,
    started: Boolean,
    checked: Boolean,
    lead: Int,
    customLead: Boolean,
    nowMs: Long,
    onToggle: () -> Unit,
    onLead: () -> Unit,
    onImportedLead: (AlarmEntity) -> Unit,
    onCancel: (AlarmEntity) -> Unit,
) {
    val enabled = imported == null && !started
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(shape)
            .background(if (checked) C.cardOpen else C.card)
            .border(1.dp, if (checked) C.accent.copy(alpha = 0.7f) else C.cardBorder, shape)
            .then(if (enabled) Modifier.clickable(onClick = onToggle) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(24.dp)
                    .background(if (checked) C.accent else Color.Transparent, CircleShape)
                    .border(2.dp, if (checked) C.accent else if (enabled) Color(0xFF5A6275) else C.faint, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (checked) GlyphIcon(Glyph.Check, null, tint = C.onAccent, size = 14.dp)
                else if (imported != null) GlyphIcon(Glyph.Bell, null, tint = C.ok, size = 13.dp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "${hm(ev.begin, zone)}–${hm(ev.end, zone)}",
                    color = if (enabled || imported != null) C.accentSoft else C.dim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                )
                Text(
                    ev.title.ifBlank { "（無標題）" }, color = if (started) C.dim else C.text, fontSize = 16.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                    Box(Modifier.size(8.dp).background(Color(ev.calendarColor or 0xFF000000.toInt()), CircleShape))
                    Text(" ${ev.calendarName}", color = C.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (started && imported == null) Text(" · 已開始", color = C.dim, fontSize = 12.sp)
                }
            }
        }
        when {
            imported != null -> Row(
                Modifier.fillMaxWidth().padding(start = 36.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "已匯入 · ${Fmt.hm(imported.hour, imported.minute)} 響（${CalendarImport.leadLabel(imported.calLeadMin ?: 0)}）" +
                        if (!imported.enabled) " · 已關閉" else "",
                    color = C.ok, fontSize = 12.sp, modifier = Modifier.weight(1f),
                )
                SmallButton("改時間") { onImportedLead(imported) }
                SmallButton("取消提醒", danger = true) { onCancel(imported) }
            }
            checked -> Row(
                Modifier.fillMaxWidth().padding(start = 36.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val ring = CalendarImport.ringAt(ev.begin, lead)
                Text(
                    if (ring <= nowMs) "響鈴時間 ${hm(ring, zone)} 已過，不會建立" else "${hm(ring, zone)} 響",
                    color = if (ring <= nowMs) C.warnText else C.textSoft, fontSize = 12.sp, modifier = Modifier.weight(1f),
                )
                SmallButton(CalendarImport.leadLabel(lead) + if (customLead) "" else "（預設）", onClick = onLead)
            }
        }
    }
}

@Composable
private fun SmallButton(label: String, danger: Boolean = false, onClick: () -> Unit) {
    Text(
        label, fontSize = 12.sp, color = if (danger) C.danger else C.text,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).border(1.dp, if (danger) C.warnBorder else C.chipBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

@Composable
private fun ChipRow(label: String, content: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = C.muted, fontSize = 12.sp, modifier = Modifier.width(56.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { content() }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, dot: Color? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.height(32.dp).clip(shape)
            .background(if (selected) C.accent.copy(alpha = 0.16f) else Color.Transparent)
            .border(1.dp, if (selected) C.accent else C.chipBorder, shape)
            .clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) {
            Box(Modifier.size(8.dp).background(if (selected) dot else dot.copy(alpha = 0.3f), CircleShape))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, color = if (selected) C.accentSoft else C.muted, fontSize = 13.sp, maxLines = 1)
    }
}

@Composable
private fun Message(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, color = C.muted, fontSize = 14.sp, lineHeight = 22.sp)
        if (action != null) {
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onAction, shape = RoundedCornerShape(12.dp)) { Text(action, color = C.text) }
        }
    }
}

@Composable
private fun PermissionCard(deniedForever: Boolean, onRequest: () -> Unit, onOpenSettings: () -> Unit) {
    Column(
        Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.card)
            .border(1.dp, C.cardBorder, RoundedCornerShape(18.dp)).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        GlyphIcon(Glyph.Calendar, null, tint = C.accent, size = 32.dp)
        Text("需要讀取行事曆", color = C.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "為了列出你接下來的會議與事件、並在事件改時間時跟著調整鬧鐘，需要「行事曆」權限。\n\n" +
                "只在這支手機上讀取（就是 Google 行事曆同步到手機的那份），不會上傳、不會修改或新增任何行事曆事件。",
            color = C.textSoft, fontSize = 14.sp, lineHeight = 22.sp,
        )
        if (deniedForever) {
            Text("你先前選了「不允許」，系統不會再跳出詢問，請到 App 設定的「權限 › 日曆」打開。", color = C.warnText, fontSize = 13.sp, lineHeight = 20.sp)
            Button(
                onClick = onOpenSettings, shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = C.accent, contentColor = C.onAccent),
            ) { Text("開啟 App 設定") }
        } else {
            Button(
                onClick = onRequest, shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = C.accent, contentColor = C.onAccent),
            ) { Text("允許讀取行事曆") }
        }
    }
}

/** 選開始前多久響：快選＋自訂分鐘 */
@Composable
private fun LeadDialog(title: String, current: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    var custom by remember { mutableStateOf(if (current in CalendarImport.LEAD_PRESETS) "" else current.toString()) }
    val customValue = custom.toIntOrNull()?.takeIf { it in 0..CalendarImport.MAX_LEAD_MIN }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.surfaceHi,
        title = { Text(title, color = C.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CalendarImport.LEAD_PRESETS.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { m -> Chip(CalendarImport.leadLabel(m), m == current) { onPick(m) } }
                    }
                }
                OutlinedTextField(
                    value = custom,
                    onValueChange = { v -> custom = v.filter { it.isDigit() }.take(4) },
                    singleLine = true,
                    label = { Text("自訂（分鐘）") },
                    placeholder = { Text("例如 45、90", color = C.dim) },
                    supportingText = {
                        Text(
                            when {
                                custom.isBlank() -> "最多 ${CalendarImport.MAX_LEAD_MIN} 分鐘（2 天）"
                                customValue == null -> "請輸入 0–${CalendarImport.MAX_LEAD_MIN}"
                                else -> CalendarImport.leadLabel(customValue)
                            },
                            color = if (custom.isNotBlank() && customValue == null) C.warnText else C.muted,
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(12.dp), colors = textFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = customValue != null, onClick = { customValue?.let(onPick) }) {
                Text("用自訂", color = if (customValue != null) C.accent else C.dim)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消", color = C.muted) } },
    )
}
