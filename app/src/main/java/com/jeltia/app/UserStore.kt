package com.jeltia.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local user registry backed by SharedPreferences.
 *
 * A "user" in this context is an end-user of a health organisation who
 * registers on the device. Authentication is performed by matching both
 * the patient (user) number AND the organisation number — both must
 * match a registered entry.
 *
 * This is intentionally simple local storage. When a real backend
 * authentication service is integrated, this class can be replaced
 * without touching any other code — just swap the implementation of
 * [register], [login], and [findUser].
 */
object UserStore {

    private const val PREFS_NAME  = "jeltia_user_store"
    private const val KEY_USERS   = "users"

    data class User(
        val name:        String,
        val userNumber:  String,   // patient / client number
        val orgNumber:   String,   // organisation / health-company number
        val displayName: String = "",   // user-editable display name (Settings)
        val photoUri:    String = ""    // content:// or file:// URI of profile photo
    )

    // ── Write ─────────────────────────────────────────────────────────────────

    /**
     * Register a new user. Returns false if a user with the same
     * [userNumber] + [orgNumber] combination already exists.
     */
    fun register(context: Context, name: String, userNumber: String, orgNumber: String): Boolean {
        if (findUser(context, userNumber, orgNumber) != null) return false
        val users = loadAll(context).toMutableList()
        users.add(User(name = name, userNumber = userNumber, orgNumber = orgNumber))
        saveAll(context, users)
        return true
    }

    /**
     * Persist [displayName] and [photoUri] for the user identified by
     * [userNumber] + [orgNumber]. No-op if the user does not exist.
     */
    fun saveProfile(
        context: Context,
        userNumber: String,
        orgNumber: String,
        displayName: String,
        photoUri: String
    ) {
        val users = loadAll(context).toMutableList()
        val idx = users.indexOfFirst {
            it.userNumber == userNumber.trim() &&
            it.orgNumber.trim().equals(orgNumber.trim(), ignoreCase = true)
        }
        if (idx == -1) return
        users[idx] = users[idx].copy(displayName = displayName, photoUri = photoUri)
        saveAll(context, users)
    }

    // ── Read ──────────────────────────────────────────────────────────────────

    /**
     * Attempt login. Returns the matching [User] or null if not found.
     * Both [userNumber] and [orgNumber] must match exactly.
     */
    fun login(context: Context, userNumber: String, orgNumber: String): User? =
        findUser(context, userNumber, orgNumber)

    fun findUser(context: Context, userNumber: String, orgNumber: String): User? =
        loadAll(context).firstOrNull {
            it.userNumber == userNumber.trim() &&
            it.orgNumber.trim().equals(orgNumber.trim(), ignoreCase = true)
        }

    /** Wipes all stored users — used to clear legacy data after a schema change. */
    fun clearAll(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().remove(KEY_USERS).apply()
    }

    // ── Persistence ───────────────────────────────────────────────────────────

    private fun loadAll(context: Context): List<User> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_USERS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                User(
                    name        = obj.getString("name"),
                    userNumber  = obj.getString("userNumber"),
                    orgNumber   = obj.getString("orgNumber"),
                    displayName = obj.optString("displayName", ""),
                    photoUri    = obj.optString("photoUri", "")
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun saveAll(context: Context, users: List<User>) {
        val arr = JSONArray()
        users.forEach { u ->
            arr.put(JSONObject().apply {
                put("name",        u.name)
                put("userNumber",  u.userNumber)
                put("orgNumber",   u.orgNumber)
                put("displayName", u.displayName)
                put("photoUri",    u.photoUri)
            })
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_USERS, arr.toString())
            .apply()
    }
}
