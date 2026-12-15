package com.example.quickuninstaller

import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import rikka.shizuku.Shizuku
import java.lang.reflect.InvocationTargetException
import kotlin.concurrent.thread

class AppItem(val pkg: String, val label: String, val icon: Drawable) {
    var busy = false
    var selected = false
}

class MainActivity : Activity() {

    private val requestCode = 100
    private val all = ArrayList<AppItem>()
    private val shown = ArrayList<AppItem>()
    private var query = ""
    private var loaded = false

    private lateinit var adapter: AppAdapter
    private lateinit var title: TextView
    private lateinit var statusBox: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var statusBtn: Button
    private lateinit var barBox: LinearLayout
    private lateinit var barDelete: Button
    private lateinit var barAll: Button
    private lateinit var barCancel: Button

    private val binderListener = Shizuku.OnBinderReceivedListener { runOnUiThread { refreshState() } }
    private val deadListener = Shizuku.OnBinderDeadListener { runOnUiThread { refreshState() } }
    private val permListener = Shizuku.OnRequestPermissionResultListener { _, _ -> runOnUiThread { refreshState() } }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radiusDp: Int): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadius = dp(radiusDp).toFloat()
        return g
    }

    private fun cellBg(selected: Boolean): GradientDrawable {
        val g = rounded(Color.parseColor(if (selected) "#22304A" else "#1A1C21"), 16)
        if (selected) g.setStroke(dp(2), Color.parseColor("#3B7DDB"))
        return g
    }

    private fun styledButton(text: String, color: String): Button {
        val b = Button(this)
        b.text = text
        b.isAllCaps = false
        b.setTextColor(Color.WHITE)
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        b.minHeight = 0
        b.minimumHeight = 0
        b.background = rounded(Color.parseColor(color), 12)
        return b
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#101114"))
        root.setPadding(dp(10), dp(10), dp(10), 0)

        title = TextView(this)
        title.text = getString(R.string.app_name)
        title.setTextColor(Color.WHITE)
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        title.setTypeface(null, Typeface.BOLD)
        title.setPadding(dp(4), dp(8), dp(4), dp(10))
        root.addView(title)

        statusBox = LinearLayout(this)
        statusBox.orientation = LinearLayout.VERTICAL
        statusBox.background = rounded(Color.parseColor("#1A1C21"), 14)
        statusBox.setPadding(dp(14), dp(14), dp(14), dp(14))
        statusBox.visibility = View.GONE
        statusText = TextView(this)
        statusText.setTextColor(Color.WHITE)
        statusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        statusBtn = styledButton("", "#3B7DDB")
        statusBox.addView(statusText)
        val btnParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46))
        btnParams.topMargin = dp(10)
        statusBox.addView(statusBtn, btnParams)
        val boxParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        boxParams.bottomMargin = dp(10)
        root.addView(statusBox, boxParams)

        val search = EditText(this)
        search.hint = "ابحثي عن تطبيق"
        search.setHintTextColor(Color.parseColor("#888888"))
        search.setTextColor(Color.WHITE)
        search.isSingleLine = true
        search.background = rounded(Color.parseColor("#1D1F24"), 12)
        search.setPadding(dp(14), dp(10), dp(14), dp(10))
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim() ?: ""
                applyFilter()
            }
        })
        val searchParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        searchParams.bottomMargin = dp(4)
        root.addView(search, searchParams)

        val hint = TextView(this)
        hint.text = "اضغطي على التطبيق لتحديده (عدة تطبيقات)، أو على زر حذف لحذفه مباشرة"
        hint.setTextColor(Color.parseColor("#888888"))
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        hint.setPadding(dp(4), dp(2), dp(4), dp(8))
        root.addView(hint)

        val grid = GridView(this)
        grid.numColumns = 3
        grid.horizontalSpacing = dp(8)
        grid.verticalSpacing = dp(8)
        grid.stretchMode = GridView.STRETCH_COLUMN_WIDTH
        grid.clipToPadding = false
        grid.setPadding(0, 0, 0, dp(12))
        adapter = AppAdapter()
        grid.adapter = adapter
        root.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // شريط الإجراءات: يظهر عند تحديد تطبيق أو أكثر
        barBox = LinearLayout(this)
        barBox.orientation = LinearLayout.HORIZONTAL
        barBox.visibility = View.GONE
        barBox.setPadding(0, dp(8), 0, dp(24))
        barDelete = styledButton("", "#D93B3B")
        barAll = styledButton("تحديد الكل", "#3B7DDB")
        barCancel = styledButton("إلغاء", "#4A4F59")
        val p1 = LinearLayout.LayoutParams(0, dp(48), 2f)
        p1.marginEnd = dp(6)
        val p2 = LinearLayout.LayoutParams(0, dp(48), 1.2f)
        p2.marginEnd = dp(6)
        val p3 = LinearLayout.LayoutParams(0, dp(48), 1f)
        barBox.addView(barDelete, p1)
        barBox.addView(barAll, p2)
        barBox.addView(barCancel, p3)
        root.addView(barBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        barDelete.setOnClickListener { deleteItems(shown.filter { it.selected }) }
        barAll.setOnClickListener {
            val allSelected = shown.isNotEmpty() && shown.all { it.selected || it.busy }
            for (a in shown) if (!a.busy) a.selected = !allSelected
            adapter.notifyDataSetChanged()
            updateBar()
        }
        barCancel.setOnClickListener {
            for (a in all) a.selected = false
            adapter.notifyDataSetChanged()
            updateBar()
        }

        setContentView(root)

        Shizuku.addBinderReceivedListenerSticky(binderListener)
        Shizuku.addBinderDeadListener(deadListener)
        Shizuku.addRequestPermissionResultListener(permListener)
    }

    override fun onResume() {
        super.onResume()
        refreshState()
    }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(binderListener)
        Shizuku.removeBinderDeadListener(deadListener)
        Shizuku.removeRequestPermissionResultListener(permListener)
        super.onDestroy()
    }

    // 0 = Shizuku not running, 1 = no permission, 2 = ready
    private fun shizukuState(): Int {
        if (!Shizuku.pingBinder()) return 0
        return try {
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) 2 else 1
        } catch (e: Throwable) {
            0
        }
    }

    private fun showStatus(text: String, btn: String, action: () -> Unit) {
        statusText.text = text
        statusBtn.text = btn
        statusBtn.setOnClickListener { action() }
        statusBox.visibility = View.VISIBLE
    }

    private fun refreshState() {
        when (shizukuState()) {
            0 -> showStatus(
                "تطبيق Shizuku غير شغّال. افتحيه وشغّليه (عبر Wireless debugging) ثم ارجعي هنا.",
                "فتح Shizuku"
            ) { openShizuku() }
            1 -> showStatus(
                "اسمحي لهذا التطبيق باستخدام Shizuku ليتمكن من الحذف المباشر.",
                "منح الإذن"
            ) {
                try {
                    if (Shizuku.shouldShowRequestPermissionRationale()) {
                        toast("فعّلي إذن هذا التطبيق من داخل تطبيق Shizuku")
                        openShizuku()
                    } else {
                        Shizuku.requestPermission(requestCode)
                    }
                } catch (e: Throwable) {
                    toast("تعذر طلب الإذن: " + (e.message ?: ""))
                }
            }
            else -> {
                statusBox.visibility = View.GONE
                if (!loaded) loadApps()
            }
        }
    }

    private fun openShizuku() {
        val i = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
        if (i != null) {
            startActivity(i)
        } else {
            toast("Shizuku غير مثبت")
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")))
        }
    }

    private fun loadApps() {
        loaded = true
        thread {
            val pm = packageManager
            val list = pm.getInstalledApplications(0)
                .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 && it.packageName != packageName }
                .map { AppItem(it.packageName, it.loadLabel(pm).toString(), it.loadIcon(pm)) }
                .sortedBy { it.label.lowercase() }
            runOnUiThread {
                all.clear()
                all.addAll(list)
                applyFilter()
            }
        }
    }

    private fun applyFilter() {
        shown.clear()
        val q = query.lowercase()
        for (a in all) {
            if (q.isEmpty() || a.label.lowercase().contains(q) || a.pkg.lowercase().contains(q)) shown.add(a)
        }
        title.text = getString(R.string.app_name) + " (" + all.size + ")"
        adapter.notifyDataSetChanged()
        updateBar()
    }

    private fun updateBar() {
        val n = shown.count { it.selected }
        barBox.visibility = if (n > 0) View.VISIBLE else View.GONE
        barDelete.text = "حذف المحدد (" + n + ")"
        val allSelected = shown.isNotEmpty() && shown.all { it.selected || it.busy }
        barAll.text = if (allSelected) "إلغاء الكل" else "تحديد الكل"
    }

    private fun toggle(item: AppItem) {
        if (item.busy) return
        item.selected = !item.selected
        adapter.notifyDataSetChanged()
        updateBar()
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    private fun run(cmd: Array<String>): Pair<Int, String> {
        try {
            val m = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            )
            m.isAccessible = true
            val p = m.invoke(null, cmd, null, null) as Process
            val out = p.inputStream.bufferedReader().readText()
            val err = p.errorStream.bufferedReader().readText()
            val code = p.waitFor()
            return Pair(code, (out + err).trim())
        } catch (e: InvocationTargetException) {
            throw (e.cause ?: e)
        }
    }

    // الحذف (يمسح التطبيق مع بياناته وكاشه). أمر واحد لكل تطبيق، وبالتتابع.
    private fun deleteItems(items: List<AppItem>) {
        val todo = items.filter { !it.busy }
        if (todo.isEmpty()) return
        for (a in todo) {
            a.busy = true
            a.selected = false
        }
        adapter.notifyDataSetChanged()
        updateBar()
        thread {
            var ok = 0
            val failed = ArrayList<String>()
            for (item in todo) {
                val error: String? = try {
                    val res = run(arrayOf("sh", "-c", "pm uninstall " + item.pkg))
                    if (res.second.contains("Success")) null else res.second.ifEmpty { "code " + res.first }
                } catch (e: Throwable) {
                    e.message ?: e.toString()
                }
                if (error == null) ok++ else failed.add(item.label + ": " + error)
                runOnUiThread {
                    item.busy = false
                    if (error == null) {
                        all.remove(item)
                        applyFilter()
                    } else {
                        adapter.notifyDataSetChanged()
                        updateBar()
                    }
                }
            }
            runOnUiThread {
                val msg = when {
                    failed.isEmpty() && todo.size == 1 -> "تم حذف " + todo[0].label
                    failed.isEmpty() -> "تم حذف " + ok + " تطبيق"
                    else -> "تم حذف " + ok + "، وفشل " + failed.size + ": " + failed[0]
                }
                toast(msg)
            }
        }
    }

    private class Holder(val icon: ImageView, val name: TextView, val btn: Button)

    private inner class AppAdapter : BaseAdapter() {
        override fun getCount(): Int = shown.size
        override fun getItem(position: Int): Any = shown[position]
        override fun getItemId(position: Int): Long = position.toLong()

        private fun buildCell(): View {
            val cell = LinearLayout(this@MainActivity)
            cell.orientation = LinearLayout.VERTICAL
            cell.gravity = Gravity.CENTER_HORIZONTAL
            cell.setPadding(dp(8), dp(12), dp(8), dp(10))

            val icon = ImageView(this@MainActivity)
            cell.addView(icon, LinearLayout.LayoutParams(dp(56), dp(56)))

            val name = TextView(this@MainActivity)
            name.setTextColor(Color.WHITE)
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            name.gravity = Gravity.CENTER
            name.maxLines = 2
            name.minLines = 2
            name.ellipsize = TextUtils.TruncateAt.END
            val nameParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            nameParams.topMargin = dp(6)
            nameParams.bottomMargin = dp(8)
            cell.addView(name, nameParams)

            val btn = styledButton("حذف", "#D93B3B")
            btn.isFocusable = false
            cell.addView(btn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)))

            cell.tag = Holder(icon, name, btn)
            return cell
        }

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val item = shown[position]
            val v = convertView ?: buildCell()
            val h = v.tag as Holder
            h.icon.setImageDrawable(item.icon)
            h.name.text = if (item.selected) "✓ " + item.label else item.label
            h.btn.isEnabled = !item.busy
            h.btn.text = if (item.busy) "..." else "حذف"
            h.btn.setOnClickListener { deleteItems(listOf(item)) }
            v.setOnClickListener { toggle(item) }
            v.background = cellBg(item.selected)
            v.alpha = if (item.busy) 0.4f else 1f
            return v
        }
    }
}
