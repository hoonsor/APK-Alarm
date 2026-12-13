package com.hoonsor.alarm

import android.app.Application
import android.content.Context
import android.media.AudioManager
import com.hoonsor.alarm.data.AppDatabase
import com.hoonsor.alarm.data.AppSettings
import com.hoonsor.alarm.data.Repository
import com.hoonsor.alarm.ringing.Notifications
import com.hoonsor.alarm.scheduler.AlarmScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** 簡單的 service locator，避免引入 DI 框架。 */
object Graph {
    lateinit var appContext: Context
        private set
    val db: AppDatabase by lazy { AppDatabase.build(appContext) }
    val settings: AppSettings by lazy { AppSettings(appContext) }
    val scheduler: AlarmScheduler by lazy { AlarmScheduler(appContext, db, settings) }
    val repo: Repository by lazy { Repository(db, scheduler) }

    /** 跟 App 生命週期一樣長的背景工作範圍 */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun init(context: Context) {
        appContext = context.applicationContext
    }
}

class AlarmApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // APP 內 Log（設定 › 問題排查紀錄 可匯出給 AI 排查）；最先初始化，後面出錯才記得到
        tw.hoonsor.log.HLog.init(this, if (packageName.endsWith(".lab")) "HoonsorAlarm-LAB" else "HoonsorAlarm")
        tw.hoonsor.backup.AutoBackup.logger = tw.hoonsor.backup.AutoBackup.Logger { msg -> tw.hoonsor.log.HLog.i("Backup", msg) }
        Graph.init(this)
        Notifications.createChannels(this)
        // 上次響鈴中途 App 被系統結束、沒來得及還原鬧鐘音量時，在這裡補還原
        val saved = Graph.settings.savedAlarmVolume
        if (saved >= 0) {
            runCatching { getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, saved, 0) }
            Graph.settings.savedAlarmVolume = -1
            tw.hoonsor.log.HLog.w("App", "上次響鈴中途被系統結束，啟動時補還原鬧鐘音量")
        }
        // 每日自動備份到 Documents/HoonsorBackup/HoonsorAlarm/（開著才排，已排好不重排）
        runCatching { tw.hoonsor.backup.AutoBackup.ensureScheduled(this) }
        // 行事曆提醒：行事曆變更時與每天一次同步（沒有行事曆權限時不排）
        runCatching { com.hoonsor.alarm.calendar.CalendarSync.ensureScheduled(this) }
    }
}
