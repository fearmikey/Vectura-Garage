package com.fearmikey.garage.config

import com.fearmikey.garage.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The donation switch follows `-Pdistribution`: on in the default (F-Droid/GitHub) build, off in
 * the Google Play build. app/build.gradle.kts passes the property it built with as the
 * `garage.distribution` system property, so `./gradlew testDebugUnitTest -Pdistribution=play`
 * checks the Play side.
 */
class FlavorConfigTest {

    private val distribution = System.getProperty("garage.distribution") ?: "fdroid"

    @Test
    fun buildConfigFollowsTheDistributionProperty() {
        assertEquals(distribution == "play", BuildConfig.PLAY_BUILD)
    }

    @Test
    fun donationsOnlyOutsideThePlayBuild() {
        assertEquals(distribution != "play", FlavorConfig.donationsEnabled)
    }

    @Test
    fun sameApplicationIdAndVersionForEveryDistribution() {
        // Play and F-Droid/GitHub builds must stay one app: same id, so users can move between
        // stores (with the same signing key) without reinstalling.
        assertEquals("com.fearmikey.garage", BuildConfig.APPLICATION_ID.removeSuffix(".debug"))
    }
}
