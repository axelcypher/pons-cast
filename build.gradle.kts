plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}

// Version für beide Apps: VERSION im Repo-Wurzelordner (X.Y.Z). Den Versionscode setzt der
// Gruppen-Workflow als CI_VERSION_CODE (Laufnummer von ci.yml, steigt mit jedem Lauf); lokal 1.
// Die Apps zeigen „X.Y.Z (build N)“ mit N = Versionscode, der Updater vergleicht den Code.
val ponsVersionName: String = providers.fileContents(layout.projectDirectory.file("VERSION")).asText.get().trim()
    .also { require(Regex("""\d+\.\d+\.\d+""").matches(it)) { "VERSION muss X.Y.Z enthalten, ist '$it'" } }
val ponsVersionCode: Int = providers.environmentVariable("CI_VERSION_CODE")
    .map { raw ->
        raw.trim().toIntOrNull()?.takeIf { it in 1..2_100_000_000 }
            ?: throw GradleException("CI_VERSION_CODE muss eine positive Zahl sein, ist '$raw'")
    }
    .getOrElse(1)

// Ein Release-Tag muss zur Datei VERSION passen (docs/releasing.md), sonst bricht der Build ab.
providers.environmentVariable("GITHUB_REF_TYPE").orNull?.takeIf { it == "tag" }?.let {
    val tag = providers.environmentVariable("GITHUB_REF_NAME").orNull.orEmpty()
    if (tag != "v$ponsVersionName") {
        throw GradleException("Tag '$tag' passt nicht zu VERSION $ponsVersionName (erwartet v$ponsVersionName)")
    }
}

// Release-Signatur aus den Umgebungsvariablen des Gruppen-Workflows (docs/secrets.md). Ohne
// ANDROID_KEYSTORE_FILE bleibt der Release-Build unsigniert; ist sie gesetzt, müssen alle vier da sein.
val signingEnv = listOf("ANDROID_KEYSTORE_FILE", "ANDROID_KEYSTORE_PASSWORD", "ANDROID_KEY_ALIAS", "ANDROID_KEY_PASSWORD")
    .associateWith { providers.environmentVariable(it).orNull?.takeIf(String::isNotBlank) }
val ponsSigning: Map<String, String>? = when {
    signingEnv["ANDROID_KEYSTORE_FILE"] == null -> null
    signingEnv.values.any { it == null } ->
        throw GradleException("Signatur unvollständig, es fehlt: ${signingEnv.filterValues { it == null }.keys.joinToString()}")
    else -> signingEnv.mapValues { it.value!! }
}

extra["ponsVersionName"] = ponsVersionName
extra["ponsVersionCode"] = ponsVersionCode
extra["ponsSigning"] = ponsSigning
