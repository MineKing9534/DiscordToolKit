plugins {
    id("publish")
    id("toolkit-test")
}

dependencies {
    api(project(":core"))
    implementation(project((":localization")))

    compileOnly(libs.jda)
    implementation(libs.kotlinx.serialization.cbor)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(testFixtures(project(":core")))
}
