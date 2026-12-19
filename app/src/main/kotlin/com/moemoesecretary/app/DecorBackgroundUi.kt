package com.moemoesecretary.app

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.moemoesecretary.core.DEFAULT_DECOR_BACKGROUND
import com.moemoesecretary.core.DecorBackgrounds
import com.moemoesecretary.core.Settings
import com.moemoesecretary.data.BackgroundSaveResult
import com.moemoesecretary.data.DecorBackgroundStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Mục chọn hình nền cho màn hình decor (nằm ở tab Trang chủ, dưới mục "Màn hình decor"): hàng ảnh nhỏ để chọn (ảnh của bạn nếu đã có,
 * rồi các ảnh có sẵn), nút chọn ảnh từ thư viện (trình chọn ảnh của hệ thống, không cần quyền bộ nhớ), nút khôi phục mặc định và nút
 * mở trang tải thêm hình nền. Lựa chọn lưu ở khoá `decor_background`; ảnh người dùng chép vào bộ nhớ riêng của app.
 */
@Composable
internal fun DecorBackgroundSection(settings: Settings, update: ((Settings) -> Settings) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { DecorBackgroundStore.from(context) }
    val assets = remember { DecorImages.listAssets(context) }
    var revision by remember { mutableIntStateOf(0) } // tăng mỗi lần ảnh người dùng đổi: nạp lại ảnh nhỏ của nó
    var lastResult by remember { mutableStateOf<BackgroundSaveResult?>(null) }
    val userExists = remember(revision) { store.exists() }

    // đang chọn gì thì lấy theo kết quả đối chiếu thực tế (chọn "ảnh của bạn" mà ảnh không còn -> hiện là Mặc định)
    val selected = DecorBackgrounds.choiceOf(DecorBackgrounds.resolve(settings.decorBackground, assets, userExists))
    val sources = remember(assets, userExists) {
        buildList<DecorBackgrounds.Source> {
            if (userExists) add(DecorBackgrounds.Source.User)
            for (name in assets) add(if (name == DecorBackgrounds.DEFAULT_ASSET) DecorBackgrounds.Source.Default else DecorBackgrounds.Source.Asset(name))
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    try {
                        context.contentResolver.openInputStream(uri)?.use { store.save(it, validate = DecorImages::isReadableImage) } ?: BackgroundSaveResult.FAILED
                    } catch (e: Exception) {
                        BackgroundSaveResult.FAILED
                    }
                }
                lastResult = result
                if (result == BackgroundSaveResult.OK) {
                    revision++
                    update { it.copy(decorBackground = DecorBackgrounds.USER) }
                }
            }
        }
    }

    Section(tr("Hình nền decor", "Decor background")) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(sources, key = { DecorBackgrounds.choiceOf(it) }) { source ->
                val choice = DecorBackgrounds.choiceOf(source)
                BackgroundThumb(source, store, revision, selected = choice == selected) {
                    lastResult = null
                    update { it.copy(decorBackground = choice) }
                }
            }
        }
        when (lastResult) {
            BackgroundSaveResult.TOO_BIG -> Text(
                tr("Ảnh quá lớn (tối đa ${DecorBackgroundStore.MAX_BYTES / (1024 * 1024)} MB).", "Image too large (max ${DecorBackgroundStore.MAX_BYTES / (1024 * 1024)} MB)."),
                color = MaterialTheme.colorScheme.error,
            )
            BackgroundSaveResult.INVALID -> Text(tr("Không đọc được ảnh này. Hãy chọn ảnh JPG, PNG hoặc WebP.", "This image could not be read. Choose a JPG, PNG or WebP image."), color = MaterialTheme.colorScheme.error)
            BackgroundSaveResult.FAILED -> Text(tr("Không chép được ảnh. Hãy thử lại hoặc chọn ảnh khác.", "Could not copy the image. Try again or choose another one."), color = MaterialTheme.colorScheme.error)
            else -> {}
        }
        OutlinedButton(
            onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            Modifier.fillMaxWidth(),
        ) { Text(tr("Chọn ảnh từ thư viện", "Choose from gallery")) }
        OutlinedButton(
            onClick = { lastResult = null; update { it.copy(decorBackground = DEFAULT_DECOR_BACKGROUND) } },
            Modifier.fillMaxWidth(),
            enabled = selected != DEFAULT_DECOR_BACKGROUND,
        ) { Text(tr("Khôi phục mặc định", "Restore default")) }
        OutlinedButton(
            onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(DecorImages.MORE_BACKGROUNDS_URL))) } },
            Modifier.fillMaxWidth(),
        ) { Text(tr("Tải thêm hình nền", "Get more backgrounds")) }
        Text(
            tr(
                "Ảnh được cắt và phóng to cho vừa toàn màn hình. Muốn dùng hình nền mới: bấm \"Tải thêm hình nền\", lưu ảnh về máy rồi chọn bằng \"Chọn ảnh từ thư viện\". Ảnh bạn chọn được chép vào bộ nhớ riêng của ứng dụng (không cần cấp quyền) và không nằm trong file xuất cài đặt.",
                "Images are cropped and zoomed to fill the screen. To use a new background: tap \"Get more backgrounds\", save the image to your device, then pick it with \"Choose from gallery\". Your image is copied to the app's private storage (no permission needed) and is not part of the settings export.",
            ),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun BackgroundThumb(source: DecorBackgrounds.Source, store: DecorBackgroundStore, revision: Int, selected: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(null, source, revision) {
        value = withContext(Dispatchers.IO) { DecorImages.load(context, source, store, DecorImages.THUMB_MAX_SIDE)?.asImageBitmap() }
    }
    val shape = RoundedCornerShape(8.dp)
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
    Column(Modifier.width(128.dp).clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape).background(Color.Black.copy(alpha = 0.15f))
                .border(if (selected) 3.dp else 1.dp, borderColor, shape),
        ) {
            bitmap?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Text(labelOf(source), style = MaterialTheme.typography.bodySmall, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
    }
}

@Composable
private fun labelOf(source: DecorBackgrounds.Source): String = when (source) {
    DecorBackgrounds.Source.Default -> tr("Mặc định", "Default")
    DecorBackgrounds.Source.User -> tr("Ảnh của bạn", "Your image")
    is DecorBackgrounds.Source.Asset -> DecorBackgrounds.numberOf(source.name)?.let { tr("Nền $it", "Background $it") } ?: source.name
}
