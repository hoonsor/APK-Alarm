# PROJECT_STATUS

- 專案：鬧鐘（HoonsorAlarm）
- 目前版本：v0.18.0（分支 feat/v0.18.0-backup-trigger，已合併 main，正式 tag 等倬同意）
- 最後更新：2026/12/19

## 發布流程（免接線更新）

- 發新版：改 `app/build.gradle.kts` 的 `versionCode`／`versionName` → 在下方新增 `### vX.Y.Z — 日期` 段落（會成為 Release 更新說明）→ 推送 main 與同名 `vX.Y.Z` tag。CI 會檢查 tag 與 versionName 一致、跑單元測試、編譯並發布 `HoonsorAlarm-vX.Y.Z.apk`。
- 推送 main 會自動更新 `latest` 預先發行版（測試用，App 內更新與 Obtainium 不會追它）。
- 手機端：App 內更新（每天開啟時自動檢查、設定頁「檢查更新」）或 Obtainium（來源 `https://github.com/hoonsor/APK-Alarm`，不要勾 prereleases）。詳細步驟見 README「手機端更新」。
- 簽章：共用金鑰 `hoonsor-release.jks`，Secrets 由倬執行 `D:-Project-Claude使用流程改善\setup-hoonsor-signing.ps1` 寫入。**2026/10/25 已設定**，CI 產出的 APK 憑證 SHA-256 開頭 `514ec00e`、結尾 `4548825`（與語音總控相同，Agent API 的 signature 權限才拿得到）。手機上若是 debug 版，第一次要先備份 → 解除安裝 → 安裝正式版 → 匯入備份。
- 第一次從 debug 版換成正式簽章版：先備份 → 解除安裝 → 安裝正式版 → 匯入備份（只需一次）。

## 版本紀錄

### v0.19.0 — 2026/12/24
- 共用模組升級：android-auto-backup 1.3.0、android-logkit 1.2.0（kit-add -Force，原檔未改）。桌面「App 備份位置」可以一次把這個 App 的備份改到統一資料夾；App 沒在跑時被叫起來備份不再失敗；「傳給 Claude」的 Log 跟著寫進同一個子資料夾
- 原因：倬要從桌面統一管理各 App 的備份位置（108 號 v0.24.0）

### v0.18.0 — 2026/12/19
- feat: 桌面儀表板一鍵備份：共用模組 android-auto-backup 1.1.0 → 1.2.0，新增 `tw.hoonsor.backup.BackupTriggerProvider`（authority `${applicationId}.hoonsorbackup`，受 signature 權限 `tw.hoonsor.permission.AGENT` 保護），同簽章的桌面 App 可用 `ContentResolver.call` 的 `run`／`status` 叫鬧鐘立即備份、讀回上次備份狀態。AutoBackup.java、BackupJobService.java 與模組相同未改
- chore: `.hoonsor-kit.json` 補記 android-auto-backup 三個檔案的雜湊（原本是空的，`kit-add -Update` 會因此什麼都不複製）

### v0.17.0 — 2026/12/13
- feat: 從行事曆匯入提醒鬧鐘：鬧鐘頁標題列的日曆圖示開啟。讀手機行事曆（`CalendarContract.Instances`，只在本機、不連網、不寫入），範圍「接下來 7 天／30 天／自訂日期區間」，可選要看哪些行事曆；只列有時間的事件（排除整日事件、取消的事件、Tasks／工作類行事曆）。倬自己勾選，上方預設「開始前多久響」（準時、5／10／15／30 分、1／2 小時、自訂 0–2880 分），每個事件可個別改；確定後每個事件建一個一次性鬧鐘（提醒文字「標題 · HH:mm 開始」、響完自動刪除），響鈴時間已過的不建立並列出。已匯入的標示「已匯入 · 幾點響」，可「改時間」（改提前多久）或「取消提醒」。原因：倬要把特定重要會議轉成提醒，不是全部匯入
- feat: 事件改期同步：鬧鐘記住事件 id 與那一次的開始時間；開 App 時、每天一次（JobScheduler 週期工作）、行事曆變更時（JobScheduler 內容觸發，App 沒開也會跑）檢查。事件改時間→鬧鐘跟著改（提前量不變）；重複事件「只改這一次」→跟到例外事件；改標題→提醒文字跟著改（手動改過的不動）；事件不見→停用並標「事件已刪除」，事件又出現自動恢復（避免同步暫時讀不到時誤刪）；讀不到行事曆時不改任何鬧鐘。全部寫進 Log（只記 id，不記標題）
- feat: 行事曆提醒只在事件那一天響：錯過（關機、事件改到更早）就不再響，不會像一般單次鬧鐘拖到隔天（`NextTrigger.nextRegular`）
- feat: READ_CALENDAR 權限：被拒時說明原因並可重新要求；拒絕兩次（系統不再詢問）改成「開啟 App 設定」
- feat(agent): 新增動作 `calendar_import_open`（risk read，選填 range week／month）：回 NEEDS_UI＋leavesApp，由語音總控開畫面；不回傳行事曆內容。相容檢查通過
- change: 編輯面板改了行事曆提醒的時間或日期→重新算提前量；改成重複→不再跟行事曆連動
- chore: 資料庫 v8 → v9（alarms 新增 calEventId、calBegin、calLeadMin、calTitle、calMissing）；備份檔加入這些欄位
- test: CalendarImportTest（17 項：篩選整日／工作／取消／隱藏、提前時間與跨午夜、已過不建立、改提前、只在當天響、事件改時間／改到別天／例外事件／單次被刪／事件刪除與恢復、標題同步、只同步未過期）
- 模擬器實測（VHTest）：權限拒絕兩次→開啟 App 設定→允許後自動載入；7 天／30 天／自訂區間、隱藏行事曆；個別提前 30 分（已過警告）與自訂 90 分；建立 2 個、略過 1 個；內容觸發 4 秒內同步改期、例外事件、刪除標示；改提前、取消提醒；語音總控用的 Intent 開 30 天；實際響鈴與停止後自動刪除

