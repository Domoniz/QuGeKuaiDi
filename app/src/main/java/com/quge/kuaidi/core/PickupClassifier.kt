package com.quge.kuaidi.core

/**
 * 「是否取件相关」二分类 + 展示期参考码与摘要。
 *
 * 纯函数：无 IO、无状态，同一文本结果恒定。入库只依赖 [isPickupRelated]，
 * [extractHintCode] 仅供展示，不参与判定、去重与排序。
 */
object PickupClassifier {

    /** 一律判为无关：安全码 */
    private val SECURITY_WORDS = listOf("验证码", "校验码", "动态码", "登录码", "支付密码")

    /** 一律判为无关：营销词 */
    private val MARKETING_WORDS = listOf("促销", "优惠券", "满减", "秒杀", "领红包", "点击领券", "邀请好友", "大促", "领券", "红包")

    /** 一律判为无关：满 N 减 M 形式的促销（「满300减50」不包含「满减」二字） */
    private val DISCOUNT_PATTERN = Regex("满\\s*\\d+\\s*减\\s*\\d+")

    /** 物流状态词：出现且不含到件/取件字样时判为无关 */
    private val STATUS_WORDS = listOf("已发出", "运输中", "派送中", "已签收", "已退回")

    private val PICKUP_WORDS = listOf("到件", "取件", "取货")

    /** 到件动作：包裹已到达、已放在某处 */
    private val ARRIVAL_WORDS = listOf(
        "已到", "到达", "到站", "到件", "送达", "已放", "放至", "放置", "存放", "已存", "存入",
        "入柜", "入箱", "投放", "投递", "待取", "待领",
    )

    /** 取件动作：让用户去取；「自提柜」「自提点」属于存放地点，不算取件动作 */
    private val PICKUP_ACTION = Regex("取件|取货|领取|提取|自提(?![柜点])|凭.{1,16}[取领]")

    /** 存放地点 */
    private val PLACE_WORDS = listOf(
        "驿站", "代收点", "代收", "快递柜", "智能柜", "丰巢", "自提点", "自提柜", "超市",
        "快递点", "门卫", "前台", "收发室", "宿管", "货架", "货位", "柜机", "柜门",
    )

    /** 网址：判定和抽取前先去掉，避免把链接里的字符当成取件码 */
    private val URL_PATTERN = Regex("https?://[0-9A-Za-z_./?%&=#-]+")

    /** 电话或热线号：手机号、95/96 开头的短号、400/800、座机 */
    private val PHONE_LIKE = Regex(
        "^(1\\d{10}|9\\d{4}|9\\d{6}|9\\d{9,11}|[48]00-?\\d{3}-?\\d{4}|0\\d{2,3}-?\\d{7,8})$",
    )

    /** 日期：如 2026-12-09 */
    private val DATE_LIKE = Regex("^\\d{4}([-/.]\\d{1,2}){2}$")

    /** 运单号标签：紧跟在这些词后面的数字是运单号，不算取件码 */
    private val TRACKING_LABEL = Regex("(?:运单号|快递单号|物流单号|订单号|邮件号|单号)\\s*[:：]?\\s*$")

    /** 码形候选：长度 3–12 的 [0-9A-Za-z-] 串，需与前后字符断开，避免从长单号中截取 */
    private val CODE_SHAPE = Regex("(?<![0-9A-Za-z-])[0-9A-Za-z-]{3,12}(?![0-9A-Za-z-])")

    /** 参考码：标签（含「凭」）后接可选冒号与 3–12 位码；超长串不截断，直接视为未命中 */
    private val LABELED_CODE = Regex(
        "(?:取件码|取货码|取货号|货位|柜号|凭)\\s*:?\\s*([0-9A-Za-z-]{3,12})(?![0-9A-Za-z-])",
        RegexOption.IGNORE_CASE,
    )

    /** 剪贴板「裸码」：整段内容就是一个码形 */
    private val BARE_CODE = Regex("^[0-9A-Za-z-]{3,12}$")

    /** 摘要中需要剥离的尾部营销/退订起点 */
    private val TAIL_MARKERS = listOf("点击查看", "查看详情", "点击了解", "点击链接", "点击进入", "退订")

    private const val TRAILING_SEPARATORS = "，,;；、:：>》- \t"

    /** 输入必须是 [TextNormalizer.normalize] 之后的结果。 */
    fun isPickupRelated(normalized: String): Boolean {
        if (normalized.isEmpty()) return false
        val text = URL_PATTERN.replace(normalized.lowercase(), " ")

        // 1. 一律判为无关（优先级最高）
        if (SECURITY_WORDS.any { it in text }) return false
        if (MARKETING_WORDS.any { it in text }) return false
        if (DISCOUNT_PATTERN.containsMatchIn(text)) return false
        if (STATUS_WORDS.any { it in text } && PICKUP_WORDS.none { it in text }) return false

        // 2. 到件动作、取件动作、存放地点、取件码，四类信号凑齐两类才算取件相关
        val evidence = listOf(
            ARRIVAL_WORDS.any { it in text },
            PICKUP_ACTION.containsMatchIn(text),
            PLACE_WORDS.any { it in text },
            findCode(text) != null,
        )
        return evidence.count { it } >= 2
    }

    /** 整段内容是否就是一个裸取件码（如剪贴板里的 `3-2-1045`）。 */
    fun isBareCode(normalized: String): Boolean = BARE_CODE.matches(normalized.trim())

    /**
     * 第一个可信的取件码：优先取标签后的码，其次取第一个不带电话、日期、
     * 运单号特征的码形（覆盖「凭 A7788 领取」这类写法）。
     * 抽不到返回 null，调用方隐藏入口。
     */
    fun extractHintCode(raw: String): String? = findCode(TextNormalizer.normalize(raw))

    private fun findCode(text: String): String? {
        LABELED_CODE.find(text)?.let { return it.groupValues[1] }

        val body = URL_PATTERN.replace(text, " ")
        for (match in CODE_SHAPE.findAll(body)) {
            val candidate = match.value
            if (candidate.none { it.isDigit() }) continue
            if (PHONE_LIKE.matches(candidate) || DATE_LIKE.matches(candidate)) continue
            if (TRACKING_LABEL.containsMatchIn(body.substring(0, match.range.first))) continue
            return candidate
        }
        return null
    }

    /**
     * 展示用摘要：直接在原文上裁掉尾部的 CTA / 退订尾巴与分隔符，
     * 不替换任何字符（全角标点保持原样），因此摘要始终是原文的一段。
     */
    fun buildSummary(raw: String): String {
        var cut = raw.length
        for (marker in TAIL_MARKERS) {
            val index = raw.indexOf(marker)
            if (index in 0 until cut) cut = index
        }
        val body = raw.substring(0, cut).trimEnd { it in TRAILING_SEPARATORS }
        val cleaned = body.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
        return cleaned.ifEmpty { raw.trim() }
    }
}
