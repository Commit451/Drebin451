package com.commit451.drebin451.file

/** Android may hand an APK to the installer or save a regular file to a chosen destination. */
enum class InstallPhase { Idle, Downloading, Installing, Saved, Error }
