package com.quge.kuaidi.model

import androidx.annotation.DrawableRes
import com.quge.kuaidi.R

/**
 * 一个可跳转目标：先按顺序尝试 appUris 深链，
 * 主 App 不可用时按顺序尝试 alternates（同类 App 的其他版本），
 * 全部失败后按配置走「打开 App / 网页」降级链路。
 */
data class LaunchTarget(
    val key: String,
    val label: String,
    @DrawableRes val iconRes: Int,
    val packageName: String,
    /** 显式 Activity 入口（不稳定的内部页面）。 */
    val explicitActivity: String? = null,
    val appUris: List<String> = emptyList(),
    val webUri: String? = null,
    /** 深链全部失败时，若为 true 则直接拉起目标 App 并提示手动进入。 */
    val openAppWhenDeepLinkUnavailable: Boolean = false,
    /** 主 App 不可用时，按顺序尝试的同类 App 的其他版本，主 App 始终优先。 */
    val alternates: List<AlternateApp> = emptyList(),
)

/** 同类 App 的另一个版本（如抖音极速版），有独立的包名和深链。 */
data class AlternateApp(
    val packageName: String,
    val appUris: List<String> = emptyList(),
    /** 深链全部失败时，若为 true 则直接拉起该 App。 */
    val openAppWhenDeepLinkUnavailable: Boolean = false,
)

/**
 * 各平台入口表。
 * 深链参考了 EidenLiu/pickup-code-launcher中经过真机验证的写法，
 * 均为第三方 App 的内部页面入口，非稳定 API，升级后需真机复测。
 */
object Destinations {

    /** 取件码分类 */
    val CAINIAO_CODE = LaunchTarget(
        key = "cainiao_code",
        label = "菜鸟",
        iconRes = R.drawable.cainiao,
        packageName = "com.cainiao.wireless",
        appUris = listOf("cainiao://desktop/station_code"),
        webUri = "https://market.m.taobao.com/app/cn-yz/multi-activity/authCode.html?bizEntry=ALIPAY_GUOGUO",
        openAppWhenDeepLinkUnavailable = true,
    )

    val TAOBAO_CODE = LaunchTarget(
        key = "taobao_code",
        label = "淘宝",
        iconRes = R.drawable.taobao,
        packageName = "com.taobao.taobao",
        appUris = listOf(
            "taobao://m.taobao.com/tbopen/index.html?h5Url=https%3A%2F%2Fpages-fast.m.taobao.com%2Fwow%2Fz%2Funiapp%2F1011717%2Flast-mile-fe%2Fend-collect-platform%2Fidentity-code%3Fx-ssr%3Dtrue",
            "tbopen://m.taobao.com/tbopen/index.html?h5Url=https%3A%2F%2Fpages-fast.m.taobao.com%2Fwow%2Fz%2Funiapp%2F1011717%2Flast-mile-fe%2Fend-collect-platform%2Fidentity-code%3Fx-ssr%3Dtrue",
        ),
        webUri = "https://pages-fast.m.taobao.com/wow/z/uniapp/1011717/last-mile-fe/end-collect-platform/identity-code?x-ssr=true",
    )

    val PDD_CODE = LaunchTarget(
        key = "pdd_code",
        label = "拼多多",
        iconRes = R.drawable.pinduoduo,
        packageName = "com.xunmeng.pinduoduo",
        appUris = listOf(
            "pinduoduo://com.xunmeng.pinduoduo/mdkd/package?tab=ID_CODE&entry_source=11&refer_page_name=login&refer_page_sn=10169",
            "pinduoduo://com.xunmeng.pinduoduo/mdkd/package?tab=ID_CODE&entry_source=11",
            "pinduoduo://com.xunmeng.pinduoduo/mdkd/package",
        ),
        webUri = "https://m.pinduoduo.net/mdkd/package?entry_source=18&extra_params=from_wx_jump%3D1&p_channel=0",
    )

    /** 查询待取快递分类 */
    val TAOBAO_PENDING = LaunchTarget(
        key = "taobao_pending",
        label = "淘宝",
        iconRes = R.drawable.taobao,
        packageName = "com.taobao.taobao",
        appUris = listOf(
            "taobao://m.taobao.com/tbopen/index.html?h5Url=https%3A%2F%2Fpages-fast.m.taobao.com%2Fwow%2Fz%2Funiapp%2F1100333%2Flast-mile-fe%2Fm-end-school-tab%2Fhome",
            "tbopen://m.taobao.com/tbopen/index.html?h5Url=https%3A%2F%2Fpages-fast.m.taobao.com%2Fwow%2Fz%2Funiapp%2F1100333%2Flast-mile-fe%2Fm-end-school-tab%2Fhome",
        ),
        webUri = "https://pages-fast.m.taobao.com/wow/z/uniapp/1100333/last-mile-fe/m-end-school-tab/home",
    )

    val PDD_PENDING = LaunchTarget(
        key = "pdd_pending",
        label = "拼多多",
        iconRes = R.drawable.pinduoduo,
        packageName = "com.xunmeng.pinduoduo",
        appUris = listOf("pinduoduo://com.xunmeng.pinduoduo/mdkd/package"),
        webUri = "https://m.pinduoduo.net/mdkd/package?entry_source=18&extra_params=from_wx_jump%3D1&p_channel=0",
    )

    val JD_PENDING = LaunchTarget(
        key = "jd_pending",
        label = "京东",
        iconRes = R.drawable.jingdong,
        packageName = "com.jingdong.app.mall",
        appUris = listOf("openjd://virtual?params=%7B%22category%22%3A%22jump%22%2C%22des%22%3A%22orderlist%22%7D"),
        webUri = "https://order.jd.com/center/list.action",
    )

    val XHS_PENDING = LaunchTarget(
        key = "xhs_pending",
        label = "小红书",
        iconRes = R.drawable.xiaohongshu,
        packageName = "com.xingin.xhs",
        appUris = listOf("xhsdiscover://rn/lancer-order/order/list"),
        webUri = "https://www.xiaohongshu.com/",
    )

    /**
     * 抖音商城页。
     * 优先打开抖音；未安装抖音或深链不可用时，再打开抖音极速版的商城页。
     */
    val DOUYIN_MALL = LaunchTarget(
        key = "douyin_mall",
        label = "抖音",
        iconRes = R.drawable.douyin,
        packageName = "com.ss.android.ugc.aweme",
        appUris = listOf("snssdk1128://mall/xtab"),
        openAppWhenDeepLinkUnavailable = true,
        alternates = listOf(
            AlternateApp(
                packageName = "com.ss.android.ugc.aweme.lite",
                appUris = listOf("snssdk2329://mall/xtab"),
                openAppWhenDeepLinkUnavailable = true,
            ),
        ),
    )

    val pickupCodes: List<LaunchTarget> = listOf(CAINIAO_CODE, TAOBAO_CODE, PDD_CODE)
    val pendingList: List<LaunchTarget> =
        listOf(TAOBAO_PENDING, PDD_PENDING, JD_PENDING, XHS_PENDING, DOUYIN_MALL)
}
