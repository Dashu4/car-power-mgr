package com.dashu.carpowermgr

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    companion object {
        private const val REQ_PICK_MEDIA = 201
    }

    private lateinit var statusBadge: TextView
    private lateinit var batteryText: TextView
    private lateinit var govText: TextView
    private lateinit var tabDashBtn: Button
    private lateinit var tabAppsBtn: Button
    private lateinit var dashScroll: ScrollView
    private lateinit var appsContainer: LinearLayout
    private lateinit var thresholdValueText: TextView
    private lateinit var appsListView: ListView
    private lateinit var appsCountText: TextView

    private val modeButtons = mutableListOf<Button>()
    private lateinit var mediaFileRow: LinearLayout
    private lateinit var mediaFileNameText: TextView
    private lateinit var animDurRow: LinearLayout
    private lateinit var animDurValueText: TextView
    private lateinit var previewMediaBtn: Button

    private data class AppItem(
        val packageName: String,
        val label: String,
        val isRunning: Boolean,
        var keepAlive: Boolean
    )

    private val appItems = mutableListOf<AppItem>()
    private lateinit var appsAdapter: AppsAdapter

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshStatusHeader()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        PowerMonitorService.start(this)
        requestIgnoreBatteryOptimizationsIfNeeded()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B1622"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        root.addView(buildHeader())
        root.addView(buildTabBar())

        dashScroll = buildDashboardTab()
        appsContainer = buildAppsTab()
        appsContainer.visibility = View.GONE

        val contentParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        )
        root.addView(dashScroll, contentParams)
        root.addView(appsContainer, contentParams)

        setContentView(root)
        selectTab(0)
        refreshStatusHeader()
        loadAppsAsync()
    }

    override fun onResume() {
        super.onResume()
        val filter = IntentFilter().apply {
            addAction(PowerController.ACTION_STATE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        registerReceiver(stateReceiver, filter)
        refreshStatusHeader()
    }

    override fun onPause() {
        super.onPause()
        try {
            unregisterReceiver(stateReceiver)
        } catch (_: Exception) {
        }
    }

    private fun requestIgnoreBatteryOptimizationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                try {
                    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                    intent.data = Uri.parse("package:$packageName")
                    startActivity(intent)
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    private fun roundedBg(colorHex: String, radiusDp: Int = 12): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(colorHex))
            cornerRadius = dp(radiusDp).toFloat()
        }
    }

    private fun buildHeader(): View {
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#112233"))
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val icon = ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply {
                rightMargin = dp(12)
            }
        }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val title = TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        }
        val subtitle = TextView(this).apply {
            text = "Car Power & Deep Sleep Manager"
            textSize = 12f
            setTextColor(Color.parseColor("#8FA8C8"))
        }
        titleCol.addView(title)
        titleCol.addView(subtitle)

        statusBadge = TextView(this).apply {
            text = "AWAKE"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#0B1622"))
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = roundedBg("#00E5FF", 16)
        }

        topRow.addView(icon)
        topRow.addView(titleCol)
        topRow.addView(statusBadge)
        header.addView(topRow)

        val statsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
            }
        }

        batteryText = TextView(this).apply {
            text = "Battery: --%"
            textSize = 13f
            setTextColor(Color.parseColor("#CFE2F3"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        govText = TextView(this).apply {
            text = "CPU: --"
            textSize = 13f
            gravity = Gravity.END
            setTextColor(Color.parseColor("#00E5FF"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        statsRow.addView(batteryText)
        statsRow.addView(govText)
        header.addView(statsRow)

        return header
    }

    private fun buildTabBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#0F1D2B"))
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }

        tabDashBtn = Button(this).apply {
            text = "Dashboard"
            textSize = 13f
            isAllCaps = false
            setOnClickListener { selectTab(0) }
        }

        tabAppsBtn = Button(this).apply {
            text = "Apps (Keep Alive)"
            textSize = 13f
            isAllCaps = false
            setOnClickListener { selectTab(1) }
        }

        val lp1 = LinearLayout.LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(6) }
        val lp2 = LinearLayout.LayoutParams(0, dp(40), 1f).apply { leftMargin = dp(6) }
        bar.addView(tabDashBtn, lp1)
        bar.addView(tabAppsBtn, lp2)
        return bar
    }

    private fun selectTab(index: Int) {
        if (index == 0) {
            dashScroll.visibility = View.VISIBLE
            appsContainer.visibility = View.GONE
            tabDashBtn.background = roundedBg("#00E5FF", 10)
            tabDashBtn.setTextColor(Color.parseColor("#0B1622"))
            tabAppsBtn.background = roundedBg("#1B2E42", 10)
            tabAppsBtn.setTextColor(Color.parseColor("#B0C4DE"))
        } else {
            dashScroll.visibility = View.GONE
            appsContainer.visibility = View.VISIBLE
            tabAppsBtn.background = roundedBg("#00E5FF", 10)
            tabAppsBtn.setTextColor(Color.parseColor("#0B1622"))
            tabDashBtn.background = roundedBg("#1B2E42", 10)
            tabDashBtn.setTextColor(Color.parseColor("#B0C4DE"))
            loadAppsAsync()
        }
    }

    private fun buildDashboardTab(): ScrollView {
        val scroll = ScrollView(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(20))
        }

        // Quick action card
        val actionCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg("#142638", 14)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }

        val sleepBtn = Button(this).apply {
            text = "Sleep Now"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBg("#E65100", 10)
            setOnClickListener {
                PowerController.goToSleep(this@MainActivity, "manual")
            }
        }

        val wakeBtn = Button(this).apply {
            text = "Wake / Boost"
            isAllCaps = false
            setTextColor(Color.parseColor("#0B1622"))
            background = roundedBg("#00E676", 10)
            setOnClickListener {
                PowerController.wakeUp(this@MainActivity, "manual")
            }
        }

        actionCard.addView(sleepBtn, LinearLayout.LayoutParams(0, dp(44), 1f).apply { rightMargin = dp(6) })
        actionCard.addView(wakeBtn, LinearLayout.LayoutParams(0, dp(44), 1f).apply { leftMargin = dp(6) })
        container.addView(actionCard)

        // Switches card
        val settingsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#142638", 14)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }

        settingsCard.addView(
            makeSwitchRow(
                "Auto Sleep / Wake on USB Power",
                "Sleep when car ignition/USB power disconnects; fast wake on plug-in",
                PowerPrefs.isAutoPowerSleep(this)
            ) { checked -> PowerPrefs.setAutoPowerSleep(this, checked) }
        )

        settingsCard.addView(
            makeSwitchRow(
                "Keep Display On (USB Power)",
                "Never let display sleep while USB/car power is connected",
                PowerPrefs.isKeepScreenOnUsb(this)
            ) { checked ->
                PowerPrefs.setKeepScreenOnUsb(this, checked)
                PowerController.applyStayOnWhilePluggedIn(this)
                sendBroadcast(Intent(PowerMonitorService.ACTION_UPDATE_SCREEN_LOCK))
            }
        )

        settingsCard.addView(
            makeSwitchRow(
                "Wake on Power Button",
                "Restore CPU boost, radios, and apps when screen turns on",
                PowerPrefs.isWakeOnButton(this)
            ) { checked -> PowerPrefs.setWakeOnButton(this, checked) }
        )

        settingsCard.addView(
            makeSwitchRow(
                "CPU Boost on Wake",
                "Switch governor to performance on wake and powersave in sleep",
                PowerPrefs.isCpuBoost(this)
            ) { checked -> PowerPrefs.setCpuBoost(this, checked) }
        )

        settingsCard.addView(
            makeSwitchRow(
                "Auto Wi-Fi & Bluetooth",
                "Turn Wi-Fi & Bluetooth off in sleep, back on at wake",
                PowerPrefs.isToggleRadios(this)
            ) { checked -> PowerPrefs.setToggleRadios(this, checked) }
        )

        settingsCard.addView(
            makeSwitchRow(
                "Force Doze & Freeze Apps",
                "Enable deep Doze, Battery Saver, and stop non-whitelisted apps",
                PowerPrefs.isFreezeAndDoze(this)
            ) { checked -> PowerPrefs.setFreezeAndDoze(this, checked) }
        )

        settingsCard.addView(
            makeSwitchRow(
                "Auto Pause / Resume Music",
                "Pause active music (VLC, etc.) on sleep and resume on wake",
                PowerPrefs.isAutoPauseMusic(this)
            ) { checked -> PowerPrefs.setAutoPauseMusic(this, checked) }
        )

        container.addView(settingsCard)

        // Low-battery shutdown card
        val battCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#142638", 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }

        battCard.addView(
            makeSwitchRow(
                "Auto Shutdown in Sleep",
                "Power off tablet if battery drops below threshold while sleeping",
                PowerPrefs.isLowBattShutdown(this)
            ) { checked -> PowerPrefs.setLowBattShutdown(this, checked) }
        )

        val threshRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(4))
        }

        val threshLabel = TextView(this).apply {
            text = "Shutdown Threshold"
            textSize = 14f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val minusBtn = Button(this).apply {
            text = "-"
            setTextColor(Color.WHITE)
            background = roundedBg("#233B54", 8)
            setOnClickListener {
                val next = (PowerPrefs.getLowBattThreshold(this@MainActivity) - 5).coerceAtLeast(5)
                PowerPrefs.setLowBattThreshold(this@MainActivity, next)
                thresholdValueText.text = "$next%"
            }
        }

        thresholdValueText = TextView(this).apply {
            text = "${PowerPrefs.getLowBattThreshold(this@MainActivity)}%"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#00E5FF"))
            gravity = Gravity.CENTER
            setPadding(dp(12), 0, dp(12), 0)
        }

        val plusBtn = Button(this).apply {
            text = "+"
            setTextColor(Color.WHITE)
            background = roundedBg("#233B54", 8)
            setOnClickListener {
                val next = (PowerPrefs.getLowBattThreshold(this@MainActivity) + 5).coerceAtMost(50)
                PowerPrefs.setLowBattThreshold(this@MainActivity, next)
                thresholdValueText.text = "$next%"
            }
        }

        threshRow.addView(threshLabel)
        threshRow.addView(minusBtn, LinearLayout.LayoutParams(dp(44), dp(38)))
        threshRow.addView(thresholdValueText)
        threshRow.addView(plusBtn, LinearLayout.LayoutParams(dp(44), dp(38)))
        battCard.addView(threshRow)
        battCard.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) }

        container.addView(battCard)
        container.addView(buildSleepMediaCard())
        scroll.addView(container)
        return scroll
    }

    private fun buildSleepMediaCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#142638", 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }

        val title = TextView(this).apply {
            text = "Sleep Media / Animation"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        }
        val sub = TextView(this).apply {
            text = "Play audio, video, or full-screen animation on sleep; screen turns off when it ends"
            textSize = 12f
            setTextColor(Color.parseColor("#8FA8C8"))
            setPadding(0, dp(2), 0, dp(10))
        }
        card.addView(title)
        card.addView(sub)

        val modesRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }

        modeButtons.clear()
        val labels = listOf("None", "Anim", "Video", "Audio")
        labels.forEachIndexed { idx, label ->
            val btn = Button(this).apply {
                text = label
                textSize = 12f
                isAllCaps = false
                setOnClickListener {
                    PowerPrefs.setSleepMediaMode(this@MainActivity, idx)
                    refreshSleepMediaUi()
                }
            }
            modeButtons.add(btn)
            val lp = LinearLayout.LayoutParams(0, dp(36), 1f).apply {
                if (idx < labels.lastIndex) rightMargin = dp(4)
            }
            modesRow.addView(btn, lp)
        }
        card.addView(modesRow)

        // File picker row (for Video / Audio)
        mediaFileRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(8))
        }
        mediaFileNameText = TextView(this).apply {
            text = PowerPrefs.getSleepMediaName(this@MainActivity)
            textSize = 12f
            setTextColor(Color.parseColor("#CFE2F3"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = dp(8)
            }
        }
        val pickBtn = Button(this).apply {
            text = "Pick File"
            textSize = 12f
            isAllCaps = false
            setTextColor(Color.parseColor("#0B1622"))
            background = roundedBg("#00E5FF", 8)
            setOnClickListener { pickSleepMediaFile() }
        }
        mediaFileRow.addView(mediaFileNameText)
        mediaFileRow.addView(pickBtn, LinearLayout.LayoutParams(dp(92), dp(36)))
        card.addView(mediaFileRow)

        // Animation duration row
        animDurRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(8))
        }
        val durLabel = TextView(this).apply {
            text = "Sleep Timer / Anim Duration"
            textSize = 13f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val durMinus = Button(this).apply {
            text = "-"
            setTextColor(Color.WHITE)
            background = roundedBg("#233B54", 8)
            setOnClickListener {
                val next = (PowerPrefs.getSleepAnimDurationSec(this@MainActivity) - 1).coerceAtLeast(1)
                PowerPrefs.setSleepAnimDurationSec(this@MainActivity, next)
                animDurValueText.text = "${next}s"
            }
        }
        animDurValueText = TextView(this).apply {
            text = "${PowerPrefs.getSleepAnimDurationSec(this@MainActivity)}s"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#00E5FF"))
            gravity = Gravity.CENTER
            setPadding(dp(12), 0, dp(12), 0)
        }
        val durPlus = Button(this).apply {
            text = "+"
            setTextColor(Color.WHITE)
            background = roundedBg("#233B54", 8)
            setOnClickListener {
                val next = (PowerPrefs.getSleepAnimDurationSec(this@MainActivity) + 1).coerceAtMost(60)
                PowerPrefs.setSleepAnimDurationSec(this@MainActivity, next)
                animDurValueText.text = "${next}s"
            }
        }
        animDurRow.addView(durLabel)
        animDurRow.addView(durMinus, LinearLayout.LayoutParams(dp(40), dp(36)))
        animDurRow.addView(animDurValueText)
        animDurRow.addView(durPlus, LinearLayout.LayoutParams(dp(40), dp(36)))
        card.addView(animDurRow)

        previewMediaBtn = Button(this).apply {
            text = "Preview Sleep Media"
            textSize = 13f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBg("#233B54", 10)
            setOnClickListener {
                val mode = PowerPrefs.getSleepMediaMode(this@MainActivity)
                if ((mode == PowerPrefs.SLEEP_MEDIA_VIDEO || mode == PowerPrefs.SLEEP_MEDIA_AUDIO) &&
                    PowerPrefs.getSleepMediaUri(this@MainActivity).isNullOrEmpty()
                ) {
                    Toast.makeText(this@MainActivity, "Please pick a media file first", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val i = Intent(this@MainActivity, SleepMediaActivity::class.java).apply {
                    putExtra(SleepMediaActivity.EXTRA_PREVIEW, true)
                }
                startActivity(i)
            }
        }
        card.addView(
            previewMediaBtn,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)).apply { topMargin = dp(4) }
        )

        refreshSleepMediaUi()
        return card
    }

    private fun refreshSleepMediaUi() {
        val mode = PowerPrefs.getSleepMediaMode(this)
        modeButtons.forEachIndexed { idx, btn ->
            if (idx == mode) {
                btn.background = roundedBg("#00E5FF", 8)
                btn.setTextColor(Color.parseColor("#0B1622"))
            } else {
                btn.background = roundedBg("#1B2E42", 8)
                btn.setTextColor(Color.parseColor("#B0C4DE"))
            }
        }
        animDurRow.visibility = if (mode == PowerPrefs.SLEEP_MEDIA_ANIMATION) View.VISIBLE else View.GONE
        mediaFileRow.visibility = if (mode == PowerPrefs.SLEEP_MEDIA_VIDEO || mode == PowerPrefs.SLEEP_MEDIA_AUDIO) View.VISIBLE else View.GONE
        previewMediaBtn.visibility = if (mode == PowerPrefs.SLEEP_MEDIA_NONE) View.GONE else View.VISIBLE
        mediaFileNameText.text = PowerPrefs.getSleepMediaName(this)
    }

    private fun pickSleepMediaFile() {
        val mode = PowerPrefs.getSleepMediaMode(this)
        val mime = if (mode == PowerPrefs.SLEEP_MEDIA_VIDEO) "video/*" else "audio/*"
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mime
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, REQ_PICK_MEDIA)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_MEDIA && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Throwable) {}
            val displayName = resolveDisplayName(uri)
            PowerPrefs.setSleepMediaUri(this, uri.toString())
            PowerPrefs.setSleepMediaName(this, displayName)
            refreshSleepMediaUi()
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return c.getString(idx) ?: uri.lastPathSegment ?: "Selected file"
                }
            }
        } catch (_: Throwable) {}
        return uri.lastPathSegment ?: "Selected file"
    }

    private fun makeSwitchRow(
        title: String,
        subtitle: String,
        initial: Boolean,
        onChanged: (Boolean) -> Unit
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = dp(10)
            }
        }

        val titleView = TextView(this).apply {
            text = title
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        }

        val subView = TextView(this).apply {
            text = subtitle
            textSize = 12f
            setTextColor(Color.parseColor("#8FA8C8"))
        }

        textCol.addView(titleView)
        textCol.addView(subView)

        val sw = Switch(this).apply {
            isChecked = initial
            setOnCheckedChangeListener { _, isChecked -> onChanged(isChecked) }
        }

        row.addView(textCol)
        row.addView(sw)
        return row
    }

    private fun buildAppsTab(): LinearLayout {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }

        appsCountText = TextView(this).apply {
            text = "Loading user apps..."
            textSize = 13f
            setTextColor(Color.parseColor("#B0C4DE"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val refreshBtn = Button(this).apply {
            text = "Refresh"
            textSize = 12f
            isAllCaps = false
            setTextColor(Color.parseColor("#0B1622"))
            background = roundedBg("#00E5FF", 8)
            setOnClickListener { loadAppsAsync() }
        }

        topBar.addView(appsCountText)
        topBar.addView(refreshBtn, LinearLayout.LayoutParams(dp(84), dp(36)))
        container.addView(topBar)

        appsAdapter = AppsAdapter()
        appsListView = ListView(this).apply {
            adapter = appsAdapter
            dividerHeight = dp(6)
        }
        container.addView(
            appsListView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )
        return container
    }

    private fun loadAppsAsync() {
        appsCountText.text = "Scanning running & installed apps..."
        Thread {
            val pm = packageManager
            val running = PowerController.getRunningPackages(this)
            val keepAliveSet = PowerPrefs.getKeepAlivePackages(this)
            val packages = PowerController.getUserInstalledPackages(this)

            val loaded = packages.map { pkg ->
                val label = try {
                    val ai = pm.getApplicationInfo(pkg, 0)
                    pm.getApplicationLabel(ai).toString()
                } catch (_: Exception) {
                    pkg
                }
                AppItem(
                    packageName = pkg,
                    label = label,
                    isRunning = running.contains(pkg),
                    keepAlive = keepAliveSet.contains(pkg)
                )
            }.sortedWith(compareByDescending<AppItem> { it.isRunning }.thenBy { it.label.toLowerCase() })

            runOnUiThread {
                appItems.clear()
                appItems.addAll(loaded)
                appsAdapter.notifyDataSetChanged()
                val runningCount = loaded.count { it.isRunning }
                appsCountText.text = "${loaded.size} apps ($runningCount running) • Keep Alive = exempt from sleep freeze"
            }
        }.start()
    }

    private fun refreshStatusHeader() {
        val sleeping = PowerPrefs.isSleeping(this)
        if (sleeping) {
            statusBadge.text = "DEEP SLEEP"
            statusBadge.background = roundedBg("#FF9100", 16)
        } else {
            statusBadge.text = "AWAKE / BOOST"
            statusBadge.background = roundedBg("#00E5FF", 16)
        }

        val battIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val plugged = battIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val powerSrc = if (plugged > 0) "Charging" else "Battery"
        batteryText.text = if (pct >= 0) "$powerSrc: $pct%" else "$powerSrc: --%"

        Thread {
            val gov = PowerController.readCpuGovernor()
            runOnUiThread {
                govText.text = "CPU: $gov"
            }
        }.start()
    }

    private inner class AppsAdapter : BaseAdapter() {
        override fun getCount(): Int = appItems.size
        override fun getItem(position: Int): AppItem = appItems[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val item = appItems[position]
            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundedBg("#142638", 10)
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }

            val infoCol = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    rightMargin = dp(8)
                }
            }

            val nameView = TextView(this@MainActivity).apply {
                text = if (item.isRunning) "${item.label}  [RUNNING]" else item.label
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(if (item.isRunning) Color.parseColor("#00E676") else Color.WHITE)
            }

            val pkgView = TextView(this@MainActivity).apply {
                text = item.packageName
                textSize = 11f
                setTextColor(Color.parseColor("#8FA8C8"))
            }

            infoCol.addView(nameView)
            infoCol.addView(pkgView)

            val sw = Switch(this@MainActivity).apply {
                text = "Keep"
                setTextColor(Color.parseColor("#CFE2F3"))
                isChecked = item.keepAlive
                setOnCheckedChangeListener { _, isChecked ->
                    item.keepAlive = isChecked
                    PowerPrefs.setKeepAlive(this@MainActivity, item.packageName, isChecked)
                }
            }

            row.addView(infoCol)
            row.addView(sw)
            return row
        }
    }
}
