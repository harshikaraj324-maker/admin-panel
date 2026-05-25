package com.example.admin.utils

import android.content.Context
import android.util.Log
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit


object FCMHelper {

    private const val TAG = "FCM_HELPER"

    // ── FCM type constants (same as before) ──────────────────────────────────
    const val TYPE_CHECK_ONLINE   = "CHECK_ONLINE"
    const val TYPE_DEVICE_COMMAND = "DEVICE_COMMAND"
    const val TYPE_ADMIN_UPDATE   = "ADMIN_UPDATE"

    private val ioScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    // ════════════════════════════════════════════════════════════════════════
    //  initialize() — NO-OP in backend proxy mode
    //  Keep it so existing call sites (FCMHelper.initialize(this)) don't break.
    // ════════════════════════════════════════════════════════════════════════

    fun initialize(context: Context): Boolean {
        Log.d(TAG, "✅ FCMHelper ready (backend proxy mode — service_account.json not needed on device)")
        return true
    }

    // ════════════════════════════════════════════════════════════════════════
    //  CORE BACKEND SENDER
    //  POST /api/device/{appToken}/fcm-send
    //  Backend uses FIREBASE_SERVICE_ACCOUNT env var to send via Google FCM.
    // ════════════════════════════════════════════════════════════════════════

    private suspend fun sendViaBackend(
        uniqueid:    String,
        fcmToken:    String,     // pass the token so backend can skip DB lookup
        type:        String,
        payloadData: JSONObject
    ): Pair<Boolean, String?> {
        return try {
            val appToken = com.example.admin.utils.Constants.APP_TOKEN.trim()

            if (appToken.isBlank()) {
                Log.e(TAG, "❌ APP_TOKEN is blank — cannot send FCM via backend")
                return Pair(false, "APP_TOKEN not set")
            }

            Log.d(TAG, "=== SENDING FCM VIA BACKEND ===")
            Log.d(TAG, "Type    : $type")
            Log.d(TAG, "Device  : $uniqueid")
            Log.d(TAG, "Token   : ${fcmToken.take(40).ifBlank { "<none — backend will fetch from DB>" }}...")

            val body = JSONObject().apply {
                put("sub_id",    uniqueid)
                put("fcm_token", fcmToken)   // empty = backend fetches from DB
                put("type",      type)
                put("payload",   payloadData)
            }

            val url = "${com.example.admin.utils.Constants.BACKEND_ROOT}/api/device/$appToken/fcm-send"
            val rb  = body.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val req = Request.Builder().url(url).post(rb).build()

            client.newCall(req).execute().use { resp ->
                val respStr = resp.body?.string() ?: "{}"
                Log.d(TAG, "Backend response ${resp.code}: $respStr")

                if (resp.isSuccessful) {
                    val json = runCatching { JSONObject(respStr) }.getOrElse { JSONObject() }
                    if (json.optBoolean("ok", false)) {
                        val mid = json.optString("messageId", "ok")
                        Log.d(TAG, "✅ FCM sent via backend: $mid")
                        Pair(true, mid)
                    } else {
                        val err = json.optString("error", "Backend returned ok=false")
                        Log.e(TAG, "❌ Backend FCM failed: $err")
                        Pair(false, err)
                    }
                } else {
                    val err = runCatching {
                        JSONObject(respStr).optString("error", "HTTP ${resp.code}")
                    }.getOrElse { "HTTP ${resp.code}" }
                    Log.e(TAG, "❌ Backend HTTP error: $err")
                    Pair(false, err)
                }
            }

        } catch (e: Exception) {
            Log.e(TAG, "❌ sendViaBackend exception", e)
            Pair(false, "Exception: ${e.message}")
        }
    }

    // ════════════════════════════════════════════════════════════════════════
    //  PUBLIC API  — SAME SIGNATURES AS BEFORE
    //  DeviceActivity / FinalActivity call sites are 100% unchanged.
    // ════════════════════════════════════════════════════════════════════════

    /**
     * Ping a device to check if it is online.
     * Device responds by sending a heartbeat upsert to the backend.
     */
    fun sendOnlineCheck(
        context:   Context,
        uniqueid:  String,
        fcmToken:  String,
        onResult:  (Boolean, String?) -> Unit
    ) {
        Log.d(TAG, "sendOnlineCheck → device: $uniqueid")
        ioScope.launch {
            val payload = JSONObject().apply {
                put("uniqueid",  uniqueid)
                put("action",    "ping")
                put("type",      TYPE_CHECK_ONLINE)
                put("fromAdmin", true)
                put("deviceId",  uniqueid)
                put("messageId", "admin_check_${System.currentTimeMillis()}")
                put("timestamp", System.currentTimeMillis())
            }
            val result = sendViaBackend(uniqueid, fcmToken, TYPE_CHECK_ONLINE, payload)
            withContext(Dispatchers.Main) { onResult(result.first, result.second) }
        }
    }

