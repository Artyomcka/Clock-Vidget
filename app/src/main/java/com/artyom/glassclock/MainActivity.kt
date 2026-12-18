package com.artyom.glassclock

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var previewImage: ImageView

    private val pickImage = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
            }
            getSharedPreferences("glass_clock", Context.MODE_PRIVATE)
                .edit()
                .putString("wallpaper_uri", uri.toString())
                .apply()
            updatePreviewAndWidgets()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("glass_clock", Context.MODE_PRIVATE)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#090A0E"))
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(56, 72, 56, 72)
        }

        val title = TextView(this).apply {
            text = "Glass Clock — HyperOS 4"
            textSize = 22f
            setTextColor(Color.parseColor("#F5E29C"))
            setPadding(0, 0, 0, 24)
        }

        previewImage = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(320, 560).apply {
                bottomMargin = 32
            }
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.parseColor("#14151B"))
        }

        val pickBtn = Button(this).apply {
            text = "Выбрать свои обои"
            setOnClickListener { pickImage.launch(arrayOf("image/*")) }
        }

        root.addView(title)
        root.addView(previewImage)
        root.addView(pickBtn)

        addSlider(root, "Позиция по X", (prefs.getFloat("offset_x", 0.5f) * 100).toInt(), 100) { p ->
            prefs.edit().putFloat("offset_x", p / 100f).apply()
            updatePreviewAndWidgets()
        }

        addSlider(root, "Позиция по Y", (prefs.getFloat("offset_y", 0.25f) * 100).toInt(), 100) { p ->
            prefs.edit().putFloat("offset_y", p / 100f).apply()
            updatePreviewAndWidgets()
        }

        addSlider(root, "Сила преломления", prefs.getFloat("refract", 42f).toInt(), 90) { p ->
            prefs.edit().putFloat("refract", p.toFloat()).apply()
            updatePreviewAndWidgets()
        }

        addSlider(root, "Дисперсия RGB", (prefs.getFloat("dispersion", 0.5f) * 100).toInt(), 100) { p ->
            prefs.edit().putFloat("dispersion", p / 100f).apply()
            updatePreviewAndWidgets()
        }

        addSlider(root, "Насыщенность золота", (prefs.getFloat("gold_tint", 0.72f) * 100).toInt(), 100) { p ->
            prefs.edit().putFloat("gold_tint", p / 100f).apply()
            updatePreviewAndWidgets()
        }

        val refreshBtn = Button(this).apply {
            text = "Применить к виджету"
            setOnClickListener { updatePreviewAndWidgets() }
        }
        root.addView(refreshBtn)

        scroll.addView(root)
        setContentView(scroll)

        updatePreviewAndWidgets()
    }

    private fun addSlider(
        parent: LinearLayout,
        label: String,
        initial: Int,
        maxVal: Int,
        onChange: (Int) -> Unit
    ) {
        val tv = TextView(this).apply {
            text = label
            setTextColor(Color.LTGRAY)
            setPadding(0, 28, 0, 6)
        }
        val seek = SeekBar(this).apply {
            max = maxVal
            progress = initial
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) onChange(p)
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        parent.addView(tv)
        parent.addView(seek)
    }

    private fun updatePreviewAndWidgets() {
        previewImage.setImageBitmap(GlassClockWidget.renderGlassBitmap(this))
        val manager = AppWidgetManager.getInstance(this)
        val ids = manager.getAppWidgetIds(ComponentName(this, GlassClockWidget::class.java))
        for (id in ids) {
            GlassClockWidget.updateWidget(this, manager, id)
        }
        GlassClockWidget.scheduleNextMinute(this)
    }
}
