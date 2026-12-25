package com.watch5.hub

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Màn hình "Cấp quyền đầy đủ": checklist một chạm, không phải mò Cài đặt.
 *
 * - Nút "Cấp tất cả quyền thường": xin POST_NOTIFICATIONS + vị trí một lượt,
 *   xong tự dẫn qua từng quyền đặc biệt còn thiếu (mỗi lần quay lại màn hình
 *   này sẽ mở tiếp mục kế tiếp cho tới khi đủ hoặc người dùng bấm Dừng).
 * - Mỗi dòng có nút riêng để cấp/mở đúng màn hình của mục đó.
 * - Trạng thái đọc lại trực tiếp mỗi lần onResume.
 *
 * Giao diện dựng bằng code theo tông tối của app (#0C0C0E nền, #171719 thẻ,
 * #BAFB66 nhấn) để không phải sửa layout XML hiện có.
 */
class PermissionCenterActivity : AppCompatActivity() {

    private lateinit var listContainer: LinearLayout
    private lateinit var summaryText: TextView
    private lateinit var grantAllButton: Button

    /** Đang trong lượt "cấp tất cả" dẫn qua từng quyền đặc biệt hay không. */
    private var walkMode = false
    private var skipNextResumeAdvance = false

    private val runtimeLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        render()
        if (walkMode) {
            skipNextResumeAdvance = true
            openNextMissingSpecial()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0C0C0E"))
            setPadding(dp(16), dp(20), dp(16), dp(16))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(dp(16), bars.top + dp(16), dp(16), bars.bottom + dp(16))
            insets
        }

        root.addView(TextView(this).apply {
            text = "Cấp quyền đầy đủ"
            textSize = 22f
            setTextColor(Color.parseColor("#F7F7F8"))
            setTypeface(typeface, Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "Cấp đủ các mục dưới đây để thông báo chỉ đường, nhạc và nhắc lịch " +
                "lên đồng hồ ổn định. Hub không dùng Trợ năng hay vẽ đè màn hình " +
                "nên app ngân hàng không cảnh báo."
            textSize = 14f
            setTextColor(Color.parseColor("#BDBDC6"))
            setPadding(0, dp(8), 0, dp(4))
        })

        summaryText = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.parseColor("#BAFB66"))
            setPadding(0, dp(8), 0, dp(12))
        }
        root.addView(summaryText)

        grantAllButton = Button(this).apply {
            text = "Cấp tất cả quyền thường"
            setOnClickListener { startGrantAll() }
        }
        root.addView(grantAllButton)

        listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16), 0, 0)
        }
        root.addView(ScrollView(this).apply {
            addView(listContainer)
        })

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        render()
        if (skipNextResumeAdvance) {
            skipNextResumeAdvance = false
            return
        }
        if (walkMode) openNextMissingSpecial()
    }

    override fun onPause() {
        super.onPause()
        // Người dùng rời màn hình bằng nút Back trong lúc đang dẫn:
        // giữ walkMode để quay lại là đi tiếp; chỉ dừng khi đủ quyền
        // hoặc khi họ bấm lại nút chính (xem startGrantAll).
    }

    // ------------------------------------------------------------------ flow

    private fun startGrantAll() {
        if (walkMode) {
            walkMode = false
            lastOpenedId = null
            render()
            Toast.makeText(this, "Đã dừng dẫn cấp quyền", Toast.LENGTH_SHORT).show()
            return
        }
        walkMode = true
        lastOpenedId = null
        val runtime = PermissionCenter.missingRuntimePermissions(this)
        if (runtime.isNotEmpty()) {
            runtimeLauncher.launch(runtime)
        } else {
            openNextMissingSpecial()
        }
        render()
    }

    /** Mở màn hình hệ thống của mục đặc biệt đầu tiên còn thiếu. */
    private fun openNextMissingSpecial() {
        val next = PermissionCenter.checkAll(this)
            .firstOrNull { it.required && !it.isRuntime && !it.ok }
        if (next == null) {
            walkMode = false
            render()
            Toast.makeText(
                this,
                "Đã đủ quyền. Bấm Test ntfy trong Cài đặt để kiểm tra lên đồng hồ nhé!",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        // Tránh vòng lặp mở đi mở lại cùng một mục khi người dùng
        // quay lại mà chưa cấp: chỉ tự mở khi mục trước đã xong.
        // Lần đầu vào walkMode, lastOpenedId == null nên mở ngay.
        if (next.id == lastOpenedId) {
            walkMode = false
            render()
            Toast.makeText(
                this,
                "Mục \"${next.title}\" chưa được cấp — bấm nút của mục đó khi sẵn sàng",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        lastOpenedId = next.id
        PermissionCenter.openSettingsFor(this, next.id)
    }

    private var lastOpenedId: PermissionCenter.ItemId? = null

    // -------------------------------------------------------------------- UI

    private fun render() {
        val items = PermissionCenter.checkAll(this)
        val required = items.filter { it.required }
        val done = required.count { it.ok }
        summaryText.text = "Đã sẵn sàng $done/${required.size} mục"
        grantAllButton.text = when {
            walkMode -> "Dừng dẫn cấp quyền"
            done == required.size -> "Đã đủ quyền — kiểm tra lại"
            else -> "Cấp tất cả quyền thường"
        }

        listContainer.removeAllViews()
        items.forEach { item -> listContainer.addView(buildRow(item)) }
    }

    private fun buildRow(item: PermissionCenter.ItemStatus): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor("#171719"))
                setStroke(dp(1), Color.parseColor("#29292E"))
            }
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }

        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(TextView(this).apply {
            text = item.title
            textSize = 16f
            setTextColor(Color.parseColor("#F7F7F8"))
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        titleRow.addView(TextView(this).apply {
            text = when (item.state) {
                PermissionCenter.State.GRANTED -> "Đã cấp"
                PermissionCenter.State.MISSING -> "Chưa cấp"
                PermissionCenter.State.NOT_INSTALLED -> "Chưa cài"
                PermissionCenter.State.NOT_APPLICABLE -> "Không cần"
            }
            textSize = 12f
            setTextColor(
                Color.parseColor(if (item.ok) "#BAFB66" else "#FFB454")
            )
        })
        card.addView(titleRow)

        card.addView(TextView(this).apply {
            text = item.why
            textSize = 13f
            setTextColor(Color.parseColor("#BDBDC6"))
            setPadding(0, dp(6), 0, dp(10))
        })

        if (!item.ok) {
            when (item.id) {
                PermissionCenter.ItemId.RESTRICTED_SETTINGS -> {
                    card.addView(Button(this).apply {
                        text = "1. Mở Thông tin ứng dụng"
                        setOnClickListener {
                            lastOpenedId = item.id
                            PermissionCenter.openRestrictedSettingsGuide(this@PermissionCenterActivity)
                        }
                    })
                    val visited = PermissionCenter.isRestrictedSettingsVisited(this)
                    if (visited) {
                        card.addView(Button(this).apply {
                            text = "Tôi đã bật Cài đặt bị hạn chế ✓"
                            setOnClickListener {
                                PermissionCenter.setRestrictedSettingsConfirmed(this@PermissionCenterActivity, true)
                                render()
                                Toast.makeText(
                                    this@PermissionCenterActivity,
                                    "Đã mở khóa Bước 2! Bây giờ hãy bấm mở Truy cập thông báo.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        })
                    } else {
                        card.addView(TextView(this).apply {
                            text = "💡 Sau khi mở Thông tin ứng dụng và bật \"Cho phép cài đặt bị hạn chế\", quay lại đây nút xác nhận sẽ hiện để mở khóa Bước 2."
                            textSize = 12f
                            setTextColor(Color.parseColor("#FFB454"))
                            setPadding(0, dp(6), 0, 0)
                        })
                    }
                }

                PermissionCenter.ItemId.NOTIFICATION_LISTENER -> {
                    val restrictedReady = PermissionCenter.isRestrictedSettingsReady(this)
                    if (!restrictedReady) {
                        card.addView(TextView(this).apply {
                            text = "🔒 Đang khóa: hãy hoàn thành mục \"1. Cho phép cài đặt bị hạn chế\" ở trên trước — nếu mở thẳng, nút gạt Truy cập thông báo sẽ bị khóa mờ!"
                            textSize = 12f
                            setTextColor(Color.parseColor("#FFB454"))
                            setPadding(0, 0, 0, dp(8))
                        })
                    }
                    card.addView(Button(this).apply {
                        text = if (restrictedReady) "2. Mở Truy cập thông báo" else "🔒 Làm Bước 1 (Cài đặt bị hạn chế) trước"
                        setOnClickListener {
                            lastOpenedId = item.id
                            PermissionCenter.openNotificationListenerWithGuard(this@PermissionCenterActivity)
                        }
                    })
                    card.addView(Button(this).apply {
                        text = "🛠️ Vẫn bị mờ nút? Xem cách gỡ"
                        setOnClickListener {
                            PermissionCenter.showStillGreyedOutTroubleshootingDialog(this@PermissionCenterActivity)
                        }
                    })
                }

                else -> {
                    card.addView(Button(this).apply {
                        text = when {
                            item.state == PermissionCenter.State.NOT_INSTALLED -> "Cài ngay"
                            item.isRuntime -> "Cấp ngay"
                            else -> "Mở cài đặt"
                        }
                        setOnClickListener {
                            lastOpenedId = item.id
                            if (item.isRuntime) {
                                runtimeLauncher.launch(
                                    PermissionCenter.missingRuntimePermissions(this@PermissionCenterActivity)
                                )
                            } else {
                                PermissionCenter.openSettingsFor(this@PermissionCenterActivity, item.id)
                            }
                        }
                    })
                }
            }
        }

        // ntfy còn một bước pin riêng sau bước thông báo.
        if (item.id == PermissionCenter.ItemId.NTFY_APP &&
            item.state != PermissionCenter.State.NOT_INSTALLED
        ) {
            card.addView(Button(this).apply {
                text = "Mở cài đặt pin của ntfy"
                setOnClickListener {
                    PermissionCenter.openNtfyBatterySettings(this@PermissionCenterActivity)
                }
            })
        }

        // Mi Fitness: cho phép người dùng đánh dấu đã bật chuyển tiếp ntfy để checklist đạt 100%.
        if (item.id == PermissionCenter.ItemId.MI_FITNESS &&
            item.state != PermissionCenter.State.NOT_INSTALLED
        ) {
            val confirmed = PermissionCenter.isMiFitnessConfirmed(this)
            card.addView(Button(this).apply {
                text = if (confirmed) "Đặt lại trạng thái Mi Fitness" else "Tôi đã bật ntfy trong Mi Fitness ✓"
                setOnClickListener {
                    PermissionCenter.setMiFitnessConfirmed(this@PermissionCenterActivity, !confirmed)
                    render()
                }
            })
        }

        return card
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
