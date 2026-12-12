package com.quge.kuaidi.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quge.kuaidi.model.Destinations
import com.quge.kuaidi.model.LaunchTarget
import com.quge.kuaidi.core.CodeRecord
import com.quge.kuaidi.core.IngestResult
import com.quge.kuaidi.storage.CodeStore
import com.quge.kuaidi.util.AppPrefs
import com.quge.kuaidi.util.DeepLinkLauncher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(clipboardPrompt: String? = null, onClipboardResult: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 底部 TabBar 与左右滑动共用同一个分页状态：0 取件，1 存码
    val pagerState = rememberPagerState(initialPage = 0) { 2 }
    val selectedTab = pagerState.currentPage
    // 两个 Tab 各自记住上下滚动的位置，切走再切回不会跳回顶部
    val tabScrollStates = listOf(rememberScrollState(), rememberScrollState())
    // 首次打开先进入权限引导；从「设置」页再次进入时不显示「跳过」
    var route by remember {
        mutableStateOf<StorageRoute?>(
            if (AppPrefs.isPermissionGuideDone(context)) null else StorageRoute.Guide,
        )
    }
    var showGuideSkip by remember { mutableStateOf(!AppPrefs.isPermissionGuideDone(context)) }
    val finishGuide = {
        AppPrefs.markPermissionGuideDone(context)
        showGuideSkip = false
        route = null
    }
    var showManualAdd by remember { mutableStateOf(false) }
    var manualNotice by remember { mutableStateOf<String?>(null) }
    var undo by remember { mutableStateOf<UndoState?>(null) }
    var undoToken by remember { mutableIntStateOf(0) }

    val currentRoute = route
    // 引导页按返回键等同于「跳过」
    BackHandler(enabled = currentRoute != null) {
        if (currentRoute == StorageRoute.Guide) finishGuide() else route = null
    }

    LaunchedEffect(manualNotice) {
        if (manualNotice != null) {
            delay(2000)
            manualNotice = null
        }
    }
    val undoState = undo
    LaunchedEffect(undoState?.token) {
        if (undoState != null) {
            delay(5_000)
            undo = null
        }
    }

    fun handleAction(action: SwipeActionKind, record: CodeRecord) {
        undoToken += 1
        when (action) {
            SwipeActionKind.DONE -> {
                CodeStore.markDone(context, record.id)
                undo = UndoState(undoToken, "已标记为已取件") { CodeStore.restore(context, record.id) }
            }
            SwipeActionKind.RESTORE -> {
                CodeStore.restore(context, record.id)
                undo = UndoState(undoToken, "已恢复为待取") { CodeStore.markDone(context, record.id) }
            }
            SwipeActionKind.DELETE -> {
                CodeStore.delete(context, record.id)
                undo = UndoState(undoToken, "已删除") { CodeStore.undoDelete(context, record.id) }
            }
        }
    }

    // 首页始终留在最底层；进入二级页时缩小、变淡，返回时恢复原样
    val onSubPage = currentRoute != null
    val homeScale by animateFloatAsState(if (onSubPage) 0.94f else 1f, tween(240), label = "homeScale")
    val homeAlpha by animateFloatAsState(if (onSubPage) 0.6f else 1f, tween(240), label = "homeAlpha")
    // 返回时 route 已清空，退场动画期间仍需要知道刚离开的是哪个二级页
    var lastSubPage by remember { mutableStateOf<StorageRoute?>(null) }
    SideEffect { if (currentRoute != null) lastSubPage = currentRoute }

    // 导航栏留白由首页底部的 TabBar 或二级页自己处理，这样 TabBar 的白底能铺到屏幕最底部
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBackground)
            .statusBarsPadding(),
    ) {
        // 最底层：首页始终留在原位
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = homeScale
                    scaleY = homeScale
                    alpha = homeAlpha
                },
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 14.dp, top = 16.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "取个快递",
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        // 应用级设置入口
                        HeaderIconButton(onClick = { route = StorageRoute.Status }) {
                            SettingsIcon(Modifier.size(20.dp))
                        }
                    }
                    // 首页左右滑动切换「取件」「存码」，与底部 TabBar 联动。
                    // 分页区域占满标题下方的全部高度，内容不满一屏时下方的空白也能滑动切换。
                    // 启动时把相邻页面一并建好，避免第一次滑动时边跟手移动边创建整页内容而掉帧
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        beyondViewportPageCount = 1,
                    ) { tab ->
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(tabScrollStates[tab]),
                        ) {
                            when (tab) {
                                0 -> JumpTabContent()
                                else -> StorageTabContent(
                                    notice = manualNotice,
                                    onOpenDetail = { route = StorageRoute.Detail(it) },
                                    onOpenCompleted = { route = StorageRoute.Completed },
                                    onManualAdd = { showManualAdd = true },
                                    onAction = ::handleAction,
                                )
                            }
                            // 底部留出撤销条的位置，避免盖住最后一条
                            Spacer(Modifier.height(if (tab == 1) 72.dp else 28.dp))
                        }
                    }
                    // 底部 TabBar 属于首页：进入二级页时随首页一起缩小，再被上层页面盖住
                    BottomTabBar(
                        selectedTab = selectedTab,
                        onTabSelected = { tab -> scope.launch { pagerState.animateScrollToPage(tab) } },
                    )
                }
        }

        // 最上层：二级页从右侧整页盖上来，返回时向右滑走，露出下面的首页。
        // 首次启动直接进入权限引导时，这一层一开始就是显示状态，不播放进入动画
        AnimatedVisibility(
            visible = onSubPage,
            enter = slideInHorizontally(tween(240)) { fullWidth -> fullWidth },
            exit = slideOutHorizontally(tween(240)) { fullWidth -> fullWidth },
            modifier = Modifier.fillMaxSize(),
        ) {
            // 二级页之间切换时，内容交叉淡化，底色保持不变，不会露出下层页面
            AnimatedContent(
                targetState = currentRoute ?: lastSubPage,
                transitionSpec = { subPageTransition() },
                label = "subPage",
                modifier = Modifier
                    .fillMaxSize()
                    .background(AppBackground),
            ) { page ->
                if (page != null) {
                // 二级页自带底色，才能把下层页面完全盖住
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(AppBackground)
                        .verticalScroll(rememberScrollState())
                        .navigationBarsPadding(),
                ) {
                    when (page) {
                        is StorageRoute.Detail -> StorageDetailScreen(
                            recordId = page.recordId,
                            onBack = { route = null },
                            onAction = ::handleAction,
                        )
                        StorageRoute.Completed -> StorageCompletedScreen(
                            onBack = { route = null },
                            onAction = ::handleAction,
                        )
                        StorageRoute.Status -> StorageStatusScreen(
                            onBack = { route = null },
                            onOpenGuide = { route = StorageRoute.Guide },
                            onCleared = { manualNotice = "已清空" },
                        )
                        StorageRoute.Guide -> PermissionGuideScreen(
                            showSkip = showGuideSkip,
                            onFinish = finishGuide,
                            onSkip = finishGuide,
                        )
                    }
                    Spacer(Modifier.height(28.dp))
                }
                }
            }
        }

        undoState?.let { state ->
            UndoPill(
                message = state.message,
                onUndo = {
                    state.onUndo()
                    undo = null
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 20.dp),
            )
        }
    }

    if (showManualAdd) {
        ManualAddDialog(
            onDismiss = { showManualAdd = false },
            onSave = { text ->
                showManualAdd = false
                CodeStore.addManual(context, text) { result ->
                    manualNotice = if (result == IngestResult.INSERTED) "已保存" else "没有新增记录"
                }
            },
        )
    }

    clipboardPrompt?.let { text ->
        ClipboardConfirmDialog(
            text = text,
            onSave = { onClipboardResult(true) },
            onDismiss = { onClipboardResult(false) },
        )
    }
}
// ---------- 底部 TabBar ----------

