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
import com.zhaoyuan.yuanaccounting.BottomFloating.BottomOverlay

class MyAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "MyAccessibilityService"
        private const val WECHAT_PACKAGE = "com.tencent.mm"
        private const val DEBOUNCE_TIME = 3000L
    }

    private var lastTriggerTime = 0L
    private val handler = Handler(Looper.getMainLooper())

    // ================= 生命周期 =================

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.d(TAG, "无障碍服务已连接")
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

    // ================= 事件入口 =================

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.packageName?.toString() != WECHAT_PACKAGE) return

        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) return

        val now = System.currentTimeMillis()
        if (now - lastTriggerTime < DEBOUNCE_TIME) return

        val root = rootInActiveWindow ?: return

        try {
            val result = detectWeChatPay(root)
            if (result != null) {
                lastTriggerTime = now
                Log.d(TAG, "✓ 检测到微信支付成功：$result")
                showToast("检测到微信支付成功：￥${result.amount}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "处理微信支付页面异常", e)
        }
    }

    override fun onInterrupt() {
        Log.d(TAG, "无障碍服务被中断")
    }

    // ================= 核心检测逻辑 =================

    private fun detectWeChatPay(root: AccessibilityNodeInfo): PayResult? {
        val texts = mutableListOf<String>()
        collectTexts(root, texts)
        var flag: Boolean = false

        // 1. 支付成功语义
        if (texts.containsAny("支付成功", "已完成支付")) flag=true

        // 2. 排除场景
        if (texts.containsAny("红包", "收款", "退款")) flag=true

        // 3. 页面完成态
        if (texts.containsAny("确认支付", "立即支付", "支付中")) flag=true
//        if (hasInput(root)) flag=true

        if (flag){
            Log.d(TAG, "准备显示悬浮窗")
            // 确保在主线程中调用
            handler.post {
                BottomOverlay.show(applicationContext)
            }
        }

        // 4. 主金额
        val amount = extractMainAmount(texts) ?: return null

        // 5. 交易方向
        if (!texts.containsAny("付款给", "收款方")) return null

        val merchant = extractMerchant(texts)

        return PayResult(amount, merchant)
    }

    // ================= 数据结构 =================

    data class PayResult(
        val amount: String,
        val merchant: String?
    )

    // ================= 工具方法 =================

    private fun collectTexts(node: AccessibilityNodeInfo?, out: MutableList<String>) {
        if (node == null) return
        node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            out.add(it)
        }
        for (i in 0 until node.childCount) {
            collectTexts(node.getChild(i), out)
        }
    }

    private fun extractMainAmount(texts: List<String>): String? {
        val regex = Regex("￥\\s*\\d+(\\.\\d{1,2})?")
        return texts.firstOrNull { regex.containsMatchIn(it) }
            ?.let { regex.find(it)?.value }
    }

    private fun extractMerchant(texts: List<String>): String? {
        val idx = texts.indexOfFirst {
            it.contains("付款给") || it.contains("收款方")
        }
        return if (idx >= 0 && idx + 1 < texts.size) texts[idx + 1] else null
    }

    private fun hasInput(node: AccessibilityNodeInfo?): Boolean {
        if (node == null) return false
        if (node.className == "android.widget.EditText") return true
        for (i in 0 until node.childCount) {
            if (hasInput(node.getChild(i))) return true
        }
        return false
    }

    private fun List<String>.containsAny(vararg keys: String): Boolean {
        return keys.any { key -> this.any { it.contains(key) } }
    }

    private fun showToast(msg: String) {
        handler.post {
            Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show()
        }
    }
}
