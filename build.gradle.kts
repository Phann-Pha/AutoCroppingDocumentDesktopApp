// Root build: shared settings for every module (see app/ and DocumentScanner/).
subprojects {
    group = "com.domain.pha"
    version = "1.0-SNAPSHOT"

    tasks.withType<JavaCompile>().configureEach {
        options.release.set(17)
        options.encoding = "UTF-8"
    }
}
