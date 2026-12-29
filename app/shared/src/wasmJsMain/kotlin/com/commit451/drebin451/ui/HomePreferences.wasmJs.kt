package com.commit451.drebin451.ui

import androidx.datastore.core.okio.WebLocalStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import kotlinx.coroutines.Dispatchers

fun initHomePreferences() {
    startHomePreferences(Dispatchers.Main.immediate) { name ->
        WebLocalStorage(serializer = PreferencesSerializer, name = "drebin451.$name")
    }
}