### v0.16.0 — 2026/12/06
- feat: 傳給 Claude（hoonsor-kit android-logkit 1.0.0 → 1.1.0）：設定頁「問題排查紀錄」第一顆主要按鈕「傳給 Claude」，把完整 Log 存成 `HoonsorAlarm-log-日期-時間.txt`，放在跟每日自動備份同一個資料夾（預設 `Documents/HoonsorBackup/HoonsorAlarm/`），Dropsync 同步後電腦上的 Claude 可直接讀，只留最近 5 份；「分享 Log」改次要按鈕；新增上傳狀態與資料夾說明、「自動傳給 Claude」開關（預設開：每天一次、閃退或沒有回應後下次打開）
- feat(agent): 新增語音動作 `log_upload`（上傳 Log，reversible，無參數，第 12 個動作；只新增不改既有，相容檢查通過）。對語音總控說「把鬧鐘的 Log 傳上去」；execute 在 SDK 背景執行緒，直接同步呼叫 `HLog.upload`，`timeoutMs` 15 秒
- 原因：倬要省掉「手機匯出 → 傳到電腦 → 貼給 Claude」

### v0.15.0 — 2026/12/05
- feat: 問題排查紀錄（hoonsor-kit android-logkit 1.0.0）：設定頁新增「問題排查紀錄」，可「分享 Log」「存成檔案」「清除」。記錄鬧鐘排程與取消（id＋時間，不記標籤）、AlarmReceiver 觸發（主排程／備援、延遲秒數）、響鈴前台服務啟停、響鈴開始與結束（毫秒）、音訊焦點要求結果與被搶、貪睡、停止、逾時、開機重排、精準鬧鐘權限不足、全螢幕通知被擋、Agent API 動作與結果碼、所有原本的錯誤紀錄。原因：倬懷疑早上 7 點鬧鐘響時把語音總控的播報中斷，需要精確的響鈴開始／結束與音訊焦點時間點對照
- feat: 自選備份資料夾（android-auto-backup 1.0.x → 1.1.0）：「每日自動備份」新增「選擇備份資料夾…」與「改回預設資料夾」，說明文字顯示目前資料夾；備份觸發、成功、略過、失敗都寫進 Log
- change: 原本的 `android.util.Log` 全部改成 HLog（同時鏡像到 logcat）
- 註：響鈴要求的音訊焦點是 `AUDIOFOCUS_GAIN_TRANSIENT`，正在播的語音總控播報會收到暫時失去焦點而暫停，響鈴結束放開焦點後才能繼續；這次只加記錄、沒有改行為，等實際 Log 對照後再決定要不要改

### v0.14.0 — 2026/11/14
- feat: 指定日期的一次性鬧鐘：「下週一九點開會」「這週五下午三點」「十一月二十號早上八點」只在那一天響一次，不再被當成每週重複或隔天就響。原因：倬要用語音總控說「請幫我設定下週一 9 點開會的一次性鬧鐘」
- feat: 日期換算集中在 `domain/DateWords`（一週從週一開始：週六說「下週一」是後天，週一說是七天後；M/D 沒說年份時已過就是明年），App 內語音與 Agent API 共用
- feat(agent): alarm_create 的 date 新增 this_mon…/next_mon…/next2_mon… 代號與 YYYY/MM/DD、M/D、中文「下週一」；repeat once 又給一天的 days 時當成最近那一天（保險：大腦把「下週一」填成 days）；回覆唸出「後天 11/16（一） 09:00」讓倬確認日期。alarm_update 新增 date（空字串＝取消），改成重複時自動取消日期；alarm_list 回傳 date。只新增選填參數，相容檢查通過，語音總控不用改程式
- feat: 編輯面板：只響一次的鬧鐘多一列「日期」，可「指定日期」（日曆選擇，今天以前不能選）或取消；標題顯示「後天 11/16（一） 響一次」；卡片顯示「一次性 · 11/16（一）」。選了星期（改成重複）時自動取消日期
- fix(voice): App 內語音「下週一九點開會」原本被當成「每週一」重複鬧鐘；現在「下週X／下下週X／這週X／幾月幾號／M/D」與「一次性＋單一星期」都是指定日期。「週一九點」「每週一」照舊是重複（語料不變）。AI 解析提示同步補上規則
- docs: AGENT_API.md 新增「指定日期（date）規則」；語音總控說明書「倬的鬧鐘」補上指定日期例句
- test: DateWordsTest（16 項：週的算法、月日跨年、API 日期格式、once＋days 保險、超過 15 天的排程、App 內語音）

