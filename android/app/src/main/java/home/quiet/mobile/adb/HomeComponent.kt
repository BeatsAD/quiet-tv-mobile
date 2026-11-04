package home.quiet.mobile.adb

/** Compare component identities without rewriting the original operation/recovery receipts. */
fun sameHome(first: String?, second: String?): Boolean = if (first == null || second == null) first == second else
    runCatching { fullHome(first) == fullHome(second) }.getOrDefault(false)

private fun fullHome(value: String): String {
    PackageState.component(value)
    val pkg = value.substringBefore('/')
    val activity = value.substringAfter('/')
    return "$pkg/${if (activity.startsWith('.')) pkg + activity else activity}"
}
