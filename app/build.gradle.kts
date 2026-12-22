// One source for both Android variants and the web Settings screen. A source archive or
// shallow checkout may have no Git history, but publishing always requires a valid tag.
fun git(vararg args: String): String = runCatching {
    val output = providers.exec {
        commandLine("git", *args)
        isIgnoreExitValue = true // Check below so nonzero exits don't break the configuration cache.
    }
    if (output.result.get().exitValue == 0) output.standardOutput.asText.get().trim() else ""
}.getOrDefault("")

val part = "(0|[1-9][0-9]{0,2})"
val stable = Regex("""$part\.$part\.$part""")
fun release(tag: String): Pair<String, Int>? {
    val name = tag.removePrefix("v")
    val (major, minor, patch) = stable.matchEntire(name)?.destructured ?: return null
    val code = major.toInt() * 1_000_000 + minor.toInt() * 1_000 + patch.toInt()
    return if (code > 0) name to code else null
}

val ref = providers.environmentVariable("GITHUB_REF").orNull.orEmpty()
val buildVersion = if (ref.startsWith("refs/tags/")) {
    requireNotNull(release(ref.removePrefix("refs/tags/"))) { "Expected a stable release tag like 1.2.3 or v1.2.3" }
} else {
    val latest = git("tag", "--merged", "HEAD").lineSequence()
        .mapNotNull(::release).maxByOrNull { it.second }
    if (providers.environmentVariable("REQUIRE_VERSION_TAG").orNull == "true") {
        checkNotNull(latest) { "Publishing requires a stable release tag reachable from HEAD" }
    }
    val (name, code) = latest ?: ("0.0.0" to 1)
    "$name-dev" to code
}

extra["appVersionName"] = buildVersion.first
extra["appVersionCode"] = buildVersion.second
extra["appCommitHash"] = providers.environmentVariable("GITHUB_SHA").orNull.orEmpty()
    .ifBlank { git("rev-parse", "HEAD") }.takeIf { it.matches(Regex("[0-9a-fA-F]{7,64}")) } ?: "unknown"
