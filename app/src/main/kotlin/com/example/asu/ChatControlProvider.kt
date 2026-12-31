package com.example.asu

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Looper
import android.os.Process

/** Private control inbox. Other processes may request a pause or stop, never
 * resume, set preferences or receive Chat data. The owner performs the write. */
class ChatControlProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (Binder.getCallingUid() != Process.myUid() || Looper.myLooper() == Looper.getMainLooper()) return null
        val app = context ?: return null
        val next = ExecutionControl.State.values().firstOrNull { it.name == method } ?: return null
        val expected = ExecutionControl.State.values().firstOrNull { it.name == arg } ?: return null
        if (next == ExecutionControl.State.ACTIVE || !ChatOwner.acquire(app)) return null
        val result = ExecutionControl.change(app, expected, next)
        return Bundle().apply { putString("result", result) }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    internal companion object {
        fun request(app: Context, expected: ExecutionControl.State, next: ExecutionControl.State): String {
            val unavailable = "Kontrol belum dikonfirmasi. Periksa Aktivitas."
            if (next == ExecutionControl.State.ACTIVE || Looper.myLooper() == Looper.getMainLooper()) return unavailable
            return runCatching {
                app.contentResolver.call(Uri.parse("content://${app.packageName}.chat.control"),
                    next.name, expected.name, null)?.getString("result")
            }.getOrNull() ?: unavailable
        }
    }
}
