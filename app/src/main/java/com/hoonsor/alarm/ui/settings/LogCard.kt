package com.hoonsor.alarm.ui.settings

import android.app.Activity
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.hoonsor.alarm.ui.common.MiniSwitch
import com.hoonsor.alarm.ui.theme.C
import tw.hoonsor.log.HLog

/**
 * 問題排查紀錄（hoonsor-kit android-logkit）：出問題時匯出一個文字檔給 AI 看。
 * 內容含 APP 版本、手機型號、背景限制、精準鬧鐘權限、系統下一個鬧鐘、最近的結束原因，
 * 以及排程、觸發、響鈴開始／結束、音訊焦點、貪睡、停止等紀錄。
 */
@Composable
fun LogCard() {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    val status = remember(tick, busy) { HLog.statusText(ctx) }
    var auto by remember { mutableStateOf(HLog.isAutoUpload(ctx)) }
    val upload = remember(tick, busy) { HLog.uploadStatusText(ctx) + "\n上傳到：" + HLog.uploadFolderLabel(ctx) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        background(ctx, { c -> c.contentResolver.openOutputStream(uri)!!.use { HLog.writeReport(c, it) }; "已存檔" }) { msg ->
            busy = false
            message = msg
        }
    }

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.surface)
            .border(1.dp, C.border, RoundedCornerShape(20.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("問題排查紀錄", color = C.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "記錄鬧鐘排程、觸發、響鈴開始與結束（精確到毫秒）、音訊焦點、貪睡、停止與錯誤，出問題時匯出給 AI 排查。" +
                "不記鬧鐘標籤與備註；身分證、手機、Email、API key 會自動遮罩。只存在手機上，約 1 MB 後自動覆蓋舊的。",
            color = C.muted, fontSize = 12.sp, lineHeight = 18.sp,
        )
        Text(status, color = C.dim, fontSize = 12.sp, lineHeight = 18.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                enabled = !busy,
                onClick = {
                    busy = true
                    HLog.uploadAsync(ctx, HLog.REASON_MANUAL) { name, err ->
                        (ctx as? Activity)?.runOnUiThread {
                            busy = false
                            tick++
                            Toast.makeText(
                                ctx,
                                if (err == null) "已存成 $name，Dropsync 同步後 Claude 就能讀" else "上傳失敗：$err",
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = C.accent, contentColor = C.onAccent),
            ) { Text(if (busy) "整理中…" else "傳給 Claude", color = C.onAccent) }
            OutlinedButton(
                enabled = !busy,
                onClick = {
                    busy = true
                    background(ctx, { c ->
                        val intent = HLog.shareIntent(c)
                        (ctx as? Activity)?.runOnUiThread { ctx.startActivity(intent) }
                        null
                    }) { msg ->
                        busy = false
                        message = msg
                    }
                },
            ) { Text("分享 Log", color = C.accentSoft) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(enabled = !busy, onClick = { save.launch(HLog.exportName(ctx)) }) {
                Text("存成檔案…", color = C.text)
            }
            OutlinedButton(enabled = !busy, onClick = {
                HLog.clear(ctx)
                tick++
                message = true to "已清除"
            }) { Text("清除", color = C.text) }
        }
        Text(upload, color = C.dim, fontSize = 12.sp, lineHeight = 18.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("自動傳給 Claude", color = C.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "每天一次，閃退或沒有回應後下次打開也會自動傳。存在跟每日備份同一個資料夾，只留最近 ${HLog.UPLOAD_KEEP} 份。",
                    color = C.muted, fontSize = 12.sp, lineHeight = 18.sp,
                )
            }
            MiniSwitch(auto, { auto = !auto; HLog.setAutoUpload(ctx, auto) }, large = true, contentDescription = "自動傳給 Claude")
        }
        message?.let { (ok, msg) -> Text(msg, color = if (ok) C.ok else C.warnText, fontSize = 13.sp, lineHeight = 19.sp) }
    }
}

/** 在背景執行 work，回主執行緒呼叫 done（work 回傳 null 時訊息也是 null） */
private fun background(ctx: Context, work: (Context) -> String?, done: (Pair<Boolean, String>?) -> Unit) {
    Thread {
        val msg = runCatching { work(ctx.applicationContext) }
            .fold({ it?.let { m -> true to m } }, { false to "匯出失敗：${it.message}" })
        (ctx as? Activity)?.runOnUiThread { done(msg) }
    }.start()
}