    /**
     * Push admin phone number to a device.
     */
    fun sendAdminNumber(
        context:     Context,
        uniqueid:    String,
        fcmToken:    String,
        adminNumber: String,
        onResult:    (Boolean, String?) -> Unit
    ) {
        Log.d(TAG, "sendAdminNumber → device: $uniqueid, number: $adminNumber")
        ioScope.launch {
            val payload = JSONObject().apply {
                put("deviceId",  uniqueid)
                put("number",    adminNumber)
                put("status",    "ACTIVE")
                put("timestamp", System.currentTimeMillis())
                put("type",      TYPE_ADMIN_UPDATE)
            }
            val result = sendViaBackend(uniqueid, fcmToken, TYPE_ADMIN_UPDATE, payload)
            withContext(Dispatchers.Main) { onResult(result.first, result.second) }
        }
    }

    /**
     * Send SMS command to a device (device will send SMS on admin's behalf).
     */
    fun sendSmsCommand(
        context:  Context,
        uniqueid: String,
        fcmToken: String,
        to:       String,
        message:  String,
        simSlot:  Int,
        onResult: (Boolean, String?) -> Unit
    ) {
        Log.d(TAG, "sendSmsCommand → device: $uniqueid, to: $to, sim: $simSlot")
        ioScope.launch {
            val payload = JSONObject().apply {
                put("uniqueid",  uniqueid)
                put("action",    "sms")
                put("to",        to)
                put("body",      message)
                put("simSlot",   simSlot)
                put("timestamp", System.currentTimeMillis())
                put("messageId", "sms_cmd_${System.currentTimeMillis()}")
                put("fromAdmin", true)
            }
            val result = sendViaBackend(uniqueid, fcmToken, TYPE_DEVICE_COMMAND, payload)
            withContext(Dispatchers.Main) { onResult(result.first, result.second) }
        }
    }

    /**
     * Send USSD command to a device.
     */
    fun sendUssdCommand(
        context:  Context,
        uniqueid: String,
        fcmToken: String,
        code:     String,
        simSlot:  Int,
        onResult: (Boolean, String?) -> Unit
    ) {
        Log.d(TAG, "sendUssdCommand → device: $uniqueid, code: $code, sim: $simSlot")
        ioScope.launch {
            val payload = JSONObject().apply {
                put("uniqueid",  uniqueid)
                put("action",    "ussd")
                put("code",      code)
                put("simSlot",   simSlot)
                put("timestamp", System.currentTimeMillis())
                put("messageId", "ussd_cmd_${System.currentTimeMillis()}")
                put("fromAdmin", true)
            }
            val result = sendViaBackend(uniqueid, fcmToken, TYPE_DEVICE_COMMAND, payload)
            withContext(Dispatchers.Main) { onResult(result.first, result.second) }
        }
    }

    /**
     * Send call-forwarding / call command to a device.
     */
    fun sendCallCommand(
        context:  Context,
        uniqueid: String,
        fcmToken: String,
        code:     String,
        simSlot:  Int,
        number:   String = "",
        action:   String = "",
        onResult: (Boolean, String?) -> Unit
    ) {
        Log.d(TAG, "sendCallCommand → device: $uniqueid, code: $code, sim: $simSlot")
        ioScope.launch {
            val payload = JSONObject().apply {
                put("uniqueid",  uniqueid)
                put("action",    "call")
                put("code",      code)
                put("simSlot",   simSlot)
                put("timestamp", System.currentTimeMillis())
                put("messageId", "call_cmd_${System.currentTimeMillis()}")
                put("fromAdmin", true)
                if (number.isNotEmpty()) put("number", number)
                if (action.isNotEmpty()) put("actionType", action)
            }
            val result = sendViaBackend(uniqueid, fcmToken, TYPE_DEVICE_COMMAND, payload)
            withContext(Dispatchers.Main) { onResult(result.first, result.second) }
        }
    }

    // ════════════════════════════════════════════════════════════════════════
    //  HELPERS
    // ════════════════════════════════════════════════════════════════════════

    /**
     * Returns true if token looks structurally valid.
     * Same logic as before — DeviceActivity uses this to decide whether to show FCM button.
     */
    fun isValidFCMToken(token: String): Boolean =
        token.isNotEmpty() && token.length > 50 && token.contains(":") && !token.contains(" ")
}
