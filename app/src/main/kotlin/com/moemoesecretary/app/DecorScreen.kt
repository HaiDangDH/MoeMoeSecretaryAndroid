package com.moemoesecretary.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.moemoesecretary.core.InteractionConstants
import com.moemoesecretary.overlay.DecorBridge
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Nền tạm của màn decor (bước 4 thay bằng ảnh nền từ tệp nén). */
private val DecorBackground = Brush.verticalGradient(listOf(Color(0xFF243B55), Color(0xFF0F172A)))
private val DecorScrim = Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)))
private val PinkNotice = Color(0xFFFFB6C9)

/** Font nét dày (Be Vietnam Pro, giấy phép OFL, có đủ dấu tiếng Việt) cho mọi chữ trên màn decor. */
private val DecorFont = FontFamily(
    Font(R.font.be_vietnam_pro_semibold, FontWeight.SemiBold),
    Font(R.font.be_vietnam_pro_bold, FontWeight.Bold),
)

/** Cỡ chữ ngày tháng = 2/3 cỡ cũ (cũ: 0,05 × chiều cao khung). */
private const val DATE_TEXT_FRACTION = 0.05f * 2f / 3f

/** Nút tròn chỉ có biểu tượng (đổi trang phục, thoát). */
private val DecorButtonSize = 44.dp

/**
 * Màn hình decor: một bố cục NGANG duy nhất, mọi cỡ tính theo kích thước khung thật (không dùng số cố định) nên cùng thiết kế chạy trên
 * điện thoại, máy tính bảng và chế độ chia đôi màn hình. Nhân vật ở giữa; đồng hồ + ngày + pin góc dưới phải; phụ đề góc dưới trái;
 * nút đổi trang phục góc trên trái (chạm = bộ kế, nhấn giữ = danh sách); chạm vùng trống = hiện nút "Thoát" tự ẩn.
 * Màn này KHÔNG có engine: chạm / đổi trang phục đi qua [DecorBridge].
 */
