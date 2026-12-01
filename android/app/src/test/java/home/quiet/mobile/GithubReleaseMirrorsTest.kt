package home.quiet.mobile

import home.quiet.mobile.release.GithubReleaseMirrors
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubReleaseMirrorsTest {
    @Test fun bothProductReleaseUrlsUseMirrorsBeforeTheirCanonicalSource() {
        val television = "https://github.com/BeatsAD/quiet-tv/releases/download/v2.1.6/QuietTV.apk"
        val assistant = "https://raw.githubusercontent.com/BeatsAD/quiet-tv-mobile/main/updates/mobile.json"
        for (url in listOf(television, assistant)) {
            val sources = GithubReleaseMirrors.candidates(url)
            assertEquals(url, sources.last())
            assertEquals(GithubReleaseMirrors.mirrorHosts, sources.dropLast(1).map { URI(it).host }.toSet())
            assertTrue(sources.dropLast(1).all { URI(it).rawPath == "/$url" })
        }
    }

    @Test fun anExplicitGithubPagesSourceKeepsItsOwnDownloadRoute() {
        val site = "https://beatsad.github.io/quiet-tv-mobile/updates/mobile.json"
        assertEquals(listOf(site), GithubReleaseMirrors.candidates(site))
    }

    @Test fun redirectsKeepHttpsAndTrustedHostsAndAvoidRetryingGithubThroughAMirror() {
        val canonical = "https://github.com/BeatsAD/quiet-tv/releases/download/v2.1.6/QuietTV.apk"
        val mirror = GithubReleaseMirrors.candidates(canonical).first()
        val hosts = GithubReleaseMirrors.mirrorHosts + GithubReleaseMirrors.githubHosts + GithubReleaseMirrors.assetHosts
        assertFalse(GithubReleaseMirrors.redirectAllowed(mirror, URI(canonical), hosts))
        val asset = URI("https://release-assets.githubusercontent.com/file.apk?ticket=valid")
        assertTrue(GithubReleaseMirrors.redirectAllowed(mirror, asset, hosts))
        assertTrue(GithubReleaseMirrors.redirectAllowed(canonical, asset, hosts))
        assertFalse(GithubReleaseMirrors.redirectAllowed(mirror, URI("http://release-assets.githubusercontent.com/file.apk"), hosts))
        assertFalse(GithubReleaseMirrors.redirectAllowed(mirror, URI("https://unknown.example/file.apk"), hosts))
    }
}
