// Sammelt APKs und AABs beider Apps unter den Namen, die der Updater erwartet:
// pons-cast-<app>-<X.Y.Z>-<versionCode>.apk (docs/update.md). Der Gruppen-Workflow android.yml ruft
// mit `module: dist` die Tasks `:dist:assembleRelease :dist:bundleRelease` (bzw. `:dist:assembleDebug`
// im PR) auf und lädt dist/build/outputs/{apk,bundle}/release hoch.

val ponsVersionName = rootProject.extra["ponsVersionName"] as String
val ponsVersionCode = rootProject.extra["ponsVersionCode"] as Int
val ponsSigned = rootProject.extra["ponsSigning"] != null

fun collect(taskName: String, buildType: String, kind: String, extension: String) {
    val prefix = if (kind == "apk") "assemble" else "bundle"
    val variant = buildType.replaceFirstChar(Char::uppercaseChar)
    val version = "$ponsVersionName-$ponsVersionCode"
    // Lokal berechnet, damit die rename-Lambda keine Skript-Referenz hält (Configuration Cache).
    val suffix = when {
        buildType != "release" -> "-$buildType"
        !ponsSigned -> "-unsigned"
        else -> ""
    }
    tasks.register<Sync>(taskName) {
        group = "build"
        description = "Baut beide Apps ($buildType, $kind) und legt sie unter build/outputs/$kind/$buildType ab."
        into(layout.buildDirectory.dir("outputs/$kind/$buildType"))
        for (app in listOf("receiver", "sender")) {
            dependsOn(":$app:$prefix$variant")
            from(project(":$app").layout.buildDirectory.dir("outputs/$kind/$buildType")) {
                include("*.$extension")
                rename { _ -> "pons-cast-$app-$version$suffix.$extension" }
            }
        }
    }
}

collect("assembleRelease", "release", "apk", "apk")
collect("bundleRelease", "release", "bundle", "aab")
collect("assembleDebug", "debug", "apk", "apk")
