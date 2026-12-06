package com.alanmaster.xread

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.rememberCoroutineScope
import com.alanmaster.xread.data.BackupManager
import com.alanmaster.xread.data.BackupPrefs
import com.alanmaster.xread.data.backupUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.LocalLibrary
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alanmaster.xread.data.Api
import com.alanmaster.xread.data.AudioPlaybackHolder
import com.alanmaster.xread.data.PlaybackService
import com.alanmaster.xread.data.Book
import com.alanmaster.xread.data.LibraryViewModel
import com.alanmaster.xread.data.NotificationChannels
import com.alanmaster.xread.data.OfflineRepo
import com.alanmaster.xread.data.ShelfGrouping
import com.alanmaster.xread.data.TtsController
import com.alanmaster.xread.ui.AudioFeedScreen
import com.alanmaster.xread.ui.AudioScreen
import com.alanmaster.xread.ui.AuthorScreen
import com.alanmaster.xread.ui.CategoryBooksScreen
import com.alanmaster.xread.ui.CategoryScreen
import com.alanmaster.xread.ui.DetailScreen
import com.alanmaster.xread.ui.DiscoverScreen
import com.alanmaster.xread.ui.FloatingNavBar
import com.alanmaster.xread.ui.FloatingNavItem
import com.alanmaster.xread.ui.DramaScreen
import com.alanmaster.xread.ui.DramaSwipeScreen
import com.alanmaster.xread.ui.ReviewScreen
import com.alanmaster.xread.ui.TocScreen
import com.alanmaster.xread.ui.MarksScreen
import com.alanmaster.xread.ui.ReaderScreen
import com.alanmaster.xread.ui.ReportScreen
import com.alanmaster.xread.ui.RankScreen
import com.alanmaster.xread.ui.SearchScreen
import com.alanmaster.xread.ui.SettingsSheet
import com.alanmaster.xread.ui.Space
import com.alanmaster.xread.ui.ShelfScreen
import com.alanmaster.xread.ui.ToolsPage
import com.alanmaster.xread.ui.ToolsScreen
import com.alanmaster.xread.ui.XReadTheme
import com.alanmaster.xread.ui.ZLibraryPage
import org.json.JSONObject

/** 底栏入口的 label，既当显示文字也当下标键，避免项数变化时点击错位。 */
private const val NAV_SHELF = "书架"
private const val NAV_DISCOVER = "发现"
private const val NAV_DRAMA = "短剧"
private const val NAV_ZLIBRARY = "Z-Library"
private const val NAV_TOOLS = "我的"

/** 底栏五个入口。图标与文字在这里定死，选中态只影响展开与配色。 */
private val mainNavItems = listOf(
    FloatingNavItem(Icons.Filled.LocalLibrary, "书架"),
    FloatingNavItem(Icons.Filled.Explore, "发现"),
    FloatingNavItem(Icons.Filled.Movie, "短剧"),
    FloatingNavItem(Icons.AutoMirrored.Filled.MenuBook, "Z-Library"),
    FloatingNavItem(Icons.Filled.Person, "我的"),
)

class MainActivity : ComponentActivity() {

    private lateinit var api: Api
    private lateinit var offline: OfflineRepo

    /**
     * 音量键翻页 Compose 的 onKeyEvent 拿不到被系统优先消费的音量键，只能在这里截。
     * 可见性与开关由 UI 侧写入 [com.alanmaster.xread.ui.ReaderPager.active]。
     */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (com.alanmaster.xread.ui.ReaderPager.active &&
            (event.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN ||
                event.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP)
        ) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                com.alanmaster.xread.ui.ReaderPager.page(
                    if (event.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN) 1 else -1)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** 权限结果只回调一次，用完即清，避免下一次请求被上一次的回调串台。 */
    private var notificationPermissionResult: ((Boolean) -> Unit)? = null

    private val notificationPermission =
        registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
            val callback = notificationPermissionResult
            notificationPermissionResult = null
            callback?.invoke(granted)
        }

    /** 通知权限当前是否可用；13 以下没有这个权限，恒为 true。 */
    fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    /**
     * Android 13 起通知需要运行时授权。
     * 未授权时播放本身不受影响，只是看不到通知栏控制条——所以这里不阻断播放。
     * [onResult] 用来让调用方知道最终结果 新章提醒开关如果被拒，
     * 界面还是「开」，通知却永远不会出现，必须给用户一句话。
     */
    fun requestNotificationPermissionIfNeeded(onResult: ((Boolean) -> Unit)? = null) {
        if (hasNotificationPermission()) {
            onResult?.invoke(true)
            return
        }
        notificationPermissionResult = onResult
        runCatching { notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
            .onFailure {
                notificationPermissionResult = null
                onResult?.invoke(false)
            }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        api = Api(this)
        offline = OfflineRepo.of(this)
        // 桌面小组件点进来时带着书 id 冷启动要直接落到那本书的阅读位置。
        widgetTarget.value = bookFromIntent(intent)
        // 尽早注入上下文 音频控制器需要它申请音频焦点（来电/其它播放器打断）
        AudioPlaybackHolder.install(this)
        // 渠道一次建齐：追更通知、朗读控制条的开关页都按渠道渲染，没建过就看不到。
        NotificationChannels.ensure(this)

        // 主流做法 ComponentActivity 的 OnBackPressedDispatcher（兼容预测式返回）
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val action = backAction
                android.util.Log.i("xread-back", "dispatcher: " + (action != null))
                if (action != null) action() else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        setContent {
            // 外壳主题（云台 / 墨白 × 明暗）在这里读一次，切换立即生效并落盘
            val themePrefs = com.alanmaster.xread.ui.rememberThemePrefs()
            XReadTheme(prefs = themePrefs.prefs) {
                SystemBarsSync()
                App(
                    api = api,
                    offline = offline,
                    widgetTarget = widgetTarget,
                    themePrefs = themePrefs,
                )
            }
        }
    }

    /**
     * 状态栏 / 导航栏 / 窗口底色跟着外壳令牌走。
     *
     * `res/values/styles.xml` 里写死的是上一版米色 `#F8F4EA`，换主题后会和内容对不上，
     * 深色模式里更是整条发亮，所以首帧合成后按当前令牌重刷一次。
     */
    @Composable
    private fun SystemBarsSync() {
        val tokens = com.alanmaster.xread.ui.LocalTokens.current
        val dark = com.alanmaster.xread.ui.LocalDark.current
        val view = androidx.compose.ui.platform.LocalView.current
        LaunchedEffect(tokens, dark) {
            val window = (view.context as? android.app.Activity)?.window ?: return@LaunchedEffect
            val bg = tokens.bg.toArgb()
            window.statusBarColor = bg
            window.navigationBarColor = bg
            window.decorView.setBackgroundColor(bg)
            val controller = androidx.core.view.WindowInsetsControllerCompat(window, window.decorView)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }

    /** 由 Compose 注入；为 null 时退回系统默认（结束 Activity）。 */
    @Volatile
    private var backAction: (() -> Unit)? = null

    fun setAppBackHandler(handler: (() -> Unit)?) { backAction = handler }

    /**
     * 桌面小组件要打开的那本书。
     *
     * 用 StateFlow 而不是普通字段 小组件在应用已在后台时点进来走的是
     * [onNewIntent]，那会儿 Compose 已经在跑了，字段改完没有重组通知。
     */
    private val widgetTarget = MutableStateFlow<Book?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        bookFromIntent(intent)?.let { widgetTarget.value = it }
    }

    override fun onResume() {
        super.onResume()
        // 回到前台顺手刷新小组件 进度可能是在别的入口改的。
        com.alanmaster.xread.ui.ReadingWidgetProvider.refresh(this)
    }

    override fun onDestroy() {
        super.onDestroy()
    }

    companion object {
        const val EXTRA_BOOK_ID = "com.alanmaster.xread.extra.BOOK_ID"
        const val EXTRA_BOOK_SOURCE = "com.alanmaster.xread.extra.BOOK_SOURCE"
        const val EXTRA_BOOK_TITLE = "com.alanmaster.xread.extra.BOOK_TITLE"
        const val EXTRA_BOOK_AUTHOR = "com.alanmaster.xread.extra.BOOK_AUTHOR"
    }
}

/** 从 Intent 里还原小组件要打开的书；没有带 id 就返回 null（正常启动）。 */
private fun bookFromIntent(intent: Intent?): Book? {
    val source = intent ?: return null
    val id = source.getStringExtra(MainActivity.EXTRA_BOOK_ID).orEmpty()
    if (id.isEmpty()) return null
    return Book(
        source = source.getStringExtra(MainActivity.EXTRA_BOOK_SOURCE).orEmpty().ifEmpty { "fanqie" },
        bookId = id,
        title = source.getStringExtra(MainActivity.EXTRA_BOOK_TITLE).orEmpty(),
        author = source.getStringExtra(MainActivity.EXTRA_BOOK_AUTHOR).orEmpty(),
    )
}

private sealed interface Screen {
    data object Shelf : Screen
    data object Discover : Screen
    data object Search : Screen
    data object Rank : Screen
    data class Detail(val book: Book) : Screen
    data object Reader : Screen
    data object Marks : Screen
    data object Tools : Screen
    data object ZLibrary : Screen
    data object Report : Screen
    data object Reviews : Screen
    data object Author : Screen
    data object Toc : Screen
    data object Audio : Screen
    data object AudioFeed : Screen
    data object Category : Screen
    data object CategoryBooks : Screen
    data object Drama : Screen
    data object DramaSwipe : Screen
}