@Composable
internal fun DecorScreen(ui: DecorBridge.Ui, backgroundChoice: String?, onExit: () -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current
    var exitTick by remember { mutableIntStateOf(0) }
    var exitVisible by remember { mutableStateOf(false) }
    var listOpen by remember { mutableStateOf(false) }

    // Nền: nạp ở luồng nền theo lựa chọn trong cài đặt (null = cài đặt chưa đọc xong: chưa nạp, khỏi chớp ảnh mặc định rồi mới đổi ảnh đã chọn).
    // Trong lúc chờ (hoặc nếu ảnh nào cũng hỏng) màn hình vẫn có nền gradient tối ở dưới.
    val background by produceState<ImageBitmap?>(null, backgroundChoice) {
        val choice = backgroundChoice
        value = if (choice == null) null else withContext(Dispatchers.IO) { DecorImages.loadChoice(context, choice)?.asImageBitmap() }
    }
    val backgroundAlpha by animateFloatAsState(if (background != null) 1f else 0f, tween(400), label = "decorBackground")

    BackHandler(enabled = listOpen) { listOpen = false } // Back khi danh sách đang mở: đóng danh sách trước; còn lại Back đóng cả màn (mặc định)
    LaunchedEffect(exitTick) { // mỗi lần chạm vùng trống bắt đầu lại đồng hồ tự ẩn
        if (exitTick > 0) {
            exitVisible = true
            delay(DecorLogic.EXIT_BUTTON_MS)
            exitVisible = false
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(DecorBackground).pointerInput(Unit) { detectTapGestures { exitTick++ } }) {
        val boxW = constraints.maxWidth.toFloat()
        val boxH = constraints.maxHeight.toFloat()
        val hDp = with(density) { boxH.toDp().value } // chiều cao khung (giá trị dp): mọi cỡ chữ / biểu tượng tỉ lệ theo đây
        val safe = Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 24.dp, vertical = 16.dp)

        // nền phủ toàn màn hình, cắt và phóng to cho vừa (nằm dưới cùng)
        background?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = backgroundAlpha) }

        // làm tối nhẹ phần dưới cho chữ dễ đọc (nằm dưới nhân vật)
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height((hDp * 0.4f).dp).background(DecorScrim))

        val sprite = ui.sprite
        if (sprite != null) {
            val (cw, ch) = DecorLogic.fitCharacter(boxW, boxH, sprite.width, sprite.height)
            val image = remember(sprite) { sprite.asImageBitmap() }
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.align(Alignment.Center)
                    .size(with(density) { cw.toDp() }, with(density) { ch.toDp() })
                    .decorHover() // lơ lửng; đặt trước pointerInput để vùng chạm đi theo nhân vật
                    .pointerInput(Unit) { detectCharacterGestures(onTap = { DecorBridge.tap() }, onHold = { DecorBridge.longPress() }) },
            )
        } else {
            Text(tr("Đang nạp nhân vật…", "Loading character…"), Modifier.align(Alignment.Center), color = Color.White.copy(alpha = 0.8f))
        }

        OutfitButton(
            modifier = Modifier.align(Alignment.TopStart).then(safe),
            onNext = { DecorBridge.nextSkin() },
            onList = { if (ui.skinLabels.isNotEmpty()) listOpen = true },
        )

        ui.subtitle?.let { sub ->
            SubtitleBox(sub, hDp, Modifier.align(Alignment.BottomStart).then(safe).widthIn(max = with(density) { (boxW * 0.4f).toDp() }))
        }

        ClockBlock(hDp, Modifier.align(Alignment.BottomEnd).then(safe))

        if (exitVisible) {
            Box(
                Modifier.align(Alignment.TopEnd).then(safe).size(DecorButtonSize).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f))
                    .clickable { onExit() },
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(R.drawable.ic_decor_close), contentDescription = tr("Thoát", "Exit"), modifier = Modifier.size(22.dp), tint = Color.White) }
        }

        if (listOpen) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { listOpen = false },
            ) {
                Column(
                    Modifier.align(Alignment.Center).widthIn(max = 360.dp).heightIn(max = (hDp * 0.8f).dp)
                        .clip(RoundedCornerShape(16.dp)).background(Color(0xFF1E293B)).padding(vertical = 8.dp),
                ) {
                    Text(tr("Chọn trang phục", "Choose outfit"), Modifier.padding(horizontal = 20.dp, vertical = 10.dp), color = Color.White, fontWeight = FontWeight.Bold)
                    LazyColumn {
                        itemsIndexed(ui.skinLabels) { i, label ->
                            val current = i == ui.skinIndex
                            Text(
                                label,
                                Modifier.fillMaxWidth().clickable { DecorBridge.selectSkin(i); listOpen = false }.padding(horizontal = 20.dp, vertical = 12.dp),
                                color = if (current) PinkNotice else Color.White,
                                fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Chạm ngắn = [onTap]; giữ đủ [InteractionConstants.HOLD_MS] = [onHold] một lần (Pledge). Cùng ngưỡng với nhân vật nổi. */
private suspend fun PointerInputScope.detectCharacterGestures(onTap: () -> Unit, onHold: () -> Unit) {
    awaitEachGesture {
        val down = awaitFirstDown()
        down.consume() // vùng nhân vật nuốt cú chạm: cha (vùng trống) không hiện nút Thoát
        var released: PointerInputChange? = null
        val finished = withTimeoutOrNull(InteractionConstants.HOLD_MS) {
            released = waitForUpOrCancellation()
            true
        }
        if (finished == null) {
            onHold()
            waitForUpOrCancellation() // nuốt lần nhả tay
        } else if (released != null) {
            released?.consume()
            onTap()
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun OutfitButton(modifier: Modifier, onNext: () -> Unit, onList: () -> Unit) {
    Box(
        modifier.size(DecorButtonSize).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)).combinedClickable(onClick = onNext, onLongClick = onList),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_decor_outfit), contentDescription = tr("Đổi trang phục", "Change outfit"), modifier = Modifier.size(22.dp), tint = Color.White)
    }
}

/** Phụ đề: chỉ có chữ (đổ bóng cho dễ đọc), không có nền đen phía sau. Cỡ chữ theo [DecorLogic.subtitleTextSp]. */
@Composable
private fun SubtitleBox(sub: DecorBridge.Subtitle, hDp: Float, modifier: Modifier) {
    val sizeSp = DecorLogic.subtitleTextSp(hDp)
    Row(
        modifier,
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy((sizeSp * 0.6f).dp),
    ) {
        if (sub.hasVoice) Icon(painterResource(R.drawable.ic_decor_volume), contentDescription = null, modifier = Modifier.size((sizeSp * 1.3f).dp), tint = Color.White)
        Column {
            if (sub.notice.isNotEmpty()) Text(sub.notice, style = shadowStyle((sizeSp * 0.8f).sp, FontWeight.Bold, PinkNotice, strong = true))
            if (sub.text.isNotEmpty()) Text(sub.text, style = shadowStyle(sizeSp.sp, FontWeight.SemiBold, strong = true), maxLines = 6, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun shadowStyle(size: TextUnit, weight: FontWeight, color: Color = Color.White, strong: Boolean = false) =
    TextStyle(
        color = color, fontSize = size, fontWeight = weight, fontFamily = DecorFont,
        shadow = if (strong) Shadow(Color.Black.copy(alpha = 0.9f), Offset(1.5f, 1.5f), 6f) else Shadow(Color.Black.copy(alpha = 0.6f), Offset(2f, 2f), 8f),
    )

/**
 * Đồng hồ góc dưới phải, căn lề phải như Azur Lane: giờ ở trên; hàng dưới có pin (trái) và ngày (phải), hai đầu thẳng với mép giờ.
 * Giờ tự cập nhật ở đầu mỗi phút; ngày theo ngôn ngữ trong Cài đặt.
 */
@Composable
private fun ClockBlock(hDp: Float, modifier: Modifier) {
    val context = LocalContext.current
    val lang = LocalLang.current
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(DecorLogic.msToNextMinute(value))
        }
    }
    val battery by rememberBattery()
    val zone = ZoneId.systemDefault()
    val locale = remember(lang) { Locale.forLanguageTag(lang) }
    val is24 = DateFormat.is24HourFormat(context)

    // IntrinsicSize.Max: khối rộng bằng phần tử rộng nhất, nên hàng pin / ngày dàn đều tới hai mép của khối
    Column(modifier.width(IntrinsicSize.Max), horizontalAlignment = Alignment.End) {
        Text(DecorLogic.formatTime(now, zone, locale, is24), style = shadowStyle((hDp * 0.20f).sp, FontWeight.Bold))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            battery.percent?.let { percent -> BatteryReadout(percent, battery.charging, hDp * DecorLogic.BATTERY_TEXT_FRACTION) }
            Spacer(Modifier.weight(1f).widthIn(min = 16.dp))
            Text(
                DecorLogic.formatDate(now, zone, locale),
                style = shadowStyle((hDp * DATE_TEXT_FRACTION).sp, FontWeight.SemiBold),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Biểu tượng pin + số %: cùng một hàng, biểu tượng cao xấp xỉ chữ số (chữ số của font này nằm đúng giữa dòng nên căn giữa là thẳng hàng). */
@Composable
private fun BatteryReadout(percent: Int, charging: Boolean, sizeSp: Float) {
    val iconH = with(LocalDensity.current) { (sizeSp * 0.85f).sp.toDp() } // đổi sp -> dp để biểu tượng theo kịp cỡ chữ khi người dùng đổi cỡ chữ hệ thống
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(iconH * 0.4f)) {
        BatteryIcon(percent, charging, Modifier.size(iconH * 1.9f, iconH))
        Text("$percent%", style = shadowStyle(sizeSp.sp, FontWeight.SemiBold))
    }
}

@Composable
private fun BatteryIcon(percent: Int, charging: Boolean, modifier: Modifier) {
    Canvas(modifier) {
        val line = size.height * 0.12f
        val capW = size.width * 0.07f
        val bodyW = size.width - capW
        drawRoundRect(
            Color.White, topLeft = Offset(line / 2, line / 2), size = Size(bodyW - line, size.height - line),
            cornerRadius = CornerRadius(size.height * 0.2f), style = Stroke(line),
        )
        drawRoundRect(Color.White, topLeft = Offset(bodyW, size.height * 0.3f), size = Size(capW, size.height * 0.4f), cornerRadius = CornerRadius(capW / 2))
        val inner = line * 2f
        val fillW = maxOf(0f, (bodyW - inner * 2) * percent / 100f)
        val color = when {
            charging -> Color(0xFF7CFF9B)
            percent <= 15 -> Color(0xFFFF6B6B)
            else -> Color.White
        }
        drawRoundRect(color, topLeft = Offset(inner, inner), size = Size(fillW, size.height - inner * 2), cornerRadius = CornerRadius(size.height * 0.1f))
        if (charging) { // tia sét vẽ tay (font không có ký tự ⚡): tối trên nền xanh, trắng khi phần xanh còn ngắn
            val cx = bodyW / 2f
            val cy = size.height / 2f
            val h = size.height * 0.62f
            val w = h * 0.55f
            val bolt = Path().apply {
                moveTo(cx + 0.10f * w, cy - 0.5f * h)
                lineTo(cx - 0.45f * w, cy + 0.08f * h)
                lineTo(cx - 0.05f * w, cy + 0.08f * h)
                lineTo(cx - 0.12f * w, cy + 0.5f * h)
                lineTo(cx + 0.45f * w, cy - 0.12f * h)
                lineTo(cx + 0.05f * w, cy - 0.12f * h)
                close()
            }
            drawPath(bolt, if (percent >= 45) Color(0xFF0F172A) else Color.White)
        }
    }
}

private data class BatteryInfo(val percent: Int?, val charging: Boolean)

private fun readBattery(i: Intent?): BatteryInfo {
    if (i == null) return BatteryInfo(null, false)
    val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
    return BatteryInfo(
        DecorLogic.batteryPercent(i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)),
        status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL,
    )
}

@Composable
private fun rememberBattery(): State<BatteryInfo> {
    val context = LocalContext.current
    val state = remember { mutableStateOf(BatteryInfo(null, false)) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                state.value = readBattery(intent)
            }
        }
        // ACTION_BATTERY_CHANGED là sticky: đăng ký xong trả về ngay trạng thái hiện tại
        val sticky = ContextCompat.registerReceiver(context, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        state.value = readBattery(sticky)
        onDispose { context.unregisterReceiver(receiver) }
    }
    return state
}

/** Chưa cấp quyền "Hiển thị trên ứng dụng khác": dịch vụ nổi (giữ engine) không chạy được nên decor cũng chưa dùng được. */
@Composable
internal fun DecorPermissionScreen(onOpenSettings: () -> Unit, onBack: () -> Unit) {
    Box(Modifier.fillMaxSize().background(DecorBackground), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 420.dp).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                tr(
                    "Màn hình decor dùng nhân vật đang chạy nền, nên cần cấp quyền \"Hiển thị trên ứng dụng khác\".",
                    "The decor screen uses the character running in the background, so it needs the \"Display over other apps\" permission.",
                ),
                color = Color.White, textAlign = TextAlign.Center,
            )
            MoeButton(onClick = onOpenSettings) { Text(tr("Mở cài đặt quyền", "Open permission settings")) }
            OutlinedButton(onClick = onBack) { Text(tr("Quay lại", "Back"), color = Color.White) }
        }
    }
}
