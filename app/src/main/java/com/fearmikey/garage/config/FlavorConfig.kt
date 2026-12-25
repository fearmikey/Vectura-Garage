package com.fearmikey.garage.config

import android.content.Context
import com.fearmikey.garage.BuildConfig
import com.fearmikey.garage.util.UrlLauncher

/**
 * Configuration utilities for the Garage application.
 *
 * NOTE: Garage is strictly a 100% FOSS application. Do not add proprietary Google
 * Play Services integrations or non-free dependencies to this project.
 */
object FlavorConfig {
    const val isVinScannerSupported = true

    /**
     * Donation and affiliate UI: the "Support Vectura Garage" prompt, the Buy Me a Coffee links
     * (Settings, setup guide) and the affiliate "Store" tab with its switches. On in the
     * F-Droid/GitHub build, compiled out of the Google Play build (`-Pdistribution=play`), where
     * links to outside payments break Play's payments policy. A compile-time constant, so the
     * Play build carries none of that code. See docs/PLAY_RELEASE.md.
     */
    const val donationsEnabled: Boolean = !BuildConfig.PLAY_BUILD

    fun launchOssLicenses(context: Context) {
        // UrlLauncher shows a toast instead of crashing when no browser is installed.
        UrlLauncher.openUrl(context, "https://github.com/fearmikey/Vectura-Garage/blob/master/LICENSE")
    }
}
