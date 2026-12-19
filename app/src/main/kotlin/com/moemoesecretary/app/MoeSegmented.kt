package com.moemoesecretary.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Hàng chọn MỘT trong vài chế độ (ví dụ Giao diện: Hệ thống / Sáng / Tối). Các ô chia đều bề ngang, cùng chiều cao cố định, chữ một dòng:
 * màn hình hẹp (điện thoại dọc) không còn bẻ chữ thành cột, màn ngang không còn ô nào cao hơn ô khác. Ô đang chọn nền gradient như [MoeButton],
 * ô còn lại chỉ có viền. Chữ quá dài thì cắt bằng dấu "…" thay vì làm ô cao lên.
 */
@Composable
internal fun MoeSegmented(
    options: List<Pair<String, String>>, // (giá trị, nhãn)
    selected: String,
    modifier: Modifier = Modifier,
    onSelect: (String) -> Unit,
) {
    val moe = LocalMoeColors.current
    val shape = RoundedCornerShape(20.dp)
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((value, label) in options) {
            val isSelected = value == selected
            val look = if (isSelected) Modifier.background(Brush.horizontalGradient(moe.gradient), shape) else Modifier
            Box(
                Modifier.weight(1f).height(40.dp)
                    .then(if (isSelected) Modifier else Modifier.border(1.dp, MaterialTheme.colorScheme.outline, shape))
                    .clip(shape).then(look)
                    .clickable(role = Role.RadioButton) { if (!isSelected) onSelect(value) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (isSelected) moe.onGradient else MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
        }
    }
}
