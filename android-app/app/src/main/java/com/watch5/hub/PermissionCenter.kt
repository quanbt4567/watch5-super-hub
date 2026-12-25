package com.watch5.hub

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Trung tâm cấp quyền cho Redmi Watch Hub.
 *
 * Mục tiêu: người dùng không phải tự mò trong Cài đặt hệ thống.
 * - Quyền thường (runtime): xin trực tiếp bằng hộp thoại hệ thống.
 * - Quyền đặc biệt (Truy cập thông báo, bỏ tối ưu pin, báo thức chính xác):
 *   Android không cho app tự cấp, chỉ mở đúng màn hình hệ thống bằng deep-link.
 * - Quyền của app KHÁC (ntfy, Mi Fitness): không app nào cấp hộ được.
 *   Tối đa có thể làm là mở đúng màn hình cài đặt của app đó + hướng dẫn.
 *   Đây là giới hạn của Android, không phải thiếu sót của Hub.
 *
 * Cam kết an toàn giữ nguyên: KHÔNG AccessibilityService, KHÔNG vẽ đè màn hình
 * (SYSTEM_ALERT_WINDOW) — để app ngân hàng không cảnh báo.
 */
object PermissionCenter {

    const val PKG_NTFY = "io.heckel.ntfy"
    const val PKG_MI_FITNESS = "com.xiaomi.wearable"
    const val PKG_NOTIFY = "com.mc.xiaomi1"

    enum class ItemId {
        POST_NOTIFICATIONS,
        LOCATION,
        CALENDAR,
        RESTRICTED_SETTINGS,
        NOTIFICATION_LISTENER,
        BATTERY_OPTIMIZATION,
        NTFY_APP,
        MI_FITNESS,
        EXACT_ALARM // tùy chọn: chỉ bật khi app dùng AlarmManager (xem README)
    }

    enum class RestrictedGateAction {
        /** Android 12 trở xuống, đã có quyền Listener, hoặc đã xác nhận bật Cài đặt bị hạn chế. */
        OPEN_LISTENER_DIRECTLY,
        /** Android 13+ chưa từng mở Thông tin ứng dụng — bắt buộc mở Bước 1 trước. */
        OPEN_APP_INFO_FIRST,
        /** Đã mở Thông tin ứng dụng — hỏi xác nhận đã bật Cài đặt bị hạn chế rồi mới sang Bước 2. */
        CONFIRM_THEN_OPEN_LISTENER
    }

    enum class State { GRANTED, MISSING, NOT_INSTALLED, NOT_APPLICABLE }

    data class ItemStatus(
        val id: ItemId,
        val title: String,
        val why: String,
        val state: State,
        /** true = quyền thường, xin bằng hộp thoại; false = phải mở màn hình hệ thống. */
        val isRuntime: Boolean,
        /** false = tùy chọn, không tính vào "đã đủ quyền". */
        val required: Boolean = true
    ) {
        val ok: Boolean get() = state == State.GRANTED || state == State.NOT_APPLICABLE
    }

    // ------------------------------------------------------------------ check

