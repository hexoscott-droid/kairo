package com.kairo.android.control.actions

import android.content.Context
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import com.kairo.android.BuildConfig
import com.kairo.android.control.permissions.PermissionGuard
import com.kairo.android.notifications.NotificationStore
import org.json.JSONArray
import org.json.JSONObject

/** Estado do telefone enviado ao cerebro antes de cada pedido. Nada e inventado. */
object DeviceSnapshot {

    fun simHandles(context: Context): List<PhoneAccountHandle> {
        if (!PermissionGuard(context).isGranted(android.Manifest.permission.READ_PHONE_STATE)) {
            return emptyList()
        }
        val tm = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        return try {
            tm.callCapablePhoneAccounts
        } catch (e: SecurityException) {
            emptyList()
        }
    }

    fun simLabel(context: Context, handle: PhoneAccountHandle): String {
        val tm = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        return try {
            tm.getPhoneAccount(handle)?.label?.toString().orEmpty()
        } catch (e: SecurityException) {
            ""
        }
    }

    fun build(context: Context): JSONObject {
        val sims = JSONArray()
        simHandles(context).forEachIndexed { i, handle ->
            sims.put(JSONObject().put("index", i).put("label", simLabel(context, handle)))
        }
        return JSONObject()
            .put("sims", sims)
            .put("notification_access", PermissionGuard(context).notificationAccessGranted())
            .put("notifications", NotificationStore.toJson())
            .put("news_base_url", BuildConfig.NEWS_BASE_URL)
    }
}
