package com.quge.kuaidi.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.Crossfade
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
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

@Composable
fun HomeScreen(clipboardPrompt: String? = null, onClipboardResult: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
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
    // 只有存码 Tab 的首页显示右下角的圆形「+」
    val showAddButton = currentRoute == null && selectedTab == 1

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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBackground)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            // 页面切换：进入时从右侧轻微滑入，返回时反向；引导页首次出现不做动画
            AnimatedContent(
                targetState = currentRoute,
                transitionSpec = { pageTransition(initialState, targetState) },
                label = "page",
            ) { page ->
                // 动画容器会把一次切换中的各页叠放在一起，页内元素必须自己用 Column 排列，
                // 否则标题行、Tab 栏和内容区会全部重叠在左上角
                Column(Modifier.fillMaxWidth()) {
                    if (page == null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, end = 14.dp, top = 16.dp),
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
                        TabBar(
                            selectedTab = selectedTab,
                            onTabSelected = { selectedTab = it },
                            modifier = Modifier.padding(start = 20.dp, top = 6.dp, bottom = 10.dp),
                        )
                        Crossfade(targetState = selectedTab, animationSpec = tween(150), label = "tabContent") { tab ->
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
                        }
                    } else {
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
                    }
                }
            }
            // 存码页底部留出圆形「+」的位置，避免挡住最后一条
            Spacer(Modifier.height(if (showAddButton) 96.dp else 28.dp))
        }

        if (showAddButton) {
            AddButton(
                onClick = { showManualAdd = true },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = 24.dp),
            )
        }

        undoState?.let { state ->
            UndoPill(
                message = state.message,
                onUndo = {
                    state.onUndo()
                    undo = null
                },
                // 圆形「+」出现时，撤销条上移，避免互相遮挡
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (showAddButton) 96.dp else 24.dp),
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
// ---------- Tab 栏 ----------

/** 页面层级：数值大的页面在更深层，进入时从右侧滑入，返回时反向。 */
private fun pageDepth(route: StorageRoute?): Int = when (route) {
    null -> 0
    StorageRoute.Status, StorageRoute.Completed -> 1
    is StorageRoute.Detail, StorageRoute.Guide -> 2
}

/** 页面切换动画：新页面淡入并滑动约十分之一屏宽，旧页面同时淡出。 */
private fun pageTransition(from: StorageRoute?, to: StorageRoute?): ContentTransform {
    val direction = if (pageDepth(to) >= pageDepth(from)) 1 else -1
    return (fadeIn(tween(220)) + slideInHorizontally(tween(220)) { direction * it / 10 }) togetherWith
        (fadeOut(tween(150)) + slideOutHorizontally(tween(150)) { -direction * it / 10 })
}

@Composable
private fun TabBar(selectedTab: Int, onTabSelected: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier = modifier) {
        TabLabel(label = "取件", selected = selectedTab == 0, onClick = { onTabSelected(0) })
        Spacer(Modifier.width(24.dp))
        TabLabel(label = "存码", selected = selectedTab == 1, onClick = { onTabSelected(1) })
    }
}

@Composable
private fun TabLabel(label: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            fontSize = 16.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) Primary else TextSecondary,
        )
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .width(if (selected) 24.dp else 24.dp)
                .height(3.dp)
                .clip(CircleShape)
                .background(if (selected) Primary else Color.Transparent),
        )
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

/** 存码页右下角的圆形「+」，点击手动录入。 */
@Composable
private fun AddButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = tween(150),
        label = "addButtonScale",
    )

    Surface(
        modifier = modifier
            .size(56.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        shape = CircleShape,
        color = Primary,
        shadowElevation = 6.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            PlusIcon(Modifier.size(24.dp), color = Color.White)
        }
    }
}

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
