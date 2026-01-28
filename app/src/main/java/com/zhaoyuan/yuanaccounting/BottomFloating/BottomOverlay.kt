package com.zhaoyuan.yuanaccounting.BottomFloating

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat

object BottomOverlay {

    private const val TAG = "BottomOverlay"

    fun show(context: Context) {
        Log.d(TAG, "尝试显示悬浮窗，context: ${context.javaClass.simpleName}")
        
        // 使用applicationContext确保上下文正确
        val appContext = context.applicationContext
        
        if (!Settings.canDrawOverlays(appContext)) {
            Log.w(TAG, "没有悬浮窗权限")
            requestPermission(appContext)
            return
        }

        val intent = Intent(appContext, OverlayService::class.java).apply {
            // 添加标志以确保从后台可以启动
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                appContext.startForegroundService(intent)
                Log.d(TAG, "已调用 startForegroundService")
            } else {
                appContext.startService(intent)
                Log.d(TAG, "已调用 startService")
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "启动服务失败：权限不足", e)
        } catch (e: IllegalStateException) {
            Log.e(TAG, "启动服务失败：后台限制（Android 12+）", e)
            // Android 12+ 从后台启动前台服务的限制
            // 尝试使用通知或延迟启动
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Log.w(TAG, "Android 12+ 后台限制，尝试使用Handler延迟启动")
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    try {
                        appContext.startForegroundService(intent)
                        Log.d(TAG, "延迟启动成功")
                    } catch (e2: Exception) {
                        Log.e(TAG, "延迟启动也失败", e2)
                    }
                }, 100)
            }
        } catch (e: Exception) {
            Log.e(TAG, "启动 OverlayService 失败", e)
        }
    }

    fun hide(context: Context) {
        val intent = Intent(context, OverlayService::class.java)
        context.stopService(intent)
    }

    private fun requestPermission(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    }
}