### v0.13.0 — 2026/11/10
- feat: 每日自動備份到 Dropbox：套用共用模組 hoonsor-kit `android-auto-backup` v1.0.0（`tw/hoonsor/backup/` 的 AutoBackup.java、BackupJobService.java，未修改）。每天用 JobScheduler 把完整備份（backup.json＋響鈴圖片與自訂鈴聲）寫到手機的 `Documents/HoonsorBackup/HoonsorAlarm/HoonsorAlarm-yyyyMMdd-HHmm.zip`，倬用 Dropsync 同步到 Dropbox；內容沒變不另存，只留最近 7 份（只刪符合檔名格式的檔，手動存的 `HoonsorAlarm-backup-…zip` 不會被刪）。需要 Android 10 以上，更舊的手機設定頁會說明、不會當掉。原因：v0.9.0 移除了 WorkManager＋雲端 API 的自動備份，改用零依賴、不需登入的共用模組
- feat: 設定頁「備份與還原」新增「每日自動備份」開關（預設開）、上次備份狀態、「立即備份」按鈕與從自動備份還原的說明；還原沿用「從檔案匯入…」（合併／取代）
- change: 備份匯出核心新增 stable 模式（`BackupManager.writeForAutoBackup`）：自動備份不寫 `exportedAt`、zip 項目時間固定，資料沒變時雜湊相同才不會每天多存一份；手動匯出格式不變，匯入相容
- 來源：`backup/BackupManager.kt` 的 `HoonsorAlarmBackupSource`（appName "HoonsorAlarm"、zip；本 APP 沒有 lab flavor）；AndroidManifest 登記 meta-data 與 BackupJobService，沿用既有 RECEIVE_BOOT_COMPLETED（排程重開機後保留）；`AlarmApp.onCreate` 呼叫 `AutoBackup.ensureScheduled`
- test: AutoBackupTest（檔名、只認自己的檔、保留最新 7 份）、HoonsorAlarmBackupSourceTest（appName、extension、資料夾）

### v0.12.3 — 2026/10/27
- change: 鬧鐘與計時器卡片改用專用色 `C.card`（#1B2130）、`C.cardBorder`（#3A4359）、展開中 `C.cardOpen`（#242B3D）；群組卡片框線改用群組色 55%（原 28%）。原因：倬反映卡片底色（#161A23）與背景（#0E1117）太像、框線（#232836）幾乎看不到，分不出卡片範圍。對話框等其他使用 `C.surface` 的地方不變
- feat: 計時器排序新增「進行中 → 未開始」（響鈴中 → 進行中 → 暫停在中途 → 未開始，同類依剩餘時間短到長），放在排序選單第一個。順序抽成 `domain/TimerOrder`，新增 TimerOrderTest
- 模擬器實測：修改前後截圖比對卡片邊界、排序結果正確

### v0.12.2 — 2026/10/26
- feat: 計時器的分、秒滾輪頭尾相接（00 上面是 59、59 下面是 00），時滾輪維持 0–99 不循環。新增與編輯計時器都適用。原因：倬反映要從 00 調到 59 得整個滑到底
- 做法：循環滾輪用重複 1000 圈的清單模擬，從中間那圈開始，實際滑不到盡頭；外部改值（預設時長、+N 分）時捲到最近的那一圈，59 → 00 只往下一格。索引計算抽成 `domain/WheelMath`，新增 WheelMathTest；模擬器實測向上、向下拖曳與預設鈕都正確

### v0.12.1 — 2026/10/25
- change: 計時器卡片高度 208dp → 184dp；響鈴列與總時長列改為一行。原因：v0.12.0 起響鈴時刻只到時:分、未開始不顯示，原本為兩行預留的空間變成空白。模擬器實測：提醒一行時進度條上方約留 23dp，提醒兩行時約 7dp
- change: 卡片最下面一行：一次性的顯示「一次性 · 共 X」，其他照舊「狀態 · 共 X」（有響鈴時刻時狀態已看得出來）
- fix: 一打開計時器頁就停在「新增計時器」表單、卡片被捲到上方看不到。原因：畫面第一次用空清單畫出，資料讀進來後卡片插在表單上方，清單卻固定在表單的位置。改為資料讀到後才畫清單

### v0.12.0 — 2026/10/25
- feat: 一次性鬧鐘與計時器：響完（按停止或響太久自動停止）自動刪除，貪睡時不刪。只響一次的鬧鐘在編輯面板打開「一次性」，計時器在新增表單與編輯視窗打開；卡片標示「一次性」。原因：語音總控會常常新增臨時的鬧鐘與計時器，響完留著只會越積越多
- feat: Hoonsor Agent API（語音總控介接）：11 個動作（查詢／新增／修改／開關／略過／刪除鬧鐘、開關群組、查詢／開始／控制／刪除計時器），設定頁「API 測試台」，可靠度頁顯示語音總控安裝與簽章狀態。alarm_create、alarm_update、timer_start 新增選填參數 `auto_delete`；**沒給時，單次鬧鐘與計時器預設一次性**，重複鬧鐘一律保留。原因：倬要求語音總控新增的預設都是一次性，說「固定」「重複」「常駐」才保留。只新增選填參數，相容檢查通過，不需要改語音總控的程式
- feat: 計時器編輯視窗新增「−1 分」「−5 分」「−10 分」「−30 分」「−1 時」（減到不足 1 秒時停在 1 秒）
- change: 計時器卡片：還沒開始的不顯示響鈴時刻；開始倒數後只顯示到時:分。編輯視窗的「目前預計／儲存的話…響鈴」也只到時:分（新增計時器表單仍顯示到秒）
- chore: 資料庫 v7 → v8（alarms、timers 新增 autoDelete 欄位，預設 0）；備份檔加入 autoDelete
- test: auto_delete 為選填參數、只有單次鬧鐘會響完刪除
- docs: 新增 docs/AGENT_API.md；語音總控說明書（APK-VoiceHub docs/manual/MANUAL.md）「倬的鬧鐘」一章改寫為全部 11 個動作與一次性規則

