package com.example.data

import android.content.Context
import android.content.Intent

/**
 * Local no-op stub kept so remote Git syncs overwrite any stale copy
 * of AppCheckInitializer.kt. VoxPilot runs locally with zero external
 * initialization SDKs.
 */
@Suppress("UNUSED_PARAMETER")
fun configureAppCheck(context: Context, launchIntent: Intent? = null) {
    // No-op: no remote initialization required.
}
