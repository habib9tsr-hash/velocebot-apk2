package com.veloce.fbpilot

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var browserContainer: ViewGroup
    private lateinit var sheetContainer: LinearLayout
    private lateinit var logContainer: LinearLayout
    private lateinit var recyclerSheet: RecyclerView
    private lateinit var recyclerLog: RecyclerView
    private lateinit var txtSheetHeader: TextView
    private lateinit var txtLogHeader: TextView
    private lateinit var txtAutoStatus: TextView
    private lateinit var txtTelegramOwner: TextView
    private lateinit var edtSheetUrl: EditText
    private lateinit var btnDesktop: Button
    private lateinit var btnStartAuto: Button
    private lateinit var btnSheetStartAuto: Button
    private lateinit var btn2faCode: Button
    private lateinit var chkEnable2Fa: CheckBox
    private lateinit var chkEnablePage: CheckBox
    private lateinit var btnCreatePage: Button
    private lateinit var btnPageNames: Button

    private val batchNumInputs = ArrayList<EditText>()
    private val batchOtpInputs = ArrayList<EditText>()

    private var desktopMode = false
    private val prefsName = "velocebot_prefs"
    private val handler = Handler(Looper.getMainLooper())
    private var autoRunning = false
    private var pageAutoCreating = false
    private var isTypingBusy = false
    private var enable2Fa = true
    private var enablePage = false
    private var otpTypedForRow = false
    private var signupOtpVerified = false
    private var active2FaSecret = ""
    private var twoFaSubmittedAtMs = 0L
    private var twoFaDoneForSession = false
    private var pageDoneForSession = false
    private var lastPageNavMs = 0L
    private var activeBoundNumber = ""
    private var phoneSubmittedAtMs = 0L
    private var activeMirrorUrl = "https://m.facebook.com/reg/"
    private var lastSheetPollMs = 0L
    private var last2FaNavMs = 0L

    private val mobileUa = "Mozilla/5.0 (Linux; Android 13; SM-G991B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    private val desktopUa = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    private val firstNames = listOf("Ayesha", "Nusrat", "Farhana", "Sadia", "Mehjabin", "Sabina", "Tanvir", "Rafiul")
    private val surnames = listOf("Chowdhury", "Jahan", "Rahman", "Akter", "Karim", "Islam", "Ahmed", "Hossain")
    private val pagePrefixes = listOf("Urban Pulse", "Daily Lifestyle Hub", "Trend Craft Studio", "Metro Spark", "Nova Visuals", "Echo Vibes")

    private var activeFirstName = firstNames.first()
    private var activeSurname = surnames.first()
    private var activeAge = "26"
    private var activePageName = "Urban Pulse Hub"

    // High-speed 350ms engine loop
    private val autoLoopRunnable = object : Runnable {
        override fun run() {
            if (!autoRunning) return
            stepAutoCollect()
            handler.postDelayed(this, 350)
        }
    }

    private val pageLoopRunnable = object : Runnable {
        override fun run() {
            if (!pageAutoCreating) return
            stepCreatePage()
            handler.postDelayed(this, 800)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        webView = findViewById(R.id.webView)
        browserContainer = findViewById(R.id.browserContainer)
        sheetContainer = findViewById(R.id.sheetContainer)
        logContainer = findViewById(R.id.logContainer)
        recyclerSheet = findViewById(R.id.recyclerSheet)
        recyclerLog = findViewById(R.id.recyclerLog)
        txtSheetHeader = findViewById(R.id.txtSheetHeader)
        txtLogHeader = findViewById(R.id.txtLogHeader)
        txtAutoStatus = findViewById(R.id.txtAutoStatus)
        txtTelegramOwner = findViewById(R.id.txtTelegramOwner)
        edtSheetUrl = findViewById(R.id.edtSheetUrl)
        btnDesktop = findViewById(R.id.btnDesktop)
        btnStartAuto = findViewById(R.id.btnStartAuto)
        btnSheetStartAuto = findViewById(R.id.btnSheetStartAuto)
        btn2faCode = findViewById(R.id.btn2faCode)

        // Reserve bottom space so floating control bar never hides Facebook Next/Continue buttons
        val lp = webView.layoutParams
        if (lp is FrameLayout.LayoutParams) {
            lp.bottomMargin = (58 * resources.displayMetrics.density).toInt()
            webView.layoutParams = lp
        }

        recyclerSheet.layoutManager = LinearLayoutManager(this)
        recyclerLog.layoutManager = LinearLayoutManager(this)

        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        edtSheetUrl.setText(prefs.getString("sheet_url", "") ?: "")
        active2FaSecret = prefs.getString("active_2fa_secret", "") ?: ""
        enable2Fa = prefs.getBoolean("enable_2fa", true)
        enablePage = prefs.getBoolean("enable_page", false)
        val tg = prefs.getString("telegram_id", "@torikul0007") ?: "@torikul0007"
        txtTelegramOwner.text = "TG: $tg"

        setupBrandAndDynamicUi()
        update2FaButtonDisplay()

        setupWebView()
        setupControls()
        refreshSheetList()
        syncBatchInputsFromSheet()
        webView.loadUrl(activeMirrorUrl)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun createBlackVenomBadgeBitmap(): Bitmap {
        val size = 128
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0B0F19")
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(RectF(4f, 4f, size - 4f, size - 4f), 28f, 28f, bgPaint)

        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#10B981")
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        canvas.drawRoundRect(RectF(6f, 6f, size - 6f, size - 6f), 26f, 26f, rimPaint)

        val shield = Path().apply {
            moveTo(64f, 18f)
            lineTo(106f, 34f)
            lineTo(98f, 82f)
            lineTo(64f, 110f)
            lineTo(30f, 82f)
            lineTo(22f, 34f)
            close()
        }
        val shieldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#112233")
            style = Paint.Style.FILL
        }
        canvas.drawPath(shield, shieldPaint)
        canvas.drawPath(shield, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#38BDF8")
            style = Paint.Style.STROKE
            strokeWidth = 4f
        })

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#10B981")
            textSize = 46f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        canvas.drawText("BV", 64f, 80f, textPaint)
        return bmp
    }

    private fun setupBrandAndDynamicUi() {
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)

        // 1) Update header title to "BlackVenom FB Creator" + add cobra-shield BV logo badge
        val stripRow = txtTelegramOwner.parent as? LinearLayout
        if (stripRow != null && stripRow.childCount > 0) {
            val brandTv = stripRow.getChildAt(0) as? TextView
            if (brandTv != null) {
                brandTv.text = "BlackVenom FB Creator"
                brandTv.textSize = 12.5f
            }
            val logoView = ImageView(this).apply {
                setImageBitmap(createBlackVenomBadgeBitmap())
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply {
                    marginEnd = dp(6)
                }
            }
            stripRow.addView(logoView, 0)
        }

        // 2) Add "Names", "+ Page", "[ ] Page" & "[x] 2FA" controls neatly under txtAutoStatus
        btnPageNames = Button(this).apply {
            text = "Names"
            textSize = 10f
            isAllCaps = false
            setTextColor(Color.parseColor("#E0F2FE"))
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#162338"))
            setPadding(dp(7), 0, dp(7), 0)
            minHeight = 0
            minimumHeight = 0
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(26)
            ).apply { marginEnd = dp(4) }
            setOnClickListener { showPageNamesDialog() }
        }

        btnCreatePage = Button(this).apply {
            text = "+ Page"
            textSize = 10f
            isAllCaps = false
            setTextColor(Color.parseColor("#38BDF8"))
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#0F2438"))
            setPadding(dp(7), 0, dp(7), 0)
            minHeight = 0
            minimumHeight = 0
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(26)
            ).apply { marginEnd = dp(4) }
            setOnClickListener { toggleCreatePageOnCurrentId() }
        }

        chkEnablePage = CheckBox(this).apply {
            text = "Page"
            textSize = 10.5f
            setTextColor(Color.parseColor("#38BDF8"))
            buttonTintList = ColorStateList.valueOf(Color.parseColor("#38BDF8"))
            isChecked = enablePage
            setPadding(dp(2), 0, dp(4), 0)
            setOnCheckedChangeListener { _, isChecked ->
                enablePage = isChecked
                prefs.edit().putBoolean("enable_page", isChecked).apply()
                Toast.makeText(
                    this@MainActivity,
                    if (isChecked) "Auto Page ON (Digital creator)" else "Auto Page OFF",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        chkEnable2Fa = CheckBox(this).apply {
            text = "2FA"
            textSize = 10.5f
            setTextColor(Color.parseColor("#10B981"))
            buttonTintList = ColorStateList.valueOf(Color.parseColor("#10B981"))
            isChecked = enable2Fa
            setPadding(dp(2), 0, dp(2), 0)
            setOnCheckedChangeListener { _, isChecked ->
                enable2Fa = isChecked
                prefs.edit().putBoolean("enable_2fa", isChecked).apply()
                txtAutoStatus.text = if (isChecked) {
                    "2FA Checked ON (Signup + 2FA Auto)"
                } else {
                    "2FA Unchecked OFF (Skip 2FA · Signup + OTP Only)"
                }
                Toast.makeText(
                    this@MainActivity,
                    if (isChecked) "2FA Auto ON" else "2FA OFF (Skip 2FA)",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        val headerBox = txtAutoStatus.parent as? LinearLayout
        if (headerBox != null) {
            val idx = headerBox.indexOfChild(txtAutoStatus)
            if (idx >= 0) {
                headerBox.removeView(txtAutoStatus)
                val statusWrap = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(4) }
                }
                txtAutoStatus.layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                txtAutoStatus.text = if (enable2Fa) "Ready · BlackVenom + 2FA ON" else "Ready · BlackVenom (2FA OFF)"
                val togglesRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(3) }
                }
                val spacer = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
                }
                togglesRow.addView(btnPageNames)
                togglesRow.addView(btnCreatePage)
                togglesRow.addView(spacer)
                togglesRow.addView(chkEnablePage)
                togglesRow.addView(chkEnable2Fa)
                statusWrap.addView(txtAutoStatus)
                statusWrap.addView(togglesRow)
                headerBox.addView(statusWrap, idx)
            }
        }

        // 2b) Add Sheet Format Vault Controls (A: UID | B: Password | C: Cookies | D: 2FA) in Vault tab
        val sheetVaultBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#12131D"))
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }
        sheetVaultBar.addView(TextView(this).apply {
            text = "Success Sheet: Col A = UID · Col B = Pass · Col C = Cookies · Col D = 2FA"
            setTextColor(Color.parseColor("#10B981"))
            textSize = 11f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, 0, 0, dp(4))
        })
        val vaultBtnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val btnCopySheetTsv = Button(this).apply {
            text = "Copy Sheet (A-D)"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.parseColor("#04150F"))
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#10B981"))
            layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(6) }
            setOnClickListener {
                val arr = JSONArray(prefs.getString("saved_accounts", "[]") ?: "[]")
                if (arr.length() == 0) {
                    Toast.makeText(this@MainActivity, "No successful accounts saved yet", Toast.LENGTH_SHORT).show()
                } else {
                    val sb = StringBuilder()
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        if (i > 0) sb.append("\n")
                        sb.append(obj.optString("uid")).append("\t")
                          .append(obj.optString("password")).append("\t")
                          .append(obj.optString("cookies")).append("\t")
                          .append(obj.optString("twoFaSecret", ""))
                    }
                    copyText("Sheet A-D", sb.toString())
                    Toast.makeText(this@MainActivity, "Copied ${arr.length()} rows (A:UID B:Pass C:Cookies D:2FA)", Toast.LENGTH_SHORT).show()
                }
            }
        }
        val btnCopySheetCsv = Button(this).apply {
            text = "Copy CSV (A-D)"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.WHITE)
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#4F46E5"))
            layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f)
            setOnClickListener {
                val arr = JSONArray(prefs.getString("saved_accounts", "[]") ?: "[]")
                if (arr.length() == 0) {
                    Toast.makeText(this@MainActivity, "No successful accounts saved yet", Toast.LENGTH_SHORT).show()
                } else {
                    fun csvCell(s: String): String {
                        val esc = s.replace("\"", "\"\"")
                        return if (s.contains(",") || s.contains("\"") || s.contains("\n")) "\"$esc\"" else s
                    }
                    val sb = StringBuilder("UID,Password,Cookies,2FA\n")
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        sb.append(csvCell(obj.optString("uid"))).append(",")
                          .append(csvCell(obj.optString("password"))).append(",")
                          .append(csvCell(obj.optString("cookies"))).append(",")
                          .append(csvCell(obj.optString("twoFaSecret", ""))).append("\n")
                    }
                    copyText("CSV Sheet", sb.toString())
                    Toast.makeText(this@MainActivity, "Copied CSV Sheet (${arr.length()} IDs)", Toast.LENGTH_SHORT).show()
                }
            }
        }
        vaultBtnRow.addView(btnCopySheetTsv)
        vaultBtnRow.addView(btnCopySheetCsv)
        sheetVaultBar.addView(vaultBtnRow)
        val recLogIdx = logContainer.indexOfChild(recyclerLog)
        if (recLogIdx >= 0) {
            logContainer.addView(sheetVaultBar, recLogIdx)
        } else {
            logContainer.addView(sheetVaultBar)
        }

        // 3) Add Quick 4-Slot Batch Panel (4 Numbers + 4 OTPs) into Number Sheet tab
        val batchCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#12131D"))
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        batchCard.addView(TextView(this).apply {
            text = "4-Slot Quick Batch (1 → 2 → 3 → 4 Auto)"
            setTextColor(Color.parseColor("#F59E0B"))
            textSize = 12f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, 0, 0, dp(4))
        })

        batchNumInputs.clear()
        batchOtpInputs.clear()
        for (slot in 1..4) {
            val rowLine = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(4) }
            }
            val lbl = TextView(this).apply {
                text = "#$slot"
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 11f
                layoutParams = LinearLayout.LayoutParams(dp(22), LinearLayout.LayoutParams.WRAP_CONTENT)
            }
            val edtNum = EditText(this).apply {
                hint = "Number $slot"
                setHintTextColor(Color.parseColor("#64748B"))
                setTextColor(Color.parseColor("#F8FAFC"))
                setBackgroundColor(Color.parseColor("#09090F"))
                textSize = 11.5f
                isSingleLine = true
                inputType = InputType.TYPE_CLASS_TEXT
                setPadding(dp(8), dp(5), dp(8), dp(5))
                layoutParams = LinearLayout.LayoutParams(0, dp(32), 1.35f).apply { marginEnd = dp(5) }
            }
            val edtOtp = EditText(this).apply {
                hint = "OTP $slot"
                setHintTextColor(Color.parseColor("#64748B"))
                setTextColor(Color.parseColor("#10B981"))
                setBackgroundColor(Color.parseColor("#09090F"))
                textSize = 11.5f
                isSingleLine = true
                inputType = InputType.TYPE_CLASS_NUMBER
                setPadding(dp(8), dp(5), dp(8), dp(5))
                layoutParams = LinearLayout.LayoutParams(0, dp(32), 0.85f)
            }
            batchNumInputs.add(edtNum)
            batchOtpInputs.add(edtOtp)
            rowLine.addView(lbl)
            rowLine.addView(edtNum)
            rowLine.addView(edtOtp)
            batchCard.addView(rowLine)
        }

        val batchBtnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
        }
        val btnSaveBatch = Button(this).apply {
            text = "Save 4 Slots"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.parseColor("#04150F"))
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#10B981"))
            layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(6) }
            setOnClickListener {
                val count = applyBatch4ToSheet(startImmediately = false)
                Toast.makeText(this@MainActivity, "Saved $count slots to queue", Toast.LENGTH_SHORT).show()
            }
        }
        val btnRunBatch = Button(this).apply {
            text = "Start 4 Auto"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.parseColor("#09090F"))
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#F59E0B"))
            layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f)
            setOnClickListener {
                val count = applyBatch4ToSheet(startImmediately = true)
                if (count == 0) {
                    Toast.makeText(this@MainActivity, "Enter at least 1 Number in Slot 1", Toast.LENGTH_SHORT).show()
                }
            }
        }
        batchBtnRow.addView(btnSaveBatch)
        batchBtnRow.addView(btnRunBatch)
        batchCard.addView(batchBtnRow)

        val recyclerIdx = sheetContainer.indexOfChild(recyclerSheet)
        if (recyclerIdx >= 0) {
            sheetContainer.addView(batchCard, recyclerIdx)
        } else {
            sheetContainer.addView(batchCard)
        }
    }

    private fun applyBatch4ToSheet(startImmediately: Boolean): Int {
        val oldArr = loadSheetArray()
        val oldStatusMap = HashMap<String, JSONObject>()
        for (i in 0 until oldArr.length()) {
            val obj = oldArr.getJSONObject(i)
            val key = obj.optString("number").trim()
            if (key.isNotEmpty()) oldStatusMap[key] = obj
        }

        val enteredPairs = mutableListOf<Pair<String, String>>()
        for (i in 0 until 4) {
            val num = batchNumInputs.getOrNull(i)?.text?.toString()?.trim() ?: ""
            val otp = cleanOtpCode(batchOtpInputs.getOrNull(i)?.text?.toString()?.trim() ?: "")
            if (num.isNotEmpty()) {
                enteredPairs.add(Pair(num, otp))
            }
        }
        if (enteredPairs.isEmpty()) return 0

        val nextArr = JSONArray()
        val enteredNumbers = HashSet<String>()
        for ((num, otp) in enteredPairs) {
            enteredNumbers.add(num)
            val prev = oldStatusMap[num]
            val prevStatus = prev?.optString("status", "pending") ?: "pending"
            nextArr.put(JSONObject().apply {
                put("number", num)
                put("otp", if (otp.isNotEmpty()) otp else (prev?.optString("otp", "") ?: ""))
                put("status", if (prevStatus == "done") "done" else "pending")
                put("uid", prev?.optString("uid", "") ?: "")
                put("twoFaSecret", prev?.optString("twoFaSecret", "") ?: "")
            })
        }
        // Keep any additional sheet rows beyond the 4 slots
        for (i in 0 until oldArr.length()) {
            val obj = oldArr.getJSONObject(i)
            val num = obj.optString("number").trim()
            if (num.isNotEmpty() && !enteredNumbers.contains(num)) {
                nextArr.put(obj)
            }
        }
        saveSheetArray(nextArr)

        if (startImmediately) {
            switchTab("browser")
            if (!autoRunning) startAutoCollect()
        }
        return enteredPairs.size
    }

    private fun syncBatchInputsFromSheet() {
        val arr = loadSheetArray()
        for (i in 0 until 4) {
            val edtN = batchNumInputs.getOrNull(i) ?: continue
            val edtO = batchOtpInputs.getOrNull(i) ?: continue
            if (i < arr.length()) {
                val obj = arr.getJSONObject(i)
                edtN.setText(obj.optString("number", ""))
                edtO.setText(obj.optString("otp", ""))
            }
        }
    }

    private fun cleanOtpCode(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val digitsMatch = Regex("\\b(\\d{4,8})\\b").find(trimmed)?.groupValues?.get(1)
        if (!digitsMatch.isNullOrEmpty()) return digitsMatch
        val onlyDigits = trimmed.filter { it.isDigit() }
        return if (onlyDigits.length in 4..8) onlyDigits else trimmed
    }

    override fun onDestroy() {
        stopAutoCollect()
        stopCreatePage()
        super.onDestroy()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(webView, true)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            userAgentString = mobileUa
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        }
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = WebViewClient()
    }

    private fun update2FaButtonDisplay() {
        if (active2FaSecret.isNotEmpty()) {
            val code = computeTotp(active2FaSecret)
            if (code.length == 6) {
                btn2faCode.text = "2FA: $code"
                return
            }
        }
        btn2faCode.text = "2FA Code"
    }

    private fun extractBase32FromText(raw: String): String {
        val cleanedUpper = raw.uppercase()
        // Reject short numeric SMS OTPs (e.g. 49805); only match real 16-32 char Base32 TOTP keys with letters
        val match = Regex("\\b([A-Z2-7]{4}(?:[\\s-]+[A-Z2-7]{4}){3,7}|[A-Z2-7]{16,32})\\b")
            .findAll(cleanedUpper)
            .map { it.value.replace(Regex("[\\s-]+"), "") }
            .firstOrNull { candidate ->
                candidate.length >= 16 &&
                    candidate.any { it in 'A'..'Z' } &&
                    (candidate.any { it in '2'..'7' } || candidate.length in 16..32)
            }
        return match ?: ""
    }

    private fun readClipboardText(): String {
        return try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip
            if (clip != null && clip.itemCount > 0) {
                clip.getItemAt(0).coerceToText(this)?.toString() ?: ""
            } else ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun saveActive2FaSecret(secret: String) {
        val clean = extractBase32FromText(secret)
        if (clean.length < 16) return
        active2FaSecret = clean
        getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .edit().putString("active_2fa_secret", clean).apply()
        update2FaButtonDisplay()
    }

    private fun clearActive2FaSecret() {
        active2FaSecret = ""
        twoFaSubmittedAtMs = 0L
        twoFaDoneForSession = false
        getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().remove("active_2fa_secret").apply()
        update2FaButtonDisplay()
    }

    private fun fillCodeIntoPage(code: String, andSubmit: Boolean = false) {
        val esc = code.replace("'", "")
        val autoSubmitJs = if (andSubmit) "true" else "false"
        val js = """
            (function() {
              var inputs = Array.from(document.querySelectorAll('input')).filter(function(el) {
                return el.offsetParent !== null && el.type !== 'hidden';
              });
              var box = inputs.find(function(el) {
                var m = ((el.name || '') + ' ' + (el.placeholder || '') + ' ' + (el.getAttribute('aria-label') || '')).toLowerCase();
                return m.indexOf('code') >= 0 || el.type === 'text' || el.type === 'tel' || el.type === 'number';
              });
              if (!box) return 'NO_BOX';
              box.focus();
              if (box._valueTracker) { box._valueTracker.setValue(''); }
              var setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
              setter.call(box, '$esc');
              box.dispatchEvent(new Event('input', { bubbles: true }));
              box.dispatchEvent(new Event('change', { bubbles: true }));
              if ($autoSubmitJs) {
                setTimeout(function() {
                  var btns = Array.from(document.querySelectorAll('button, [role="button"], input[type="submit"], [data-bloks-name]'));
                  for (var i = 0; i < btns.length; i++) {
                    var b = btns[i];
                    if (b.offsetParent === null) continue;
                    var t = (b.innerText || b.value || b.getAttribute('aria-label') || '').trim().toLowerCase();
                    if (t === 'next' || t === 'continue' || t === 'confirm' || t === 'submit') {
                      b.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true }));
                      b.dispatchEvent(new MouseEvent('mouseup', { bubbles: true, cancelable: true }));
                      b.click();
                      break;
                    }
                  }
                }, 180);
              }
              return 'FILLED';
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    private fun showManual2FaGeneratorDialog() {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#12131D"))
            setPadding(dp(16), dp(14), dp(16), dp(10))
        }
        val subtitle = TextView(this).apply {
            text = "Paste 2FA Secret Key to generate live 6-digit TOTP code offline"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 11.5f
        }
        val edtKey = EditText(this).apply {
            hint = "2FA Secret Key (e.g. T7D3 GPDJ QIFJ UC6S)"
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.parseColor("#F8FAFC"))
            setBackgroundColor(Color.parseColor("#09090F"))
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setText(active2FaSecret)
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        val txtLiveCode = TextView(this).apply {
            text = "------"
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#10B981"))
            setBackgroundColor(Color.parseColor("#09090F"))
            setPadding(dp(10), dp(12), dp(10), dp(8))
            textSize = 26f
            typeface = android.graphics.Typeface.MONOSPACE
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        val txtCountdown = TextView(this).apply {
            text = "Enter 16+ char Base32 secret key"
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 11.5f
            setPadding(0, dp(4), 0, dp(4))
        }
        val progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 30
            progress = 30
            progressTintList = ColorStateList.valueOf(Color.parseColor("#10B981"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(6)
            ).apply { bottomMargin = dp(8) }
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val btnPasteKey = Button(this).apply {
            text = "Paste Key"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.WHITE)
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#1C1E2E"))
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(5) }
        }
        val btnCopyOnly = Button(this).apply {
            text = "Copy Code"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.WHITE)
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#6366F1"))
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(5) }
        }
        val btnFillFb = Button(this).apply {
            text = "Fill & Next"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.parseColor("#04150F"))
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#10B981"))
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f)
        }
        btnRow.addView(btnPasteKey)
        btnRow.addView(btnCopyOnly)
        btnRow.addView(btnFillFb)

        wrap.addView(subtitle)
        wrap.addView(edtKey)
        wrap.addView(txtLiveCode)
        wrap.addView(txtCountdown)
        wrap.addView(progressBar)
        wrap.addView(btnRow)

        fun updateLiveDisplay() {
            val clean = extractBase32FromText(edtKey.text.toString().trim())
            if (clean.length >= 16) {
                val code = computeTotp(clean)
                val secLeft = 30 - ((System.currentTimeMillis() / 1000L) % 30L).toInt()
                txtLiveCode.text = if (code.length == 6) code.substring(0, 3) + " " + code.substring(3) else code
                txtCountdown.text = "Expires in ${secLeft}s · Auto-updating"
                txtCountdown.setTextColor(Color.parseColor(if (secLeft <= 5) "#F59E0B" else "#10B981"))
                progressBar.progress = secLeft
            } else {
                txtLiveCode.text = "------"
                txtCountdown.text = "Paste 16+ char 2FA Base32 key (not SMS OTP)"
                txtCountdown.setTextColor(Color.parseColor("#94A3B8"))
                progressBar.progress = 0
            }
        }

        val tickHandler = Handler(Looper.getMainLooper())
        var dialogActive = true
        val tickRunnable = object : Runnable {
            override fun run() {
                if (!dialogActive) return
                updateLiveDisplay()
                tickHandler.postDelayed(this, 1000)
            }
        }

        edtKey.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { updateLiveDisplay() }
        })

        val dialog = AlertDialog.Builder(this)
            .setTitle("BlackVenom 2FA Generator")
            .setView(wrap)
            .setNegativeButton("Close", null)
            .create()

        dialog.setOnDismissListener {
            dialogActive = false
            tickHandler.removeCallbacks(tickRunnable)
        }

        btnPasteKey.setOnClickListener {
            val clip = readClipboardText()
            val extracted = extractBase32FromText(clip)
            if (extracted.isNotEmpty()) {
                edtKey.setText(extracted)
                saveActive2FaSecret(extracted)
            } else {
                edtKey.setText(clip.trim())
            }
            updateLiveDisplay()
        }

        btnCopyOnly.setOnClickListener {
            val clean = extractBase32FromText(edtKey.text.toString().trim())
            if (clean.length < 16) {
                Toast.makeText(this, "Enter valid 16+ char 2FA key first", Toast.LENGTH_SHORT).show()
            } else {
                saveActive2FaSecret(clean)
                val code = computeTotp(clean)
                copyText("2FA Code", code)
                txtAutoStatus.text = "2FA Code $code copied!"
                Toast.makeText(this, "2FA Code: $code copied!", Toast.LENGTH_SHORT).show()
            }
        }

        btnFillFb.setOnClickListener {
            val clean = extractBase32FromText(edtKey.text.toString().trim())
            if (clean.length < 16) {
                Toast.makeText(this, "Enter valid 16+ char 2FA key (not SMS OTP)", Toast.LENGTH_SHORT).show()
            } else {
                saveActive2FaSecret(clean)
                val code = computeTotp(clean)
                copyText("2FA Code", code)
                fillCodeIntoPage(code, andSubmit = true)
                twoFaSubmittedAtMs = System.currentTimeMillis()
                txtAutoStatus.text = "2FA Code $code generated & filled"
                Toast.makeText(this, "2FA Code: $code filled & Next!", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
        }

        updateLiveDisplay()
        dialog.show()
        tickHandler.postDelayed(tickRunnable, 1000)
    }

    private fun setupControls() {
        txtTelegramOwner.setOnClickListener { showTelegramDialog() }

        btnDesktop.setOnClickListener {
            desktopMode = !desktopMode
            webView.settings.userAgentString = if (desktopMode) desktopUa else mobileUa
            btnDesktop.text = if (desktopMode) "Desktop UA" else "Mobile UA"
            webView.reload()
        }

        findViewById<Button>(R.id.btnHome).setOnClickListener {
            webView.loadUrl("https://m.facebook.com/")
        }

        findViewById<Button>(R.id.btn2faAuto).setOnClickListener {
            last2FaNavMs = System.currentTimeMillis()
            webView.loadUrl("https://accountscenter.facebook.com/password_and_security/two_factor")
            Toast.makeText(this, "2FA Auto Started", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnUid).setOnClickListener {
            val uid = extractUid()
            if (uid.isNullOrEmpty()) {
                Toast.makeText(this, "FB UID not found!", Toast.LENGTH_SHORT).show()
            } else {
                copyText("FB UID", uid)
                Toast.makeText(this, "Copied UID: $uid", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<Button>(R.id.btnPassword).setOnClickListener { showPasswordDialog() }

        findViewById<Button>(R.id.btnCookies).setOnClickListener {
            val cookies = getAllCookies()
            if (cookies.isBlank()) {
                Toast.makeText(this, "No cookies yet!", Toast.LENGTH_SHORT).show()
            } else {
                copyText("FB Cookies", cookies)
                Toast.makeText(this, "Cookies copied!", Toast.LENGTH_SHORT).show()
            }
        }

        btn2faCode.setOnClickListener {
            // Check page & clipboard first; if on 2FA input with key -> fill & copy, otherwise open Live Generator
            webView.evaluateJavascript(
                "(function(){var t=(document.body&&document.body.innerText)||'';var hasBox=Array.from(document.querySelectorAll('input')).some(function(el){return el.offsetParent!==null&&el.type!=='hidden';});return JSON.stringify({t:t,hasBox:hasBox});})()"
            ) { jsonStr ->
                var pageText = ""
                var hasBox = false
                try {
                    val parsedStr = JSONArray("[$jsonStr]").optString(0, "{}")
                    val obj = JSONObject(parsedStr)
                    pageText = obj.optString("t", "")
                    hasBox = obj.optBoolean("hasBox", false)
                } catch (_: Exception) {}

                val pageKey = extractBase32FromText(pageText)
                if (pageKey.length >= 16) {
                    saveActive2FaSecret(pageKey)
                } else {
                    val clipKey = extractBase32FromText(readClipboardText())
                    if (clipKey.length >= 16) {
                        saveActive2FaSecret(clipKey)
                    }
                }
                val lowText = pageText.lowercase()
                val on2FaEnterScreen = hasBox &&
                    (lowText.contains("authentication app") || lowText.contains("get your code") || lowText.contains("6-digit code")) &&
                    !lowText.contains("confirmation code")
                if (active2FaSecret.isNotEmpty() && on2FaEnterScreen) {
                    val code = computeTotp(active2FaSecret)
                    copyText("2FA Code", code)
                    fillCodeIntoPage(code, andSubmit = true)
                    update2FaButtonDisplay()
                    txtAutoStatus.text = "2FA Code $code generated from key"
                    Toast.makeText(this, "2FA Code: $code filled & copied!", Toast.LENGTH_SHORT).show()
                } else {
                    showManual2FaGeneratorDialog()
                }
            }
        }
        btn2faCode.setOnLongClickListener {
            showManual2FaGeneratorDialog()
            true
        }

        findViewById<Button>(R.id.btnClear).setOnClickListener {
            clearActive2FaSecret()
            resetBrowserForNextAccount()
            Toast.makeText(this, "Session cleared", Toast.LENGTH_SHORT).show()
        }

        btnStartAuto.setOnClickListener { toggleAutoCollect() }
        btnSheetStartAuto.setOnClickListener {
            switchTab("browser")
            toggleAutoCollect()
        }

        findViewById<Button>(R.id.btnAutoFill).setOnClickListener {
            val row = getNextPendingSheetRow()
            injectFastStep(row?.optString("number") ?: "", row?.optString("otp") ?: "", manualTrigger = true)
        }

        val saveAction = View.OnClickListener {
            val uid = extractUid()
            if (uid.isNullOrEmpty()) {
                Toast.makeText(this, "FB UID not found!", Toast.LENGTH_SHORT).show()
            } else {
                saveAccount(uid, getSavedPassword(), active2FaSecret, getAllCookies())
                Toast.makeText(this, "Saved $uid", Toast.LENGTH_SHORT).show()
            }
        }
        findViewById<Button>(R.id.btnSaveAccount).setOnClickListener(saveAction)
        findViewById<Button>(R.id.btnSaveAccountTop).setOnClickListener(saveAction)

        findViewById<Button>(R.id.btnSyncSheet).setOnClickListener {
            val rawUrl = edtSheetUrl.text.toString().trim()
            if (rawUrl.isEmpty()) {
                Toast.makeText(this, "Enter Google Sheet link first", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().putString("sheet_url", rawUrl).apply()
            syncGoogleSheet(rawUrl, silent = false)
        }

        findViewById<Button>(R.id.btnAddSheetRow).setOnClickListener {
            showEditSheetRowDialog(-1, "", "")
        }

        findViewById<Button>(R.id.btnBulkPasteSheet).setOnClickListener {
            showBulkPasteDialog()
        }

        findViewById<Button>(R.id.tabBrowser).setOnClickListener { switchTab("browser") }
        findViewById<Button>(R.id.tabSheet).setOnClickListener { switchTab("sheet") }
        findViewById<Button>(R.id.tabLog).setOnClickListener { switchTab("log") }
    }

    private fun switchTab(tab: String) {
        browserContainer.visibility = if (tab == "browser") View.VISIBLE else View.GONE
        sheetContainer.visibility = if (tab == "sheet") View.VISIBLE else View.GONE
        logContainer.visibility = if (tab == "log") View.VISIBLE else View.GONE
        if (tab == "sheet") {
            refreshSheetList()
            syncBatchInputsFromSheet()
        }
        if (tab == "log") refreshLogList()
    }

    private fun toggleAutoCollect() {
        if (autoRunning) stopAutoCollect() else startAutoCollect()
    }

    private fun pickRandomPageName(): String {
        val raw = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .getString("page_names_pool", "") ?: ""
        val list = raw.split("\n", ",").map { it.trim() }.filter { it.isNotEmpty() }
        return if (list.isNotEmpty()) {
            list.random()
        } else {
            "${pagePrefixes.random()} ${(10..99).random()}"
        }
    }

    private fun showPageNamesDialog() {
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val cur = prefs.getString(
            "page_names_pool",
            "Urban Pulse Studio\nDaily Craft Hub\nMetro Spark Media\nEcho Visuals BD"
        ) ?: ""
        val input = EditText(this).apply {
            setText(cur)
            hint = "Paste many Page Names (one per line or comma separated)"
            minLines = 6
        }
        AlertDialog.Builder(this)
            .setTitle("Page Names Pool (Random Pick)")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save Names") { _, _ ->
                val txt = input.text.toString()
                prefs.edit().putString("page_names_pool", txt).apply()
                val cnt = txt.split("\n", ",").map { it.trim() }.filter { it.isNotEmpty() }.size
                Toast.makeText(this, "Saved $cnt Page Names (Digital creator)", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun toggleCreatePageOnCurrentId() {
        if (pageAutoCreating) {
            stopCreatePage()
            return
        }
        val uid = extractUid()
        if (uid.isNullOrEmpty()) {
            Toast.makeText(this, "Login or create an FB ID first!", Toast.LENGTH_SHORT).show()
            return
        }
        if (autoRunning) stopAutoCollect()
        activePageName = pickRandomPageName()
        pageAutoCreating = true
        btnCreatePage.text = "Stop Page"
        txtAutoStatus.text = "Creating FB Page: $activePageName (Digital creator)..."
        switchTab("browser")
        webView.loadUrl("https://m.facebook.com/pages/create/")
        handler.removeCallbacks(pageLoopRunnable)
        handler.postDelayed(pageLoopRunnable, 900)
    }

    private fun stopCreatePage() {
        pageAutoCreating = false
        handler.removeCallbacks(pageLoopRunnable)
        if (::btnCreatePage.isInitialized) btnCreatePage.text = "+ Page"
        txtAutoStatus.text = "Page Creator stopped"
    }

    private fun stepCreatePage(inAutoCollect: Boolean = false) {
        if (!inAutoCollect && !pageAutoCreating) return
        val escPage = activePageName.replace("'", "\\'")
        val js = """
            (function() {
              function norm(s) { return (s || '').replace(/\s+/g, ' ').trim().toLowerCase(); }
              function isVis(el) { if (!el) return false; var r = el.getBoundingClientRect(); return r.width > 6 && r.height > 6; }
              function setV(el, val) {
                if (!el || !val) return false;
                if (el.value === val) return true;
                el.focus();
                if (el._valueTracker) el._valueTracker.setValue('');
                var setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
                setter.call(el, val);
                el.dispatchEvent(new Event('input', { bubbles: true }));
                el.dispatchEvent(new Event('change', { bubbles: true }));
                return true;
              }
              function tap(labels) {
                var els = Array.from(document.querySelectorAll('button,[role="button"],[role="option"],[role="listitem"],a,[tabindex="0"],input[type="submit"],[data-bloks-name]')).filter(isVis);
                for (var p = 0; p < 2; p++) {
                  for (var j = 0; j < labels.length; j++) {
                    for (var i = 0; i < els.length; i++) {
                      var t = norm(els[i].innerText || els[i].value || els[i].getAttribute('aria-label') || '');
                      if (!t || t.length > 60) continue;
                      if ((p === 0 && t === labels[j]) || (p === 1 && t.indexOf(labels[j]) >= 0)) {
                        els[i].click();
                        return t;
                      }
                    }
                  }
                }
                return '';
              }
              var body = norm(document.body ? document.body.innerText : '');
              if (!body || body.length < 4) return 'PAGE_LOADING';
              var now = Date.now();
              if (!window.__vbPageThrottle) window.__vbPageThrottle = { sig: '', ts: 0 };
              if (window.__vbPageThrottle.sig === body.slice(0, 90) && now - window.__vbPageThrottle.ts < 1400) return 'PAGE_WAIT';
              window.__vbPageThrottle = { sig: body.slice(0, 90), ts: now };

              var inputs = Array.from(document.querySelectorAll('input')).filter(function(el) { return el.type !== 'hidden' && isVis(el); });
              if (body.indexOf('get started') >= 0 && body.indexOf('page') >= 0 && inputs.length === 0) {
                tap(['get started', 'create page']);
                return 'PAGE_GET_STARTED';
              }
              if ((body.indexOf('name your page') >= 0 || body.indexOf('page name') >= 0) && inputs.length > 0) {
                setV(inputs[0], '$escPage');
                setTimeout(function() { tap(['next', 'continue']); }, 250);
                return 'PAGE_NAMED';
              }
              if (body.indexOf('category') >= 0 || body.indexOf('what category') >= 0) {
                var catAlreadyPicked = body.indexOf('digital creator') >= 0 && inputs.every(function(el) { return norm(el.value) !== 'digital creator'; });
                if (inputs.length > 0 && norm(inputs[0].value).indexOf('digital creator') < 0 && !catAlreadyPicked) {
                  setV(inputs[0], 'Digital creator');
                  setTimeout(function() { tap(['digital creator']); }, 520);
                  return 'PAGE_TYPING_DIGITAL_CREATOR';
                }
                var pickedSug = tap(['digital creator']);
                if (pickedSug) {
                  setTimeout(function() { tap(['create page', 'create', 'next']); }, 350);
                  return 'PAGE_PICKED_DIGITAL_CREATOR';
                }
                var created = tap(['create page', 'create', 'next']);
                return 'PAGE_CAT:' + created;
              }
              if (body.indexOf('finish setting up your page') >= 0 || body.indexOf('customize your page') >= 0 || body.indexOf('invite friends') >= 0 || body.indexOf('tell people about') >= 0) {
                var fin = tap(['done', 'next', 'skip']);
                if (fin === 'done') return 'PAGE_CREATED_DONE';
                return 'PAGE_STEP:' + fin;
              }
              if (body.indexOf('welcome to your new page') >= 0 || body.indexOf('switch to') >= 0 || (body.indexOf('$escPage'.toLowerCase()) >= 0 && body.indexOf('posts') >= 0)) {
                return 'PAGE_CREATED_DONE';
              }
              var anyTap = tap(['done', 'create page', 'create', 'next', 'skip']);
              return anyTap ? ('PAGE_TAP:' + anyTap) : 'PAGE_IDLE';
            })();
        """.trimIndent()

        webView.evaluateJavascript(js) { res ->
            val st = res?.trim('"') ?: "PAGE_IDLE"
            if (inAutoCollect) {
                if (st == "PAGE_CREATED_DONE") {
                    pageDoneForSession = true
                    txtAutoStatus.text = "Page Created ($activePageName)! Saving..."
                } else {
                    txtAutoStatus.text = "Auto Page ($activePageName): $st"
                }
            } else {
                when (st) {
                    "PAGE_CREATED_DONE" -> {
                        stopCreatePage()
                        txtAutoStatus.text = "Page Created: $activePageName (Digital creator)"
                        Toast.makeText(this, "FB Page Created: $activePageName", Toast.LENGTH_LONG).show()
                    }
                    else -> txtAutoStatus.text = "Page ($activePageName): $st"
                }
            }
        }
    }

    private fun startAutoCollect() {
        if (pageAutoCreating) stopCreatePage()
        val next = getNextPendingSheetRow()
        if (next == null) {
            Toast.makeText(this, "Add pending rows to Number Sheet (Col A & Col B)", Toast.LENGTH_SHORT).show()
            switchTab("sheet")
            return
        }
        autoRunning = true
        isTypingBusy = false
        activeBoundNumber = next.optString("number").trim()
        otpTypedForRow = false
        signupOtpVerified = false
        twoFaDoneForSession = false
        twoFaSubmittedAtMs = 0L
        pageDoneForSession = false
        lastPageNavMs = 0L
        phoneSubmittedAtMs = 0L
        activePageName = pickRandomPageName()
        clearActive2FaSecret()
        activeFirstName = firstNames.random()
        activeSurname = surnames.random()
        activeAge = (23..33).random().toString()
        btnStartAuto.text = "Stop Auto"
        btnSheetStartAuto.text = "Stop Auto"
        txtAutoStatus.text = "Run -> $activeBoundNumber (${if (enable2Fa) "2FA" else "No 2FA"}${if (enablePage) " + Page" else ""})"
        handler.removeCallbacks(autoLoopRunnable)
        handler.post(autoLoopRunnable)
    }

    private fun stopAutoCollect() {
        autoRunning = false
        isTypingBusy = false
        handler.removeCallbacks(autoLoopRunnable)
        btnStartAuto.text = "Start Auto"
        btnSheetStartAuto.text = "Start Auto Collect"
        txtAutoStatus.text = "Auto Collect paused"
    }

    private fun stepAutoCollect() {
        update2FaButtonDisplay()
        if (isTypingBusy) return

        val row = getNextPendingSheetRow()
        if (row == null) {
            stopAutoCollect()
            txtAutoStatus.text = "All queued numbers completed!"
            Toast.makeText(this, "All queued numbers completed!", Toast.LENGTH_LONG).show()
            return
        }

        // Strict Number <-> OTP pairing: ONLY use Col A & Col B from THIS exact row!
        val colANumber = row.optString("number").trim()
        val colBOtp = cleanOtpCode(row.optString("otp"))
        if (activeBoundNumber != colANumber) {
            activeBoundNumber = colANumber
            otpTypedForRow = false
            signupOtpVerified = false
            twoFaDoneForSession = false
            twoFaSubmittedAtMs = 0L
            pageDoneForSession = false
            lastPageNavMs = 0L
            phoneSubmittedAtMs = 0L
            activePageName = pickRandomPageName()
            clearActive2FaSecret()
        }

        val uid = extractUid()

        // Account verified & 2FA done (or 2FA OFF) -> run optional [x] Page creation, then save & advance!
        if (!uid.isNullOrEmpty() && twoFaDoneForSession && signupOtpVerified) {
            if (enablePage && !pageDoneForSession) {
                val curUrl = webView.url.orEmpty()
                val nowMs = System.currentTimeMillis()
                if (!curUrl.contains("pages/crea") && !curUrl.contains("page_creation") && nowMs - lastPageNavMs > 4500L) {
                    lastPageNavMs = nowMs
                    activePageName = pickRandomPageName()
                    webView.loadUrl("https://m.facebook.com/pages/create/")
                    txtAutoStatus.text = "Opening Page Creator ($activePageName)..."
                    return
                }
                stepCreatePage(inAutoCollect = true)
                return
            }

            val cookies = getAllCookies()
            val savedKey = if (enable2Fa) active2FaSecret else ""
            saveAccount(uid, getSavedPassword(), savedKey, cookies)
            markSheetRowStatus(colANumber, "done", uid, savedKey)
            txtAutoStatus.text = if (enable2Fa) "Saved UID $uid + 2FA -> Next row" else "Saved UID $uid (No 2FA) -> Next row"
            activeBoundNumber = ""
            twoFaDoneForSession = false
            twoFaSubmittedAtMs = 0L
            pageDoneForSession = false
            lastPageNavMs = 0L
            phoneSubmittedAtMs = 0L
            signupOtpVerified = false
            otpTypedForRow = false
            active2FaSecret = ""
            getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().remove("active_2fa_secret").apply()
            update2FaButtonDisplay()
            resetBrowserForNextAccount()
            activeFirstName = firstNames.random()
            activeSurname = surnames.random()
            activeAge = (23..33).random().toString()
            return
        }

        // Refresh Google Sheet every 2.0s if Col B OTP is still empty
        val sheetUrl = edtSheetUrl.text.toString().trim()
        val now = System.currentTimeMillis()
        if (colBOtp.isEmpty() && sheetUrl.isNotEmpty() && now - lastSheetPollMs > 2000L) {
            lastSheetPollMs = now
            syncGoogleSheet(sheetUrl, silent = true)
        }

        injectFastStep(colANumber, colBOtp, uid, manualTrigger = false)
    }

    private fun injectFastStep(
        colANumber: String,
        colBOtp: String,
        uid: String? = extractUid(),
        manualTrigger: Boolean = false
    ) {
        val escFirst = activeFirstName.replace("'", "\\'")
        val escLast = activeSurname.replace("'", "\\'")
        val escPass = getSavedPassword().replace("'", "\\'")
        val escAge = activeAge.replace("'", "\\'")
        val escPhone = colANumber.replace("'", "\\'")
        val escOtp = cleanOtpCode(colBOtp).replace("'", "\\'")
        val totpCodeNow = if (active2FaSecret.isNotEmpty()) computeTotp(active2FaSecret) else ""
        val escTotp = totpCodeNow.replace("'", "\\'")
        val cooldownMs = if (manualTrigger) 0 else 1200

        val js = """
            (function() {
              if (window.__vbTypingBusy) return 'TYPING_BUSY';
              function norm(s) {
                return (s || '').replace(/\s+/g, ' ').trim().toLowerCase();
              }
              function digitsOnly(s) {
                return (s || '').replace(/[^0-9]/g, '');
              }
              function isVisible(el) {
                if (!el) return false;
                var r = el.getBoundingClientRect();
                return r.width > 6 && r.height > 6 && el.getAttribute('aria-hidden') !== 'true';
              }
              function setVal(el, val) {
                if (!el || !val) return false;
                if (el.value === val) return true;
                el.focus();
                if (el._valueTracker) { el._valueTracker.setValue(''); }
                var proto = el.tagName === 'TEXTAREA' ? window.HTMLTextAreaElement.prototype : window.HTMLInputElement.prototype;
                var setter = Object.getOwnPropertyDescriptor(proto, 'value').set;
                setter.call(el, val);
                el.dispatchEvent(new Event('input', { bubbles: true }));
                el.dispatchEvent(new Event('change', { bubbles: true }));
                el.dispatchEvent(new KeyboardEvent('keyup', { key: 'a', bubbles: true }));
                return true;
              }
              function fireClick(node) {
                if (!node) return;
                try { node.scrollIntoView({ block: 'center' }); } catch(e) {}
                node.focus && node.focus();
                try {
                  if (typeof PointerEvent !== 'undefined') {
                    node.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, cancelable: true }));
                  }
                  node.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true }));
                  if (typeof PointerEvent !== 'undefined') {
                    node.dispatchEvent(new PointerEvent('pointerup', { bubbles: true, cancelable: true }));
                  }
                  node.dispatchEvent(new MouseEvent('mouseup', { bubbles: true, cancelable: true }));
                } catch(e) {}
                node.click();
              }
              function getClickables() {
                return Array.from(document.querySelectorAll('button, [role="button"], input[type="submit"], input[type="radio"], a, [role="radio"], [role="listitem"], label, [tabindex="0"], [data-bloks-name]'))
                  .filter(function(el) {
                    if (!isVisible(el)) return false;
                    if (el.disabled || el.getAttribute('aria-disabled') === 'true') return false;
                    return true;
                  });
              }
              function clickByLabels(labels, delayMs) {
                var list = getClickables();
                for (var pass = 0; pass < 2; pass++) {
                  for (var j = 0; j < labels.length; j++) {
                    var targetLbl = labels[j];
                    for (var i = 0; i < list.length; i++) {
                      var el = list[i];
                      var t = norm(el.innerText || el.value || el.getAttribute('aria-label') || '');
                      if (!t || t.length > 75) continue;
                      var hit = (pass === 0) ? (t === targetLbl) : (t.indexOf(targetLbl) >= 0);
                      if (hit) {
                        var target = (el.closest && el.closest('[role="radio"], [role="button"], button, a, label')) || el;
                        if (delayMs && delayMs > 0) {
                          (function(node) { setTimeout(function() { fireClick(node); }, delayMs); })(target);
                        } else {
                          fireClick(target);
                        }
                        return t;
                      }
                    }
                  }
                }
                return '';
              }
              function clickBackButton() {
                var list = getClickables();
                for (var i = 0; i < list.length; i++) {
                  var el = list[i];
                  var lbl = norm(el.getAttribute('aria-label') || el.innerText || '');
                  var r = el.getBoundingClientRect();
                  if (lbl === 'back' || lbl.indexOf('back') >= 0 || (r.top < 360 && r.left < 160 && r.width <= 70 && r.height <= 70)) {
                    fireClick(el);
                    return true;
                  }
                }
                return false;
              }

              var bodyText = norm(document.body ? document.body.innerText : '');
              var rawBodyText = (document.body && document.body.innerText) ? document.body.innerText : '';
              if (!bodyText || bodyText.length < 3) return 'LOADING';

              var sig = bodyText.slice(0, 140);
              var now = Date.now();
              if (!window.__vbThrottle) window.__vbThrottle = { sig: '', ts: 0 };

              var inputs = Array.from(document.querySelectorAll('input')).filter(function(el) {
                return el.type !== 'hidden' && isVisible(el);
              });

              function canRunStep(stepId, waitMs) {
                if ($cooldownMs === 0) return true;
                var prev = window.__vbThrottle;
                if (prev.sig === stepId && (now - prev.ts) < (waitMs || $cooldownMs)) {
                  return false;
                }
                window.__vbThrottle = { sig: stepId, ts: now };
                return true;
              }

              // 0) Checkpoint / Human Verification / Suspended / Account Lock Guard (NEVER save locked IDs!)
              var hrefLow = (window.location.href || '').toLowerCase();
              if (hrefLow.indexOf('/checkpoint/') >= 0 ||
                  hrefLow.indexOf('/suspended/') >= 0 ||
                  hrefLow.indexOf('/disabled/') >= 0 ||
                  bodyText.indexOf('we suspended your account') >= 0 ||
                  bodyText.indexOf('your account has been disabled') >= 0 ||
                  bodyText.indexOf('your account has been locked') >= 0 ||
                  bodyText.indexOf('confirm your identity') >= 0 ||
                  bodyText.indexOf('upload a photo of yourself') >= 0 ||
                  bodyText.indexOf('take a video selfie') >= 0 ||
                  bodyText.indexOf('human verification') >= 0 ||
                  (bodyText.indexOf('appeal') >= 0 && bodyText.indexOf('180 days') >= 0)) {
                return 'LOCKED_CHECKPOINT';
              }

              // 1) Modal: "You're setting your date of birth to..." -> click OK
              if (bodyText.indexOf('setting your date of birth') >= 0) {
                if (!canRunStep('dob_ok_' + sig, 900)) return 'WAIT_DOB_OK';
                var okClicked = clickByLabels(['ok', 'confirm', 'yes'], 40);
                return okClicked ? 'DOB_CONFIRM_OK' : 'IDLE_DOB_MODAL';
              }

              // 2) Modal: "Save your login info?" -> MUST click Not now!
              if (bodyText.indexOf('save your login info') >= 0) {
                if (!canRunStep('save_login_' + sig, 1200)) return 'WAIT_LOGIN_INFO';
                var lClicked = clickByLabels(['not now'], 60) || clickByLabels(['save'], 60);
                return lClicked ? ('LOGIN_INFO:' + lClicked) : 'IDLE_LOGIN_INFO';
              }

              // 3) 2FA Step 5: Confirmation ("Two-factor authentication is on")
              if (bodyText.indexOf('two-factor authentication is on') >= 0 ||
                  bodyText.indexOf('two-factor authentication has been turned on') >= 0 ||
                  bodyText.indexOf('2fa is on') >= 0 ||
                  (bodyText.indexOf('authentication') >= 0 && bodyText.indexOf('done') >= 0 && inputs.length === 0)) {
                clickByLabels(['done', 'finish', 'ok'], 50);
                return '2FA_COMPLETE';
              }

              // 4) 2FA Step 4: "Get your code from your authentication app" / Enter 6-digit code
              // Strictly separate from SMS Confirmation OTP!
              if ((bodyText.indexOf('get your code') >= 0 ||
                   bodyText.indexOf('6-digit code') >= 0 ||
                   bodyText.indexOf('authentication app') >= 0) &&
                  bodyText.indexOf('instructions for setup') < 0 &&
                  bodyText.indexOf('copy the key') < 0 &&
                  bodyText.indexOf('text message') < 0 &&
                  bodyText.indexOf('via sms') < 0 &&
                  bodyText.indexOf('confirmation code') < 0 &&
                  inputs.length > 0) {
                var codeBox = inputs.find(function(el) {
                  var m = norm((el.name || '') + ' ' + (el.placeholder || '') + ' ' + (el.getAttribute('aria-label') || ''));
                  return m.indexOf('code') >= 0 || el.type === 'text' || el.type === 'tel' || el.type === 'number';
                });
                if (codeBox) {
                  if ('$escTotp'.length === 6) {
                    if (!canRunStep('2fa_code_' + '$escTotp', 2200)) return 'WAIT_2FA_VERIFY';
                    setVal(codeBox, '$escTotp');
                    clickByLabels(['next', 'continue', 'confirm', 'submit'], 180);
                    return '2FA_SUBMIT_CODE:$escTotp';
                  }
                  // If key isn't captured yet in auto mode, go back 1 screen to Instructions for setup OR read clipboard
                  return 'NEED_2FA_KEY_GO_BACK';
                }
              }

              // 5) 2FA Step 3: "Instructions for setup" / Copy Key / QR Code screen
              // NEVER advance Next until Base32 secret key is actually captured!
              if (bodyText.indexOf('instructions for setup') >= 0 ||
                  bodyText.indexOf('copy the key') >= 0 ||
                  bodyText.indexOf('scan this barcode') >= 0) {
                var scrollers = document.querySelectorAll('div');
                for (var s = 0; s < scrollers.length; s++) {
                  if (scrollers[s].scrollHeight > scrollers[s].clientHeight + 20) {
                    scrollers[s].scrollTop = scrollers[s].scrollHeight;
                  }
                }
                var allMatches = rawBodyText.toUpperCase().match(/\b([A-Z2-7]{4}(?:[\s-]+[A-Z2-7]{4}){3,7}|[A-Z2-7]{16,32})\b/g) || [];
                var extractedKey = '';
                for (var km = 0; km < allMatches.length; km++) {
                  var cand = allMatches[km].replace(/[\s-]+/g, '');
                  if (cand.length >= 16 && /[A-Z]/.test(cand) && (/[2-7]/.test(cand) || allMatches[km].indexOf(' ') >= 0)) {
                    extractedKey = cand;
                    break;
                  }
                }
                if (!extractedKey) {
                  if (canRunStep('2fa_copy_key', 1100)) {
                    clickByLabels(['copy key'], 40);
                  }
                  return 'WAIT_2FA_KEY_RENDER';
                }
                if (!canRunStep('2fa_setup_' + extractedKey, 1600)) {
                  return '2FA_KEY:' + extractedKey;
                }
                // Wait 320ms after saving extractedKey before clicking Next so Kotlin receives it first!
                clickByLabels(['next', 'continue', 'enter code'], 320);
                return '2FA_KEY:' + extractedKey;
              }

              // 6) 2FA Step 2: "Help protect your account" / Choose authentication app
              if (bodyText.indexOf('help protect your account') >= 0 ||
                  bodyText.indexOf('choose how to confirm') >= 0 ||
                  (bodyText.indexOf('authentication app') >= 0 && bodyText.indexOf('text message') >= 0)) {
                if (!canRunStep('2fa_method_' + sig, 1300)) return 'WAIT_2FA_METHOD';
                clickByLabels(['authentication app'], 0);
                clickByLabels(['continue', 'next'], 180);
                return '2FA_PICKED_APP';
              }

              // 7) 2FA Re-auth Password screen
              if (bodyText.indexOf('re-enter your password') >= 0 || bodyText.indexOf('for your security') >= 0) {
                var pw = inputs.find(function(el) { return el.type === 'password'; });
                if (pw) {
                  if (!canRunStep('2fa_pw', 1500)) return 'WAIT_2FA_PW';
                  setVal(pw, '$escPass');
                  clickByLabels(['continue', 'next', 'submit'], 160);
                  return '2FA_REAUTH';
                }
              }

              // 8) 2FA Step 1 / Account Center landing: "Set up extra protection" / Choose account
              if (window.location.href.indexOf('accountscenter') >= 0 ||
                  bodyText.indexOf('extra protection') >= 0 ||
                  bodyText.indexOf('add an extra') >= 0) {
                if (!canRunStep('2fa_intro_' + sig, 1300)) return 'WAIT_2FA_INTRO';
                var picked = clickByLabels(['continue', 'next', 'get started', 'set up', 'facebook'], 120);
                return picked ? ('2FA_INTRO:' + picked) : 'IDLE_2FA_INTRO';
              }

              // 9) SMS Confirmation OTP screen ("Enter the confirmation code")
              // Detect Wrong OTP first; otherwise type matched OTP and WAIT for user to manually tap Next!
              if ((bodyText.indexOf('confirmation code') >= 0 ||
                   bodyText.indexOf('confirm your account') >= 0 ||
                   bodyText.indexOf('5-digit code') >= 0) &&
                  bodyText.indexOf('authentication app') < 0 &&
                  bodyText.indexOf('6-digit code') < 0) {
                var alertEl = document.querySelector('[role="alert"]');
                var otpInvalidMsg = (
                  bodyText.indexOf('code you entered') >= 0 ||
                  bodyText.indexOf('incorrect code') >= 0 ||
                  bodyText.indexOf('wrong code') >= 0 ||
                  bodyText.indexOf('invalid code') >= 0 ||
                  bodyText.indexOf('invalid confirmation') >= 0 ||
                  bodyText.indexOf("doesn't match") >= 0 ||
                  bodyText.indexOf('does not match') >= 0 ||
                  bodyText.indexOf("didn't work") >= 0 ||
                  bodyText.indexOf('enter a valid confirmation') >= 0 ||
                  bodyText.indexOf('enter a valid code') >= 0 ||
                  bodyText.indexOf('check your code') >= 0 ||
                  bodyText.indexOf('code has expired') >= 0 ||
                  bodyText.indexOf('too many attempts') >= 0 ||
                  (alertEl && isVisible(alertEl))
                );
                if (otpInvalidMsg) {
                  var changedPhone = clickByLabels(['change phone number', 'change mobile number', 'update contact info', 'use a different number'], 40);
                  return changedPhone ? 'WRONG_OTP_CHANGED_NUM' : 'WRONG_OTP_RESET';
                }
                var otpBox = inputs.find(function(el) {
                  var m = norm((el.name || '') + ' ' + (el.placeholder || '') + ' ' + (el.getAttribute('aria-label') || ''));
                  return m.indexOf('code') >= 0 || m.indexOf('otp') >= 0 || m.indexOf('pin') >= 0 || el.type === 'text' || el.type === 'tel' || el.type === 'number';
                });
                if (otpBox) {
                  if (otpBox.getAttribute('aria-invalid') === 'true') {
                    return 'WRONG_OTP';
                  }
                  if ('$escOtp'.length >= 4 && digitsOnly(otpBox.value) === digitsOnly('$escOtp')) {
                    // Do NOT auto-click Next — pause cleanly so user manually confirms!
                    return 'OTP_FILLED_WAIT_USER';
                  }
                  return 'NEED_TYPE_OTP';
                }
              }

              // 10) "Confirm your mobile number" -> MUST select Send code via SMS BEFORE Continue!
              if (bodyText.indexOf('send code via sms') >= 0 || bodyText.indexOf('send code via whatsapp') >= 0) {
                var radios = getClickables().filter(function(el) {
                  var txt = norm(el.innerText || el.getAttribute('aria-label') || '');
                  return txt.indexOf('send code via sms') >= 0 || txt.indexOf('send code via whatsapp') >= 0;
                });
                var smsSelected = false;
                for (var rIdx = 0; rIdx < radios.length; rIdx++) {
                  var rTxt = norm(radios[rIdx].innerText || radios[rIdx].getAttribute('aria-label') || '');
                  var checked = radios[rIdx].getAttribute('aria-checked') === 'true' || radios[rIdx].checked === true;
                  var inpRadio = radios[rIdx].querySelector ? radios[rIdx].querySelector('input[type="radio"]') : null;
                  if (inpRadio && inpRadio.checked) checked = true;
                  if (rTxt.indexOf('send code via sms') >= 0 && checked) smsSelected = true;
                }
                if (!canRunStep('sms_method_' + sig + '_' + smsSelected, 900)) return 'WAIT_SMS_PICK';
                clickByLabels(['send code via sms'], 0);
                if (!smsSelected) {
                  // Click SMS first, let radio UI commit, then click Continue right away
                  clickByLabels(['continue', 'next'], 280);
                  return 'PICKING_SMS_OTP';
                }
                clickByLabels(['continue', 'next'], 80);
                return 'PICKED_SMS_OTP';
              }

              // 11) "Agree to Facebook's terms and policies" -> I agree
              if (bodyText.indexOf('terms and policies') >= 0 || bodyText.indexOf('by tapping i agree') >= 0) {
                if (!canRunStep('i_agree_' + sig, 3500)) return 'CREATING_ACCOUNT';
                clickByLabels(['i agree', 'agree', 'create account'], 80);
                return 'CLICKED_I_AGREE';
              }

              // 12) "Turn on notifications" -> Skip
              if (bodyText.indexOf('turn on notifications') >= 0) {
                if (!canRunStep('notif_skip', 1400)) return 'WAIT_NOTIF';
                clickByLabels(['skip', 'not now'], 60);
                return 'SKIPPED_NOTIF';
              }

              // 13) "Choose a password" / "Create a password" -> fill password & click Sign up / Next
              if (bodyText.indexOf('password') >= 0 &&
                  bodyText.indexOf('re-enter your password') < 0 &&
                  inputs.some(function(el) {
                    var m = norm((el.name || '') + ' ' + (el.placeholder || '') + ' ' + (el.getAttribute('aria-label') || ''));
                    return el.type === 'password' || m.indexOf('password') >= 0;
                  })) {
                var passEl = inputs.find(function(el) {
                  var m = norm((el.name || '') + ' ' + (el.placeholder || '') + ' ' + (el.getAttribute('aria-label') || ''));
                  return el.type === 'password' || m.indexOf('password') >= 0;
                });
                if (passEl) {
                  if (!canRunStep('pass_' + sig, 1300)) return 'WAIT_PASS';
                  setVal(passEl, '$escPass');
                  clickByLabels(['sign up', 'next', 'continue', 'create'], 180);
                  return 'FILLED_PASS';
                }
              }

              // 14) "Enter your phone number" / "What's your mobile number?" -> Detect Wrong Number OR Type Col A Number then Next
              if ((bodyText.indexOf('mobile number') >= 0 || bodyText.indexOf('phone number') >= 0) &&
                  bodyText.indexOf('confirmation code') < 0 &&
                  bodyText.indexOf('confirm your mobile') < 0) {
                var phoneEl = inputs.find(function(el) {
                  var m = norm((el.name || '') + ' ' + (el.placeholder || '') + ' ' + (el.getAttribute('aria-label') || ''));
                  return el.type === 'tel' || el.type === 'text' || m.indexOf('mobile') >= 0 || m.indexOf('phone') >= 0;
                });
                if (phoneEl) {
                  var phoneAlert = document.querySelector('[role="alert"]');
                  var phoneErrShown = (
                    bodyText.indexOf('enter a valid') >= 0 ||
                    bodyText.indexOf('valid mobile number') >= 0 ||
                    bodyText.indexOf('valid phone number') >= 0 ||
                    bodyText.indexOf('not a valid') >= 0 ||
                    bodyText.indexOf("isn't valid") >= 0 ||
                    bodyText.indexOf('is invalid') >= 0 ||
                    bodyText.indexOf('already associated') >= 0 ||
                    bodyText.indexOf('already an account') >= 0 ||
                    bodyText.indexOf('try another') >= 0 ||
                    bodyText.indexOf('try a different') >= 0 ||
                    bodyText.indexOf('unable to confirm') >= 0 ||
                    bodyText.indexOf('cannot be used') >= 0 ||
                    bodyText.indexOf('wrong number') >= 0 ||
                    bodyText.indexOf('check your number') >= 0 ||
                    phoneEl.getAttribute('aria-invalid') === 'true' ||
                    (phoneAlert && isVisible(phoneAlert))
                  );
                  if (phoneErrShown && '$escPhone'.length >= 5 && digitsOnly(phoneEl.value) === digitsOnly('$escPhone')) {
                    setVal(phoneEl, '');
                    return 'WRONG_NUMBER';
                  }
                  if ('$escPhone'.length >= 5 && digitsOnly(phoneEl.value) === digitsOnly('$escPhone')) {
                    if (!canRunStep('phone_next_' + '$escPhone', 1500)) return 'WAIT_PHONE_NEXT';
                    clickByLabels(['next', 'continue'], 100);
                    return 'PHONE_SUBMITTED';
                  }
                  return 'NEED_TYPE_PHONE';
                }
              }

              // 15) "What's your gender?" -> Select Female / Male then Next
              if (bodyText.indexOf('gender') >= 0 && bodyText.indexOf('female') >= 0 && bodyText.indexOf('male') >= 0) {
                if (!canRunStep('gender_' + sig, 1300)) return 'WAIT_GENDER';
                var pickedGender = ('$escFirst' === 'Tanvir' || '$escFirst' === 'Rafiul') ? 'male' : 'female';
                clickByLabels([pickedGender], 0);
                clickByLabels(['next', 'continue'], 200);
                return 'FILLED_GENDER:' + pickedGender;
              }

              // 16) "How old are you?" -> Type Age then Next
              if (bodyText.indexOf('how old are you') >= 0 && inputs.length > 0) {
                if (!canRunStep('age_' + sig, 1300)) return 'WAIT_AGE';
                setVal(inputs[0], '$escAge');
                clickByLabels(['next', 'continue'], 160);
                return 'FILLED_AGE:$escAge';
              }

              // 17) "What's your date of birth?" -> Legacy dropdowns OR click Next into "How old are you?"
              var daySel = document.querySelector('select[name="birthday_day"]');
              var monthSel = document.querySelector('select[name="birthday_month"]');
              var yearSel = document.querySelector('select[name="birthday_year"]');
              if (daySel && monthSel && yearSel) {
                if (!canRunStep('dob_sel', 1300)) return 'WAIT_DOB_SEL';
                daySel.value = '14'; monthSel.value = '5'; yearSel.value = '2001';
                daySel.dispatchEvent(new Event('change', { bubbles: true }));
                monthSel.dispatchEvent(new Event('change', { bubbles: true }));
                yearSel.dispatchEvent(new Event('change', { bubbles: true }));
                clickByLabels(['next', 'continue'], 140);
                return 'FILLED_DOB';
              }
              if (bodyText.indexOf('date of birth') >= 0) {
                if (!canRunStep('dob_bloks_' + sig, 1000)) return 'WAIT_DOB_NEXT';
                clickByLabels(['use age', 'set', 'next', 'continue'], 60);
                return 'ADVANCING_DOB';
              }

              // 18) "What's your name?" -> First name + Surname then IMMEDIATELY Next
              if (bodyText.indexOf('your name') >= 0 ||
                  inputs.some(function(el) {
                    var m = norm((el.name || '') + ' ' + (el.placeholder || '') + ' ' + (el.getAttribute('aria-label') || ''));
                    return m.indexOf('first') >= 0 || m.indexOf('surname') >= 0;
                  })) {
                var firstEl = inputs.find(function(el) {
                  var m = norm((el.name || '') + ' ' + (el.placeholder || '') + ' ' + (el.getAttribute('aria-label') || ''));
                  return m.indexOf('first') >= 0;
                }) || (inputs.length >= 2 ? inputs[0] : null);
                var lastEl = inputs.find(function(el) {
                  var m = norm((el.name || '') + ' ' + (el.placeholder || '') + ' ' + (el.getAttribute('aria-label') || ''));
                  return m.indexOf('last') >= 0 || m.indexOf('surname') >= 0;
                }) || (inputs.length >= 2 ? inputs[1] : null);
                if (firstEl || lastEl) {
                  if (!canRunStep('name_' + sig, 1200)) return 'WAIT_NAME';
                  if (firstEl) setVal(firstEl, '$escFirst');
                  if (lastEl) setVal(lastEl, '$escLast');
                  clickByLabels(['next', 'continue'], 200);
                  return 'FILLED_NAME';
                }
              }

              // 19) Welcome screen ("Get started on Facebook with a Meta Account") -> click Get Started!
              if (bodyText.indexOf('get started') >= 0 || bodyText.indexOf('create new account') >= 0) {
                if (!canRunStep('get_started_' + sig, 1100)) return 'WAIT_START';
                var gs = clickByLabels(['get started', 'create new account'], 40);
                if (gs) return 'CLICKED_GET_STARTED';
              }

              return 'IDLE_PAGE';
            })();
        """.trimIndent()

        webView.evaluateJavascript(js) { rawResult ->
            val clean = rawResult?.trim('"') ?: "IDLE_PAGE"
            when {
                clean == "TYPING_BUSY" -> {
                    // Wait for human-like typing to finish before next step
                }
                clean == "LOCKED_CHECKPOINT" -> {
                    markSheetRowStatus(colANumber, "locked", null, null)
                    txtAutoStatus.text = "LOCKED / Human Check ($colANumber) — Skipped saving!"
                    Toast.makeText(this, "ID Locked/Human Check ($colANumber) — skipped!", Toast.LENGTH_SHORT).show()
                    activeBoundNumber = ""
                    otpTypedForRow = false
                    signupOtpVerified = false
                    twoFaDoneForSession = false
                    twoFaSubmittedAtMs = 0L
                    pageDoneForSession = false
                    phoneSubmittedAtMs = 0L
                    clearActive2FaSecret()
                    resetBrowserForNextAccount()
                    activeFirstName = firstNames.random()
                    activeSurname = surnames.random()
                    activeAge = (23..33).random().toString()
                }
                clean == "WRONG_NUMBER" -> {
                    markSheetRowStatus(colANumber, "wrong_number", null, null)
                    activeBoundNumber = ""
                    phoneSubmittedAtMs = 0L
                    otpTypedForRow = false
                    val nextRow = getNextPendingSheetRow()
                    val nextNum = nextRow?.optString("number")?.trim() ?: ""
                    txtAutoStatus.text = if (nextNum.isNotEmpty()) {
                        "Wrong Number ($colANumber) → Switching to $nextNum"
                    } else {
                        "Wrong Number ($colANumber) · Queue empty"
                    }
                    Toast.makeText(
                        this,
                        if (nextNum.isNotEmpty()) "Wrong Number → Trying $nextNum" else "Wrong Number · No more rows",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                clean == "WRONG_OTP" || clean == "WRONG_OTP_CHANGED_NUM" || clean == "WRONG_OTP_RESET" -> {
                    markSheetRowStatus(colANumber, "wrong_otp", null, null)
                    activeBoundNumber = ""
                    otpTypedForRow = false
                    signupOtpVerified = false
                    twoFaDoneForSession = false
                    twoFaSubmittedAtMs = 0L
                    pageDoneForSession = false
                    phoneSubmittedAtMs = 0L
                    clearActive2FaSecret()
                    val nextRow = getNextPendingSheetRow()
                    val nextNum = nextRow?.optString("number")?.trim() ?: ""
                    txtAutoStatus.text = if (nextNum.isNotEmpty()) {
                        "Wrong OTP ($colANumber) → Number box ($nextNum)"
                    } else {
                        "Wrong OTP ($colANumber) · Add new number"
                    }
                    Toast.makeText(this, "Wrong OTP ($colANumber) → Back to Number box", Toast.LENGTH_SHORT).show()
                    if (clean != "WRONG_OTP_CHANGED_NUM") {
                        resetBrowserForNextAccount()
                    }
                }
                clean == "PHONE_SUBMITTED" -> {
                    if (phoneSubmittedAtMs == 0L) {
                        phoneSubmittedAtMs = System.currentTimeMillis()
                    } else if (System.currentTimeMillis() - phoneSubmittedAtMs > 5500L) {
                        // Stuck on phone page 5.5s after Next -> treat as rejected/wrong number & switch!
                        markSheetRowStatus(colANumber, "wrong_number", null, null)
                        activeBoundNumber = ""
                        phoneSubmittedAtMs = 0L
                        txtAutoStatus.text = "Number rejected ($colANumber) → Switching next..."
                    } else {
                        txtAutoStatus.text = "Submitted Number: $colANumber..."
                    }
                }
                clean == "NEED_TYPE_PHONE" -> {
                    phoneSubmittedAtMs = 0L
                    if (colANumber.isNotEmpty()) {
                        typeStringIntoWebView("phone", colANumber) {
                            phoneSubmittedAtMs = System.currentTimeMillis()
                            txtAutoStatus.text = "Typed Col A Number: $colANumber"
                        }
                    } else {
                        txtAutoStatus.text = "Add phone number in Sheet Col A!"
                    }
                }
                clean == "NEED_TYPE_OTP" -> {
                    val cleanOtp = cleanOtpCode(colBOtp)
                    if (cleanOtp.length >= 4) {
                        typeStringIntoWebView("otp", cleanOtp) {
                            otpTypedForRow = true
                            txtAutoStatus.text = "OTP $cleanOtp ($colANumber) typed! Tap Next manually -> Auto resumes"
                        }
                    } else {
                        markSheetRowStatus(colANumber, "waiting_otp", null, null)
                        txtAutoStatus.text = "Waiting for Col B OTP ($colANumber)..."
                    }
                }
                clean == "OTP_FILLED_WAIT_USER" -> {
                    otpTypedForRow = true
                    txtAutoStatus.text = "OTP $colBOtp ($colANumber) ready! Confirm Next manually — Auto waiting..."
                }
                clean.startsWith("2FA_KEY:") -> {
                    val key = clean.removePrefix("2FA_KEY:")
                    saveActive2FaSecret(key)
                    val code = computeTotp(active2FaSecret)
                    txtAutoStatus.text = "2FA Key Captured · Live Code: $code"
                }
                clean == "WAIT_2FA_KEY_RENDER" -> {
                    val clipKey = extractBase32FromText(readClipboardText())
                    if (clipKey.length >= 16) {
                        saveActive2FaSecret(clipKey)
                        val code = computeTotp(clipKey)
                        txtAutoStatus.text = "Captured Clipboard Key · Code: $code"
                    } else {
                        txtAutoStatus.text = "Reading 2FA Secret Key..."
                    }
                }
                clean == "NEED_2FA_KEY_GO_BACK" -> {
                    val clipKey = extractBase32FromText(readClipboardText())
                    if (clipKey.length >= 16) {
                        saveActive2FaSecret(clipKey)
                        val code = computeTotp(clipKey)
                        fillCodeIntoPage(code, andSubmit = true)
                        twoFaSubmittedAtMs = System.currentTimeMillis()
                        txtAutoStatus.text = "2FA Code $code generated & submitted"
                    } else if (manualTrigger) {
                        showManual2FaGeneratorDialog()
                    } else {
                        txtAutoStatus.text = "Fetching 2FA key from previous step..."
                        webView.evaluateJavascript(
                            "(function(){var bs=Array.from(document.querySelectorAll('button,[role=button],a'));for(var i=0;i<bs.length;i++){var b=bs[i];var l=(b.getAttribute('aria-label')||b.innerText||'').trim().toLowerCase();var r=b.getBoundingClientRect();if(l==='back'||l.indexOf('back')>=0||(r.top>0&&r.top<400&&r.left<160&&r.width>10&&r.width<=70&&r.height<=70)){b.click();return 'BACK';}}return 'NO_BACK';})();",
                            null
                        )
                    }
                }
                clean.startsWith("2FA_SUBMIT_CODE:") -> {
                    signupOtpVerified = true
                    twoFaSubmittedAtMs = System.currentTimeMillis()
                    txtAutoStatus.text = "Verifying 2FA Code..."
                }
                clean == "2FA_COMPLETE" -> {
                    signupOtpVerified = true
                    twoFaDoneForSession = true
                    txtAutoStatus.text = "2FA Enabled! Saving account..."
                }
                clean == "SKIPPED_NOTIF" ||
                    (!uid.isNullOrEmpty() && !twoFaDoneForSession && (clean == "IDLE_PAGE" || clean.startsWith("LOGIN_INFO"))) -> {
                    val curUrl = webView.url.orEmpty()
                    val now = System.currentTimeMillis()
                    if (clean == "SKIPPED_NOTIF" || (otpTypedForRow && !curUrl.contains("confirm") && !curUrl.contains("checkpoint"))) {
                        signupOtpVerified = true
                    }

                    if (!enable2Fa) {
                        if (clean == "SKIPPED_NOTIF" ||
                            (signupOtpVerified && !curUrl.contains("/reg") && !curUrl.contains("confirm") && !curUrl.contains("accountscenter") && !curUrl.contains("checkpoint"))
                        ) {
                            twoFaDoneForSession = true
                            txtAutoStatus.text = "Signup Confirmed (2FA OFF)! Saving..."
                        }
                    } else if (signupOtpVerified) {
                        if (twoFaSubmittedAtMs > 0L && now - twoFaSubmittedAtMs > 3500L && !curUrl.contains("enter_code")) {
                            twoFaDoneForSession = true
                            txtAutoStatus.text = "2FA Verified! Saving account..."
                        } else if (!curUrl.contains("accountscenter.facebook.com") && now - last2FaNavMs > 4500L &&
                            (clean == "SKIPPED_NOTIF" || !curUrl.contains("/reg"))
                        ) {
                            last2FaNavMs = now
                            webView.loadUrl("https://accountscenter.facebook.com/password_and_security/two_factor")
                            txtAutoStatus.text = "OTP Confirmed! Starting 2FA Auto for UID $uid..."
                        }
                    }
                }
                else -> {
                    val now = System.currentTimeMillis()
                    if (enable2Fa && twoFaSubmittedAtMs > 0L && active2FaSecret.isNotEmpty() &&
                        now - twoFaSubmittedAtMs > 4000L &&
                        clean != "WAIT_2FA_VERIFY" && clean != "NEED_2FA_KEY_GO_BACK"
                    ) {
                        signupOtpVerified = true
                        twoFaDoneForSession = true
                        txtAutoStatus.text = "2FA Verified! Saving account..."
                    } else {
                        txtAutoStatus.text = if (colANumber.isNotEmpty()) "[$colANumber] $clean" else clean
                    }
                }
            }
        }
    }

    // Human-like character-by-character typing for Number Sheet Phone (Col A) & OTP (Col B)
    private fun typeStringIntoWebView(mode: String, value: String, onComplete: () -> Unit) {
        if (isTypingBusy || value.isEmpty()) return
        isTypingBusy = true
        val escVal = value.replace("'", "\\'")
        val js = """
            (function() {
              if (window.__vbTypingBusy) return 'ALREADY_TYPING';
              function isVisible(el) {
                if (!el) return false;
                var r = el.getBoundingClientRect();
                return r.width > 6 && r.height > 6 && el.getAttribute('aria-hidden') !== 'true';
              }
              function digitsOnly(s) {
                return (s || '').replace(/[^0-9]/g, '');
              }
              function fireClick(node) {
                if (!node) return;
                try { node.scrollIntoView({ block: 'center' }); } catch(e) {}
                node.focus && node.focus();
                try {
                  if (typeof PointerEvent !== 'undefined') {
                    node.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, cancelable: true }));
                  }
                  node.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true }));
                  if (typeof PointerEvent !== 'undefined') {
                    node.dispatchEvent(new PointerEvent('pointerup', { bubbles: true, cancelable: true }));
                  }
                  node.dispatchEvent(new MouseEvent('mouseup', { bubbles: true, cancelable: true }));
                } catch(e) {}
                node.click();
              }
              var inputs = Array.from(document.querySelectorAll('input')).filter(function(el) {
                return el.type !== 'hidden' && !el.disabled && !el.readOnly && isVisible(el);
              });
              var target = null;
              if ('$mode' === 'phone') {
                target = inputs.find(function(el) {
                  var m = ((el.name || '') + ' ' + (el.placeholder || '') + ' ' + (el.getAttribute('aria-label') || '')).toLowerCase();
                  return el.type === 'tel' || m.indexOf('phone') >= 0 || m.indexOf('mobile') >= 0 || m.indexOf('reg_email') >= 0;
                }) || inputs[0];
              } else {
                target = inputs.find(function(el) {
                  var m = ((el.name || '') + ' ' + (el.placeholder || '') + ' ' + (el.getAttribute('aria-label') || '')).toLowerCase();
                  return m.indexOf('confirm') >= 0 || m.indexOf('code') >= 0 || m.indexOf('otp') >= 0 || m.indexOf('pin') >= 0 || el.type === 'text' || el.type === 'tel' || el.type === 'number';
                }) || inputs[0];
              }
              if (!target) return 'NO_INPUT';

              window.__vbTypingBusy = true;
              fireClick(target);
              target.focus();
              try {
                target.select && target.select();
                document.execCommand && document.execCommand('selectAll', false, null);
                document.execCommand && document.execCommand('delete', false, null);
              } catch(e) {}
              if (target._valueTracker) { target._valueTracker.setValue(''); }
              var setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
              setter.call(target, '');
              try {
                target.dispatchEvent(new InputEvent('input', { bubbles: true, inputType: 'deleteContentBackward', data: null }));
              } catch(e) {
                target.dispatchEvent(new Event('input', { bubbles: true }));
              }

              var text = '$escVal';
              var idx = 0;

              function submitTargetButton() {
                setTimeout(function() {
                  // Final safety check: make sure target value matches exactly
                  if (digitsOnly(target.value) !== digitsOnly(text) && text.length > 0) {
                    if (target._valueTracker) { target._valueTracker.setValue(''); }
                    setter.call(target, text);
                    target.dispatchEvent(new Event('input', { bubbles: true }));
                  }
                  target.dispatchEvent(new Event('change', { bubbles: true }));
                  setTimeout(function() {
                    // For Phone: auto-click Next. For OTP: STOP & wait for user to tap Next manually!
                    if ('$mode' === 'phone') {
                      var btns = Array.from(document.querySelectorAll('button, [role="button"], input[type="submit"], [data-bloks-name]'));
                      for (var i = 0; i < btns.length; i++) {
                        var b = btns[i];
                        if (!isVisible(b) || b.disabled || b.getAttribute('aria-disabled') === 'true') continue;
                        var lbl = (b.innerText || b.value || b.getAttribute('aria-label') || '').replace(/\s+/g, ' ').trim().toLowerCase();
                        if (lbl === 'next' || lbl === 'continue' || lbl === 'confirm') {
                          fireClick(b);
                          break;
                        }
                      }
                    }
                    setTimeout(function() { window.__vbTypingBusy = false; }, 300);
                  }, 320);
                }, 140);
              }

              function typeNextChar() {
                if (idx >= text.length) {
                  submitTargetButton();
                  return;
                }
                var ch = text.charAt(idx);
                var prevSlice = text.slice(0, idx);
                var nextSlice = text.slice(0, idx + 1);
                target.focus();
                if (target._valueTracker) { target._valueTracker.setValue(prevSlice); }
                target.dispatchEvent(new KeyboardEvent('keydown', { key: ch, bubbles: true }));
                try {
                  target.dispatchEvent(new InputEvent('beforeinput', { bubbles: true, cancelable: true, inputType: 'insertText', data: ch }));
                } catch(e) {}
                setter.call(target, nextSlice);
                try {
                  target.dispatchEvent(new InputEvent('input', { bubbles: true, inputType: 'insertText', data: ch }));
                } catch(e) {
                  target.dispatchEvent(new Event('input', { bubbles: true }));
                }
                target.dispatchEvent(new KeyboardEvent('keyup', { key: ch, bubbles: true }));
                idx++;
                // Human-like speed: 135ms-235ms per digit for OTP, 65ms-115ms for phone
                var stepDelay = ('$mode' === 'otp')
                  ? (135 + Math.floor(Math.random() * 100))
                  : (65 + Math.floor(Math.random() * 50));
                setTimeout(typeNextChar, stepDelay);
              }

              setTimeout(typeNextChar, 260);
              return 'TYPING';
            })();
        """.trimIndent()
        val totalWaitMs = if (mode == "otp") {
            (value.length * 245L) + 1250L
        } else {
            (value.length * 125L) + 1050L
        }
        webView.evaluateJavascript(js) { _ ->
            handler.postDelayed({
                webView.evaluateJavascript("window.__vbTypingBusy = false;", null)
                isTypingBusy = false
                onComplete()
            }, totalWaitMs)
        }
    }

    // Real RFC-6238 TOTP (HMAC-SHA1 Base32)
    private fun computeTotp(base32Secret: String): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        val cleaned = base32Secret.uppercase().filter { it in alphabet }
        if (cleaned.isEmpty()) return ""
        val out = ArrayList<Byte>()
        var buffer = 0
        var bitsLeft = 0
        for (c in cleaned) {
            buffer = (buffer shl 5) or alphabet.indexOf(c)
            bitsLeft += 5
            if (bitsLeft >= 8) {
                out.add(((buffer shr (bitsLeft - 8)) and 0xFF).toByte())
                bitsLeft -= 8
            }
        }
        val keyBytes = out.toByteArray()
        val counter = (System.currentTimeMillis() / 1000L) / 30L
        val msg = ByteBuffer.allocate(8).putLong(counter).array()
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(keyBytes, "HmacSHA1"))
        val hash = mac.doFinal(msg)
        val offset = hash[hash.size - 1].toInt() and 0x0F
        val binary = ((hash[offset].toInt() and 0x7F) shl 24) or
            ((hash[offset + 1].toInt() and 0xFF) shl 16) or
            ((hash[offset + 2].toInt() and 0xFF) shl 8) or
            (hash[offset + 3].toInt() and 0xFF)
        return (binary % 1000000).toString().padStart(6, '0')
    }

    private fun resetBrowserForNextAccount() {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        webView.clearCache(true)
        webView.clearHistory()
        webView.loadUrl(activeMirrorUrl)
    }

    private fun loadSheetArray(): JSONArray {
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        return JSONArray(prefs.getString("number_sheet", "[]") ?: "[]")
    }

    private fun saveSheetArray(arr: JSONArray) {
        getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .edit().putString("number_sheet", arr.toString()).apply()
        refreshSheetList()
    }

    private fun getNextPendingSheetRow(): JSONObject? {
        val arr = loadSheetArray()
        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            val st = item.optString("status", "pending")
            if (st != "done" && st != "locked" && st != "wrong_number" && st != "wrong_otp") return item
        }
        return null
    }

    private fun markSheetRowStatus(number: String, status: String, uid: String?, twoFaKey: String?) {
        val arr = loadSheetArray()
        var changed = false
        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            if (item.optString("number").trim() == number.trim()) {
                item.put("status", status)
                if (!uid.isNullOrEmpty()) item.put("uid", uid)
                if (!twoFaKey.isNullOrEmpty()) item.put("twoFaSecret", twoFaKey)
                changed = true
            }
        }
        if (changed) saveSheetArray(arr)
    }

    private fun normalizeGoogleSheetCsvUrl(rawInput: String): String {
        val trimmed = rawInput.trim()
        val match = Regex("/spreadsheets/d/([a-zA-Z0-9-_]+)").find(trimmed)
        if (trimmed.contains("docs.google.com/spreadsheets/d/") && match != null && !trimmed.contains("/export")) {
            val sheetId = match.groupValues[1]
            val gid = Regex("gid=(\\d+)").find(trimmed)?.groupValues?.get(1) ?: "0"
            return "https://docs.google.com/spreadsheets/d/$sheetId/export?format=csv&gid=$gid"
        }
        return trimmed
    }

    private fun syncGoogleSheet(rawUrl: String, silent: Boolean) {
        val csvUrl = normalizeGoogleSheetCsvUrl(rawUrl)
        Thread {
            try {
                val conn = (URL(csvUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 7000
                    readTimeout = 7000
                    requestMethod = "GET"
                }
                if (conn.responseCode !in 200..299) return@Thread
                val reader = BufferedReader(InputStreamReader(conn.inputStream))
                val lines = reader.readLines()
                reader.close()

                val parsed = mutableListOf<Pair<String, String>>()
                lines.forEachIndexed { idx, line ->
                    val cols = splitCsvLine(line)
                    val colA = cols.getOrNull(0)?.trim() ?: ""
                    val colB = cols.getOrNull(1)?.trim() ?: ""
                    val lowA = colA.lowercase()
                    val lowB = colB.lowercase()
                    if (idx == 0 && (lowA == "a" || lowA.contains("number") || lowA.contains("phone") || lowB == "otp")) {
                        return@forEachIndexed
                    }
                    if (colA.isNotEmpty()) parsed.add(Pair(colA, colB))
                }
                runOnUiThread {
                    mergeIncomingSheetRows(parsed)
                    if (!silent) Toast.makeText(this, "Synced ${parsed.size} rows", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Exception) {}
        }.start()
    }

    private fun splitCsvLine(line: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        for (ch in line) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                (ch == ',' || ch == '\t') && !inQuotes -> {
                    out.add(cur.toString().trim())
                    cur.clear()
                }
                else -> cur.append(ch)
            }
        }
        out.add(cur.toString().trim())
        return out
    }

    private fun mergeIncomingSheetRows(incoming: List<Pair<String, String>>) {
        val oldArr = loadSheetArray()
        val oldMap = HashMap<String, JSONObject>()
        for (i in 0 until oldArr.length()) {
            val obj = oldArr.getJSONObject(i)
            oldMap[obj.optString("number").trim()] = obj
        }
        val nextArr = JSONArray()
        for ((num, otp) in incoming) {
            val prev = oldMap[num.trim()]
            val obj = JSONObject()
            obj.put("number", num.trim())
            obj.put("otp", if (otp.isNotEmpty()) otp.trim() else prev?.optString("otp", "") ?: "")
            obj.put("status", prev?.optString("status", "pending") ?: "pending")
            obj.put("uid", prev?.optString("uid", "") ?: "")
            obj.put("twoFaSecret", prev?.optString("twoFaSecret", "") ?: "")
            nextArr.put(obj)
        }
        saveSheetArray(nextArr)
    }

    private fun showTelegramDialog() {
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val cur = prefs.getString("telegram_id", "@torikul0007") ?: "@torikul0007"
        val input = EditText(this).apply { setText(cur) }
        AlertDialog.Builder(this)
            .setTitle("Owner Telegram ID")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val v = input.text.toString().trim()
                if (v.isNotEmpty()) {
                    prefs.edit().putString("telegram_id", v).apply()
                    txtTelegramOwner.text = "Telegram: $v"
                }
            }
            .show()
    }

    private fun showEditSheetRowDialog(index: Int, curNumber: String, curOtp: String) {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val edtA = EditText(this).apply {
            hint = "Col A: Phone Number"
            setText(curNumber)
            inputType = InputType.TYPE_CLASS_TEXT
        }
        val edtB = EditText(this).apply {
            hint = "Col B: OTP Code"
            setText(curOtp)
            inputType = InputType.TYPE_CLASS_TEXT
        }
        wrap.addView(edtA)
        wrap.addView(edtB)

        AlertDialog.Builder(this)
            .setTitle(if (index < 0) "Add Number Sheet Row" else "Edit Row")
            .setView(wrap)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val num = edtA.text.toString().trim()
                val otp = edtB.text.toString().trim()
                if (num.isEmpty()) return@setPositiveButton
                val arr = loadSheetArray()
                if (index < 0) {
                    arr.put(JSONObject().apply {
                        put("number", num)
                        put("otp", otp)
                        put("status", "pending")
                    })
                } else {
                    arr.getJSONObject(index).apply {
                        put("number", num)
                        put("otp", otp)
                    }
                }
                saveSheetArray(arr)
            }
            .show()
    }

    private fun showBulkPasteDialog() {
        val input = EditText(this).apply {
            hint = "Paste rows (Number,OTP or Number<TAB>OTP)"
            minLines = 5
        }
        AlertDialog.Builder(this)
            .setTitle("Paste Number Sheet (A & B)")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Import") { _, _ ->
                val lines = input.text.toString().split("\n").map { it.trim() }.filter { it.isNotEmpty() }
                val arr = loadSheetArray()
                for (line in lines) {
                    val cols = splitCsvLine(line)
                    val a = cols.getOrNull(0)?.trim() ?: ""
                    val b = cols.getOrNull(1)?.trim() ?: ""
                    if (a.isNotEmpty()) {
                        arr.put(JSONObject().apply {
                            put("number", a)
                            put("otp", b)
                            put("status", "pending")
                        })
                    }
                }
                saveSheetArray(arr)
            }
            .show()
    }

    private fun refreshSheetList() {
        val arr = loadSheetArray()
        txtSheetHeader.text = "Number Sheet (${arr.length()} rows)"
        val items = mutableListOf<JSONObject>()
        for (i in 0 until arr.length()) items.add(arr.getJSONObject(i))

        recyclerSheet.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val v = LayoutInflater.from(parent.context).inflate(R.layout.item_sheet_row, parent, false)
                return object : RecyclerView.ViewHolder(v) {}
            }
            override fun getItemCount() = items.size
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val item = items[position]
                val num = item.optString("number")
                val otp = item.optString("otp")
                val status = item.optString("status", "pending")
                val uid = item.optString("uid", "")
                holder.itemView.findViewById<TextView>(R.id.txtSheetColA).text = "A: $num"
                holder.itemView.findViewById<TextView>(R.id.txtSheetColB).text =
                    if (otp.isNotEmpty()) "B (OTP): $otp" else "B (OTP): waiting"
                holder.itemView.findViewById<TextView>(R.id.txtSheetStatus).text =
                    if (uid.isNotEmpty()) "Status: $status · UID $uid" else "Status: $status"
                holder.itemView.findViewById<Button>(R.id.btnEditSheetRow).setOnClickListener {
                    showEditSheetRowDialog(position, num, otp)
                }
                holder.itemView.findViewById<Button>(R.id.btnDeleteSheetRow).setOnClickListener {
                    val next = JSONArray()
                    for (j in 0 until arr.length()) if (j != position) next.put(arr.getJSONObject(j))
                    saveSheetArray(next)
                }
            }
        }
    }

    private fun getSavedPassword(): String {
        return getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .getString("auto_password", "FbSecure#888") ?: "FbSecure#888"
    }

    private fun showPasswordDialog() {
        val input = EditText(this).apply { setText(getSavedPassword()) }
        AlertDialog.Builder(this)
            .setTitle("Automation Password")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val v = input.text.toString().trim()
                if (v.length >= 6) {
                    getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                        .edit().putString("auto_password", v).apply()
                }
            }
            .show()
    }

    private fun getAllCookies(): String {
        val cm = CookieManager.getInstance()
        return listOf(
            cm.getCookie("https://m.facebook.com") ?: "",
            cm.getCookie("https://web.facebook.com") ?: "",
            cm.getCookie("https://limited.facebook.com") ?: ""
        ).firstOrNull { it.contains("c_user=") }
            ?: (cm.getCookie(webView.url ?: "https://m.facebook.com") ?: "")
    }

    private fun extractUid(): String? {
        val raw = getAllCookies()
        return Regex("c_user=(\\d{5,})").find(raw)?.groupValues?.get(1)
    }

    private fun copyText(label: String, text: String) {
        val clip = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clip.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    private fun saveAccount(uid: String, password: String, twoFaKey: String, cookies: String) {
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val arr = JSONArray(prefs.getString("saved_accounts", "[]") ?: "[]")
        val obj = JSONObject().apply {
            put("uid", uid)
            put("password", password)
            put("twoFaSecret", twoFaKey)
            put("cookies", cookies)
            put("createdAt", System.currentTimeMillis())
        }
        arr.put(obj)
        prefs.edit().putString("saved_accounts", arr.toString()).apply()
    }

    private fun refreshLogList() {
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val arr = JSONArray(prefs.getString("saved_accounts", "[]") ?: "[]")
        val items = mutableListOf<JSONObject>()
        for (i in arr.length() - 1 downTo 0) items.add(arr.getJSONObject(i))
        txtLogHeader.text = "Success Sheet (${items.size} IDs)"
        recyclerLog.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val v = LayoutInflater.from(parent.context).inflate(R.layout.item_account, parent, false)
                return object : RecyclerView.ViewHolder(v) {}
            }
            override fun getItemCount() = items.size
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val item = items[position]
                val uid = item.optString("uid")
                val pass = item.optString("password")
                val twoFa = item.optString("twoFaSecret", "")
                val cookies = item.optString("cookies")
                holder.itemView.findViewById<TextView>(R.id.txtUid).text = "A (UID): $uid"
                holder.itemView.findViewById<TextView>(R.id.txtPass).text = "B (Pass): $pass"
                holder.itemView.findViewById<TextView>(R.id.txtTwoFaKey).text =
                    "C (Cookies): ${cookies.take(28)}... | D (2FA): ${if (twoFa.isNotEmpty()) twoFa else "None"}"

                holder.itemView.findViewById<Button>(R.id.btnCopyUid).apply {
                    text = "Copy A-D"
                    setOnClickListener {
                        copyText("Sheet Row", "$uid\t$pass\t$cookies\t$twoFa")
                        Toast.makeText(this@MainActivity, "Copied Sheet Row (A-D)", Toast.LENGTH_SHORT).show()
                    }
                }
                holder.itemView.findViewById<Button>(R.id.btnCopy2fa).setOnClickListener {
                    if (twoFa.isNotEmpty()) {
                        val code = computeTotp(twoFa)
                        copyText("2FA Code", code)
                        Toast.makeText(this@MainActivity, "2FA Code: $code", Toast.LENGTH_SHORT).show()
                    }
                }
                holder.itemView.findViewById<Button>(R.id.btnCopyCookies).setOnClickListener {
                    copyText("Cookies", cookies)
                    Toast.makeText(this@MainActivity, "Copied Cookies", Toast.LENGTH_SHORT).show()
                }
                holder.itemView.findViewById<Button>(R.id.btnDelete).setOnClickListener {
                    val next = JSONArray()
                    for (j in 0 until arr.length()) if (arr.getJSONObject(j).optString("uid") != uid) next.put(arr.getJSONObject(j))
                    prefs.edit().putString("saved_accounts", next.toString()).apply()
                    refreshLogList()
                }
            }
        }
    }
}
