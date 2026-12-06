package com.alanmaster.xread.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.alanmaster.xread.data.ThemePrefs

/**
 * 外壳主题偏好的落盘。
 *
 * 与仓库里其它偏好一致，用 `SharedPreferences`（无 DataStore 依赖）：
 * 备份走 `data/Backup.kt`，书架视图走 `ui/ShelfScreen.kt`，短剧弹幕走 `ui/DramaScreen.kt`。
 */
private const val THEME_FILE = "app_theme"
private const val KEY_THEME = "theme"
private const val KEY_DARK = "dark_mode"

object ThemeStore {
    /** 读不到或值非法都回落默认（云台 + 跟随系统）。 */
    fun load(context: Context): ThemePrefs {
        val sp = context.getSharedPreferences(THEME_FILE, Context.MODE_PRIVATE)
        return ThemePrefs.from(sp.getString(KEY_THEME, null), sp.getString(KEY_DARK, null)).normalized()
    }

    fun save(context: Context, prefs: ThemePrefs) {
        val normalized = prefs.normalized()
        context.getSharedPreferences(THEME_FILE, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_THEME, normalized.theme.key)
            .putString(KEY_DARK, normalized.darkMode.key)
            .apply()
    }
}

/** 当前主题偏好 + 更新入口。更新会立刻换肤并落盘。 */
class ThemePrefsState(
    val prefs: ThemePrefs,
    val update: (ThemePrefs) -> Unit,
)

/** 在根布局读一次即可；切换主题立即生效并持久化。 */
@Composable
fun rememberThemePrefs(): ThemePrefsState {
    val context = LocalContext.current
    var prefs by remember { mutableStateOf(ThemeStore.load(context)) }
    return remember(prefs) {
        ThemePrefsState(prefs) { next ->
            val normalized = next.normalized()
            prefs = normalized
            ThemeStore.save(context, normalized)
        }
    }
}