    fun checkAll(context: Context, includeExactAlarm: Boolean = false): List<ItemStatus> {
        val items = mutableListOf(
            ItemStatus(
                ItemId.POST_NOTIFICATIONS,
                "Thông báo của Hub",
                "Để Hub hiện thông báo chỉ đường, báo pin, nhắc lịch trên điện thoại — Mi Fitness chỉ chuyển tiếp được thông báo đã hiện trên thanh trạng thái.",
                if (hasPostNotifications(context)) State.GRANTED else State.MISSING,
                isRuntime = true
            ),
            ItemStatus(
                ItemId.LOCATION,
                "Vị trí (GPS)",
                "Cho chế độ tốc độ GPS và chỉ đường Maps tính khoảng cách còn lại.",
                if (hasLocation(context)) State.GRANTED else State.MISSING,
                isRuntime = true
            ),
            ItemStatus(
                ItemId.CALENDAR,
                "Đọc Lịch điện thoại (Tùy chọn)",
                "Đồng bộ trực tiếp Google Calendar / Lịch Xiaomi vào Hub với đầy đủ ngày giờ & tự nhắc qua ntfy.",
                if (hasCalendar(context)) State.GRANTED else State.MISSING,
                isRuntime = true,
                required = false
            ),
            ItemStatus(
                ItemId.RESTRICTED_SETTINGS,
                "1. Cho phép cài đặt bị hạn chế (Android 13+)",
                "BẮT BUỘC bật bước này TRƯỚC khi mở Truy cập thông báo (vì app cài từ file APK ngoài CH Play).\nCách làm: Mở Thông tin ứng dụng → chạm dấu ⋮ góc trên phải (hoặc kéo xuống cuối trên Xiaomi HyperOS) → chọn \"Cho phép cài đặt bị hạn chế\" → xác nhận vân tay/mật khẩu → quay lại đây bấm xác nhận.",
                when {
                    !requiresRestrictedSettingsStep() -> State.NOT_APPLICABLE
                    isRestrictedSettingsReady(context) -> State.GRANTED
                    else -> State.MISSING
                },
                isRuntime = false
            ),
            ItemStatus(
                ItemId.NOTIFICATION_LISTENER,
                "2. Truy cập thông báo cho Hub",
                "Cần hoàn thành Bước 1 (Cài đặt bị hạn chế) trước rồi mới mở được mục này. Giúp Hub đọc bài nhạc đang phát, điều khiển nhạc và đồng bộ chỉ đường Google Maps. KHÔNG dùng Trợ năng (Accessibility) nên an toàn cho app ngân hàng.",
                if (hasNotificationListener(context)) State.GRANTED else State.MISSING,
                isRuntime = false
            ),
            ItemStatus(
                ItemId.BATTERY_OPTIMIZATION,
                "Chạy nền không bị giới hạn pin",
                "Để Hub không bị hệ thống giết khi tắt màn hình — mất quyền này là thông báo chỉ đường và nhạc dễ đứt giữa chừng.",
                if (isIgnoringBatteryOptimizations(context)) State.GRANTED else State.MISSING,
                isRuntime = false
            ),
            ItemStatus(
                ItemId.NTFY_APP,
                "App ntfy sẵn sàng",
                "ntfy nhận tin từ Hub rồi hiện thành thông báo để Mi Fitness đẩy lên đồng hồ. Cần cài ntfy, bật thông báo cho ntfy và cho ntfy chạy nền không giới hạn pin.",
                when {
                    !isInstalled(context, PKG_NTFY) -> State.NOT_INSTALLED
                    areNotificationsEnabledFor(context, PKG_NTFY) -> State.GRANTED
                    else -> State.MISSING
                },
                isRuntime = false
            ),
            ItemStatus(
                ItemId.MI_FITNESS,
                "Mi Fitness chuyển tiếp thông báo",
                "Trong Mi Fitness phải bật chuyển tiếp thông báo cho app ntfy thì tin mới lên đồng hồ. Hub không tự bật hộ được, bấm nút để mở Mi Fitness rồi xác nhận bên dưới.",
                when {
                    !isInstalled(context, PKG_MI_FITNESS) && !isInstalled(context, PKG_NOTIFY) -> State.NOT_INSTALLED
                    isMiFitnessConfirmed(context) -> State.GRANTED
                    else -> State.MISSING
                },
                isRuntime = false
            )
        )
        if (includeExactAlarm) {
            items += ItemStatus(
                ItemId.EXACT_ALARM,
                "Báo thức chính xác",
                "Để nhắc lịch kêu đúng phút kể cả khi máy đang tiết kiệm pin.",
                if (canScheduleExactAlarms(context)) State.GRANTED else State.MISSING,
                isRuntime = false,
                required = false
            )
        }
        return items
    }

