package com.mastain.survey.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Intent
import android.location.Location
import android.net.Uri
import android.os.Bundle
import android.widget.*
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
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

    private fun screen(title: String, isHome: Boolean = false) {
        home = isHome
        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(32), dp(16), dp(32)) }
        setContentView(ScrollView(this).apply { addView(box) })
        text(title).textSize = 22f
    }
    private fun text(s: String) = TextView(this).also { it.text = s; it.setPadding(0, dp(8), 0, dp(4)); box.addView(it) }
    private fun button(s: String, f: () -> Unit) = Button(this).also { it.text = s; it.isAllCaps = false; it.setOnClickListener { f() }; box.addView(it) }
    private fun edit(h: String, v: String = "", type: Int = 1) = EditText(this).also { it.hint = h; it.inputType = type; it.setText(v); box.addView(it) }
    private fun check(s: String, on: Boolean) = CheckBox(this).also { it.text = s; it.isChecked = on; box.addView(it) }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        visit = b?.getString("visit")?.let { JSONObject(it) }
        outlet = b?.getString("outlet")?.let { JSONObject(it) }
        if (getS("token", "").isEmpty()) login() else { dashboard(); sync() }
    }
    override fun onSaveInstanceState(b: Bundle) {
        super.onSaveInstanceState(b)
        b.putString("visit", visit?.toString()); b.putString("outlet", outlet?.toString())
    }
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (home || getS("token", "").isEmpty()) finish()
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
        val url = edit(tr("Server address (https://…)", "सर्वर पता (https://…)"), getS("server", ""))
        val id = edit(tr("User ID", "यूज़र आईडी"), getS("userid", ""))
        val pw = edit(tr("Password", "पासवर्ड"), "", 129)
        fun server() = url.text.toString().trim().trimEnd('/')
        button(tr("Sign in", "साइन इन")) {
            if (!server().startsWith("https://")) return@button toast("https://…")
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
        if (getS("role", "") == "admin") button(tr("Admin dashboard", "एडमिन डैशबोर्ड")) { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(getS("server", "")))) }
        language { dashboard() }
        button(tr("Sign out", "साइन आउट")) { putS("token", ""); login() }
        text(tr("My visits", "मेरी विज़िट"))
        mine.keys().asSequence().map { mine.getJSONObject(it) }.sortedByDescending { it.getLong("at") }.take(30).forEach { text(fmtIst("dd/MM hh:mm a", it.getLong("at")) + "  " + it.optJSONObject("snapshot")?.optString("name")) }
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

    @SuppressLint("MissingPermission")
    private fun locate() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != 0) return requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), 1)
        toast(tr("Getting location…", "लोकेशन ली जा रही है…"))
        LocationServices.getFusedLocationProviderClient(this).getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null).addOnSuccessListener { l ->
            if (l == null) toast(tr("Turn on location and try again", "लोकेशन चालू करके दोबारा करें")) else nearby(l)
        }
    }
    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(c, p, r)
        if (c == 1 && r.firstOrNull() == 0) locate()
    }

    private fun nearby(l: Location) {
        screen(tr("Nearby outlets", "पास के आउटलेट"))
        val radius = load("config").optDouble("radius", 30.0)
        val all = load("outlets"); val out = FloatArray(1)
        all.keys().asSequence().map { all.getJSONObject(it) }.map { o -> Location.distanceBetween(l.latitude, l.longitude, o.getDouble("lat"), o.getDouble("lng"), out); o to out[0] }
            .filter { it.second <= radius }.sortedBy { it.second }.forEach { (o, m) -> button("${o.optString("name")} (${m.toInt()} m)") { form(o, l) } }
        button(tr("+ New outlet", "+ नया आउटलेट")) { form(JSONObject().put("id", UUID.randomUUID().toString()).put("lat", l.latitude).put("lng", l.longitude), l) }
    }

    private fun form(o: JSONObject, l: Location) {
        val cfg = load("config")
        if (!cfg.has("types")) return toast(tr("Sync once with internet first", "पहले इंटरनेट से एक बार सिंक करें"))
        screen(tr("Outlet details", "आउटलेट की जानकारी"))
        text("Lat %.6f   Long %.6f".format(o.getDouble("lat"), o.getDouble("lng")))
        val name = edit(tr("Outlet name", "आउटलेट का नाम"), o.optString("name"))
        val types = arr(cfg.getJSONArray("types"))
        val type = Spinner(this).also { it.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, types); it.setSelection(maxOf(0, types.indexOf(o.optString("type")))); box.addView(it) }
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
        v.put("at", System.currentTimeMillis()).put("time_verified", data.getBooleanExtra("verified", false))
        synchronized(this) {
            val p = load("pending")
            for ((kind, item) in listOf("outlets" to o, "visits" to v)) p.put(kind, (p.optJSONObject(kind) ?: JSONObject()).put(item.getString("id"), item))
            store("pending", p)
            store("outlets", load("outlets").put(o.getString("id"), o))
            store("visits", load("visits").put(v.getString("id"), v))
        }
        visit = null; outlet = null
        val milk = o.getJSONArray("milk").let { a -> List(a.length()) { a.getJSONObject(it).let { m -> "${m.getString("brand")} ${m.getString("litres")} L" } }.joinToString(", ") }
        val msg = "Outlet: ${o.getString("name")}\nContact: ${o.getString("contact")}\nMilk: ${milk.ifEmpty { "No" }}\nDairy: ${o.getString("dairy").ifEmpty { "No" }}"
        fun share() = startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, photo).putExtra(Intent.EXTRA_TEXT, msg).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), tr("Share", "शेयर करें")))
        screen(tr("Visit saved", "विज़िट सेव हुई"))
        text(msg)
        button(tr("Share", "शेयर करें")) { share() }
        button(tr("Done", "पूरा हुआ")) { dashboard(); sync() }
    }
}
