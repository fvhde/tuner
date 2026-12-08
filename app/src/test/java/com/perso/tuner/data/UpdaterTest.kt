package com.perso.tuner.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {

    @Test
    fun comparesVersionsAsNumbers() {
        assertTrue(isNewer("0.2.0", "0.1.0"))
        assertTrue(isNewer("v0.10.0", "0.9.3"))
        assertTrue(isNewer("1.0", "0.9.9"))
        assertFalse(isNewer("0.2.0", "0.2.0"))
        assertFalse(isNewer("0.1.9", "0.2.0"))
    }

    @Test
    fun aBuildMadeAfterTheReleaseIsNotOfferedThatRelease() {
        // What `git describe` gives a build made three commits after the v0.2.0 tag.
        assertFalse(isNewer("0.2.0", "0.2.0-3-gabc1234"))
        assertTrue(isNewer("0.3.0", "0.2.0-3-gabc1234"))
    }

    @Test
    fun readsTheApkOfARelease() {
        val body = """{"tag_name":"v0.3.0","assets":[
            {"name":"notes.txt","browser_download_url":"https://example.org/notes.txt"},
            {"name":"Tuner-v0.3.0.apk","browser_download_url":"https://example.org/Tuner-v0.3.0.apk"}]}"""
        assertEquals(AppRelease("0.3.0", "https://example.org/Tuner-v0.3.0.apk"), parseRelease(body))
    }

    @Test
    fun aReleaseWithoutAnApkIsNoUpdate() {
        assertNull(parseRelease("""{"tag_name":"v0.3.0","assets":[]}"""))
        assertNull(parseRelease("""{"message":"Not Found"}"""))
        assertNull(parseRelease("not json"))
    }
}
