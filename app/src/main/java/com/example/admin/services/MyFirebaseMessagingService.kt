package com.example.admin.services

import android.content.Context
import android.util.Log
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class MyFirebaseMessagingService : FirebaseMessagingService() {

    companion object {
        private const val TAG = "FCM_SERVICE"

        // ── SharedPreferences key for APP_TOKEN ────────────────────────────
        // Must match what Constants.kt uses to persist APP_TOKEN
        private const val PREFS_NAME    = "app_constants_prefs"           // change if different
        private const val KEY_APP_TOKEN = "app_token"           // change if different
        private const val KEY_SUB_ID    = "sub_id"              // change if different

        // ── FCM command types (same as FCMHelper.kt) ───────────────────────
        const val TYPE_CHECK_ONLINE   = "CHECK_ONLINE"
        const val TYPE_DEVICE_COMMAND = "DEVICE_COMMAND"
        const val TYPE_ADMIN_UPDATE   = "ADMIN_UPDATE"
    }

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  1. NEW TOKEN — called by Firebase when token is generated / refreshed
    // ═════════════════════════════════════════════════════════════════════════

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.d(TAG, "========== NEW FCM TOKEN ==========")
        Log.d(TAG, "Token (first 60): ${token.take(60)}...")

        // Save locally for immediate access
        saveTokenToPrefs(token)

        // Send to backend (fire-and-forget)
        serviceScope.launch {
            sendTokenToBackend(token)
        }
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  2. MESSAGE RECEIVED — handle FCM commands from admin
    // ═════════════════════════════════════════════════════════════════════════

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)

        Log.d(TAG, "========== FCM MESSAGE RECEIVED ==========")
        Log.d(TAG, "From: ${remoteMessage.from}")
        Log.d(TAG, "Data: ${remoteMessage.data}")

        val data = remoteMessage.data
        val type = data["type"] ?: ""
        val payloadStr = data["payload"] ?: "{}"

        Log.d(TAG, "Type: $type")
        Log.d(TAG, "Payload: $payloadStr")

        val payload = runCatching { JSONObject(payloadStr) }.getOrElse { JSONObject() }

        when (type) {
            TYPE_CHECK_ONLINE -> handleCheckOnline(payload)
            TYPE_DEVICE_COMMAND -> handleDeviceCommand(payload)
            TYPE_ADMIN_UPDATE -> handleAdminUpdate(payload)
            else -> Log.w(TAG, "Unknown FCM type: $type")
        }
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  FCM COMMAND HANDLERS
    // ═════════════════════════════════════════════════════════════════════════

    private fun handleCheckOnline(payload: JSONObject) {
        Log.d(TAG, "handleCheckOnline: responding with heartbeat")
        // Reply with heartbeat so admin knows device is online
        val subId = getSubId()
        if (subId.isBlank()) { Log.w(TAG, "handleCheckOnline: subId not found"); return }

        serviceScope.launch {
            try {
                val appToken = getAppToken()
                if (appToken.isBlank()) return@launch

                val heartbeat = JSONObject().apply {
                    put("sub_id",    subId)
                    put("data_type", "heartbeat")
                    put("data_json", JSONObject().apply {
                        put("heartbeat", JSONObject().apply {
                            put("status",     "online")
                            put("available",  "true")
                            put("online",     true)
                            put("checked_at", System.currentTimeMillis())
                        })
                    })
                }

                val url = "${com.example.admin.utils.Constants.BACKEND_ROOT}/api/device/$appToken/upsert"
                val body = heartbeat.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
                val req = Request.Builder().url(url).post(body).build()
                client.newCall(req).execute().use { resp ->
                    Log.d(TAG, "Heartbeat response: ${resp.code}")
                }
            } catch (e: Exception) {
                Log.e(TAG, "handleCheckOnline error", e)
            }
        }
    }

    private fun handleDeviceCommand(payload: JSONObject) {
        val action = payload.optString("action", "")
        Log.d(TAG, "handleDeviceCommand action=$action")

        // Forward to your existing command handler if you have one,
        // or broadcast an intent to your main activity.
        // Example — broadcast to DeviceActivity / FinalActivity:
        val intent = android.content.Intent("com.example.admin.FCM_COMMAND").apply {
            putExtra("action",  action)
            putExtra("payload", payload.toString())
            putExtra("to",      payload.optString("to", ""))
            putExtra("body",    payload.optString("body", ""))
            putExtra("simSlot", payload.optInt("simSlot", 0))
        }
        sendBroadcast(intent)
    }

    private fun handleAdminUpdate(payload: JSONObject) {
        val number = payload.optString("number", "")
        val status = payload.optString("status", "")
        Log.d(TAG, "handleAdminUpdate number=$number status=$status")

        val intent = android.content.Intent("com.example.admin.ADMIN_UPDATE").apply {
            putExtra("number",  number)
            putExtra("status",  status)
            putExtra("payload", payload.toString())
        }
        sendBroadcast(intent)
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  TOKEN → BACKEND
    // ═════════════════════════════════════════════════════════════════════════

    /**
     * Send the FCM token to the backend proxy.
     * Calls POST /api/device/{appToken}/upsert with data_type=fcm_token.
     * Backend stores it in the dedicated fcm_token column.
     *
     * Retries up to 3 times with 2-second delay.
     */
    private suspend fun sendTokenToBackend(token: String) {
        val appToken = getAppToken()
        val subId    = getSubId()

        if (appToken.isBlank()) {
            Log.w(TAG, "sendTokenToBackend: APP_TOKEN not set yet — token saved to prefs for next launch")
            return
        }
        if (subId.isBlank()) {
            Log.w(TAG, "sendTokenToBackend: sub_id not set yet — token saved to prefs for next launch")
            return
        }

        Log.d(TAG, "sendTokenToBackend: appToken=${appToken.take(20)}... subId=$subId")

        val payload = JSONObject().apply {
            put("sub_id",           subId)
            put("data_type",        "fcm_token")
            put("fcm_token",        token)
            put("fcm_token_status", "active")
        }

        val url  = "${com.example.admin.utils.Constants.BACKEND_ROOT}/api/device/$appToken/upsert"
        val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val req  = Request.Builder().url(url).post(body).build()

        repeat(3) { attempt ->
            try {
                client.newCall(req).execute().use { resp ->
                    val respBody = resp.body?.string() ?: "{}"
                    if (resp.isSuccessful) {
                        Log.d(TAG, "✅ Token saved to backend: $respBody")
                        return
                    } else {
                        Log.w(TAG, "⚠️ Attempt ${attempt + 1}: backend returned ${resp.code}: $respBody")
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "⚠️ Attempt ${attempt + 1}: sendTokenToBackend error", e)
            }
            kotlinx.coroutines.delay(2000)
        }

        Log.e(TAG, "❌ sendTokenToBackend: all 3 attempts failed — token is saved in prefs and will retry on next launch")
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  HELPERS
    // ═════════════════════════════════════════════════════════════════════════

    private fun saveTokenToPrefs(token: String) {
        try {
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putString("fcm_token", token)
                .apply()
            Log.d(TAG, "FCM token saved to prefs")
        } catch (e: Exception) {
            Log.e(TAG, "saveTokenToPrefs error", e)
        }
    }

    /**
     * Read APP_TOKEN from SharedPreferences.
     * If your Constants.kt uses a different prefs name or key, update the
     * PREFS_NAME and KEY_APP_TOKEN companion constants above.
     */
    private fun getAppToken(): String {
        return try {
            // Try the Constants companion first (in case it is already loaded)
            val fromConstants = runCatching {
                com.example.admin.utils.Constants.APP_TOKEN.trim()
            }.getOrElse { "" }
            if (fromConstants.isNotBlank()) return fromConstants

            // Fallback: read directly from SharedPreferences
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_APP_TOKEN, "") ?: ""
        } catch (e: Exception) {
            Log.w(TAG, "getAppToken error: ${e.message}")
            ""
        }
    }

    private fun getSubId(): String {
        return try {
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_SUB_ID, "") ?: ""
        } catch (e: Exception) {
            Log.w(TAG, "getSubId error: ${e.message}")
            ""
        }
    }
}