/** 二级页之间切换时只做内容交叉淡化，底色不变。 */
private fun subPageTransition(): ContentTransform = fadeIn(tween(150)) togetherWith fadeOut(tween(150))

@Composable
private fun BottomTabBar(selectedTab: Int, onTabSelected: (Int) -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier = modifier.fillMaxWidth(), color = CardSurface) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(thickness = 0.75.dp, color = Outline)
            Row(modifier = Modifier.fillMaxWidth().height(60.dp)) {
                BottomTabItem(
                    label = "取件",
                    selected = selectedTab == 0,
                    onClick = { onTabSelected(0) },
                ) { color -> PackageIcon(Modifier.size(22.dp), color = color) }
                BottomTabItem(
                    label = "存码",
                    selected = selectedTab == 1,
                    onClick = { onTabSelected(1) },
                ) { color -> TicketIcon(Modifier.size(22.dp), color = color) }
            }
        }
    }
}

@Composable
private fun RowScope.BottomTabItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = tween(150),
        label = "bottomTabScale",
    )
    val color = if (selected) Primary else TextSecondary

    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        icon(color)
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            color = color,
        )
    }
}

/** 取件图标：带胶带的线框纸箱 */
@Composable
private fun PackageIcon(modifier: Modifier = Modifier, color: Color) {
    Canvas(modifier = modifier) {
        val unit = size.width / 24f
        fun at(x: Float, y: Float) = Offset(x * unit, y * unit)
        val stroke = 1.7.dp.toPx()
        val outline = Path().apply {
            moveTo(12f * unit, 3.5f * unit)
            lineTo(20.5f * unit, 8f * unit)
            lineTo(20.5f * unit, 16f * unit)
            lineTo(12f * unit, 20.5f * unit)
            lineTo(3.5f * unit, 16f * unit)
            lineTo(3.5f * unit, 8f * unit)
            close()
        }
        drawPath(
            path = outline,
            color = color,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawLine(color, at(3.5f, 8f), at(12f, 12.5f), stroke, StrokeCap.Round)
        drawLine(color, at(20.5f, 8f), at(12f, 12.5f), stroke, StrokeCap.Round)
        drawLine(color, at(12f, 12.5f), at(12f, 20.5f), stroke, StrokeCap.Round)
        // 封箱胶带
        drawLine(color, at(7.75f, 5.75f), at(16.25f, 10.25f), stroke * 0.7f, StrokeCap.Round)
    }
}

/** 存码图标：中间带虚线的取件码小票 */
@Composable
private fun TicketIcon(modifier: Modifier = Modifier, color: Color) {
    Canvas(modifier = modifier) {
        val unit = size.width / 24f
        val stroke = 1.7.dp.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(3.5f * unit, 6f * unit),
            size = Size(17f * unit, 12f * unit),
            cornerRadius = CornerRadius(2.5f * unit),
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        // 票根分隔线
        drawLine(
            color = color,
            start = Offset(15.5f * unit, 8.5f * unit),
            end = Offset(15.5f * unit, 15.5f * unit),
            strokeWidth = stroke * 0.7f,
            cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.6f * unit, 2f * unit)),
        )
        // 票面文字
        drawLine(color, Offset(6.5f * unit, 10.5f * unit), Offset(12.5f * unit, 10.5f * unit), stroke * 0.7f, StrokeCap.Round)
        drawLine(color, Offset(6.5f * unit, 13.5f * unit), Offset(10f * unit, 13.5f * unit), stroke * 0.7f, StrokeCap.Round)
    }
}

