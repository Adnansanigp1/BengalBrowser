package com.tiger.browser

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.Manifest
import android.app.Dialog
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.webkit.MimeTypeMap
import androidx.core.content.ContextCompat
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.graphics.BitmapFactory
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.provider.MediaStore
import android.util.Base64
import android.view.Window
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.ViewOutlineProvider
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.widget.doAfterTextChanged
import java.text.SimpleDateFormat
import java.util.Locale
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.webkit.*
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import android.os.Message
import android.app.role.RoleManager
import android.provider.Settings
import java.io.ByteArrayInputStream
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject

class Tab(val web: WebView, val incognito: Boolean) {
    var title = "নতুন ট্যাব"
    var desktop = false
    var defaultUa: String? = null
}

/** Bottom-bar icons drawn by hand: 0 home, 1 bookmark, 2 desktop site, 3 tabs(count), 4 menu */
class IconView(ctx: Context, private val kind: Int) : View(ctx) {
    var count = 1
    var active = false
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val s = minOf(width, height) * 0.20f
        p.color = if (active) 0xFFE8630A.toInt() else 0xFFE8E8EE.toInt(); p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.16f
        when (kind) {
            0 -> {
                val a = Path()
                a.moveTo(cx - s, cy - 0.1f * s); a.lineTo(cx, cy - s); a.lineTo(cx + s, cy - 0.1f * s)
                a.moveTo(cx - 0.75f * s, cy - 0.35f * s); a.lineTo(cx - 0.75f * s, cy + s)
                a.lineTo(cx + 0.75f * s, cy + s); a.lineTo(cx + 0.75f * s, cy - 0.35f * s)
                a.moveTo(cx - 0.25f * s, cy + s); a.lineTo(cx - 0.25f * s, cy + 0.2f * s)
                a.lineTo(cx + 0.25f * s, cy + 0.2f * s); a.lineTo(cx + 0.25f * s, cy + s)
                c.drawPath(a, p)
            }
            1 -> {
                val a = Path()
                a.moveTo(cx - 0.6f * s, cy - s); a.lineTo(cx + 0.6f * s, cy - s); a.lineTo(cx + 0.6f * s, cy + s)
                a.lineTo(cx, cy + 0.5f * s); a.lineTo(cx - 0.6f * s, cy + s); a.close()
                c.drawPath(a, p)
            }
            2 -> {
                c.drawRoundRect(RectF(cx - 1.15f * s, cy - 0.95f * s, cx + 1.15f * s, cy + 0.6f * s), 0.2f * s, 0.2f * s, p)
                c.drawLine(cx, cy + 0.6f * s, cx, cy + 1.0f * s, p)
                c.drawLine(cx - 0.55f * s, cy + 1.0f * s, cx + 0.55f * s, cy + 1.0f * s, p)
            }
            3 -> {
                c.drawRoundRect(RectF(cx - s, cy - s, cx + s, cy + s), 0.3f * s, 0.3f * s, p)
                p.style = Paint.Style.FILL; p.textAlign = Paint.Align.CENTER; p.textSize = s * 1.05f
                c.drawText(count.toString(), cx, cy + s * 0.37f, p)
            }
            else -> {
                p.style = Paint.Style.FILL
                for (i in -1..1) c.drawCircle(cx, cy + i * 0.62f * s, 0.15f * s * 1.3f, p)
            }
        }
    }
}

