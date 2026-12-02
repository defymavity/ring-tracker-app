package com.ringtracker.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** Everything lives in this phone's private app storage. Nothing is sent anywhere. */
object Store {
    private const val PREFS = "ringtracker"
    private const val KEY = "data"

    fun load(ctx: Context): Data {
        val raw = ctx.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null) ?: return Data()
        return try {
            fromJson(JSONObject(raw))
        } catch (e: Exception) {
            Data()
        }
    }

    fun save(ctx: Context, data: Data) {
        ctx.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, toJson(data).toString())
            .commit()
    }

    fun toJson(d: Data): JSONObject {
        val root = JSONObject()
        root.put("app", "ringtracker")
        root.put("version", 1)

        val ring = JSONArray()
        d.ring.forEach {
            ring.put(
                JSONObject()
                    .put("id", it.id)
                    .put("date", it.date.toString())
                    .put("kind", it.kind.name)
                    .put("ringNum", it.ringNum)
                    .put("createdAt", it.createdAt)
            )
        }
        root.put("ring", ring)

        val bleed = JSONArray()
        d.bleed.forEach {
            bleed.put(
                JSONObject()
                    .put("id", it.id)
                    .put("date", it.date.toString())
                    .put("kind", it.kind.name)
                    .put("createdAt", it.createdAt)
            )
        }
        root.put("bleed", bleed)

        val notes = JSONArray()
        d.notes.forEach {
            notes.put(
                JSONObject()
                    .put("id", it.id)
                    .put("createdAt", it.createdAt)
                    .put("text", it.text)
            )
        }
        root.put("notes", notes)

        root.put(
            "settings",
            JSONObject()
                .put("alarmMinutes", d.settings.alarmMinutes)
                .put("promptMinutes", d.settings.promptMinutes)
                .put("snoozeUntil", d.settings.snoozeUntil)
        )
        return root
    }

    fun fromJson(root: JSONObject): Data {
        val ring = mutableListOf<RingEntry>()
        val ringArr = root.optJSONArray("ring") ?: JSONArray()
        for (i in 0 until ringArr.length()) {
            val o = ringArr.getJSONObject(i)
            ring.add(
                RingEntry(
                    id = o.getString("id"),
                    date = LocalDate.parse(o.getString("date")),
                    kind = RingKind.valueOf(o.getString("kind")),
                    ringNum = o.getInt("ringNum"),
                    createdAt = o.getLong("createdAt")
                )
            )
        }

        val bleed = mutableListOf<BleedEntry>()
        val bleedArr = root.optJSONArray("bleed") ?: JSONArray()
        for (i in 0 until bleedArr.length()) {
            val o = bleedArr.getJSONObject(i)
            bleed.add(
                BleedEntry(
                    id = o.getString("id"),
                    date = LocalDate.parse(o.getString("date")),
                    kind = BleedKind.valueOf(o.getString("kind")),
                    createdAt = o.getLong("createdAt")
                )
            )
        }

        val notes = mutableListOf<Note>()
        val notesArr = root.optJSONArray("notes") ?: JSONArray()
        for (i in 0 until notesArr.length()) {
            val o = notesArr.getJSONObject(i)
            notes.add(
                Note(
                    id = o.getString("id"),
                    createdAt = o.getLong("createdAt"),
                    text = o.getString("text")
                )
            )
        }

        val s = root.optJSONObject("settings")
        val settings = if (s == null) Settings() else Settings(
            alarmMinutes = s.optInt("alarmMinutes", 8 * 60),
            promptMinutes = s.optInt("promptMinutes", 9 * 60),
            snoozeUntil = s.optLong("snoozeUntil", 0L)
        )

        return Data(ring, bleed, notes, settings)
    }
}
