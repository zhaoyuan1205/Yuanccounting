package com.zhaoyuan.yuanaccounting

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast

/**
 * 无障碍服务
 * 运行在独立进程中，确保多任务页关闭应用后仍能运行
 * 监听微信支付成功页面
 */
class MyAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "MyAccessibilityService"
        private const val WECHAT_PACKAGE = "com.tencent.mm"
        // 支付成功相关的关键词（多种可能）
        private val PAYMENT_SUCCESS_KEYWORDS = listOf(
            "支付成功",
            "支付完成",
            "收款到账",
            "已支付",
            "支付完成，感谢使用",
            "付款成功"
        )
        // 防抖时间：3秒内不重复触发
        private const val DEBOUNCE_TIME = 3000L
    }

    private var lastTriggerTime = 0L
    private val handler: Handler by lazy {
        Handler(Looper.getMainLooper())
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        val timestamp = System.currentTimeMillis()
        Log.d(TAG, "[$timestamp] 无障碍服务已连接")
        System.out.flush()
        // 启动前台保活服务，确保进程不被系统杀死
        startKeepAliveService()
    }

    private fun startKeepAliveService() {
        val intent = Intent(this, AccessibilityKeepAliveService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        try {
            val packageName = event.packageName?.toString()
            val className = event.className?.toString()

            // 只处理微信的事件
            if (packageName != WECHAT_PACKAGE) return

            // 强制刷新日志缓冲区
            System.out.flush()

            // 方法2：处理窗口状态变化事件，检查窗口节点
            when (event.eventType) {
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                    // 窗口状态变化时，检查当前窗口
                    if (className?.contains("MMWebViewUI") == true) {
                        Log.d(TAG, "微信WebView窗口状态变化，延迟检查支付成功页面")
                        // WebView 内容需要时间加载，延迟检查
                        handler.postDelayed({
                            checkWeChatPaymentSuccess()
                        }, 1000)
                    } else {
                        checkWeChatPaymentSuccess()
                    }
                }
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                    // 窗口内容变化时，检查窗口节点
                    checkWeChatPaymentSuccess()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "处理无障碍事件时出错", e)
        }
    }

    /**
     * 检查微信支付成功页面
     */
    private fun checkWeChatPaymentSuccess() {
        var rootNode: AccessibilityNodeInfo? = null
        var successNodes: List<AccessibilityNodeInfo> = emptyList()

        try {
            // 方法1：尝试从所有窗口中查找微信窗口
            rootNode = findWeChatWindow()

            // 方法2：如果方法1失败，尝试使用当前活跃窗口（延迟检查）
            if (rootNode == null) {
                Log.d(TAG, "未找到微信窗口，尝试使用当前活跃窗口")
                rootNode = rootInActiveWindow
            }

            if (rootNode == null) {
                Log.d(TAG, "无法获取根节点，可能窗口不可访问")
                return
            }

            val windowDesc = rootNode.contentDescription?.toString() ?: ""


            // 如果是小窗（浮窗），跳过检查
            if (windowDesc.contains("浮窗") || windowDesc.contains("小窗")) {
                Log.d(TAG, "当前窗口是微信小窗，跳过支付检测")
                return
            }

            // 方法2：如果方法1没找到，尝试遍历所有节点查找文本（支付成功语义）
            if (successNodes.isEmpty()) {
                Log.d(TAG, "通过文本查找未找到，尝试遍历节点查找支付成功语义")
                for (keyword in PAYMENT_SUCCESS_KEYWORDS) {
                    successNodes = findTextInNodes(rootNode, keyword)
                    if (successNodes.isNotEmpty()) {
                        Log.d(TAG, "通过遍历节点找到关键词 '$keyword'")
                        break
                    }
                }
            }

            // 如果连“支付成功语义”都没有，直接返回
            if (successNodes.isEmpty()) {
                Log.d(TAG, "未找到任何支付成功语义节点，忽略本次页面")
                return
            }

            // 把当前页面节点打平，并构建 BillInfo（包含原始文本）
            val flatNodes = mutableListOf<FlatNode>()
            collectFlatNodes(rootNode, flatNodes)
            val bill = buildBillInfoFromNodes(flatNodes)

            // 根据给定条件做严格判定
            if (!isValidWeChatPayBill(bill)) {
                Log.d(TAG, "当前页面不满足支付完成判定规则，忽略本次事件，bill=$bill")
                return
            }

            // 仅用于调试查看完整节点与解析结果
            Log.d(TAG, "节点信息：有效节点信息 (共${flatNodes.size}个):")
            flatNodes.forEachIndexed { index, node ->
                Log.d(
                    TAG,
                    "[$index] ${node.className} Text=\"${node.text}\"  desc=\"${node.contentDesc}\""
                )
            }
            Log.d(TAG, "账单信息：$bill")

            // 防抖处理：避免短时间内重复触发
            val currentTime = System.currentTimeMillis()
            if (currentTime - lastTriggerTime > DEBOUNCE_TIME) {
                lastTriggerTime = currentTime
                showPaymentSuccessToast()
                Log.d(TAG, "✓ 检测到微信支付成功！（通过综合规则）")
            }
        } catch (e: Exception) {
            Log.e(TAG, "检查支付成功页面时出错", e)
        } finally {
            // 回收所有节点资源
            successNodes.forEach { it.recycle() }
            rootNode?.recycle()
        }
    }

    /**
     * 从所有窗口中查找微信主窗口（排除小窗）
     */
    private fun findWeChatWindow(): AccessibilityNodeInfo? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                val windows = windows
                if (windows != null) {
                    var mainWindow: AccessibilityNodeInfo? = null
                    var floatWindow: AccessibilityNodeInfo? = null

                    for (window in windows) {
                        val root = window.root
                        if (root != null && root.packageName?.toString() == WECHAT_PACKAGE) {
                            // 检查是否是浮窗（小窗）
                            val contentDesc = root.contentDescription?.toString() ?: ""
                            val className = root.className?.toString() ?: ""

                            // 如果包含"浮窗"或"小窗"等关键词，认为是小窗
                            if (contentDesc.contains("浮窗") ||
                                contentDesc.contains("小窗") ||
                                className.contains("FloatWindow") ||
                                className.contains("PictureInPicture")) {
                                floatWindow = root
                                Log.d(TAG, "找到微信小窗窗口，跳过")
                            } else {
                                mainWindow = root
                            }

                            // 如果已经找到主窗口，就不需要继续查找了
                            if (mainWindow != null) {
                                // 回收其他窗口
                                if (floatWindow != null && floatWindow != mainWindow) {
                                    floatWindow.recycle()
                                }
                                break
                            }
                        } else {
                            root?.recycle()
                        }
                    }

                    // 优先返回主窗口，如果没有主窗口才返回小窗
                    return mainWindow ?: floatWindow
                }
            }
            null
        } catch (e: Exception) {
            Log.e(TAG, "查找微信窗口时出错", e)
            null
        }
    }

    /**
     * 递归查找包含指定文本的节点
     */
    private fun findTextInNodes(node: AccessibilityNodeInfo?, targetText: String): List<AccessibilityNodeInfo> {
        val result = mutableListOf<AccessibilityNodeInfo>()
        if (node == null) return result

        try {
            val nodeText = node.text?.toString() ?: ""
            val nodeContentDescription = node.contentDescription?.toString() ?: ""

            if (nodeText.contains(targetText) || nodeContentDescription.contains(targetText)) {
                result.add(node)
            }

            // 递归检查子节点
            for (i in 0 until node.childCount) {
                val child = node.getChild(i)
                if (child != null) {
                    result.addAll(findTextInNodes(child, targetText))
                    child.recycle()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "遍历节点时出错", e)
        }

        return result
    }

    /**
     * 展平节点，用于调试打印
     */
    private data class FlatNode(
        val className: String?,
        val text: String?,
        val contentDesc: String?
    )

    private fun collectFlatNodes(node: AccessibilityNodeInfo?, out: MutableList<FlatNode>) {
        if (node == null) return

        try {
            val text = node.text?.toString()
            val desc = node.contentDescription?.toString()
            if (!text.isNullOrBlank() || !desc.isNullOrBlank()) {
                out.add(
                    FlatNode(
                        className = node.className?.toString(),
                        text = text,
                        contentDesc = desc
                    )
                )
            }

            for (i in 0 until node.childCount) {
                val child = node.getChild(i)
                collectFlatNodes(child, out)
                child?.recycle()
            }
        } catch (e: Exception) {
            Log.e(TAG, "收集节点信息时出错", e)
        }
    }

    /**
     * 简单版 BillInfo，只用来调试展示和后续扩展
     */
    data class BillInfo(
        val sourceApp: String = "WeChat",
        val amount: Double? = null,
        val title: String? = null,
        val timeStr: String? = null,
        val outAsset: String? = null,
        val merchantName: String? = null,
        val rawTexts: List<String> = emptyList()
    )

    /**
     * 根据节点列表，尝试解析出金额、时间、商户名、支付方式等
     */
    private fun buildBillInfoFromNodes(nodes: List<FlatNode>): BillInfo {
        // 所有文本（方便后续调试）
        val allTexts = nodes.mapNotNull { it.text?.trim() }.filter { it.isNotEmpty() }

        // 金额：优先匹配类似 "-12.00"、"支出12.00元" 这类
        val amountRegexList = listOf(
            Regex("[-+]?\\d+\\.\\d+"),
            Regex("支出(\\d+\\.\\d+)元")
        )
        var amount: Double? = null
        loop@ for (t in allTexts) {
            for (reg in amountRegexList) {
                val m = reg.find(t)
                if (m != null) {
                    val numStr = m.groupValues.last()
                    amount = numStr.toDoubleOrNull()
                    if (amount != null) break@loop
                }
            }
        }

        // 标题 / 商品名：优先找“商品”后面一项，否则取第一条非空文本
        val title = run {
            val idx = allTexts.indexOfFirst { it.contains("商品") }
            if (idx >= 0 && idx + 1 < allTexts.size) allTexts[idx + 1]
            else allTexts.firstOrNull()
        }

        // 时间：包含“年”、“日”的文本
        val timeStr = allTexts.firstOrNull { it.contains("年") && it.contains("日") }

        // 商户名：包含“有限公司”的文本
        val merchant = allTexts.firstOrNull { it.contains("有限公司") }

        // 支付方式 / 出账账户：包含“储蓄卡”、“信用卡”、“银行卡”等
        val outAsset = allTexts.firstOrNull {
            it.contains("储蓄卡") || it.contains("信用卡") || it.contains("银行卡")
        }

        return BillInfo(
            sourceApp = "WeChat",
            amount = amount,
            title = title,
            timeStr = timeStr,
            outAsset = outAsset,
            merchantName = merchant,
            rawTexts = allTexts
        )
    }

    /**
     * 业务判定：是否是我们关心的“微信支付完成页面”
     *
     * 条件：
     * 1. 包名 = 微信（在外层已限制）
     * 2. 存在【支付成功语义】
     * 3. 存在【主金额】
     * 4. 页面是完成态
     * 5. NOT（红包 / 收款 / 退款）
     * 6. （存在【付款给】 OR 存在【收款方】）
     */
    private fun isValidWeChatPayBill(bill: BillInfo): Boolean {
        val texts = bill.rawTexts

        // 2. 支付成功语义
        val hasSuccessSemantic = PAYMENT_SUCCESS_KEYWORDS.any { kw ->
            texts.any { it.contains(kw) }
        }

        // 3. 主金额
        val hasMainAmount = bill.amount != null

        // 4. 页面是完成态：有“当前状态”且有成功语义，且不包含“支付中/待支付”等
        val hasCurrentStatus = texts.any { it.contains("当前状态") }
        val hasProcessing = texts.any { it.contains("支付中") || it.contains("待支付") }
        val isCompletedState = hasCurrentStatus && hasSuccessSemantic && !hasProcessing

        // 5. NOT（红包 / 收款 / 退款）
        val isForbiddenType = texts.any {
            it.contains("红包") || it.contains("收款") || it.contains("退款")
        }

        // 6. （存在【付款给】 OR 存在【收款方】）
        val hasPayeeOrReceiver = texts.any {
            it.contains("付款给") || it.contains("收款方")
        }

        Log.d(
            TAG,
            "判定微信账单: hasSuccess=$hasSuccessSemantic, hasAmount=$hasMainAmount, " +
                "isCompleted=$isCompletedState, forbidden=$isForbiddenType, payeeOrReceiver=$hasPayeeOrReceiver, bill=$bill"
        )

        return hasSuccessSemantic &&
            hasMainAmount &&
            isCompletedState &&
            !isForbiddenType &&
            hasPayeeOrReceiver
    }

    /**
     * 显示支付成功Toast
     */
    private fun showPaymentSuccessToast() {
        try {
            handler.post {
                try {
                    Toast.makeText(
                        applicationContext,
                        "检测到微信支付成功！",
                        Toast.LENGTH_LONG
                    ).show()
                } catch (e: Exception) {
                    Log.e(TAG, "显示Toast时出错", e)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "发送Toast消息时出错", e)
        }
    }

    override fun onInterrupt() {
        Log.d(TAG, "无障碍服务被中断")
    }
}