// ---------- 取件 Tab ----------

/** 取件码栏的跳转说明 */
private val PickupCodeTips = listOf(
    "菜鸟" to "直达菜鸟首页",
    "淘宝" to "直达淘宝身份码页面",
    "拼多多" to "直达拼多多身份码界面",
)

/** 待取快递栏的跳转说明 */
private val PendingTips = listOf(
    "淘宝" to "直达淘宝待取列表",
    "拼多多" to "直达拼多多待取列表",
    "京东" to "打开京东全部订单列表",
    "小红书" to "打开小红书全部订单列表",
    "抖音" to "打开抖音商城页",
)

@Composable
private fun JumpTabContent() {
    val context = LocalContext.current

    Column(Modifier.padding(horizontal = 20.dp)) {
        SectionHeader(
            text = "取件码",
            tips = PickupCodeTips,
            modifier = Modifier.padding(top = 6.dp),
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Destinations.pickupCodes.forEach { target ->
                JumpCard(target = target, modifier = Modifier.weight(1f)) {
                    DeepLinkLauncher.open(context, target)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        SectionHeader(text = "查询待取快递", tips = PendingTips)
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Destinations.pendingList.forEach { target ->
                PendingRow(target = target) {
                    DeepLinkLauncher.open(context, target)
                }
            }
        }
    }
}

@Composable
internal fun SectionHeader(
    text: String,
    tips: List<Pair<String, String>>? = null,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    var showTips by remember { mutableStateOf(false) }

    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(4.dp)
                .clip(CircleShape)
                .background(Primary),
        )
        Spacer(Modifier.width(6.dp))
        Text(text = text, fontSize = 13.sp, color = TextSecondary)
        if (trailing != null || tips != null) Spacer(Modifier.weight(1f))
        if (trailing != null) trailing()
        if (tips != null) InfoButton(onClick = { showTips = true })
    }

    if (showTips && tips != null) {
        TipsDialog(title = text, tips = tips, onDismiss = { showTips = false })
    }
}

