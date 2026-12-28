package com.qahwatv.accountsdk

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 支付模块 —— 对齐 Web 安全版链路：
 *   getProducts   → POST api/app/rechargeGoods {rechargeGoodsType:1}
 *   recharge      → POST api/pay/userRechange → POST api/pay/initPay → 打开支付页 → 轮询 getOrderIsPay
 *
 * 不做签名（按当前决策），走可配置直连。支付页 UI 与轮询回调由门面/UI 提供者承担。
 */
class PaymentManager internal constructor(
    private val account: AccountClient,
    private val config: SdkConfig,
    private val scope: CoroutineScope,
    private val callbacks: QahwaCallbacks?,
) {
    private val api: ApiTransport get() = account.apiForPayment()

    /** 商品列表。 */
    suspend fun getProducts(): List<ProductInfo> {
        val reply = api.request(
            "/api/app/rechargeGoods",
            mapOf("rechargeGoodsType" to "1"),
        )
        if (!reply.ok || reply.data == null) {
            throw SdkException(reply.error ?: "Failed to get products", "get_products_failed")
        }
        val arr = reply.data!!["list"] ?: reply.data!!["records"]
        val items = (arr as? kotlinx.serialization.json.JsonArray) ?: return emptyList()
        return items.mapNotNull { el ->
            val o = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            fun s(vararg keys: String) = keys.firstNotNullOfOrNull { o[it] as? JsonPrimitive }?.contentOrNull
            val goodsId = s("goodsId", "id") ?: return@mapNotNull null
            val price = s("price", "rechargeGoodsPrice")?.toDoubleOrNull() ?: 0.0
            ProductInfo(
                goodsId = goodsId,
                name = s("name", "goodsName", "displayAmount") ?: "Coins",
                price = price,
                displayAmount = s("displayAmount", "name") ?: s("goodsName") ?: "",
                bonusAmount = s("bonusAmount")?.toIntOrNull() ?: 0,
            )
        }
    }

    /** 直接充值（传商品），返回 pending 订单；支付页与轮询由宿主/UI 处理。 */
    suspend fun recharge(product: ProductInfo, extend: String? = null): OrderResult {
        // 步骤1：建单
        val orderReply = api.request(
            "/api/pay/userRechange",
            mapOf(
                "payType" to "1",
                "payConfigId" to product.goodsId,
            ),
        )
        if (!orderReply.ok || orderReply.data == null) {
            throw SdkException(orderReply.error ?: "Failed to create order", "create_order_failed")
        }
        val orderNo = str(orderReply.data!!, "orderNo", "merchantOrderNo")
            ?: throw SdkException("Order number missing", "create_order_failed")

        // 步骤2：拿支付链接
        val initReply = api.request("/api/pay/initPay", mapOf("orderNo" to orderNo))
        val payUrl = if (initReply.ok && initReply.data != null) {
            str(initReply.data!!, "payUrl", "payInfo") ?: ""
        } else ""

        return OrderResult(
            orderId = orderNo,
            productId = product.goodsId,
            amount = product.price,
            status = "pending",
            payUrl = payUrl,
        )
    }

    /**
     * 轮询支付状态，最多 [maxAttempts] 次、间隔 [intervalMs]：
     * 对齐 Web 版 getOrderIsPay，isPay 成功值按不同实现兼容 '1' 与 '0'。
     */
    suspend fun pollPayment(
        orderId: String,
        intervalMs: Long = 2000,
        maxAttempts: Int = 30,
        onResult: (OrderResult) -> Unit,
    ) {
        repeat(maxAttempts) {
            val reply = api.request("/api/pay/getOrderIsPay", mapOf("orderNo" to orderId))
            val paid = if (reply.ok && reply.data != null) {
                when (str(reply.data!!, "isPay")) {
                    "1" -> true
                    "0" -> false // 部分后端：0=已支付
                    else -> (reply.data!!["isPay"] as? JsonPrimitive)?.contentOrNull == "true"
                }
            } else false
            if (paid) {
                val order = OrderResult(orderId, "", 0.0, "completed")
                callbacks?.onRechargeSuccess(order)
                onResult(order)
                return
            }
            delay(intervalMs)
        }
    }

    private fun str(obj: kotlinx.serialization.json.JsonObject, vararg keys: String): String? =
        keys.firstNotNullOfOrNull { obj[it] as? JsonPrimitive }?.contentOrNull
}
