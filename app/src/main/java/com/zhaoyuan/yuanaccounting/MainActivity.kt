package com.zhaoyuan.yuanaccounting

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.zhaoyuan.yuanaccounting.ui.theme.YuanAccountingTheme

/**
 * 最小无障碍 Demo：
 * 仅提供一个按钮跳转到系统无障碍设置，让用户手动开启本应用的无障碍服务。
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            YuanAccountingTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    AccessibilityDemoScreen(
                        modifier = Modifier.padding(innerPadding),
                        onOpenAccessibilitySettings = {
                            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun AccessibilityDemoScreen(
    modifier: Modifier = Modifier,
    onOpenAccessibilitySettings: () -> Unit
) {
    Button(
        onClick = onOpenAccessibilitySettings,
        modifier = modifier
    ) {
        Text(text = "打开无障碍设置，启用本应用服务")
    }
}

@Preview(showBackground = true)
@Composable
fun AccessibilityDemoScreenPreview() {
    YuanAccountingTheme {
        AccessibilityDemoScreen(onOpenAccessibilitySettings = {})
    }
}