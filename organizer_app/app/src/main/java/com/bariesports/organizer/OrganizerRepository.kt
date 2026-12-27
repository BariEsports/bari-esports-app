package com.bariesports.organizer

import android.content.Context
import java.io.File

class OrganizerRepository(context: Context) {
    private val dataFile = File(context.filesDir, "bari_organizer_data.json")

    fun load(): OrganizerStore {
        if (!dataFile.exists()) {
            val starter = Tournament(name = "Weekend Cup #1", mode = "Squad")
            val store = OrganizerStore(
                tournaments = listOf(starter),
                activeTournamentId = starter.id,
            )
            save(store)
            return store
        }
        return runCatching {
            OrganizerStore.fromJsonString(dataFile.readText(Charsets.UTF_8))
        }.getOrElse {
            val fallback = Tournament(name = "Weekend Cup #1", mode = "Squad")
            OrganizerStore(tournaments = listOf(fallback), activeTournamentId = fallback.id)
        }
    }

    fun save(store: OrganizerStore) {
        dataFile.writeText(store.toJsonString(), Charsets.UTF_8)
    }
}
