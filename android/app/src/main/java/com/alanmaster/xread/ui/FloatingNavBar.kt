package com.alanmaster.xread.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alanmaster.xread.data.AppTheme

/** 悬浮底栏的一项。 */
data class FloatingNavItem(val icon: ImageVector, val label: String)

/**
 * 悬浮底栏。
 *
 * 与 Material 的 [androidx.compose.material3.NavigationBar] 不同，它不占布局高度
 * 由调用方叠在内容之上，内容从它背后滚过去。这样底部不再是死板的通栏色块，
 * 页面背景能一直延伸到屏幕下缘。
 *
 * 每个入口都常显图标 + 文字（选中项文字加粗、配色区分），实际入口数由调用方
 * mainNavItems 决定（当前 5 项：书架 / 发现 / 短剧 / Z-Library / 我的）。
 * 文字只是视觉冗余，图标始终带 contentDescription，读屏不依赖文字。
 */
@Composable
fun FloatingNavBar(
    items: List<FloatingNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 云台是「白面 + 细边 + 投影」的胶囊；墨白没有投影，改成 1dp 墨线描边的直角条。
    val t = LocalTokens.current
    val ink = LocalAppTheme.current == AppTheme.INK
    Surface(
        modifier = modifier,
        shape = if (ink) RoundedCornerShape(t.radiusCard) else RoundedCornerShape(percent = 50),
        color = t.surface,
        border = BorderStroke(1.dp, if (ink) t.inkStroke else t.rule),
        shadowElevation = if (ink) 0.dp else 12.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEachIndexed { index, item ->
                val selected = index == selectedIndex
                val tint = if (selected) t.accent else t.ink2
                Column(
                    modifier = Modifier
                        .clip(
                            if (ink) RoundedCornerShape(t.radiusChip) else RoundedCornerShape(percent = 50),
                        )
                        .clickable(role = Role.Tab) { onSelect(index) }
                        .background(
                            when {
                                !selected -> Color.Transparent
                                ink -> t.accentBg
                                else -> t.accent.copy(alpha = 0.12f)
                            },
                        )
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = item.label,
                        tint = tint,
                        modifier = Modifier.size(21.dp),
                    )
                    Text(
                        text = item.label,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = tint,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}
