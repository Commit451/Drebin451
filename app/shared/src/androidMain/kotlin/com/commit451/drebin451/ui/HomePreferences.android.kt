package com.commit451.drebin451.ui

import android.content.Context
import androidx.datastore.core.FileStorage
import androidx.datastore.preferences.core.PreferencesFileSerializer
import kotlinx.coroutines.Dispatchers

fun initHomePreferences(context: Context) {
    val app = context.applicationContext
    startHomePreferences(Dispatchers.IO.limitedParallelism(1)) { name ->
        FileStorage(PreferencesFileSerializer) { app.noBackupFilesDir.resolve(name) }
    }
}
