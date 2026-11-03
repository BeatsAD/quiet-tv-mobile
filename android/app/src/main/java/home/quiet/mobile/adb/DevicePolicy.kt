package home.quiet.mobile.adb

/** AOSP also dumps ordinary personal apps here; membership does not make an app an admin. */
internal fun devicePolicyProtectsPackage(dump: String, pkg: String): Boolean {
    PackageState.packageName(pkg)
    var helperIndent: Int? = null
    val management = dump.lineSequence().filter { line ->
        val indent = line.takeWhile { it == ' ' || it == '\t' }.length
        helperIndent?.let { depth ->
            if (line.isBlank() || indent > depth) return@filter false
            helperIndent = null
        }
        if (indent == 4 && line.startsWith("    ") && line.trim() == "PersonalAppsSuspensionHelper") {
            helperIndent = indent
            false
        } else true
    }.joinToString("\n")
    // Keep the existing conservative protection for owners, active/removing admins and other
    // policy references. Only the identified, nested diagnostic app list is excluded.
    return Regex("(?<![A-Za-z0-9_.])" + Regex.escape(pkg) + "(?![A-Za-z0-9_.])").containsMatchIn(management)
}
