plugins {
    `java-library`
}

dependencies {
    // OpenCV Java bindings + bundled native libraries (macOS arm64/x64, Windows, Linux).
    api(libs.opencv)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    testLogging {
        events("passed", "failed", "skipped")
        showStandardStreams = true
    }
}
