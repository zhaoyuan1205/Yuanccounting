package com.zhaoyuan.yuanaccounting

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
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

        // 主动扫描参数（钱迹同款思路）
        private const val SCAN_INTERVAL = 300L
        private const val MAX_SCAN_COUNT = 8
        private const val DEBOUNCE_TIME = 3000L
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scanHandlerThread = HandlerThread("AccessibilityScan").apply {
        start()
    }
    private val scanHandler = Handler(scanHandlerThread.looper)

    private var scanning = false
    private var scanCount = 0
    private var lastTriggerTime = 0L

    // ================= 生命周期 =================

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.d(TAG, "无障碍服务已连接")
        startKeepAliveService()
    }

    override fun onDestroy() {
        super.onDestroy()
        scanHandlerThread.quitSafely()
        Log.d(TAG, "无障碍服务已销毁")
    }

    private fun startKeepAliveService() {
        val intent = Intent(this, AccessibilityKeepAliveService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    override fun onInterrupt() {
        Log.d(TAG, "无障碍服务被中断")
    }

    // ================= 事件入口（只做触发） =================

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        // 快速检查，避免不必要的处理
        val packageName = event.packageName?.toString()
        if (packageName != WECHAT_PACKAGE) return

        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                // 测试日志：进入微信窗口
                val className = event.className?.toString() ?: "未知"
                Log.d(TAG, "📱 进入微信窗口: $className")
                scheduleScan()
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                scheduleScan()
            }
        }
    }

    // ================= 主动扫描核心（关键） =================

    private fun scheduleScan() {
        if (scanning) return

        scanning = true
        scanCount = 0

        // 使用后台线程执行扫描，避免阻塞主线程
        scanHandler.post(scanRunnable)
    }

    private val scanRunnable = object : Runnable {
        override fun run() {
            try {
                // rootInActiveWindow 可能耗时，在后台线程执行
                val root = rootInActiveWindow
                if (root != null && root.packageName == WECHAT_PACKAGE) {
                    detectWeChatPay(root)
                    root.recycle() // 及时回收节点，避免内存泄漏
                }
            } catch (e: Exception) {
                Log.e(TAG, "扫描异常", e)
            }

            scanCount++
            if (scanCount < MAX_SCAN_COUNT) {
                scanHandler.postDelayed(this, SCAN_INTERVAL)
            } else {
                scanning = false
            }
        }
    }

    // ================= 微信支付识别 =================

    private fun detectWeChatPay(root: AccessibilityNodeInfo) {
        val texts = mutableListOf<String>()
        collectTexts(root, texts)

        if (texts.isEmpty()) return

        val isSuccess = texts.containsAny("支付成功", "已完成支付")
        val isForbidden = texts.containsAny("红包", "收款", "退款")
        val isProcessing = texts.containsAny("支付中", "确认支付", "立即支付")

        if (!isSuccess || isForbidden || isProcessing) return

        val amount = extractMainAmount(texts) ?: return
        if (!texts.containsAny("付款给", "收款方")) return

        val now = System.currentTimeMillis()
        if (now - lastTriggerTime < DEBOUNCE_TIME) return
        lastTriggerTime = now

        Log.d(TAG, "✓ 检测到微信支付成功，金额=$amount")

        // UI 操作需要在主线程执行
        mainHandler.post {
            BottomOverlay.show(applicationContext)
            Toast.makeText(
                applicationContext,
                "检测到微信支付成功：$amount",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    // ================= 工具方法 =================

    private fun collectTexts(node: AccessibilityNodeInfo?, out: MutableList<String>) {
        if (node == null) return

        node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            out.add(it)
        }

        // 限制递归深度，避免过深的节点树导致性能问题
        val childCount = node.childCount
        if (childCount > 0 && childCount < 100) { // 限制子节点数量
            for (i in 0 until childCount) {
                val child = node.getChild(i)
                collectTexts(child, out)
                child?.recycle() // 及时回收子节点
            }
        }
    }

    private fun extractMainAmount(texts: List<String>): String? {
        val regex = Regex("￥\\s*\\d+(\\.\\d{1,2})?")
        return texts.firstOrNull { regex.containsMatchIn(it) }
            ?.let { regex.find(it)?.value }
    }

    private fun List<String>.containsAny(vararg keys: String): Boolean {
        return keys.any { key -> any { it.contains(key) } }
    }
}
