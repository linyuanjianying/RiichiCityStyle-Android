package dev.riichistyle.manager;

/** Overlay chrome only. Never translate user input or rewrite a submitted report. */
enum OverlayText {
    EMPTY("请先输入复盘内容","請先輸入複盤內容","Analyze a hand or replay first.","先に手牌か牌譜を解析してください。"),
    PERMIT("允许显示复盘悬浮窗？","允許顯示複盤浮動視窗？","Allow the review overlay?","検討ウィンドウの表示を許可しますか？"),
    EXPLAIN("复盘文字将显示在其他应用上方，旁人也可能看到。只显示你提交的文字，不读取屏幕。请在系统设置中允许本应用显示在其他应用上层，返回后再次点击显示。可从窗口或通知停止。","複盤文字會顯示在其他應用程式上方，旁人也可能看到。只顯示你提交的文字，不讀取螢幕。請在系統設定中允許本程式顯示在其他應用程式上層，返回後再次點選顯示。可從視窗或通知停止。","Your review will appear over other apps and may be visible to others. Only the text you submit is shown. The screen is never read. Allow display over other apps in Settings, then return and tap Show overlay again. Stop it from the window or notification.","検討内容は他のアプリの上に表示され、周囲の人にも見える場合があります。送った文章だけを表示し、画面は読み取りません。設定で他のアプリの上に表示する権限を許可し、戻ってもう一度表示を押してください。ウィンドウまたは通知から停止できます。"),
    SETTINGS("前往设置","前往設定","Open settings","設定を開く"),
    SPECIAL("请在系统的特殊应用权限里允许悬浮窗","請在系統的特殊應用程式權限中允許浮動視窗","Allow display over other apps under Special app access.","設定の「特別なアプリアクセス」で他のアプリの上に表示する権限を許可してください。"),
    INVALID("报告不完整或超过 16384 字符，请重新分析","報告不完整或超過 16384 字元，請重新分析","Review incomplete or over 16,384 characters. Analyze again.","検討内容が不完全か16,384文字を超えています。再解析してください。"),
    FAILED("无法启动悬浮窗，请检查权限并在前台重试","無法啟動浮動視窗，請檢查權限並在前景重試","Check overlay and foreground service permissions and try again with the app open.","重ねて表示とフォアグラウンドサービスの権限を確認し、アプリを開いて再試行してください。"),
    STOP_HELP("请点击悬浮窗内的停止按钮","請點選浮動視窗內的停止按鈕","Tap Stop in the overlay.","ウィンドウ内の停止を押してください。"),
    CHANNEL("复盘悬浮窗","複盤浮動視窗","Review overlay","検討ウィンドウ"),
    NOTIFICATION("正在显示复盘文字 · 点此停止","正在顯示複盤文字 · 點此停止","Showing your review. Tap to stop.","検討内容を表示中。タップで停止します。"),
    HIDDEN_NOTICE("窗口已隐藏，点此停止服务。可在助手页恢复把手。","視窗已隱藏，點此停止服務。可在助手頁恢復把手。","Overlay hidden. Tap to stop, or restore the handle in Assistant.","非表示中。タップで停止します。アシスタントでハンドルを再表示できます。"),
    NO_NOTIFICATIONS("通知未开启，可从助手页停止","通知未開啟，可從助手頁停止","Notifications are off. Stop the overlay in Assistant.","通知はオフです。アシスタントから停止できます。"),
    STOP("停止","停止","Stop","停止"), REPORT("报告","報告","Report","結果"), CONTROLS("控制","控制","Control","操作"), ADJUST("调节","調節","Adjust","調整"), STATUS("状态","狀態","Status","状態"),
    HINTS("推荐与番点","推薦與番點","Hints and scoring","候補と翻"),
    HINT_HELP("关闭后只显示实战记录。完整分析保留在复盘页。","關閉後只顯示實戰記錄。完整分析保留在複盤頁。","Turn off to see only the record here. The full analysis stays in Review.","オフにすると実戦記録のみ表示します。検討画面には解析結果が残ります。"),
    TIMER("定时关闭悬浮窗","定時關閉浮動視窗","Overlay timer","終了タイマー"),
    MINIMUM("请设置至少 1 分钟","請設定至少 1 分鐘","Choose at least one minute.","1分以上に設定してください。"),
    CANCEL_TIMER("取消定时","取消定時","Cancel timer","解除"),
    TIMER_HELP("计时中请先取消再改时长。到点仅关闭此窗口。","計時中請先取消再改時長。到時只關閉此視窗。","Cancel before changing the duration. Only this window closes when time runs out.","時間を変更するには先に解除してください。時間が来るとこのウィンドウだけが閉じます。"),
    APPEARANCE("窗口外观","視窗外觀","Appearance","外観"), RESET("恢复默认外观和位置","還原預設外觀和位置","Reset size, opacity and position","外観と位置をリセット"),
    HIDE_HANDLE("收起时隐藏把手","收起時隱藏把手","Hide handle when collapsed","折りたたみ時にハンドルを隠す"),
    HANDLE_HELP("隐藏后不占用触摸区域。在助手页关闭此开关可找回把手。","隱藏後不佔用觸控區域。在助手頁關閉此開關可找回把手。","When hidden, the handle takes no taps. Turn this off in Assistant to bring it back.","非表示中はタッチを受け付けません。アシスタント画面でオフにすると再表示できます。"),
    HIDDEN("已隐藏 · 在助手页恢复","已隱藏 · 在助手頁恢復","Hidden · Restore in Assistant","非表示 · アシスタントで再表示"),
    DRAG_HELP("点按切换宽度，拖动滑块调整背景。拖动标题栏可吸附到两侧，位置自动保存。","點選切換寬度，拖動滑桿調整背景。拖動標題列可吸附到兩側，位置自動儲存。","Tap to change width. Slide to adjust the background. Drag the title bar to dock on either side. The position is saved.","タップで幅を、スライダーで背景を調整できます。タイトルをドラッグすると左右の端に吸着し、位置が保存されます。"),
    WINDOW_STATUS("窗口状态","視窗狀態","Window status","ウィンドウの状態"),
    REPORT_HELP("在复盘页可开启同步。更新报告不会重置倒计时。","在複盤頁可開啟同步。更新報告不會重設倒數計時。","Enable sync in Review. Updates keep the timer running.","検討画面で同期を有効にできます。更新してもタイマーは継続します。"),
    HOURS("小时","小時","h","時間"), MINUTES("分钟","分鐘","min","分"),
    LESS_H("减少小时","減少小時","Decrease hours","時間を減らす"), MORE_H("增加小时","增加小時","Increase hours","時間を増やす"),
    LESS_M("减少分钟","減少分鐘","Decrease minutes","分を減らす"), MORE_M("增加分钟","增加分鐘","Increase minutes","分を増やす"),
    RUNNING("计时中","計時中","Running","計測中"), START("开始计时","開始計時","Start timer","開始"), OFF("未开启","未開啟","Off","オフ"),
    EXPAND("复盘 ▸ 展开","複盤 ▸ 展開","Review ▸ Open","検討 ▸ 開く"), GRIP("⠿ 复盘 · 拖动或收起","⠿ 複盤 · 拖動或收起","⠿ Drag or collapse","⠿ 移動・折りたたみ"),
    WIDTH("窗口宽度","視窗寬度","Width","幅"), OPACITY("背景不透明度","背景不透明度","Opacity","背景の不透明度"), LEFT("左侧","左側","Left","左"), RIGHT("右侧","右側","Right","右"),
    REMAINING("剩余时间","剩餘時間","Time left","残り時間"), DOCK("吸附位置","吸附位置","Docked","固定位置"), LENGTH("报告长度","報告長度","Report length","結果の長さ"), CHARS("字符","字元","characters","文字");

    private final String[] translations;
    OverlayText(String zh,String tw,String en,String ja){translations=new String[]{zh,tw,en,ja};}
    String get(int lang){return translations[lang>=1 && lang<=4?lang-1:2];}
    static String remaining(int lang,OverlayState state,long now){
        return REMAINING.get(lang)+"  "+(state.active()?state.clock(now):OFF.get(lang));
    }
}