### v0.11.0 — 2026/10/17
- feat: App 內自我更新：每天開啟時檢查 GitHub 最新正式版，設定頁新增「App 更新」卡片可手動檢查；確認後下載 APK 到快取目錄，用 PackageInstaller 安裝，未允許「安裝不明應用程式」時引導到設定頁。網路錯誤一律安靜略過，不影響響鈴
- feat: GitHub Actions 自動編譯：推送 vX.Y.Z tag 發布正式 Release（HoonsorAlarm-vX.Y.Z.apk），推送 main 更新 latest 測試版；簽章改讀共用金鑰 hoonsor-release.jks 的環境變數，沒有時退回 debug
- fix(voice): 語料測試修正 VoiceParser（多個星期、一刻、晚間、鐘頭、結尾的半、沒說時段的 1–6 點當下午）
- test: 版本比較與 Release 解析單元測試

### v0.10.4 — 2026/10/16
- feat: 刪除計時器（卡片刪除鈕或多選刪除）後顯示約 10 秒的「復原」提示；復原後執行中的照原本響鈴時刻繼續
- fix: 滾輪要等完全停下才回報數值，滾輪還在減速時按「儲存」「儲存並開始」「開始」會存到舊值；兩個滾輪同時更新時後者會用舊值蓋掉前者。改為中間那格一換就回報，程式自動捲動時不回報
- fix: 執行中的計時器調整時間：轉滾輪＝儲存後剩下滾輪上的時間（看到幾分就是幾分）；只按「+N 分」＝在目前實際剩餘時間上加。視窗顯示即時的「目前剩下」
- fix: 計時器響完後回到原本設定的時長（不再停在 0 秒並跑到排序最上方）；舊版留下的「已完成」計時器開啟時自動回復。響鈴中又編輯並開始的計時器，停止響鈴時不會被蓋掉
- change: 未開始（完整時長、暫停中）的計時器狀態顯示「未開始」

### v0.10.3 — 2026/10/14
- fix: 計時器「編輯」按儲存沒有效果（執行中改時間、暫停中只儲存／儲存並開始都受影響）。原因：寫入資料庫的協程掛在對話框自己的 rememberCoroutineScope 上，按儲存時對話框關閉、scope 被取消，資料庫寫入跑到一半就被中斷。改用 App 層級的 Graph.appScope 執行寫入
- test: 抽出 TimerEdit 純計算（增減量、套用後剩餘時間），新增 TimerEditTest

### v0.10.2 — 2026/10/13
- fix: 計時器實際響鈴與預定時間不一致：編輯視窗以「打開當下的剩餘時間」為準，按「儲存」會把視窗開著的時間平白加回去（變晚）；視窗裡的「改完後幾點響」又會隨停留時間往後漂移，按「取消」後實際比看到的早（提早）。改為執行中的計時器以「增減量」調整響鈴時刻，沒改時間只改提醒時完全不動排程，提示改為固定的響鈴時刻

### v0.10.1 — 2026/10/12
- change: 只響一次的鬧鐘不能「略過下次」：編輯面板改顯示說明，多選時只略過重複鬧鐘（全是單次鬧鐘時按鈕停用），排程也忽略單次鬧鐘的略過資料

### v0.10.0 — 2026/10/12
- feat: 鬧鐘「略過下次」：編輯面板與多選操作列皆可使用，只跳過下一次正常響鈴（同時取消進行中的貪睡），之後照常；可取消略過
- feat: 被略過的卡片以洋紅色外框＋「略過下次」標籤標示；編輯面板顯示被略過的日期時間
- fix: 下次響鈴計算往後找 15 天，每週一次的鬧鐘略過後可正確跳到兩週後
- chore: 資料庫 v6 → v7 migration；NextTrigger 略過下次單元測試

### v0.9.0 — 2026/10/11
- feat: 點計時器卡片可編輯剩下的時間與提醒（時／分／秒滾輪、+1/+5/+10/+30 分、+1 時、自訂增加分鐘），即時顯示響鈴時刻；「重設」仍回到最初建立的時長
- feat: 新增計時器改用上下滑動滾輪，保留預設時長與數字鍵盤，並顯示「現在開始的話幾點響」
- change: 計時器卡片加高（208dp），提醒與響鈴時刻可換行，按鈕 36dp 完整顯示
- feat: 備份新增「分享備份檔」（系統分享選單：LINE、Dropbox、雲端硬碟…），保留「儲存到檔案」「從檔案匯入」
- remove: 移除 Dropbox／Google 雲端硬碟同步與每日自動備份（連同 WorkManager、play-services-auth 相依）；保留 Android 系統備份

### v0.8.0 — 2026/10/11
- feat: 手動匯出／匯入備份（zip：backup.json＋可選圖片與鈴聲），匯入可選合併或取代；可直接存到雲端硬碟／Dropbox
- feat: Android 系統自動備份規則（資料庫、設定、圖片、鈴聲；不含語音快取），支援換機傳輸
- feat: 每日自動備份（WorkManager）到「下載/HoonsorAlarm」，保留最近 N 份
- feat: 自動備份同時上傳 Dropbox（PKCE、App folder）或 Google 雲端硬碟（drive.file），可從雲端列出備份並還原
- chore: 新增 WorkManager 2.10.0、play-services-auth 21.3.0；啟用 BuildConfig

