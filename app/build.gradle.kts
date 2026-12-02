plugins {
    application
}

dependencies {
    implementation(project(":DocumentScanner"))
}

application {
    mainClass.set("com.domain.pha.app.Main")
    applicationDefaultJvmArgs = listOf("--enable-native-access=ALL-UNNAMED")
}

// Self-contained runnable jar: ./gradlew :app:fatJar  ->  app/build/libs/AutoCropID-all.jar
tasks.register<Jar>("fatJar") {
    group = "build"
    description = "Assembles a runnable jar including OpenCV and its native libraries."
    archiveBaseName.set("AutoCropID")
    archiveClassifier.set("all")
    archiveVersion.set("")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    manifest {
        attributes(
            "Main-Class" to "com.domain.pha.app.Main",
            "Enable-Native-Access" to "ALL-UNNAMED"
        )
    }
    from(sourceSets.main.get().output)
    dependsOn(configurations.runtimeClasspath)
    from({ configurations.runtimeClasspath.get().filter { it.name.endsWith(".jar") }.map { zipTree(it) } })
}
