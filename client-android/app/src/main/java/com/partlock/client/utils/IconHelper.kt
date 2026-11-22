package com.partlock.client.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.Base64
import com.partlock.client.data.PreferencesManager
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * App Icon Pipeline Specialist - Client Icon Helper
 * Handles:
 * 1. App icon extraction & conversion to compact Base64 PNG.
 * 2. 3-tier boolean coordination: upload ONLY when Server (acceptIconUploads) AND Client (uploadAppIcons) permit.
 * 3. Graceful fallback and non-breaking sync: icon failures never break app inventory sync.
 */
object IconHelper {

    private const val TAG = "IconHelper"
    private const val ICON_SIZE_PX = 96 // 96x96 px: crisp & lightweight (~3-6 KB per icon)
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    // In-memory icon cache to avoid repeated extraction/encoding
    private val iconCache = ConcurrentHashMap<String, String>()

    // Thread pool for background icon processing & network calls
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    /**
     * Converts any Android Drawable to a fixed-size ARGB_8888 Bitmap.
     */
    fun drawableToBitmap(drawable: Drawable, sizePx: Int = ICON_SIZE_PX): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            val bm = drawable.bitmap
            if (bm.width == sizePx && bm.height == sizePx) return bm
            return Bitmap.createScaledBitmap(bm, sizePx, sizePx, true)
        }
        val width = if (drawable.intrinsicWidth > 0) drawable.intrinsicWidth else sizePx
        val height = if (drawable.intrinsicHeight > 0) drawable.intrinsicHeight else sizePx
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }

    /**
     * Compresses Bitmap to PNG and encodes as Base64 string.
     */
    fun bitmapToBase64(bitmap: Bitmap): String {
        val stream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        val bytes = stream.toByteArray()
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    /**
     * Extracts an application's icon as Base64-encoded PNG string.
     * Uses memory cache to prevent redundant work.
     */
    fun getAppIconBase64(context: Context, packageName: String, sizePx: Int = ICON_SIZE_PX): String? {
        val cached = iconCache[packageName]
        if (cached != null) return cached

        return try {
            val pm = context.packageManager
            val appInfo = pm.getApplicationInfo(packageName, 0)
            val drawable = pm.getApplicationIcon(appInfo)
            val bitmap = drawableToBitmap(drawable, sizePx)
            val base64 = bitmapToBase64(bitmap)
            iconCache[packageName] = base64
            base64
        } catch (e: Exception) {
            AppLogger.w(TAG, "Failed to extract icon for $packageName: ${e.message}")
            null
        }
    }

    /**
     * Extracts icons for a list of packages in bulk.
     */
    fun extractIcons(context: Context, packageNames: List<String>): Map<String, String> {
        val result = mutableMapOf<String, String>()
        for (pkg in packageNames) {
            val icon = getAppIconBase64(context, pkg)
            if (icon != null) {
                result[pkg] = icon
            }
        }
        return result
    }

    /**
     * Queries the server for its icon acceptance policy: GET /api/config -> { acceptIconUploads: Boolean }.
     */
    fun fetchServerAcceptsIconUploads(serverUrl: String, onResult: (Boolean) -> Unit) {
        if (serverUrl.isBlank()) {
            onResult(false)
            return
        }
        val normalizedUrl = serverUrl.trim().trimEnd('/')
        val url = "$normalizedUrl/api/config"
        val request = Request.Builder().url(url).get().build()

        httpClient.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                AppLogger.w(TAG, "Server icon config probe failed ($url): ${e.message}")
                onResult(false)
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val body = response.body?.string() ?: ""
                    if (response.isSuccessful && body.isNotBlank()) {
                        val obj = JSONObject(body)
                        val accepts = obj.optBoolean("acceptIconUploads", true)
                        AppLogger.d(TAG, "Server acceptIconUploads: $accepts")
                        onResult(accepts)
                    } else {
                        AppLogger.w(TAG, "Server config returned HTTP ${response.code}")
                        onResult(false)
                    }
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Failed to parse server config response: ${e.message}", e)
                    onResult(false)
                }
            }
        })
    }

    /**
     * 3-Tier Coordinated Decision Rule:
     * Icon upload occurs ONLY when BOTH Server permits (acceptIconUploads) AND Client permits (uploadAppIcons).
     */
    fun shouldUploadIcons(
        serverUrl: String,
        prefs: PreferencesManager,
        onResult: (Boolean) -> Unit
    ) {
        // Tier 2: Check Client setting first (local and fast)
        if (!prefs.uploadAppIcons) {
            AppLogger.d(TAG, "Icon upload skipped: disabled in Client settings (uploadAppIcons = false)")
            onResult(false)
            return
        }

        // Tier 1: Check Server setting
        fetchServerAcceptsIconUploads(serverUrl) { serverAccepts ->
            val permitted = serverAccepts && prefs.uploadAppIcons
            if (!serverAccepts) {
                AppLogger.d(TAG, "Icon upload skipped: Server rejects uploads (acceptIconUploads = false)")
            } else if (permitted) {
                AppLogger.d(TAG, "Icon upload permitted: Both Server and Client allow icon uploads")
            }
            onResult(permitted)
        }
    }

    /**
     * Uploads extracted app icons if and only if permitted by the 3-tier matrix.
     * Guaranteed safe: Never throws or breaks app synchronization.
     */
    fun uploadAppIcons(
        context: Context,
        prefs: PreferencesManager,
        packageNames: List<String>,
        onComplete: (Boolean) -> Unit = {}
    ) {
        if (prefs.serverUrl.isBlank() || !prefs.isPaired) {
            AppLogger.d(TAG, "uploadAppIcons skipped: unconfigured or unpaired")
            onComplete(false)
            return
        }

        shouldUploadIcons(prefs.serverUrl, prefs) { permitted ->
            if (!permitted) {
                // Completed gracefully without uploading
                onComplete(true)
                return@shouldUploadIcons
            }

            executor.execute {
                try {
                    AppLogger.d(TAG, "Extracting icons for ${packageNames.size} packages...")
                    val iconsMap = extractIcons(context, packageNames)
                    if (iconsMap.isEmpty()) {
                        AppLogger.d(TAG, "No icons extracted. Nothing to upload.")
                        mainHandler.post { onComplete(true) }
                        return@execute
                    }

                    val iconsJson = JSONObject()
                    for ((pkg, base64) in iconsMap) {
                        iconsJson.put(pkg, base64)
                    }

                    val payload = JSONObject().apply {
                        put("icons", iconsJson)
                    }

                    val url = "${prefs.serverUrl}/api/devices/${prefs.deviceId}/icons"
                    val clientToken = prefs.clientToken ?: ""

                    val request = Request.Builder()
                        .url(url)
                        .addHeader("Authorization", "Bearer $clientToken")
                        .addHeader("X-Client-Token", clientToken)
                        .post(payload.toString().toRequestBody(jsonMediaType))
                        .build()

                    AppLogger.d(TAG, "Uploading ${iconsMap.size} icons to $url...")
                    val response = httpClient.newCall(request).execute()
                    val ok = response.isSuccessful
                    val respBody = response.body?.string() ?: ""

                    if (ok) {
                        AppLogger.i(TAG, "Successfully uploaded ${iconsMap.size} app icons to server.")
                    } else {
                        AppLogger.w(TAG, "Server rejected icon upload: HTTP ${response.code} - $respBody")
                    }

                    mainHandler.post { onComplete(ok) }
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Non-fatal error uploading app icons: ${e.message}", e)
                    // Never fail caller on icon errors
                    mainHandler.post { onComplete(false) }
                }
            }
        }
    }

    /**
     * Clears in-memory icon cache.
     */
    fun clearCache() {
        iconCache.clear()
    }
}