### v0.7.2 — 2026/10/11
- feat: 計時器卡片新增「停止」（停下並回到完整時長），執行中與暫停在中途時顯示；刪除鈕常駐
- feat: 計時器多選操作列新增「全部重設」

### v0.7.1 — 2026/10/11
- feat: 計時器卡片顯示幾點響鈴（執行中＝實際響鈴時刻，暫停中＝按繼續後的時刻，跨日標示「明天」）
- change: 計時器卡片縮小：主要數字 28→23sp、按鈕 40→32dp、卡片高度 156→140dp

### v0.7.0 — 2026/10/11
- feat: 計時器改為兩欄卡片，與鬧鐘總覽一致
- feat: 計時器排序：剩餘時間、建立時間（升冪／降冪）、名稱，記住選擇
- feat: 計時器長按多選：批次移到群組（含新群組）、暫停、繼續、刪除、全選
- feat: 群組底色：鬧鐘與計時器群組自動配不同顏色（含 AI 建立的群組），群組選單可「變更顏色」，群組內卡片同色淡底
- feat: 計時器頁新增「語音」按鈕；從計時器頁說「十分鐘」「十二分鐘煮麵」直接建立計時器
- chore: 資料庫 v5 → v6 migration

### v0.6.0 — 2026/10/11
- feat: 純震動鬧鐘：響鈴方式新增「僅震動」，不出聲、不打斷音樂，卡片顯示震動圖示
- feat: 計時器群組：可展開／收合、重新命名、刪除；群組開關＝暫停／繼續群組內計時器；新增時可選群組，卡片可移動群組
- change: 自訂時長鍵盤改為可點選「時／分／秒」欄位輸入，新增「+1 時」等快捷鍵；新增計時器一律顯示時:分:秒
- feat: 語音建立群組：建立鬧鐘／計時器群組、放進新群組、移動鬧鐘、開關群組（MiniMax M3 與離線解析都支援）
- fix: MiniMax 聲音清單改用國際版官方聲音，修正「Lyrical Voice」誤標為女聲（實為男聲）
- chore: 資料庫 v4 → v5 migration

### v0.5.0 — 2026/10/11
- fix: 語音播報太小聲：語音不再跟著鈴聲從低音量漸強，一律以鬧鐘全音量播放
- feat: 設定頁「語音增幅」0–15 dB（預設 +8 dB，LoudnessEnhancer），改了不必重新產生語音
- change: 手機內建 TTS 改為先轉成音檔再播放，和雲端語音一樣可增幅；試聽也套用增幅

### v0.4.0 — 2026/10/11
- feat: 立即測試：編輯面板「測試」用該鬧鐘實際設定試響；可靠度頁「鈴聲」「語音播報」立即測試（測試不更動資料）
- feat: 「單次語音，之後播放鈴聲」選項（預設開啟），念一次提醒後改播鈴聲
- feat: 選取模式長按已選卡片，卡片收合成一疊跟著手指，拖曳到底部群組放置區即可分群（含未分組、新群組）
- fix: 語音辨識代碼 12（不支援此語言）：自動依序嘗試 Google App／Google 語音服務／手機預設服務與 zh-TW、cmn-Hant-TW、預設語言，全部失敗改開系統語音輸入畫面
- chore: 資料庫 v3 → v4 migration

### v0.3.0 — 2026/10/11
- feat: 個別鬧鐘音量（10–100%，響鈴時暫時調整手機鬧鐘音量並自動還原）與震動開關
- feat: 響鈴方式「語音念出提醒」：取代鈴聲，循環念出（可先念時間）
- feat: 語音引擎：手機內建 TTS（免費離線）／MiniMax 雲端語音（儲存時預先產生並快取在手機，響鈴不需網路）；失敗依序退回內建語音、鈴聲
- feat: 設定頁「語音播報」區塊：引擎、聲音、模型、語速、先念時間、試聽、重新產生
- change: 重複快選改為縮小的「平日」「週末」切換鈕（兩顆都按＝每天），移除「一三五」「每天」
- chore: 資料庫 v2 → v3 migration

### v0.2.0 — 2026/10/10
- feat: 鬧鐘群組（可展開／收合、群組總開關暫停後恢復各自狀態、重新命名、刪除時鬧鐘移到未分組）
- feat: 選取模式新增「移到群組」；編輯面板可選群組、建立新群組
- feat: 自訂鈴聲：鬧鐘預設、計時器、個別鬧鐘；可選系統鈴聲或匯入 mp3（複製到 App 內部），無法播放時自動退回系統鈴聲
- feat: 計時器數字鍵盤，可輸入任意時:分:秒，記住上次時長
- feat: MiniMax M3 語音解析（OpenAI 相容 API、Keystore 加密 API key、測試連線、失敗自動改用離線解析）；支援新增、計時、修改既有鬧鐘、一句多個動作
- feat: 語音辨識結果可直接修改文字重新解析
- fix: 鬧鐘卡片固定高度，提醒只顯示一行；修正複製後「副本」標籤換行導致卡片變高
- chore: 資料庫 v1 → v2 migration（既有鬧鐘保留）

