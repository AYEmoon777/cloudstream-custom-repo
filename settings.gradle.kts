rootProject.name = "CloudstreamPlugins"

val activeModules = setOf("JavctNetProvider", "AidiProvider", "JAVCCMEProvider", "SEXTBNETProvider", "JustAMomentProvider", "JavsagaProvider", "MissAVProvider", "JavGGProvider", "SNOSProvider")
val onlyModules = providers.gradleProperty("onlyModules").orNull
    ?.split(",")
    ?.map { it.trim() }
    ?.filter { it.isNotEmpty() }
    ?.toSet()
    ?.takeIf { it.isNotEmpty() }

File(rootDir, ".").eachDir { dir ->
    val isActive = activeModules.contains(dir.name)
    val isSelected = onlyModules == null || onlyModules.contains(dir.name)
    if (isActive && isSelected && File(dir, "build.gradle.kts").exists()) {
        include(dir.name)
    }
}

fun File.eachDir(block: (File) -> Unit) {
    listFiles()?.filter { it.isDirectory }?.forEach { block(it) }
}
