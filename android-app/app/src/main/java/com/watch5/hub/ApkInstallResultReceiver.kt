package com.watch5.hub

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast

/**
 * Nhận kết quả từ PackageInstaller.Session khi cập nhật OTA trong app.
 * Dùng explicit BroadcastReceiver (exported=false) để tương thích chuẩn Android 14/15+.
 */
class ApkInstallResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val rawMsg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirmIntent) }
                        .onFailure { e ->
                            WatchHubEngine.addLog("Loi mo xac nhan OTA session: ${e.message}")
                        }
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                AppUpdater.pendingInstallFile = null
                WatchHubEngine.addLog("OTA PackageInstaller.Session thanh cong!")
                Toast.makeText(context, "Đã cập nhật Redmi Watch Hub thành công!", Toast.LENGTH_LONG).show()
            }

            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                AppUpdater.pendingInstallFile = null
                WatchHubEngine.addLog("Nguoi dung da huy cai dat OTA.")
            }

            else -> {
                val friendly = AppUpdater.describeInstallStatus(status, rawMsg)
                WatchHubEngine.addLog("OTA PackageInstaller loi ($status): $rawMsg")
                Toast.makeText(context, friendly, Toast.LENGTH_LONG).show()
            }
        }
    }
}
