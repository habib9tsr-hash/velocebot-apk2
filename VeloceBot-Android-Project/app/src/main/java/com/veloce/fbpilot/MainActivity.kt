package com.veloce.fbpilot

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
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
    private lateinit var browserContainer: FrameLayout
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

    private var desktopMode = false
    private val prefsName = "velocebot_prefs"
    private val handler = Handler(Looper.getMainLooper())
    private var autoRunning = false
    private var isTypingBusy = false
    private var active2FaSecret = ""
    private var twoFaDoneForSession = false
    private var activeMirrorUrl = "https://m.facebook.com/reg/"
    private var lastSheetPollMs = 0L

    private val mobileUa = "Mozilla/5.0 (Linux; Android 13; SM-G991B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    private val desktopUa = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    private val firstNames = listOf("Ayesha", "Nusrat", "Farhana", "Sadia", "Mehjabin", "Sabina", "Tanvir", "Rafiul")
    private val surnames = listOf("Chowdhury", "Jahan", "Rahman", "Akter", "Karim", "Islam", "Ahmed", "Hossain")

    private var activeFirstName = firstNames.first()
    private var activeSurname = surnames.first()

    // High-speed 350ms engine loop
    private val autoLoopRunnable = object : Runnable {
        override fun run() {
            if (!autoRunning) return
            stepAutoCollect()
            handler.postDelayed(this, 350)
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

        recyclerSheet.layoutManager = LinearLayoutManager(this)
        recyclerLog.layoutManager = LinearLayoutManager(this)

        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        edtSheetUrl.setText(prefs.getString("sheet_url", "") ?: "")
        val tg = prefs.getString("telegram_id", "@JulianStone07") ?: "@JulianStone07"
        txtTelegramOwner.text = "Telegram: $tg"

        setupWebView()
        setupControls()
        refreshSheetList()
        webView.loadUrl(activeMirrorUrl)
    }

    override fun onDestroy() {
        stopAutoCollect()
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

        findViewById<Button>(R.id.btn2faCode).setOnClickListener {
            if (active2FaSecret.isEmpty()) {
                Toast.makeText(this, "No active 2FA secret key yet!", Toast.LENGTH_SHORT).show()
            } else {
                val code = computeTotp(active2FaSecret)
                copyText("2FA Code", code)
                Toast.makeText(this, "2FA Code: $code copied!", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<Button>(R.id.btnClear).setOnClickListener {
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
            injectFastStep(row?.optString("number") ?: "", row?.optString("otp") ?: "")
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
        if (tab == "sheet") refreshSheetList()
        if (tab == "log") refreshLogList()
    }

    private fun toggleAutoCollect() {
        if (autoRunning) stopAutoCollect() else startAutoCollect()
    }

    private fun startAutoCollect() {
        val next = getNextPendingSheetRow()
        if (next == null) {
            Toast.makeText(this, "Add rows to Number Sheet (Col A & Col B)", Toast.LENGTH_SHORT).show()
            switchTab("sheet")
            return
        }
        autoRunning = true
        isTypingBusy = false
        twoFaDoneForSession = false
        active2FaSecret = ""
        activeFirstName = firstNames.random()
        activeSurname = surnames.random()
        btnStartAuto.text = "Stop Auto"
        btnSheetStartAuto.text = "Stop Auto"
        txtAutoStatus.text = "Turbo Run -> Col A: ${next.optString("number")}"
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
        if (isTypingBusy) return

        val row = getNextPendingSheetRow()
        if (row == null) {
            stopAutoCollect()
            txtAutoStatus.text = "All Sheet rows collected!"
            Toast.makeText(this, "All rows collected!", Toast.LENGTH_LONG).show()
            return
        }

        val colANumber = row.optString("number").trim()
        val colBOtp = row.optString("otp").trim()
        val uid = extractUid()

        // If logged in & 2FA finished -> save with 2FA key, reset cookies, next row immediately
        if (!uid.isNullOrEmpty() && twoFaDoneForSession) {
            val cookies = getAllCookies()
            saveAccount(uid, getSavedPassword(), active2FaSecret, cookies)
            markSheetRowStatus(colANumber, "done", uid, active2FaSecret)
            txtAutoStatus.text = "Saved UID $uid + 2FA Key -> Next row"
            twoFaDoneForSession = false
            active2FaSecret = ""
            resetBrowserForNextAccount()
            activeFirstName = firstNames.random()
            activeSurname = surnames.random()
            return
        }

        // Refresh Google Sheet every 2.2s if Col B OTP is still empty
        val sheetUrl = edtSheetUrl.text.toString().trim()
        val now = System.currentTimeMillis()
        if (colBOtp.isEmpty() && sheetUrl.isNotEmpty() && now - lastSheetPollMs > 2200L) {
            lastSheetPollMs = now
            syncGoogleSheet(sheetUrl, silent = true)
        }

        injectFastStep(colANumber, colBOtp, uid)
    }

    private fun injectFastStep(colANumber: String, colBOtp: String, uid: String? = extractUid()) {
        val escFirst = activeFirstName.replace("'", "\\'")
        val escLast = activeSurname.replace("'", "\\'")
        val escPass = getSavedPassword().replace("'", "\\'")
        val totpCodeNow = if (active2FaSecret.isNotEmpty()) computeTotp(active2FaSecret) else ""
        val escTotp = totpCodeNow.replace("'", "\\'")

        val js = """
            (function() {
              function setVal(el, val) {
                if (!el || !val) return;
                var setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
                setter.call(el, val);
                el.dispatchEvent(new Event('input', { bubbles: true }));
                el.dispatchEvent(new Event('change', { bubbles: true }));
              }
              function clickPrimary(labels) {
                var btns = Array.from(document.querySelectorAll('button, input[type="submit"], [role="button"], a'));
                for (var i = 0; i < btns.length; i++) {
                  var b = btns[i];
                  if (b.offsetParent === null) continue;
                  var t = (b.innerText || b.value || b.getAttribute('aria-label') || '').trim().toLowerCase();
                  for (var j = 0; j < labels.length; j++) {
                    if (t === labels[j] || t.indexOf(labels[j]) >= 0) {
                      b.click();
                      return t;
                    }
                  }
                }
                return '';
              }

              var bodyText = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
              var inputs = Array.from(document.querySelectorAll('input')).filter(function(el) {
                return el.offsetParent !== null && el.type !== 'hidden';
              });

              // 1) 2FA Password Re-entry screen
              if (bodyText.indexOf('re-enter your password') >= 0 || bodyText.indexOf('for your security') >= 0) {
                var pw = inputs.find(function(el) { return el.type === 'password'; });
                if (pw) {
                  setVal(pw, '$escPass');
                  clickPrimary(['continue', 'next', 'submit']);
                  return '2FA_REAUTH';
                }
              }

              // 2) 2FA Instructions / Extract Base32 Secret Key
              if (bodyText.indexOf('instructions for setup') >= 0 || bodyText.indexOf('copy the key') >= 0 || bodyText.indexOf('authentication app') >= 0) {
                var keyMatch = (document.body.innerText || '').match(/\b([A-Z2-7]{16,32}|([A-Z2-7]{4}\s+){3,}[A-Z2-7]{4})\b/);
                var enterBtn = clickPrimary(['enter code', 'continue', 'next']);
                if (keyMatch) return '2FA_KEY:' + keyMatch[0].replace(/\s+/g, '');
                if (enterBtn) return '2FA_SETUP_CLICK';
              }

              // 3) 2FA Enter 6-digit code
              if (bodyText.indexOf('6-digit code') >= 0 || bodyText.indexOf('authentication app') >= 0) {
                var codeBox = inputs.find(function(el) {
                  var m = ((el.name || '') + ' ' + (el.placeholder || '') + ' ' + (el.getAttribute('aria-label') || '')).toLowerCase();
                  return m.indexOf('code') >= 0 || el.type === 'text' || el.type === 'tel' || el.type === 'number';
                });
                if (codeBox && '$escTotp'.length === 6) {
                  setVal(codeBox, '$escTotp');
                  clickPrimary(['next', 'continue', 'confirm']);
                  return '2FA_SUBMIT_CODE:$escTotp';
                }
              }

              // 4) 2FA Enabled confirmation screen
              if (bodyText.indexOf('two-factor authentication is on') >= 0 || bodyText.indexOf('2fa enabled') >= 0 || bodyText.indexOf('done') >= 0 && bodyText.indexOf('authentication') >= 0) {
                clickPrimary(['done', 'finish']);
                return '2FA_COMPLETE';
              }

              // 5) Registration Name Step
              var firstEl = inputs.find(function(el) {
                var m = ((el.name || '') + ' ' + (el.placeholder || '') + ' ' + (el.getAttribute('aria-label') || '')).toLowerCase();
                return m.indexOf('first') >= 0;
              });
              var lastEl = inputs.find(function(el) {
                var m = ((el.name || '') + ' ' + (el.placeholder || '') + ' ' + (el.getAttribute('aria-label') || '')).toLowerCase();
                return m.indexOf('last') >= 0 || m.indexOf('surname') >= 0;
              });
              if (firstEl || lastEl) {
                if (firstEl && !firstEl.value) setVal(firstEl, '$escFirst');
                if (lastEl && !lastEl.value) setVal(lastEl, '$escLast');
                clickPrimary(['next', 'continue']);
                return 'FILLED_NAME';
              }

              // 6) Registration Phone Step (Needs Typed Col A Number!)
              var phoneEl = inputs.find(function(el) {
                var m = ((el.name || '') + ' ' + (el.placeholder || '') + ' ' + (el.getAttribute('aria-label') || '')).toLowerCase();
                return el.type === 'tel' || m.indexOf('phone') >= 0 || m.indexOf('mobile') >= 0 || m.indexOf('reg_email') >= 0;
              });
              if (phoneEl && bodyText.indexOf('confirmation code') < 0) {
                return 'NEED_TYPE_PHONE';
              }

              // 7) Registration Password Step
              var passEl = inputs.find(function(el) {
                var m = ((el.name || '') + ' ' + (el.placeholder || '') + ' ' + (el.getAttribute('aria-label') || '')).toLowerCase();
                return el.type === 'password' || m.indexOf('pass') >= 0;
              });
              if (passEl) {
                setVal(passEl, '$escPass');
                clickPrimary(['sign up', 'next', 'continue', 'create']);
                return 'FILLED_PASS';
              }

              // 8) Confirmation OTP Step (Needs Typed Col B OTP!)
              var otpEl = inputs.find(function(el) {
                var m = ((el.name || '') + ' ' + (el.placeholder || '') + ' ' + (el.getAttribute('aria-label') || '')).toLowerCase();
                return m.indexOf('code') >= 0 || m.indexOf('otp') >= 0 || m.indexOf('pin') >= 0 || bodyText.indexOf('confirmation code') >= 0;
              });
              if (otpEl) {
                return 'NEED_TYPE_OTP';
              }

              // 9) DOB Dropdowns if present
              var daySel = document.querySelector('select[name="birthday_day"]');
              var monthSel = document.querySelector('select[name="birthday_month"]');
              var yearSel = document.querySelector('select[name="birthday_year"]');
              if (daySel && monthSel && yearSel) {
                daySel.value = '14'; monthSel.value = '5'; yearSel.value = '2001';
                daySel.dispatchEvent(new Event('change', { bubbles: true }));
                monthSel.dispatchEvent(new Event('change', { bubbles: true }));
                yearSel.dispatchEvent(new Event('change', { bubbles: true }));
                clickPrimary(['next', 'continue']);
                return 'FILLED_DOB';
              }

              // 10) Notifications / Home -> Kick off 2FA route when UID exists
              var clicked = clickPrimary(['ok', 'continue', 'next', 'skip', 'send code']);
              return clicked ? ('CLICKED:' + clicked) : 'IDLE_PAGE';
            })();
        """.trimIndent()

        webView.evaluateJavascript(js) { rawResult ->
            val clean = rawResult?.trim('"') ?: "IDLE_PAGE"
            when {
                clean == "NEED_TYPE_PHONE" -> {
                    if (colANumber.isNotEmpty()) {
                        typeStringIntoWebView("phone", colANumber) {
                            txtAutoStatus.text = "Typed Col A Number: $colANumber"
                        }
                    }
                }
                clean == "NEED_TYPE_OTP" -> {
                    if (colBOtp.length >= 4) {
                        typeStringIntoWebView("otp", colBOtp) {
                            txtAutoStatus.text = "Typed Col B OTP: $colBOtp"
                        }
                    } else {
                        markSheetRowStatus(colANumber, "waiting_otp", null, null)
                        txtAutoStatus.text = "Waiting for Col B OTP ($colANumber)..."
                    }
                }
                clean.startsWith("2FA_KEY:") -> {
                    active2FaSecret = clean.removePrefix("2FA_KEY:")
                    Toast.makeText(this, "2FA key copied", Toast.LENGTH_SHORT).show()
                    txtAutoStatus.text = "Captured 2FA Secret Key"
                }
                clean.startsWith("2FA_SUBMIT_CODE:") || clean == "2FA_COMPLETE" -> {
                    twoFaDoneForSession = true
                    txtAutoStatus.text = "2FA Enabled! Saving account..."
                }
                !uid.isNullOrEmpty() && !twoFaDoneForSession && (clean == "IDLE_PAGE" || clean.contains("skip")) -> {
                    if (!webView.url.orEmpty().contains("two_factor")) {
                        webView.loadUrl("https://accountscenter.facebook.com/password_and_security/two_factor")
                        txtAutoStatus.text = "2FA auto started for UID $uid"
                    }
                }
                else -> {
                    txtAutoStatus.text = "[$colANumber] $clean"
                }
            }
        }
    }

    // Character-by-character typing specifically for Number Sheet Phone (Col A) & OTP (Col B)
    private fun typeStringIntoWebView(mode: String, value: String, onComplete: () -> Unit) {
        if (isTypingBusy || value.isEmpty()) return
        isTypingBusy = true
        val escVal = value.replace("'", "\\'")
        val js = """
            (function() {
              var inputs = Array.from(document.querySelectorAll('input')).filter(function(el) {
                return el.offsetParent !== null && el.type !== 'hidden';
              });
              var target = null;
              if ('$mode' === 'phone') {
                target = inputs.find(function(el) {
                  var m = ((el.name || '') + ' ' + (el.placeholder || '') + ' ' + (el.getAttribute('aria-label') || '')).toLowerCase();
                  return el.type === 'tel' || m.indexOf('phone') >= 0 || m.indexOf('mobile') >= 0 || m.indexOf('reg_email') >= 0;
                });
              } else {
                target = inputs.find(function(el) {
                  var m = ((el.name || '') + ' ' + (el.placeholder || '') + ' ' + (el.getAttribute('aria-label') || '')).toLowerCase();
                  return m.indexOf('code') >= 0 || m.indexOf('otp') >= 0 || m.indexOf('pin') >= 0 || el.type === 'text' || el.type === 'tel';
                });
              }
              if (!target) return 'NO_INPUT';
              target.focus();
              var setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
              setter.call(target, '');
              target.dispatchEvent(new Event('input', { bubbles: true }));
              var text = '$escVal';
              var idx = 0;
              var t = setInterval(function() {
                if (idx >= text.length) {
                  clearInterval(t);
                  var btns = Array.from(document.querySelectorAll('button, input[type="submit"], [role="button"]'));
                  for (var i = 0; i < btns.length; i++) {
                    var b = btns[i];
                    if (b.offsetParent === null) continue;
                    var lbl = (b.innerText || b.value || '').trim().toLowerCase();
                    if (lbl === 'next' || lbl === 'continue' || lbl === 'confirm') {
                      b.click();
                      break;
                    }
                  }
                  return;
                }
                var ch = text.charAt(idx);
                target.dispatchEvent(new KeyboardEvent('keydown', { key: ch, bubbles: true }));
                setter.call(target, text.slice(0, idx + 1));
                target.dispatchEvent(new Event('input', { bubbles: true }));
                target.dispatchEvent(new KeyboardEvent('keyup', { key: ch, bubbles: true }));
                idx++;
              }, 38);
              return 'TYPING';
            })();
        """.trimIndent()
        webView.evaluateJavascript(js) { _ ->
            handler.postDelayed({
                isTypingBusy = false
                onComplete()
            }, (value.length * 42L) + 180L)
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
            if (item.optString("status", "pending") != "done") return item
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
        val cur = prefs.getString("telegram_id", "@JulianStone07") ?: "@JulianStone07"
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
        txtLogHeader.text = "Collected Accounts (${items.size})"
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
                holder.itemView.findViewById<TextView>(R.id.txtUid).text = "UID: $uid"
                holder.itemView.findViewById<TextView>(R.id.txtPass).text = "Pass: $pass"
                holder.itemView.findViewById<TextView>(R.id.txtTwoFaKey).text =
                    if (twoFa.isNotEmpty()) "2FA Key: $twoFa" else "2FA Key: Pending"

                holder.itemView.findViewById<Button>(R.id.btnCopyUid).setOnClickListener {
                    copyText("Account", "$uid|$pass|$twoFa|$cookies")
                    Toast.makeText(this@MainActivity, "Copied full line", Toast.LENGTH_SHORT).show()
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
