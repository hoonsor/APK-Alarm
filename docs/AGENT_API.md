# Hoonsor Agent API v1 — 倬的鬧鐘

讓語音總控（tw.hoonsor.voicehub）用說的操作鬧鐘與計時器。機器可讀版本：`docs/agent-manifest.json`（與 describe 完全相同，`ManifestTest` 比對；改了 `agent/AgentCatalog.kt` 後設 `UPDATE_MANIFEST=1` 跑一次 `gradlew testDebugUnitTest` 重新產生）。

## 協定

協定、SDK、錯誤碼、risk、撰寫指南與相容規則只寫在語音總控的 [AGENT_PROTOCOL.md](https://github.com/hoonsor/APK-VoiceHub/blob/main/docs/AGENT_PROTOCOL.md)（唯一真實來源）。本檔只列本 APP 的動作。

- 實作：`agent/AgentProvider.kt`（繼承共用 SDK `tw/hoonsor/agent/HoonsorAgent.kt`，整份複製、不修改）、`agent/AgentCatalog.kt`（動作清單）、`agent/AlarmAgent.kt`（各動作）、`agent/AgentLogic.kt`（純邏輯，JVM 測試）。
- 寫入一律走 `data/Repository`（寫完會重新排程）。
- destructive 動作（alarm_delete、timer_delete）第一次回 NEEDS_CONFIRMATION＋確認碼，確認碼綁定「動作＋對象」，兩分鐘內有效、只能用一次。
- 權限：`tw.hoonsor.permission.AGENT`（signature），只有同一把簽章 hoonsor-release.jks 的 APP 拿得到。
- 相容檢查：CI 執行 `python3 tools/agent_compat_check.py --git-baseline docs/agent-manifest.json`。

## 一次性（auto_delete）規則

語音新增的鬧鐘與計時器**預設一次性**：響完（按停止或響太久自動停止）就自動刪除，貪睡時不刪。

| 動作 | 沒給 auto_delete 時 | 說明 |
|---|---|---|
| alarm_create | 單次鬧鐘＝true；重複鬧鐘＝false | 重複鬧鐘一律保留，給 true 也無效 |
| alarm_update | 維持原值 | 重複鬧鐘給 true 會回 INVALID_PARAMS |
| timer_start | true | false＝響完回到原本時長，留在清單裡 |

使用者明確說「固定」「重複」「常駐」「保留」「響完不要刪」時，大腦才給 false。這條規則同時寫在 describe 的 description 與參數說明裡，大腦不需要寫死。

## 指定日期（date）規則

「下週一」「這週五」「11 月 20 號」是**指定某一天響一次**，用 `date`，不要用 `days`（`days` 是每週重複）。

| date 的寫法 | 意思 |
|---|---|
| today、tomorrow、day_after_tomorrow | 今天、明天、後天 |
| this_mon … this_sun | 這週的星期幾（已經過了會回 INVALID_PARAMS） |
| next_mon … next_sun | 下週的星期幾 |
| next2_mon … next2_sun | 下下週的星期幾 |
| YYYY-MM-DD、YYYY/MM/DD、M/D、「11月20日」 | 指定日期；M/D 沒說年份時，今年已過就是明年 |
| 「下週一」「這禮拜五」等中文 | 也看得懂，但建議用上面的英文代號 |

- 一週從週一開始算：週六說「下週一」是後天，週一說「下週一」是七天後。日期由鬧鐘 APP 換算，大腦不用自己算。
- 保險：`repeat: "once"` 又給了一天的 `days`（例如 `[1]`）時，當成最近的那個星期一，不會變成每週重複；給多天回 INVALID_PARAMS。
- 回覆的 summary 會唸出日期與星期（「後天 11/16（一） 09:00」），讓倬確認沒算錯。
- alarm_update 也能用 `date` 改日期；空字串＝取消指定日期。改成重複鬧鐘時，原本指定的日期自動取消。
- alarm_list 每個鬧鐘多回傳 `date`（YYYY-MM-DD，沒指定為 null）。

## 動作

| 動作 | risk | 參數 | 範例句 | 回傳 data |
|---|---|---|---|---|
| alarm_list | read | query?, group?, enabled_only?, limit? | 我有哪些鬧鐘 | total、alarms[]（含 auto_delete、date）、groups[] |
| alarm_create | reversible | hour, minute?, repeat?, days?, date?, memo?, group?, auto_delete? | 設定下週一九點開會的一次性鬧鐘 | id、next、auto_delete、date；undo＝alarm_delete |
| alarm_update | reversible | ids? / query?, hour?, minute?, repeat?, days?, date?, memo?, group?, auto_delete? | 開會的鬧鐘改到下週三 | id；undo＝alarm_update 回原值 |
| alarm_toggle | reversible | ids? / query? / all?, enabled | 把七點的鬧鐘關掉 | ids；undo＝反向 |
| alarm_skip_next | reversible | ids? / query? / all?, skip? | 明天的上班鬧鐘略過 | ids；undo＝反向 |
| alarm_delete | destructive | ids? / query? / all? | 刪掉七點的鬧鐘 | ids |
| group_toggle | reversible | name, enabled, kind?（alarm／timer） | 把上班群組關掉 | id；undo＝反向 |
| timer_list | read | query? | 計時器還剩多久 | total、timers[]（含 auto_delete） |
| timer_start | reversible | seconds, label?, group?, auto_delete? | 計時十分鐘 | id、ends_at、auto_delete；undo＝timer_delete |
| timer_control | reversible | ids? / query? / all?, command（pause／resume／reset） | 暫停計時器 | ids；pause↔resume 可 undo |
| timer_delete | destructive | ids? / query? / all? | 刪掉煮麵的計時器 | ids |
| log_upload | reversible | — | 把鬧鐘的 Log 傳上去 | file（檔名，v0.16.0 新增） |
| calendar_import_open | read | range?（week／month） | 從行事曆挑會議設鬧鐘 | NEEDS_UI＋intentUri＋leavesApp（v0.17.0 新增） |

## log_upload（v0.16.0）

把問題排查紀錄（Log）寫進備份資料夾（跟每日自動備份同一個，預設 `Documents/HoonsorBackup/HoonsorAlarm/`），檔名 `HoonsorAlarm-log-yyyyMMdd-HHmmss.txt`，只留最近 5 份；Dropsync 同步後電腦上的 Claude 可直接讀。execute 在 SDK 背景執行緒，直接同步呼叫 `HLog.upload`；成功回 `data.file`，失敗回 `INTERNAL`「Log 上傳失敗：原因」；dryRun 只回說明、不寫檔。`timeoutMs` 15 秒。

## calendar_import_open（v0.17.0）

回 `NEEDS_UI`，`data.intentUri` 是開啟本 APP「從行事曆匯入」畫面的 Intent（action `com.hoonsor.alarm.action.CALENDAR_IMPORT`，extra `rangeDays` 7 或 30），`data.leavesApp: true`；由語音總控（前景）開畫面，背景的 APP 自己開會被系統擋。`range` 沒給時用上次在畫面上選的範圍，不是 week／month 回 `INVALID_PARAMS`。
只開畫面：**不建立鬧鐘、不回傳任何行事曆內容**（行事曆可能有學校公務，語音總控會把結果交給雲端 AI 整理）。勾選事件、設定提前時間都由倬在畫面上做。

## 錯誤

- 找不到對象：NOT_FOUND（會列出現有的名稱）
- 符合多個而動作只能處理一個：AMBIGUOUS（附候選）
- 參數不正確或時間已過：INVALID_PARAMS（message 是可以直接唸出的問句）

## 變更紀錄

- v0.17.0（2026-12-13）：新增動作 `calendar_import_open`（開「從行事曆匯入」畫面）。只新增動作，相容。

- v0.14.0（2026-11-14）：`date` 新增 this_/next_/next2_ 星期代號、YYYY/MM/DD、M/D；alarm_update 新增選填 `date`；alarm_list 回傳 date；repeat once＋單一 days 視為指定那一天。只新增選填參數與欄位，相容。
- v0.12.0（2026-10-25）：alarm_create、alarm_update、timer_start 新增選填 `auto_delete`；alarm_list、timer_list 回傳 auto_delete。
- v0.12.0 之前（2026-10-20 實作，v0.12.0 首次發布）：11 個動作。