/** 标题右侧的小图标按钮（24dp 点击区域，无涟漪） */
@Composable
internal fun HeaderIconButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}
/** 标题右侧的提示小图标 */
@Composable
internal fun InfoButton(onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(15.dp)) {
            val stroke = 1.4.dp.toPx()
            drawCircle(
                color = TextSecondary,
                radius = size.minDimension / 2 - stroke / 2,
                style = Stroke(width = stroke),
            )
            drawCircle(
                color = TextSecondary,
                radius = stroke * 0.75f,
                center = Offset(size.width / 2, size.height * 0.31f),
            )
            drawLine(
                color = TextSecondary,
                start = Offset(size.width / 2, size.height * 0.45f),
                end = Offset(size.width / 2, size.height * 0.7f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
    }
}

/** 跳转说明弹窗 */
@Composable
internal fun TipsDialog(title: String, tips: List<Pair<String, String>>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = CardSurface,
        title = {
            Text(
                text = "${title}跳转说明",
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = TextPrimary,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                tips.forEach { (name, desc) ->
                    Row {
                        Text(
                            text = name,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = Primary,
                            modifier = Modifier.width(52.dp),
                        )
                        Text(text = desc, fontSize = 13.sp, color = TextSecondary)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "知道了", fontSize = 14.sp, color = Primary)
            }
        },
    )
}

@Composable
private fun JumpCard(target: LaunchTarget, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = tween(150),
        label = "jumpCardScale",
    )

    Surface(
        modifier = modifier
            .height(96.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        shape = RoundedCornerShape(24.dp),
        color = CardSurface,
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Image(
                painter = painterResource(target.iconRes),
                contentDescription = target.label,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = target.label,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = TextPrimary,
            )
        }
    }
}

@Composable
private fun PendingRow(target: LaunchTarget, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = tween(150),
        label = "pendingRowScale",
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        shape = RoundedCornerShape(16.dp),
        color = CardSurface,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painter = painterResource(target.iconRes),
                contentDescription = target.label,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = target.label,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = TextPrimary,
                modifier = Modifier.weight(1f),
            )
            ChevronIcon()
        }
    }
}

// ---------- 自绘图标 ----------
@Composable
internal fun ChevronIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(18.dp)) {
        val stroke = 2.dp.toPx()
        val w = size.width
        val h = size.height
        drawLine(
            color = Primary,
            start = Offset(w * 0.38f, h * 0.24f),
            end = Offset(w * 0.62f, h * 0.5f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = Primary,
            start = Offset(w * 0.62f, h * 0.5f),
            end = Offset(w * 0.38f, h * 0.76f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
internal fun PlusIcon(modifier: Modifier = Modifier, color: Color = Primary) {
    Canvas(modifier = modifier.size(20.dp)) {
        val stroke = 2.dp.toPx()
        val w = size.width
        val h = size.height
        drawLine(
            color = color,
            start = Offset(w * 0.2f, h * 0.5f),
            end = Offset(w * 0.8f, h * 0.5f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = color,
            start = Offset(w * 0.5f, h * 0.2f),
            end = Offset(w * 0.5f, h * 0.8f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}