    fun missingRuntimePermissions(context: Context): Array<String> {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasPostNotifications(context)
        ) perms += Manifest.permission.POST_NOTIFICATIONS
        if (!hasLocation(context)) {
            perms += Manifest.permission.ACCESS_FINE_LOCATION
            perms += Manifest.permission.ACCESS_COARSE_LOCATION
        }
        return perms.toTypedArray()
    }

    fun allRequiredGranted(context: Context): Boolean =
        checkAll(context).filter { it.required }.all { it.ok }

    // ------------------------------------------------------------- từng quyền

    fun hasPostNotifications(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

    fun hasLocation(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

    fun hasCalendar(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED

    fun hasNotificationListener(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context)
            .contains(context.packageName)

    fun requiresRestrictedSettingsStep(sdkInt: Int = Build.VERSION.SDK_INT): Boolean =
        sdkInt >= Build.VERSION_CODES.TIRAMISU

    fun isRestrictedSettingsStepSatisfied(
        sdkInt: Int,
        hasNotificationListener: Boolean,
        confirmedByUser: Boolean
    ): Boolean = !requiresRestrictedSettingsStep(sdkInt) || hasNotificationListener || confirmedByUser

    fun decideNotificationListenerGateAction(
        sdkInt: Int,
        hasNotificationListener: Boolean,
        visitedAppInfo: Boolean,
        confirmedByUser: Boolean
    ): RestrictedGateAction {
        if (isRestrictedSettingsStepSatisfied(sdkInt, hasNotificationListener, confirmedByUser)) {
            return RestrictedGateAction.OPEN_LISTENER_DIRECTLY
        }
        return if (visitedAppInfo) {
            RestrictedGateAction.CONFIRM_THEN_OPEN_LISTENER
        } else {
            RestrictedGateAction.OPEN_APP_INFO_FIRST
        }
    }

    fun isRestrictedSettingsVisited(context: Context): Boolean =
        context.getSharedPreferences("watch5_hub_prefs", Context.MODE_PRIVATE)
            .getBoolean("restricted_settings_visited", false)

    fun setRestrictedSettingsVisited(context: Context, visited: Boolean) {
        context.getSharedPreferences("watch5_hub_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("restricted_settings_visited", visited)
            .apply()
    }

    fun isRestrictedSettingsConfirmed(context: Context): Boolean =
        context.getSharedPreferences("watch5_hub_prefs", Context.MODE_PRIVATE)
            .getBoolean("restricted_settings_confirmed", false)

    fun setRestrictedSettingsConfirmed(context: Context, confirmed: Boolean) {
        context.getSharedPreferences("watch5_hub_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("restricted_settings_confirmed", confirmed)
            .apply()
    }

    fun isRestrictedSettingsReady(context: Context): Boolean =
        isRestrictedSettingsStepSatisfied(
            sdkInt = Build.VERSION.SDK_INT,
            hasNotificationListener = hasNotificationListener(context),
            confirmedByUser = isRestrictedSettingsConfirmed(context)
        )

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return false
        return am.canScheduleExactAlarms()
    }

    fun isInstalled(context: Context, packageName: String): Boolean = try {
        context.packageManager.getPackageInfo(packageName, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    /**
     * Chỉ kiểm tra được thông báo của CHÍNH Hub một cách đáng tin.
     * Với app khác, Android không cho đọc trạng thái kênh thông báo;
     * hàm này trả true nếu app đã cài (coi như "đã sẵn sàng, còn lại
     * người dùng xác nhận trong màn hình cài đặt của app đó").
     */
    private fun areNotificationsEnabledFor(context: Context, packageName: String): Boolean =
        if (packageName == context.packageName) {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        } else {
            isInstalled(context, packageName)
        }

    // ----------------------------------------------------------------- action

    fun isMiFitnessConfirmed(context: Context): Boolean =
        context.getSharedPreferences("watch5_hub_prefs", Context.MODE_PRIVATE)
            .getBoolean("mi_fitness_notif_confirmed", false)

    fun setMiFitnessConfirmed(context: Context, confirmed: Boolean) {
        context.getSharedPreferences("watch5_hub_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("mi_fitness_notif_confirmed", confirmed)
            .apply()
    }

    /** Mở đúng màn hình hệ thống cho một mục. Quyền runtime do Activity xin riêng. */
    fun openSettingsFor(activity: Activity, id: ItemId) {
        when (id) {
            ItemId.POST_NOTIFICATIONS -> openAppNotificationSettings(activity, activity.packageName)
            ItemId.LOCATION, ItemId.CALENDAR -> openAppDetails(activity, activity.packageName)
            ItemId.RESTRICTED_SETTINGS -> openRestrictedSettingsGuide(activity)
            ItemId.NOTIFICATION_LISTENER -> openNotificationListenerWithGuard(activity)
            ItemId.BATTERY_OPTIMIZATION -> requestIgnoreBatteryOptimizations(activity)
            ItemId.NTFY_APP -> openNtfySetup(activity)
            ItemId.MI_FITNESS -> openMiFitness(activity)
            ItemId.EXACT_ALARM -> requestExactAlarm(activity)
        }
    }

    /** Mở Thông tin ứng dụng để người dùng bật "Cho phép cài đặt bị hạn chế" (Bước 1 trên Android 13+). */
    fun openRestrictedSettingsGuide(activity: Activity) {
        setRestrictedSettingsVisited(activity, true)
        toast(
            activity,
            "Chạm dấu ⋮ góc trên phải (hoặc kéo xuống cuối trên HyperOS) → chọn \"Cho phép cài đặt bị hạn chế\""
        )
        openAppDetails(activity, activity.packageName)
    }

    /**
     * Cổng kiểm tra bắt buộc trước khi mở Truy cập thông báo:
     * Trên Android 13+, nếu chưa bật "Cho phép cài đặt bị hạn chế" ở Thông tin ứng dụng,
     * Android sẽ khóa mờ nút gạt Truy cập thông báo. Hàm này bắt buộc dẫn qua Bước 1 trước.
     */
    fun openNotificationListenerWithGuard(
        activity: Activity,
        onBeforeOpenAppInfo: (() -> Unit)? = null,
        onBeforeOpenListener: (() -> Unit)? = null
    ) {
        val action = decideNotificationListenerGateAction(
            sdkInt = Build.VERSION.SDK_INT,
            hasNotificationListener = hasNotificationListener(activity),
            visitedAppInfo = isRestrictedSettingsVisited(activity),
            confirmedByUser = isRestrictedSettingsConfirmed(activity)
        )
        when (action) {
            RestrictedGateAction.OPEN_LISTENER_DIRECTLY -> {
                onBeforeOpenListener?.invoke()
                openNotificationListenerSettings(activity)
            }
            RestrictedGateAction.OPEN_APP_INFO_FIRST -> {
                androidx.appcompat.app.AlertDialog.Builder(activity)
                    .setTitle("🔒 Bước 1/2: Mở Cài đặt bị hạn chế trước")
                    .setMessage(
                        "Trên Android 13+ (đặc biệt Xiaomi HyperOS/MIUI), bạn BẮT BUỘC phải bật \"Cho phép cài đặt bị hạn chế\" trước — nếu mở thẳng Truy cập thông báo nút gạt sẽ bị khóa mờ.\n\n" +
                        "Cách làm nhanh:\n" +
                        "1. Bấm \"Mở Thông tin ứng dụng (Bước 1)\" bên dưới\n" +
                        "2. Chạm dấu ⋮ (3 chấm) góc trên bên phải (hoặc kéo xuống cuối trang trên HyperOS)\n" +
                        "3. Chọn \"Cho phép cài đặt bị hạn chế\" → xác nhận vân tay/mật khẩu\n" +
                        "4. Bấm Quay lại ứng dụng để mở Truy cập thông báo (Bước 2)"
                    )
                    .setPositiveButton("Mở Thông tin ứng dụng (Bước 1)") { _, _ ->
                        onBeforeOpenAppInfo?.invoke()
                        openRestrictedSettingsGuide(activity)
                    }
                    .setNeutralButton("Vẫn bị mờ / Không thấy nút?") { _, _ ->
                        showStillGreyedOutTroubleshootingDialog(activity, onBeforeOpenListener)
                    }
                    .setNegativeButton("Để sau", null)
                    .show()
            }
            RestrictedGateAction.CONFIRM_THEN_OPEN_LISTENER -> {
                androidx.appcompat.app.AlertDialog.Builder(activity)
                    .setTitle("✅ Bước 2/2: Xác nhận & Mở Truy cập thông báo")
                    .setMessage(
                        "Bạn đã mở trang Thông tin ứng dụng.\n\n" +
                        "• Nếu đã bấm \"Cho phép cài đặt bị hạn chế\" thành công → chọn \"Đã bật → Mở Truy cập thông báo\" để bật công tắc cho Redmi Watch Hub.\n" +
                        "• Nếu bật xong mà nút gạt vẫn bị mờ → chọn \"Vẫn bị mờ? Xem cách gỡ\"."
                    )
                    .setPositiveButton("Đã bật → Mở Truy cập thông báo") { _, _ ->
                        setRestrictedSettingsConfirmed(activity, true)
                        onBeforeOpenListener?.invoke()
                        openNotificationListenerSettings(activity)
                    }
                    .setNeutralButton("Vẫn bị mờ? Xem cách gỡ") { _, _ ->
                        showStillGreyedOutTroubleshootingDialog(activity, onBeforeOpenListener)
                    }
                    .setNegativeButton("Mở lại Bước 1") { _, _ ->
                        onBeforeOpenAppInfo?.invoke()
                        openRestrictedSettingsGuide(activity)
                    }
                    .show()
            }
        }
    }

    fun buildAdbUnlockCommands(packageName: String = "com.watch5.hub"): String =
        "adb shell appops set $packageName ACCESS_RESTRICTED_SETTINGS allow\n" +
            "adb shell cmd notification allow_listener $packageName/$packageName.MusicNotificationListener"

    /**
     * Hướng dẫn gỡ triệt để khi đã bật "Cài đặt bị hạn chế" nhưng nút gạt Truy cập thông báo vẫn bị mờ
     * (Tapjacking/lớp phủ màn hình, thứ tự kích hoạt Android 13-15, Không gian thứ hai, hoặc ADB).
     */
    fun showStillGreyedOutTroubleshootingDialog(
        activity: Activity,
        onBeforeOpenListener: (() -> Unit)? = null
    ) {
        val msg =
            "Nếu đã bật \"Cho phép cài đặt bị hạn chế\" mà nút gạt vẫn bị mờ (hoặc không thấy mục đó trong Thông tin ứng dụng), hãy kiểm tra 4 nguyên nhân này:\n\n" +
            "1️⃣ TẮT LỚP PHỦ MÀN HÌNH (hay gặp nhất!):\n" +
            "Android khóa mờ nút gạt khi đang có Bong bóng chat Messenger/Zalo, Thanh bên / Game Turbo, Phím ảo (Quick Ball), hoặc app lọc ánh sáng xanh / giảm độ sáng. Hãy tắt tạm rồi mở lại.\n\n" +
            "2️⃣ KÍCH HOẠT ĐÚNG THỨ TỰ (Android 13–15):\n" +
            "Bấm nút \"Kích hoạt / Thử lại Truy cập thông báo\" bên dưới → chạm vào nút gạt để hiện popup cảnh báo → bấm OK → vuốt đóng app Cài đặt → vào lại Thông tin ứng dụng bật \"Cho phép cài đặt bị hạn chế\" → quay lại bật.\n\n" +
            "3️⃣ KHÔNG DÙNG ỨNG DỤNG KÉP / KHÔNG GIAN THỨ 2:\n" +
            "Chỉ cấp được quyền này ở hồ sơ chính.\n\n" +
            "4️⃣ GỠ 100% TRONG 1 GIÂY BẰNG PC (ADB):\n" +
            "Bấm \"Copy lệnh ADB\" bên dưới để dán vào máy tính khi cắm cáp USB."

        androidx.appcompat.app.AlertDialog.Builder(activity)
            .setTitle("🛠️ Cách gỡ khi nút gạt vẫn bị mờ")
            .setMessage(msg)
            .setPositiveButton("Thử mở Truy cập thông báo") { _, _ ->
                onBeforeOpenListener?.invoke()
                openNotificationListenerSettings(activity)
            }
            .setNeutralButton("Copy lệnh ADB") { _, _ ->
                val cmds = buildAdbUnlockCommands(activity.packageName)
                val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                cm?.setPrimaryClip(android.content.ClipData.newPlainText("ADB Unlock Watch5 Hub", cmds))
                toast(activity, "Đã copy 2 lệnh ADB mở khóa vào Clipboard!")
            }
            .setNegativeButton("Mở lại Bước 1") { _, _ ->
                openRestrictedSettingsGuide(activity)
            }
            .show()
    }

    fun openNotificationListenerSettings(activity: Activity) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Làm nổi bật đúng listener của Hub trong danh sách (Android 11+).
            val component = ComponentName(activity, MusicNotificationListener::class.java)
            intent.putExtra(
                Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                component.flattenToString()
            )
        }
        if (!launch(activity, intent)) {
            launch(activity, Intent(Settings.ACTION_SETTINGS))
            toast(activity, "Vào Cài đặt > Ứng dụng > Quyền đặc biệt > Truy cập thông báo, bật Redmi Watch Hub")
        }
    }

    fun requestIgnoreBatteryOptimizations(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val direct = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${activity.packageName}")
            )
            if (launch(activity, direct)) return
        }
        if (!launch(activity, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) {
            openAppDetails(activity, activity.packageName)
            toast(activity, "Vào Pin > Không giới hạn để Hub chạy nền ổn định")
        }
    }

    fun requestExactAlarm(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.parse("package:${activity.packageName}")
            )
            if (launch(activity, intent)) return
        }
        openAppDetails(activity, activity.packageName)
    }

    /**
     * ntfy là app khác: Hub không cấp quyền hộ được.
     * Làm tối đa có thể: chưa cài thì mở trang tải; đã cài thì mở
     * màn hình thông báo của ntfy (nơi bật thông báo + mức ưu tiên).
     */
    fun openNtfySetup(activity: Activity) {
        if (!isInstalled(activity, PKG_NTFY)) {
            if (!launch(activity, Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$PKG_NTFY")))) {
                launch(
                    activity,
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$PKG_NTFY"))
                )
            }
            toast(activity, "Cài app ntfy trước, rồi quay lại đây bấm tiếp")
            return
        }
        toast(activity, "Bật thông báo cho ntfy, để mức ưu tiên cao; sau đó vào Pin của ntfy chọn Không giới hạn")
        openAppNotificationSettings(activity, PKG_NTFY)
    }

    fun openNtfyBatterySettings(activity: Activity) {
        toast(activity, "Vào Pin > Không giới hạn để ntfy không bị giết nền")
        openAppDetails(activity, PKG_NTFY)
    }

    /**
     * Chuyển tiếp thông báo theo từng app nằm trong Mi Fitness,
     * không có API/deep-link công khai để bật từ bên ngoài.
     * Mở Mi Fitness + hiện hướng dẫn từng bước là mức tối đa.
     */
    fun openMiFitness(activity: Activity) {
        val target = when {
            isInstalled(activity, PKG_MI_FITNESS) -> PKG_MI_FITNESS
            isInstalled(activity, PKG_NOTIFY) -> PKG_NOTIFY
            else -> null
        }
        if (target == null) {
            toast(activity, "Chưa thấy Mi Fitness hoặc Notify for Xiaomi trên máy này")
            return
        }
        toast(
            activity,
            "Trong Mi Fitness: chọn đồng hồ > Thông báo > Thông báo ứng dụng > bật ntfy"
        )
        val launchIntent = activity.packageManager.getLaunchIntentForPackage(target)
        if (launchIntent == null || !launch(activity, launchIntent)) {
            openAppDetails(activity, target)
        }
    }

    fun openAppNotificationSettings(activity: Activity, packageName: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            if (launch(activity, intent)) return
        }
        openAppDetails(activity, packageName)
    }

    fun openAppDetails(activity: Activity, packageName: String) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:$packageName")
        )
        if (!launch(activity, intent)) {
            launch(activity, Intent(Settings.ACTION_SETTINGS))
        }
    }

    // ----------------------------------------------------------------- helper

    /** Mọi deep-link đều bọc try/catch: ROM hãng nào thiếu màn hình cũng không crash. */
    private fun launch(activity: Activity, intent: Intent): Boolean = try {
        activity.startActivity(intent)
        true
    } catch (e: Exception) {
        false
    }

    private fun toast(activity: Activity, message: String) {
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
    }
}
