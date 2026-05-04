package com.familycontrol.child

import android.app.*
import android.content.Intent
import android.os.IBinder
import android.provider.CallLog
import android.provider.Telephony
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStreamReader

class MonitoringService : Service() {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val client = OkHttpClient()
    private lateinit var config: JSONObject
    private lateinit var inviteCode: String

    override fun onCreate() {
        super.onCreate()
        config = JSONObject(assets.open("config.json").bufferedReader().readText())
        val prefs = getSharedPreferences("family_guard", MODE_PRIVATE)
        inviteCode = prefs.getString("invite_code", config.optString("invite_code", "")) ?: ""
        createNotificationChannel()
        startForeground(1, buildNotification())
        startSync()
    }

    private fun startSync() {
        scope.launch {
            while (isActive) {
                syncSms()
                syncCalls()
                delay(config.optLong("sync_interval_minutes", 5) * 60 * 1000)
            }
        }
    }

    private suspend fun syncSms() = withContext(Dispatchers.IO) {
        val cursor = contentResolver.query(
            Telephony.Sms.CONTENT_URI, null, null, null, Telephony.Sms.DEFAULT_SORT_ORDER
        ) ?: return@withContext
        val array = JSONArray()
        var count = 0
        while (cursor.moveToNext() && count < 50) {
            val obj = JSONObject()
            obj.put("invite_code", inviteCode)
            obj.put("phone_number", cursor.getString(cursor.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)) ?: "")
            obj.put("message_content", cursor.getString(cursor.getColumnIndexOrThrow(Telephony.Sms.BODY)) ?: "")
            val type = cursor.getInt(cursor.getColumnIndexOrThrow(Telephony.Sms.TYPE))
            obj.put("message_type", if (type == Telephony.Sms.MESSAGE_TYPE_INBOX) "incoming" else "outgoing")
            obj.put("timestamp", cursor.getLong(cursor.getColumnIndexOrThrow(Telephony.Sms.DATE)).toString())
            array.put(obj); count++
        }
        cursor.close()
        if (array.length() > 0) postData("/api/sync/sms", array)
    }

    private suspend fun syncCalls() = withContext(Dispatchers.IO) {
        val cursor = contentResolver.query(
            CallLog.Calls.CONTENT_URI, null, null, null, CallLog.Calls.DEFAULT_SORT_ORDER
        ) ?: return@withContext
        val array = JSONArray()
        var count = 0
        while (cursor.moveToNext() && count < 50) {
            val obj = JSONObject()
            obj.put("invite_code", inviteCode)
            obj.put("phone_number", cursor.getString(cursor.getColumnIndexOrThrow(CallLog.Calls.NUMBER)) ?: "")
            obj.put("contact_name", cursor.getString(cursor.getColumnIndexOrThrow(CallLog.Calls.CACHED_NAME)) ?: "")
            val t = cursor.getInt(cursor.getColumnIndexOrThrow(CallLog.Calls.TYPE))
            obj.put("call_type", when(t) { CallLog.Calls.INCOMING_TYPE -> "incoming"; CallLog.Calls.OUTGOING_TYPE -> "outgoing"; else -> "missed" })
            obj.put("duration_seconds", cursor.getLong(cursor.getColumnIndexOrThrow(CallLog.Calls.DURATION)))
            obj.put("timestamp", cursor.getLong(cursor.getColumnIndexOrThrow(CallLog.Calls.DATE)).toString())
            array.put(obj); count++
        }
        cursor.close()
        if (array.length() > 0) postData("/api/sync/calls", array)
    }

    private fun postData(path: String, data: JSONArray) {
        val baseUrl = config.optString("server_url", "")
        val body = data.toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url("${baseUrl}${path}")
            .addHeader("X-Invite-Code", inviteCode)
            .post(body).build()
        try { client.newCall(request).execute() } catch (_: Exception) {}
    }

    private fun createNotificationChannel() {
        val ch = NotificationChannel("monitoring", "Family Guard", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    private fun buildNotification() = NotificationCompat.Builder(this, "monitoring")
        .setContentTitle("Family Guard").setContentText("Protection active")
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setPriority(NotificationCompat.PRIORITY_LOW).build()

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() { super.onDestroy(); scope.cancel() }
}