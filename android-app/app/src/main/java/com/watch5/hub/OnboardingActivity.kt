package com.watch5.hub

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton

class OnboardingActivity : AppCompatActivity() {

    private lateinit var contentContainer: LinearLayout
    private lateinit var pageIndicator: LinearLayout
    private lateinit var btnPrev: MaterialButton
    private lateinit var btnNext: MaterialButton
    private lateinit var tvSkip: TextView
    private var currentPage = 0
    private val totalPages = 4

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#05070B"))
            setPadding(dp(24), dp(48), dp(24), dp(24))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(dp(24), bars.top + dp(20), dp(24), bars.bottom + dp(20))
            insets
        }

        // Page indicator
        pageIndicator = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(24))
        }
        root.addView(pageIndicator)

        // Content area (scrollable)
        val scrollView = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        scrollView.addView(contentContainer)
        root.addView(scrollView)

        // Navigation buttons
        val navBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(16), 0, 0)
        }
        
        btnPrev = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Quay lại"
            isAllCaps = false
            setTextColor(getColor(R.color.text_secondary))
            strokeColor = ContextCompat.getColorStateList(this@OnboardingActivity, R.color.border_bright)
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(8) }
            setOnClickListener { prevPage() }
        }
        navBar.addView(btnPrev)

        btnNext = MaterialButton(this).apply {
            text = "Tiếp theo"
            isAllCaps = false
            setTextColor(Color.parseColor("#161C0F"))
            backgroundTintList = ContextCompat.getColorStateList(this@OnboardingActivity, R.color.accent)
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
            setOnClickListener { nextPage() }
        }
        navBar.addView(btnNext)

        tvSkip = TextView(this).apply {
            text = "Bỏ qua"
            setTextColor(getColor(R.color.text_muted))
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener { finishOnboarding() }
        }
        navBar.addView(tvSkip)

        root.addView(navBar)

        setContentView(root)
        updatePage()
    }

    private fun updatePage() {
        // Update indicator
        pageIndicator.removeAllViews()
        for (i in 0 until totalPages) {
            val dot = View(this).apply {
                val width = if (i == currentPage) dp(24) else dp(8)
                layoutParams = LinearLayout.LayoutParams(width, dp(8)).apply {
                    marginStart = if (i > 0) dp(8) else 0
                }
                val bg = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(4).toFloat()
                    setColor(if (i == currentPage) getColor(R.color.accent) else getColor(R.color.border))
                }
                background = bg
            }
            pageIndicator.addView(dot)
        }

        // Update buttons
        btnPrev.visibility = if (currentPage == 0) View.INVISIBLE else View.VISIBLE
        btnNext.text = if (currentPage == totalPages - 1) "Bắt đầu sử dụng" else "Tiếp theo"

        // Update content
        contentContainer.removeAllViews()
        when (currentPage) {
            0 -> renderWelcomePage()
            1 -> renderSetupPage()
            2 -> renderFeaturesPage()
            3 -> renderQuickStartPage()
        }
    }

    private fun renderWelcomePage() {
        contentContainer.addView(makeTitle("Chào mừng đến với Redmi Watch Hub!"))
        contentContainer.addView(makeSubtitle("Hướng dẫn nhanh để bạn bắt đầu trong 2 phút"))

        val steps = listOf(
            "📱 Cài đặt app trên điện thoại Android",
            "⌚ Kết nối Redmi Watch qua Mi Fitness",
            "🔔 Cài app ntfy để nhận thông báo",
            "🎮 Bắt đầu sử dụng 15 chế độ & Game Hình Nền trên đồng hồ"
        )
        
        steps.forEachIndexed { index, step ->
            contentContainer.addView(makeStepItem(index + 1, step))
        }

        contentContainer.addView(makeInfoBox(
            "Yêu cầu hệ thống:",
            "• Android 8.0 trở lên\n• Redmi Watch 3 Active / 5 Active / 5 Lite / 6 Active\n• Ứng dụng Mi Fitness đã cài đặt"
        ))
    }

    private fun renderSetupPage() {
        contentContainer.addView(makeTitle("Thiết lập lần đầu"))

        val setupSteps = listOf(
            SetupStep(
                "1. Mở Cài đặt bị hạn chế → Truy cập thông báo",
                "Android 13+ (đặc biệt HyperOS/MIUI) BẮT BUỘC làm theo đúng thứ tự 2 bước:\n" +
                "• Bước 1: Mở Thông tin ứng dụng Redmi Watch Hub → chạm dấu ⋮ góc trên phải (hoặc kéo xuống cuối) → chọn \"Cho phép cài đặt bị hạn chế\"\n" +
                "• Bước 2: Sau đó mới mở \"Truy cập thông báo\" → bật Redmi Watch Hub\n\n" +
                "Đây KHÔNG phải quyền Trợ năng (Accessibility) nên hoàn toàn an toàn cho app ngân hàng."
            ),
            SetupStep(
                "2. Cài đặt Pin nền",
                "Vào Cài đặt → Pin → Không hạn chế\n\n" +
                "Để app chạy nền ổn định khi khóa màn hình."
            ),
            SetupStep(
                "3. Cấu hình ntfy",
                "1. Cài app \"ntfy\" từ Google Play\n" +
                "2. Tạo topic mới (VD: watch5-tenban-123)\n" +
                "3. Vào app → Cài đặt → Dán topic vào ô \"ntfy Topic\"\n" +
                "4. Bấm \"Test thông báo\" để kiểm tra"
            ),
            SetupStep(
                "4. Kết nối đồng hồ",
                "1. Mở Mi Fitness → Đảm bảo đồng hồ đã ghép nối\n" +
                "2. Mở Redmi Watch Hub → Tab \"Đồng hồ\"\n" +
                "3. Bấm \"Bật\" để bắt đầu kết nối\n" +
                "4. Mở màn hình Nhạc trên đồng hồ để test"
            )
        )

        setupSteps.forEach { step ->
            contentContainer.addView(makeSetupStepCard(step.title, step.description))
        }
    }

    private fun renderFeaturesPage() {
        contentContainer.addView(makeTitle("Tính năng chính"))

        val features = listOf(
            Feature("🎵 Nhạc điện thoại", "Điều khiển Spotify, YouTube Music, Zing MP3. Hiển thị tên bài + ca sĩ."),
            Feature("🧭 Chỉ đường Maps", "Nhập địa điểm → nhận thông báo rẽ đường tiếng Việt qua ntfy."),
            Feature("🤖 AI Gemini", "Hỏi nhanh AI 2 nút, nhận câu trả lời chữ to qua ntfy."),
            Feature("💻 Điều khiển PC", "Xem CPU/RAM, điều khiển Slide, chạy 12 Macro Windows."),
            Feature("🐉 Game Hình Nền 3 Nút", "Nuôi Rồng & Né Thiên Thạch điều khiển bằng Media Controller ngay trên hình nền đồng hồ."),
            Feature("🎮 Mini-game", "RPG, Flashcard, Tính nhẩm, Pomodoro — chơi trên cổ tay."),
            Feature("🎨 Tạo mặt đồng hồ", "Tạo VietQR, QR Wi-Fi, ảnh cá nhân → file .bin offline.")
        )

        features.forEach { feature ->
            contentContainer.addView(makeFeatureCard(feature.title, feature.description))
        }
    }

    private fun renderQuickStartPage() {
        contentContainer.addView(makeTitle("Bắt đầu ngay!"))

        contentContainer.addView(makeSubtitle("3 bước để sử dụng:"))

        val quickSteps = listOf(
            "1️⃣  Bật kết nối đồng hồ\n\n" +
            "   → Tab \"Đồng hồ\" → Bấm \"Bật\"\n" +
            "   → Mở màn hình Nhạc trên Redmi Watch",

            "2️⃣  Thử chế độ Nhạc\n\n" +
            "   → Mở Spotify/YouTube Music trên điện thoại\n" +
            "   → Bấm ⏮/⏯/⏭ trên đồng hồ để điều khiển\n" +
            "   → Tên bài sẽ hiển thị trên app",

            "3️⃣  Nhận thông báo ntfy\n\n" +
            "   → Cài app ntfy từ Google Play\n" +
            "   → Tạo topic và dán vào Cài đặt\n" +
            "   → Bấm \"Test\" để kiểm tra"
        )

        quickSteps.forEach { step ->
            contentContainer.addView(makeQuickStepCard(step))
        }

        contentContainer.addView(makeInfoBox(
            "Cần giúp đỡ?",
            "• Xem video hướng dẫn trên GitHub\n" +
            "• Bấm \"Hướng dẫn\" trong app để xem lại\n" +
            "• Báo lỗi trên GitHub Issues"
        ))
    }

    private fun makeTitle(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(getColor(R.color.text_primary))
        textSize = 24f
        setTypeface(null, Typeface.BOLD)
        gravity = Gravity.CENTER
        setPadding(0, 0, 0, dp(16))
    }

    private fun makeSubtitle(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(getColor(R.color.text_secondary))
        textSize = 16f
        gravity = Gravity.CENTER
        setPadding(0, 0, 0, dp(24))
    }

    private fun makeStepItem(number: Int, text: String) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(12), 0, dp(12))

        addView(TextView(context).apply {
            this.text = number.toString()
            setTextColor(getColor(R.color.accent_bright))
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(getColor(R.color.accent_soft))
            }
        })

        addView(TextView(context).apply {
            this.text = text
            setTextColor(getColor(R.color.text_primary))
            textSize = 15f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(16)
            }
        })
    }

    private fun makeSetupStepCard(title: String, description: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(R.drawable.bg_card)
        setPadding(dp(16), dp(16), dp(16), dp(16))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) }

        addView(TextView(context).apply {
            text = title
            setTextColor(getColor(R.color.accent_bright))
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(8))
        })

        addView(TextView(context).apply {
            text = description
            setTextColor(getColor(R.color.text_secondary))
            textSize = 14f
            setLineSpacing(dp(4).toFloat(), 1f)
        })
    }

    private fun makeFeatureCard(title: String, description: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(R.drawable.bg_card)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) }

        addView(TextView(context).apply {
            text = title
            setTextColor(getColor(R.color.text_primary))
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(4))
        })

        addView(TextView(context).apply {
            text = description
            setTextColor(getColor(R.color.text_muted))
            textSize = 13f
        })
    }

    private fun makeQuickStepCard(text: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(R.drawable.bg_well)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) }

        addView(TextView(context).apply {
            this.text = text
            setTextColor(getColor(R.color.text_primary))
            textSize = 14f
            setLineSpacing(dp(4).toFloat(), 1f)
        })
    }

    private fun makeInfoBox(title: String, content: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(R.drawable.bg_card_active)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(16) }

        addView(TextView(context).apply {
            text = title
            setTextColor(getColor(R.color.accent_bright))
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(6))
        })

        addView(TextView(context).apply {
            text = content
            setTextColor(getColor(R.color.text_secondary))
            textSize = 13f
            setLineSpacing(dp(3).toFloat(), 1f)
        })
    }

    private fun prevPage() {
        if (currentPage > 0) {
            currentPage--
            updatePage()
        }
    }

    private fun nextPage() {
        if (currentPage < totalPages - 1) {
            currentPage++
            updatePage()
        } else {
            finishOnboarding()
        }
    }

    private fun finishOnboarding() {
        getSharedPreferences("watch5_hub_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("onboarding_done", true)
            .apply()
        
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private data class SetupStep(val title: String, val description: String)
    private data class Feature(val title: String, val description: String)
}