package com.niro.authentication.data

import android.content.Context

/** Non-secret settings only (theme, auto-lock time, PIN attempt counter). */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("niro_prefs", Context.MODE_PRIVATE)

    /** 0 = follow system, 1 = light, 2 = dark, 3 = AMOLED black. */
    var themeMode: Int
        get() = sp.getInt("theme", 0)
        set(value) = sp.edit().putInt("theme", value).apply()

    var autoLockSeconds: Int
        get() = sp.getInt("autolock", 30)
        set(value) = sp.edit().putInt("autolock", value).apply()

    var failedAttempts: Int
        get() = sp.getInt("failed", 0)
        set(value) = sp.edit().putInt("failed", value).apply()

    var lockoutUntil: Long
        get() = sp.getLong("lockout_until", 0L)
        set(value) = sp.edit().putLong("lockout_until", value).apply()

    fun clear() = sp.edit().clear().apply()
}
