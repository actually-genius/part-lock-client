package com.partlock.unified.dom.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.partlock.unified.utils.AppLogger
import okhttp3.*
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Dom Icon Loader & Fallback Renderer
 * Handles:
 * 1. Independent Dom displayAppIcons setting gating.
 * 2. Background fetching and memory caching of decoded Bitmap icons from server.
 * 3. Graceful fallback rendering with elegant category-tinted cards when icons are missing or disabled.
 */
object DomIconLoader {

    private const val TAG = "DomIconLoader"

    // In-memory cache for decoded app icon Bitmaps (keyed by "$deviceId:$packageName" and "$packageName")
    private val iconCache = ConcurrentHashMap<String, Bitmap>()
    private val pendingFetches = ConcurrentHashMap.newKeySet<String>()

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    fun decodeBase64ToBitmap(base64Str: String): Bitmap? {
        return try {
            val cleanBase64 = if (base64Str.contains(",")) {
                base64Str.substringAfter(",")
            } else {
                base64Str
            }
            val bytes = Base64.decode(cleanBase64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (e: Exception) {
            AppLogger.w(TAG, "Failed to decode base64 icon: ${e.message}")
            null
        }
    }

    fun getCachedIcon(packageName: String, deviceId: String? = null): Bitmap? {
        if (deviceId != null) {
            val scoped = iconCache["$deviceId:$packageName"]
            if (scoped != null) return scoped
        }
        return iconCache[packageName]
    }

    fun fetchDeviceIcons(
        serverUrl: String,
        deviceId: String,
        authToken: String?,
        displayAppIcons: Boolean,
        onComplete: (Map<String, Bitmap>) -> Unit = {}
    ) {
        if (!displayAppIcons) {
            AppLogger.d(TAG, "fetchDeviceIcons skipped: displayAppIcons is disabled in Dom settings")
            mainHandler.post { onComplete(emptyMap()) }
            return
        }

        if (serverUrl.isBlank() || deviceId.isBlank()) {
            mainHandler.post { onComplete(emptyMap()) }
            return
        }

        val fetchKey = "$deviceId@$serverUrl"
        if (pendingFetches.contains(fetchKey)) {
            AppLogger.d(TAG, "Icon fetch already in-flight for $fetchKey")
            return
        }
        pendingFetches.add(fetchKey)

        val normalizedUrl = serverUrl.trim().trimEnd('/')
        val url = "$normalizedUrl/api/devices/$deviceId/icons"

        val requestBuilder = Request.Builder().url(url).get()
        if (!authToken.isNullOrBlank()) {
            requestBuilder.addHeader("Authorization", "Bearer $authToken")
        }
        val request = requestBuilder.build()

        AppLogger.d(TAG, "Fetching app icons for device $deviceId from $url...")

        httpClient.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                pendingFetches.remove(fetchKey)
                AppLogger.w(TAG, "Failed to fetch device icons ($url): ${e.message}")
                mainHandler.post { onComplete(emptyMap()) }
            }

            override fun onResponse(call: Call, response: Response) {
                pendingFetches.remove(fetchKey)
                val body = response.body?.string() ?: ""
                if (!response.isSuccessful || body.isBlank()) {
                    AppLogger.w(TAG, "Server returned HTTP ${response.code} for icons")
                    mainHandler.post { onComplete(emptyMap()) }
                    return
                }

                executor.execute {
                    val decodedMap = mutableMapOf<String, Bitmap>()
                    try {
                        val json = JSONObject(body)
                        val iconsObj = when {
                            json.has("icons") -> json.getJSONObject("icons")
                            json.has("appIcons") -> json.getJSONObject("appIcons")
                            else -> json
                        }

                        val keys = iconsObj.keys()
                        while (keys.hasNext()) {
                            val pkg = keys.next()
                            val base64Str = iconsObj.optString(pkg, "")
                            if (base64Str.isNotBlank()) {
                                decodeBase64ToBitmap(base64Str)?.let { bmp ->
                                    iconCache["$deviceId:$pkg"] = bmp
                                    iconCache[pkg] = bmp
                                    decodedMap[pkg] = bmp
                                }
                            }
                        }
                        AppLogger.i(TAG, "Successfully decoded ${decodedMap.size} icons for device $deviceId")
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "Failed to parse icons JSON for device $deviceId", e)
                    }

                    mainHandler.post { onComplete(decodedMap) }
                }
            }
        })
    }

    @Composable
    fun AppIconView(
        packageName: String,
        label: String,
        category: String,
        deviceId: String? = null,
        displayAppIcons: Boolean = true,
        modifier: Modifier = Modifier.size(44.dp)
    ) {
        val cached = if (displayAppIcons) getCachedIcon(packageName, deviceId) else null

        if (cached != null) {
            Image(
                bitmap = cached.asImageBitmap(),
                contentDescription = label,
                modifier = modifier.clip(RoundedCornerShape(10.dp)),
                contentScale = ContentScale.Crop
            )
        } else {
            // Elegant category-tinted fallback card with initial letter
            val (bgColor, textColor) = getCategoryColors(category)
            val initial = label.firstOrNull()?.uppercaseChar()?.toString() ?: "?"

            Box(
                modifier = modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(bgColor),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = initial,
                    color = textColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            }
        }
    }

    private fun getCategoryColors(category: String): Pair<Color, Color> {
        return when (category.lowercase()) {
            "social" -> Pair(Color(0xFF1E3A5F), Color(0xFF64B5F6))
            "game", "games" -> Pair(Color(0xFF3E1F47), Color(0xFFCE93D8))
            "productivity" -> Pair(Color(0xFF1B3E2B), Color(0xFF81C784))
            "entertainment" -> Pair(Color(0xFF4A2810), Color(0xFFFFB74D))
            "system" -> Pair(Color(0xFF2C2C2C), Color(0xFFB0BEC5))
            else -> Pair(Color(0xFF252033), Color(0xFFB39DDB))
        }
    }
}
