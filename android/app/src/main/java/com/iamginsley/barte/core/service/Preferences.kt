package com.iamginsley.barte.core.service

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * Small per-device settings. [myName] caches the account name, which lives on the server (profiles)
 * and is the same in every group. Without a store (demo, tests) nothing outlives the app.
 */
class Preferences(private val store: SharedPreferences? = null) {
    var myName: String = store?.getString("myName", null).orEmpty()
        set(value) {
            field = value.trim()
            store?.edit { putString("myName", field) }
        }

    var showsClosedGroups: Boolean = store?.getBoolean("showsClosedGroups", false) == true
        set(value) {
            field = value
            store?.edit { putBoolean("showsClosedGroups", value) }
        }

    /** Android asks for notifications only twice; after that only the settings help. */
    var askedForNotifications: Boolean = store?.getBoolean("askedForNotifications", false) == true
        set(value) {
            field = value
            store?.edit { putBoolean("askedForNotifications", value) }
        }

    companion object {
        fun of(context: Context) = Preferences(context.getSharedPreferences("barte", Context.MODE_PRIVATE))
    }
}