### v0.1.0 — 2026/10/09
- feat: 可靠度核心（setAlarmClock 主排程 + 60 秒備援、triggerAt 去重、系統事件全量重排）
- feat: 鬧鐘兩欄網格、底部編輯面板、星期切換與快速套用、提醒文字、複製
- feat: 長按選取模式（批次複製、啟用/停用、刪除＋復原）
- feat: 響鈴前景服務（鬧鐘音量通道、漸強、震動、10 分鐘逾時）與鎖屏全螢幕響鈴畫面
- feat: 響鈴圖片（每個鬧鐘或全域預設），滿版顯示＋橢圓/方形暗角，強度可調
- feat: 倒數計時（多個同時、暫停/繼續/重設、跨重新開機）
- feat: 碼錶（分段、最快/最慢，關閉 App 仍持續計時）
- feat: 響鈴可靠度檢查頁與測試響鈴
- feat: 語音建立（Android 語音辨識 + 離線規則解析、時間歧義確認）
- feat: 支援 ACTION_SET_ALARM / ACTION_SET_TIMER
- test: NextTrigger 與 VoiceParser 單元測試

## 待辦

- [ ] v0.17.0 實機驗證（OPPO Reno 14F，要倬的 Google 帳號與真實行事曆）：①第一次開「從行事曆匯入」允許權限，Google 行事曆的事件都列出、整日事件與 Google 工作沒列出、行事曆清單正確 ②勾 1–2 個重要會議建立提醒，到時間準時響 ③在 Google 行事曆（電腦或手機）把其中一個會議改時間，等手機同步後（App 不用開）鬧鐘跟著改；刪掉一個，鬧鐘標「事件已刪除」④ColorOS 強制停止或隔夜後，開 App 仍會同步 ⑤語音總控說「打開行事曆提醒」能開到畫面
- [ ] v0.16.0 待實機驗證：按「傳給 Claude」後，備份資料夾出現 `HoonsorAlarm-log-…txt` 並同步到 Dropbox
- [ ] v0.16.0 待實機驗證：對語音總控說「把鬧鐘的 Log 傳上去」能成功並回報

- [ ] v0.15.0 實機驗證（模擬器不驗）：①設定頁「選擇備份資料夾…」實際選取一個資料夾 → 「立即備份」檔案出現在該資料夾 → 「改回預設資料夾」（模擬器選資料夾會讓 System UI ANR）②「問題排查紀錄 › 存成檔案」存到下載資料夾 ③「分享 Log」傳到 LINE／雲端硬碟 ④早上 7 點鬧鐘響後匯出 Log，對照語音總控的 Log 看「開始響鈴」「要求音訊焦點」「放開音訊焦點」與播報中斷的時間
- [ ] v0.14.0 實機驗證：語音總控說「設定下週一九點開會的一次性鬧鐘」→ 卡片顯示一次性 · 下週一日期；編輯面板指定／取消日期；改成重複後日期消失
- [ ] v0.13.0 實機驗證：設定頁「立即備份」在 `Documents/HoonsorBackup/HoonsorAlarm/` 產生 zip、內容沒變再按不另存（自動排程）、Dropsync 同步到 Dropbox、用「從檔案匯入…」選該檔還原（含圖片與鈴聲）、關閉開關後不再排程
- [ ] 倬執行 setup-hoonsor-signing.ps1 寫入 SIGNING_* Secrets，再推 v0.11.0 tag
- [ ] v0.11.0 實機驗證：手機改裝正式簽章版（備份→解除安裝→安裝→還原）、App 內更新完整流程、Obtainium 追蹤
- [x] v0.1.0 已在 OPPO Reno 14F 實機編譯安裝
- [ ] v0.2.0 實機驗證：資料庫升級、群組、自訂 mp3 鈴聲、M3 解析
- [ ] v0.3.0 實機驗證：個別音量還原、內建 TTS、MiniMax 語音快取
- [ ] v0.4.0 實機驗證：語音辨識、拖曳分群組、立即測試
- [ ] v0.5.0 實機驗證：語音音量、增幅是否破音
- [ ] v0.6.0 實機驗證：純震動、計時器群組、語音建立群組
- [ ] v0.7.0 實機驗證：計時器兩欄、排序、多選、群組顏色
- [ ] v0.9.0 實機驗證：計時器滾輪與編輯、分享備份檔、匯入合併／取代
- [ ] v0.10.0 實機驗證：略過下次（單一、批次、取消）
- [ ] 評估加入 Gemini TTS（確認免費額度後）
- [ ] 群組排序（拖曳調整順序）
- [ ] Kotlin / AGP / KSP 版本一次對齊升級
- [ ] 「正在聆聽」畫面的聲波動畫
- [ ] 桌面小工具（顯示下一個鬧鐘）

## 交接紀錄

### 2026/12/28／電腦 A（v0.19.1 備份模組 1.4.0）
- 完成：共用模組 android-auto-backup 1.4.0：上一份備份檔不見時會重存（不再假成功）、備份資料夾被刪會重建、超過 7 天的舊備份自動刪但至少留最新 3 份。
- 原因：倬 2026-12-28 清空統一備份資料夾後按桌面一鍵備份，顯示 15 個完成但資料夾只有 5 個 App 有檔案：舊模組只比內容雜湊、不檢查上一份還在不在。
- 決定：清除規則是倬選的「超過 7 天就刪，至少留最新 3 份」（上限仍是 7 份）；不全刪是因為很少改資料的 App 會一份都不剩。
- 驗證：模擬器（桌面 debug 版）重現舊版假成功，1.4.0 在「資料夾清空／子資料夾被刪／選的資料夾整個被刪」都會重存，過期清除只動自己的檔；單元測試與編譯由 CI 跑。未驗證：OPPO 實機。
- 下一步：倬更新後在桌面按一次一鍵備份，確認每個 App 的子資料夾都有檔案。

