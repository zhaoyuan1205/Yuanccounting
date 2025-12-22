package com.zhaoyuan.yuanaccounting

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.view.accessibility.AccessibilityEvent

/**
 * 无障碍服务
 * 运行在独立进程中，确保多任务页关闭应用后仍能运行
 */
class MyAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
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
        // 处理无障碍事件
    }

    override fun onInterrupt() {
        // 必须实现
    }
}
