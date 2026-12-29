package com.commit451.drebin451.ui

import android.content.Context
import androidx.datastore.core.FileStorage
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.PreferencesFileSerializer
import kotlinx.coroutines.Dispatchers

fun initHomeTabPreference(context: Context) {
    val app = context.applicationContext
    startHomeTabPreference(
        storage = FileStorage(PreferencesFileSerializer) {
            app.noBackupFilesDir.resolve("home.preferences_pb")
        },
        migration = SharedPreferencesMigration(app, "home", setOf(HOME_TAB_KEY.name)),
        dispatcher = Dispatchers.IO.limitedParallelism(1),
    )
}