### 2026-12-24／電腦 A（v0.19.0 共用模組升級，由 108 號桌面對話處理）
- 完成：共用模組升級：android-auto-backup 1.3.0、android-logkit 1.2.0（kit-add -Force，原檔未改）。桌面「App 備份位置」可以一次把這個 App 的備份改到統一資料夾；App 沒在跑時被叫起來備份不再失敗；「傳給 Claude」的 Log 跟著寫進同一個子資料夾
- 決定＋原因：次版本號＋1，沿用上次升模組的做法
- 驗證：本機單元測試 139 項全過、正式版編譯通過（版號調整前跑的，版號改後由 CI 再跑）；桌面叫它換位置的流程用待辦在模擬器驗過，這個 App 本身沒個別實測
- 未完成／下一步：實機確認：桌面設定 › App 備份位置，選統一資料夾、勾選這個 App、按「改到統一資料夾」，這一列變成 ✓
- 環境：用工作樹從 origin/main 開 kit/backup-1.3.0 分支合併，沒動到其他分支；合併前標籤 pre-merge-v0.19.0

### 2026-12-19 — 電腦 A（Claude 子代理，分支 `feat/v0.18.0-backup-trigger`）
- 完成：升 android-auto-backup 1.2.0，讓桌面儀表板一鍵叫鬧鐘備份；AndroidManifest 登記 BackupTriggerProvider（沿用既有的 `tw.hoonsor.permission.AGENT` 宣告，沒另加 permission）；版本 v0.18.0（versionCode 27）；README 自動備份段落補一句
- 驗證：見版本紀錄下方與本筆「環境注意」；實機一鍵備份要等桌面 v0.22.0 裝上後驗證
- 決定＋原因：`kit-add -Update` 因 `.hoonsor-kit.json` 沒有檔案雜湊而略過全部檔案，改用一般安裝模式（既有兩檔內容相同→只記雜湊，新檔複製），檔案位置都在 `app/src/main/java/tw/hoonsor/backup/`
- 放棄：無
- 未完成：正式 tag `v0.18.0`（與 v0.17.0 一樣等倬同意）；實機驗證桌面儀表板按「一鍵備份」後 `Documents/HoonsorBackup/HoonsorAlarm/` 出現新檔
- 下一步：倬同意後 push `v0.18.0` tag 發版 → 裝桌面 v0.22.0 實測一鍵備份
- 環境注意：沒有新增環境變數或套件

### 2026-12-13 — 電腦 A（Claude 子對話，worktree `D:\dev\wt\HoonsorAlarm-calendar`，分支 `feat/calendar-import`）
- 完成：v0.17.0 從行事曆匯入提醒鬧鐘（versionCode 26）。單元測試 139 項全過、assembleDebug 成功、Agent 相容檢查通過；模擬器 VHTest（port 5556）實測項目見版本紀錄
- 決定＋原因：
  - 做在鬧鐘 APP、不做在語音總控：鬧鐘資料、響鈴可靠度、改期同步都屬鬧鐘；語音總控只需開畫面（`calendar_import_open`）
  - 連結欄位直接加在 alarms（不另開資料表）：一個提醒＝一個鬧鐘，排程、刪除、備份都沿用既有流程
  - 事件被刪除時「停用＋標示」而不是直接刪：Google 帳號重新同步時行事曆可能暫時是空的，直接刪會誤刪；事件再出現自動恢復
  - 行事曆變更用 JobScheduler 內容觸發，不用常駐 ContentObserver：App 沒在執行也會被叫起來，ColorOS 不會因常駐服務耗電；內容觸發的工作不能開機保留，所以每次 App 啟動（`AlarmApp.onCreate`）重排
  - 行事曆提醒錯過就不響（不拖到隔天）：會議提醒隔天響沒有意義
  - Agent 動作只開畫面、不回傳事件：行事曆可能有學校公務，語音總控會把結果送雲端 AI（AI-PROFILE §4）
  - Log 只記鬧鐘 id 與事件 id，不記標題
- 放棄：一次全部匯入（倬要自己挑）；用 Google Calendar API（要登入、連網，且公務內容不該出手機）；事件不見就自動刪鬧鐘（誤刪風險）
- 未完成：正式 tag `v0.17.0` 等倬同意；實機驗證（見待辦 v0.17.0）；語音總控說明書 `docs/manual/MANUAL.md` 要新增 `com.hoonsor.alarm:calendar_import_open` 一節（已交給語音總控主線，草稿在側對話筆記資料夾 `calendar-import.md`），沒補之前語音總控的每日說明書收錄檢查會失敗
- 下一步：倬同意後 push `v0.17.0` tag 發版 → 實機驗證 → 依結果調整
- 環境注意：本機 gradlew 要用 JDK 21（`$env:JAVA_HOME="C:\Users\hoonsor\.jdks\jbr-21.0.11"`，Android Studio 內建的 JBR 25 太新、系統 Java 8 太舊）；worktree 需要自己的 `local.properties`（已從主資料夾複製）；模擬器 VHTest 留有測試行事曆「倬（學校）」「家庭」「Tasks」與測試事件；沒有新增環境變數或套件

