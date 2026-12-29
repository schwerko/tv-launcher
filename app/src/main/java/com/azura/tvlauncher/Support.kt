package com.azura.tvlauncher

/**
 * Voluntary tips. From 2.0 the app is free; a tip goes wholly to the developer and unlocks
 * nothing, which is what keeps it outside Google Play's billing rules and inside the
 * non-commercial terms of the free services the app uses (Open-Meteo names tip jars as allowed).
 * Never tie a feature, badge or message to having tipped. The app cannot tell whether anyone
 * tipped, and must not try to: the "I sent a tip" show (ThanksView) is there for everyone who presses it.
 */
object Support {
    /** The tip page, shown as a QR code under Settings. While empty, the Settings entry is hidden. */
    const val URL = "https://ko-fi.com/schwerko"
}
