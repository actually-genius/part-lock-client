package com.partlock.controller.utils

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
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.partlock.controller.data.AccountManager
import okhttp3.*
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * App Icon Pipeline Specialist - Controller Icon Loader & Fallback Renderer
 * Handles:
 * 1. Independent controller displayAppIcons setting gating.
 * 2. Background fetching and memory caching of decoded Bitmap icons from server.
 * 3. Graceful fallback rendering with elegant category-tinted cards when icons are missing or disabled.
 */
object IconLoader {

    private const val TAG = "IconLoader"

    // In-memory cache for decoded app icon Bitmaps (keyed by "$deviceId:$packageName" and "$packageName")
    private val iconCache = ConcurrentHashMap<String, Bitmap>()
    private val pendingFetches = ConcurrentHashMap.newKeySet<String>()

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    /**
     * Decodes Base64-encoded PNG string into an Android Bitmap.
     */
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

    /**
     * Retrieves cached icon for a package, if available.
     */
    fun getCachedIcon(packageName: String, deviceId: String? = null): Bitmap? {
        if (deviceId != null) {
            val scoped = iconCache["$deviceId:$packageName"]
            if (scoped != null) return scoped
        }
        return iconCache[packageName]
    }

    /**
     * Asynchronously fetches device icons from the server.
     * Controlled strictly by Controller displayAppIcons setting.
     */
    fun fetchDeviceIcons(
        serverUrl: String,
        deviceId: String,
        authToken: String?,
        displayAppIcons: Boolean,
        onComplete: (Map<String, Bitmap>) -> Unit = {}
    ) {
        // Independent Controller-tier check
        if (!displayAppIcons) {
            AppLogger.d(TAG, "fetchDeviceIcons skipped: displayAppIcons is disabled in Controller settings")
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
                        val root = JSONObject(body)
                        val iconsObj = root.optJSONObject("icons")
                        if (iconsObj != null) {
                            val keys = iconsObj.keys()
                            while (keys.hasNext()) {
                                val pkg = keys.next()
                                val base64Str = iconsObj.optString(pkg)
                                if (base64Str.isNotBlank()) {
                                    val bitmap = decodeBase64ToBitmap(base64Str)
                                    if (bitmap != null) {
                                        iconCache["$deviceId:$pkg"] = bitmap
                                        iconCache[pkg] = bitmap
                                        decodedMap[pkg] = bitmap
                                    }
                                }
                            }
                        }
                        AppLogger.i(TAG, "Loaded and cached ${decodedMap.size} app icons for device $deviceId")
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "Error parsing icons JSON: ${e.message}", e)
                    }

                    mainHandler.post { onComplete(decodedMap) }
                }
            }
        })
    }

    /**
     * Composable that renders an app icon if available and enabled,
     * or an elegant category-tinted placeholder if disabled or unavailable.
     */
    @Composable
    fun AppIconView(
        packageName: String,
        label: String,
        category: String,
        isBlocked: Boolean,
        displayAppIcons: Boolean,
        deviceId: String? = null,
        modifier: Modifier = Modifier.size(42.dp)
    ) {
        val bitmap = if (displayAppIcons) {
            remember(packageName, deviceId, displayAppIcons) {
                getCachedIcon(packageName, deviceId)
            }
        } else {
            null
        }

        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = label,
                modifier = modifier.clip(RoundedCornerShape(10.dp)),
                contentScale = ContentScale.Crop
            )
        } else {
            // Elegant category/app fallback placeholder
            val (bgColor, textColor) = if (isBlocked) {
                Pair(Color(0xFFEF4444).copy(alpha = 0.2f), Color(0xFFEF4444))
            } else {
                when (category.lowercase()) {
                    "social" -> Pair(Color(0xFF06B6D4).copy(alpha = 0.2f), Color(0xFF06B6D4))
                    "games" -> Pair(Color(0xFFA855F7).copy(alpha = 0.2f), Color(0xFFA855F7))
                    "entertainment" -> Pair(Color(0xFFF43F5E).copy(alpha = 0.2f), Color(0xFFF43F5E))
                    "productivity" -> Pair(Color(0xFF10B981).copy(alpha = 0.2f), Color(0xFF10B981))
                    "communication" -> Pair(Color(0xFFF59E0B).copy(alpha = 0.2f), Color(0xFFF59E0B))
                    else -> Pair(Color(0xFF64748B).copy(alpha = 0.2f), Color(0xFF94A3B8))
                }
            }

            Box(
                modifier = modifier.background(bgColor, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label.take(1).uppercase(),
                    color = textColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            }
        }
    }

    /**
     * Clears cached Bitmaps.
     */
    fun clearCache() {
        iconCache.clear()
        pendingFetches.clear()
    }
}
