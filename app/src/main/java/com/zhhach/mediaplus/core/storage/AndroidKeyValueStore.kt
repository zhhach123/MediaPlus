package com.zhhach.mediaplus.core.storage

import android.content.Context
import androidx.core.content.edit

class AndroidKeyValueStore(
    context: Context,
    prefsName: String
) : KeyValueStore {

    private val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    override fun getString(key: String, default: String): String =
        prefs.getString(key, default) ?: default

    override fun putString(key: String, value: String) {
        prefs.edit { putString(key, value) }
    }

    override fun getBoolean(key: String, default: Boolean): Boolean =
        prefs.getBoolean(key, default)

    override fun putBoolean(key: String, value: Boolean) {
        prefs.edit { putBoolean(key, value) }
    }

    override fun getInt(key: String, default: Int): Int =
        prefs.getInt(key, default)

    override fun putInt(key: String, value: Int) {
        prefs.edit { putInt(key, value) }
    }

    override fun getLong(key: String, default: Long): Long =
        prefs.getLong(key, default)

    override fun putLong(key: String, value: Long) {
        prefs.edit { putLong(key, value) }
    }

    override fun getStringSet(key: String, default: Set<String>): Set<String> =
        prefs.getStringSet(key, default)?.toSet() ?: default

    override fun putStringSet(key: String, value: Set<String>) {
        prefs.edit { putStringSet(key, value.toSet()) }
    }

    override fun remove(key: String) {
        prefs.edit { remove(key) }
    }
}
