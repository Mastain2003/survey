package com.mastain.survey.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.provider.MediaStore
import android.content.ContentValues
import android.webkit.*
import com.google.android.gms.location.*
import com.google.android.gms.common.api.ResolvableApiException
import android.content.Intent
import android.location.Location
import android.net.Uri
import android.os.Bundle
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlin.concurrent.thread

class SurveyActivity : BaseActivity() {
    private lateinit var box: LinearLayout
    private var home = true
    private var visit: JSONObject? = null
    private var outlet: JSONObject? = null

    private fun file(n: String) = File(filesDir, "$n.json")
    private fun load(n: String) = if (file(n).exists()) JSONObject(file(n).readText()) else JSONObject()
    private fun store(n: String, o: JSONObject) { val t = File(filesDir, "$n.tmp"); t.writeText(o.toString()); t.renameTo(file(n)) }
    private fun arr(a: JSONArray?) = List(a?.length() ?: 0) { a!!.getString(it) }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private val navy = Color.parseColor("#14244A"); private val teal = Color.parseColor("#00897B")
    private var ask = false
    private fun shape(fill: Int, line: Int = fill) = GradientDrawable().apply { setColor(fill); cornerRadius = dp(12).toFloat(); setStroke(dp(1), line) }
    private fun put(v: android.view.View) { box.addView(v, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(6), 0, dp(6)) }) }
    private fun screen(title: String, isHome: Boolean = false) {
        home = isHome; ask = false; stopLive()
        window.statusBarColor = navy
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#EEF2F7")); fitsSystemWindows = true }
        root.addView(TextView(this).apply { text = title; textSize = 21f; setTextColor(Color.WHITE); setBackgroundColor(navy); setPadding(dp(18), dp(18), dp(18), dp(18)) }, LinearLayout.LayoutParams(-1, -2))
        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(32)) }
        root.addView(ScrollView(this).apply { addView(box) })
        setContentView(root)
    }
    private fun text(s: String) = TextView(this).also { it.text = s; it.textSize = 16f; it.setTextColor(navy); it.setPadding(dp(14), dp(12), dp(14), dp(12)); it.background = shape(Color.WHITE); put(it) }
    private fun button(s: String, main: Boolean = true, f: () -> Unit) = Button(this).also { it.text = s; it.isAllCaps = false; it.textSize = 16f; it.setTextColor(if (main) Color.WHITE else navy); it.background = if (main) shape(teal) else shape(Color.WHITE, teal); it.setOnClickListener { f() }; put(it) }
    private fun edit(h: String, v: String = "", type: Int = 1) = EditText(this).also { it.hint = h; it.inputType = type; it.setText(v); it.setPadding(dp(14), dp(14), dp(14), dp(14)); it.background = shape(Color.WHITE, Color.parseColor("#B8C4D6")); put(it) }
    private fun check(s: String, on: Boolean) = CheckBox(this).also { it.text = s; it.isChecked = on; it.setTextColor(navy); it.setPadding(dp(8), dp(10), dp(8), dp(10)); put(it) }

    override fun onCreate(b: Bundle?) {
        setTheme(androidx.appcompat.R.style.Theme_AppCompat_Light_NoActionBar)
        super.onCreate(b)
        visit = b?.getString("visit")?.let { JSONObject(it) }
        outlet = b?.getString("outlet")?.let { JSONObject(it) }
        if (getS("token", "").isEmpty()) login() else { dashboard(); sync(); ensureLocation {} }
    }
    override fun onSaveInstanceState(b: Bundle) {
        super.onSaveInstanceState(b)
        b.putString("visit", visit?.toString()); b.putString("outlet", outlet?.toString())
    }
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (home || getS("token", "").isEmpty()) finish()
        else if (!ask) dashboard()
        else AlertDialog.Builder(this).setMessage(tr("Leave this screen?", "यह स्क्रीन छोड़ें?"))
            .setPositiveButton(tr("Yes", "हाँ")) { _, _ -> dashboard() }.setNegativeButton(tr("No", "नहीं"), null).show()
    }

    // Call only from a background thread
    private fun call(path: String, body: JSONObject? = null): String {
        val c = URL(getS("server", "") + "/api/" + path).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 30000
        c.setRequestProperty("Authorization", "Bearer " + getS("token", ""))
        if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body.toString().toByteArray()) } }
        if (c.responseCode == 401) { putS("token", ""); runOnUiThread { login() } }
        if (c.responseCode != 200) throw Exception(c.errorStream?.bufferedReader()?.readText() ?: "Error ${c.responseCode}")
        return c.inputStream.bufferedReader().readText()
    }

    private fun login() {
        screen("Mastain Survey", true)
        box.addView(ImageView(this).apply { setImageResource(R.drawable.brand_logo) }, LinearLayout.LayoutParams(-1, dp(120)))
        val id = edit(tr("User ID", "यूज़र आईडी"), getS("userid", ""))
        val pw = edit(tr("Password", "पासवर्ड"), "", 129)
        check(tr("Show password", "पासवर्ड दिखाएँ"), false).setOnCheckedChangeListener { _, on -> pw.inputType = if (on) 145 else 129; pw.setSelection(pw.text.length) }
        fun server() = getString(R.string.server_url).trim().trimEnd('/').let { if (it.contains("CHANGE-ME")) getS("server", "") else it }
        button(tr("Sign in", "साइन इन")) {
            if (!server().startsWith("https://")) return@button toast("Server address is not set in server.xml")
            putS("server", server())
            val body = JSONObject().put("userid", id.text.toString().trim()).put("password", pw.text.toString())
            thread {
                try {
                    val r = JSONObject(call("login", body))
                    if (getS("userid", "") != body.getString("userid")) { file("visits").delete() }
                    putS("userid", body.getString("userid")); putS("name", r.getString("name")); putS("role", r.getString("role")); putS("token", r.getString("token"))
                    runOnUiThread { dashboard(); sync() }
                } catch (e: Exception) { runOnUiThread { toast(e.message ?: "Error") } }
            }
        }
        button(tr("Forgot password", "पासवर्ड भूल गए")) { if (server().startsWith("https://")) startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(server()))) }
        language { login() }
    }
    private fun language(redraw: () -> Unit) = button(if (Lang.hi) "English" else "हिन्दी") { Lang.hi = !Lang.hi; putS("lang", if (Lang.hi) "hi" else "en"); redraw() }

    private fun dashboard() {
        screen("Mastain Survey", true)
        val mine = load("visits")
        text("${getS("name", "")}\n" + tr("Visits waiting to sync: ", "सिंक बाकी विज़िट: ") + (load("pending").optJSONObject("visits")?.length() ?: 0))
        button(tr("Create Visit", "नई विज़िट")) { locate() }
        button(tr("Sync now", "अभी सिंक करें")) { sync(true) }
        if (getS("role", "") == "admin") button(tr("Admin dashboard", "एडमिन डैशबोर्ड")) { admin() }
        language { dashboard() }
        button(tr("Sign out", "साइन आउट")) { putS("token", ""); login() }
        text(tr("My visits", "मेरी विज़िट"))
        mine.keys().asSequence().map { mine.getJSONObject(it) }.sortedByDescending { it.getLong("at") }.take(30).forEach { v -> button(fmtIst("dd/MM hh:mm a", v.getLong("at")) + "  •  " + v.optJSONObject("snapshot")?.optString("name") + "  ›", false) { details(v) } }
    }

    private var syncing = false
    private fun sync(tell: Boolean = false) {
        if (syncing) return
        syncing = true
        thread {
            var msg = tr("Synced", "सिंक हो गया")
            try {
                store("config", JSONObject(call("config")))
                for (kind in listOf("outlets", "visits")) while (true) {
                    val part = synchronized(this) { val m = load("pending").optJSONObject(kind) ?: JSONObject(); m.keys().asSequence().take(20).map { m.getJSONObject(it) }.toList() }
                    if (part.isEmpty()) break
                    call("sync", JSONObject().put(kind, JSONArray(part)))
                    synchronized(this) {
                        val p = load("pending"); val m = p.getJSONObject(kind)
                        part.forEach { if (m.optJSONObject(it.getString("id"))?.toString() == it.toString()) m.remove(it.getString("id")) }
                        store("pending", p)
                    }
                }
                val all = load("outlets")
                var at = getS("at", "0"); var last = getS("lastId", "")
                if (all.length() == 0) { at = "0"; last = "" }
                while (true) {
                    val r = JSONArray(call("outlets?at=$at&id=$last"))
                    val waiting = load("pending").optJSONObject("outlets")
                    for (i in 0 until r.length()) {
                        val o = r.getJSONObject(i)
                        at = o.getLong("synced_at").toString(); last = o.getString("id")
                        if (waiting?.has(last) != true) all.put(last, o.put("milk", JSONArray(o.optString("milk", "[]"))))
                    }
                    if (r.length() < 1000) break
                }
                store("outlets", all); putS("at", at); putS("lastId", last)
            } catch (e: Exception) { msg = tr("Not synced. Will try later.", "सिंक नहीं हुआ। बाद में होगा।") }
            runOnUiThread { syncing = false; if (tell) toast(msg); if (home && getS("token", "").isNotEmpty()) dashboard() }
        }
    }

    private var live: LocationCallback? = null
    private var onNearby = false
    private var after: () -> Unit = {}
    private fun request() = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3000).build()
    private fun ensureLocation(then: () -> Unit) {
        after = then
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != 0) return requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 1)
        LocationServices.getSettingsClient(this).checkLocationSettings(LocationSettingsRequest.Builder().addLocationRequest(request()).build())
            .addOnSuccessListener { then() }
            .addOnFailureListener { if (it is ResolvableApiException) it.startResolutionForResult(this, 3) else toast(tr("Turn on location", "लोकेशन चालू करें")) }
    }
    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(c, p, r)
        if (c != 1) return
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == 0) ensureLocation(after)
        else AlertDialog.Builder(this).setMessage(tr("Allow precise location to create visits", "विज़िट के लिए सटीक लोकेशन की अनुमति दें"))
            .setPositiveButton(tr("Open settings", "सेटिंग्स खोलें")) { _, _ -> startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }.show()
    }
    private fun locate() = ensureLocation { nearby() }
    private fun stopLive() { live?.let { LocationServices.getFusedLocationProviderClient(this).removeLocationUpdates(it) }; live = null; onNearby = false }
    override fun onPause() { super.onPause(); val n = onNearby; stopLive(); onNearby = n }
    override fun onResume() { super.onResume(); if (onNearby && live == null) nearby() }

    @SuppressLint("MissingPermission")
    private fun nearby() {
        screen(tr("Nearby outlets", "पास के आउटलेट"))
        onNearby = true
        val list = text(tr("Getting location…", "लोकेशन ली जा रही है…"))
        val main = box
        val items = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        main.addView(items)
        live = object : LocationCallback() {
            override fun onLocationResult(res: LocationResult) {
                val l = res.lastLocation ?: return
                val radius = load("config").optDouble("radius", 30.0)
                val all = load("outlets"); val out = FloatArray(1)
                val near = all.keys().asSequence().map { all.getJSONObject(it) }.map { o -> Location.distanceBetween(l.latitude, l.longitude, o.getDouble("lat"), o.getDouble("lng"), out); o to out[0] }
                    .filter { it.second <= radius }.sortedBy { it.second }.toList()
                list.text = tr("Outlets found: ", "आउटलेट मिले: ") + near.size + "  (GPS ±${l.accuracy.toInt()} m)"
                items.removeAllViews(); box = items
                near.forEach { (o, m) -> button("${o.optString("name")}  •  ${m.toInt()} m", false) { form(o, l) } }
                button(tr("+ New outlet", "+ नया आउटलेट")) { form(JSONObject().put("id", UUID.randomUUID().toString()).put("lat", l.latitude).put("lng", l.longitude), l) }
                box = main
            }
        }.also { LocationServices.getFusedLocationProviderClient(this).requestLocationUpdates(request(), it, Looper.getMainLooper()) }
    }

    private fun summary(o: JSONObject): String {
        val a = o.optJSONArray("milk") ?: JSONArray()
        val milk = List(a.length()) { a.getJSONObject(it).let { m -> "${m.getString("brand")} ${m.getString("litres")} L" } }.joinToString(", ")
        return listOf("Outlet: ${o.optString("name")}", "Contact: ${o.optString("contact")}", if (milk.isEmpty()) "" else "Milk: $milk",
            o.optString("dairy").let { if (it.isEmpty()) "" else "Dairy products: $it" }).filter { it.isNotEmpty() }.joinToString("\n")
    }
    private fun share(photo: Uri, msg: String) = startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, photo).putExtra(Intent.EXTRA_TEXT, msg).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), tr("Share", "शेयर करें")))

    private fun details(v: JSONObject) {
        val o = v.optJSONObject("snapshot") ?: return
        screen(tr("Visit details", "विज़िट की जानकारी"))
        val photo = v.optString("photo").takeIf { it.isNotEmpty() }?.let { Uri.parse(it) }
        if (photo != null) put(ImageView(this).apply { setImageURI(photo); adjustViewBounds = true })
        text(fmtIst("dd/MM/yyyy hh:mm a", v.getLong("at")) + "\n" + summary(o) + "\nType: ${o.optString("type")}\nOwner: ${o.optString("owner")}\nCooler: ${if (o.optInt("cooler") == 1) "Yes" else "No"}\nRemarks: ${v.optString("remarks")}\nLocation: ${v.optDouble("lat")}, ${v.optDouble("lng")}")
        if (photo != null) button(tr("Share", "शेयर करें")) { share(photo, summary(o)) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun admin() {
        screen(tr("Admin dashboard", "एडमिन डैशबोर्ड"))
        val server = getS("server", "")
        val web = WebView(this)
        web.settings.javaScriptEnabled = true; web.settings.domStorageEnabled = true
        web.webChromeClient = WebChromeClient()
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(w: WebView, r: WebResourceRequest) = r.url.host != Uri.parse(server).host
            override fun onPageFinished(w: WebView, url: String) {
                val t = JSONObject.quote(getS("token", ""))
                w.evaluateJavascript("if(localStorage.t!==$t){localStorage.t=$t;location.reload()}", null)
            }
        }
        web.addJavascriptInterface(object {
            @JavascriptInterface fun save(data: String) {
                if (android.os.Build.VERSION.SDK_INT < 29) return runOnUiThread { toast("Excel download needs Android 10 or newer") }
                val values = ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, "mastain-visits.xlsx") }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
                contentResolver.openOutputStream(uri)?.use { it.write(android.util.Base64.decode(data, 0)) }
                runOnUiThread { toast(tr("Excel saved in Downloads", "एक्सेल Downloads में सेव हुई")) }
            }
        }, "Android")
        (box.parent as ScrollView).apply { isFillViewport = true }
        box.addView(web, LinearLayout.LayoutParams(-1, resources.displayMetrics.heightPixels - dp(130)))
        web.loadUrl(server)
    }

    private fun form(o: JSONObject, l: Location) {
        val cfg = load("config")
        if (!cfg.has("types")) return toast(tr("Sync once with internet first", "पहले इंटरनेट से एक बार सिंक करें"))
        screen(tr("Outlet details", "आउटलेट की जानकारी"))
        ask = true
        text("Lat %.6f   Long %.6f".format(o.getDouble("lat"), o.getDouble("lng")))
        val name = edit(tr("Outlet name", "आउटलेट का नाम"), o.optString("name"))
        val types = listOf(tr("Select outlet type", "आउटलेट का प्रकार चुनें")) + arr(cfg.getJSONArray("types"))
        val type = Spinner(this).also { it.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, types); it.setSelection(maxOf(0, types.indexOf(o.optString("type")))); it.background = shape(Color.WHITE, Color.parseColor("#B8C4D6")); it.setPadding(dp(6), dp(8), dp(6), dp(8)); put(it) }
        val owner = edit(tr("Owner name", "मालिक का नाम"), o.optString("owner"))
        val phone = edit(tr("Contact number", "संपर्क नंबर"), o.optString("contact"), 3)
        val sellsMilk = check(tr("Sells milk", "दूध बेचते हैं"), o.optInt("sells_milk") == 1)
        val old = o.optJSONArray("milk") ?: JSONArray()
        val qty = (0 until old.length()).associate { old.getJSONObject(it).let { m -> m.getString("brand") to m.getString("litres") } }
        val rows = (arr(cfg.getJSONArray("brands")) + qty.keys).distinct().map { b -> Triple(b, check(b, b in qty), edit(tr("Litres per day", "लीटर प्रति दिन"), qty[b] ?: "", 8194)) }
        fun show() = rows.forEach { (_, c, e) -> c.visibility = if (sellsMilk.isChecked) 0 else 8; e.visibility = if (sellsMilk.isChecked && c.isChecked) 0 else 8 }
        sellsMilk.setOnClickListener { show() }; rows.forEach { it.second.setOnClickListener { show() } }; show()
        val sellsDairy = check(tr("Sells dairy products", "डेयरी उत्पाद बेचते हैं"), o.optInt("sells_dairy") == 1)
        val dairy = edit(tr("Which products", "कौन से उत्पाद"), o.optString("dairy"))
        val cooler = check(tr("Has fridge / Visi cooler", "फ्रिज / विज़ी कूलर है"), o.optInt("cooler") == 1)
        val remarks = edit(tr("Remarks (optional)", "टिप्पणी (वैकल्पिक)"))
        button(tr("Take photo", "फोटो लें")) {
            val milk = if (sellsMilk.isChecked) rows.filter { it.second.isChecked } else emptyList()
            if (name.text.isBlank() || milk.any { it.third.text.isBlank() }) return@button toast(tr("Enter outlet name and litres", "आउटलेट का नाम और लीटर भरें"))
            if (type.selectedItemPosition == 0) return@button toast(tr("Select outlet type", "आउटलेट का प्रकार चुनें"))
            val now = System.currentTimeMillis()
            val saved = JSONObject(o.toString()).put("name", name.text.toString().trim()).put("type", type.selectedItem).put("owner", owner.text.toString()).put("contact", phone.text.toString())
                .put("sells_milk", if (sellsMilk.isChecked) 1 else 0).put("milk", JSONArray(milk.map { JSONObject().put("brand", it.first).put("litres", it.third.text.toString()) }))
                .put("sells_dairy", if (sellsDairy.isChecked) 1 else 0).put("dairy", if (sellsDairy.isChecked) dairy.text.toString() else "").put("cooler", if (cooler.isChecked) 1 else 0)
                .put("changed_at", now).put("changed_by", getS("name", ""))
            outlet = saved
            visit = JSONObject().put("id", UUID.randomUUID().toString()).put("outlet_id", saved.getString("id")).put("lat", l.latitude).put("lng", l.longitude).put("remarks", remarks.text.toString()).put("snapshot", saved)
            startActivityForResult(Intent(this, MainActivity::class.java).putStringArrayListExtra("survey", arrayListOf("Outlet: ${saved.getString("name")}", "Salesman: ${getS("name", "")}")), 2)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val v = visit ?: return
        val o = outlet ?: return
        val photo = data?.data
        if (requestCode != 2 || resultCode != RESULT_OK || photo == null) return
        v.put("photo", photo.toString()).put("at", System.currentTimeMillis()).put("time_verified", data.getBooleanExtra("verified", false))
        synchronized(this) {
            val p = load("pending")
            for ((kind, item) in listOf("outlets" to o, "visits" to v)) p.put(kind, (p.optJSONObject(kind) ?: JSONObject()).put(item.getString("id"), item))
            store("pending", p)
            store("outlets", load("outlets").put(o.getString("id"), o))
            store("visits", load("visits").put(v.getString("id"), v))
        }
        visit = null; outlet = null
        val msg = summary(o)
        screen(tr("Visit saved", "विज़िट सेव हुई"))
        text(msg)
        button(tr("Share", "शेयर करें")) { share(photo, msg) }
        button(tr("Done", "पूरा हुआ")) { dashboard(); sync() }
    }
}