### 2026-12-05 — 電腦 A（Claude 子代理，worktree `D:\dev\wt\HoonsorAlarm-logkit`，分支 `feat/logkit-backup`）
- 完成：android-auto-backup 升 1.1.0（自選資料夾、logger）、安裝 android-logkit 1.0.0、設定頁「問題排查紀錄」卡片（`ui/settings/LogCard.kt`）、自動備份區塊加選資料夾、全 APP 記錄點，版本 v0.15.0（versionCode 24）。單元測試 117 項全過、assembleDebug 成功
- 決定＋原因：
  - 模組檔直接換成 1.1.0：專案的 AutoBackup.java／BackupJobService.java 跟模組 1.0.0 只差 lambda 與新功能，沒有專案自己的修改
  - 既有 `android.util.Log` 全部改 HLog（不是另外加一套）：HLog 會鏡像到 logcat，原本的 logcat 習慣不受影響，匯出時又都在
  - 音訊焦點只加 listener 記錄、不改 `GAIN_TRANSIENT`：要先看 Log 確認是不是鬧鐘造成語音總控中斷，再決定改法（例如改 `GAIN_TRANSIENT_MAY_DUCK`），避免動到「一定要響」的核心
  - Repository 的重排原因帶上鬧鐘 id 與時間（例如「新增鬧鐘#12 07:00」）：可靠度頁的「上次重排原因」也會顯示這個字串，資訊更多、不影響功能
- 放棄：另做 AGENTS.md（本 repo 原本沒有，Log 規則寫進 README「給接手的 AI」段落，避免只有一小段的新檔案）；在 Log 裡記鬧鐘標籤（個資風險，用 id 對照即可）
- 未完成：未 push、未合併 main、未打 tag；未在模擬器或實機驗證（主線會統一用模擬器驗證）
- 下一步：主線模擬器驗證 → 實機驗證（見待辦 v0.15.0）→ 合併 main（先打 `pre-merge-v0.15.0`）→ push main 與 `v0.15.0` tag
- 環境注意：worktree 需要自己的 `local.properties`（已從主資料夾複製）；沒有新增環境變數或套件

### 2026/11/10 — 電腦 A（Claude，worktree `D:\dev\HoonsorAlarm-backup`，分支 `feat/auto-backup`）
- 完成：套用共用模組 android-auto-backup（每日自動備份到 Documents/HoonsorBackup/HoonsorAlarm/，Dropsync 同步到 Dropbox），版本 v0.13.0（versionCode 22）。單元測試與 assembleDebug 通過
- 決定＋原因：
  - Source 呼叫既有匯出核心並一律包含圖片與鈴聲：使用者自訂的媒體只存在手機上，換機時最需要
  - 匯出核心加 stable 模式（不寫匯出時間、zip 項目時間固定）：不然每次內容雜湊都不同，模組「內容沒變不另存」會失效，每天都多一份
  - 檔名用模組的 `HoonsorAlarm-yyyyMMdd-HHmm.zip`，不用手動匯出的 `HoonsorAlarm-backup-…`：模組的 prune 只刪自己格式的檔，兩者互不干擾
  - 還原不另做按鈕，沿用「從檔案匯入…」：已有合併／取代與損毀保護
- 放棄：重新引入 WorkManager（v0.9.0 已移除，模組用 JobScheduler 零依賴即可）；在自動備份裡排除執行中計時器的剩餘時間（計時器在跑時才會讓內容不同，頂多多存一份，不值得改資料語意）
- 未完成：尚未 push、未合併 main、未打 tag、未發版；未實機驗證（見待辦 v0.13.0）
- 下一步：實機驗證後合併 main（合併前打 `pre-merge-v0.13.0`），push main 與 `v0.13.0` tag 發版；語音總控說明書（APK-VoiceHub docs/manual/MANUAL.md）「倬的鬧鐘」一章可補一句自動備份位置
- 環境注意：worktree 需要自己的 `local.properties`（已從原資料夾複製，被 .gitignore 忽略）；沒有新增環境變數或套件

### 2026-12-06 — 電腦 A（Claude 子代理，worktree `D:\dev\wt\HoonsorAlarm-logkit`，分支 `feat/log-upload`）
- 完成：android-logkit 升 1.1.0（HLog.java、HLogTest.kt 換成模組版；專案原本的 HLog.java 與模組 1.0.0 完全相同，沒有自己的改動要合併）；`ui/settings/LogCard.kt` 加「傳給 Claude」、上傳狀態、自動傳開關；語音動作 `log_upload`（AgentCatalog、AlarmAgent、AgentProvider.timeoutMs、docs/agent-manifest.json、docs/AGENT_API.md）；README 說明；版本 v0.16.0（versionCode 25）
- 決定＋原因：語音動作直接同步呼叫 `HLog.upload`，因為 execute 本來就在 SDK 背景執行緒；`timeoutMs` 給 15 秒；dryRun 只回說明不寫檔；語音裡的 APP 名稱用「鬧鐘」；分支從本機的 origin/main（8addb96，v0.15.0）開，因為當時 `git fetch` 連不上 github.com
- 放棄＋原因：沒有放棄既有方案
- 未完成：實機驗證（見待辦）；push、合併、tag 與發版由主線做；語音總控 MANUAL.md 由主線寫（中文名「倬的鬧鐘」，套件名 `com.hoonsor.alarm`）
- 下一步：主線確認 origin/main 是否有比 v0.15.0 更新的提交（有的話 rebase）→ 模擬器與實機驗證 → 合併發版
- 環境注意：沒有新增環境變數或套件；Dropsync 要同步備份資料夾
