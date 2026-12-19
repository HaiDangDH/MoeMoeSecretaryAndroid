package com.moemoesecretary.core

/**
 * Chọn nền cho màn hình decor (logic thuần, test được trên JVM). Giá trị lưu ở khoá `decor_background` của [Settings]:
 * - `default`: ảnh mặc định ([DEFAULT_ASSET]);
 * - `user`: ảnh người dùng chọn từ thư viện (đã chép vào bộ nhớ riêng của app, KHÔNG nằm trong file xuất);
 * - `asset:<tên tệp>`: một ảnh có sẵn trong app.
 *
 * Thứ tự ưu tiên khi nạp ([resolve]): ảnh người dùng chọn -> ảnh có sẵn đã chọn -> `default`. Chọn `user` mà không còn ảnh
 * (nhập cài đặt sang máy khác, xoá dữ liệu...) hoặc `asset:` một tệp không còn trong app thì tự về `default`.
 */
public object DecorBackgrounds {
    public const val USER: String = "user"
    public const val ASSET_PREFIX: String = "asset:"

    /** Tên tệp ảnh mặc định trong thư mục ảnh có sẵn của app. */
    public const val DEFAULT_ASSET: String = "default.png"

    /** Tên tệp hợp lệ: một đoạn tên đơn giản, không có dấu gạch chéo (không thể trỏ ra ngoài thư mục ảnh). */
    private val NAME_RE = Regex("[A-Za-z0-9_][A-Za-z0-9_.\\-]{0,79}")
    private val DIGITS = Regex("\\d+")
    private val IMAGE_EXTENSIONS = listOf(".png", ".jpg", ".jpeg", ".webp")

    /** Nguồn ảnh nền sau khi đã đối chiếu với thực tế. */
    public sealed class Source {
        public data object Default : Source()
        public data object User : Source()
        public data class Asset(val name: String) : Source()
    }

    /** Chuẩn hoá giá trị đọc từ cài đặt / file nhập: không nhận ra -> `default`. Tên tệp giữ nguyên hoa thường. */
    public fun normalize(raw: String): String {
        val s = PyText.strip(raw)
        if (s.equals(USER, ignoreCase = true)) return USER
        if (s.startsWith(ASSET_PREFIX, ignoreCase = true)) {
            val name = PyText.strip(s.substring(ASSET_PREFIX.length))
            if (NAME_RE.matches(name)) return ASSET_PREFIX + name
        }
        return DEFAULT_DECOR_BACKGROUND
    }

    /** Đối chiếu lựa chọn [choice] với ảnh có sẵn [bundled] và việc đã có ảnh người dùng ([userExists]). */
    public fun resolve(choice: String, bundled: Collection<String>, userExists: Boolean): Source {
        val c = normalize(choice)
        return when {
            c == USER -> if (userExists) Source.User else Source.Default
            c.startsWith(ASSET_PREFIX) -> {
                val name = c.substring(ASSET_PREFIX.length)
                if (name != DEFAULT_ASSET && name in bundled) Source.Asset(name) else Source.Default
            }
            else -> Source.Default
        }
    }

    /** Giá trị lưu vào cài đặt ứng với [source] (ngược của [resolve]). */
    public fun choiceOf(source: Source): String = when (source) {
        Source.Default -> DEFAULT_DECOR_BACKGROUND
        Source.User -> USER
        is Source.Asset -> ASSET_PREFIX + source.name
    }

    /** Danh sách ảnh có sẵn để hiện cho người dùng chọn: bỏ tệp lạ, `default` đứng đầu, còn lại theo số trong tên (101, 126, ..., 1000). */
    public fun sortedAssets(names: Collection<String>): List<String> =
        names.filter { n -> NAME_RE.matches(n) && IMAGE_EXTENSIONS.any { n.endsWith(it, ignoreCase = true) } }
            .distinct()
            .sortedWith(compareBy<String>({ if (it == DEFAULT_ASSET) 0 else 1 }, { numberOf(it)?.toIntOrNull() ?: Int.MAX_VALUE }, { it }))

    /** Số trong tên tệp (`bg_101.png` -> "101") để đặt nhãn "Nền 101"; không có số -> null. */
    public fun numberOf(name: String): String? = DIGITS.find(name)?.value
}
