plugins {
    id("publish")
    id("toolkit-test")
}

dependencies {
    implementation(project(":core"))

    compileOnly(libs.jda)
    implementation(libs.snakeyaml.engine)
    implementation(libs.icu4j)

    testImplementation(testFixtures(project(":core")))
    testImplementation(testFixtures(project(":localization-processor")))
}
