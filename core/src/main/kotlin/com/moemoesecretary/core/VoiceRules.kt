package com.moemoesecretary.core

/** Các bộ tên mục thoại "điều khiển" (khớp 1-1 với `VOICE_*` trong models.py). */
public object VoiceNames {
    public val START_MISSION: List<String> = listOf("Start mission", "Starting mission")
    public val RETURN_MISSION: List<String> = listOf("Return from mission")
    public val TASK: List<String> = listOf("Task")
    public val MAIL: List<String> = listOf("Mail")
    public val COMMISSION: List<String> = listOf("Commission")

    /**
     * Mục "Task Complete" (Wiki có, ví dụ Nagato): CHỈ có ở Android, nên KHÔNG nằm trong [byPythonName] (bảng đó được đối chiếu với Python).
     * Không cần luật phân loại: [VoiceRules.voiceMatches] khớp theo tên chuẩn hoá (`taskcomplete`), và "Task" / "Mail" / "Commission" không khớp nhầm mục này.
     */
    public val TASK_COMPLETE: List<String> = listOf("Task Complete")
    public val LOVE: List<String> = listOf("Affinity (Love)")
    public val PLEDGE: List<String> = listOf("Pledge")
    public val DETAILS: List<String> = listOf("Details")
    public val TOUCH: List<String> = listOf("Secretary (Touch)")
    public val SPECIAL_TOUCH: List<String> = listOf("Secretary (Special Touch)")
    public val AFFINITY_STRANGER: List<String> = listOf("Affinity (Stranger)")
    public val AFFINITY_FRIENDLY: List<String> = listOf("Affinity (Friendly)")
    public val AFFINITY_LIKE: List<String> = listOf("Affinity (Like)")
    public val PRESENT: List<String> = listOf("Present", "Gift")

    /** Khoá = tên hằng Python (dùng để đối chiếu golden vectors). */
    public val byPythonName: Map<String, List<String>> = linkedMapOf(
        "VOICE_START_MISSION" to START_MISSION, "VOICE_RETURN_MISSION" to RETURN_MISSION, "VOICE_TASK" to TASK,
        "VOICE_MAIL" to MAIL, "VOICE_COMMISSION" to COMMISSION, "VOICE_LOVE" to LOVE, "VOICE_PLEDGE" to PLEDGE,
        "VOICE_DETAILS" to DETAILS, "VOICE_TOUCH" to TOUCH, "VOICE_SPECIAL_TOUCH" to SPECIAL_TOUCH,
        "VOICE_AFFINITY_STRANGER" to AFFINITY_STRANGER, "VOICE_AFFINITY_FRIENDLY" to AFFINITY_FRIENDLY,
        "VOICE_AFFINITY_LIKE" to AFFINITY_LIKE, "VOICE_PRESENT" to PRESENT,
    )
}

public object VoiceRules {
    private fun has(n: String, vararg parts: String): Boolean = parts.all { n.contains(it) }
    private fun hasAny(n: String, vararg parts: String): Boolean = parts.any { n.contains(it) }

    private val SPECIAL_TOUCH_RE = Regex("(secretary)?specialtouch\\p{Nd}*")
    private val TOUCH_RE = Regex("(secretary)?touch\\p{Nd}*")

    // Thứ tự quan trọng: nhận diện luật đầu tiên khớp ("commission" chứa "mission" nên loại ra khỏi luật mission;
    // "special touch" phải đứng trước "touch").
    private val RULES: List<Pair<String, (String) -> Boolean>> = listOf(
        "start_mission" to { n: String -> has(n, "start", "mission") && !hasAny(n, "complete", "return", "reminder", "commission") },
        "return_mission" to { n: String -> has(n, "return", "mission") && !n.contains("commission") },
        "task" to { n: String -> n == "task" || n == "taskreminder" || n == "missionreminder" },
        "mail" to { n: String -> n.contains("mail") },
        "commission" to { n: String -> n.contains("commission") },
        "affinity_love" to { n: String -> n.contains("love") && (n == "love" || hasAny(n, "affinity", "affection")) },
        "pledge" to { n: String -> n.contains("pledge") || n == "oath" || n == "vow" },
        "details" to { n: String -> n == "details" || n == "detail" },
        "special_touch" to { n: String -> SPECIAL_TOUCH_RE.matches(n) },
        "secretary_touch" to { n: String -> TOUCH_RE.matches(n) },
        "affinity_stranger" to { n: String -> n.contains("stranger") && (n == "stranger" || hasAny(n, "affinity", "affection")) },
        "affinity_friendly" to { n: String -> n.contains("friendly") && (n == "friendly" || hasAny(n, "affinity", "affection")) },
        "affinity_like" to { n: String -> hasAny(n, "like", "crush") && hasAny(n, "affinity", "affection") },
        "present" to { n: String -> n.startsWith("present") || n.startsWith("gift") },
    )

    public val VOICE_KEYS: List<String> = RULES.map { it.first }

    /** Khoá nhóm chuẩn của một mục thoại ("start_mission", "task", "pledge"...), null nếu không thuộc nhóm nào. */
    public fun voiceCategory(event: String): String? {
        val n = norm(event)
        if (n.isEmpty()) return null
        for ((key, rule) in RULES) if (rule(n)) return key
        return null
    }

    /** Mục thoại [event] có thuộc một trong [names] không (trùng tên chuẩn hoá HOẶC cùng nhóm từ khoá). */
    public fun voiceMatches(event: String, names: Iterable<String>): Boolean {
        val list = names.toList()
        val n = norm(event)
        if (n.isEmpty() || list.isEmpty()) return false
        if (list.any { norm(it) == n }) return true
        val category = voiceCategory(event) ?: return false
        return list.any { voiceCategory(it) == category }
    }

    // ---------------------------------------------------------------- Oath Skin / thoại sau kết hôn
    private val OATH_WORDS = listOf("oath", "wedding", "誓约", "誓約")
    private val POST_OATH_WORDS = listOf("oath", "vow", "marri", "wedding", "spouse")

    public fun isOathText(text: String?): Boolean {
        val n = norm(text ?: "")
        return OATH_WORDS.any { n.contains(it) }
    }

    public fun isOathSkin(name: String, aliases: Iterable<String> = emptyList(), group: String? = null): Boolean =
        isOathText(name) || isOathText(group) || aliases.any { isOathText(it) }

    /** Mục thoại chỉ dành cho nhân vật ĐÃ trao nhẫn; riêng "Pledge/Oath/Vow" đứng riêng thì KHÔNG bị khoá. */
    public fun isPostOathEvent(event: String): Boolean {
        val n = norm(event)
        return n.isNotEmpty() && POST_OATH_WORDS.any { n.contains(it) } && voiceCategory(event) != "pledge"
    }
}