@Composable
private fun App(
    api: Api,
    offline: OfflineRepo,
    widgetTarget: MutableStateFlow<Book?>,
    themePrefs: com.alanmaster.xread.ui.ThemePrefsState,
) {
    val vm: LibraryViewModel = viewModel(factory = LibraryViewModel.Factory(api, offline))
    val state by vm.state.collectAsStateWithLifecycle()
    // Compose 里要在所有 effect 之前拿到 Context 音频服务启动依赖它
    val hostContext = androidx.compose.ui.platform.LocalContext.current
    val download by vm.downloader.state.collectAsStateWithLifecycle()
    var screen by remember { mutableStateOf<Screen>(Screen.Shelf) }
    var mainTab by remember { mutableStateOf<Screen>(Screen.Shelf) }
    var readerFromShelf by remember { mutableStateOf(false) }
    /** 详情页是从阅读页点右上角进来的 返回时回正文，而不是把读者丢回书架。 */
    var detailFromReader by remember { mutableStateOf(false) }
    /**
     * 详情页的来路。榜单/分类/作者页点进去后返回要回原处——榜单是「挑书」的场景，
     * 回到主 tab 等于把刚选的榜种和分类全丢了。阅读页/详情页之间跳转不算新来路。
     */
    var detailOrigin by remember { mutableStateOf<Screen?>(null) }
    // 榜单滚动位置放在这里，从详情页返回时才能回到原来那一行
    val rankListState = rememberLazyListState()
    val openDetail: (Book) -> Unit = { b ->
        if (screen !is Screen.Detail && screen !is Screen.Reader) detailOrigin = screen
        vm.openBook(b)
        screen = Screen.Detail(b)
    }

    // 桌面小组件点进来 直接落到那本书的阅读位置（openBook 会按本地进度续读）。
    val widgetBook by widgetTarget.collectAsStateWithLifecycle()
    LaunchedEffect(widgetBook) {
        val b = widgetBook ?: return@LaunchedEffect
        readerFromShelf = true
        vm.openBook(b)
        screen = Screen.Reader
        widgetTarget.value = null
    }

    // 桌面「继续阅读」小组件跟着阅读进度走 换书或换章时刷一次。
    androidx.compose.runtime.LaunchedEffect(state.book?.bookId, state.currentChapterId) {
        com.alanmaster.xread.ui.ReadingWidgetProvider.refresh(hostContext)
    }

    var dramaSwipePage by rememberSaveable { mutableIntStateOf(0) }
    var dramaBackToSwipe by rememberSaveable { mutableStateOf(false) }
    // 通知权限只在进入界面时读一次，授权回来后再刷新；不必每次重组都查系统
    var notifyAllowed by remember {
        mutableStateOf((hostContext as? MainActivity)?.hasNotificationPermission() ?: true)
    }

    // 自动备份 目录授权一次长期有效，设置面板与启动检查共用同一份快照
    var backupUi by remember { mutableStateOf(backupUiState(hostContext)) }
    val backupScope = rememberCoroutineScope()
    // 本地 EPUB 导入 系统文件选择器只给临时读权限，选完立刻读成字节交给 ViewModel
    val importScope = rememberCoroutineScope()
    val epubPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importScope.launch {
                val picked = withContext(Dispatchers.IO) {
                    runCatching {
                        val name = hostContext.contentResolver
                            .query(uri, null, null, null, null)
                            ?.use { cursor ->
                                if (cursor.moveToFirst()) {
                                    cursor.getString(cursor.getColumnIndexOrThrow(android.provider.OpenableColumns.DISPLAY_NAME))
                                } else null
                            }
                            ?.takeIf { it.isNotBlank() }
                            ?: "本地电子书.epub"
                        name to hostContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    }.getOrNull()
                }
                val bytes = picked?.second
                if (bytes == null) vm.notify("读取文件失败，换一个 EPUB 再试") else vm.importLocalEpub(picked.first, bytes)
            }
        }
    }
    val backupDirPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            // 不持久化授权的话，进程一重启就写不进这个目录了。
            runCatching {
                hostContext.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            BackupPrefs.setTreeUri(hostContext, uri.toString())
            backupUi = backupUiState(hostContext)
        }
    }
    // 没有常驻后台进程，备份只能借启动这一次检查间隔；写盘几 KB，放 IO 不挡首屏。
    LaunchedEffect(Unit) {
        val done = withContext(Dispatchers.IO) {
            BackupManager.maybeAutoBackup(hostContext) { offline.backupJson() }
        }
        if (!done.isNullOrEmpty()) {
            backupUi = backupUiState(hostContext)
            vm.notify(done)
        }
    }
    // 应用没有开机广播接收器，闹钟靠每次启动重排一次；改时间也走这里
    LaunchedEffect(state.reminder) {
        val reminder = state.reminder
        if (reminder.enabled) {
            com.alanmaster.xread.data.ReminderScheduler.schedule(hostContext, reminder)
        }
    }
    LaunchedEffect(screen) {
        if (screen is Screen.Shelf || screen is Screen.Discover ||
            screen is Screen.ZLibrary || screen is Screen.Tools ||
            (screen is Screen.Drama && state.currentDrama == null)
        ) {
            mainTab = screen
        }
    }
    var showSettings by remember { mutableStateOf(false) }
    // 「我的」总览/子页；与 screen 一样用普通 remember，配置变更随 screen 一起回默认。
    var toolsPage by remember { mutableStateOf(ToolsPage.Overview) }
    // 听书页当前对应哪本书、从哪儿进来的。
    // 听书榜进听书时 state.book 是空的（openAudio 不动它），只靠 state.book
    // 会标题空白、返回键失效。
    var audioBook by remember { mutableStateOf<Book?>(null) }
    var audioFromFeed by remember { mutableStateOf(false) }
    // 从搜索页「听书」tab 进来的听书 没有详情页，返回键要回搜索页。
    var audioFromSearch by remember { mutableStateOf(false) }
    /** 分组对话框的目标 单本来自长按菜单，多本来自多选模式。 */
    var groupTargets by remember { mutableStateOf<List<Book>>(emptyList()) }
    var groupDraft by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var statsSnapshot by remember { mutableStateOf(JSONObject()) }
    var rulesSnapshot by remember { mutableStateOf(vm.rules()) }
    var ttsRate by remember { mutableStateOf(1f) }
    // 读完自动续下一章；用户手动停止后置 false
    var autoContinue by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // 进程级单例 离开阅读页/Activity 销毁都不能 shutdown，否则后台朗读立刻中断。
    val tts = remember { com.alanmaster.xread.data.TtsHolder.install(ctx) }
    // 正在朗读的段落下标；-1 表示未在朗读
    var ttsParagraph by remember { mutableStateOf(-1) }

    androidx.compose.runtime.DisposableEffect(Unit) {
        com.alanmaster.xread.data.TtsHolder.onParagraph = { idx ->
            ttsParagraph = idx
            vm.setParagraph(idx)
        }
        com.alanmaster.xread.data.TtsHolder.onChapterFinished = {
            android.util.Log.i("xread-tts", "autoContinue=$autoContinue")
            if (autoContinue) vm.nextChapter()
        }
        onDispose {
            // 只摘回调，不销毁引擎 后台朗读要继续
            com.alanmaster.xread.data.TtsHolder.onParagraph = null
            com.alanmaster.xread.data.TtsHolder.onChapterFinished = null
        }
    }
    // 状态以控制器为单一来源
    val ttsSpeaking by tts.speakingFlow.collectAsStateWithLifecycle()
    val ttsMessage by tts.messageFlow.collectAsStateWithLifecycle()

    // 新章提醒的闹钟跟着状态走 状态由 loadDownloadPolicy 在 IO 里读盘后写入，
    // 不在主线程做文件 IO，也不会因为启动顺序漏排。
    androidx.compose.runtime.LaunchedEffect(state.newChapterNotify) {
        if (state.newChapterNotify) com.alanmaster.xread.data.UpdateScheduler.schedule(hostContext)
        else com.alanmaster.xread.data.UpdateScheduler.cancel(hostContext)
    }

    // 短剧入口在设置里被关掉时，正停在短剧页的人要有一个去处：
    // 播放页退回发现页，别把一个已经没有入口的页面留在返回栈里。
    androidx.compose.runtime.LaunchedEffect(state.dramaEnabled) {
        if (!state.dramaEnabled) {
            if (screen is Screen.Drama || screen is Screen.DramaSwipe) screen = Screen.Discover
            if (state.shelfMediaType == "drama") vm.setShelfMediaType("all")
        }
    }

    // 热更新 进界面先读一次偏好，再过节流自动查一次（一天最多一次）。
    // 检查/下载都是 IO，状态由 updater 自己的 StateFlow 推送，不占主线程。
    val updater = remember { com.alanmaster.xread.data.AppUpdater(hostContext) }
    val updateState by updater.state.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(Unit) {
        updater.hydrate()
        updater.autoCheckOnLaunch()
    }
    // Toast 只负责「冒一下」，真正的结果留在设置面板里，别手动清掉。
    androidx.compose.runtime.LaunchedEffect(updateState.message) {
        val text = updateState.message
        if (text.isNotEmpty()) {
            android.widget.Toast.makeText(hostContext, text, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    // 开始朗读就拉前台上服务 锁屏后仍可读，并从通知栏暂停/停止
    androidx.compose.runtime.LaunchedEffect(ttsSpeaking) {
        if (ttsSpeaking) {
            (hostContext as? MainActivity)?.requestNotificationPermissionIfNeeded()
            com.alanmaster.xread.data.TtsService.start(hostContext)
        } else {
            ttsParagraph = -1
        }
    }

    // 音频播放器 进程级单例，前台服务与界面操作同一个 MediaPlayer。
    // 不能在 onDispose 里 shutdown——离开听书页要能继续播。
    val audioPlayer = remember { AudioPlaybackHolder.controller() }
    val audioState by audioPlayer.state.collectAsStateWithLifecycle()
    // 自动续章 **只在连续朗读中、且确实是新的一章时**才起播。
    // 旧实现把 autoContinue 也当 key，用户点「听书」后它会立刻用 startIndex=0 再播一遍，
    // 于是永远从第一段开始、还重复入队。
    var lastTtsChapter by remember { mutableStateOf("") }
    androidx.compose.runtime.LaunchedEffect(state.currentChapterId, autoContinue) {
        val c = state.flow.firstOrNull { it.id == state.currentChapterId } ?: return@LaunchedEffect
        if (!autoContinue || c.id == lastTtsChapter || c.paragraphs.isEmpty()) return@LaunchedEffect
        lastTtsChapter = c.id
        // 正文段落读取时已套过替换规则，这里不能再套一遍
        // 「a => aa」这类规则会连跳两次，念出来是原文的四倍。
        tts.speak(c.paragraphs, 0, key = c.id)
    }

    // 同一章重复点「播放」也要重新起播 data class 值相同不会触发 effect，
    // 因此用请求序号做 key（LibraryViewModel 每次取到地址就自增）。
    androidx.compose.runtime.LaunchedEffect(state.audioPlayRequest) {
        if (state.audioPlayRequest == 0) return@LaunchedEffect
        val a = state.audioCurrent ?: return@LaunchedEffect
        // 首次听书时申请通知权限 没有它前台服务仍能播，但看不到控制条
        (hostContext as? MainActivity)?.requestNotificationPermissionIfNeeded()
        audioPlayer.play(a.chapterId, a.title, a.cachedUrl.ifEmpty { if (a.encrypted) "" else a.url })
        // 起播后拉起前台服务 锁屏/离开页面仍可播，并从通知栏控制
        if (audioPlayer.state.value.prepared || audioPlayer.state.value.playing) {
            PlaybackService.start(hostContext)
        }
    }

    // 播放进入「准备完成」时也补一次服务启动 prepareAsync 是异步的，
    // 上面那次判断可能还没 prepared。
    androidx.compose.runtime.LaunchedEffect(audioState.prepared) {
        if (audioState.prepared) PlaybackService.start(hostContext)
    }

    // 服务自己观察控制器状态 真正空闲时它自行 stopForeground + stopSelf。
    // 这里**不要**再发一次停止指令——连播时上一集结束到下一集 prepare 完成之间
    // 必然出现「未准备且未播放」的瞬间，外部插一脚会把刚起播的新一集打死
    // （实测 片花停在 0:00 且不播）。

    // 离开阅读页仍要停 TTS（它没有通知栏控制）；音频则交给前台服务继续播。
    androidx.compose.runtime.DisposableEffect(screen) {
        val leaving = screen
        onDispose {
            if (leaving == Screen.Reader) {
                autoContinue = false
                tts.stop()
            }
        }
    }
    // 通知栏「上一集/下一集」 服务拿不到章节清单，由界面注册回调
    androidx.compose.runtime.DisposableEffect(state.audioChapters, audioState.chapterId) {
        val list = state.audioChapters
        AudioPlaybackHolder.command = { action ->
            val idx = list.indexOfFirst { it.id == audioState.chapterId }
            val target = when (action) {
                com.alanmaster.xread.data.PlaybackService.ACTION_NEXT -> list.getOrNull(idx + 1)
                com.alanmaster.xread.data.PlaybackService.ACTION_PREV -> list.getOrNull(idx - 1)
                else -> null
            }
            target?.let { vm.playAudio(it) }
        }
        onDispose { AudioPlaybackHolder.command = null }
    }
    // 播完自动下一集 控制器回调里按当前章节定位下一条
    androidx.compose.runtime.LaunchedEffect(state.audioChapters, audioState.chapterId) {
        val chapters = state.audioChapters
        val current = audioState.chapterId
        audioPlayer.onFinished = {
            val idx = chapters.indexOfFirst { it.id == current }
            chapters.getOrNull(idx + 1)?.let { vm.playAudio(it) }
        }
    }

    androidx.compose.runtime.SideEffect {
        com.alanmaster.xread.ui.ReaderPager.active =
            screen == Screen.Reader && state.readerPrefs.volumeTurn
    }

    val snackbar = remember { mutableStateOf("") }
    /*
     * 撤销宿主。应用里原本只有 Toast，Toast 没有动作按钮，「移出书架」这类
     * 一失手就丢数据（含分组）的操作就没法挽回，所以另起一个 SnackbarHost。
     */
    val undoHost = remember { androidx.compose.material3.SnackbarHostState() }
    LaunchedEffect(state.undoRemove) {
        val items = state.undoRemove
        if (items.isEmpty()) return@LaunchedEffect
        val result = undoHost.showSnackbar(
            message = "已移出 ${items.size} 本",
            actionLabel = "撤销",
            duration = androidx.compose.material3.SnackbarDuration.Short,
        )
        if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) vm.undoRemoveBooks()
    }
    LaunchedEffect(state.message) {
        if (state.message.isNotEmpty()) {
            snackbar.value = state.message
            vm.clearMessage()
        }
    }

    LaunchedEffect(Unit) {
        vm.loadReaderPrefs()
        vm.loadDownloadPolicy()
        vm.loadReadingGoal()
        vm.loadReminder()
        vm.checkOnboarding()
        vm.loadShelf()
        vm.loadRecentDramas()
        vm.loadDramaProgress()
        vm.loadDramaFavorites()
        vm.loadDramaSubscriptions()
        vm.loadCachedDramaFeed()
        vm.loadHot()
        vm.loadFeed()
        statsSnapshot = offline.stats()
        rulesSnapshot = vm.rules()
    }

    // 统计数字只在进「工具」页时刷新一次 统计卡要的是全量累计，读者在页内停留期间
    // 不太可能同时在读书；而每次结算都回读 stats.json 会让翻页多一次读盘。
    LaunchedEffect(screen) {
        if (screen is Screen.Tools || screen is Screen.Report) statsSnapshot = offline.stats()
    }

    // 目录裁剪标记 进目录时扫一次盘；下载推进时（done 变化）再扫，圆点跟着章走。
    LaunchedEffect(screen, download.done) {
        if (screen is Screen.Toc) vm.refreshCachedChapters()
    }

    // 系统返回键 面板 → 详情 → 书架，逐级回退；书架处两次退出。
    var lastBack by remember { mutableStateOf(0L) }
    val activity = hostContext as? MainActivity
    androidx.compose.runtime.LaunchedEffect(showSettings, screen, toolsPage, state.paragraphCommentOpen, readerFromShelf) {
        activity?.setAppBackHandler {
            when {
                showSettings -> showSettings = false
                // 段评面板是盖在正文上的浮层 先关它，别把读者直接踢回详情页
                state.paragraphCommentOpen -> vm.closeParagraphComments()
                screen is Screen.Reader -> {
                    vm.flushStats(force = true)
                    if (readerFromShelf) {
                        readerFromShelf = false
                        vm.loadShelf()
                        screen = mainTab
                    } else {
                        state.book?.let { screen = Screen.Detail(it) }
                    }
                }
                screen is Screen.Reviews -> state.book?.let { screen = Screen.Detail(it) }
                screen is Screen.Author -> state.book?.let { screen = Screen.Detail(it) }
                screen is Screen.Toc -> state.book?.let { screen = Screen.Detail(it) }
                screen is Screen.Audio -> {
                    if (audioFromFeed) {
                        screen = Screen.AudioFeed
                    } else if (audioFromSearch) {
                        screen = Screen.Search
                    } else {
                        state.book?.let { screen = Screen.Detail(it) }
                    }
                }
                screen is Screen.AudioFeed -> screen = Screen.Discover
                screen is Screen.CategoryBooks -> screen = Screen.Category
                screen is Screen.Drama -> {
                    if (dramaBackToSwipe) {
                        dramaBackToSwipe = false
                        vm.closeDramaPlayer()
                        screen = Screen.DramaSwipe
                    } else if (state.currentDrama != null) {
                        // 详情返回媒体墙，不直接回其它 tab。
                        vm.closeDramaPlayer()
                    } else {
                        screen = Screen.Shelf
                    }
                }
                screen is Screen.DramaSwipe -> {
                    if (state.currentDrama != null) {
                        vm.closeDramaPlayer()
                    }
                    screen = Screen.Discover
                }
                screen is Screen.Detail -> {
                    if (detailFromReader) {
                        detailFromReader = false
                        screen = Screen.Reader
                    } else {
                        val origin = detailOrigin
                        detailOrigin = null
                        // 回到榜单/分类/作者页时不动书架；只有回主 tab 才顺手刷新
                        if (origin != null && origin != mainTab) {
                            screen = origin
                        } else {
                            screen = mainTab
                            vm.loadShelf()
                        }
                    }
                }
                screen is Screen.Category -> screen = Screen.Discover
                screen is Screen.Rank -> screen = Screen.Discover
                screen is Screen.Search -> screen = mainTab
                screen is Screen.Marks -> screen = Screen.Tools
                screen is Screen.Report -> screen = Screen.Tools
                // 「我的」子页先回总览，别一按返回就跳回书架。
                screen == Screen.Tools && toolsPage != ToolsPage.Overview -> toolsPage = ToolsPage.Overview
                screen == Screen.Discover || screen == Screen.Tools -> screen = Screen.Shelf
                screen == Screen.Shelf -> {
                    val now = System.currentTimeMillis()
                    if (now - lastBack < 2000) activity.finish()
                    else { lastBack = now; snackbar.value = "再按一次退出拾页" }
                }
                else -> screen = Screen.Shelf
            }
        }
    }
    val isMainTab = screen == Screen.Shelf || screen == Screen.Discover ||
            screen == Screen.ZLibrary ||
            (screen == Screen.Drama && state.currentDrama == null) ||
            (screen == Screen.Tools && toolsPage == ToolsPage.Overview)
    Scaffold { innerPadding ->
        Box(
            androidx.compose.ui.Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            when (val s = screen) {
                Screen.Shelf -> ShelfScreen(
                    shelf = state.shelf,
                    // 概览的状态分布与「继续阅读」必须看全量书架，不能拿过滤后的结果充数。
                    shelfAll = state.shelfAll,
                    loading = state.loading,
                    shelfSort = state.shelfSort,
                    shelfGroup = state.shelfGroupFilter,
                    shelfGroups = state.shelfAll.map { it.group }.filter { it.isNotBlank() }.distinct().sorted(),
                    builtinGroups = ShelfGrouping.summarize(state.shelfAll),
                    totalCount = state.shelfAll.size,
                    shelfMediaType = state.shelfMediaType,
                    dramaEnabled = state.dramaEnabled,
                    onSelectMediaType = { vm.setShelfMediaType(it) },
                    recentDramas = state.recentDramas,
                    dramaFavorites = state.dramaFavorites,
                    dramaSubscriptions = state.dramaSubscriptions,
                    onOpenDrama = { drama ->
                        vm.loadDramaDetail(drama.seriesId, drama.isMotionComic, autoPlayFirst = false)
                        screen = Screen.Drama
                    },
                    onOpenFavoriteDrama = { drama ->
                        vm.loadDramaDetail(drama.seriesId, drama.isMotionComic, autoPlayFirst = false)
                        screen = Screen.Drama
                    },
                    onToggleFavoriteDrama = { vm.toggleDramaFavorite(it) },
                    onOpenSubscription = { drama ->
                        vm.loadDramaDetail(drama.seriesId, drama.isMotionComic, autoPlayFirst = false)
                        screen = Screen.Drama
                    },
                    onToggleSubscriptionDrama = { vm.toggleDramaSubscription(it) },
                    onDiscoverDrama = { vm.loadDramaFeed(); screen = Screen.Drama },
                    shelfStatus = state.shelfStatusFilter,
                    onStatusFilter = { vm.setShelfStatusFilter(it) },
                    updates = state.shelfUpdates,
                    onDetail = openDetail,
                    // 继续阅读卡的「章节目录」：先把这本书装进 state，目录页只认 state.book / state.chapters。
                    onOpenToc = { b ->
                        if (screen !is Screen.Detail && screen !is Screen.Reader) detailOrigin = screen
                        vm.openBook(b)
                        screen = Screen.Toc
                    },
                    refreshing = state.refreshingShelf,
                    onSort = { vm.setShelfSort(it) },
                    onGroupFilter = { vm.setShelfGroupFilter(it) },
                    onLongPressBook = { b ->
                        groupTargets = listOf(b)
                        groupDraft = state.shelfAll.firstOrNull { it.book.bookId == b.bookId }?.group.orEmpty()
                    },
                    onBatchGroup = { books ->
                        // 多选时的分组起点留空 混选的几本大概率分组不同，预填谁都不对。
                        groupDraft = ""
                        groupTargets = books
                    },
                    onBatchRemove = { books -> vm.removeBooksFromShelf(books) },
                    onBatchCache = { books -> vm.cacheBooks(books) },
                    onBatchFinish = { books -> vm.markBooksFinished(books) },
                    onBatchStatus = { books, status ->
                        // 逐本写 setBookStatus 内部会 loadShelf 刷一次，但只有一本／几本，
                        // 一次读盘的开销远小于给这里再造一条批量写路径。
                        books.forEach { vm.setBookStatus(it.bookId, status) }
                    },
                    onRefresh = { vm.refreshShelf() },
                    shelfRefreshDone = state.shelfRefreshDone,
                    onSearch = {
                        vm.resetSearchView()
                        vm.loadSearchHistory()
                        // 搜索页的「大家在搜」用同一份热搜词，取不到就补一次。
                        if (state.hot.isEmpty()) vm.loadHot()
                        screen = Screen.Search
                    },
                    onDiscover = { screen = Screen.Discover },
                    // 书架是「继续阅读」的地方 点书直接进正文，不再先过详情页。
                    onOpen = { b ->
                        readerFromShelf = true
                        vm.openBook(b)
                        screen = Screen.Reader
                    },
                    onContinue = {
                        readerFromShelf = true
                        vm.openBook(it)
                        screen = Screen.Reader
                    },
                )

                Screen.Discover -> DiscoverScreen(
                    ranked = state.feedRanked,
                    recommended = state.feedRecommended,
                    newBooks = state.feedNew,
                    boards = state.feedBoards,
                    moreLoading = state.feedMoreLoading,
                    feedError = state.feedError,
                    exhausted = state.feedExhausted,
                    loading = state.loading,
                    onRefresh = {
                        vm.loadHot()
                        vm.loadFeed()
                    },
                    onSearch = {
                        vm.resetSearchView()
                        vm.loadSearchHistory()
                        // 搜索页的「大家在搜」用同一份热搜词，取不到就补一次。
                        if (state.hot.isEmpty()) vm.loadHot()
                        screen = Screen.Search
                    },
                    onAudio = {
                        vm.loadAudioFeed()
                        screen = Screen.AudioFeed
                    },
                    dramaEnabled = state.dramaEnabled,
                    onDrama = {
                        vm.loadDramaFeed()
                        screen = Screen.Drama
                    },
                    onRank = { vm.loadRankings(); screen = Screen.Rank },
                    onCategory = { vm.loadCategories(); screen = Screen.Category },
                    onBoard = { algo -> vm.loadRankings(algo, "0"); screen = Screen.Rank },
                    onMore = { vm.loadMoreFeed() },
                    onOpen = openDetail,
                )

                Screen.Drama -> DramaScreen(
                    feed = state.dramaFeed,
                    feedLoading = state.dramaFeedLoading,
                    progress = state.dramaProgress,
                    onContinueWatching = { progress ->
                        vm.loadDramaDetail(
                            progress.seriesId,
                            autoPlayFirst = false,
                            resumeEpisodeId = progress.episodeId,
                            resumePositionMs = progress.positionMs,
                        )
                    },
                    currentDrama = state.currentDrama,
                    currentEpisode = state.currentEpisode,
                    currentVideoSource = state.currentVideoSource,
                    prefetchedEpisodeId = state.prefetchedEpisodeId,
                    prefetchedVideoSource = state.prefetchedVideoSource,
                    videoLoading = state.dramaVideoLoading,
                    videoError = state.dramaVideoError,
                    resumePositionMs = state.dramaResumePositionMs,
                    onSaveDramaProgress = { ep, pos, dur -> vm.saveDramaProgress(ep, pos, dur) },
                    danmakuList = state.danmakuList,
                    onBack = {
                        if (dramaBackToSwipe) {
                            dramaBackToSwipe = false
                            vm.closeDramaPlayer()
                            screen = Screen.DramaSwipe
                        } else if (state.currentDrama != null) {
                            vm.closeDramaPlayer()
                        } else {
                            screen = Screen.Shelf
                        }
                    },
                    onSelectDrama = { item ->
                        vm.loadDramaDetail(item.seriesId, item.isMotionComic, autoPlayFirst = false)
                    },
                    onSelectEpisode = { ep ->
                        vm.playDramaEpisode(ep)
                    },
                    onSendDanmaku = { text, offsetMs ->
                        vm.sendDanmaku(text, offsetMs)
                    },
                    onLoadMoreDanmaku = { offsetMs ->
                        state.currentEpisode?.let { ep ->
                            vm.loadMoreDanmaku(ep.seriesId, ep.episodeId, offsetMs, ep.durationSeconds)
                        }
                    },
                    onRefreshFeed = {
                        vm.loadDramaFeed()
                    },
                    moreLoading = state.dramaMoreLoading,
                    feedExhausted = state.dramaExhausted,
                    onLoadMore = { vm.loadMoreDrama() },
                    onSearch = {
                        vm.setSearchTabType(11)
                        screen = Screen.Search
                    },
                    onOpenMyDramas = {
                        // 短剧 tab 的「我的追剧」直接落到书架短剧分组，订阅/收藏/记录都在同一页。
                        vm.setShelfMediaType("drama")
                        mainTab = Screen.Shelf
                        screen = Screen.Shelf
                    },
                    favorites = state.dramaFavorites,
                    onToggleFavorite = { vm.toggleDramaFavorite(it) },
                    subscriptions = state.dramaSubscriptions,
                    onToggleSubscription = { vm.toggleDramaSubscription(it) },
                    related = state.dramaRelated,
                    comments = state.dramaComments,
                    commentTotal = state.dramaCommentTotal,
                    commentsLoading = state.dramaCommentsLoading,
                    commentsHasMore = state.dramaCommentsHasMore,
                    commentSending = state.dramaCommentSending,
                    onLoadComments = { state.currentDrama?.let { vm.loadDramaComments(it.seriesId) } },
                    onLoadMoreComments = { state.currentDrama?.let { vm.loadMoreDramaComments(it.seriesId) } },
                    onSendComment = { vm.sendDramaComment(it) },
                    onToggleCommentDigg = { vm.toggleDramaCommentDigg(it) },
                    commentReplyTarget = state.dramaCommentReplyTarget,
                    commentReplies = state.dramaCommentReplies,
                    commentRepliesLoading = state.dramaCommentRepliesLoading,
                    commentRepliesHasMore = state.dramaCommentRepliesHasMore,
                    commentRepliesError = state.dramaCommentRepliesError,
                    commentReplySending = state.dramaCommentReplySending,
                    onOpenCommentReplies = { vm.loadDramaCommentReplies(it) },
                    onLoadMoreCommentReplies = { vm.loadMoreDramaCommentReplies() },
                    onCloseCommentReplies = { vm.closeDramaCommentReplies() },
                    onReplyComment = { text, replyTo -> vm.replyDramaComment(text, replyTo) },
                    onShareDrama = {
                        state.currentDrama?.let { drama ->
                            vm.loadDramaShare(
                                seriesId = drama.seriesId,
                                currentEpisodeId = state.currentEpisode?.episodeId.orEmpty(),
                                firstEpisodeId = drama.episodes.firstOrNull()?.episodeId.orEmpty(),
                            ) { info ->
                                val text = buildList {
                                    add(info.copyLinkText.ifBlank { "推荐《${drama.title}》" })
                                    if (info.subText.isNotBlank()) add(info.subText)
                                    if (drama.author.isNotBlank()) add("作者 ${drama.author}")
                                    if (info.shareUrl.isNotBlank()) add(info.shareUrl)
                                }.joinToString("\n")
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, drama.title)
                                    putExtra(Intent.EXTRA_TEXT, text)
                                }
                                runCatching { ctx.startActivity(Intent.createChooser(send, "分享《${drama.title}》")) }
                            }
                        }
                    },
                    onSelectRelated = { item ->
                        vm.loadDramaDetail(item.seriesId, item.isMotionComic, autoPlayFirst = false)
                    },
                )

                Screen.DramaSwipe -> DramaSwipeScreen(
                    feed = state.dramaFeed,
                    initialPage = dramaSwipePage,
                    onPageChanged = { dramaSwipePage = it },
                    drama = state.currentDrama,
                    currentEpisodeId = state.currentEpisode?.episodeId,
                    currentVideoSource = state.currentVideoSource,
                    videoLoading = state.dramaVideoLoading,
                    videoError = state.dramaVideoError,
                    onBack = {
                        if (state.currentDrama != null) {
                            vm.closeDramaPlayer()
                        }
                        screen = Screen.Discover
                    },
                    onLoadFirstEpisode = { item ->
                        if (state.currentDrama?.seriesId != item.seriesId) {
                            vm.loadDramaDetail(item.seriesId, item.isMotionComic, autoPlayFirst = true)
                        }
                    },
                    onOpenDetailNextEpisode = { item ->
                        val loaded = state.currentDrama?.takeIf { it.seriesId == item.seriesId }
                        val nextEpisode = loaded?.episodes?.getOrNull(1)
                        dramaBackToSwipe = true
                        if (loaded != null && nextEpisode != null) {
                            vm.playDramaEpisode(nextEpisode)
                            screen = Screen.Drama
                        } else {
                            vm.loadDramaDetail(item.seriesId, item.isMotionComic, autoPlayFirst = false)
                            screen = Screen.Drama
                        }
                    },
                    onRetryVideo = {
                        state.currentEpisode?.let { vm.playDramaEpisode(it) }
                    },
                    favorites = state.dramaFavorites,
                    onToggleFavorite = { vm.toggleDramaFavorite(it) },
                    subscriptions = state.dramaSubscriptions,
                    onToggleSubscription = { vm.toggleDramaSubscription(it) },
                    onShareDrama = { item ->
                        vm.loadDramaShare(
                            seriesId = item.seriesId,
                            currentEpisodeId = state.currentEpisode
                                ?.takeIf { state.currentDrama?.seriesId == item.seriesId }
                                ?.episodeId.orEmpty(),
                            firstEpisodeId = item.episodes.firstOrNull()?.episodeId.orEmpty(),
                        ) { info ->
                            val text = buildList {
                                add(info.copyLinkText.ifBlank { "推荐《${item.title}》" })
                                if (info.subText.isNotBlank()) add(info.subText)
                                if (item.author.isNotBlank()) add("作者 ${item.author}")
                                if (info.shareUrl.isNotBlank()) add(info.shareUrl)
                            }.joinToString("\n")
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, item.title)
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            runCatching { ctx.startActivity(Intent.createChooser(send, "分享《${item.title}》")) }
                        }
                    },
                    onLoadMore = { vm.loadMoreDrama() },
                    feedLoading = state.dramaFeedLoading,
                    feedError = state.dramaFeedError,
                    onReloadFeed = { vm.loadDramaFeed() },
                )

        Screen.Search -> SearchScreen(
            initialQuery = query,
            results = state.results,
            dramaResults = state.dramaResults,
            dramaEnabled = state.dramaEnabled,
            loading = state.loading,
            searched = state.searched,
            error = state.searchError,
            history = state.searchHistory,
            hotWords = state.hot.map { it.word },
            suggestions = state.dramaFeed.map { it.title }.filter { it.isNotBlank() },
            searchTabType = state.searchTabType,
            onSelectTabType = { tab, q ->
                // setSearchTabType 内部已按需重搜；再调一次 search 会连发两个请求，
                // 后到的那个还可能把分页游标写回第一页
                vm.setSearchTabType(tab, q)
            },
            exhausted = state.searchExhausted,
            moreLoading = state.searchMoreLoading,
            onMore = { vm.loadMoreSearch() },
            libraryAvailable = state.offlineBooks.isNotEmpty(),
            libraryHits = state.libraryHits,
            librarySearching = state.librarySearching,
            libraryDone = state.libraryDone,
            libraryScanned = state.libraryScanned,
            libraryTotal = state.libraryTotal,
            onLibrarySearch = { q -> vm.searchLibrary(q) },
            onLibraryOpen = { hit -> vm.openTextHit(hit) { readerFromShelf = true; screen = Screen.Reader } },
            onBack = { screen = mainTab },
            onSearch = { q -> query = q; vm.search(q) },
            onPickHistory = { w -> query = w; vm.search(w) },
            onClearHistory = { vm.clearSearchHistory() },
            onRemoveHistory = { vm.removeSearchHistory(it) },
            onOpen = { b ->
                // 综合 tab 会把小说和有声书混在一条列表里，按条目自己判断，不能只看 tab
                if (b.isAudio || state.searchTabType == 2) {
                    // 听书 tab 的 book_id 就是有声书 id，直接进听书页
                    audioBook = b
                    audioFromFeed = false
                    audioFromSearch = true
                    vm.openAudio(b)
                    screen = Screen.Audio
                } else {
                    openDetail(b)
                }
            },
            onOpenDrama = { drama ->
                vm.loadDramaDetail(drama.seriesId, drama.isMotionComic, autoPlayFirst = false)
                screen = Screen.Drama
            },
        )

        Screen.Rank -> RankScreen(
            books = state.rankings,
            catalog = state.rankCatalog,
            algorithm = state.rankAlgorithm,
            categoryId = state.rankCategory,
            loading = state.loading,
            onBack = { screen = Screen.Discover },
            onPick = { algo, cat -> vm.loadRankings(algo, cat) },
            onOpen = openDetail,
            listState = rankListState,
        )

        is Screen.Detail -> DetailScreen(
            book = state.book ?: s.book,
            chapters = state.chapters,
            related = state.related,
            download = download,
            inShelf = state.shelfAll.any { it.book.bookId == (state.book ?: s.book).bookId },
            // 标记只对架内的书有意义；查不到条目时给默认值，不给 null 分支
            shelfStatus = state.shelfAll.firstOrNull { it.book.bookId == (state.book ?: s.book).bookId }
                ?.status ?: com.alanmaster.xread.data.ShelfItem.STATUS_READING,
            shelfRating = state.shelfAll.firstOrNull { it.book.bookId == (state.book ?: s.book).bookId }
                ?.rating ?: 0,
            shelfTags = state.shelfAll.firstOrNull { it.book.bookId == (state.book ?: s.book).bookId }
                ?.tags ?: emptyList(),
            onSetStatus = { st -> (state.book ?: s.book).let { vm.setBookStatus(it.bookId, st) } },
            onSetRating = { r -> (state.book ?: s.book).let { vm.setBookRating(it.bookId, r) } },
            onSetTags = { t -> (state.book ?: s.book).let { vm.setBookTags(it.bookId, t) } },
            // 从阅读页进来时用实时位置 state.resume 只在 openBook 时写一次，
            // 读了十几章再点详情，它还停在开书那一刻。
            resumeChapterId = if (detailFromReader) state.currentChapterId else state.resumeChapterId,
            resumeParagraph = if (detailFromReader) state.currentParagraph else state.resumeParagraph,
            onBack = {
                if (detailFromReader) {
                    detailFromReader = false
                    screen = Screen.Reader
                } else {
                    val origin = detailOrigin
                    detailOrigin = null
                    if (origin != null && origin != mainTab) {
                        screen = origin
                    } else {
                        screen = mainTab
                        vm.loadShelf()
                    }
                }
            },
            onRead = { c -> readerFromShelf = false; detailFromReader = false; vm.loadChapter(c.id); screen = Screen.Reader },
            onShelf = {
                val b = state.book ?: s.book
                if (state.shelfAll.any { it.book.bookId == b.bookId }) vm.removeFromShelf(b) else vm.addToShelf(b)
            },
            onDownload = { max -> (state.book ?: s.book).let { vm.startDownload(it, max) }; vm.refreshOffline() },
            onCancel = { vm.cancelDownload() },
            onOpenRelated = { r -> openDetail(r) },
            onOpenReviews = { vm.loadComments(); screen = Screen.Reviews },
            reviews = state.comments,
            reviewTotal = state.commentTotal,
            reviewsLoading = state.commentsLoading,
            onLoadReviews = { id -> vm.loadComments(id) },
            onOpenAuthor = { id -> vm.loadAuthor(id); screen = Screen.Author },
            onOpenToc = { screen = Screen.Toc },
            onOpenAudio = {
                val b = state.book ?: s.book
                audioBook = b
                audioFromFeed = false
                audioFromSearch = false
                vm.openAudio(b)
                screen = Screen.Audio
            },
            onShare = {
                val b = state.book ?: s.book
                vm.loadShare(b.bookId) { info ->
                    val text = buildList {
                        add(info.copyLinkText.ifBlank { "推荐《${b.title}》" })
                        if (info.subText.isNotBlank()) add(info.subText)
                        if (b.author.isNotBlank()) add("作者 ${b.author}")
                        if (info.shareUrl.isNotBlank()) add(info.shareUrl)
                    }.joinToString("\n")
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, b.title)
                        putExtra(Intent.EXTRA_TEXT, text)
                    }
                    runCatching { ctx.startActivity(Intent.createChooser(send, "分享《${b.title}》")) }
                }
            },
        )

        Screen.Reviews -> ReviewScreen(
            bookTitle = state.book?.title.orEmpty(),
            comments = state.comments,
            total = state.commentTotal,
            raters = state.commentRaters,
            context = state.commentContext,
            loading = state.commentsLoading,
            hasMore = state.commentsHasMore,
            onBack = { screen = Screen.Detail(state.book ?: return@ReviewScreen) },
            onMore = { vm.loadMoreComments() },
            onToggleCommentDigg = { cId -> vm.toggleCommentDigg(cId) },
            onToggleReplyDigg = { cId, rId -> vm.toggleReplyDigg(cId, rId) },
            onLoadReplies = { cId -> vm.loadReplies(cId) },
            onLoadMoreReplies = { cId -> vm.loadMoreReplies(cId) },
        )

        Screen.Category -> CategoryScreen(
            categories = state.categories,
            loading = state.categoriesLoading,
            onBack = { screen = Screen.Discover },
            onPick = { c -> vm.openCategory(c); screen = Screen.CategoryBooks },
        )

        Screen.CategoryBooks -> CategoryBooksScreen(
            title = state.categoryTitle,
            books = state.categoryBooks,
            loading = state.categoryLoading,
            onBack = { screen = Screen.Category },
            onOpen = openDetail,
        )

        Screen.AudioFeed -> AudioFeedScreen(
            books = state.audioFeedBooks,
            loading = state.audioFeedLoading,
            error = state.audioFeedError,
            onBack = { screen = Screen.Discover },
            onRetry = { vm.loadAudioFeed() },
            onOpen = { b ->
                audioBook = b
                audioFromFeed = true
                audioFromSearch = false
                vm.openAudio(b)
                screen = Screen.Audio
            },
        )

        Screen.Audio -> AudioScreen(
            bookTitle = (audioBook ?: state.book)?.title.orEmpty(),
            chapters = state.audioChapters,
            tones = state.audioTones,
            tone = state.audioTone,
            current = state.audioCurrent,
            timeline = state.audioTimeline,
            loading = state.audioLoading,
            error = state.audioError,
            onBack = {
                if (audioFromFeed) screen = Screen.AudioFeed
                else if (audioFromSearch) screen = Screen.Search
                else screen = Screen.Detail(state.book ?: return@AudioScreen)
            },
            onPlay = { c -> vm.playAudio(c) },
            onTone = { tr -> vm.selectTone(tr) },
            playback = audioState,
            onToggle = { audioPlayer.toggle() },
            onSeek = { ms -> audioPlayer.endSeek(ms) },
            onRate = { r -> audioPlayer.setRate(r) },
            onSleep = { minutes -> audioPlayer.setSleepTimer(minutes) },
            onRetry = { vm.retryAudio() },
        )

        Screen.Toc -> TocScreen(
            bookTitle = state.book?.title.orEmpty(),
            chapters = state.chapters,
            currentChapterId = state.currentChapterId,
            // 目录概览的「已读」格与进度条认书架里的已读下标；没入架就传 -1，屏内不画该格。
            readChapterIndex = state.book?.let { b ->
                state.shelfAll.firstOrNull { it.book.bookId == b.bookId }?.readChapterIndex
            } ?: -1,
            cached = state.cachedChapters,
            downloading = download.running && download.bookId == state.book?.bookId,
            onCache = { chapter, count ->
                val index = state.chapters.indexOfFirst { it.id == chapter.id }
                if (index >= 0) vm.cacheChapters(index, count)
            },
            onUncache = { chapter -> vm.uncacheChapter(chapter.id) },
            tocRefreshDone = state.tocRefreshDone,
            onRefreshChapters = { vm.refreshChapters() },
            onFillWindow = { vm.fillWindow() },
            onBack = { screen = Screen.Detail(state.book ?: return@TocScreen) },
            onSelect = { id -> vm.loadChapter(id); screen = Screen.Reader },
        )

        Screen.Author -> AuthorScreen(
            author = state.author,
            loading = state.loading,
            onBack = { screen = Screen.Detail(state.book ?: return@AuthorScreen) },
            onOpen = openDetail,
        )

        Screen.Reader -> ReaderScreen(
            bookTitle = state.book?.title ?: "",
            // 底栏的「听书」只在有声书里出现。
            isAudio = state.book?.isAudio == true,
            chapters = state.chapters,
            flow = state.flow,
            currentChapterId = state.currentChapterId,
            loading = state.loading,
            error = state.readerError,
            flowLoading = state.flowLoading,
            flowError = state.flowError,
            onRetry = {
                // 目录还没拿到（多半是打开书时网络不通）时，重试要重新开书，
                // 而不是拿空章节号去请求 —— 那只会报「作品或章节编号格式错误」。
                val b = state.book
                if (b != null && state.chapters.isEmpty()) vm.openBook(b)
                else {
                    state.currentChapterId.takeIf { it.isNotEmpty() }?.let { vm.loadChapter(it) }
                        ?: vm.loadChapter(state.chapters.getOrNull(state.chapterIndex)?.id.orEmpty())
                }
            },
            onAppendNext = { vm.appendNextChapter() },
            onCacheNext = { vm.cacheNext() },
            flowLoadingPrev = state.flowLoadingPrev,
            onPrependPrev = { vm.prependPreviousChapter() },
            prefs = state.readerPrefs,
            initialParagraph = state.currentParagraph,
            marksByChapter = state.marksByChapter,
            onToggleMark = { chapId, i, t, k -> vm.toggleMark(chapId, i, t, k) },
            // 阅读页也能收书 不必退回详情页。
            inShelf = state.book?.let { b -> state.shelfAll.any { it.book.bookId == b.bookId } } == true,
            onToggleShelf = {
                val b = state.book
                if (b != null) {
                    if (state.shelfAll.any { it.book.bookId == b.bookId }) vm.removeFromShelf(b) else vm.addToShelf(b)
                }
            },
            onOpenDetail = {
                // 离开阅读页先把这一段的阅读时长结掉，跟按返回键时一致。
                vm.flushStats(force = true)
                state.book?.let { b ->
                    // 阅读中打开详情 只补详情字段，不动正在读的 flow。
                    vm.refreshDetail(b)
                    detailFromReader = true
                    screen = Screen.Detail(b)
                }
            },
            scrollRequest = state.scrollRequest,
            scrollChapterId = state.scrollChapterId,
            scrollParagraph = state.scrollParagraph,
            onBack = {
                vm.flushStats(force = true)
                if (readerFromShelf) {
                    readerFromShelf = false
                    vm.loadShelf()
                    screen = mainTab
                } else {
                    screen = Screen.Detail(state.book ?: return@ReaderScreen)
                }
            },
            onSelect = { id -> vm.loadChapter(id) },
            onPrev = { vm.prevChapter() },
            onNext = { vm.nextChapter() },
            onPrefs = { vm.setReaderPrefs(it) },
            onProgress = { chapId, idx -> vm.setParagraph(chapId, idx) },
            ttsSpeaking = ttsSpeaking,
            ttsChapterId = lastTtsChapter.ifEmpty { state.currentChapterId },
            ttsParagraph = ttsParagraph,
            ttsRate = ttsRate,
            ttsMessage = ttsMessage,
            onTtsToggle = {
                if (ttsSpeaking) {
                    tts.pause()
                } else {
                    autoContinue = true
                    val c = state.flow.firstOrNull { it.id == state.currentChapterId }
                    val paras = c?.paragraphs.orEmpty()
                    if (paras.isNotEmpty()) {
                        // 记录当前章，避免上面那个 LaunchedEffect 把进度重置到第 0 段
                        lastTtsChapter = c?.id.orEmpty()
                        // 正文读取时已套过替换规则（见 LibraryViewModel.renderable），
                        // 这里再套一次会让「a => aa」连跳两档。
                        tts.speak(paras, state.currentParagraph, key = c?.id.orEmpty())
                    }
                }
            },
            onTtsRate = { r -> ttsRate = tts.setRate(r) },
            // 取消定时（0 分钟）时原来会朗读「定时 0 分钟」，等于什么都没说。
            onTtsSleep = { minutes ->
                tts.setSleepTimer(minutes)
                tts.announce(if (minutes <= 0) "已取消定时" else "定时 $minutes 分钟后停止朗读")
            },
            bubblesByChapter = state.bubblesByChapter,
            paragraphCommentOpen = state.paragraphCommentOpen,
            paragraphCommentIndex = state.paragraphCommentIndex,
            paragraphComments = state.paragraphComments,
            paragraphCommentTotal = state.paragraphCommentTotal,
            paragraphCommentsLoading = state.paragraphCommentsLoading,
            paragraphCommentError = state.paragraphCommentError,
            paragraphCommentsHasMore = state.paragraphCommentsHasMore,
            onOpenParagraphComments = { chapId, i -> vm.openParagraphComments(chapId, i) },
            onCloseParagraphComments = { vm.closeParagraphComments() },
            onMoreParagraphComments = { vm.loadMoreParagraphComments() },
            onToggleParagraphCommentDigg = { rId -> vm.toggleParagraphCommentDigg(rId) },
        )

        Screen.Marks -> MarksScreen(
            marks = state.allMarks,
            bookTitles = (state.offlineBooks.associate { it.bookId to it.title } +
                    listOfNotNull(state.book?.let { it.bookId to it.title })),
            onBack = { screen = Screen.Tools },
            onOpen = { e -> vm.openMark(e) { screen = Screen.Reader } },
            onDelete = { e -> vm.deleteMark(e) },
            onShare = { e ->
                val titles = (state.offlineBooks.associate { it.bookId to it.title } +
                        listOfNotNull(state.book?.let { it.bookId to it.title }))
                val ok = com.alanmaster.xread.data.MarkCard.share(
                    ctx, e, titles[e.bookId] ?: e.bookId)
                vm.notify(if (ok) "书摘卡片已生成" else "书摘卡片生成失败")
            },
            onExport = { vm.exportMarks() },
            onSaveNote = { entry, note, tags -> vm.saveMarkNote(entry, note, tags) },
        )

        Screen.Report -> ReportScreen(
            stats = statsSnapshot,
            goal = state.readingGoal,
            onBack = { screen = Screen.Tools },
            onShare = { summary, bars ->
                val ok = com.alanmaster.xread.data.ReportCard.share(ctx, summary, bars)
                vm.notify(if (ok) "阅读报告已生成" else "阅读报告生成失败")
            },
        )


        Screen.ZLibrary -> ZLibraryPage(
            results = state.zlibResults,
            loading = state.zlibLoading,
            moreLoading = state.zlibMoreLoading,
            hasNext = state.zlibHasNext,
            error = state.zlibError,
            query = state.zlibQuery,
            session = state.zlibSession,
            loginLoading = state.zlibLoginLoading,
            importing = state.zlibImporting,
            onSearch = { vm.zlibrarySearch(it) },
            onLoadMore = { vm.zlibraryLoadMore() },
            onLogin = { email, pw -> vm.zlibraryLogin(email, pw) },
            onLogout = { vm.zlibraryLogout() },
            onImport = { vm.zlibraryImport(it) },
            onPickLocal = {
                runCatching { epubPicker.launch(arrayOf("application/epub+zip", "application/octet-stream")) }
                    .onFailure { vm.notify("系统里没有可用的文件选择器") }
            },
        )

        Screen.Tools -> ToolsScreen(
            page = toolsPage,
            onPage = { if (it == ToolsPage.ZLibrary) vm.loadZLibrarySession(); toolsPage = it },
            themePrefs = themePrefs.prefs,
            onThemePrefs = themePrefs.update,
            offlineBooks = state.offlineBooks,
            resumable = state.resumable,
            download = download,
            cacheQueueSize = state.cacheQueueSize,
            stats = statsSnapshot,
            rules = rulesSnapshot,
            storageTotal = state.storageTotal,
            bookSizes = state.bookSizes,
            leftoverCount = state.leftoverCount,
            leftoverBytes = state.leftoverBytes,
            onCleanLeftovers = { vm.cleanLeftovers() },
            onOpenMarks = { vm.loadAllMarks(); screen = Screen.Marks },
            onOpenReport = { screen = Screen.Report },
            policy = state.downloadPolicy,
            onPolicy = { vm.setDownloadPolicy(it) },
            goal = state.readingGoal,
            todaySeconds = state.todaySeconds,
            onGoal = { vm.setReadingGoal(it) },
            reminder = state.reminder,
            onReminder = { reminder ->
                vm.setReminder(reminder)
                if (!reminder.enabled) {
                    com.alanmaster.xread.data.ReminderScheduler.cancel(hostContext)
                } else if (notifyAllowed) {
                    com.alanmaster.xread.data.ReminderScheduler.schedule(hostContext, reminder)
                } else {
                    (hostContext as? MainActivity)
                        ?.requestNotificationPermissionIfNeeded { granted ->
                            notifyAllowed = granted
                            if (granted) {
                                com.alanmaster.xread.data.ReminderScheduler
                                    .schedule(hostContext, reminder)
                            } else {
                                vm.notify("没有通知权限，阅读提醒发不出来。可在系统设置里允许「拾页」发送通知后再打开。")
                            }
                        }
                }
            },
            notificationAllowed = notifyAllowed,
            onRequestNotification = {
                (hostContext as? MainActivity)
                    ?.requestNotificationPermissionIfNeeded { granted ->
                        notifyAllowed = granted
                        if (granted && state.reminder.enabled) {
                            com.alanmaster.xread.data.ReminderScheduler
                                .schedule(hostContext, state.reminder)
                        }
                    }
            },
            newChapterNotify = state.newChapterNotify,
            onNewChapterNotify = { enabled ->
                if (!enabled) {
                    vm.setNewChapterNotify(false)
                    com.alanmaster.xread.data.UpdateScheduler.cancel(hostContext)
                } else {
                    // Android 13 起没有通知权限时开关照样能打开，但系统会把通知静默丢掉，
                    // 用户只会看到「开着」却永远等不到提醒。这里先要权限再决定开关状态。
                    (hostContext as? MainActivity)
                        ?.requestNotificationPermissionIfNeeded { granted ->
                            vm.setNewChapterNotify(granted)
                            if (granted) {
                                com.alanmaster.xread.data.UpdateScheduler.schedule(hostContext)
                            } else {
                                vm.notify("没有通知权限，新章提醒发不出来。可在系统设置里允许「拾页」发送通知后再打开。")
                            }
                        }
                        ?: run {
                            vm.setNewChapterNotify(true)
                            com.alanmaster.xread.data.UpdateScheduler.schedule(hostContext)
                        }
                }
            },
            zlibResults = state.zlibResults,
            zlibLoading = state.zlibLoading,
            zlibMoreLoading = state.zlibMoreLoading,
            zlibHasNext = state.zlibHasNext,
            zlibError = state.zlibError,
            zlibQuery = state.zlibQuery,
            zlibSession = state.zlibSession,
            zlibLoginLoading = state.zlibLoginLoading,
            zlibImporting = state.zlibImporting,
            onZlibSearch = { vm.zlibrarySearch(it) },
            onZlibLoadMore = { vm.zlibraryLoadMore() },
            onZlibLogin = { email, pass -> vm.zlibraryLogin(email, pass) },
            onZlibLogout = { vm.zlibraryLogout() },
            onZlibImport = { vm.zlibraryImport(it) },
            onZlibPickLocal = {
                runCatching { epubPicker.launch(arrayOf("application/epub+zip", "application/octet-stream")) }
                    .onFailure { vm.notify("系统里没有可用的文件选择器") }
            },
            ttsRunning = ttsSpeaking,
            onBack = null,
            onSettings = { showSettings = true },
            onOpen = { b -> vm.openOfflineBook(b); screen = Screen.Reader },
            onExportBook = { b -> vm.exportBookText(b) },
            onDelete = { b -> vm.deleteOfflineBook(b.bookId) },
            onCancelDownload = { vm.cancelDownloads() },
            onResume = { task ->
                vm.resumeDownload(Book(bookId = task.bookId, title = task.title, author = task.author))
                vm.refreshOffline()
            },
            onSaveRules = { list -> vm.saveRules(list); rulesSnapshot = list },
            onExport = { vm.exportBackup() },
            backup = backupUi,
            onPickBackupDir = { backupDirPicker.launch(null) },
            onBackupInterval = { hours ->
                BackupPrefs.setIntervalHours(hostContext, hours)
                backupUi = backupUiState(hostContext)
            },
            onBackupNow = {
                backupScope.launch {
                    val tree = BackupPrefs.treeUri(hostContext)
                    val json = withContext(Dispatchers.IO) { offline.backupJson() }
                    if (json == null) {
                        vm.notify("备份内容生成失败")
                    } else {
                        val res = withContext(Dispatchers.IO) {
                            BackupManager.writeToTree(hostContext, tree, json)
                        }
                        if (res.isSuccess) BackupPrefs.setLastAt(hostContext, System.currentTimeMillis())
                        backupUi = backupUiState(hostContext)
                        vm.notify(res.fold({ "已备份到 $it" }, { "备份失败 ${it.message}" }))
                    }
                }
            },
            onDavSave = { url, user, pass, enabled ->
                BackupPrefs.saveDav(hostContext, url, user, pass, enabled)
                backupUi = backupUiState(hostContext)
            },
            onDavUpload = {
                backupScope.launch {
                    val json = withContext(Dispatchers.IO) { offline.backupJson() }
                    if (json == null) {
                        vm.notify("备份内容生成失败")
                    } else {
                        val res = withContext(Dispatchers.IO) {
                            BackupManager.uploadWebDav(
                                BackupPrefs.davUrl(hostContext),
                                BackupPrefs.davUser(hostContext),
                                BackupPrefs.davPass(hostContext),
                                json,
                            )
                        }
                        if (res.isSuccess) BackupPrefs.setDavLastAt(hostContext, System.currentTimeMillis())
                        backupUi = backupUiState(hostContext)
                        vm.notify(res.fold({ "已上传到 $it" }, { "上传失败 ${it.message}" }))
                    }
                }
            },
            // 导入是「恢复」，统计与规则都要立刻重读 只刷规则会留下导入前的旧数字，
            // 用户以为没导入成功，再点一次（旧实现重复导入还会把统计翻倍）。
            onImport = {
                vm.importBackup {
                    rulesSnapshot = vm.rules()
                    statsSnapshot = offline.stats()
                }
            },
            onSpeak = {
                val c = state.flow.firstOrNull { it.id == state.currentChapterId }
                val paras = c?.paragraphs.orEmpty()
                if (paras.isEmpty()) {
                    // 冷启动直接进「我的」时 currentChapterId 还是空的
                    // 旧实现什么都不做，按钮像坏了一样。这里必须说清楚要先打开一本书。
                    vm.notify("先打开一本书再朗读")
                } else {
                    autoContinue = false
                    lastTtsChapter = c?.id.orEmpty()
                    // 同阅读页 段落已带替换结果，不再重复套规则。
                    tts.speak(paras, 0, key = c?.id.orEmpty())
                }
            },
            onStopSpeak = { autoContinue = false; tts.stop() },
            )
            }

            // 首启引导盖在最上层 它只是引导，不该改导航栈，否则返回键会把人带回一个空书架。
            if (state.showOnboarding) {
                com.alanmaster.xread.ui.OnboardingScreen(
                    prefs = state.readerPrefs,
                    onPrefs = { vm.setReaderPrefs(it) },
                    onImport = {
                        vm.importBackup {
                            rulesSnapshot = vm.rules()
                            statsSnapshot = offline.stats()
                        }
                    },
                    onDone = { vm.finishOnboarding() },
                )
            }

            // 撤销提示 Toast 没有动作按钮，「移出书架」这种会连分组一起丢的操作没法挽回。
            androidx.compose.material3.SnackbarHost(
                hostState = undoHost,
                modifier = androidx.compose.ui.Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = Space.navFloat),
            )

            // 悬浮底栏 叠在内容之上而不是占一行高度，页面背景一直铺到屏幕下缘。
            if (isMainTab) {
                // 短剧入口按设置里的开关决定在不在。下标不能硬编码：关掉之后「我的」是第 4 项，
                // 所以这里一律按 label 找位置，改项数不会让点击落到隔壁。
                val navItems = if (state.dramaEnabled) {
                    mainNavItems
                } else {
                    mainNavItems.filterNot { it.label == NAV_DRAMA }
                }
                val navLabels = navItems.map { it.label }
                val selectedLabel = when (screen) {
                    Screen.Shelf -> NAV_SHELF
                    Screen.Discover -> NAV_DISCOVER
                    Screen.Drama, Screen.DramaSwipe -> NAV_DRAMA
                    Screen.ZLibrary -> NAV_ZLIBRARY
                    Screen.Tools -> NAV_TOOLS
                    else -> NAV_DISCOVER
                }
                FloatingNavBar(
                    items = navItems,
                    selectedIndex = navLabels.indexOf(selectedLabel).coerceAtLeast(0),
                    onSelect = { index ->
                        when (navLabels.getOrNull(index)) {
                            NAV_SHELF -> screen = Screen.Shelf
                            NAV_DISCOVER -> {
                                if (state.hot.isEmpty() || state.feedRanked.isEmpty()) {
                                    vm.loadHot()
                                    vm.loadFeed()
                                }
                                screen = Screen.Discover
                            }
                            NAV_DRAMA -> {
                                vm.loadDramaFeed()
                                screen = Screen.Drama
                            }
                            NAV_ZLIBRARY -> {
                                vm.loadZLibrarySession()
                                screen = Screen.ZLibrary
                            }
                            NAV_TOOLS -> {
                                vm.flushStats(force = true)
                                statsSnapshot = offline.stats()
                                rulesSnapshot = vm.rules()
                                vm.refreshOffline()
                                toolsPage = ToolsPage.Overview
                                screen = Screen.Tools
                            }
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = Space.md),
                )
            }
        }
    }

    if (groupTargets.isNotEmpty()) {
        val target = groupTargets.first()
        val many = groupTargets.size > 1
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { groupTargets = emptyList() },
            title = {
                androidx.compose.material3.Text(
                    if (many) "分组 已选 ${groupTargets.size} 本" else "分组 ${target.title}"
                )
            },
            text = {
                androidx.compose.foundation.layout.Column {
                    androidx.compose.material3.OutlinedTextField(
                        value = groupDraft,
                        onValueChange = { groupDraft = it },
                        label = { androidx.compose.material3.Text("分组名（留空移出分组）", fontSize = 12.sp) },
                        singleLine = true,
                    )
                    val existing = state.shelfAll.map { it.group }.filter { it.isNotBlank() }.distinct().sorted()
                    if (existing.isNotEmpty()) {
                        androidx.compose.foundation.layout.Row(
                            androidx.compose.ui.Modifier.padding(top = 8.dp),
                            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
                        ) {
                            existing.take(3).forEach { g ->
                                androidx.compose.material3.TextButton(onClick = { groupDraft = g }) {
                                    androidx.compose.material3.Text(g, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                    // 书架点书直接进正文，详情页改从这里进。多选时没有「这一本」，不给入口。
                    if (!many) {
                        androidx.compose.material3.TextButton(onClick = {
                            groupTargets = emptyList()
                            vm.openBook(target)
                            screen = Screen.Detail(target)
                        }) { androidx.compose.material3.Text("查看书籍详情", fontSize = 12.sp) }
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    if (many) vm.moveBooksToGroup(groupTargets, groupDraft) else vm.setGroup(target, groupDraft)
                    groupTargets = emptyList()
                }) { androidx.compose.material3.Text("保存") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { groupTargets = emptyList() }) {
                    androidx.compose.material3.Text("取消")
                }
            },
        )
    }
    if (showSettings) {
        SettingsSheet(
            prefs = state.readerPrefs,
            onPrefs = { vm.setReaderPrefs(it) },
            onDismiss = { showSettings = false },
            onRetry = { showSettings = false; vm.refreshAll() },
            update = updateState,
            onCheckUpdate = { updater.check() },
            onDownloadUpdate = { updater.download() },
            onInstallUpdate = { updater.install() },
            onHotUpdate = { updater.setHotUpdate(it) },
            onUpdateSource = { source, token -> updater.saveSource(source, token) },
            onUpdateMirror = { updater.setMirror(it) },
            dramaEnabled = state.dramaEnabled,
            onDramaEnabled = { vm.setDramaEnabled(it) },
        )
    }
    // 阅读时长按「前台停留」结算 进后台立即结算并暂停计时，
    // 否则按 Home 挂一小时再回来，统计里就多出一小时。
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_START -> vm.resumeReading()
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> vm.pauseReading()
                androidx.lifecycle.Lifecycle.Event.ON_DESTROY -> vm.pauseReading()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    androidx.compose.runtime.LaunchedEffect(snackbar.value) {
        val text = snackbar.value
        if (text.isNotEmpty()) {
            android.widget.Toast.makeText(hostContext, text, android.widget.Toast.LENGTH_SHORT).show()
            snackbar.value = ""
        }
    }
}