class MainActivity : AppCompatActivity() {
    private val HOME = "file:///android_asset/home.html"
    private val tabs = mutableListOf<Tab>()
    private var cur: Tab? = null
    private lateinit var holder: FrameLayout
    private lateinit var tabIcon: IconView
    private lateinit var deskIcon: IconView
    private lateinit var progress: ProgressBar
    private lateinit var netBanner: TextView
    private var wasOffline = false
    private var netHide: Runnable? = null
    private lateinit var swipe: SwipeRefreshLayout
    private lateinit var urlBar: LinearLayout
    private lateinit var urlEdit: EditText
    private lateinit var focusHolder: View
    private var fullUrl = ""
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private val fileChooser = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val cb = fileCallback
        fileCallback = null
        cb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res.resultCode, res.data))
    }
    private val roleLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { _ -> }
    private var permAction: ((Boolean) -> Unit)? = null
    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val a = permAction
        permAction = null
        a?.invoke(res.values.all { it })
    }
    private var captureUri: Uri? = null
    private val captureLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val cb = fileCallback
        val uri = captureUri
        fileCallback = null; captureUri = null
        cb?.onReceiveValue(if (res.resultCode == RESULT_OK && uri != null) arrayOf(uri) else null)
    }
    private lateinit var overlay: FrameLayout
    private var overlayMode = 0            // 0 none, 1 tabs, 2 downloads
    private val thumbs = HashMap<Tab, Bitmap>()
    private var incMode = false
    private var tabQuery = ""
    private lateinit var gridBox: LinearLayout
    private var dlQuery = ""
    private lateinit var dlBox: LinearLayout
    private lateinit var dlStorage: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val dlTick = object : Runnable {
        override fun run() { if (overlayMode == 2) { renderDlList(); handler.postDelayed(this, 2000) } }
    }
    private val LIGHT = 0xFFE8E8EE.toInt()
    private val GRAY = 0xFF9A9CA8.toInt()
    private val BLUE = 0xFFB9C6FF.toInt()
    private fun lp(w: Int, h: Int, wt: Float = 0f) = LinearLayout.LayoutParams(w, h, wt)
    private fun rounded(color: Int, r: Int) = GradientDrawable().apply { cornerRadius = dp(r).toFloat(); setColor(color) }
    private val prefs by lazy { getSharedPreferences("tiger", MODE_PRIVATE) }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun isHome(u: String?) = u == null || u.startsWith("file:///android_asset")

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        supportActionBar?.hide()
        window.statusBarColor = 0xFF101218.toInt()
        window.navigationBarColor = 0xFF101218.toInt()
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val root = FrameLayout(this).apply {
            fitsSystemWindows = true; setBackgroundColor(0xFF101218.toInt())
        }
        val main = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; isFocusable = true; isFocusableInTouchMode = true }
        focusHolder = main
        holder = FrameLayout(this)
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xFF101218.toInt())
        }
        fun add(kind: Int, onClick: (View) -> Unit): IconView {
            val v = IconView(this, kind)
            v.setOnClickListener { onClick(it) }
            bar.addView(v, LinearLayout.LayoutParams(0, dp(56), 1f))
            return v
        }
        add(0) { cur?.web?.loadUrl(HOME) }
        add(1) { showList("⭐ বুকমার্ক", "bm", true) }
        deskIcon = add(2) { toggleDesktop() }
        tabIcon = add(3) { showSwitcher() }
        add(4) { showMenu(it) }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; isIndeterminate = false; visibility = View.GONE
            progressTintList = ColorStateList.valueOf(0xFFE8630A.toInt())
            progressBackgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
        }
        val content = FrameLayout(this)
        swipe = SwipeRefreshLayout(this).apply {
            setColorSchemeColors(0xFFE8630A.toInt())
            setProgressBackgroundColorSchemeColor(0xFF2E313B.toInt())
            // pull-to-refresh only when the page is scrolled to the very top
            setOnChildScrollUpCallback { _, _ -> (cur?.web?.scrollY ?: 0) > 0 }
            setOnRefreshListener {
                cur?.web?.reload()
                postDelayed({ isRefreshing = false }, 8000)
            }
        }
        swipe.addView(holder, ViewGroup.LayoutParams(-1, -1))
        content.addView(swipe, FrameLayout.LayoutParams(-1, -1))
        content.addView(progress, FrameLayout.LayoutParams(-1, dp(3), Gravity.TOP))
        urlEdit = EditText(this).apply {
            hint = "সার্চ করুন বা URL লিখুন"; setSingleLine(); textSize = 16f
            setTextColor(LIGHT); setHintTextColor(GRAY); background = null
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            setPadding(dp(20), 0, dp(6), 0)
            setOnFocusChangeListener { _, focused ->
                if (focused) { setText(fullUrl); post { selectAll() } }
                else setText(displayUrl(fullUrl))
            }
            setOnEditorActionListener { _, _, _ ->
                val target = toUrl(text.toString())
                fullUrl = target
                releaseUrlFocus()
                cur?.web?.loadUrl(target)
                true
            }
        }
        val pill = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; background = rounded(0xFF2E313B.toInt(), 26) }
        pill.addView(urlEdit, lp(0, -1, 1f))
        pill.addView(TextView(this).apply {
            text = "⟳"; textSize = 20f; setTextColor(LIGHT); gravity = Gravity.CENTER
            setPadding(dp(14), 0, dp(16), 0); setOnClickListener { cur?.web?.reload() }
        }, lp(-2, -1))
        urlBar = LinearLayout(this).apply {
            visibility = View.GONE; setBackgroundColor(0xFF101218.toInt()); setPadding(dp(10), dp(6), dp(10), dp(8))
        }
        urlBar.addView(pill, lp(-1, dp(48)))
        netBanner = TextView(this).apply {
            visibility = View.GONE; gravity = Gravity.CENTER; textSize = 13f
            setTextColor(Color.WHITE); typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        main.addView(netBanner, LinearLayout.LayoutParams(-1, -2))
        main.addView(urlBar, LinearLayout.LayoutParams(-1, -2))
        main.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        main.addView(bar, LinearLayout.LayoutParams(-1, -2))
        overlay = FrameLayout(this).apply {
            visibility = View.GONE; isClickable = true; setBackgroundColor(0xFF101218.toInt())
        }
        root.addView(main, FrameLayout.LayoutParams(-1, -1))
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (overlayMode != 0) { hideOverlay(); return }
                if (urlEdit.hasFocus()) { releaseUrlFocus(); return }
                val w = cur?.web
                if (w != null && w.canGoBack()) w.goBack()
                else if (tabs.size > 1) closeTab(cur!!)
                else { isEnabled = false; onBackPressedDispatcher.onBackPressed() }
            }
        })
        ContextCompat.registerReceiver(this, dlDone, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), ContextCompat.RECEIVER_EXPORTED)
        newTab(false, urlFromIntent(intent) ?: HOME)
        startNetworkWatch()
        window.decorView.post { if (intent?.action == Intent.ACTION_MAIN) maybeAskDefaultBrowser() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        urlFromIntent(intent)?.let { newTab(false, it) }
    }

    /** Sends the last-used sites (from history) to the home page tiles. */
    private fun pushHome(w: WebView, inc: Boolean) {
        val arr = JSONArray()
        if (!inc) {
            val seen = HashSet<String>()
            for (h in getHist()) {
                val host = try { Uri.parse(h.second).host?.removePrefix("www.") } catch (e: Exception) { null } ?: continue
                if (seen.add(host)) {
                    arr.put(JSONObject().put("h", host).put("u", h.second))
                    if (arr.length() >= 8) break
                }
            }
        }
        val hist = JSONArray()
        if (!inc) for (h in getHist().take(150)) hist.put(JSONObject().put("t", h.first).put("u", h.second))
        w.evaluateJavascript("setHome(" + arr.toString() + "," + inc + "," + hist.toString() + ")", null)
    }

    // ================= Downloads -> phone's public Downloads folder =================
    private var pendingDl: (() -> Unit)? = null

    private fun ensureStorage(go: () -> Unit) {
        if (Build.VERSION.SDK_INT <= 28 &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingDl = go
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 77)
        } else go()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 77) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) pendingDl?.invoke()
            else toast("স্টোরেজের অনুমতি ছাড়া ডাউনলোড হবে না")
            pendingDl = null
        }
    }

    private fun startDownload(u: String, ua: String?, cd: String?, mime: String?, isImage: Boolean) {
        askNotif { startDownloadNow(u, ua, cd, mime, isImage) }
    }

    private fun startDownloadNow(u: String, ua: String?, cd: String?, mime: String?, isImage: Boolean) {
        if (u.startsWith("blob:")) { toast("এই ধরনের (blob) ডাউনলোড এখনো সাপোর্ট করে না"); return }
        if (u.startsWith("data:")) {
            val m = u.substringBefore(",").removePrefix("data:").substringBefore(";")
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(m) ?: "bin"
            val name = "tiger_" + System.currentTimeMillis() + "." + ext
            ensureStorage { saveDataUrl(u, name) }
            return
        }
        var name = URLUtil.guessFileName(u, cd, mime)
        if (isImage && name.endsWith(".bin")) name = name.dropLast(4) + ".jpg"
        val finalName = name
        ensureStorage {
            try {
                val req = DownloadManager.Request(Uri.parse(u)).setTitle(finalName).setDescription("Bengal Browser")
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, finalName)
                    .setAllowedOverMetered(true).setAllowedOverRoaming(true)
                if (mime != null) req.setMimeType(mime)
                if (ua != null) req.addRequestHeader("User-Agent", ua)
                CookieManager.getInstance().getCookie(u)?.let { req.addRequestHeader("Cookie", it) }
                (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
                toast("ডাউনলোড শুরু: $finalName")
            } catch (e: Exception) { toast("ডাউনলোড শুরু করা যায়নি") }
        }
    }

    private fun saveDataUrl(dataUrl: String, name: String) {
        Thread {
            val ok = try {
                val header = dataUrl.substringBefore(",")
                val body = dataUrl.substringAfter(",")
                val bytes = if (header.contains(";base64")) Base64.decode(body, Base64.DEFAULT) else Uri.decode(body).toByteArray()
                val mime = header.removePrefix("data:").substringBefore(";").ifBlank { "application/octet-stream" }
                writeToDownloads(name, mime, bytes)
            } catch (e: Exception) { false }
            runOnUiThread { toast(if (ok) "সেভ হয়েছে: $name (Downloads ফোল্ডার)" else "ডাউনলোড করা যায়নি") }
        }.start()
    }

    private fun writeToDownloads(name: String, mime: String, bytes: ByteArray): Boolean {
        if (Build.VERSION.SDK_INT >= 29) {
            val cv = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: return false
            return contentResolver.openOutputStream(uri)?.use { it.write(bytes) } != null
        }
        if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) return false
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
        File(dir, name).writeBytes(bytes)
        return true
    }

    private fun openFileManager() {
        try { startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) }
        catch (e: Exception) { toast("ফাইল ম্যানেজার খোলা যায়নি") }
    }

    private val dlDone = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val id = i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1)
            val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            try {
                dm.query(DownloadManager.Query().setFilterById(id)).use { q ->
                    if (q.moveToFirst()) {
                        val st = q.getInt(q.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                        val title = q.getString(q.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)) ?: "ফাইল"
                        if (st == DownloadManager.STATUS_SUCCESSFUL) toast("ডাউনলোড সম্পূর্ণ: $title\nDownloads ফোল্ডারে সেভ হয়েছে")
                        else if (st == DownloadManager.STATUS_FAILED) toast("ডাউনলোড ব্যর্থ: $title")
                    }
                }
            } catch (e: Exception) {}
            if (overlayMode == 2) renderDlList()
        }
    }

    override fun onDestroy() {
        try { unregisterReceiver(dlDone) } catch (e: Exception) {}
        try { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(netCallback) } catch (e: Exception) {}
        super.onDestroy()
    }

    // ================= Image long-press menu =================
    private fun onImageLongPress(w: WebView): Boolean {
        val r = w.hitTestResult
        if (r.type != WebView.HitTestResult.IMAGE_TYPE && r.type != WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) return false
        val url = r.extra ?: return false
        showImageSheet(url, w.title ?: "")
        return true
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()

    private fun loadBitmap(url: String, cb: (Bitmap?) -> Unit) {
        val ua = cur?.web?.settings?.userAgentString ?: ""
        val cookie = CookieManager.getInstance().getCookie(url)
        Thread {
            val bmp = try {
                if (url.startsWith("data:")) {
                    val b = Base64.decode(url.substringAfter(","), Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(b, 0, b.size)
                } else {
                    val c = URL(url).openConnection() as HttpURLConnection
                    c.connectTimeout = 10000; c.readTimeout = 15000
                    c.setRequestProperty("User-Agent", ua)
                    if (cookie != null) c.setRequestProperty("Cookie", cookie)
                    c.inputStream.use { BitmapFactory.decodeStream(it) }
                }
            } catch (e: Exception) { null }
            runOnUiThread { cb(bmp) }
        }.start()
    }

    private fun withBitmap(url: String, block: (Bitmap) -> Unit) {
        toast("ছবি লোড হচ্ছে…")
        loadBitmap(url) { if (it == null) toast("ছবি লোড করা যায়নি") else block(it) }
    }

    private fun cacheUri(bmp: Bitmap): Uri {
        val dir = File(cacheDir, "images").apply { mkdirs() }
        val f = File(dir, "tiger_image.png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return FileProvider.getUriForFile(this, "$packageName.fileprovider", f)
    }

    private fun copyImage(bmp: Bitmap) {
        val clip = ClipData.newUri(contentResolver, "ছবি", cacheUri(bmp))
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
        toast("ছবি কপি হয়েছে")
    }

    private fun shareImage(bmp: Bitmap) {
        val uri = cacheUri(bmp)
        val i = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = ClipData.newRawUri("", uri)
        startActivity(Intent.createChooser(i, "ছবি শেয়ার করুন"))
    }

    private fun downloadImage(url: String) {
        startDownload(url, cur?.web?.settings?.userAgentString, null, null, true)
    }

    private fun previewImage(url: String) {
        val d = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val iv = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER; setBackgroundColor(Color.BLACK)
            setOnClickListener { d.dismiss() }
        }
        d.setContentView(iv); d.show()
        loadBitmap(url) { b -> if (b != null) iv.setImageBitmap(b) else { toast("ছবি লোড করা যায়নি"); d.dismiss() } }
    }

    private fun searchWithLens(url: String) {
        if (url.startsWith("data:")) { toast("এই ছবি Lens-এ পাঠানো যাবে না"); return }
        newTab(cur?.incognito == true, "https://lens.google.com/uploadbyurl?url=" + Uri.encode(url))
    }

    private fun showImageSheet(url: String, title: String) {
        val d = Dialog(this)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = rounded(0xFF35373F.toInt(), 28) }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(22), dp(22), dp(22), dp(18)) }
        val thumb = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(Color.WHITE) }
        head.addView(thumb, lp(dp(84), dp(84)))
        val label = title.ifBlank { try { Uri.parse(url).lastPathSegment ?: "ছবি" } catch (e: Exception) { "ছবি" } }
        head.addView(TextView(this).apply {
            text = label; textSize = 16f; setTextColor(LIGHT); maxLines = 3
            ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(dp(18), 0, 0, 0)
        }, lp(0, -2, 1f))
        box.addView(head)
        box.addView(View(this).apply { setBackgroundColor(0xFF4A4D58.toInt()) }, lp(-1, dp(1)))
        fun item(text: String, act: () -> Unit) = TextView(this).apply {
            this.text = text; textSize = 18f; setTextColor(LIGHT); setPadding(dp(24), dp(18), dp(24), dp(18))
            setOnClickListener { d.dismiss(); act() }
        }
        box.addView(item("নতুন ট্যাবে ছবি খুলুন") { newTab(cur?.incognito == true, url) })
        box.addView(item("ছবির প্রিভিউ") { previewImage(url) })
        box.addView(item("ছবি কপি করুন") { withBitmap(url) { copyImage(it) } })
        box.addView(item("ছবি ডাউনলোড করুন") { downloadImage(url) })
        box.addView(item("Google Lens দিয়ে ছবি সার্চ করুন") { searchWithLens(url) })
        box.addView(item("ছবি শেয়ার করুন") { withBitmap(url) { shareImage(it) } })
        d.setContentView(box)
        d.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout((resources.displayMetrics.widthPixels * 0.88).toInt(), -2)
            setDimAmount(0.6f)
        }
        d.show()
        loadBitmap(url) { b -> if (b != null && d.isShowing) thumb.setImageBitmap(b) }
    }

    // ================= Runtime permissions =================
    private fun askPermissions(perms: List<String>, done: (Boolean) -> Unit) {
        val missing = perms.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) { done(true); return }
        permAction = done
        permLauncher.launch(missing.toTypedArray())
    }

    /** Android 13+: ask for notification permission before the first download (needed for download notifications). */
    private fun askNotif(go: () -> Unit) {
        if (Build.VERSION.SDK_INT >= 33) askPermissions(listOf(Manifest.permission.POST_NOTIFICATIONS)) { go() } else go()
    }

    private fun launchCapture(video: Boolean) {
        try {
            val dir = File(cacheDir, "images").apply { mkdirs() }
            val f = File(dir, if (video) "capture.mp4" else "capture.jpg")
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", f)
            captureUri = uri
            val i = Intent(if (video) MediaStore.ACTION_VIDEO_CAPTURE else MediaStore.ACTION_IMAGE_CAPTURE)
                .putExtra(MediaStore.EXTRA_OUTPUT, uri)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            captureLauncher.launch(i)
        } catch (e: Exception) {
            fileCallback?.onReceiveValue(null); fileCallback = null
            toast("ক্যামেরা খোলা যায়নি")
        }
    }

    @Suppress("DEPRECATION")
    private fun streamOf(i: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)

    /** Link / html file / shared text that another app sent to Bengal Browser. */
    private fun urlFromIntent(i: Intent?): String? {
        if (i == null) return null
        when (i.action) {
            Intent.ACTION_VIEW -> {
                val s = i.data?.toString() ?: return null
                return if (s.startsWith("http") || s.startsWith("file:") || s.startsWith("content:")) s else null
            }
            Intent.ACTION_SEND -> {
                streamOf(i)?.let { return it.toString() }
                val t = i.getStringExtra(Intent.EXTRA_TEXT)?.trim() ?: return null
                if (t.isEmpty()) return null
                val m = Regex("https?://\\S+").find(t)
                return if (m != null) m.value else toUrl(t)
            }
        }
        return null
    }

    // ================= Default browser =================
    private fun isDefaultBrowser(): Boolean {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = getSystemService(RoleManager::class.java)
            return rm.isRoleAvailable(RoleManager.ROLE_BROWSER) && rm.isRoleHeld(RoleManager.ROLE_BROWSER)
        }
        val ri = packageManager.resolveActivity(Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com")), PackageManager.MATCH_DEFAULT_ONLY)
        return ri?.activityInfo?.packageName == packageName
    }

    private fun requestDefaultBrowser() {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val rm = getSystemService(RoleManager::class.java)
                if (rm.isRoleAvailable(RoleManager.ROLE_BROWSER)) {
                    roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_BROWSER)); return
                }
            }
            startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
        } catch (e: Exception) { toast("সেটিংস খোলা যায়নি") }
    }

    /** Asks (at most 3 times, only on a normal app start) whether to make Bengal Browser the default browser. */
    private fun maybeAskDefaultBrowser() {
        if (isDefaultBrowser()) return
        val asked = prefs.getInt("ask_default_count", 0)
        if (asked >= 3 || prefs.getBoolean("ask_default_never", false)) return
        prefs.edit().putInt("ask_default_count", asked + 1).apply()
        AlertDialog.Builder(this).setTitle("ডিফল্ট ব্রাউজার")
            .setMessage("অন্য অ্যাপের লিংকে চাপলে সরাসরি Bengal Browser-এ খুলতে, একে ডিফল্ট ব্রাউজার করবেন?")
            .setPositiveButton("হ্যাঁ, করুন") { _, _ -> requestDefaultBrowser() }
            .setNegativeButton("পরে", null)
            .setNeutralButton("আর জিজ্ঞেস করবেন না") { _, _ -> prefs.edit().putBoolean("ask_default_never", true).apply() }
            .show()
    }

    // ================= Internet connection banner =================
    private fun isOnline(): Boolean {
        return try {
            val cm = getSystemService(ConnectivityManager::class.java)
            val nw = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(nw) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (e: Exception) { true }
    }

    private fun showNetBanner(offline: Boolean) {
        netHide?.let { handler.removeCallbacks(it) }
        netBanner.text = if (offline) "No Internet Connection" else "Back Internet"
        netBanner.setBackgroundColor(if (offline) 0xFFC62828.toInt() else 0xFF2E7D32.toInt())
        netBanner.visibility = View.VISIBLE
        if (offline) {
            wasOffline = true
        } else {
            wasOffline = false
            val r = Runnable { netBanner.visibility = View.GONE }
            netHide = r
            handler.postDelayed(r, 2500)
        }
    }

    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            runOnUiThread { if (wasOffline) showNetBanner(false) }
        }
        override fun onLost(network: Network) {
            // small delay: Wi-Fi -> mobile data switches report "lost" then "available"
            handler.postDelayed({ if (!isOnline()) showNetBanner(true) }, 600)
        }
    }

    private fun startNetworkWatch() {
        if (!isOnline()) showNetBanner(true)
        try {
            getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(netCallback)
        } catch (e: Exception) {}
    }

    private fun cleanUa(ua: String): String =
        ua.replace("; wv", "").replace(Regex("Version/\\d+\\.\\d+ "), "")

    // Full screen: hide status bar + navigation bar (swipe from the screen edge shows them for a moment)
    private fun hideSystemBars() {
        val c = WindowInsetsControllerCompat(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun displayUrl(u: String) =
        u.removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')

    private fun releaseUrlFocus() {
        urlEdit.clearFocus()
        focusHolder.requestFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
            .hideSoftInputFromWindow(urlEdit.windowToken, 0)
    }

    private fun updateUrlBar(u: String? = cur?.web?.url) {
        if (u == null || isHome(u)) { urlBar.visibility = View.GONE; return }
        urlBar.visibility = View.VISIBLE
        if (!urlEdit.hasFocus()) { fullUrl = u; urlEdit.setText(displayUrl(u)) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun newTab(incognito: Boolean, url: String = HOME, load: Boolean = true): Tab {
        val w = WebView(this)
        val t = Tab(w, incognito)
        w.settings.apply {
            javaScriptEnabled = true; domStorageEnabled = true
            builtInZoomControls = true; displayZoomControls = false
            loadWithOverviewMode = true; useWideViewPort = true
            mediaPlaybackRequiresUserGesture = false
            if (incognito) cacheMode = WebSettings.LOAD_NO_CACHE
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            allowFileAccess = true      // lets "Open with Bengal Browser" show local .html files
            allowContentAccess = true
        }
        // look like a normal browser (Google rejects the plain "wv" WebView identity)
        val cleaned = cleanUa(w.settings.userAgentString)
        w.settings.userAgentString = cleaned
        t.defaultUa = cleaned
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(w.settings, emptySet())
        }
        CookieManager.getInstance().apply { setAcceptCookie(true); setAcceptThirdPartyCookies(w, true) }
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val sc = r.url.scheme
                if (sc == "tiger") { if (r.url.host == "incognito") newTab(true); return true }
                if (sc == "intent") {
                    try {
                        val i = Intent.parseUri(r.url.toString(), Intent.URI_INTENT_SCHEME)
                        val fb = i.getStringExtra("browser_fallback_url")
                        if (fb != null) { v.loadUrl(fb); return true }
                        i.addCategory(Intent.CATEGORY_BROWSABLE); i.component = null; i.selector = null
                        startActivity(i)
                    } catch (e: Exception) {}
                    return true
                }
                if (sc == "http" || sc == "https" || sc == "file" || sc == "about") return false
                try { startActivity(Intent(Intent.ACTION_VIEW, r.url)) } catch (e: Exception) {}
                return true
            }
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                val u = r.url
                if (u.host == "bengal.local" && u.path == "/suggest") {
                    val q = u.getQueryParameter("q") ?: ""
                    val body = try {
                        val c = URL("https://suggestqueries.google.com/complete/search?client=firefox&hl=" +
                            Locale.getDefault().language + "&q=" + Uri.encode(q)).openConnection() as HttpURLConnection
                        c.connectTimeout = 4000; c.readTimeout = 4000
                        c.inputStream.bufferedReader().use { it.readText() }
                    } catch (e: Exception) { JSONArray().put(q).put(JSONArray()).toString() }
                    return WebResourceResponse("application/json", "UTF-8", 200, "OK",
                        mapOf("Access-Control-Allow-Origin" to "*"), ByteArrayInputStream(body.toByteArray()))
                }
                return null
            }
            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                if (!r.isForMainFrame) return
                val html = "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'></head>" +
                    "<body style='background:#101218;color:#e8e8ee;font-family:sans-serif;padding:32px'>" +
                    "<h2>পেজ লোড করা যায়নি</h2><p>" + e.description + "</p></body></html>"
                v.loadDataWithBaseURL(r.url.toString(), html, "text/html", "UTF-8", r.url.toString())
            }
            override fun doUpdateVisitedHistory(v: WebView, url: String, isReload: Boolean) {
                if (t === cur) updateUrlBar(url)
                if (t.desktop && !isHome(url)) v.evaluateJavascript(DESKTOP_JS, null)
            }
            override fun onPageCommitVisible(v: WebView, url: String) {
                if (t.desktop && !isHome(url)) v.evaluateJavascript(DESKTOP_JS, null)
            }
            override fun onPageStarted(v: WebView, u: String, f: Bitmap?) {
                if (t === cur) updateUrlBar(u)
                if (t === cur && !isHome(u)) { progress.visibility = View.VISIBLE; progress.progress = 5 }
            }
            override fun onPageFinished(v: WebView, u: String) {
                if (t === cur) { progress.visibility = View.GONE; swipe.isRefreshing = false; updateUrlBar(u) }
                t.title = if (isHome(u)) "নতুন ট্যাব" else (v.title ?: u)
                if (!incognito && !isHome(u)) addHistory(t.title, u)
                if (t.desktop && !isHome(u)) v.evaluateJavascript(DESKTOP_JS, null)
                if (isHome(u)) pushHome(v, incognito)
            }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                val host = try { Uri.parse(origin).host } catch (e: Exception) { null } ?: origin
                AlertDialog.Builder(this@MainActivity).setTitle("অনুমতি দরকার")
                    .setMessage("$host আপনার লোকেশন জানতে চায়। অনুমতি দেবেন?")
                    .setPositiveButton("অনুমতি দিন") { _, _ ->
                        askPermissions(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) { _ ->
                            val ok = ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                                ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                            callback.invoke(origin, ok, false)
                        }
                    }
                    .setNegativeButton("না") { _, _ -> callback.invoke(origin, false, false) }
                    .setOnCancelListener { callback.invoke(origin, false, false) }
                    .show()
            }
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                val popup = newTab(cur?.incognito == true, HOME, false)
                val transport = resultMsg.obj as WebView.WebViewTransport
                transport.webView = popup.web
                resultMsg.sendToTarget()
                return true
            }
            override fun onCloseWindow(window: WebView) {
                tabs.firstOrNull { it.web === window }?.let { closeTab(it) }
            }
            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread {
                    val need = mutableListOf<String>()
                    val grant = mutableListOf<String>()
                    var cam = false; var mic = false
                    for (r in request.resources) {
                        if (r == PermissionRequest.RESOURCE_VIDEO_CAPTURE) { need.add(Manifest.permission.CAMERA); grant.add(r); cam = true }
                        if (r == PermissionRequest.RESOURCE_AUDIO_CAPTURE) { need.add(Manifest.permission.RECORD_AUDIO); grant.add(r); mic = true }
                    }
                    if (grant.isEmpty()) { request.deny(); return@runOnUiThread }
                    val what = if (cam && mic) "ক্যামেরা ও মাইক্রোফোন" else if (cam) "ক্যামেরা" else "মাইক্রোফোন"
                    val host = request.origin.host ?: "এই সাইট"
                    AlertDialog.Builder(this@MainActivity).setTitle("অনুমতি দরকার")
                        .setMessage("$host আপনার $what ব্যবহার করতে চায়। অনুমতি দেবেন?")
                        .setPositiveButton("অনুমতি দিন") { _, _ ->
                            askPermissions(need) { ok -> if (ok) request.grant(grant.toTypedArray()) else request.deny() }
                        }
                        .setNegativeButton("না") { _, _ -> request.deny() }
                        .setOnCancelListener { request.deny() }
                        .show()
                }
            }
            override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = cb
                val types = p.acceptTypes.joinToString(",")
                if (p.isCaptureEnabled && (types.contains("image") || types.contains("video"))) {
                    val video = types.contains("video") && !types.contains("image")
                    askPermissions(listOf(Manifest.permission.CAMERA)) { ok ->
                        if (ok) launchCapture(video)
                        else { fileCallback?.onReceiveValue(null); fileCallback = null; toast("ক্যামেরার অনুমতি ছাড়া ছবি তোলা যাবে না") }
                    }
                    return true
                }
                return try {
                    fileChooser.launch(p.createIntent()); true
                } catch (e: Exception) {
                    fileCallback = null; toast("ফাইল বাছাই খোলা যায়নি"); false
                }
            }
            override fun onProgressChanged(v: WebView, p: Int) {
                if (t !== cur || isHome(v.url)) return
                if (p >= 100) { progress.visibility = View.GONE; swipe.isRefreshing = false }
                else { progress.visibility = View.VISIBLE; progress.setProgress(maxOf(p, 5), true) }
            }
        }
        w.setOnLongClickListener { onImageLongPress(w) }
        w.setOnTouchListener { _, _ -> if (urlEdit.hasFocus()) releaseUrlFocus(); false }
        w.setDownloadListener { u, ua, cd, mime, _ -> startDownload(u, ua, cd, mime, false) }
        tabs.add(t)
        selectTab(t)
        if (load) w.loadUrl(url)
        return t
    }

    private fun captureThumb(t: Tab) {
        try {
            val w = t.web
            if (!w.isAttachedToWindow || w.width <= 0 || w.height <= 0) return
            val sc = 0.4f
            val h = minOf(w.height.toFloat(), w.width * 1.2f)
            val bmp = Bitmap.createBitmap((w.width * sc).toInt(), (h * sc).toInt(), Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp); c.scale(sc, sc); w.draw(c); thumbs[t] = bmp
        } catch (e: Exception) {}
    }

    private fun selectTab(t: Tab) {
        cur?.let { if (it !== t && tabs.contains(it)) captureThumb(it) }
        cur = t
        holder.removeAllViews(); holder.addView(t.web, FrameLayout.LayoutParams(-1, -1))
        tabIcon.count = tabs.size; tabIcon.invalidate()
        deskIcon.active = t.desktop; deskIcon.invalidate()
        updateUrlBar(t.web.url)
        swipe.isRefreshing = false
        val pr = t.web.progress
        if (pr in 1..99 && !isHome(t.web.url)) { progress.visibility = View.VISIBLE; progress.progress = pr }
        else progress.visibility = View.GONE
    }

    private fun closeTab(t: Tab) {
        val i = tabs.indexOf(t)
        tabs.remove(t); thumbs.remove(t); holder.removeView(t.web)
        if (t.incognito) { t.web.clearCache(true); t.web.clearHistory() }
        t.web.destroy()
        if (tabs.isEmpty()) newTab(false) else selectTab(tabs[maxOf(0, i - 1)])
    }

    private fun toUrl(s: String): String {
        val v = s.trim()
        if (v.isEmpty()) return HOME
        if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(v)) return v
        if (!v.contains(" ") && Regex("^[\\w-]+(\\.[\\w-]+)+(/\\S*)?$").matches(v)) return "https://$v"
        return "https://www.google.com/search?q=" + Uri.encode(v)
    }

    // Desktop site: desktop user agent + forced wide viewport (many sites ignore the UA alone)
    private val DESKTOP_JS = "(function(){try{var m=document.querySelector('meta[name=viewport]');" +
        "if(!m){m=document.createElement('meta');m.name='viewport';(document.head||document.documentElement).appendChild(m)}" +
        "m.setAttribute('content','width=1280,maximum-scale=5,user-scalable=yes');}catch(e){}})()"

    private fun desktopUa(default: String?): String {
        val v = Regex("Chrome/(\\d+)").find(default ?: "")?.groupValues?.get(1) ?: "138"
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$v.0.0.0 Safari/537.36"
    }

    private fun toggleDesktop() {
        val t = cur ?: return
        t.desktop = !t.desktop
        val s = t.web.settings
        s.userAgentString = if (t.desktop) desktopUa(t.defaultUa) else t.defaultUa
        s.useWideViewPort = true
        s.loadWithOverviewMode = true
        s.setSupportZoom(true)
        deskIcon.active = t.desktop; deskIcon.invalidate()
        Toast.makeText(this, if (t.desktop) "ডেস্কটপ সাইট চালু" else "ডেস্কটপ সাইট বন্ধ", Toast.LENGTH_SHORT).show()
        val u = t.web.url
        if (u == null || isHome(u)) return
        t.web.loadUrl(u)   // fresh load so the new user agent is really used
    }

    private fun createShortcut() {
        val t = cur ?: return
        val u = t.web.url
        if (u == null || isHome(u)) {
            Toast.makeText(this, "আগে একটা ওয়েবসাইট খুলুন", Toast.LENGTH_SHORT).show(); return
        }
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(this)) {
            Toast.makeText(this, "এই ফোনে হোম স্ক্রিন শর্টকাট সাপোর্ট নেই", Toast.LENGTH_LONG).show(); return
        }
        val size = 192
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val fav = t.web.favicon
        if (fav != null) {
            p.color = Color.WHITE; c.drawCircle(size / 2f, size / 2f, size / 2f, p)
            c.drawBitmap(Bitmap.createScaledBitmap(fav, 112, 112, true), 40f, 40f, null)
        } else {
            p.color = 0xFFE8630A.toInt(); c.drawCircle(size / 2f, size / 2f, size / 2f, p)
            p.color = Color.WHITE; p.textSize = 108f; p.textAlign = Paint.Align.CENTER
            p.typeface = android.graphics.Typeface.DEFAULT_BOLD
            val host = try { Uri.parse(u).host?.removePrefix("www.") } catch (e: Exception) { null }
            c.drawText((host?.firstOrNull() ?: 'T').uppercase(), size / 2f, size / 2f + 38f, p)
        }
        val launch = Intent(this, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.parse(u))
        val info = ShortcutInfoCompat.Builder(this, "tiger_" + u.hashCode())
            .setShortLabel(t.title.take(24).ifBlank { "Bengal Browser" })
            .setLongLabel(t.title.ifBlank { "Bengal Browser" })
            .setIcon(IconCompat.createWithBitmap(bmp))
            .setIntent(launch).build()
        ShortcutManagerCompat.requestPinShortcut(this, info, null)
    }

    // ---- saved lists: bookmarks "bm", history "hi", downloads "dl" ----
    private fun getList(k: String): MutableList<Pair<String, String>> {
        val a = JSONArray(prefs.getString(k, "[]"))
        return MutableList(a.length()) { val o = a.getJSONObject(it); o.getString("t") to o.getString("u") }
    }
    private fun putList(k: String, l: List<Pair<String, String>>) {
        val a = JSONArray(); l.forEach { a.put(JSONObject().put("t", it.first).put("u", it.second)) }
        prefs.edit().putString(k, a.toString()).apply()
    }
    private fun getHist(): MutableList<Triple<String, String, Long>> {
        val a = JSONArray(prefs.getString("hi", "[]"))
        return MutableList(a.length()) {
            val o = a.getJSONObject(it)
            Triple(o.getString("t"), o.getString("u"), o.optLong("d", System.currentTimeMillis()))
        }
    }
    private fun putHist(l: List<Triple<String, String, Long>>) {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("t", it.first).put("u", it.second).put("d", it.third)) }
        prefs.edit().putString("hi", a.toString()).apply()
    }
    private fun addHistory(t: String, u: String) {
        val l = getHist(); if (l.firstOrNull()?.second == u) return
        l.add(0, Triple(t, u, System.currentTimeMillis())); putHist(l.take(200))
    }
    private fun isBookmarked(): Boolean { val u = cur?.web?.url; return u != null && getList("bm").any { it.second == u } }
    private fun toggleBookmark() {
        val u = cur?.web?.url ?: return
        if (isHome(u)) return
        val l = getList("bm")
        if (l.any { it.second == u }) l.removeAll { it.second == u } else l.add(0, cur!!.title to u)
        putList("bm", l)
    }

    private fun showList(title: String, key: String, openItem: Boolean) {
        val l = getList(key)
        val b = AlertDialog.Builder(this).setTitle(title)
        if (l.isEmpty()) b.setMessage("এখানে কিছু নেই।")
        else b.setItems(l.map { it.first + "\n" + it.second }.toTypedArray()) { _, i -> cur?.web?.loadUrl(l[i].second) }
        if (l.isNotEmpty()) b.setNeutralButton("সব মুছুন") { _, _ -> putList(key, emptyList()) }
        b.setNegativeButton("বন্ধ", null).show()
    }

    // ================= Tab switcher screen =================
    private fun hideOverlay() {
        overlayMode = 0; overlay.visibility = View.GONE; overlay.removeAllViews()
        handler.removeCallbacks(dlTick)
        tabIcon.count = tabs.size; tabIcon.invalidate()
    }

    private fun showSwitcher() {
        cur?.let { captureThumb(it) }
        overlayMode = 1; incMode = cur?.incognito == true; tabQuery = ""
        overlay.removeAllViews()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val top = FrameLayout(this).apply { setPadding(dp(16), dp(14), dp(16), dp(10)) }
        val seg = LinearLayout(this).apply {
            background = rounded(0xFF1E2028.toInt(), 28); setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        fun segBtn(label: String, sel: Boolean, click: () -> Unit) = TextView(this).apply {
            text = label; textSize = 17f; setTextColor(LIGHT); gravity = Gravity.CENTER
            setPadding(dp(24), dp(12), dp(24), dp(12))
            background = rounded(if (sel) 0xFF353845.toInt() else Color.TRANSPARENT, 24)
            setOnClickListener { click() }
        }
        fun renderSeg() {
            seg.removeAllViews()
            seg.addView(segBtn("▢ ${tabs.count { !it.incognito }}", !incMode) { incMode = false; renderSeg(); renderGrid() })
            seg.addView(segBtn("🕶 ${tabs.count { it.incognito }}", incMode) { incMode = true; renderSeg(); renderGrid() })
        }
        renderSeg()
        top.addView(seg, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL))
        top.addView(TextView(this).apply {
            text = "সব বন্ধ"; textSize = 13f; setTextColor(GRAY)
            setPadding(dp(8), dp(12), dp(4), dp(12))
            setOnClickListener {
                tabs.filter { it.incognito == incMode }.toList().forEach { closeTab(it) }
                renderSeg(); renderGrid()
            }
        }, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.CENTER_VERTICAL))
        col.addView(top)

        val search = EditText(this).apply {
            hint = "ট্যাব খুঁজুন"; setSingleLine(); textSize = 16f
            setTextColor(LIGHT); setHintTextColor(GRAY)
            background = rounded(0xFF2E313B.toInt(), 24); setPadding(dp(20), dp(14), dp(20), dp(14))
            doAfterTextChanged { tabQuery = it.toString(); renderGrid() }
        }
        col.addView(search, lp(-1, -2).apply { setMargins(dp(16), dp(6), dp(16), dp(10)) })

        gridBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), 0, dp(8), dp(8)) }
        col.addView(ScrollView(this).apply { addView(gridBox) }, lp(-1, 0, 1f))

        val bottom = FrameLayout(this).apply { setPadding(dp(16), dp(8), dp(16), dp(10)) }
        bottom.addView(TextView(this).apply {
            text = "+"; textSize = 32f; setTextColor(0xFF101218.toInt()); gravity = Gravity.CENTER
            background = rounded(BLUE, 20)
            setOnClickListener { newTab(incMode); hideOverlay() }
        }, FrameLayout.LayoutParams(dp(116), dp(60), Gravity.CENTER_HORIZONTAL))
        val dots = IconView(this, 4)
        dots.setOnClickListener { v ->
            showDarkMenu(v, listOf("নতুন ইনকগনিটো ট্যাব", "সব ট্যাব বন্ধ")) { id ->
                if (id == 0) { newTab(true); hideOverlay() }
                else { tabs.filter { t -> t.incognito == incMode }.toList().forEach { t -> closeTab(t) }; renderSeg(); renderGrid() }
            }
        }
        bottom.addView(dots, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.END or Gravity.CENTER_VERTICAL))
        col.addView(bottom)

        overlay.addView(col, FrameLayout.LayoutParams(-1, -1))
        overlay.visibility = View.VISIBLE
        renderGrid()
    }

    private fun renderGrid() {
        gridBox.removeAllViews()
        val q = tabQuery.trim()
        val list = tabs.filter {
            it.incognito == incMode && (q.isEmpty() || it.title.contains(q, true) || (it.web.url ?: "").contains(q, true))
        }
        if (list.isEmpty()) {
            gridBox.addView(TextView(this).apply { text = "কোনো ট্যাব নেই"; setTextColor(GRAY); setPadding(dp(16), dp(30), dp(16), 0) })
            return
        }
        for (i in list.indices step 2) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val m = { p: LinearLayout.LayoutParams -> p.apply { setMargins(dp(6), dp(6), dp(6), dp(6)) } }
            row.addView(tabCard(list[i]), m(lp(0, -2, 1f)))
            if (i + 1 < list.size) row.addView(tabCard(list[i + 1]), m(lp(0, -2, 1f)))
            else row.addView(View(this), m(lp(0, 1, 1f)))
            gridBox.addView(row)
        }
    }

    private fun tabCard(t: Tab): View {
        val sel = t === cur
        val fg = if (sel) 0xFF101218.toInt() else LIGHT
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(if (sel) BLUE else 0xFF2A2D36.toInt(), 24)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setOnClickListener { selectTab(t); hideOverlay() }
        }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(this).apply {
            text = (t.title.firstOrNull() ?: 'T').uppercase(); gravity = Gravity.CENTER
            setTextColor(Color.WHITE); textSize = 14f; background = rounded(0xFFE8630A.toInt(), 14)
        }, lp(dp(28), dp(28)))
        head.addView(TextView(this).apply {
            text = (if (t.incognito) "🕶 " else "") + t.title
            setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END
            textSize = 15f; setTextColor(fg); setPadding(dp(8), 0, dp(4), 0)
        }, lp(0, -2, 1f))
        head.addView(TextView(this).apply {
            text = "✕"; textSize = 18f; setTextColor(fg); setPadding(dp(8), dp(4), dp(4), dp(4))
            setOnClickListener { closeTab(t); if (overlayMode == 1) { showSwitcherKeep() } }
        })
        c.addView(head)
        val img = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded(0xFF1B1D24.toInt(), 18); clipToOutline = true
            outlineProvider = ViewOutlineProvider.BACKGROUND
            thumbs[t]?.let { setImageBitmap(it) }
        }
        c.addView(img, lp(-1, dp(190)).apply { topMargin = dp(8) })
        return c
    }

    private fun showSwitcherKeep() { val m = incMode; val q = tabQuery; showSwitcher(); incMode = m; tabQuery = q; renderGrid() }

    // ================= History screen =================
    private var hiQuery = ""
    private lateinit var hiBox: LinearLayout

    private fun showHistory() {
        overlayMode = 3; hiQuery = ""
        overlay.removeAllViews()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), dp(14), dp(8), dp(4)) }
        val sb = EditText(this).apply {
            hint = "হিস্ট্রি খুঁজুন"; setSingleLine(); setTextColor(LIGHT); setHintTextColor(GRAY)
            background = rounded(0xFF2E313B.toInt(), 24); setPadding(dp(20), dp(12), dp(20), dp(12))
            visibility = View.GONE
            doAfterTextChanged { hiQuery = it.toString(); renderHistory() }
        }
        fun ib(label: String, click: () -> Unit) = TextView(this).apply {
            text = label; textSize = 20f; setTextColor(LIGHT); setPadding(dp(14), dp(12), dp(14), dp(12))
            setOnClickListener { click() }
        }
        head.addView(TextView(this).apply { text = "হিস্ট্রি"; textSize = 28f; setTextColor(LIGHT) }, lp(0, -2, 1f))
        head.addView(ib("🔍") {
            if (sb.visibility == View.GONE) { sb.visibility = View.VISIBLE; sb.requestFocus() }
            else { sb.visibility = View.GONE; sb.setText("") }
        })
        head.addView(ib("✕") { hideOverlay() })
        col.addView(head)
        col.addView(sb, lp(-1, -2).apply { setMargins(dp(16), dp(4), dp(16), dp(4)) })
        col.addView(TextView(this).apply {
            text = "অন্য অ্যাপ থেকে Bengal Browser-এ খোলা লিংকের হিস্ট্রিও এখানে দেখা যেতে পারে।"
            textSize = 17f; setTextColor(LIGHT); setPadding(dp(20), dp(18), dp(20), dp(10))
        })
        col.addView(TextView(this).apply {
            text = "ব্রাউজিং ডেটা মুছুন…"; textSize = 17f; setTextColor(0xFF8AB4FF.toInt())
            typeface = android.graphics.Typeface.DEFAULT_BOLD; setPadding(dp(20), dp(14), dp(20), dp(18))
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity).setTitle("ব্রাউজিং ডেটা মুছবেন?")
                    .setMessage("সব হিস্ট্রি আর ক্যাশ মুছে যাবে।")
                    .setPositiveButton("মুছুন") { _, _ ->
                        putHist(emptyList()); tabs.forEach { t -> t.web.clearCache(true) }; renderHistory()
                    }
                    .setNegativeButton("বাতিল", null).show()
            }
        })
        col.addView(View(this).apply { setBackgroundColor(0xFF3A3D48.toInt()) }, lp(-1, dp(1)))
        hiBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), 0, dp(8), dp(24)) }
        col.addView(ScrollView(this).apply { addView(hiBox) }, lp(-1, 0, 1f))
        overlay.addView(col, FrameLayout.LayoutParams(-1, -1))
        overlay.visibility = View.VISIBLE
        renderHistory()
    }

    private fun renderHistory() {
        if (overlayMode != 3) return
        hiBox.removeAllViews()
        val q = hiQuery.trim()
        val list = getHist().filter { q.isEmpty() || it.first.contains(q, true) || it.second.contains(q, true) }
        if (list.isEmpty()) {
            hiBox.addView(TextView(this).apply { text = "হিস্ট্রি ফাঁকা"; setTextColor(GRAY); setPadding(dp(4), dp(30), 0, 0) })
            return
        }
        var last = ""
        list.forEach { h ->
            val d = SimpleDateFormat("d MMM, yyyy", Locale("bn", "BD")).format(h.third)
            val label = if (DateUtils.isToday(h.third)) "আজ - $d" else d
            if (label != last) {
                last = label
                hiBox.addView(TextView(this).apply {
                    text = label; textSize = 18f; setTextColor(LIGHT); setPadding(dp(4), dp(26), 0, dp(10))
                })
            }
            hiBox.addView(histRow(h))
        }
    }

    private fun histRow(h: Triple<String, String, Long>): View {
        val host = try { Uri.parse(h.second).host?.removePrefix("www.") } catch (e: Exception) { null } ?: h.second
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(8), 0, dp(8))
            setOnClickListener { hideOverlay(); cur?.web?.loadUrl(h.second) }
        }
        row.addView(FrameLayout(this).apply {
            background = rounded(0xFF1E2028.toInt(), 28)
            addView(TextView(this@MainActivity).apply {
                text = (host.firstOrNull() ?: 'T').uppercase(); setTextColor(Color.WHITE); textSize = 15f
                gravity = Gravity.CENTER; background = rounded(0xFF8E8E93.toInt(), 15)
            }, FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER))
        }, lp(dp(56), dp(56)))
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), 0, dp(8), 0) }
        info.addView(TextView(this).apply {
            text = h.first; textSize = 18f; setTextColor(LIGHT); setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END
        })
        info.addView(TextView(this).apply {
            text = host; textSize = 15f; setTextColor(GRAY); setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END
        })
        row.addView(info, lp(0, -2, 1f))
        row.addView(TextView(this).apply {
            text = "✕"; textSize = 20f; setTextColor(LIGHT); setPadding(dp(14), dp(10), dp(12), dp(10))
            setOnClickListener {
                val l = getHist(); l.removeAll { it.second == h.second && it.third == h.third }
                putHist(l); renderHistory()
            }
        })
        return row
    }

    // ================= Downloads screen =================
    private data class Dl(val id: Long, val name: String, val size: Long, val time: Long, val status: Int, val mime: String?)

    private fun queryDownloads(): List<Dl> {
        val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
        val out = mutableListOf<Dl>()
        try {
            dm.query(DownloadManager.Query()).use { c ->
                while (c.moveToNext()) {
                    fun col(n: String) = c.getColumnIndexOrThrow(n)
                    out.add(Dl(
                        c.getLong(col(DownloadManager.COLUMN_ID)),
                        c.getString(col(DownloadManager.COLUMN_TITLE))?.ifBlank { null } ?: "ফাইল",
                        c.getLong(col(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)).coerceAtLeast(0),
                        c.getLong(col(DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP)),
                        c.getInt(col(DownloadManager.COLUMN_STATUS)),
                        c.getString(col(DownloadManager.COLUMN_MEDIA_TYPE))
                    ))
                }
            }
        } catch (e: Exception) {}
        return out.sortedByDescending { it.time }
    }

    private fun showDownloads() {
        overlayMode = 2; dlQuery = ""
        overlay.removeAllViews()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), dp(14), dp(8), dp(4)) }
        val sb = EditText(this).apply {
            hint = "ডাউনলোড খুঁজুন"; setSingleLine(); setTextColor(LIGHT); setHintTextColor(GRAY)
            background = rounded(0xFF2E313B.toInt(), 24); setPadding(dp(20), dp(12), dp(20), dp(12))
            visibility = View.GONE
            doAfterTextChanged { dlQuery = it.toString(); renderDlList() }
        }
        fun ib(label: String, click: () -> Unit) = TextView(this).apply {
            text = label; textSize = 20f; setTextColor(LIGHT); setPadding(dp(14), dp(12), dp(14), dp(12))
            setOnClickListener { click() }
        }
        head.addView(TextView(this).apply { text = "ডাউনলোড"; textSize = 28f; setTextColor(LIGHT) }, lp(0, -2, 1f))
        head.addView(ib("📂") { openFileManager() })
        head.addView(ib("🔍") {
            if (sb.visibility == View.GONE) { sb.visibility = View.VISIBLE; sb.requestFocus() }
            else { sb.visibility = View.GONE; sb.setText("") }
        })
        head.addView(ib("✕") { hideOverlay() })
        col.addView(head)
        col.addView(sb, lp(-1, -2).apply { setMargins(dp(16), dp(4), dp(16), dp(4)) })
        dlStorage = TextView(this).apply { textSize = 15f; setTextColor(LIGHT); setPadding(dp(20), dp(14), dp(20), dp(14)) }
        col.addView(dlStorage)
        col.addView(View(this).apply { setBackgroundColor(0xFF3A3D48.toInt()) }, lp(-1, dp(1)))
        dlBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), 0, dp(8), dp(24)) }
        col.addView(ScrollView(this).apply { addView(dlBox) }, lp(-1, 0, 1f))
        overlay.addView(col, FrameLayout.LayoutParams(-1, -1))
        overlay.visibility = View.VISIBLE
        renderDlList()
        handler.removeCallbacks(dlTick); handler.postDelayed(dlTick, 2000)
    }

    private fun groupLabel(t: Long): String {
        if (System.currentTimeMillis() - t < 10 * 60 * 1000) return "এইমাত্র"
        val d = SimpleDateFormat("d MMM, yyyy", Locale("bn", "BD")).format(t)
        return if (DateUtils.isToday(t)) "আজ - $d" else d
    }

    private fun renderDlList() {
        if (overlayMode != 2) return
        val all = queryDownloads()
        val used = all.filter { it.status == DownloadManager.STATUS_SUCCESSFUL }.sumOf { it.size }
        val total = try { StatFs(Environment.getExternalStorageDirectory().path).totalBytes } catch (e: Exception) { 0L }
        dlStorage.text = "ব্যবহৃত ${Formatter.formatFileSize(this, used)} / ${Formatter.formatFileSize(this, total)}"
        dlBox.removeAllViews()
        val list = all.filter { dlQuery.isEmpty() || it.name.contains(dlQuery, true) }
        if (list.isEmpty()) {
            dlBox.addView(TextView(this).apply { text = "কোনো ডাউনলোড নেই"; setTextColor(GRAY); setPadding(dp(4), dp(30), 0, 0) })
            return
        }
        var last = ""
        list.forEach { d ->
            val label = groupLabel(d.time)
            if (label != last) {
                last = label
                dlBox.addView(TextView(this).apply {
                    text = label; textSize = 18f; setTextColor(LIGHT); setPadding(dp(4), dp(28), 0, dp(10))
                })
            }
            dlBox.addView(dlRow(d))
        }
    }

    private fun dlRow(d: Dl): View {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(8), 0, dp(8))
            setOnClickListener { openDl(d) }
        }
        row.addView(TextView(this).apply {
            text = "📄"; textSize = 22f; gravity = Gravity.CENTER; background = rounded(0xFF1E2028.toInt(), 28)
        }, lp(dp(56), dp(56)))
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), 0, dp(8), 0) }
        info.addView(TextView(this).apply {
            text = d.name; textSize = 18f; setTextColor(LIGHT); setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        })
        val st = when (d.status) {
            DownloadManager.STATUS_RUNNING -> "ডাউনলোড হচ্ছে"
            DownloadManager.STATUS_PENDING -> "অপেক্ষমাণ"
            DownloadManager.STATUS_PAUSED -> "থেমে আছে"
            DownloadManager.STATUS_FAILED -> "ব্যর্থ"
            else -> ""
        }
        info.addView(TextView(this).apply {
            text = Formatter.formatFileSize(this@MainActivity, d.size) + if (st.isNotEmpty()) " • $st" else ""
            textSize = 15f; setTextColor(GRAY)
        })
        row.addView(info, lp(0, -2, 1f))
        row.addView(TextView(this).apply {
            text = "⋮"; textSize = 22f; setTextColor(LIGHT); setPadding(dp(14), dp(10), dp(10), dp(10))
            setOnClickListener { v ->
                showDarkMenu(v, listOf("খুলুন", "ফোল্ডারে দেখান", "মুছুন")) { id ->
                    when (id) {
                        0 -> openDl(d)
                        1 -> openFileManager()
                        else -> { (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).remove(d.id); renderDlList() }
                    }
                }
            }
        })
        return row
    }

    private fun openDl(d: Dl) {
        val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
        val uri = dm.getUriForDownloadedFile(d.id)
        if (uri == null) { Toast.makeText(this, "ফাইলটা এখনো তৈরি হয়নি", Toast.LENGTH_SHORT).show(); return }
        try {
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, d.mime ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (e: Exception) { Toast.makeText(this, "এই ফাইল খোলার অ্যাপ নেই", Toast.LENGTH_SHORT).show() }
    }

    private fun showMenu(anchor: View) {
        val items = listOf(
            "← Back", "→ Forward", "⟳ Reload",
            if (isBookmarked()) "★ Remove bookmark" else "☆ Add bookmark",
            "New tab", "Incognito tab", "History", "Download manager",
            "Close this tab", "📲 Install & create shortcut", "🌐 Set as default browser"
        )
        showDarkMenu(anchor, items) { id ->
            val w = cur?.web
            when (id) {
                0 -> if (w?.canGoBack() == true) w.goBack()
                1 -> if (w?.canGoForward() == true) w.goForward()
                2 -> w?.reload()
                3 -> toggleBookmark()
                4 -> newTab(false)
                5 -> newTab(true)
                6 -> showHistory()
                7 -> showDownloads()
                8 -> cur?.let { c -> closeTab(c) }
                9 -> createShortcut()
                10 -> if (isDefaultBrowser()) toast("Bengal Browser is already the default browser") else requestDefaultBrowser()
            }
        }
    }

    /** Black popup menu (opens above the anchor when the anchor is near the bottom of the screen). */
    private fun showDarkMenu(anchor: View, items: List<String>, onPick: (Int) -> Unit) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat(); setColor(Color.BLACK); setStroke(dp(1), 0xFF2A2D36.toInt())
            }
            setPadding(0, dp(6), 0, dp(6))
        }
        val scroll = ScrollView(this).apply { addView(box) }
        val pw = PopupWindow(scroll, dp(250), ViewGroup.LayoutParams.WRAP_CONTENT, true)
        pw.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        pw.elevation = dp(10).toFloat()
        items.forEachIndexed { i, s ->
            box.addView(TextView(this).apply {
                text = s; textSize = 16f; setTextColor(Color.WHITE)
                setPadding(dp(20), dp(13), dp(20), dp(13))
                setOnClickListener { pw.dismiss(); onPick(i) }
            }, LinearLayout.LayoutParams(-1, -2))
        }
        box.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val screenH = resources.displayMetrics.heightPixels
        val ph = minOf(box.measuredHeight, screenH - dp(120))
        pw.height = ph
        val loc = IntArray(2); anchor.getLocationOnScreen(loc)
        if (loc[1] + anchor.height + ph < screenH) pw.showAsDropDown(anchor, 0, 0, Gravity.END)
        else pw.showAsDropDown(anchor, 0, -(anchor.height + ph), Gravity.END)
    }
}
