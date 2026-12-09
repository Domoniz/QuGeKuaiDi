package com.quge.kuaidi

import com.quge.kuaidi.core.CodeRecord
import com.quge.kuaidi.core.CodeSource
import com.quge.kuaidi.core.CodeState
import com.quge.kuaidi.core.CodeStorage
import com.quge.kuaidi.core.Hashing
import com.quge.kuaidi.core.IncomingText
import com.quge.kuaidi.core.IngestResult
import com.quge.kuaidi.core.Ingestor
import com.quge.kuaidi.core.TextNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IngestorTest {

    private class FakeStorage : CodeStorage {
        val records = LinkedHashMap<Long, CodeRecord>()
        val tombstones = mutableSetOf<String>()
        private var nextId = 1L

        override fun hasTombstone(dedupeKey: String) = dedupeKey in tombstones

        override fun findByDedupeKey(dedupeKey: String) = records.values.firstOrNull { it.dedupeKey == dedupeKey }

        override fun findLiveSmsByBodyHash(bodyHash: String) =
            records.values.firstOrNull { it.source == CodeSource.SMS && it.sourceRef.isEmpty() && it.bodyHash == bodyHash }

        override fun insert(record: CodeRecord): Boolean {
            if (records.values.any { it.dedupeKey == record.dedupeKey }) return false
            records[nextId] = record.copy(id = nextId)
            nextId++
            return true
        }

        override fun updateDedupeKey(recordId: Long, dedupeKey: String, sourceRef: String, sender: String) {
            val record = records[recordId] ?: return
            records[recordId] = record.copy(dedupeKey = dedupeKey, sourceRef = sourceRef, sender = sender)
        }

        fun delete(key: String) {
            val record = records.values.firstOrNull { it.dedupeKey == key } ?: return
            records.remove(record.id)
            tombstones.add(record.dedupeKey)
        }
    }

    private val storage = FakeStorage()
    private val ingestor = Ingestor(storage)
    private val now = 1_700_000_000_000L

    private fun sms(id: String, body: String, at: Long = now) =
        IncomingText(rawText = body, source = CodeSource.SMS, sourceRef = id, sender = "1069000000", receivedAt = at)

    private fun notification(key: String, body: String) = IncomingText(
        rawText = body,
        source = CodeSource.NOTIFICATION,
        sourceRef = "com.ss.android.ugc.aweme|$key",
        sender = "com.ss.android.ugc.aweme",
        receivedAt = now,
    )

    @Test
    fun `same sms scanned three times is stored once`() {
        val text = sms("12", "【菜鸟驿站】您的包裹已到东区菜鸟驿站，取件码 3-2-1045。")
        assertEquals(IngestResult.INSERTED, ingestor.ingest(text))
        assertEquals(IngestResult.DUPLICATE, ingestor.ingest(text))
        assertEquals(IngestResult.DUPLICATE, ingestor.ingest(text))
        assertEquals(1, storage.records.size)
    }

    @Test
    fun `same notification posted three times is stored once`() {
        val text = notification("0|com.ss.android.ugc.aweme|1", "菜鸟驿站 您的包裹已到站，取件码 3-2-1045")
        assertEquals(IngestResult.INSERTED, ingestor.ingest(text))
        assertEquals(IngestResult.DUPLICATE, ingestor.ingest(text))
        assertEquals(IngestResult.DUPLICATE, ingestor.ingest(text))
        assertEquals(1, storage.records.size)
    }

    @Test
    fun `live sms is merged with its later inbox scan`() {
        val body = "【丰巢】包裹已入柜，取件码 24681357"
        val live = IncomingText(rawText = body, source = CodeSource.SMS, receivedAt = now)
        assertEquals(IngestResult.INSERTED, ingestor.ingest(live))
        assertEquals(IngestResult.DUPLICATE_MERGED, ingestor.ingest(sms("77", body, now + 3_000)))
        assertEquals(1, storage.records.size)
        assertEquals("sms:77:${storage.records.values.first().bodyHash}", storage.records.values.first().dedupeKey)
    }

    @Test
    fun `done record keeps its state when the same message arrives again`() {
        val text = notification("k1", "菜鸟驿站 您的包裹已到站，取件码 3-2-1045")
        ingestor.ingest(text)
        val id = storage.records.keys.first()
        storage.records[id] = storage.records.getValue(id).copy(state = CodeState.DONE)
        assertEquals(IngestResult.DUPLICATE, ingestor.ingest(text))
        assertEquals(CodeState.DONE, storage.records.getValue(id).state)
        assertEquals(1, storage.records.size)
    }

    @Test
    fun `sms and notification for one parcel are stored as two records`() {
        ingestor.ingest(sms("5", "【菜鸟驿站】您的包裹已到东区菜鸟驿站，取件码 3-2-1045。"))
        ingestor.ingest(notification("k5", "【菜鸟驿站】您的包裹已到东区菜鸟驿站，取件码 3-2-1045。"))
        assertEquals(2, storage.records.size)
    }

    @Test
    fun `deleted record does not come back on the next scan`() {
        val text = sms("9", "【菜鸟驿站】您的包裹已到东区菜鸟驿站，取件码 3-2-1045。")
        ingestor.ingest(text)
        val key = storage.records.values.first().dedupeKey
        storage.delete(key)
        assertEquals(IngestResult.REJECTED_TOMBSTONE, ingestor.ingest(text))
        assertTrue(storage.records.isEmpty())
    }

    @Test
    fun `live sms deleted then scanned is still blocked`() {
        val body = "【丰巢】包裹已入柜，取件码 24681357"
        ingestor.ingest(IncomingText(rawText = body, source = CodeSource.SMS, receivedAt = now))
        val liveKey = "sms:live:" + Hashing.sha256(TextNormalizer.normalize(body))
        storage.delete(liveKey)
        assertEquals(IngestResult.REJECTED_TOMBSTONE, ingestor.ingest(sms("91", body)))
        assertTrue(storage.records.isEmpty())
    }

    @Test
    fun `reused notification key with new content is stored as a new record`() {
        ingestor.ingest(notification("shared", "菜鸟驿站 您的包裹已到站，取件码 3-2-1045"))
        val result = ingestor.ingest(notification("shared", "菜鸟驿站 您的包裹已到站，取件码 5-5-2761"))
        assertEquals(IngestResult.INSERTED, result)
        assertEquals(2, storage.records.size)
    }

    @Test
    fun `unrelated text is never stored`() {
        assertEquals(IngestResult.REJECTED_NOT_RELATED, ingestor.ingest(sms("1", "您的验证码是 482913")))
        assertEquals(IngestResult.REJECTED_EMPTY, ingestor.ingest(sms("2", " \n ")))
        assertTrue(storage.records.isEmpty())
    }

    @Test
    fun `manual entry skips the classifier but keeps the original text`() {
        val result = ingestor.ingest(IncomingText(rawText = "3-2-1045", source = CodeSource.MANUAL, receivedAt = now))
        assertEquals(IngestResult.INSERTED, result)
        assertFalse(storage.records.values.first().truncated)
    }

    @Test
    fun `bare code confirmed from clipboard is stored`() {
        val result = ingestor.ingest(IncomingText(rawText = "3-2-4055", source = CodeSource.CLIPBOARD, receivedAt = now))
        assertEquals(IngestResult.INSERTED, result)
        assertEquals("3-2-4055", storage.records.values.first().rawText)
        assertEquals(CodeSource.CLIPBOARD, storage.records.values.first().source)
        // 同一段内容再次确认保存只保留一条
        assertEquals(IngestResult.DUPLICATE, ingestor.ingest(IncomingText(rawText = "3-2-4055", source = CodeSource.CLIPBOARD, receivedAt = now)))
        assertEquals(1, storage.records.size)
    }

    @Test
    fun `raw text is stored exactly as received`() {
        val raw = "【菜鸟驿站】您的包裹已到东区菜鸟驿站，取件码 3-2-1045，请及时领取。退订回T\r\n\u200B"
        ingestor.ingest(sms("3", raw))
        assertEquals(raw, storage.records.values.first().rawText)
    }
}
