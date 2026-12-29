rootProject.name = "CloudstreamPlugins"

val activeModules = setOf("JavctNetProvider", "JAVCCMEProvider", "SEXTBNETProvider", "JustAMomentProvider", "JavsagaProvider", "JavGGProvider", "MissAVProvider", "JqqzxProvider", "KanavProvider", "KankanyaProvider", "PikPakDriveProvider", "JAVIDEOProvider", "HORNYJAVProvider", "DdysProvider")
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
