package com.quge.kuaidi.core

import java.text.Normalizer

/**
 * 文本预处理。只用于「判定、去重、展示摘要」，
 * 入库的 rawText 始终保留原始形态。
 */
object TextNormalizer {

    private val whitespace = Regex("[\\s\\u00A0\\u202F]+")

    fun normalize(raw: String): String {
        val unified = raw.replace("\r\n", "\n").replace('\r', '\n')
        val nfc = Normalizer.normalize(unified, Normalizer.Form.NFC)

        val builder = StringBuilder(nfc.length)
        for (ch in nfc) {
            val code = ch.code
            when {
                ch == '：' -> builder.append(':')
                ch == '（' -> builder.append('(')
                ch == '）' -> builder.append(')')
                ch == '－' || ch == '—' || ch == '–' -> builder.append('-')
                ch == '\u200B' || ch == '\u200C' || ch == '\u200D' || ch == '\uFEFF' -> Unit
                // 全角数字与字母转半角
                code in 0xFF10..0xFF19 || code in 0xFF21..0xFF3A || code in 0xFF41..0xFF5A ->
                    builder.append((code - 0xFEE0).toChar())
                else -> builder.append(ch)
            }
        }

        // 保留换行；行内连续空白压缩为单个空格；丢弃空行
        return builder.split('\n')
            .map { it.trim().replace(whitespace, " ") }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }
}
