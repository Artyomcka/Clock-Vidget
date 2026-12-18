package com.artyom.glassclock

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.net.Uri
import android.os.Bundle
import android.widget.RemoteViews
import java.text.SimpleDateFormat
import java.util.*

class GlassClockWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (id in appWidgetIds) {
            updateWidget(context, appWidgetManager, id)
        }
        scheduleNextMinute(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        updateWidget(context, appWidgetManager, appWidgetId)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action
        if (action == ACTION_TICK ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED
        ) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, GlassClockWidget::class.java))
            for (id in ids) {
                updateWidget(context, manager, id)
            }
            if (ids.isNotEmpty()) {
                scheduleNextMinute(context)
            }
        }
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, GlassClockWidget::class.java).apply { action = ACTION_TICK }
        val pi = PendingIntent.getBroadcast(
            context, 1001, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pi)
    }

    companion object {
        const val ACTION_TICK = "com.artyom.glassclock.ACTION_TICK"

        private const val GLASS_AGSL = """
            uniform shader bgTex;
            uniform shader maskTex;
            uniform shader heightTex;
            uniform float2 resolution;
            uniform float refractStrength;
            uniform float dispersion;
            uniform float goldTint;

            half4 main(float2 fragCoord) {
                float mask = maskTex.eval(fragCoord).a;
                if (mask < 0.01) {
                    return half4(0.0);
                }

                float d = 3.5;
                float hL = heightTex.eval(fragCoord + float2(-d, 0.0)).a;
                float hR = heightTex.eval(fragCoord + float2(d, 0.0)).a;
                float hU = heightTex.eval(fragCoord + float2(0.0, -d)).a;
                float hD = heightTex.eval(fragCoord + float2(0.0, d)).a;

                float gx = (hR - hL) * 2.4;
                float gy = (hD - hU) * 2.4;
                float3 normal = normalize(float3(-gx, -gy, 0.55));

                float2 refractOffset = normal.xy * refractStrength;
                float2 dispOffset = normal.xy * (dispersion * 14.0);

                float2 uvR = clamp(fragCoord + refractOffset + dispOffset, float2(1.0), resolution - float2(1.0));
                float2 uvG = clamp(fragCoord + refractOffset, float2(1.0), resolution - float2(1.0));
                float2 uvB = clamp(fragCoord + refractOffset - dispOffset, float2(1.0), resolution - float2(1.0));

                float r = bgTex.eval(uvR).r;
                float g = bgTex.eval(uvG).g;
                float b = bgTex.eval(uvB).b;
                float3 refracted = float3(r, g, b);

                float3 goldFilter = float3(0.96, 0.88, 0.61);
                float3 tinted = mix(refracted, refracted * goldFilter * 1.25 + goldFilter * 0.22, goldTint);

                float fresnel = pow(1.0 - clamp(normal.z, 0.0, 1.0), 2.0);
                float3 lightDir = normalize(float3(-0.45, -0.75, 0.55));
                float spec = pow(max(dot(normal, lightDir), 0.0), 14.0);

                float3 goldRim = float3(1.0, 0.92, 0.66);
                float3 finalColor = tinted + goldRim * (fresnel * 0.48 + spec * 0.65);

                return half4(clamp(finalColor, 0.0, 1.0), mask * 0.96);
            }
        """

        fun scheduleNextMinute(context: Context) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, GlassClockWidget::class.java).apply { action = ACTION_TICK }
            val pi = PendingIntent.getBroadcast(
                context, 1001, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val now = System.currentTimeMillis()
            val nextMinute = ((now / 60_000L) + 1L) * 60_000L + 200L
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC, nextMinute, pi)
        }

        fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val bitmap = renderGlassBitmap(context)
            val views = RemoteViews(context.packageName, R.layout.widget_clock)
            views.setImageViewBitmap(R.id.widget_image, bitmap)

            val intent = Intent(context, MainActivity::class.java)
            val pendingIntent = PendingIntent.getActivity(
                context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, pendingIntent)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        fun renderGlassBitmap(context: Context): Bitmap {
            val prefs = context.getSharedPreferences("glass_clock", Context.MODE_PRIVATE)
            val wallUri = prefs.getString("wallpaper_uri", null)
            val offsetX = prefs.getFloat("offset_x", 0.5f)
            val offsetY = prefs.getFloat("offset_y", 0.25f)
            val refractStrength = prefs.getFloat("refract", 42f)
            val dispersion = prefs.getFloat("dispersion", 0.5f)
            val goldTint = prefs.getFloat("gold_tint", 0.72f)

            val width = 420
            val height = 760

            val now = Date()
            val hours = SimpleDateFormat("HH", Locale.getDefault()).format(now)
            val minutes = SimpleDateFormat("mm", Locale.getDefault()).format(now)

            // 1. Фон (кусок обоев или тёмный градиент по умолчанию)
            val bgBitmap = loadWallpaperCrop(context, wallUri, offsetX, offsetY, width, height)
                ?: createFallbackBg(width, height)

            // 2. Чёткая маска цифр
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
                textSize = 315f
                textAlign = Paint.Align.CENTER
            }

            val maskBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val maskCanvas = Canvas(maskBitmap)
            maskCanvas.drawText(hours, width / 2f, height * 0.43f, textPaint)
            maskCanvas.drawText(minutes, width / 2f, height * 0.85f, textPaint)

            // 3. Карта высот для 3D-фаски
            val heightBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val heightCanvas = Canvas(heightBitmap)
            val blurPaint = Paint(textPaint).apply {
                maskFilter = BlurMaskFilter(22f, BlurMaskFilter.Blur.NORMAL)
            }
            heightCanvas.drawText(hours, width / 2f, height * 0.43f, blurPaint)
            heightCanvas.drawText(minutes, width / 2f, height * 0.85f, blurPaint)

            // 4. Аппаратный GPU-рендер через HardwareRenderer + AGSL RuntimeShader
            val runtimeShader = RuntimeShader(GLASS_AGSL).apply {
                setInputShader("bgTex", BitmapShader(bgBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
                setInputShader("maskTex", BitmapShader(maskBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
                setInputShader("heightTex", BitmapShader(heightBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
                setFloatUniform("resolution", width.toFloat(), height.toFloat())
                setFloatUniform("refractStrength", refractStrength)
                setFloatUniform("dispersion", dispersion)
                setFloatUniform("goldTint", goldTint)
            }

            val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = runtimeShader
            }

            val imageReader = ImageReader.newInstance(
                width,
                height,
                PixelFormat.RGBA_8888,
                1,
                HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
            )
            val renderNode = RenderNode("GlassClock").apply {
                setPosition(0, 0, width, height)
            }
            val hwCanvas = renderNode.beginRecording()
            hwCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            hwCanvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), shaderPaint)
            renderNode.endRecording()

            val renderer = HardwareRenderer().apply {
                setSurface(imageReader.surface)
                setContentRoot(renderNode)
            }
            renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()

            val image = imageReader.acquireNextImage()
            val hwBuffer = image?.hardwareBuffer
            val output = if (hwBuffer != null) {
                val hwBmp = Bitmap.wrapHardwareBuffer(hwBuffer, ColorSpace.get(ColorSpace.Named.SRGB))
                val swBmp = hwBmp?.copy(Bitmap.Config.ARGB_8888, false)
                    ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                hwBmp?.recycle()
                hwBuffer.close()
                swBmp
            } else {
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            }

            image?.close()
            renderer.destroy()
            imageReader.close()

            return output
        }

        private fun loadWallpaperCrop(
            context: Context,
            wallUri: String?,
            offsetX: Float,
            offsetY: Float,
            targetW: Int,
            targetH: Int
        ): Bitmap? {
            if (wallUri == null) return null
            return try {
                context.contentResolver.openInputStream(Uri.parse(wallUri))?.use { stream ->
                    val full = BitmapFactory.decodeStream(stream) ?: return@use null
                    val cropW = (full.width * 0.28f).toInt().coerceAtLeast(1)
                    val cropH = (cropW * (targetH.toFloat() / targetW.toFloat())).toInt()
                        .coerceIn(1, full.height)
                    val startX = ((full.width - cropW) * offsetX).toInt().coerceIn(0, full.width - cropW)
                    val startY = ((full.height - cropH) * offsetY).toInt().coerceIn(0, full.height - cropH)
                    val cropped = Bitmap.createBitmap(full, startX, startY, cropW, cropH)
                    Bitmap.createScaledBitmap(cropped, targetW, targetH, true)
                }
            } catch (_: Exception) {
                null
            }
        }

        private fun createFallbackBg(w: Int, h: Int): Bitmap {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val p = Paint().apply {
                shader = LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    intArrayOf(
                        Color.parseColor("#1A1714"),
                        Color.parseColor("#4D4334"),
                        Color.parseColor("#121318")
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
            }
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
            return bmp
        }
    }
}
