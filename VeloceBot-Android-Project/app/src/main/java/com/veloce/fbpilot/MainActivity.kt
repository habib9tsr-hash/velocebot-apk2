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

    private var desktopMode = false
    private val prefsName = "velocebot_prefs"
    private val handler = Handler(Looper.getMainLooper())
    private var autoRunning = false
    private var isTypingBusy = false
    private var active2FaSecret = ""
    private var twoFaSubmittedAtMs = 0L
    private var twoFaDoneForSession = false
    private var activeMirrorUrl = "https://m.facebook.com/reg/"
    private var lastSheetPollMs = 0L
    private var last2FaNavMs = 0L

    private val mobileUa = "Mozilla/5.0 (Linux; Android 13; SM-G991B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    private val desktopUa = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    private val firstNames = listOf("Ayesha", "Nusrat", "Farhana", "Sadia", "Mehjabin", "Sabina", "Tanvir", "Rafiul")
    private val surnames = listOf("Chowdhury", "Jahan", "Rahman", "Akter", "Karim", "Islam", "Ahmed", "Hossain")

    private var activeFirstName = firstNames.first()
    private var activeSurname = surnames.first()
    private var activeAge = "26"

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
        val tg = prefs.getString("telegram_id", "@JulianStone07") ?: "@JulianStone07"
        txtTelegramOwner.text = "Telegram: $tg"
        update2FaButtonDisplay()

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
        val input = EditText(this).apply {
            hint = "Paste 2FA Secret Key (e.g. T7D3 GPDJ QIFJ UC6S)"
            setText(active2FaSecret)
        }
        AlertDialog.Builder(this)
            .setTitle("2FA Key -> Code Generator")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Generate & Fill") { _, _ ->
                val clean = extractBase32FromText(input.text.toString().trim())
                if (clean.length < 16) {
                    Toast.makeText(this, "Enter 16+ char 2FA Base32 key (not SMS OTP)", Toast.LENGTH_SHORT).show()
                } else {
                    saveActive2FaSecret(clean)
                    val code = computeTotp(clean)
                    copyText("2FA Code", code)
                    fillCodeIntoPage(code, andSubmit = true)
                    txtAutoStatus.text = "2FA Code $code generated & filled"
                    Toast.makeText(this, "2FA Code: $code copied!", Toast.LENGTH_SHORT).show()
                }
            }
            .show()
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
            // 1) Try scanning current page text first (if QR/Copy key screen is open)
            webView.evaluateJavascript("(document.body && document.body.innerText) || ''") { pageText ->
                val pageKey = extractBase32FromText(pageText ?: "")
                if (pageKey.length >= 16) {
                    saveActive2FaSecret(pageKey)
                } else {
                    // 2) Try Android clipboard (e.g. if user tapped Facebook's "Copy key")
                    val clipKey = extractBase32FromText(readClipboardText())
                    if (clipKey.length >= 16) {
                        saveActive2FaSecret(clipKey)
                    }
                }
                if (active2FaSecret.isNotEmpty()) {
                    val code = computeTotp(active2FaSecret)
                    copyText("2FA Code", code)
                    fillCodeIntoPage(code, andSubmit = true)
                    update2FaButtonDisplay()
                    txtAutoStatus.text = "2FA Code $code generated from key"
                    Toast.makeText(this, "2FA Code: $code copied!", Toast.LENGTH_SHORT).show()
                } else {
                    showManual2FaGeneratorDialog()
                }
            }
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
        clearActive2FaSecret()
        activeFirstName = firstNames.random()
        activeSurname = surnames.random()
        activeAge = (23..33).random().toString()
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
        update2FaButtonDisplay()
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
            twoFaSubmittedAtMs = 0L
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
        val escOtp = colBOtp.replace("'", "\\'")
        val totpCodeNow = if (active2FaSecret.isNotEmpty()) computeTotp(active2FaSecret) else ""
        val escTotp = totpCodeNow.replace("'", "\\'")
        val cooldownMs = if (manualTrigger) 0 else 1200

        val js = """
            (function() {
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
              // Strictly separated from 2FA app code!
              if ((bodyText.indexOf('confirmation code') >= 0 ||
                   bodyText.indexOf('confirm your account') >= 0 ||
                   bodyText.indexOf('5-digit code') >= 0) &&
                  bodyText.indexOf('authentication app') < 0 &&
                  bodyText.indexOf('6-digit code') < 0) {
                var otpBox = inputs.find(function(el) {
                  var m = norm((el.name || '') + ' ' + (el.placeholder || '') + ' ' + (el.getAttribute('aria-label') || ''));
                  return m.indexOf('code') >= 0 || m.indexOf('otp') >= 0 || m.indexOf('pin') >= 0 || el.type === 'text' || el.type === 'tel' || el.type === 'number';
                });
                if (otpBox) {
                  if ('$escOtp'.length >= 4 && digitsOnly(otpBox.value) === digitsOnly('$escOtp')) {
                    if (!canRunStep('otp_next_' + '$escOtp', 1500)) return 'WAIT_OTP_NEXT';
                    clickByLabels(['next', 'continue', 'confirm'], 80);
                    return 'OTP_SUBMITTED';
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

              // 14) "Enter your phone number" / "What's your mobile number?" -> Type Col A Number then Next
              if ((bodyText.indexOf('mobile number') >= 0 || bodyText.indexOf('phone number') >= 0) &&
                  bodyText.indexOf('confirmation code') < 0 &&
                  bodyText.indexOf('confirm your mobile') < 0) {
                var phoneEl = inputs.find(function(el) {
                  var m = norm((el.name || '') + ' ' + (el.placeholder || '') + ' ' + (el.getAttribute('aria-label') || ''));
                  return el.type === 'tel' || el.type === 'text' || m.indexOf('mobile') >= 0 || m.indexOf('phone') >= 0;
                });
                if (phoneEl) {
                  if ('$escPhone'.length >= 5 && digitsOnly(phoneEl.value) === digitsOnly('$escPhone')) {
                    if (!canRunStep('phone_next_' + '$escPhone', 1300)) return 'WAIT_PHONE_NEXT';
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
                clean == "NEED_TYPE_PHONE" -> {
                    if (colANumber.isNotEmpty()) {
                        typeStringIntoWebView("phone", colANumber) {
                            txtAutoStatus.text = "Typed Col A Number: $colANumber"
                        }
                    } else {
                        txtAutoStatus.text = "Add phone number in Sheet Col A!"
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
                        // In Auto Mode, go back 1 screen to "Instructions for setup" to capture the key automatically
                        txtAutoStatus.text = "Fetching 2FA key from previous step..."
                        webView.evaluateJavascript(
                            "(function(){var bs=Array.from(document.querySelectorAll('button,[role=button],a'));for(var i=0;i<bs.length;i++){var b=bs[i];var l=(b.getAttribute('aria-label')||b.innerText||'').trim().toLowerCase();var r=b.getBoundingClientRect();if(l==='back'||l.indexOf('back')>=0||(r.top>0&&r.top<400&&r.left<160&&r.width>10&&r.width<=70&&r.height<=70)){b.click();return 'BACK';}}return 'NO_BACK';})();",
                            null
                        )
                    }
                }
                clean.startsWith("2FA_SUBMIT_CODE:") -> {
                    twoFaSubmittedAtMs = System.currentTimeMillis()
                    txtAutoStatus.text = "Verifying 2FA Code..."
                }
                clean == "2FA_COMPLETE" -> {
                    twoFaDoneForSession = true
                    txtAutoStatus.text = "2FA Enabled! Saving account..."
                }
                clean == "SKIPPED_NOTIF" ||
                    (!uid.isNullOrEmpty() && !twoFaDoneForSession && (clean == "IDLE_PAGE" || clean.startsWith("LOGIN_INFO"))) -> {
                    val curUrl = webView.url.orEmpty()
                    val now = System.currentTimeMillis()
                    if (twoFaSubmittedAtMs > 0L && now - twoFaSubmittedAtMs > 3500L && !curUrl.contains("enter_code")) {
                        twoFaDoneForSession = true
                        txtAutoStatus.text = "2FA Verified! Saving account..."
                    } else if (!curUrl.contains("accountscenter.facebook.com") && now - last2FaNavMs > 4500L) {
                        last2FaNavMs = now
                        webView.loadUrl("https://accountscenter.facebook.com/password_and_security/two_factor")
                        txtAutoStatus.text = "Starting 2FA Auto for UID $uid..."
                    }
                }
                else -> {
                    val now = System.currentTimeMillis()
                    if (twoFaSubmittedAtMs > 0L && active2FaSecret.isNotEmpty() &&
                        now - twoFaSubmittedAtMs > 4000L &&
                        clean != "WAIT_2FA_VERIFY" && clean != "NEED_2FA_KEY_GO_BACK"
                    ) {
                        twoFaDoneForSession = true
                        txtAutoStatus.text = "2FA Verified! Saving account..."
                    } else {
                        txtAutoStatus.text = if (colANumber.isNotEmpty()) "[$colANumber] $clean" else clean
                    }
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
              function isVisible(el) {
                if (!el) return false;
                var r = el.getBoundingClientRect();
                return r.width > 6 && r.height > 6 && el.getAttribute('aria-hidden') !== 'true';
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
                return el.type !== 'hidden' && isVisible(el);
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
                  return m.indexOf('code') >= 0 || m.indexOf('otp') >= 0 || m.indexOf('pin') >= 0 || el.type === 'text' || el.type === 'tel' || el.type === 'number';
                }) || inputs[0];
              }
              if (!target) return 'NO_INPUT';
              target.focus();
              if (target._valueTracker) { target._valueTracker.setValue(''); }
              var setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
              setter.call(target, '');
              target.dispatchEvent(new Event('input', { bubbles: true }));
              var text = '$escVal';
              var idx = 0;
              var t = setInterval(function() {
                if (idx >= text.length) {
                  clearInterval(t);
                  target.dispatchEvent(new Event('change', { bubbles: true }));
                  setTimeout(function() {
                    var btns = Array.from(document.querySelectorAll('button, [role="button"], input[type="submit"], [data-bloks-name]'));
                    for (var i = 0; i < btns.length; i++) {
                      var b = btns[i];
                      if (!isVisible(b)) continue;
                      var lbl = (b.innerText || b.value || b.getAttribute('aria-label') || '').replace(/\s+/g, ' ').trim().toLowerCase();
                      if (lbl === 'next' || lbl === 'continue' || lbl === 'confirm') {
                        fireClick(b);
                        break;
                      }
                    }
                  }, 180);
                  return;
                }
                var ch = text.charAt(idx);
                if (target._valueTracker) { target._valueTracker.setValue(text.slice(0, idx)); }
                target.dispatchEvent(new KeyboardEvent('keydown', { key: ch, bubbles: true }));
                setter.call(target, text.slice(0, idx + 1));
                target.dispatchEvent(new Event('input', { bubbles: true }));
                target.dispatchEvent(new KeyboardEvent('keyup', { key: ch, bubbles: true }));
                idx++;
              }, 36);
              return 'TYPING';
            })();
        """.trimIndent()
        webView.evaluateJavascript(js) { _ ->
            handler.postDelayed({
                isTypingBusy = false
                onComplete()
            }, (value.length * 40L) + 340L)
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
