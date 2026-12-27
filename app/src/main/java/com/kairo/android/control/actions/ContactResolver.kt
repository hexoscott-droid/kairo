package com.kairo.android.control.actions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.kairo.android.control.ActionPolicy

/**
 * Resolve a recipient to a real phone number. Numbers pass through; names
 * need READ_CONTACTS permission and an exact/partial match in the contacts
 * provider. If no contact exists the action fails; no number is invented.
 */
class ContactResolver(private val context: Context) {
    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED

    fun resolveNumber(target: String): Result<String> {
        val raw = target.trim()
        if (raw.isEmpty()) return Result.failure(Exception("destinatario em falta"))
        val digits = raw.replace(Regex("[^0-9+]"), "")
        if (digits.length >= 3) return Result.success(digits)
        if (!hasPermission()) {
            return Result.failure(
                Exception("preciso de permissao para ler os contactos")
            )
        }
        return try {
            val wanted = ActionPolicy.normalize(raw)
            var exact: String? = null
            var partial: String? = null
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} COLLATE NOCASE ASC"
            )?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
                )
                val numberIndex = cursor.getColumnIndex(
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                )
                if (nameIndex < 0 || numberIndex < 0) {
                    return Result.failure(Exception("nao consegui ler os contactos"))
                }
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIndex) ?: continue
                    val number = cursor.getString(numberIndex) ?: continue
                    val clean = number.replace(Regex("[^0-9+]"), "")
                    if (clean.length < 3) continue
                    val normName = ActionPolicy.normalize(name)
                    if (normName == wanted && exact == null) {
                        exact = clean
                        break
                    }
                    if (partial == null && normName.contains(wanted)) {
                        partial = clean
                    }
                }
            }
            (exact ?: partial)?.let { Result.success(it) }
                ?: Result.failure(Exception("nao encontrei o contacto '$raw'"))
        } catch (e: SecurityException) {
            Result.failure(Exception("permissao de contactos em falta"))
        } catch (e: Exception) {
            Result.failure(Exception("nao consegui ler os contactos"))
        }
    }
}
