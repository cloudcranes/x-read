package com.alanmaster.xread.ui

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.alanmaster.xread.MainActivity
import com.alanmaster.xread.R
import com.alanmaster.xread.data.OfflineRepo
import com.alanmaster.xread.data.relativeReadLabel
import java.util.concurrent.Executors

/**
 * 桌面「继续阅读」小组件。
 *
 * 用平台自带的 AppWidget，不引 Glance 组件只显示本地进度，没有远程视图，
 * 几十行 RemoteViews 就够；新依赖只会白吃 APK 体积和 16KB 对齐的复验成本。
 *
 * 该类在 Manifest 中导出（APPWIDGET_UPDATE 是系统广播，必须收得到）。自定义的
 * [ACTION_REFRESH] 内部刷新广播**不再**挂在本组件的 intent-filter 上，改由不导出的
 * [WidgetRefreshReceiver] 接收，避免任意第三方应用 sendBroadcast 打到本组件。
 */
class ReadingWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        // 读盘要离开主线程（进度文件虽小，但 onUpdate 跑在主线程、平板首屏正好在刷新桌面）。
        // 交给不导出接收器那套「单线程串行 + 合并排队」执行器，避免每次系统更新都新起裸线程。
        WidgetRefreshReceiver.scheduleRefresh(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        // 防御纵深：即便有人把 ACTION_REFRESH 直接打到本导出组件，也只在 intent
        // 显式指向本组件时才响应——注意这只能校验「目标组件」，**不能证明发起方
        // 是本应用**（外部应用同样可用 setComponent 指向导出的本组件）。即便被
        // 外部触发，最坏也只是多一次单线程合并后的 widget 重渲染：无 IO 放大、
        // 不读也不暴露任何越权数据。真正的高频刷新入口是 exported=false 的
        // WidgetRefreshReceiver，外部触达不到。
        if (intent.action == ACTION_REFRESH && isSelfSender(context, intent)) {
            WidgetRefreshReceiver.scheduleRefresh(context)
        }
    }

    /**
     * 校验 intent 是否显式指向本导出组件。
     *
     * 注意：仅比对「目标组件」的包名与类名，**并不验证发起方身份**（导出的组件
     * 可被任意应用 setComponent 命中）。因此这里的语义是「只接受定向到本组件的
     * refresh 请求」，而非「只接受本应用发起的请求」。
     */
    private fun isSelfSender(context: Context, intent: Intent): Boolean {
        val component = intent.component ?: return false
        return component.packageName == context.packageName &&
            component.className == ReadingWidgetProvider::class.java.name
    }

    companion object {
        /** 内部广播 进度变了就刷新小组件。 */
        const val ACTION_REFRESH = "com.alanmaster.xread.ACTION_REFRESH_WIDGET"

        /** 主动刷新所有已放置的小组件：定向发给不导出的内部接收器。 */
        fun refresh(context: Context) {
            context.sendBroadcast(
                Intent(ACTION_REFRESH)
                    .setComponent(ComponentName(context, WidgetRefreshReceiver::class.java)),
            )
        }

        /** 供不导出接收器重画单个组件。 */
        internal fun renderInto(context: Context, manager: AppWidgetManager, widgetId: Int) =
            render(context, manager, widgetId)

        private fun render(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val views = RemoteViews(context.packageName, R.layout.widget_reading)
            val state = OfflineRepo.of(context).readingWidgetState()
            if (state == null) {
                views.setTextViewText(R.id.widget_title, context.getString(R.string.widget_reading_empty_title))
                views.setTextViewText(R.id.widget_subtitle, context.getString(R.string.widget_reading_empty_hint))
                views.setTextViewText(R.id.widget_hint, "")
                views.setOnClickPendingIntent(R.id.widget_root, launchIntent(context, null))
            } else {
                views.setTextViewText(
                    R.id.widget_title,
                    state.title.ifEmpty { context.getString(R.string.widget_reading_untitled) },
                )
                views.setTextViewText(
                    R.id.widget_subtitle,
                    listOf(state.author, state.chapterLabel).filter { it.isNotEmpty() }.joinToString(" "),
                )
                views.setTextViewText(
                    R.id.widget_hint,
                    context.getString(
                        R.string.widget_reading_hint,
                        relativeReadLabel(state.lastReadAt),
                    ),
                )
                views.setOnClickPendingIntent(R.id.widget_root, launchIntent(context, state))
            }
            manager.updateAppWidget(widgetId, views)
        }

        /** 点组件直接回到上次那本书的阅读位置。 */
        private fun launchIntent(context: Context, state: com.alanmaster.xread.data.ReadingWidgetState?): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (state != null) {
                    putExtra(MainActivity.EXTRA_BOOK_ID, state.bookId)
                    putExtra(MainActivity.EXTRA_BOOK_SOURCE, state.source)
                    putExtra(MainActivity.EXTRA_BOOK_TITLE, state.title)
                    putExtra(MainActivity.EXTRA_BOOK_AUTHOR, state.author)
                }
            }
            return PendingIntent.getActivity(
                context,
                state?.bookId?.hashCode() ?: 0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}

/**
 * 内部刷新广播的专用接收器：Manifest 里 `android:exported="false"`，只接收本应用通过
 * [ReadingWidgetProvider.refresh] 定向发出的 `ACTION_REFRESH`。
 *
 * 与导出的 [ReadingWidgetProvider] 拆开的原因：导出的 AppWidget provider 必须能收系统
 * 广播，一旦把自定义 action 也塞进它的 intent-filter，任意第三方应用都能无偿
 * `sendBroadcast` 触发刷新。此前每次触发都 `goAsync()` 新起裸线程，高频广播可耗尽线程
 * （OOM/ANR）。现在：
 *   - 自定义 action 只进本不导出组件，外部应用发不过来；
 *   - 刷新用**单线程串行**执行器 + 至多一个未完成标记，重复广播合并为「已排队」，
 *     线程数不随广播速率增长。
 */
class WidgetRefreshReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ReadingWidgetProvider.ACTION_REFRESH) return
        scheduleRefresh(context)
    }

    companion object {
        /** 串行单线程：同一时刻最多一个刷新在跑，避免并发重建 RemoteViews。 */
        private val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "reading-widget-refresh").apply { isDaemon = true }
        }

        /** 已有刷新在排队时，新的广播直接合并丢弃，杜绝无上限堆积。 */
        @Volatile
        private var refreshPending = false

        fun scheduleRefresh(context: Context) {
            synchronized(executor) {
                if (refreshPending) return
                refreshPending = true
            }
            val app = context.applicationContext
            executor.execute {
                try {
                    val manager = AppWidgetManager.getInstance(app)
                    val ids = manager.getAppWidgetIds(
                        ComponentName(app, ReadingWidgetProvider::class.java),
                    )
                    ids.forEach { id ->
                        ReadingWidgetProvider.renderInto(app, manager, id)
                    }
                } finally {
                    synchronized(executor) { refreshPending = false }
                }
            }
        }
    }
}
