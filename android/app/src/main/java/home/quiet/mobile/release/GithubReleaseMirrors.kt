package home.quiet.mobile.release

import java.net.URI

/** Mirror addresses are transport details. Manifests continue to sign canonical release URLs. */
internal object GithubReleaseMirrors {
    private val hosts = listOf("ghfast.top", "gh-proxy.com", "v4.gh-proxy.org")
    val mirrorHosts: Set<String> = hosts.toSet()
    val githubHosts = setOf("github.com", "raw.githubusercontent.com")
    val assetHosts = setOf("objects.githubusercontent.com", "release-assets.githubusercontent.com")

    fun candidates(canonical: String): List<String> {
        val mirrors = if (URI(canonical).host in githubHosts) hosts.map { "https://$it/$canonical" } else emptyList()
        return mirrors + canonical
    }

    fun redirectAllowed(start: String, target: URI, allowedHosts: Set<String>): Boolean {
        val origin = URI(start).host
        return target.scheme == "https" && target.host in allowedHosts && target.userInfo == null &&
            target.port in setOf(-1, 443) && target.fragment == null &&
            (origin !in mirrorHosts || target.host !in githubHosts)
    }
}

internal class ReleaseSourceUnavailable(message: String) : java.io.IOException(message)
