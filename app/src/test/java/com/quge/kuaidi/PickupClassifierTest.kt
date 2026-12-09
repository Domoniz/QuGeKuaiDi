package com.quge.kuaidi

import com.quge.kuaidi.core.PickupClassifier
import com.quge.kuaidi.core.TextNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PickupClassifierTest {

    private fun related(raw: String): Boolean = PickupClassifier.isPickupRelated(TextNormalizer.normalize(raw))

    // ---------- 应入库 ----------

    @Test
    fun `douyin notification is stored with full text and correct hint`() {
        val raw = "你的包裹已放至自提柜/代收点包裹已送达，放至大学菜鸟驿站，请凭取件码30-3-4594及时取件，点击查看详情 >>"
        assertTrue(related(raw))
        assertEquals("30-3-4594", PickupClassifier.extractHintCode(raw))
        assertEquals(
            "你的包裹已放至自提柜/代收点包裹已送达，放至渤海大学滨海校区菜鸟驿站，请凭取件码30-3-4594及时取件",
            PickupClassifier.buildSummary(raw),
        )
    }

    @Test
    fun `cainiao sms is stored and summary strips unsubscribe tail`() {
        val raw = "【菜鸟驿站】您的包裹已到东区菜鸟驿站，取件码 3-2-1045，请及时领取。退订回T"
        assertTrue(related(raw))
        assertTrue(raw.contains("退订回T"))
        assertEquals("3-2-1045", PickupClassifier.extractHintCode(raw))
        assertEquals(
            "【菜鸟驿站】您的包裹已到东区菜鸟驿站，取件码 3-2-1045，请及时领取。",
            PickupClassifier.buildSummary(raw),
        )
    }

    @Test
    fun `eight digit code is never truncated`() {
        val raw = "【丰巢】包裹已入柜，取件码 24681357，位置：7号楼丰巢柜。"
        assertTrue(related(raw))
        assertEquals("24681357", PickupClassifier.extractHintCode(raw))
    }

    @Test
    fun `code without label is still suggested as reference`() {
        val raw = "【中通快递】包裹已到南门中通代收点，凭 A7788 领取。"
        assertTrue(related(raw))
        assertEquals("A7788", PickupClassifier.extractHintCode(raw))
    }

    @Test
    fun `code after 凭 without space is preferred over tracking number`() {
        val raw = "【驿小哥】您好，您的顺丰快递4351已到大学顺丰驿站，可凭0488到店提取。"
        assertTrue(related(raw))
        assertEquals("0488", PickupClassifier.extractHintCode(raw))
    }

    @Test
    fun `shelf location is recognized as reference code`() {
        val raw = "【韵达】包裹已到北门韵达驿站，货位 2-7-5518。"
        assertTrue(related(raw))
        assertEquals("2-7-5518", PickupClassifier.extractHintCode(raw))
    }

    @Test
    fun `notification without station is still stored`() {
        assertTrue(related("【京东物流】快递已放置在二号柜，取件码：K1024"))
        assertEquals("K1024", PickupClassifier.extractHintCode("【京东物流】快递已放置在二号柜，取件码：K1024"))
    }

    @Test
    fun `brand plus logistics words pass the gate`() {
        assertTrue(related("【圆通速递】您的快件已到法学院圆通驿站，取件码 5-5-2761。"))
        assertTrue(related("顺丰速运：您的包裹已放至丰巢智能柜，柜机 3 号门，取件码 8823。"))
        assertTrue(related("【EMS】中国邮政速递物流：您的邮件已送达菜鸟驿站，凭取货码8-6666取件。"))
    }

    @Test
    fun `phone call and customer service notifications are rejected`() {
        assertFalse(related("顺丰速运\n95338"))
        assertFalse(related("9501319294\n快递外卖"))
        assertFalse(
            related(
                "抖音官方服务热线\n【抖音】尊敬的用户您好，您在2026-12-09咨询的问题，客服已为您处理完成，" +
                    "您可通过如下链接查看问题的处理结果 https://douyin.com/ ，祝您生活愉快。",
            ),
        )
        assertFalse(related("中国农业银行\n您的11月账单已送达！"))
        assertNull(PickupClassifier.extractHintCode("【抖音】您在2026-12-09咨询的问题已处理完成"))
        assertNull(PickupClassifier.extractHintCode("顺丰速运\n95338"))
    }

    @Test
    fun `tracking number and transit arrival are not pickup codes`() {
        assertFalse(related("您的包裹已到达锦州转运中心，运单号 SF1234567890"))
        assertNull(PickupClassifier.extractHintCode("您的包裹已到达锦州转运中心，运单号 SF1234567890"))
    }

    @Test
    fun `station name alone is not enough`() {
        assertFalse(related("【菜鸟驿站】新用户首单立减"))
        // 「自提柜」只算存放地点，不能独自凑成两类信号
        assertFalse(related("自提柜寄件享 5 折"))
    }

    @Test
    fun `short arrival notices without a code are still stored`() {
        assertTrue(related("您的包裹已到，请及时取件"))
        assertTrue(related("【菜鸟驿站】3-2-1045 顺丰快递 1件"))
        assertEquals("3-2-1045", PickupClassifier.extractHintCode("【菜鸟驿站】3-2-1045 顺丰快递 1件"))
    }

    // ---------- 一律拒绝 ----------

    @Test
    fun `shipping notice without arrival is rejected`() {
        assertFalse(related("【京东】您的订单已发出，快递单号 20261207123456，点击查看物流。"))
        assertFalse(related("【中通快递】您的快件运输中，正在发往锦州。"))
        assertFalse(related("您的包裹派送中，请保持电话畅通。"))
        assertFalse(related("【顺丰】您的快件已签收，签收人：本人。"))
    }

    @Test
    fun `verification code is rejected first`() {
        assertFalse(related("您的验证码是 482913，请勿泄露。"))
        assertFalse(related("菜鸟驿站登录验证码 302145，请勿告诉他人。"))
    }

    @Test
    fun `marketing push is rejected`() {
        assertFalse(related("【淘宝】双11 大促，领券满300减50！"))
        assertFalse(related("拼多多优惠券到账，点击领取红包。"))
        assertFalse(related("京东秒杀：快递包裹限时满减，邀请好友得红包。"))
    }

    @Test
    fun `brand alone without code or arrival is rejected`() {
        assertFalse(related("京东为您服务。"))
        assertFalse(related("淘宝欢迎您。"))
    }

    // ---------- 幂等与预处理 ----------

    @Test
    fun `classification is idempotent`() {
        val raw = "【菜鸟驿站】您的包裹已到东区菜鸟驿站，取件码 3-2-1045，请及时领取。退订回T"
        val first = related(raw)
        repeat(5) { assertEquals(first, related(raw)) }
    }

    @Test
    fun `full width characters are normalized before judging`() {
        val raw = "【菜鸟驿站】：取件码：３－２－１０４５，请及时领取"
        assertTrue(related(raw))
        assertEquals("3-2-1045", PickupClassifier.extractHintCode(raw))
    }

    @Test
    fun `invisible characters are removed and newlines are kept`() {
        val normalized = TextNormalizer.normalize("【菜鸟驿站】\u200B您的包裹已到\u00A0驿站，\r\n取件码 3-2-1045")
        assertEquals("【菜鸟驿站】您的包裹已到 驿站，\n取件码 3-2-1045", normalized)
    }

    @Test
    fun `summary never keeps trailing cta`() {
        val summary = PickupClassifier.buildSummary("菜鸟驿站提醒：包裹已到站，取件码 6-6666，退订回T")
        assertEquals("菜鸟驿站提醒：包裹已到站，取件码 6-6666", summary)
    }

    @Test
    fun `hint code is hidden when nothing matches`() {
        assertNull(PickupClassifier.extractHintCode("【京东物流】包裹已放至东门代收点"))
        // 13 位以上不是码形，不能截断成前 12 位
        assertNull(PickupClassifier.extractHintCode("取件码 1234567890123"))
    }

    @Test
    fun `bare clipboard code is detected`() {
        assertTrue(PickupClassifier.isBareCode(" 3-2-1045 "))
        assertTrue(PickupClassifier.isBareCode("A7788"))
        assertFalse(PickupClassifier.isBareCode("取件码 3-2-1045"))
    }

    @Test
    fun `signed but arrived parcel is kept`() {
        assertTrue(related("您的快件已签收，已放至菜鸟驿站，请及时取件。"))
    }
}
